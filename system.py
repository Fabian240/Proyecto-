import socket

import psutil

from config import PUBLIC_IP


def get_ip():
    if PUBLIC_IP:
        return PUBLIC_IP
    # connect() en UDP no envía nada: solo hace que el sistema elija la IP de salida.
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        try:
            s.connect(("8.8.8.8", 80))
            return s.getsockname()[0]
        except OSError:
            return "desconocida"


def get_stats():
    """Bloquea ~0,3 s para medir la CPU; desde async, usar asyncio.to_thread."""
    return {
        "ip": get_ip(),
        "cpu": psutil.cpu_percent(interval=0.3),
        "ram": psutil.virtual_memory().percent,
        "disk": psutil.disk_usage("/").percent,
    }
