import asyncio
import json
import subprocess
import sys
from pathlib import Path

import pytest

import config
import db
import panel
import tasks
from conftest import in_days
from test_ssh import system  # noqa: F401


def call(command, **data):
    return panel.run(command, json.dumps(data))


def test_full_cycle(system):  # noqa: F811
    made = call("create", name="pepe", days=7)["data"]
    assert len(made["password"]) == 12 and "pepe" in system.users
    user = db.get_users()[0]
    assert db.verify_password(made["password"], user["password"])
    assert call("suspend", id=user["id"])["ok"]
    assert db.get_user(user["id"])["status"] == db.SUSPENDED
    assert call("activate", id=user["id"])["ok"]
    assert call("renew", id=user["id"], days=15)["ok"]
    assert (panel.service.expiry_of(db.get_user(user["id"])) - db.now()).days in (21, 22)
    assert call("reset", id=user["id"])["data"]["password"] != made["password"]
    assert call("delete", id=user["id"])["ok"] and "pepe" not in system.users


@pytest.mark.parametrize("command,data", [
    ("create", {"name": "root", "days": 5}),
    ("create", {"name": "x; id", "days": 5}),
    ("create", {"name": "pepe", "days": 0}),
    ("create", {"name": "pepe", "days": "5"}),
    ("create", {"name": "pepe", "days": 5, "password": "corta"}),
    ("suspend", {"id": 999}), ("renew", {"id": True, "days": 5}), ("nada", {}),
])
def test_bad_requests(system, command, data):  # noqa: F811
    answer = call(command, **data)
    assert answer["ok"] is False and answer["error"]
    assert system.commands == [] and db.count_users() == 0


def test_duplicate_keeps_the_original_account(system):  # noqa: F811
    call("create", name="pepe", days=5)
    assert "ya existe" in call("create", name="pepe", days=5)["error"]
    assert "pepe" in system.users


def test_status_has_everything():
    db.create_user("ana", "secreta123", in_days(5))
    data = call("status")["data"]
    assert data["users"][0]["name"] == "ana" and data["users"][0]["left"] > 4 * 86400
    assert data["ports"] == {"ssh": "22", "http": "80", "ssl": "443"} and "password" not in str(data)


def test_limit_is_saved_once(monkeypatch, tmp_path):
    (tmp_path / ".env").write_text("TOKEN=\nMAX_CONNECTIONS=1\nSSH_PORT=22\n")
    monkeypatch.setattr(config, "BASE_DIR", tmp_path)
    monkeypatch.setattr(panel.subprocess, "run", lambda *a, **k: None)
    assert call("limit", limit=3)["ok"]
    assert (tmp_path / ".env").read_text() == "TOKEN=\nSSH_PORT=22\nMAX_CONNECTIONS=3\n"


def test_expiry_works_without_telegram():
    db.create_user("viejo", "secreta123", in_days(-1))
    asyncio.run(tasks.check_expired(None))
    assert db.get_users()[0]["status"] == db.EXPIRED


def test_app_mode_does_not_need_telegram_library():
    code = "import sys; sys.modules['telegram']=None; import panel, tasks, accounts, config"
    subprocess.run([sys.executable, "-c", code], check=True, cwd=Path(__file__).parent.parent)
