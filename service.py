"""Operaciones sobre usuarios, comunes al bot de Telegram y a la app de Android.

Primero se cambia la cuenta SSH y después la base de datos: si el sistema falla,
el panel no muestra como hecho algo que no ocurrió.
"""
import re
import secrets
import string
import time
from datetime import datetime, timedelta

import accounts
import db
import monitor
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
        monitor.forget(username)
    except Exception:
        # No dejar una cuenta SSH que el panel no conoce.
        if SSH_ACCOUNTS:
            accounts.delete(username)
        raise


def suspend(user, reason=""):
    if SSH_ACCOUNTS:
        accounts.disable(user["username"])
    db.set_status(user["id"], db.SUSPENDED, reason)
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


def panic():
    """Suspende a todos los activos. Devuelve cuántos."""
    users = [u for u in db.get_users() if u["status"] == db.ACTIVE]
    for user in users:
        suspend(user, "panic")
    return len(users)


def calm():
    """Reactiva solo a los que suspendió el botón de pánico."""
    users = [u for u in db.get_users() if u["status"] == db.SUSPENDED and u["reason"] == "panic"]
    for user in users:
        activate(user)
    return len(users)


def check_quotas():
    """Suspende a quien llegó a su tope del mes y lo reactiva cuando empieza otro."""
    used = monitor.month_totals()
    for user in db.get_users():
        quota = user["quota"] * 10**9
        spent = used.get(user["id"], 0)
        if user["status"] == db.ACTIVE and quota:
            if spent >= quota:
                suspend(user, "quota")
                monitor.once(user["username"], "quota", int(time.time()))
            elif spent >= quota * 0.8:
                monitor.once(user["username"], "quota80", monitor.month_start())
        elif user["status"] == db.SUSPENDED and user["reason"] == "quota":
            if not quota or spent < quota:
                activate(user)


def check_expiring():
    """Avisa una vez de cada usuario al que le quedan menos de tres días."""
    soon = db.now() + timedelta(days=3)
    for user in db.get_users():
        if user["status"] == db.ACTIVE and not user["trial"] and expiry_of(user) <= soon:
            since = expiry_of(user) - timedelta(days=3)
            monitor.once(user["username"], "expiring", int(since.timestamp()))
