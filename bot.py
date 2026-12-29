import asyncio
import logging
import re
import secrets
import string
from datetime import datetime

from telegram import InlineKeyboardButton, InlineKeyboardMarkup, Update
from telegram.error import BadRequest
from telegram.ext import (
    ApplicationBuilder,
    ApplicationHandlerStop,
    CallbackQueryHandler,
    CommandHandler,
    ContextTypes,
    ConversationHandler,
    MessageHandler,
    TypeHandler,
    filters,
)

import db
from config import ADMIN_ID, BOT_TOKEN
from system import get_ip, get_stats
from tasks import start_tasks, stop_tasks

log = logging.getLogger(__name__)

USERNAME, PASSWORD, DAYS = range(3)

PAGE_SIZE = 8
MAX_DAYS = 3650
RENEW_DAYS = 30
USERNAME_RE = re.compile(r"[A-Za-z0-9_.-]{3,32}")
PASSWORD_RE = re.compile(r"[!-~]{8,64}")  # ASCII visible, sin espacios
ICONS = {db.ACTIVE: "🟢", db.SUSPENDED: "⛔", db.EXPIRED: "⌛"}


def gen_pass(length=12):
    alphabet = string.ascii_letters + string.digits
    return "".join(secrets.choice(alphabet) for _ in range(length))


def button(text, data):
    return InlineKeyboardButton(text, callback_data=data)


# =====================
# ACCESO
# =====================
async def admin_only(update: Update, context: ContextTypes.DEFAULT_TYPE):
    """Se ejecuta antes que todo: solo pasa el admin, en su chat privado."""
    user, chat = update.effective_user, update.effective_chat
    if user and user.id == ADMIN_ID and chat and chat.type == "private":
        return
    if update.callback_query:
        await update.callback_query.answer("⛔ No autorizado")
    raise ApplicationHandlerStop


# =====================
# PANTALLAS (texto, teclado)
# =====================
def main_menu():
    return InlineKeyboardMarkup([
        [button("📊 STATUS", "status")],
        [button("👤 USERS", "users:0")],
        [button("➕ CREATE USER", "create")],
        [button("📡 ACTIVE", "active")],
        [button("🔄 REFRESH", "menu")],
    ])


def menu_screen():
    return "🔥 SAAS HOSTING PANEL ONLINE", main_menu()


def users_screen(page):
    total = db.count_users()
    pages = max(1, -(-total // PAGE_SIZE))
    page = min(page, pages - 1)

    keyboard = [
        [button(f"{ICONS.get(u['status'], '❔')} {u['username']}", f"user:{u['id']}")]
        for u in db.get_users(PAGE_SIZE, page * PAGE_SIZE)
    ]
    nav = []
    if page > 0:
        nav.append(button("◀", f"users:{page - 1}"))
    if page < pages - 1:
        nav.append(button("▶", f"users:{page + 1}"))
    if nav:
        keyboard.append(nav)
    keyboard.append([button("⬅ BACK", "menu")])

    text = f"👤 USERS: {total}\nPágina {page + 1}/{pages}" if total else "👤 No hay usuarios"
    return text, InlineKeyboardMarkup(keyboard)


def user_screen(user, note=""):
    uid = user["id"]
    expire = datetime.fromisoformat(user["expire"])
    days = max(0, (expire - db.now()).days)
    text = (
        f"{note}\n\n" if note else ""
    ) + (
        f"👤 USER: {user['username']}\n"
        f"{ICONS.get(user['status'], '❔')} STATUS: {user['status']}\n"
        f"⏳ EXP: {expire:%Y-%m-%d %H:%M} UTC ({days} días)"
    )
    keyboard = [[button(f"⏳ RENOVAR +{RENEW_DAYS} DÍAS", f"renew:{uid}")]]
    if user["status"] == db.ACTIVE:
        keyboard.append([button("⛔ SUSPENDER", f"suspend:{uid}")])
    elif user["status"] == db.SUSPENDED:
        keyboard.append([button("🟢 ACTIVAR", f"activate:{uid}")])
    keyboard += [
        [button("🔑 NUEVA CONTRASEÑA", f"reset:{uid}")],
        [button("🗑 ELIMINAR", f"delete:{uid}")],
        [button("⬅ BACK", "users:0")],
    ]
    return text, InlineKeyboardMarkup(keyboard)


def user_action(action, uid):
    user = db.get_user(uid)
    if user is None:
        text, keyboard = users_screen(0)
        return f"⚠️ Ese usuario ya no existe\n\n{text}", keyboard

    note = ""
    if action == "delete":
        return f"🗑 ¿Eliminar a {user['username']}?", InlineKeyboardMarkup([
            [button("✅ SÍ, ELIMINAR", f"confirm:{uid}")],
            [button("⬅ NO", f"user:{uid}")],
        ])
    if action == "confirm":
        db.delete_user(uid)
        text, keyboard = users_screen(0)
        return f"🗑 {user['username']} eliminado\n\n{text}", keyboard
    if action == "suspend":
        db.set_status(uid, db.SUSPENDED)
        note = "⛔ Usuario suspendido"
    elif action == "activate":
        # Si venció mientras estaba suspendido, no debe quedar activo.
        if datetime.fromisoformat(user["expire"]) <= db.now():
            db.set_status(uid, db.EXPIRED)
            note = "⌛ Ya venció: renuévalo para activarlo"
        else:
            db.set_status(uid, db.ACTIVE)
            note = "✅ Usuario activado"
    elif action == "renew":
        db.renew_user(uid, RENEW_DAYS)
        note = f"✅ Renovado {RENEW_DAYS} días"
    elif action == "reset":
        password = gen_pass()
        db.set_password(uid, password)
        note = f"🔑 NUEVA CONTRASEÑA: {password}\nGuárdala: no se volverá a mostrar."
    return user_screen(db.get_user(uid), note)


# =====================
# MENÚ Y BOTONES
# =====================
async def show(query, text, keyboard=None):
    try:
        await query.edit_message_text(text, reply_markup=keyboard)
    except BadRequest as e:
        # Telegram da error si el mensaje queda igual (p. ej. REFRESH dos veces).
        if "not modified" not in str(e).lower():
            raise


async def start(update: Update, context: ContextTypes.DEFAULT_TYPE):
    context.user_data.clear()
    text, keyboard = menu_screen()
    await update.message.reply_text(text, reply_markup=keyboard)
    return ConversationHandler.END


async def buttons(update: Update, context: ContextTypes.DEFAULT_TYPE):
    q = update.callback_query
    await q.answer()
    context.user_data.clear()
    action, _, arg = q.data.partition(":")

    if action == "status":
        s = await asyncio.to_thread(get_stats)
        screen = (
            f"🖥 VPS STATUS\n\n🌐 IP: {s['ip']}\n⚙️ CPU: {s['cpu']}%\n"
            f"🧠 RAM: {s['ram']}%\n💾 DISK: {s['disk']}%",
            main_menu(),
        )
    elif action == "active":
        screen = f"📡 ACTIVE USERS: {db.count_users(db.ACTIVE)}", main_menu()
    elif action == "users":
        screen = users_screen(int(arg) if arg.isdigit() else 0)
    elif arg.isdigit():
        screen = user_action(action, int(arg))
    else:
        screen = menu_screen()

    await show(q, *screen)
    return ConversationHandler.END


# =====================
# CREAR USUARIO
# =====================
async def create_start(update: Update, context: ContextTypes.DEFAULT_TYPE):
    await update.callback_query.answer()
    context.user_data.clear()
    await show(update.callback_query, "👤 Envía USERNAME (/cancel para salir):")
    return USERNAME


async def create_username(update: Update, context: ContextTypes.DEFAULT_TYPE):
    username = update.message.text.strip()
    if not USERNAME_RE.fullmatch(username):
        await update.message.reply_text(
            "❌ Usa de 3 a 32 letras, números, punto, guion o guion bajo:"
        )
        return USERNAME
    if db.user_exists(username):
        await update.message.reply_text("❌ Ese usuario ya existe. Envía otro:")
        return USERNAME

    context.user_data["username"] = username
    await update.message.reply_text("🔑 PASSWORD (o escribe AUTO):")
    return PASSWORD


async def create_password(update: Update, context: ContextTypes.DEFAULT_TYPE):
    password = update.message.text.strip()
    if password.lower() == "auto":
        password = gen_pass()
    elif not PASSWORD_RE.fullmatch(password):
        await update.message.reply_text(
            "❌ Usa de 8 a 64 caracteres, sin espacios ni acentos (o AUTO):"
        )
        return PASSWORD

    context.user_data["password"] = password
    await update.message.reply_text("⏳ DÍAS DE EXPIRACIÓN:")
    return DAYS


async def create_days(update: Update, context: ContextTypes.DEFAULT_TYPE):
    text = update.message.text.strip()
    if not re.fullmatch(r"[0-9]{1,4}", text) or not 1 <= int(text) <= MAX_DAYS:
        await update.message.reply_text(f"❌ Envía un número entre 1 y {MAX_DAYS}:")
        return DAYS

    days = int(text)
    username = context.user_data["username"]
    password = context.user_data["password"]
    context.user_data.clear()
    try:
        db.create_user(username, password, days)
    except db.UserExists:
        await update.message.reply_text(
            "❌ Ese usuario ya existe.", reply_markup=main_menu()
        )
        return ConversationHandler.END

    await update.message.reply_text(
        f"✅ USER CREATED\n\n👤 USER: {username}\n🔑 PASS: {password}\n"
        f"⏳ EXP: {days} días\n🌐 VPS IP: {get_ip()}\n\n"
        "Guarda la contraseña: no se volverá a mostrar.",
        reply_markup=main_menu(),
    )
    return ConversationHandler.END


async def cancel(update: Update, context: ContextTypes.DEFAULT_TYPE):
    context.user_data.clear()
    await update.message.reply_text("❌ CANCELLED", reply_markup=main_menu())
    return ConversationHandler.END


# =====================
# ERRORES
# =====================
async def on_error(update, context: ContextTypes.DEFAULT_TYPE):
    log.error("Error procesando una actualización", exc_info=context.error)
    if isinstance(update, Update) and update.effective_chat:
        await context.bot.send_message(
            update.effective_chat.id, "⚠️ Error interno. Revisa los logs."
        )


# =====================
# BUILD BOT
# =====================
def build_bot():
    app = (
        ApplicationBuilder()
        .token(BOT_TOKEN)
        .post_init(start_tasks)
        .post_stop(stop_tasks)
        .build()
    )

    app.add_handler(TypeHandler(Update, admin_only), group=-1)

    text = filters.TEXT & ~filters.COMMAND
    # Va antes que el manejador general; si no, este se queda con "create".
    app.add_handler(ConversationHandler(
        entry_points=[CallbackQueryHandler(create_start, pattern="^create$")],
        states={
            USERNAME: [MessageHandler(text, create_username)],
            PASSWORD: [MessageHandler(text, create_password)],
            DAYS: [MessageHandler(text, create_days)],
        },
        # Cualquier otro botón o /start abandona la creación a medias.
        fallbacks=[
            CommandHandler("cancel", cancel),
            CommandHandler("start", start),
            CallbackQueryHandler(buttons),
        ],
        allow_reentry=True,
        per_message=False,
    ))
    app.add_handler(CallbackQueryHandler(buttons))
    app.add_handler(CommandHandler("start", start))
    app.add_handler(CommandHandler("cancel", cancel))
    app.add_error_handler(on_error)
    return app
