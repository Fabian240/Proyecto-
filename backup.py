"""Copias de los usuarios: una diaria en el servidor y otra para llevarse a otro."""
import os
import re
import sqlite3
import subprocess
from datetime import datetime, timezone

import accounts
import db
import service
from config import BASE_DIR, SSH_ACCOUNTS

FOLDER = BASE_DIR / "backups"
KEEP = 7
HASH_RE = re.compile(r"\$[0-9a-z]{1,8}\$[!-9;-~]{20,250}")  # sin espacios ni dos puntos
DB_HASH_RE = re.compile(r"scrypt\$[0-9a-f]{32}\$[0-9a-f]{128}")


def daily():
    FOLDER.mkdir(mode=0o700, exist_ok=True)
    target = FOLDER / f"usuarios-{datetime.now(timezone.utc):%Y%m%d}.db"
    if not target.exists():
        os.close(os.open(target, os.O_CREAT | os.O_WRONLY, 0o600))
        copy = sqlite3.connect(target)
        db.conn.backup(copy)
        copy.close()
    for old in sorted(FOLDER.glob("usuarios-*.db"))[:-KEEP]:
        old.unlink()


def _shadow():
    with open("/etc/shadow") as file:
        return dict(line.split(":")[:2] for line in file)


def export():
    """Usuarios con sus contraseñas ya cifradas; la app cifra además el archivo entero."""
    hashes = _shadow() if SSH_ACCOUNTS else {}
    keys = ("username", "password", "expire", "status", "quota", "speed", "trial", "reason")
    return {"users": [
        {**{k: u[k] for k in keys}, "shadow": hashes.get(u["username"], "")} for u in db.get_users()
    ]}


def restore(users):
    """Crea los que falten, con la misma contraseña que tenían."""
    if not isinstance(users, list) or len(users) > 5000:
        raise accounts.AccountError("La copia no es válida")
    added = skipped = 0
    for u in users:
        try:
            name, expire = str(u["username"]), datetime.fromisoformat(u["expire"])
            valid = (service.USERNAME_RE.fullmatch(name) and expire.tzinfo
                     and DB_HASH_RE.fullmatch(u["password"])
                     and u["status"] in (db.ACTIVE, db.SUSPENDED, db.EXPIRED)
                     and all(type(u[k]) is int and u[k] >= 0 for k in ("quota", "speed", "trial"))
                     and (not SSH_ACCOUNTS or HASH_RE.fullmatch(u["shadow"])))
        except (KeyError, TypeError, ValueError):
            valid = False
        if not valid or db.user_exists(name):
            skipped += 1
            continue
        try:
            service.create(name, service.gen_pass(), expire)
        except accounts.AccountError:
            skipped += 1
            continue
        user = next(x for x in db.get_users() if x["username"] == name)
        if SSH_ACCOUNTS:
            subprocess.run(["chpasswd", "-e"], input=f"{name}:{u['shadow']}\n", text=True,
                           capture_output=True, timeout=20, check=True)
            if u["status"] != db.ACTIVE:
                accounts.disable(name)
        with db.conn:
            db.conn.execute(
                "UPDATE users SET password=?, status=?, quota=?, speed=?, trial=?, reason=? WHERE id=?",
                (u["password"], u["status"], u["quota"], u["speed"], u["trial"],
                 str(u.get("reason", "")), user["id"]))
        added += 1
    return {"added": added, "skipped": skipped}
