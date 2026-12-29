#!/usr/bin/env python3
"""Órdenes del panel para la app de Android, que las ejecuta por SSH como root.

Uso: panel.py ORDEN, con los datos en JSON por la entrada estándar (así las
contraseñas no aparecen en la lista de procesos). Responde siempre una línea JSON.
"""
import json
import re
import subprocess
import sys
from datetime import timedelta

import accounts
import config
import db
import service
from system import get_stats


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


def status(data):
    online = accounts.connections() if config.SSH_ACCOUNTS else {}
    now = db.now()
    users = [
        {
            "id": u["id"],
            "name": u["username"],
            "status": u["status"],
            "expire": u["expire"],
            "left": max(0, int((service.expiry_of(u) - now).total_seconds())),
            "online": len(online.get(u["username"], [])),
        }
        for u in db.get_users()
    ]
    return {
        **get_stats(),
        "ports": {"ssh": config.SSH_PORT, "http": config.HTTP_PORT, "ssl": config.TLS_PORT},
        "limit": config.MAX_CONNECTIONS,
        "users": users,
    }


def create(data):
    name, password = str(data.get("name", "")).strip(), str(data.get("password", ""))
    if not service.USERNAME_RE.fullmatch(name):
        raise Invalid(f"Nombre no válido: usa {accounts.NAME_HELP}")
    password = password or service.gen_pass()
    if not service.PASSWORD_RE.fullmatch(password):
        raise Invalid("La contraseña debe tener de 8 a 64 caracteres, sin espacios ni acentos")
    days = integer(data, "days", 1, service.MAX_DAYS)
    service.create(name, password, db.now() + timedelta(days=days))
    return {"name": name, "password": password, "days": days}


def limit(data):
    value = integer(data, "limit", 0, 100)
    path = config.BASE_DIR / ".env"
    text = re.sub(r"(?m)^MAX_CONNECTIONS=.*\n?", "", path.read_text())
    path.write_text(f"{text.rstrip()}\nMAX_CONNECTIONS={value}\n")
    subprocess.run(["systemctl", "restart", "chomelo"], check=True, timeout=30,
                   stdout=subprocess.DEVNULL)
    return {"limit": value}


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
    except (Invalid, accounts.AccountError, json.JSONDecodeError) as e:
        return {"ok": False, "error": str(e)}
    except Exception as e:
        return {"ok": False, "error": f"Fallo del servidor: {type(e).__name__}: {e}"}


if __name__ == "__main__":
    print(json.dumps(run(sys.argv[1] if len(sys.argv) > 1 else "", sys.stdin.read())))
