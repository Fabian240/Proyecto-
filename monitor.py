"""Consumo e intentos bloqueados de cada usuario, medidos por el cortafuegos.

Solo se guardan cantidades y números de puerto, nunca a qué páginas entra nadie.
"""
import grp
import json
import pwd
import subprocess
import time
from datetime import datetime, timezone

import db
from accounts import GROUP

TABLE = ("inet", "chomelo")
KEEP_HOURS = 24 * 92
KEEP_EVENTS = 500
GROUP_SECONDS = 3600  # los avisos iguales de la misma hora se suman en uno

TORRENT = {1337, 6969, 51413, *range(6881, 7000)}
MINING = {3333, 3334, 3357, 4444, 5555, 7777, 9999, 14433, 14444, 45560, 45700}
MAIL = {25, 465, 587}
TEXTS = {
    "torrent": "intentó usar un puerto típico de torrent",
    "mining": "intentó usar un puerto típico de minería",
    "mail": "intentó enviar correo directo, posible spam",
    "internal": "intentó entrar a servicios internos del servidor",
    "other": "intentó usar un puerto no permitido",
    "quota": "llegó a su tope de datos del mes y quedó suspendido",
    "quota80": "ya gastó el 80 % de sus datos del mes",
    "expiring": "vence en menos de 3 días",
    "share": "parece compartir su cuenta: varios dispositivos se expulsan entre sí",
}
QUIET = {"other"}  # se ven en la lista, pero no llegan como notificación


def _nft(*args):
    return subprocess.run(["nft", *args], capture_output=True, text=True, timeout=15, check=True).stdout


def _names():
    gid = grp.getgrnam(GROUP).gr_gid
    return {p.pw_uid: p.pw_name for p in pwd.getpwall() if p.pw_gid == gid}


def read():
    """Contadores actuales: {usuario: (bajada, subida)} e intentos [(usuario, clase, puerto, n)]."""
    names = _names()
    found = {"up": {}, "down": {}, "denied": [], "denied_local": []}
    for item in json.loads(_nft("-j", "list", "table", *TABLE))["nftables"]:
        name = item.get("set", {}).get("name")
        if name not in found:
            continue
        for wrapped in item["set"].get("elem", []):
            elem = wrapped["elem"]
            count = elem["counter"]
            if name in ("up", "down"):
                found[name][elem["val"]] = count["bytes"]
            else:
                found[name].append((*elem["val"]["concat"], count["packets"]))
    usage = {
        user: (found["down"].get(uid, 0), found["up"].get(uid, 0))
        for uid, user in names.items()
    }
    attempts = [
        (names[uid], kind(port, local), port, count)
        for key, local in (("denied", False), ("denied_local", True))
        for uid, port, count in found[key]
        if uid in names
    ]
    return usage, attempts, (found["denied"], found["denied_local"])


def forget_attempts(raw):
    """Vacía lo ya leído, para no contarlo dos veces."""
    for name, entries in zip(("denied", "denied_local"), raw):
        if entries:
            elements = ", ".join(f"{uid} . {port}" for uid, port, _ in entries)
            _nft("delete", "element", *TABLE, name, "{ " + elements + " }")


def collect():
    usage, attempts, raw = read()
    forget_attempts(raw)
    return usage, attempts


def kind(port, local):
    if local:
        return "internal"
    for name, ports in (("torrent", TORRENT), ("mining", MINING), ("mail", MAIL)):
        if port in ports:
            return name
    return "other"


def _delta(name, value):
    row = db.conn.execute("SELECT value FROM meter WHERE name=?", (name,)).fetchone()
    last = row["value"] if row else 0
    if value != last:
        db.conn.execute("INSERT OR REPLACE INTO meter VALUES (?, ?)", (name, value))
    # Si el contador bajó es que el cortafuegos se reinició y empezó de cero.
    return value - last if value >= last else value


def store(usage, attempts, at=None):
    at = int(at or time.time())
    hour = at // 3600
    with db.conn:
        for name, (down, up) in usage.items():
            down, up = _delta(f"down:{name}", down), _delta(f"up:{name}", up)
            user = db.conn.execute("SELECT id FROM users WHERE username=?", (name,)).fetchone()
            if user and (down or up):
                db.conn.execute(
                    "INSERT INTO traffic VALUES (?, ?, ?, ?) ON CONFLICT (user_id, hour) "
                    "DO UPDATE SET down=down+excluded.down, up=up+excluded.up",
                    (user["id"], hour, down, up),
                )
        for name, what, port, count in attempts:
            _event(name, what, port, count, at)


def _event(name, what, port, count, at):
    row = db.conn.execute(
        "SELECT id FROM events WHERE username=? AND kind=? AND first>? ORDER BY id DESC",
        (name, what, at - GROUP_SECONDS),
    ).fetchone()
    if row:
        db.conn.execute("UPDATE events SET count=count+?, last=?, port=? WHERE id=?",
                        (count, at, port, row["id"]))
    else:
        db.conn.execute(
            "INSERT INTO events (username, kind, port, count, first, last) VALUES (?, ?, ?, ?, ?, ?)",
            (name, what, port, count, at, at),
        )


def sharing(name):
    with db.conn:
        _event(name, "share", 0, 1, int(time.time()))


def once(name, what, since):
    """Anota un aviso si no se ha dado ya desde ese momento."""
    if not db.conn.execute(
        "SELECT 1 FROM events WHERE username=? AND kind=? AND first>=?", (name, what, since)
    ).fetchone():
        with db.conn:
            _event(name, what, 0, 1, int(time.time()))


def forget(name):
    """Un usuario nuevo no hereda los avisos de otro que tuvo su nombre."""
    with db.conn:
        db.conn.execute("DELETE FROM events WHERE username=?", (name,))


def month_start():
    now = datetime.now(timezone.utc)
    return int(datetime(now.year, now.month, 1, tzinfo=timezone.utc).timestamp())


def month_totals():
    """Bytes por usuario desde el día 1 del mes: {id: total}."""
    return dict(db.conn.execute(
        "SELECT user_id, SUM(down+up) FROM traffic WHERE hour>=? GROUP BY user_id",
        (month_start() // 3600,),
    ).fetchall())


def prune():
    with db.conn:
        db.conn.execute("DELETE FROM traffic WHERE hour<?", (int(time.time()) // 3600 - KEEP_HOURS,))
        db.conn.execute("DELETE FROM events WHERE id<=(SELECT MAX(id) FROM events)-?", (KEEP_EVENTS,))


def events(after=0, limit=60):
    rows = db.conn.execute(
        "SELECT * FROM events WHERE id>? ORDER BY last DESC LIMIT ?", (after, limit)
    ).fetchall()
    return [
        {
            "id": r["id"], "name": r["username"], "kind": r["kind"], "port": r["port"],
            "count": r["count"], "at": r["last"], "notify": r["kind"] not in QUIET,
            "text": TEXTS.get(r["kind"], r["kind"]) + (f" ({r['port']})" if r["port"] else ""),
        }
        for r in rows
    ]


def last_event():
    return db.conn.execute("SELECT COALESCE(MAX(id), 0) FROM events").fetchone()[0]


# Los días se calculan con la hora del teléfono: tz son los minutos que da getTimezoneOffset().
def daily(tz, days, user_id=None):
    """Consumo por día, del más antiguo a hoy: [[bajada, subida], ...]."""
    today = (int(time.time()) // 60 - tz) // 1440
    rows = db.conn.execute(
        "SELECT (hour*60-?)/1440 AS day, SUM(down) AS down, SUM(up) AS up FROM traffic "
        "WHERE (hour*60-?)/1440>? AND (? IS NULL OR user_id=?) GROUP BY day",
        (tz, tz, today - days, user_id, user_id),
    ).fetchall()
    found = {r["day"]: [r["down"], r["up"]] for r in rows}
    return [found.get(day, [0, 0]) for day in range(today - days + 1, today + 1)]


def totals(tz, days):
    """Bytes por usuario en los últimos días, contando hoy: {id: bajada + subida}."""
    today = (int(time.time()) // 60 - tz) // 1440
    return {
        r["user_id"]: r["total"]
        for r in db.conn.execute(
            "SELECT user_id, SUM(down+up) AS total FROM traffic "
            "WHERE (hour*60-?)/1440>? GROUP BY user_id", (tz, today - days),
        )
    }
