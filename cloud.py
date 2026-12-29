"""Perfil en la nube: copia cifrada, enlace seguro y recuperación por correo.

El servidor nunca puede leer el perfil: llega cifrado con una llave que solo se abre con
la contraseña o con el código de papel, y ninguno de los dos se guarda aquí.
"""
import hashlib
import hmac
import json
import os
import re
import secrets
import subprocess
import time
import urllib.error
import urllib.request

import config
from system import get_ip

FILE = config.BASE_DIR / "cloud.json"
LINK_STATE = config.BASE_DIR / "link.state"
CODE = config.BASE_DIR / "recover.json"
MAIL_URL = os.getenv("MAIL_URL", "https://api.resend.com/emails")
CODE_SECONDS = 600
FIELDS = {"user": 60, "salt": 64, "token": 64, "blob": 2_000_000, "byPassword": 2000, "byCode": 2000}


class CloudError(Exception):
    """Fallo con un mensaje para mostrar."""


def _write(path, data):
    temporary = path.with_suffix(".tmp")
    with open(os.open(temporary, os.O_CREAT | os.O_TRUNC | os.O_WRONLY, 0o600), "w") as file:
        json.dump(data, file)
    temporary.replace(path)


def _read(path):
    try:
        return json.loads(path.read_text())
    except (OSError, ValueError):
        return {}


def load():
    return _read(FILE)


def host():
    # sslip.io da gratis un nombre a cada IP, para poder tener certificado sin comprar dominio.
    return config.PUBLIC_HOST or get_ip().replace(".", "-") + ".sslip.io"


def url():
    port = "" if config.TLS_PORT == "443" else f":{config.TLS_PORT}"
    return f"https://{host()}{port}/vigia/"


def public():
    data = load()
    state = LINK_STATE.read_text().strip() if LINK_STATE.exists() else ""
    if state == "running" and time.time() - LINK_STATE.stat().st_mtime > 900:
        state = "failed"
    return {"on": bool(data.get("token")), "link": state,
            "url": url() if state == "done" else "", "mail": data.get("email", "")}


def digest(token):
    # El token ya sale de 210 000 vueltas de PBKDF2 en el teléfono o el navegador.
    return hashlib.sha256(token.encode()).hexdigest()


def save(data):
    current = load()
    for name, size in FIELDS.items():
        value = data.get(name)
        if not isinstance(value, str) or not 0 < len(value) <= size:
            raise CloudError("El perfil llegó incompleto")
        current[name] = digest(value) if name == "token" else value
    _write(FILE, current)
    return public()


def off(data):
    for path in (FILE, CODE):
        path.unlink(missing_ok=True)
    return public()


def link(data):
    """Pide el certificado en segundo plano. Hace falta el puerto 80 para comprobar el dominio."""
    if config.HTTP_PORT != "80":
        raise CloudError("El puerto 80 lo usa otro programa y hace falta para el enlace seguro")
    name = host()
    if not re.fullmatch(r"[a-z0-9.-]{4,253}", name):
        raise CloudError("No pude saber la dirección pública del servidor")
    LINK_STATE.write_text("running")
    hook = config.BASE_DIR / "certificate.sh"
    hook.write_text(
        "#!/bin/sh\nset -e\n"
        "cp /etc/letsencrypt/live/vigia/fullchain.pem /etc/chomelo/tls.crt\n"
        "install -m 640 -o root -g chomelo-proxy /etc/letsencrypt/live/vigia/privkey.pem "
        "/etc/chomelo/tls.key\nsystemctl reload chomelo-tunnel\n")
    hook.chmod(0o700)
    command = (
        "export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=a; "
        "if { command -v certbot || { apt-get -o DPkg::Lock::Timeout=300 update -q && "
        "apt-get -o DPkg::Lock::Timeout=300 install -y -q certbot; }; } > link.log 2>&1 && "
        "certbot certonly --webroot -w /etc/chomelo/acme --cert-name vigia "
        f"-d {name} --non-interactive --agree-tos --register-unsafely-without-email "
        "--keep-until-expiring --renew-with-new-domains --deploy-hook ./certificate.sh >> link.log 2>&1 && ./certificate.sh "
        ">> link.log 2>&1; then echo done > link.state; else echo failed > link.state; fi")
    command = command.replace("./certificate.sh", str(hook))
    subprocess.Popen(["bash", "-c", command], start_new_session=True, cwd=config.BASE_DIR,
                     stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return public()


# ---------- Correo ----------
def _send(email, key, subject, text):
    body = json.dumps({"from": "Vigia <onboarding@resend.dev>", "to": [email],
                       "subject": subject, "text": text}).encode()
    request = urllib.request.Request(MAIL_URL, body, {
        "Authorization": f"Bearer {key}", "Content-Type": "application/json",
        "User-Agent": "Vigia/1.3"})
    try:
        urllib.request.urlopen(request, timeout=20).close()
    except urllib.error.HTTPError as e:
        reason = {401: "la clave no es válida", 403: "usa el mismo correo con el que abriste la cuenta de Resend"}
        raise CloudError("No se pudo enviar el correo: " + reason.get(e.code, f"error {e.code}"))
    except OSError:
        raise CloudError("No se pudo enviar el correo: el servicio no responde")


def mail(data):
    """Guarda el correo de recuperación solo si un mensaje de prueba sale bien."""
    email, key = str(data.get("email", "")).strip(), str(data.get("key", "")).strip()
    if not re.fullmatch(r"[^@\s\"<>]{1,64}@[A-Za-z0-9.-]{3,190}", email):
        raise CloudError("Ese correo no es válido")
    if not re.fullmatch(r"[!-~]{10,200}", key):
        raise CloudError("La clave de Resend no es válida")
    _send(email, key, "Vigía: correo de recuperación activado",
          "Listo. Si olvidas tu contraseña de Vigía, el código llegará a este correo.")
    _write(FILE, {**load(), "email": email, "mailKey": key})
    return public()


def _hint(email):
    name, domain = email.split("@")
    return f"{name[:2]}***@{domain}"


def send_code():
    data, now = load(), time.time()
    if not data.get("email") or not data.get("byCode"):
        raise CloudError("No hay correo de recuperación configurado")
    last = _read(CODE)
    sent = [t for t in last.get("sent", []) if now - t < 3600]
    if len(sent) >= 3:
        raise CloudError("Ya se enviaron 3 códigos en una hora. Espera un rato.")
    code = f"{secrets.randbelow(10**8):08d}"
    _write(CODE, {"code": digest(code), "at": now, "tries": 0, "sent": sent + [now]})
    _send(data["email"], data["mailKey"], "Vigía: código para recuperar tu contraseña",
          f"Tu código es {code[:4]} {code[4:]}. Vence en 10 minutos y sirve una sola vez.\n\n"
          "Si no fuiste tú, no lo compartas con nadie: alguien está intentando entrar.")
    return {"to": _hint(data["email"])}


def check_code(code):
    """Con el código correcto entrega el perfil, que aún necesita el código de papel."""
    saved = _read(CODE)
    if not saved.get("code") or time.time() - saved["at"] > CODE_SECONDS or saved["tries"] >= 5:
        raise CloudError("El código venció. Pide otro.")
    if not hmac.compare_digest(saved["code"], digest(re.sub(r"\D", "", code))):
        _write(CODE, {**saved, "tries": saved["tries"] + 1})
        raise CloudError("El código del correo no es correcto")
    _write(CODE, {"sent": saved["sent"]})
    data = load()
    return {"blob": data["blob"], "byCode": data["byCode"]}
