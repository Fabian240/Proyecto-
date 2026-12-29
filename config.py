import os
from pathlib import Path

from dotenv import load_dotenv

BASE_DIR = Path(__file__).resolve().parent
load_dotenv(BASE_DIR / ".env")

BOT_TOKEN = os.getenv("TOKEN", "").strip()
PUBLIC_IP = os.getenv("PUBLIC_IP", "").strip()
API_KEY = os.getenv("API_KEY", "").strip()
SSH_ACCOUNTS = os.getenv("SSH_ACCOUNTS", "").strip() == "1"
SSH_PORT = os.getenv("SSH_PORT", "").strip() or "22"
HTTP_PORT = os.getenv("HTTP_PORT", "").strip()
TLS_PORT = os.getenv("TLS_PORT", "").strip()
PUBLIC_HOST = os.getenv("PUBLIC_HOST", "").strip()
BLOCK = {c for c in os.getenv("BLOCK", "").split(",") if c in ("ads", "adult", "games")}
MAX_CONNECTIONS = int(os.getenv("MAX_CONNECTIONS", "").strip() or 1)
DB_PATH = os.getenv("DB_PATH", "").strip() or str(BASE_DIR / "saas.db")

try:
    ADMIN_ID = int(os.getenv("ADMIN_ID", "").strip() or 0)
except ValueError:
    ADMIN_ID = 0


def check_bot_config():
    """Detiene el arranque con un mensaje claro si la configuración no sirve."""
    if BOT_TOKEN and ADMIN_ID <= 0:
        raise SystemExit(f"Falta ADMIN_ID (numérico) en {BASE_DIR / '.env'}")
    if not BOT_TOKEN and not SSH_ACCOUNTS:
        raise SystemExit(
            f"No hay nada que hacer: pon TOKEN y ADMIN_ID en {BASE_DIR / '.env'} para usar "
            "el bot, o ejecuta setup-ssh.sh para usar la app."
        )
