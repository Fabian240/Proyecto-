import asyncio
import logging
import re
import secrets
import string
from datetime import datetime, timedelta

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

import accounts
import db
from config import (
    ADMIN_ID,
    BOT_TOKEN,
    HTTP_PORT,
    MAX_CONNECTIONS,
    SSH_ACCOUNTS,
    SSH_PORT,
    TLS_PORT,
)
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
        [button("📊 STATUS", "status"), button("📡 ACTIVE", "active")],
        [button("👤 USERS", "users:0"), button("➕ CREATE USER", "create")],
        [button("🗑 DELETE USER", "remove:0"), button("🔄 REFRESH", "menu")],
    ])


def ports_text():
    if not SSH_ACCOUNTS:
        return ""
    ports = [("SSH", SSH_PORT), ("HTTP", HTTP_PORT), ("SSL", TLS_PORT)]
    return " · ".join(f"{name} {port}" for name, port in ports if port)


def limit_text():
    return f"{MAX_CONNECTIONS} por usuario" if MAX_CONNECTIONS > 0 else "sin límite"


async def menu_screen():
    s = await asyncio.to_thread(get_stats)
    text = (
        f"🔥 PANEL VPS\n\n🌐 IP: {s['ip']}\n⚙️ CPU: {s['cpu']}%\n"
        f"🧠 RAM: {s['ram']}%\n💾 DISK: {s['disk']}%\n\n"
        f"👤 USUARIOS: {db.count_users()}\n"
        f"🟢 Activos: {db.count_users(db.ACTIVE)}\n"
        f"⛔ Suspendidos: {db.count_users(db.SUSPENDED)}\n"
        f"⌛ Vencidos: {db.count_users(db.EXPIRED)}\n"
    )
    if SSH_ACCOUNTS:
        online = await asyncio.to_thread(accounts.connections)
        text += (
            f"📡 Conectados: {len(online)}\n\n"
            f"🔌 PUERTOS: {ports_text()}\n🔒 CONEXIONES: {limit_text()}\n"
        )
    else:
        text += "\n🔌 Cuentas SSH: sin activar (setup-ssh.sh)\n"
    return f"{text}\n🕒 {db.now():%H:%M:%S} UTC", main_menu()


async def active_screen():
    text = f"📡 ACTIVE USERS: {db.count_users(db.ACTIVE)}"
    if SSH_ACCOUNTS:
        online = sorted((await asyncio.to_thread(accounts.connections)).items())
        text += f"\n\n🔌 CONECTADOS AHORA: {len(online)}\n"
        text += "\n".join(f"• {name} ({len(p)})" for name, p in online[:80])
        if len(online) > 80:
            text += f"\n... y {len(online) - 80} más"
    return text, main_menu()


def users_screen(page, listing="users", action="user"):
    total = db.count_users()
    pages = max(1, -(-total // PAGE_SIZE))
    page = min(page, pages - 1)

    keyboard = [
        [button(f"{ICONS.get(u['status'], '❔')} {u['username']}", f"{action}:{u['id']}")]
        for u in db.get_users(PAGE_SIZE, page * PAGE_SIZE)
    ]
    nav = []
    if page > 0:
        nav.append(button("◀", f"{listing}:{page - 1}"))
    if page < pages - 1:
        nav.append(button("▶", f"{listing}:{page + 1}"))
    if nav:
        keyboard.append(nav)
    keyboard.append([button("⬅ BACK", "menu")])

    title = "👤 USERS" if listing == "users" else "🗑 ELIGE A QUIÉN ELIMINAR"
    text = f"{title}: {total}\nPágina {page + 1}/{pages}" if total else "👤 No hay usuarios"
    return text, InlineKeyboardMarkup(keyboard)


def ssh_line(username):
    if not SSH_ACCOUNTS:
        return ""
    try:
        if accounts.exists(username):
            count = len(accounts.connections().get(username, []))
            return (f"\n🔌 PUERTOS: {ports_text()}"
                    f"\n📡 CONECTADO: {count} ({limit_text()})")
        return "\n🔌 SSH: sin cuenta (pulsa NUEVA CONTRASEÑA para crearla)"
    except accounts.AccountError as e:
        return f"\n⚠️ SSH: {e}"


def connection_help():
    """Datos que el cliente copia en HTTP Injector."""
    if not SSH_ACCOUNTS:
        return ""
    text = f"\n🔌 PUERTOS: {ports_text()}\n🔒 CONEXIONES: {limit_text()}"
    if HTTP_PORT:
        text += (
            f"\n\n📲 PAYLOAD (puerto {HTTP_PORT}):\n"
            f"GET / HTTP/1.1[crlf]Host: {get_ip()}[crlf]"
            "Upgrade: websocket[crlf]Connection: Upgrade[crlf][crlf]"
        )
    return text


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
        f"{ssh_line(user['username'])}"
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


def expiry_of(user):
    return datetime.fromisoformat(user["expire"])


def suspend(user):
    if SSH_ACCOUNTS:
        accounts.disable(user["username"])
    db.set_status(user["id"], db.SUSPENDED)
    return "⛔ Usuario suspendido"


def activate(user):
    # Si venció mientras estaba suspendido, no debe quedar activo.
    if expiry_of(user) <= db.now():
        db.set_status(user["id"], db.EXPIRED)
        return "⌛ Ya venció: renuévalo para activarlo"
    if SSH_ACCOUNTS:
        accounts.enable(user["username"], expiry_of(user))
    db.set_status(user["id"], db.ACTIVE)
    return "✅ Usuario activado"


def renew(user):
    # Suma días desde el vencimiento, o desde hoy si ya venció.
    expire = max(db.now(), expiry_of(user)) + timedelta(days=RENEW_DAYS)
    if SSH_ACCOUNTS and user["status"] != db.SUSPENDED:
        accounts.enable(user["username"], expire)
    db.renew_user(user["id"], expire)
    return f"✅ Renovado {RENEW_DAYS} días"


def reset(user):
    name, password = user["username"], gen_pass()
    if SSH_ACCOUNTS:
        if accounts.exists(name):
            accounts.set_password(name, password)
        else:
            # Usuario anterior a las cuentas SSH
            accounts.create(name, password, expiry_of(user))
            if user["status"] != db.ACTIVE:
                accounts.disable(name)
    db.set_password(user["id"], password)
    return f"🔑 NUEVA CONTRASEÑA: {password}\nGuárdala: no se volverá a mostrar."


def remove(user):
    # Una cuenta ajena al panel nunca se toca, pero su ficha sí se puede quitar.
    if SSH_ACCOUNTS and accounts.is_managed(user["username"]):
        accounts.delete(user["username"])
    db.delete_user(user["id"])


ACTIONS = {"suspend": suspend, "activate": activate, "renew": renew, "reset": reset}


def user_action(action, uid):
    user = db.get_user(uid)
    if user is None:
        text, keyboard = users_screen(0)
        return f"⚠️ Ese usuario ya no existe\n\n{text}", keyboard
    if action == "delete":
        return f"🗑 ¿Eliminar a {user['username']}?", InlineKeyboardMarkup([
            [button("✅ SÍ, ELIMINAR", f"confirm:{uid}")],
            [button("⬅ NO", f"user:{uid}")],
        ])
    try:
        if action == "confirm":
            remove(user)
            text, keyboard = users_screen(0)
            return f"🗑 {user['username']} eliminado\n\n{text}", keyboard
        note = ACTIONS[action](user) if action in ACTIONS else ""
    except accounts.AccountError as e:
        log.warning("Acción %s sobre %s: %s", action, user["username"], e)
        note = f"❌ No se pudo completar: {e}"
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
    text, keyboard = await menu_screen()
    await update.message.reply_text(text, reply_markup=keyboard)
    return ConversationHandler.END


async def buttons(update: Update, context: ContextTypes.DEFAULT_TYPE):
    q = update.callback_query
    await q.answer()
    context.user_data.clear()
    action, _, arg = q.data.partition(":")

    page = int(arg) if arg.isdigit() else 0
    if action == "active":
        screen = await active_screen()
    elif action == "users":
        screen = users_screen(page)
    elif action == "remove" or q.data == "delete":
        screen = users_screen(page, "remove", "delete")
    elif arg.isdigit():
        screen = user_action(action, int(arg))
    else:
        screen = await menu_screen()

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
    if SSH_ACCOUNTS:
        try:
            accounts.check_name(username)
        except accounts.AccountError as e:
            await update.message.reply_text(f"❌ {e}. Envía otro:")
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
    expire = db.now() + timedelta(days=days)
    try:
        if SSH_ACCOUNTS:
            accounts.create(username, password, expire)
        try:
            db.create_user(username, password, expire)
        except Exception:
            # No dejar una cuenta SSH que el panel no conoce.
            if SSH_ACCOUNTS:
                accounts.delete(username)
            raise
    except (accounts.AccountError, db.UserExists) as e:
        log.warning("No se pudo crear a %s: %s", username, e)
        reason = "ya existe" if isinstance(e, db.UserExists) else e
        await update.message.reply_text(
            f"❌ No se pudo crear {username}: {reason}", reply_markup=main_menu()
        )
        return ConversationHandler.END

    await update.message.reply_text(
        f"✅ USER CREATED\n\n👤 USER: {username}\n🔑 PASS: {password}\n"
        f"⏳ EXP: {days} días (hasta {expire:%Y-%m-%d %H:%M} UTC)\n"
        f"🌐 VPS IP: {get_ip()}{connection_help()}\n\n"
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
