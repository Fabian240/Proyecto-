#!/usr/bin/env python3
"""Órdenes del panel para la app de Android, que las ejecuta por SSH como root.

Uso: panel.py ORDEN, con los datos en JSON por la entrada estándar (así las
contraseñas no aparecen en la lista de procesos). Responde siempre una línea JSON.
"""
import json
import re
import socket
import subprocess
import sys
import time
from datetime import timedelta
from pathlib import Path

import accounts
import backup
import cloud
import config
import db
import monitor
import service
import shaper
from system import get_ip, get_stats


HOST_RE = re.compile(r"(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}")


class Invalid(Exception):
    pass


def integer(data, key, low, high):
    value = data.get(key)
    if type(value) is not int or not low <= value <= high:
        raise Invalid(f"El valor debe estar entre {low} y {high}")
    return value


def target(data):
    user = db.get_user(integer(data, "id", 1, 2**60))
    if user is None:
        raise Invalid("Ese usuario ya no existe")
    return user


def timezone(data):
    return integer({"tz": data.get("tz", 0)}, "tz", -900, 900)


def live():
    """Contadores en vivo; la app calcula la velocidad entre dos consultas."""
    try:
        return monitor.read()[0] if config.SSH_ACCOUNTS else {}
    except (OSError, subprocess.SubprocessError, KeyError, ValueError):
        return {}


def status(data):
    tz = timezone(data)
    online = accounts.connections() if config.SSH_ACCOUNTS else {}
    counters, clock = live(), time.monotonic()
    today, month = monitor.totals(tz, 1), monitor.totals(tz, 30)
    week, cycle = monitor.totals(tz, 7), monitor.month_totals()
    now = db.now()
    users = [
        {
            "id": u["id"],
            "name": u["username"],
            "status": u["status"],
            "expire": u["expire"],
            "left": max(0, int((service.expiry_of(u) - now).total_seconds())),
            "online": len(online.get(u["username"], [])),
            "down": counters.get(u["username"], (0, 0))[0],
            "up": counters.get(u["username"], (0, 0))[1],
            "today": today.get(u["id"], 0),
            "week": week.get(u["id"], 0),
            "month": month.get(u["id"], 0),
            "cycle": cycle.get(u["id"], 0),
            "quota": u["quota"],
            "speed": u["speed"],
            "trial": bool(u["trial"]),
            "reason": u["reason"],
        }
        for u in db.get_users()
    ]
    return {
        **get_stats(),
        "ports": {"ssh": config.SSH_PORT, "http": config.HTTP_PORT, "ssl": config.TLS_PORT},
        "limit": config.MAX_CONNECTIONS,
        "address": config.PUBLIC_HOST,
        "block": sorted(config.BLOCK),
        "upgrade": upgrade_state(),
        "cloud": cloud.public(),
        "clock": clock,
        "days": monitor.daily(tz, 14),
        "events": monitor.events(),
        "lastEvent": monitor.last_event(),
        "users": users,
    }


def create(data):
    name, password = str(data.get("name", "")).strip(), str(data.get("password", ""))
    if not service.USERNAME_RE.fullmatch(name):
        raise Invalid(f"Nombre no válido: usa {accounts.NAME_HELP}")
    password = password or service.gen_pass()
    if not service.PASSWORD_RE.fullmatch(password):
        raise Invalid("La contraseña debe tener de 8 a 64 caracteres, sin espacios ni acentos")
    if data.get("trial"):
        length = timedelta(hours=integer(data, "hours", 1, 24))
    else:
        length = timedelta(days=integer(data, "days", 1, service.MAX_DAYS))
    service.create(name, password, db.now() + length)
    if data.get("trial"):
        db.set_trial(next(u["id"] for u in db.get_users() if u["username"] == name))
    return {"name": name, "password": password}


def limits(data):
    """Tope de datos al mes y velocidad de un usuario."""
    user = target(data)
    db.set_limits(user["id"], integer(data, "quota", 0, 100000), integer(data, "speed", 0, 10000))
    service.check_quotas()
    if config.SSH_ACCOUNTS:
        shaper.apply(shaper.speeds(), bool(config.BLOCK))
    return {"message": "Límites guardados"}


def restart():
    subprocess.run(["systemctl", "restart", "chomelo"], check=True, timeout=30,
                   stdout=subprocess.DEVNULL)


def block(data):
    """Categorías que no podrán abrir los clientes."""
    chosen = data.get("block")
    if not isinstance(chosen, list) or not set(chosen) <= {"ads", "adult", "games"}:
        raise Invalid("Categorías no válidas")
    set_env("BLOCK", ",".join(sorted(set(chosen))))
    restart()
    return {"block": sorted(set(chosen))}


def background(command):
    """Sigue aunque se cierre la conexión de la app."""
    subprocess.Popen(["bash", "-c", command], start_new_session=True, cwd=config.BASE_DIR,
                     stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                     stderr=subprocess.DEVNULL)


def upgrade(data):
    if upgrade_state()["state"] == "running":
        raise Invalid("Ya se está actualizando")
    (config.BASE_DIR / "upgrade.state").write_text("running")
    background(
        "export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=a; exec 9>upgrade.lock; flock 9; "
        "apt='apt-get -o DPkg::Lock::Timeout=300 -o Dpkg::Options::=--force-confdef "
        "-o Dpkg::Options::=--force-confold'; "
        "if { $apt update -q && $apt -y -q upgrade; } > upgrade.log 2>&1; "
        "then echo done > upgrade.state; else echo failed > upgrade.state; fi")


def upgrade_state():
    path = config.BASE_DIR / "upgrade.state"
    state = path.read_text().strip() if path.exists() else ""
    if state == "running" and time.time() - path.stat().st_mtime > 3600:
        state = "failed"
    return {"state": state, "reboot": Path("/var/run/reboot-required").exists()}


def key(data):
    """Autoriza la llave del teléfono para entrar como root."""
    public = str(data.get("key", "")).strip()
    if not re.fullmatch(r"ecdsa-sha2-nistp256 [A-Za-z0-9+/=]{100,200}", public):
        raise Invalid("La llave no es válida")
    path = Path("/root/.ssh/authorized_keys")
    path.parent.mkdir(mode=0o700, exist_ok=True)
    text = path.read_text() if path.exists() else ""
    if public not in text:
        if text and not text.endswith("\n"):
            text += "\n"
        path.write_text(f"{text}{public} vigia\n")
    path.chmod(0o600)


def only_key(data):
    """Con on, root ya no puede entrar con contraseña. No afecta a los clientes."""
    path = Path("/etc/ssh/sshd_config.d/00-vigia.conf")
    if data.get("on"):
        path.write_text("# Vigía: root entra solo con llave\nPermitRootLogin prohibit-password\n")
    else:
        path.unlink(missing_ok=True)
    if subprocess.run(["sshd", "-t"], capture_output=True).returncode:
        path.unlink(missing_ok=True)
        raise Invalid("El servidor no aceptó el cambio; todo quedó como estaba")
    subprocess.run(["systemctl", "try-reload-or-restart", "ssh"], check=True, timeout=30)


def wait(data):
    """Espera hasta cuatro minutos a que haya un aviso nuevo, para notificarlo enseguida."""
    after = integer(data, "after", 0, 2**60)
    end = time.monotonic() + 240
    while monitor.last_event() <= after and time.monotonic() < end:
        time.sleep(2)
    return events(data)


def set_env(key, value):
    path = config.BASE_DIR / ".env"
    text = re.sub(rf"(?m)^{key}=.*\n?", "", path.read_text())
    path.write_text(f"{text.rstrip()}\n{key}={value}\n")


def limit(data):
    value = integer(data, "limit", 0, 100)
    set_env("MAX_CONNECTIONS", value)
    restart()
    return {"limit": value}


def address(data):
    """Dominio para los clientes. Vacío: se vuelve a dar la IP."""
    host = str(data.get("host", "")).strip().lower().rstrip(".")
    if host:
        if not HOST_RE.fullmatch(host):
            raise Invalid("Escribe solo el dominio, por ejemplo vpn.midominio.com")
        try:
            found = {info[4][0] for info in socket.getaddrinfo(host, None, socket.AF_INET)}
        except OSError:
            raise Invalid("Ese dominio no existe todavía. Si lo acabas de crear, espera un rato.")
        if get_ip() not in found:
            raise Invalid("Ese dominio no apunta a este servidor. Crea un registro A con su IP.")
    if host != config.PUBLIC_HOST:
        cloud.LINK_STATE.unlink(missing_ok=True)  # el certificado era para la otra dirección
    set_env("PUBLIC_HOST", host)
    return {"host": host}


def usage(data):
    user = target(data)
    return {"days": monitor.daily(timezone(data), 30, user["id"])}


def events(data):
    found = monitor.events(integer(data, "after", 0, 2**60))
    return {"events": found, "last": monitor.last_event()}


def remove(data):
    service.remove(target(data))


COMMANDS = {
    "status": status,
    "create": create,
    "renew": lambda d: {
        "message": service.renew(target(d), integer(d, "days", 1, service.MAX_DAYS))
    },
    "suspend": lambda d: {"message": service.suspend(target(d))},
    "activate": lambda d: {"message": service.activate(target(d))},
    "reset": lambda d: {"password": service.reset(target(d))},
    "delete": remove,
    "limit": limit,
    "address": address,
    "usage": usage,
    "events": events,
    "wait": wait,
    "limits": limits,
    "block": block,
    "panic": lambda d: {"count": service.panic()},
    "calm": lambda d: {"count": service.calm()},
    "reboot": lambda d: background("sleep 2; systemctl reboot"),
    "upgrade": upgrade,
    "key": key,
    "onlykey": only_key,
    "export": lambda d: backup.export(),
    "import": lambda d: backup.restore(d.get("users")),
    "cloudsave": cloud.save,
    "cloudoff": cloud.off,
    "link": cloud.link,
    "mail": cloud.mail,
    "recoversend": lambda d: cloud.send_code(),
    "recovercheck": lambda d: cloud.check_code(str(d.get("code", ""))),
}


def run(command, text):
    try:
        if command not in COMMANDS:
            raise Invalid("Orden desconocida")
        data = json.loads(text or "{}")
        if not isinstance(data, dict):
            raise Invalid("Datos no válidos")
        return {"ok": True, "data": COMMANDS[command](data)}
    except db.UserExists:
        return {"ok": False, "error": "Ese usuario ya existe"}
    except (Invalid, cloud.CloudError, accounts.AccountError, json.JSONDecodeError) as e:
        return {"ok": False, "error": str(e)}
    except Exception as e:
        return {"ok": False, "error": f"Fallo del servidor: {type(e).__name__}: {e}"}


if __name__ == "__main__":
    print(json.dumps(run(sys.argv[1] if len(sys.argv) > 1 else "", sys.stdin.read())))
