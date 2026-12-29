"""Cuentas SSH reales del VPS, solo para túneles (sin consola).

Todo queda limitado al grupo GROUP: nunca se modifica una cuenta que no sea suya,
como root o la del propio administrador. Lo prepara setup-ssh.sh.
"""
import grp
import os
import pwd
import re
import subprocess
import time
from datetime import timedelta

import psutil

from config import MAX_CONNECTIONS, SSH_ACCOUNTS

GROUP = "chomelo"
NOLOGIN = "/usr/sbin/nologin"
NAME_RE = re.compile(r"[a-z][a-z0-9_-]{2,31}")
NAME_HELP = "de 3 a 32 minúsculas, números, guion o guion bajo, empezando por letra"
LOCKED = "1"  # día 1 desde 1970: cuenta vencida


class AccountError(Exception):
    """Fallo con un mensaje que se puede mostrar al administrador."""


def check_setup():
    if not SSH_ACCOUNTS:
        return
    if os.geteuid() != 0:
        raise SystemExit("SSH_ACCOUNTS=1 necesita que el bot se ejecute como root")
    try:
        grp.getgrnam(GROUP)
    except KeyError:
        raise SystemExit("SSH_ACCOUNTS=1 pero falta preparar el VPS: ejecuta ./setup-ssh.sh")


def _run(*args, stdin=None, ok=(0,)):
    try:
        result = subprocess.run(
            args, input=stdin, capture_output=True, text=True, timeout=20
        )
    except (OSError, subprocess.TimeoutExpired) as e:
        raise AccountError(f"No se pudo ejecutar {args[0]}") from e
    if result.returncode not in ok:
        raise AccountError(f"{args[0]}: {result.stderr.strip() or result.returncode}")


def _entry(username):
    """Cuenta gestionada por el panel, None si no existe, o error si es ajena."""
    try:
        entry = pwd.getpwnam(username)
    except KeyError:
        return None
    if entry.pw_uid == 0 or entry.pw_gid != grp.getgrnam(GROUP).gr_gid:
        raise AccountError(f"'{username}' es una cuenta del sistema ajena al panel")
    return entry


def exists(username):
    return _entry(username) is not None


def is_managed(username):
    try:
        return exists(username)
    except AccountError:
        return False


def check_name(username):
    """Comprueba que el nombre sirve para una cuenta nueva."""
    if not NAME_RE.fullmatch(username):
        raise AccountError(f"Nombre no válido para SSH: usa {NAME_HELP}")
    for lookup in (pwd.getpwnam, grp.getgrnam):
        try:
            lookup(username)
        except KeyError:
            continue
        raise AccountError(f"'{username}' ya está en uso en el sistema")


def _expire_day(expire):
    # Linux solo entiende días. Este límite es una red de seguridad por si el bot
    # está parado: la hora exacta la aplica la tarea de vencimientos.
    return (expire + timedelta(days=1)).strftime("%Y-%m-%d")


def create(username, password, expire):
    check_name(username)
    _run("useradd", "--no-create-home", "--home-dir", "/nonexistent",
         "--no-user-group", "--gid", GROUP, "--shell", NOLOGIN,
         "--expiredate", _expire_day(expire), "--", username)
    try:
        set_password(username, password)
    except AccountError:
        delete(username)
        raise


def set_password(username, password):
    if exists(username):
        _run("chpasswd", stdin=f"{username}:{password}\n")
        disconnect(username)


def enable(username, expire):
    if exists(username):
        _run("usermod", "--expiredate", _expire_day(expire), "--", username)


def disable(username):
    if exists(username):
        _run("usermod", "--expiredate", LOCKED, "--", username)
        disconnect(username)


def disconnect(username):
    entry = _entry(username)
    if entry:
        # 1 = no tenía ninguna conexión abierta
        _run("pkill", "-KILL", "-u", str(entry.pw_uid), ok=(0, 1))


def delete(username):
    if not exists(username):
        return
    disable(username)
    for attempt in range(10):
        try:
            _run("userdel", "--", username)
            return
        except AccountError:
            # Los procesos recién cerrados pueden tardar un instante en desaparecer.
            if attempt == 9:
                raise
            time.sleep(0.2)


def connections():
    """Conexiones abiertas ahora: {usuario: [procesos, del más antiguo al más nuevo]}."""
    gid = grp.getgrnam(GROUP).gr_gid
    found = {}
    # OpenSSH tiene un proceso por conexión que se ejecuta como el propio usuario.
    for process in psutil.process_iter():
        try:
            if (process.gids().real == gid and process.name().startswith("sshd")
                    and process.status() != psutil.STATUS_ZOMBIE):
                name = pwd.getpwuid(process.uids().real).pw_name
                found.setdefault(name, []).append(process)
        except (psutil.Error, KeyError):
            continue
    for processes in found.values():
        processes.sort(key=lambda p: p.create_time())
    return found


def enforce_limit():
    """Deja las conexiones más nuevas, para que quien cambia de red pueda volver a entrar.

    Devuelve los usuarios a los que cortó alguna.
    """
    cut = []
    if MAX_CONNECTIONS <= 0:
        return cut
    for name, processes in connections().items():
        for process in processes[:-MAX_CONNECTIONS]:
            try:
                process.kill()
                cut.append(name)
            except psutil.Error:
                pass
    return cut
