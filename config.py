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
MAX_CONNECTIONS = int(os.getenv("MAX_CONNECTIONS", "").strip() or 1)
DB_PATH = os.getenv("DB_PATH", "").strip() or str(BASE_DIR / "saas.db")

try:
    ADMIN_ID = int(os.getenv("ADMIN_ID", "").strip() or 0)
except ValueError:
    ADMIN_ID = 0


def check_bot_config():
    """Detiene el arranque con un mensaje claro si falta configuración."""
    missing = []
    if not BOT_TOKEN:
        missing.append("TOKEN")
    if ADMIN_ID <= 0:
        missing.append("ADMIN_ID (numérico)")
    if missing:
        raise SystemExit(
            f"Falta configurar en {BASE_DIR / '.env'}: {', '.join(missing)}. "
            "Usa .env.example como plantilla."
        )
