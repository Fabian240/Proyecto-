"""Modo SSH con las órdenes del sistema simuladas: no crea cuentas reales."""
import asyncio
import grp
import os
import pwd
import types

import pytest

import accounts
import bot
import db
import tasks
from conftest import in_days
from test_bot import run, uid

GID = 5000


@pytest.fixture
def system(monkeypatch):
    """Sistema falso: nombre -> (uid, gid), y registro de órdenes ejecutadas."""
    fake = types.SimpleNamespace(users={"root": (0, 0), "fabian": (1000, 1000)},
                                 commands=[], fail=None)

    def getpwnam(name):
        user_id, gid = fake.users[name]
        return types.SimpleNamespace(pw_uid=user_id, pw_gid=gid)

    def getgrnam(name):
        return types.SimpleNamespace(gr_gid={"chomelo": GID, "sudo": 27}[name])

    def run_command(args, input=None, **kwargs):
        fake.commands.append((args, input))
        if args[0] == fake.fail:
            return types.SimpleNamespace(returncode=1, stderr="fallo simulado")
        if args[0] == "useradd":
            fake.users[args[-1]] = (2000 + len(fake.users), GID)
        elif args[0] == "userdel":
            del fake.users[args[-1]]
        return types.SimpleNamespace(returncode=0, stderr="")

    monkeypatch.setattr(pwd, "getpwnam", getpwnam)
    monkeypatch.setattr(grp, "getgrnam", getgrnam)
    monkeypatch.setattr(accounts.subprocess, "run", run_command)
    monkeypatch.setattr(accounts.time, "sleep", lambda _: None)
    for module in (accounts, bot, tasks):
        monkeypatch.setattr(module, "SSH_ACCOUNTS", True)
    return fake


def create(monkeypatch, name="pepe"):
    return run(monkeypatch, ("cb", "create"), ("tx", name), ("tx", "buena1234"), ("tx", "7"))


def test_create_and_delete(monkeypatch, system):
    api = create(monkeypatch)
    assert "SSH: 203.0.113.1:22" in api.texts[-1]
    assert (("chpasswd",), "pepe:buena1234\n") in system.commands
    # La contraseña nunca va en los argumentos, que cualquiera ve con "ps"
    assert not any("buena1234" in " ".join(args) for args, _ in system.commands)
    bot.user_action("confirm", uid("pepe"))
    assert "pepe" not in system.users and db.count_users() == 0


@pytest.mark.parametrize("command", ["useradd", "chpasswd"])
def test_failed_creation_leaves_nothing(monkeypatch, system, command):
    system.fail = command
    assert "No se pudo crear" in create(monkeypatch).texts[-1]
    assert "pepe" not in system.users and db.count_users() == 0


def test_database_error_removes_account(monkeypatch, system):
    def broken(*args):
        raise db.UserExists

    monkeypatch.setattr(db, "create_user", broken)
    create(monkeypatch)
    assert "pepe" not in system.users


@pytest.mark.parametrize("name", ["root", "fabian", "sudo", "chomelo", "Pepe", "1ab", "a.b"])
def test_bad_names_rejected(system, name):
    with pytest.raises(accounts.AccountError):
        accounts.create(name, "buena1234", in_days(5))
    assert system.commands == []


def test_foreign_accounts_are_never_touched(system):
    db.create_user("fabian", "buena1234", in_days(5))
    for action in ("suspend", "renew", "reset", "confirm"):
        bot.user_action(action, uid("fabian"))
    assert system.commands == [] and db.count_users() == 0


def test_failed_suspend_is_not_reported_as_done(monkeypatch, system):
    create(monkeypatch)
    system.fail = "usermod"
    text, _ = bot.user_action("suspend", uid("pepe"))
    assert "No se pudo" in text and db.get_users()[0]["status"] == db.ACTIVE


def test_expiry_locks_and_retries(monkeypatch, system):
    create(monkeypatch)
    db.renew_user(uid("pepe"), in_days(-1))
    sent = []

    class Bot:
        async def send_message(self, chat, text):
            sent.append(text)

    system.fail = "usermod"
    asyncio.run(tasks.check_expired(Bot()))
    assert sent == [] and db.get_users()[0]["status"] == db.ACTIVE
    system.fail = None
    asyncio.run(tasks.check_expired(Bot()))
    assert len(sent) == 1 and db.get_users()[0]["status"] == db.EXPIRED
    assert (("usermod", "--expiredate", "1", "--", "pepe"), None) in system.commands


def test_renew_does_not_unlock_suspended(monkeypatch, system):
    create(monkeypatch)
    bot.user_action("suspend", uid("pepe"))
    system.commands.clear()
    bot.user_action("renew", uid("pepe"))
    assert system.commands == []


def test_old_user_gets_account_on_reset(system):
    db.create_user("vieja", "buena1234", in_days(5))
    assert "sin cuenta" in bot.user_action("user", uid("vieja"))[0]
    bot.user_action("reset", uid("vieja"))
    assert "vieja" in system.users


def test_requires_root(monkeypatch, system):
    monkeypatch.setattr(os, "geteuid", lambda: 1000)
    with pytest.raises(SystemExit):
        accounts.check_setup()
