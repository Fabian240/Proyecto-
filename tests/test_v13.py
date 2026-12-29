import asyncio
import json
import struct
import threading
import time
import urllib.error
import urllib.request
from datetime import timedelta
from http.server import BaseHTTPRequestHandler, HTTPServer, ThreadingHTTPServer

import pytest

import backup
import cloud
import db
import dnsfilter
import monitor
import panel
import service
import shaper
import tasks
import web
from conftest import in_days


def add(name="ana", days=30):
    db.create_user(name, "secreta123", in_days(days))
    return next(u["id"] for u in db.get_users() if u["username"] == name)


def spend(uid, gigas):
    with db.conn:
        db.conn.execute("INSERT OR REPLACE INTO traffic VALUES (?, ?, ?, 0)",
                        (uid, int(time.time()) // 3600, int(gigas * 10**9)))


def kinds():
    return sorted(e["kind"] for e in monitor.events())


def test_quota_suspends_warns_and_comes_back():
    uid = add()
    db.set_limits(uid, 10, 0)
    spend(uid, 8.5)
    service.check_quotas()
    service.check_quotas()
    assert db.get_user(uid)["status"] == db.ACTIVE and kinds() == ["quota80"]
    spend(uid, 10)
    service.check_quotas()
    assert (db.get_user(uid)["status"], db.get_user(uid)["reason"]) == (db.SUSPENDED, "quota")
    assert kinds() == ["quota", "quota80"]
    assert panel.run("limits", json.dumps({"id": uid, "quota": 20, "speed": 5}))["ok"]
    assert db.get_user(uid)["status"] == db.ACTIVE
    service.suspend(db.get_user(uid))
    service.check_quotas()
    assert db.get_user(uid)["status"] == db.SUSPENDED  # a mano no se reactiva solo


def test_panic_only_brings_back_its_own():
    a, b = add("ana"), add("eva")
    service.suspend(db.get_user(b))
    assert service.panic() == 1 and db.get_user(a)["status"] == db.SUSPENDED
    assert service.calm() == 1
    assert db.get_user(a)["status"] == db.ACTIVE and db.get_user(b)["status"] == db.SUSPENDED


def test_trial_is_deleted_and_renewing_keeps_it():
    assert panel.run("create", '{"name":"prueba","trial":true,"hours":2}')["ok"]
    assert not panel.run("create", '{"name":"otra","trial":true,"hours":48}')["ok"]
    user = db.get_users()[0]
    assert user["trial"] and service.expiry_of(user) <= db.now() + timedelta(hours=2)
    service.renew(user, 5)
    assert not db.get_user(user["id"])["trial"]
    uid = add("corta", -1)
    db.set_trial(uid)
    asyncio.run(tasks.check_expired(None))
    assert db.get_user(uid) is None


def test_expiring_is_told_once():
    add("ana", 2)
    add("eva", 9)
    service.check_expiring()
    service.check_expiring()
    assert [(e["name"], e["kind"]) for e in monitor.events()] == [("ana", "expiring")]


def test_shaper_script():
    text = shaper.script({2001: 10}, True)
    assert "limit_up meta skuid 2001 limit rate over 1250 kbytes/second" in text
    assert "limit_down ct mark 2001" in text and "udp dport 53 redirect to :5300" in text
    assert "add rule" not in shaper.script({}, False)


def query(name, number=7):
    labels = b"".join(bytes([len(p)]) + p.encode() for p in name.split("."))
    return struct.pack(">HHHHHH", number, 0x100, 1, 0, 0, 0) + labels + b"\0\0\1\0\1"


def test_dns_blocks_games_and_forwards_the_rest():
    async def ask(packet, servers):
        return b"reenviado"

    async def go(name):
        return await dnsfilter.answer(query(name), dnsfilter.GAMES, (), ask)

    assert asyncio.run(go("www.ejemplo.com")) == b"reenviado"
    assert asyncio.run(go("noroblox.com")) == b"reenviado"
    denied = asyncio.run(go("API.Roblox.com"))
    assert denied[:4] == b"\0\7\x81\x83" and denied[12:] == query("API.Roblox.com")[12:]
    for broken in (b"", b"x" * 13, query("a.com")[:14], b"\0" * 12 + b"\xc0\x0c"):
        assert asyncio.run(dnsfilter.answer(broken, set(), (), ask)) in (None, b"reenviado")


def test_backup_round_trip(monkeypatch, tmp_path):
    uid = add()
    db.set_limits(uid, 5, 3)
    service.suspend(db.get_user(uid))
    copy = panel.run("export", "{}")["data"]["users"]
    db.delete_user(uid)
    bad = [{**copy[0], "username": "x y"}, {**copy[0], "password": "plana"}, {}, None]
    assert backup.restore(copy + bad) == {"added": 1, "skipped": 4}
    user = db.get_users()[0]
    assert (user["status"], user["quota"], user["speed"]) == (db.SUSPENDED, 5, 3)
    assert db.verify_password("secreta123", user["password"])
    assert backup.restore(copy)["added"] == 0
    monkeypatch.setattr(backup, "FOLDER", tmp_path / "b")
    backup.daily()
    backup.daily()
    assert len(list((tmp_path / "b").iterdir())) == 1


@pytest.fixture
def online(monkeypatch, tmp_path):
    """Nube activada, con un servicio de correo falso."""
    sent = []

    class Mail(BaseHTTPRequestHandler):
        def do_POST(self):
            sent.append(json.loads(self.rfile.read(int(self.headers["Content-Length"]))))
            self.send_response(200 if self.headers["Authorization"] == "Bearer re_buena12345" else 401)
            self.end_headers()

        def log_message(self, *args):
            pass

    server = HTTPServer(("127.0.0.1", 0), Mail)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    monkeypatch.setattr(cloud, "MAIL_URL", f"http://127.0.0.1:{server.server_port}/")
    for name in ("FILE", "LINK_STATE", "CODE"):
        monkeypatch.setattr(cloud, name, tmp_path / name)
    cloud.save({"user": "Fabian", "salt": "c2Fs", "token": "a" * 64, "blob": "cifrado",
                "byPassword": "p", "byCode": "c"})
    yield sent
    server.shutdown()


def test_recovery_code(online):
    with pytest.raises(cloud.CloudError):
        cloud.send_code()  # todavía sin correo
    with pytest.raises(cloud.CloudError):
        cloud.mail({"email": "yo@gmail.com", "key": "re_mala1234567"})
    cloud.mail({"email": "yo@gmail.com", "key": "re_buena12345"})
    assert cloud.public()["mail"] == "yo@gmail.com" and "a" * 64 not in cloud.FILE.read_text()
    assert cloud.send_code() == {"to": "yo***@gmail.com"}
    code = online[-1]["text"].split("es ")[1][:9]
    for _ in range(4):
        with pytest.raises(cloud.CloudError):
            cloud.check_code("1")
    assert cloud.check_code(code) == {"blob": "cifrado", "byCode": "c"}
    with pytest.raises(cloud.CloudError):
        cloud.check_code(code)  # sirve una sola vez
    cloud.send_code()
    code = online[-1]["text"].split("es ")[1][:9]
    for _ in range(5):
        with pytest.raises(cloud.CloudError):
            cloud.check_code("1")
    with pytest.raises(cloud.CloudError):
        cloud.check_code(code)  # demasiados fallos
    cloud.send_code()
    with pytest.raises(cloud.CloudError, match="3 códigos"):
        cloud.send_code()


def test_web_login(online, monkeypatch):
    web.sessions.clear()
    web.failures.clear()
    monkeypatch.setattr(web, "run_panel", lambda d: {"hecho": d["command"]})
    server = ThreadingHTTPServer(("127.0.0.1", 0), web.Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()

    def post(action, data, ip="198.51.100.7", **headers):
        request = urllib.request.Request(
            f"http://127.0.0.1:{server.server_port}/vigia/api/{action}", json.dumps(data).encode(),
            {"X-Vigia": "1", "X-Vigia-IP": ip, **headers})
        try:
            with urllib.request.urlopen(request) as r:
                return r.status, json.loads(r.read()), r.headers.get("Set-Cookie")
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read()), None

    good = {"user": "fabian", "token": "a" * 64}
    assert post("panel", {"command": "status", "data": {}})[1]["code"] == "locked"
    assert post("salt", {"user": "FABIAN"})[1]["data"]["salt"] == "c2Fs"
    assert len(post("salt", {"user": "nadie"})[1]["data"]["salt"]) == 24
    assert post("login", good, **{"X-Vigia": "0"})[0] == 400
    code, _, cookie = post("login", good)
    assert code == 200 and "HttpOnly; Secure; SameSite=Strict" in cookie
    cookie = {"Cookie": cookie.split(";")[0]}
    assert post("panel", {"command": "status", "data": {}}, **cookie)[1]["data"] == {"hecho": "status"}
    assert post("profile", good)[1]["data"] == {"blob": "cifrado", "byPassword": "p"}
    for _ in range(8):
        assert post("login", {"user": "fabian", "token": "b"})[0] == 401
    assert post("login", good)[0] == 429 and post("login", good, ip="198.51.100.8")[0] == 200
    cloud.save({"user": "Fabian", "salt": "c2Fs", "token": "n" * 64, "blob": "x",
                "byPassword": "p", "byCode": "c"})
    assert post("panel", {"command": "status", "data": {}}, **cookie)[0] == 401
    server.shutdown()


def test_web_only_runs_safe_commands():
    for command in ("reboot", "key", "export", "address", "cloudoff", "mail", None):
        with pytest.raises(web.Denied):
            web.run_panel({"command": command, "data": {}})


def test_new_user_does_not_inherit_alerts():
    uid = add()
    db.set_limits(uid, 1, 0)
    spend(uid, 2)
    service.check_quotas()
    service.remove(db.get_user(uid))
    service.create("ana", "secreta123", in_days(3))
    assert monitor.events() == []
