import sqlite3
from datetime import datetime, timedelta

import pytest
from fastapi.testclient import TestClient

import api
import config
import db
from conftest import in_days


def test_duplicate_user():
    db.create_user("ana", "secreta123", in_days(5))
    with pytest.raises(db.UserExists):
        db.create_user("Ana", "secreta123", in_days(5))


def test_migrates_old_database(tmp_path):
    path = tmp_path / "saas.db"
    old = sqlite3.connect(path)
    old.execute("CREATE TABLE users (username TEXT, password TEXT, expire TEXT, status TEXT)")
    future = (datetime.now() + timedelta(days=9)).isoformat()
    old.executemany("INSERT INTO users VALUES (?, ?, ?, ?)", [
        ("ana", "clave-vieja", future, "ACTIVE"),
        ("ana", "clave-nueva", future, "ACTIVE"),
        ("rota", "x", "no-es-fecha", "ACTIVE"),
    ])
    old.commit()
    old.close()

    db.connect(path).close()
    conn = db.connect(path)  # la segunda vez no migra de nuevo
    rows = conn.execute("SELECT * FROM users ORDER BY id").fetchall()
    assert [r["username"] for r in rows] == ["ana", "rota"]
    assert db.verify_password("clave-nueva", rows[0]["password"])
    left = datetime.fromisoformat(rows[0]["expire"]) - db.now()
    assert timedelta(days=8, hours=23) < left <= timedelta(days=9)
    assert b"clave-" not in path.read_bytes()

    backups = list(tmp_path.glob("*.bak"))
    assert len(backups) == 1 and backups[0].stat().st_mode & 0o777 == 0o600
    assert sqlite3.connect(backups[0]).execute("SELECT COUNT(*) FROM users").fetchone()[0] == 3


def test_api_key(monkeypatch):
    client = TestClient(api.app)
    assert client.get("/").json() == {"status": "online"}
    assert client.get("/status").status_code == 401
    ok = client.get("/status", headers={"X-API-Key": "clave"})
    assert ok.status_code == 200 and ok.json()["ip"] == "203.0.113.1"
    monkeypatch.setattr(config, "API_KEY", "")
    assert client.get("/status").status_code == 503
