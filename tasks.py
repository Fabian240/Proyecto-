import asyncio
import logging

import accounts
import db
from config import ADMIN_ID, SSH_ACCOUNTS

log = logging.getLogger(__name__)
INTERVAL = 60  # segundos
LIMIT_INTERVAL = 5


async def check_expired(bot):
    names = []
    for user in db.due_users():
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
    while True:
        try:
            await asyncio.to_thread(accounts.enforce_limit)
        except Exception:
            log.exception("Fallo al revisar conexiones")
        await asyncio.sleep(LIMIT_INTERVAL)


def loops(bot):
    return [expiry_loop(bot)] + ([limit_loop()] if SSH_ACCOUNTS else [])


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
