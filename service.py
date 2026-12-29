"""Operaciones sobre usuarios, comunes al bot de Telegram y a la app de Android.

Primero se cambia la cuenta SSH y después la base de datos: si el sistema falla,
el panel no muestra como hecho algo que no ocurrió.
"""
import re
import secrets
import string
from datetime import datetime, timedelta

import accounts
import db
from config import SSH_ACCOUNTS

MAX_DAYS = 3650
USERNAME_RE = re.compile(r"[A-Za-z0-9_.-]{3,32}")
PASSWORD_RE = re.compile(r"[!-~]{8,64}")  # ASCII visible, sin espacios


def gen_pass(length=12):
    alphabet = string.ascii_letters + string.digits
    return "".join(secrets.choice(alphabet) for _ in range(length))


def expiry_of(user):
    return datetime.fromisoformat(user["expire"])


def create(username, password, expire):
    if db.user_exists(username):
        raise db.UserExists(username)
    if SSH_ACCOUNTS:
        accounts.create(username, password, expire)
    try:
        db.create_user(username, password, expire)
    except Exception:
        # No dejar una cuenta SSH que el panel no conoce.
        if SSH_ACCOUNTS:
            accounts.delete(username)
        raise


def suspend(user):
    if SSH_ACCOUNTS:
        accounts.disable(user["username"])
    db.set_status(user["id"], db.SUSPENDED)
    return "⛔ Usuario suspendido"


def activate(user):
    # Si venció mientras estaba suspendido, no debe quedar activo.
    if expiry_of(user) <= db.now():
        db.set_status(user["id"], db.EXPIRED)
        return "⌛ Ya venció: renuévalo para activarlo"
    if SSH_ACCOUNTS:
        accounts.enable(user["username"], expiry_of(user))
    db.set_status(user["id"], db.ACTIVE)
    return "✅ Usuario activado"


def renew(user, days):
    # Suma días desde el vencimiento, o desde hoy si ya venció.
    expire = max(db.now(), expiry_of(user)) + timedelta(days=days)
    if SSH_ACCOUNTS and user["status"] != db.SUSPENDED:
        accounts.enable(user["username"], expire)
    db.renew_user(user["id"], expire)
    return f"✅ Renovado {days} días"


def reset(user):
    """Cambia la contraseña y devuelve la nueva."""
    name, password = user["username"], gen_pass()
    if SSH_ACCOUNTS:
        if accounts.exists(name):
            accounts.set_password(name, password)
        else:
            # Usuario anterior a las cuentas SSH
            accounts.create(name, password, expiry_of(user))
            if user["status"] != db.ACTIVE:
                accounts.disable(name)
    db.set_password(user["id"], password)
    return password


def remove(user):
    # Una cuenta ajena al panel nunca se toca, pero su ficha sí se puede quitar.
    if SSH_ACCOUNTS and accounts.is_managed(user["username"]):
        accounts.delete(user["username"])
    db.delete_user(user["id"])
