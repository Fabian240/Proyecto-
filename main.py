import asyncio
import logging

from accounts import check_setup
from config import BOT_TOKEN, check_bot_config

if __name__ == "__main__":
    logging.basicConfig(
        format="%(asctime)s %(levelname)s %(name)s: %(message)s", level=logging.INFO
    )
    # httpx registra cada URL, y la URL de Telegram contiene el token.
    logging.getLogger("httpx").setLevel(logging.WARNING)

    check_bot_config()
    check_setup()
    if BOT_TOKEN:
        # Se importa aquí para que sin bot no haga falta instalar la librería.
        from telegram import Update

        from bot import build_bot

        build_bot().run_polling(allowed_updates=[Update.MESSAGE, Update.CALLBACK_QUERY])
    else:
        from tasks import run_without_bot

        asyncio.run(run_without_bot())
