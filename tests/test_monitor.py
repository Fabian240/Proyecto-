import json
import time

import pytest

import config
import db
import monitor
import panel
from conftest import in_days

NOW = 1_800_000_000


def add(name="ana"):
    db.create_user(name, "secreta123", in_days(5))
    return next(u["id"] for u in db.get_users() if u["username"] == name)


def rows():
    return [tuple(r) for r in db.conn.execute("SELECT user_id, hour, down, up FROM traffic")]


def test_usage_adds_only_what_is_new_and_survives_restarts():
    uid = add()
    monitor.store({"ana": (1000, 100)}, [], NOW)
    monitor.store({"ana": (1500, 100)}, [], NOW + 5)
    monitor.store({"ana": (1500, 100)}, [], NOW + 10)
    assert rows() == [(uid, NOW // 3600, 1500, 100)]
    monitor.store({"ana": (200, 10)}, [], NOW + 15)  # el cortafuegos empezó de cero
    assert rows() == [(uid, NOW // 3600, 1700, 110)]
    db.delete_user(uid)
    assert rows() == []


def test_days_follow_the_phone_timezone():
    uid = add()
    now = int(time.time())
    db.conn.execute("INSERT INTO traffic VALUES (?, ?, 5, 1)", (uid, now // 3600))
    db.conn.execute("INSERT INTO traffic VALUES (?, ?, 7, 1)", (uid, now // 3600 - 48))
    for tz in (0, 300, -540):
        days = monitor.daily(tz, 14, uid)
        assert len(days) == 14 and days[-1] == [5, 1] and sum(d[0] for d in days) == 12
        assert monitor.totals(tz, 1) == {uid: 6} and monitor.totals(tz, 30) == {uid: 14}


def test_events_group_by_hour():
    monitor.store({}, [("ana", "torrent", 6881, 4)], NOW)
    monitor.store({}, [("ana", "torrent", 6882, 2)], NOW + 60)
    monitor.store({}, [("ana", "other", 5060, 1)], NOW + 60)
    assert [(e["kind"], e["count"], e["notify"]) for e in monitor.events()] == [
        ("torrent", 6, True), ("other", 1, False)]
    monitor.store({}, [("ana", "torrent", 6881, 1)], NOW + 4000)
    assert len(monitor.events()) == 3 and len(monitor.events(after=2)) == 1


@pytest.mark.parametrize("port,local,kind", [
    (6881, False, "torrent"), (3333, False, "mining"), (25, False, "mail"),
    (6881, True, "internal"), (5060, False, "other")])
def test_kinds(port, local, kind):
    assert monitor.kind(port, local) == kind and kind in monitor.TEXTS


def test_reads_firewall(monkeypatch):
    def elem(value, **counter):
        return {"elem": {"val": value, "counter": {"packets": 0, "bytes": 0, **counter}}}

    table = {"nftables": [
        {"metainfo": {}}, {"table": {"name": "chomelo"}},
        {"set": {"name": "up", "elem": [elem(2001, bytes=10), elem(0, bytes=9)]}},
        {"set": {"name": "down", "elem": [elem(2001, bytes=900)]}},
        {"set": {"name": "denied", "elem": [elem({"concat": [2001, 6881]}, packets=3)]}},
        {"set": {"name": "denied_local"}}]}
    calls = []
    monkeypatch.setattr(monitor, "_names", lambda: {2001: "ana", 2002: "eva"})
    monkeypatch.setattr(monitor, "_nft", lambda *a: calls.append(a) or json.dumps(table))
    usage, attempts = monitor.collect()
    assert usage == {"ana": (900, 10), "eva": (0, 0)}
    assert attempts == [("ana", "torrent", 6881, 3)]
    assert calls[1] == ("delete", "element", "inet", "chomelo", "denied", "{ 2001 . 6881 }")


def test_address(monkeypatch, tmp_path):
    (tmp_path / ".env").write_text("TOKEN=\n")
    monkeypatch.setattr(config, "BASE_DIR", tmp_path)
    monkeypatch.setattr(panel, "get_ip", lambda: "203.0.113.5")
    monkeypatch.setattr(panel.socket, "getaddrinfo", lambda host, *a: [
        (0, 0, 0, "", ("203.0.113.5" if host == "vpn.mio.com" else "198.51.100.9", 0))])
    assert panel.run("address", '{"host":" VPN.mio.com "}')["ok"]
    assert (tmp_path / ".env").read_text() == "TOKEN=\nPUBLIC_HOST=vpn.mio.com\n"
    for bad in ("otro.com", "http://vpn.mio.com", "vpn.mio.com\nTOKEN=x", "a"):
        assert not panel.run("address", json.dumps({"host": bad}))["ok"]
    assert panel.run("address", '{"host":""}')["ok"]


def test_status_and_events_commands():
    uid = add()
    monitor.store({"ana": (1000, 100)}, [("ana", "mail", 25, 1)])
    data = panel.run("status", '{"tz":300}')["data"]
    assert data["users"][0]["today"] == 1100 and data["days"][-1] == [1000, 100]
    assert data["events"][0]["kind"] == "mail"
    assert panel.run("events", json.dumps({"after": data["lastEvent"]}))["data"]["events"] == []
    assert len(panel.run("usage", json.dumps({"id": uid}))["data"]["days"]) == 30
