#!/usr/bin/env python3
"""Entrada para apps como HTTP Injector: lleva los puertos HTTP y SSL al SSH del panel.

Uso: tunnel.py PUERTO_HTTP PUERTO_SSL PUERTO_SSH CERTIFICADO CLAVE

Acepta en ambos puertos SSH directo o precedido de un payload HTTP. El destino es
siempre el SSH local: ignora el host que pida el payload, así que no es un proxy abierto.
"""
import asyncio
import re
import signal
import socket
import ssl
import sys
from pathlib import Path

ACME = Path("/etc/chomelo/acme/.well-known/acme-challenge")
WEB_PORT = 8010
MAX_CLIENTS = 2000
MAX_PAYLOAD = 16384
CHUNK = 65536
clients = 0


async def pipe(reader, writer):
    while True:
        data = await reader.read(CHUNK)
        if not data:
            return
        writer.write(data)
        await writer.drain()


async def read_payload(reader, data):
    """Lee hasta el final de la cabecera HTTP y devuelve (primera línea, resto)."""
    while b"\r\n\r\n" not in data:
        more = await reader.read(4096)
        if not more or len(data) > MAX_PAYLOAD:
            raise ConnectionError("payload no válido")
        data += more
    head, rest = data.split(b"\r\n\r\n", 1)
    return head, rest


def acme(path):
    """Respuesta para que Let's Encrypt compruebe que el dominio es de este servidor."""
    name = path.rsplit(b"/", 1)[1].decode("ascii", "replace")
    try:
        if not re.fullmatch(r"[A-Za-z0-9_-]{1,200}", name):
            raise OSError
        body = (ACME / name).read_bytes()
        return b"HTTP/1.1 200 OK\r\nContent-Length: %d\r\nConnection: close\r\n\r\n%s" % (len(body), body)
    except OSError:
        return b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"


async def web(reader, writer, head, rest):
    """Pasa la petición al panel web, añadiendo delante la IP real de quien pide."""
    line, _, headers = head.partition(b"\r\n")
    address = writer.get_extra_info("peername")[0].encode()
    web_reader, web_writer = await asyncio.open_connection("127.0.0.1", WEB_PORT)
    web_writer.write(line + b"\r\nX-Vigia-IP: " + address + b"\r\n" + headers + b"\r\n\r\n" + rest)
    sending = asyncio.ensure_future(pipe(reader, web_writer))
    try:
        await asyncio.wait_for(pipe(web_reader, writer), 120)
    finally:
        sending.cancel()
        await asyncio.gather(sending, return_exceptions=True)
        web_writer.close()


async def skip_to_ssh(reader, data):
    """Descarta lo que la app envíe de más antes de empezar a hablar SSH."""
    skipped = 0
    while b"SSH-" not in data:
        skipped += len(data)
        more = await reader.read(4096)
        if not more or skipped > MAX_PAYLOAD:
            raise ConnectionError("no es SSH")
        data = data[-3:] + more
    return data[data.index(b"SSH-"):]


async def upload(reader, writer, data):
    if data is not None:
        writer.write(await asyncio.wait_for(skip_to_ssh(reader, data), 30))
    await pipe(reader, writer)


async def handle(reader, writer, ssh_port):
    try:
        data = await asyncio.wait_for(reader.read(4096), 2)
        if not data:
            return
    except asyncio.TimeoutError:
        data = b""  # algunos clientes SSH esperan a que hable antes el servidor

    if data and not data.startswith(b"SSH-"):
        head, data = await asyncio.wait_for(read_payload(reader, data), 20)
        line = head.split(b"\r\n", 1)[0]
        words = line.split(b" ")
        path = words[1] if len(words) == 3 else b""
        secure = writer.get_extra_info("ssl_object") is not None
        if path.startswith(b"/.well-known/acme-challenge/") and not secure:
            writer.write(acme(path))
            await writer.drain()
            return
        if secure and (path == b"/vigia" or path.startswith(b"/vigia/")):
            await web(reader, writer, head, data)
            return
        if line.upper().startswith(b"CONNECT "):
            writer.write(b"HTTP/1.1 200 Connection established\r\n\r\n")
        else:
            writer.write(b"HTTP/1.1 101 Switching Protocols\r\n"
                         b"Upgrade: websocket\r\nConnection: Upgrade\r\n\r\n")
        await writer.drain()

    ssh_reader, ssh_writer = await asyncio.open_connection("127.0.0.1", ssh_port)
    tasks = [asyncio.ensure_future(upload(reader, ssh_writer, data)),
             asyncio.ensure_future(pipe(ssh_reader, writer))]
    try:
        await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
    finally:
        for task in tasks:
            task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)
        ssh_writer.close()


async def main(http_port, tls_port, ssh_port, cert, key):
    async def client(reader, writer):
        global clients
        clients += 1
        try:
            if clients <= MAX_CLIENTS:
                sock = writer.get_extra_info("socket")
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
                await handle(reader, writer, int(ssh_port))
        except (OSError, asyncio.TimeoutError):
            pass  # el cliente se fue o no hablaba SSH
        finally:
            clients -= 1
            writer.close()

    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(cert, key)
    await asyncio.start_server(client, "0.0.0.0", int(http_port), backlog=512)
    await asyncio.start_server(client, "0.0.0.0", int(tls_port), backlog=512,
                               ssl=context, ssl_handshake_timeout=15)
    print(f"HTTP en {http_port}, SSL en {tls_port}", flush=True)
    stop = asyncio.Event()
    asyncio.get_running_loop().add_signal_handler(
        signal.SIGHUP, lambda: context.load_cert_chain(cert, key))
    for sig in (signal.SIGTERM, signal.SIGINT):
        asyncio.get_running_loop().add_signal_handler(sig, stop.set)
    await stop.wait()


if __name__ == "__main__":
    if len(sys.argv) != 6:
        sys.exit(__doc__)
    asyncio.run(main(*sys.argv[1:]))
