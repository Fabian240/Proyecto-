"""Velocidad máxima por usuario y desvío de DNS, dentro del cortafuegos de setup-ssh.sh."""
import pwd
import subprocess

import db

TABLE = "inet chomelo"
DNS_PORT = 5300


def speeds():
    """{uid: Mbps} de los usuarios con límite."""
    found = {}
    for user in db.get_users():
        if user["speed"]:
            try:
                found[pwd.getpwnam(user["username"]).pw_uid] = user["speed"]
            except KeyError:
                continue
    return found


def script(limits, dns):
    lines = [f"flush chain {TABLE} {c}" for c in ("limit_up", "limit_down", "dns_rules")]
    for uid, mbps in sorted(limits.items()):
        rate = mbps * 125  # kbytes por segundo
        limit = f"limit rate over {rate} kbytes/second burst {max(64, rate // 4)} kbytes drop"
        lines.append(f"add rule {TABLE} limit_up meta skuid {uid} {limit}")
        lines.append(f"add rule {TABLE} limit_down ct mark {uid} {limit}")
    if dns:
        for protocol in ("udp", "tcp"):
            lines.append(f"add rule {TABLE} dns_rules {protocol} dport 53 redirect to :{DNS_PORT}")
    return "\n".join(lines) + "\n"


def apply(limits, dns):
    subprocess.run(["nft", "-f", "-"], input=script(limits, dns), capture_output=True,
                   text=True, timeout=15, check=True)
