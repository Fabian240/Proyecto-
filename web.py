#!/usr/bin/env python3
"""Panel web de Vigía. Solo escucha en local: tunnel.py le pasa lo que llega por HTTPS a /vigia/.

No responde nada útil mientras no se active la nube desde la app.
"""
import base64
import hashlib
import hmac
import json
import secrets
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import cloud
from config import BASE_DIR

PORT = 8010
SESSION_SECONDS = 12 * 3600
MAX_BODY = 65536
FILES = {"": ("index.html", "text/html"), "style.css": ("style.css", "text/css"),
         **{f: (f, "text/javascript") for f in ("app.js", "home.js", "live.js", "vivo.js", "musica.js", "nuevas.js", "qr.js", "web.js", "words.js")},
         **{f"fonts/{f}.woff2": (f"fonts/{f}.woff2", "font/woff2") for f in ("figtree",)}}
# Lo delicado (llaves, nube, reinicio, copias, direcciones) solo se maneja desde la app.
COMMANDS = {"status", "create", "renew", "suspend", "activate", "reset", "delete", "usage",
            "events", "limits", "panic", "calm"}
CSP = ("default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self'; "
       "connect-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'")
SECRET = secrets.token_bytes(32)
sessions = {}  # huella del testigo -> (vence, huella de la contraseña con la que se entró)
failures = {}  # IP -> [momentos]
mutex = threading.Lock()


class Denied(Exception):
    def __init__(self, code, text):
        super().__init__(text)
        self.code = code


def slow_down(address):
    """Máximo 8 fallos cada 15 minutos por dirección."""
    with mutex:
        now = time.monotonic()
        for ip in [ip for ip, times in failures.items() if now - times[-1] > 900]:
            del failures[ip]
        if len([t for t in failures.get(address, []) if now - t < 900]) >= 8:
            raise Denied(429, "Demasiados intentos. Espera 15 minutos.")


def failed(address):
    with mutex:
        failures.setdefault(address, []).append(time.monotonic())


def salt(data):
    saved = cloud.load()
    user = str(data.get("user", ""))
    if saved.get("token") and hmac.compare_digest(user.lower().encode(), saved["user"].lower().encode()):
        return {"salt": saved["salt"]}
    # Mismo aspecto para un usuario que no existe, para no delatar cuál es el bueno.
    fake = hmac.new(SECRET, user.lower().encode(), hashlib.sha256).digest()[:16]
    return {"salt": base64.b64encode(fake).decode()}


def login(data, address):
    slow_down(address)
    saved = cloud.load()
    token, user = str(data.get("token", "")), str(data.get("user", ""))
    good = bool(saved.get("token")) and hmac.compare_digest(cloud.digest(token), saved["token"])
    if not good or user.lower() != saved["user"].lower():
        failed(address)
        raise Denied(401, "Usuario o contraseña incorrectos")
    return saved


def run_panel(data):
    command = data.get("command")
    if command not in COMMANDS or not isinstance(data.get("data"), dict):
        raise Denied(403, "Eso solo se puede hacer desde la app")
    result = subprocess.run([sys.executable, str(BASE_DIR / "panel.py"), command],
                            input=json.dumps(data["data"]), capture_output=True, text=True, timeout=60)
    answer = json.loads(result.stdout)
    if not answer["ok"]:
        raise Denied(400, answer["error"])
    if command == "status":
        answer["data"]["cloud"] = {}
    return answer["data"]


class Handler(BaseHTTPRequestHandler):
    server_version, sys_version = "Vigia", ""
    timeout = 30

    def log_message(self, *args):
        pass

    def reply(self, code, body, kind="application/json", cookie=None):
        self.send_response(code)
        for name, value in (("Content-Type", kind + "; charset=utf-8"), ("Content-Length", len(body)),
                            ("Content-Security-Policy", CSP), ("X-Content-Type-Options", "nosniff"),
                            ("Referrer-Policy", "no-referrer"), ("Cache-Control", "no-store"),
                            ("Strict-Transport-Security", "max-age=2592000")):
            self.send_header(name, str(value))
        if cookie is not None:
            self.send_header("Set-Cookie", f"vigia={cookie}; Path=/vigia/; HttpOnly; Secure; SameSite=Strict")
        self.end_headers()
        self.wfile.write(body)

    def session(self):
        for part in self.headers.get("Cookie", "").split(";"):
            name, _, value = part.strip().partition("=")
            if name == "vigia" and value:
                key = cloud.digest(value)
                with mutex:
                    found = sessions.get(key)
                # Cambiar la contraseña o apagar la nube cierra todas las sesiones.
                if found and found[0] > time.time() and found[1] == cloud.load().get("token"):
                    return key
        return None

    def do_GET(self):
        path = self.path.split("?")[0]
        if path == "/vigia":
            self.send_response(301)
            self.send_header("Location", "/vigia/")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        file = FILES.get(path.removeprefix("/vigia/"))
        if not file or not cloud.load().get("token"):
            self.reply(404, b"No encontrado", "text/plain")
            return
        self.reply(200, (BASE_DIR / "web" / file[0]).read_bytes(), file[1])

    def do_POST(self):
        address = self.headers.get("X-Vigia-IP", "")
        cookie = None
        try:
            size = int(self.headers.get("Content-Length") or 0)
            # La cabecera propia impide que otra página use la sesión abierta.
            if not 0 < size <= MAX_BODY or self.headers.get("X-Vigia") != "1":
                raise Denied(400, "Petición no válida")
            data = json.loads(self.rfile.read(size))
            if not isinstance(data, dict):
                raise Denied(400, "Petición no válida")
            action = self.path.removeprefix("/vigia/api/")
            if action == "salt":
                answer = salt(data)
            elif action == "login":
                saved = login(data, address)
                cookie = secrets.token_urlsafe(32)
                with mutex:
                    for key in [k for k, v in sessions.items() if v[0] < time.time()]:
                        del sessions[key]
                    sessions[cloud.digest(cookie)] = (time.time() + SESSION_SECONDS, saved["token"])
                answer = {"user": saved["user"]}
            elif action == "profile":
                saved = login(data, address)
                answer = {"blob": saved["blob"], "byPassword": saved["byPassword"]}
            elif action == "recover":
                slow_down(address)
                failed(address)  # cuenta como intento, para que no lo usen de spam
                if str(data.get("user", "")).lower() != cloud.load().get("user", "").lower():
                    raise Denied(400, "No hay una nube con ese usuario")
                answer = cloud.send_code()
            elif action == "recovered":
                slow_down(address)
                failed(address)
                answer = cloud.check_code(str(data.get("code", "")))
            elif action == "session":
                answer = {"open": self.session() is not None, "user": cloud.load().get("user", "")
                          if self.session() else ""}
            elif action == "logout":
                key = self.session()
                with mutex:
                    sessions.pop(key, None)
                answer, cookie = {}, ""
            elif action == "panel":
                if not self.session():
                    raise Denied(401, "Vigía está bloqueada")
                answer = run_panel(data)
            else:
                raise Denied(404, "No encontrado")
            code, body = 200, {"ok": True, "data": answer}
        except Denied as e:
            code, body = e.code, {"ok": False, "error": str(e),
                                  "code": "locked" if e.code == 401 and self.path.endswith("panel") else "server"}
        except cloud.CloudError as e:
            code, body = 400, {"ok": False, "error": str(e), "code": "server"}
        except (ValueError, KeyError, OSError, subprocess.SubprocessError):
            code, body = 500, {"ok": False, "error": "Fallo del servidor", "code": "server"}
        self.reply(code, json.dumps(body).encode(), cookie=cookie)


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
