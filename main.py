import logging

from telegram import Update

from accounts import check_setup
from bot import build_bot
from config import check_bot_config

if __name__ == "__main__":
    logging.basicConfig(
        format="%(asctime)s %(levelname)s %(name)s: %(message)s", level=logging.INFO
    )
    # httpx registra cada URL, y la URL de Telegram contiene el token.
    logging.getLogger("httpx").setLevel(logging.WARNING)

    check_bot_config()
    check_setup()
    build_bot().run_polling(
        allowed_updates=[Update.MESSAGE, Update.CALLBACK_QUERY]
    )
