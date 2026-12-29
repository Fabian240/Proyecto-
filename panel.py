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

import accounts
import config
import db
import monitor
import service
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
            "month": month.get(u["id"], 0),
        }
        for u in db.get_users()
    ]
    return {
        **get_stats(),
        "ports": {"ssh": config.SSH_PORT, "http": config.HTTP_PORT, "ssl": config.TLS_PORT},
        "limit": config.MAX_CONNECTIONS,
        "address": config.PUBLIC_HOST,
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
    days = integer(data, "days", 1, service.MAX_DAYS)
    service.create(name, password, db.now() + timedelta(days=days))
    return {"name": name, "password": password, "days": days}


def set_env(key, value):
    path = config.BASE_DIR / ".env"
    text = re.sub(rf"(?m)^{key}=.*\n?", "", path.read_text())
    path.write_text(f"{text.rstrip()}\n{key}={value}\n")


def limit(data):
    value = integer(data, "limit", 0, 100)
    set_env("MAX_CONNECTIONS", value)
    subprocess.run(["systemctl", "restart", "chomelo"], check=True, timeout=30,
                   stdout=subprocess.DEVNULL)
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
