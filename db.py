import hashlib
import os
import secrets
import sqlite3
from datetime import datetime, timezone

from config import DB_PATH

ACTIVE = "ACTIVE"
SUSPENDED = "SUSPENDED"  # suspendido a mano
EXPIRED = "EXPIRED"      # vencido automáticamente

SCHEMA = """
CREATE TABLE users (
    id       INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL UNIQUE COLLATE NOCASE,
    password TEXT NOT NULL,
    expire   TEXT NOT NULL,
    status   TEXT NOT NULL
)
"""


EXTRA = """
CREATE TABLE IF NOT EXISTS traffic (
    user_id INTEGER, hour INTEGER, down INTEGER, up INTEGER, PRIMARY KEY (user_id, hour)
);
CREATE TABLE IF NOT EXISTS meter (name TEXT PRIMARY KEY, value INTEGER);
CREATE TABLE IF NOT EXISTS events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT, kind TEXT, port INTEGER, count INTEGER, first INTEGER, last INTEGER
);
"""


# Columnas añadidas en la 1.3. reason dice por qué está suspendido: "quota", "panic" o a mano.
COLUMNS = {
    "quota": "INTEGER NOT NULL DEFAULT 0",  # GB al mes; 0 = sin tope
    "speed": "INTEGER NOT NULL DEFAULT 0",  # Mbps; 0 = sin límite
    "trial": "INTEGER NOT NULL DEFAULT 0",  # cuenta de prueba: se borra al vencer
    "reason": "TEXT NOT NULL DEFAULT ''",
}


class UserExists(Exception):
    pass


def now():
    return datetime.now(timezone.utc).replace(microsecond=0)


# ---------- Contraseñas ----------
def hash_password(password):
    salt = secrets.token_bytes(16)
    digest = hashlib.scrypt(password.encode(), salt=salt, n=2**14, r=8, p=1)
    return f"scrypt${salt.hex()}${digest.hex()}"


def verify_password(password, stored):
    _, salt, digest = stored.split("$")
    check = hashlib.scrypt(
        password.encode(), salt=bytes.fromhex(salt), n=2**14, r=8, p=1
    )
    return secrets.compare_digest(check.hex(), digest)


# ---------- Conexión y migración ----------
def _parse_old_date(value):
    """La versión anterior guardaba la fecha en hora local, sin zona."""
    try:
        return datetime.fromisoformat(value).astimezone(timezone.utc)
    except (TypeError, ValueError, OverflowError):
        return datetime(1970, 1, 1, tzinfo=timezone.utc)


def _backup(conn, path):
    target = f"{path}.{datetime.now():%Y%m%d%H%M%S}.bak"
    os.close(os.open(target, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600))
    copy = sqlite3.connect(target)
    conn.backup(copy)
    copy.close()


def _migrate(conn, path):
    """Pasa la tabla antigua (sin id, con contraseñas en claro) a la nueva."""
    _backup(conn, path)
    rows = conn.execute(
        "SELECT username, password, expire, status FROM users ORDER BY rowid"
    ).fetchall()
    # Si hay nombres repetidos se conserva el último creado.
    unique = {}
    for r in rows:
        name = str(r["username"] or "").strip()
        if name:
            unique[name.lower()] = (name, r)
    with conn:
        conn.execute("BEGIN")
        conn.execute("ALTER TABLE users RENAME TO users_old")
        conn.execute(SCHEMA)
        for name, r in unique.values():
            conn.execute(
                "INSERT INTO users (username, password, expire, status) "
                "VALUES (?, ?, ?, ?)",
                (
                    name,
                    hash_password(str(r["password"] or "")),
                    _parse_old_date(r["expire"]).isoformat(timespec="seconds"),
                    r["status"] or ACTIVE,
                ),
            )
        conn.execute("DROP TABLE users_old")
    conn.execute("VACUUM")  # elimina del archivo las contraseñas antiguas


def connect(path):
    conn = sqlite3.connect(path)
    conn.row_factory = sqlite3.Row
    os.chmod(path, 0o600)
    columns = [r["name"] for r in conn.execute("PRAGMA table_info(users)")]
    if not columns:
        with conn:
            conn.execute(SCHEMA)
    elif "id" not in columns:
        _migrate(conn, path)
    conn.executescript(EXTRA)
    columns = {r["name"] for r in conn.execute("PRAGMA table_info(users)")}
    for name, kind in COLUMNS.items():
        if name not in columns:
            try:
                conn.execute(f"ALTER TABLE users ADD COLUMN {name} {kind}")
            except sqlite3.OperationalError:
                pass  # otro proceso la añadió a la vez
    return conn


conn = connect(DB_PATH)


# ---------- Usuarios ----------
def create_user(username, password, expire):
    try:
        with conn:
            conn.execute(
                "INSERT INTO users (username, password, expire, status) "
                "VALUES (?, ?, ?, ?)",
                (username, hash_password(password), expire.isoformat(), ACTIVE),
            )
    except sqlite3.IntegrityError as e:
        raise UserExists(username) from e


def user_exists(username):
    return conn.execute(
        "SELECT 1 FROM users WHERE username=?", (username,)
    ).fetchone() is not None


def get_user(user_id):
    return conn.execute("SELECT * FROM users WHERE id=?", (user_id,)).fetchone()


def get_users(limit=-1, offset=0):
    return conn.execute(
        "SELECT * FROM users ORDER BY username LIMIT ? OFFSET ?", (limit, offset)
    ).fetchall()


def count_users(status=None):
    if status is None:
        return conn.execute("SELECT COUNT(*) FROM users").fetchone()[0]
    return conn.execute(
        "SELECT COUNT(*) FROM users WHERE status=?", (status,)
    ).fetchone()[0]


def set_status(user_id, status, reason=""):
    with conn:
        conn.execute("UPDATE users SET status=?, reason=? WHERE id=?", (status, reason, user_id))


def set_limits(user_id, quota, speed):
    with conn:
        conn.execute("UPDATE users SET quota=?, speed=? WHERE id=?", (quota, speed, user_id))


def set_trial(user_id):
    with conn:
        conn.execute("UPDATE users SET trial=1 WHERE id=?", (user_id,))


def set_password(user_id, password):
    with conn:
        conn.execute(
            "UPDATE users SET password=? WHERE id=?",
            (hash_password(password), user_id),
        )


def renew_user(user_id, expire):
    user = get_user(user_id)
    status = ACTIVE if user["status"] == EXPIRED else user["status"]
    with conn:
        conn.execute(
            "UPDATE users SET expire=?, status=?, trial=0 WHERE id=?",
            (expire.isoformat(), status, user_id),
        )


def delete_user(user_id):
    with conn:
        conn.execute("DELETE FROM traffic WHERE user_id=?", (user_id,))
        conn.execute("DELETE FROM users WHERE id=?", (user_id,))


def due_users():
    """Usuarios activos cuyo plazo ya terminó."""
    return conn.execute(
        "SELECT * FROM users WHERE status=? AND expire<=?", (ACTIVE, now().isoformat())
    ).fetchall()
