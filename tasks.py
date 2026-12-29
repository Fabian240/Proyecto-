import asyncio
import logging
import time

import accounts
import backup
import db
import dnsfilter
import monitor
import service
import shaper
from config import ADMIN_ID, BLOCK, SSH_ACCOUNTS

log = logging.getLogger(__name__)
INTERVAL = 60  # segundos
LIMIT_INTERVAL = 5
SHARE_CUTS = 3  # cortes en SHARE_WINDOW segundos para avisar de una cuenta compartida
SHARE_WINDOW = 600


async def check_expired(bot):
    names = []
    for user in db.due_users():
        if user["trial"]:
            try:
                service.remove(user)
            except accounts.AccountError:
                log.exception("No se pudo borrar la prueba %s", user["username"])
            continue
        if SSH_ACCOUNTS:
            try:
                accounts.disable(user["username"])
            except accounts.AccountError:
                # Sigue activo en el panel, así que se reintenta en la próxima vuelta.
                log.exception("No se pudo bloquear a %s", user["username"])
                continue
        db.set_status(user["id"], db.EXPIRED)
        names.append(user["username"])
    if bot is None:
        for name in names:
            log.info("Usuario vencido: %s", name)
        return
    # En bloques, para no superar el límite de longitud de Telegram.
    for i in range(0, len(names), 50):
        await bot.send_message(
            ADMIN_ID, "⌛ USUARIOS VENCIDOS\n\n" + "\n".join(names[i:i + 50])
        )


async def expiry_loop(bot):
    while True:
        try:
            await check_expired(bot)
        except Exception:
            log.exception("Fallo al revisar vencimientos")
        await asyncio.sleep(INTERVAL)


async def limit_loop():
    recent = {}  # usuario -> momentos en que se le cortó una conexión sobrante
    while True:
        try:
            for name in await asyncio.to_thread(accounts.enforce_limit):
                # Cambiar de wifi a datos corta una vez; expulsarse sin parar es compartir.
                now = time.monotonic()
                times = [t for t in recent.get(name, []) if now - t < SHARE_WINDOW] + [now]
                recent[name] = times
                if len(times) >= SHARE_CUTS:
                    monitor.sharing(name)
                    recent[name] = []
        except Exception:
            log.exception("Fallo al revisar conexiones")
        await asyncio.sleep(LIMIT_INTERVAL)


async def monitor_loop():
    rounds = 0
    while True:
        try:
            # La base de datos solo se toca desde este hilo.
            monitor.store(*await asyncio.to_thread(monitor.collect))
            if rounds % 12 == 0:
                service.check_quotas()
            if rounds % 720 == 0:
                service.check_expiring()
                monitor.prune()
                backup.daily()
        except Exception:
            log.exception("Fallo al medir el consumo")
        rounds += 1
        await asyncio.sleep(LIMIT_INTERVAL)


async def network_loop():
    """Velocidades y bloqueo por categorías. Primero escucha el DNS y luego se desvía hacia él."""
    while True:
        try:
            if BLOCK:
                await dnsfilter.start(BLOCK)
            await asyncio.to_thread(shaper.apply, shaper.speeds(), bool(BLOCK))
            return
        except Exception:
            log.exception("Fallo al aplicar velocidades y bloqueos")
        await asyncio.sleep(INTERVAL)


def loops(bot):
    network = [limit_loop(), monitor_loop(), network_loop()] if SSH_ACCOUNTS else []
    return [expiry_loop(bot)] + network


async def run_without_bot():
    """Servidor manejado solo desde la app: vence usuarios y limita conexiones."""
    log.info("Sin TOKEN de Telegram: el panel se maneja desde la app")
    await asyncio.gather(*loops(None))


async def start_tasks(app):
    app.bot_data["tasks"] = [asyncio.create_task(loop) for loop in loops(app.bot)]


async def stop_tasks(app):
    running = app.bot_data.pop("tasks", [])
    for task in running:
        task.cancel()
    await asyncio.gather(*running, return_exceptions=True)
