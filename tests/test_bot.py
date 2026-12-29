"""Recorre el bot completo con un Telegram simulado, sin red."""
import asyncio
import json

import pytest
from telegram import Update
from telegram.ext import ApplicationBuilder
from telegram.request import BaseRequest

import bot
import db
from conftest import in_days
import tasks

ADMIN = 111


class FakeTelegram(BaseRequest):
    read_timeout = 5

    def __init__(self):
        self.calls = []
        self.not_modified = False

    async def initialize(self):
        pass

    async def shutdown(self):
        pass

    async def do_request(self, url, method, request_data=None, **kwargs):
        name = url.split("/")[-1]
        params = request_data.parameters if request_data else {}
        if name == "getMe":
            result = {"id": 1, "is_bot": True, "first_name": "b", "username": "b"}
        elif name == "answerCallbackQuery":
            self.calls.append((name, params))
            result = True
        else:
            self.calls.append((name, params))
            if self.not_modified:
                return 400, json.dumps({
                    "ok": False, "error_code": 400,
                    "description": "Bad Request: message is not modified",
                }).encode()
            result = {"message_id": 1, "date": 0, "chat": {"id": 1, "type": "private"}}
        return 200, json.dumps({"ok": True, "result": result}).encode()

    @property
    def texts(self):
        return [p["text"] for _, p in self.calls if "text" in p]


def run(monkeypatch, *steps, user=ADMIN, chat="private", api=None):
    """Envía los pasos ('cb', datos) o ('tx', texto) y devuelve el Telegram falso."""
    api = api or FakeTelegram()
    monkeypatch.setattr(
        bot, "ApplicationBuilder",
        lambda: ApplicationBuilder().request(api).get_updates_request(api),
    )

    async def go():
        app = bot.build_bot()
        await app.initialize()
        for n, (kind, value) in enumerate(steps, 1):
            value = value() if callable(value) else value
            sender = {"id": user, "is_bot": False, "first_name": "x"}
            msg = {"message_id": n, "date": 1, "chat": {"id": user, "type": chat}}
            if kind == "cb":
                data = {"callback_query": {"id": "1", "from": sender, "message": msg,
                                           "chat_instance": "x", "data": value}}
            else:
                msg |= {"from": sender, "text": value}
                if value.startswith("/"):
                    msg["entities"] = [
                        {"type": "bot_command", "offset": 0, "length": len(value)}]
                data = {"message": msg}
            await app.process_update(Update.de_json({"update_id": n, **data}, app.bot))
        await app.shutdown()

    asyncio.run(go())
    return api


def uid(name="ana"):
    return next(u["id"] for u in db.get_users() if u["username"] == name)


def test_create_flow(monkeypatch):
    api = run(monkeypatch, ("tx", "/start"), ("cb", "create"),
              ("tx", "pepe"), ("tx", "AUTO"), ("tx", "30"))
    user = db.get_users()[0]
    shown = api.texts[-1].split("PASS: ")[1].split("\n")[0]
    assert user["username"] == "pepe" and user["status"] == db.ACTIVE
    assert len(shown) == 12 and shown not in user["password"]
    assert db.verify_password(shown, user["password"])


def test_create_rejects_bad_input_and_continues(monkeypatch):
    db.create_user("ana", "secreta123", in_days(5))
    run(monkeypatch, ("cb", "create"), ("tx", "a b"), ("tx", "ANA"), ("tx", "pepe"),
        ("tx", "corta"), ("tx", "buena1234"), ("tx", "-5"), ("tx", "0"),
        ("tx", "99999"), ("tx", "hola"), ("tx", "7"))
    assert [u["username"] for u in db.get_users()] == ["ana", "pepe"]


@pytest.mark.parametrize("exit_step", [("tx", "/cancel"), ("tx", "/start"), ("cb", "menu")])
def test_leaving_create_flow(monkeypatch, exit_step):
    run(monkeypatch, ("cb", "create"), ("tx", "pepe"), exit_step,
        ("tx", "buena1234"), ("tx", "7"))
    assert db.count_users() == 0


@pytest.mark.parametrize("user,chat", [(999, "private"), (ADMIN, "group")])
def test_unauthorized(monkeypatch, user, chat):
    db.create_user("ana", "secreta123", in_days(5))
    api = run(monkeypatch, ("tx", "/start"), ("cb", "users:0"),
              ("cb", f"confirm:{uid()}"), ("cb", "create"), ("tx", "pepe"),
              user=user, chat=chat)
    assert {name for name, _ in api.calls} == {"answerCallbackQuery"}
    assert db.count_users() == 1


def test_user_actions(monkeypatch):
    db.create_user("ana", "secreta123", in_days(5))
    i = uid()
    before = db.get_user(i)
    run(monkeypatch, ("cb", f"suspend:{i}"))
    assert db.get_user(i)["status"] == db.SUSPENDED
    run(monkeypatch, ("cb", f"activate:{i}"), ("cb", f"renew:{i}"))
    assert db.get_user(i)["status"] == db.ACTIVE
    assert db.get_user(i)["expire"] > before["expire"]
    api = run(monkeypatch, ("cb", f"reset:{i}"))
    password = api.texts[-1].split("CONTRASEÑA: ")[1].split("\n")[0]
    assert db.verify_password(password, db.get_user(i)["password"])
    run(monkeypatch, ("cb", f"delete:{i}"))
    assert db.count_users() == 1  # todavía pide confirmación
    api = run(monkeypatch, ("cb", f"confirm:{i}"), ("cb", f"renew:{i}"))
    assert db.count_users() == 0 and "ya no existe" in api.texts[-1]


def test_screens_and_paging(monkeypatch):
    for n in range(20):
        db.create_user(f"user{n:02}", "secreta123", in_days(5))
    api = run(monkeypatch, ("cb", "status"), ("cb", "active"), ("cb", "users:0"),
              ("cb", "users:2"), ("cb", "users:99"), ("cb", "delete"))
    assert "203.0.113.1" in api.texts[0] and "USUARIOS: 20" in api.texts[0] and "20" in api.texts[1]
    assert "1/3" in api.texts[2] and "3/3" in api.texts[3] and "3/3" in api.texts[4]
    assert "ELIMINAR" in api.texts[5]  # botón de un mensaje antiguo


def test_refresh_twice_is_not_an_error(monkeypatch):
    api = FakeTelegram()
    api.not_modified = True
    run(monkeypatch, ("cb", "menu"), api=api)
    assert "sendMessage" not in [name for name, _ in api.calls]


def test_expiry_notifies_once():
    class Bot:
        sent = []

        async def send_message(self, chat, text):
            self.sent.append((chat, text))

    db.create_user("ana", "secreta123", in_days(-1))
    db.create_user("viva", "secreta123", in_days(5))
    for _ in range(2):
        asyncio.run(tasks.check_expired(Bot()))
    assert len(Bot.sent) == 1 and Bot.sent[0][0] == ADMIN
    assert "ana" in Bot.sent[0][1] and "viva" not in Bot.sent[0][1]
    db.renew_user(uid(), in_days(30))
    assert db.get_user(uid())["status"] == db.ACTIVE


def test_activate_only_affects_that_user():
    for name in ("ana", "otro"):
        db.create_user(name, "secreta123", in_days(-1))
    ana, otro = db.get_users()
    db.set_status(ana["id"], db.SUSPENDED)
    text, _ = bot.user_action("activate", ana["id"])
    assert "renuévalo" in text
    assert db.get_user(ana["id"])["status"] == db.EXPIRED
    # "otro" lo debe vencer la tarea periódica, que es la que avisa al admin
    assert db.get_user(otro["id"])["status"] == db.ACTIVE
