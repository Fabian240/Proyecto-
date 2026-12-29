"""DNS local para los clientes: bloquea categorías y reenvía lo demás.

Anuncios y páginas para adultos los filtran servicios públicos; los juegos, la lista GAMES.
Ayuda, pero no es infalible: una app puede usar su propio DNS cifrado.
"""
import asyncio
import struct

PORT = 5300
UPSTREAM = {
    frozenset(): ("1.1.1.1", "1.0.0.1"),
    frozenset({"ads"}): ("94.140.14.14", "94.140.15.15"),            # AdGuard
    frozenset({"adult"}): ("1.1.1.3", "1.0.0.3"),                    # Cloudflare para familias
    frozenset({"ads", "adult"}): ("94.140.14.15", "94.140.15.16"),   # AdGuard familiar
}
GAMES = {
    "steampowered.com", "steamcommunity.com", "steamcontent.com", "steamserver.net",
    "epicgames.com", "epicgames.dev", "fortnite.com", "roblox.com", "rbxcdn.com",
    "minecraft.net", "mojang.com", "minecraftservices.com", "riotgames.com", "leagueoflegends.com",
    "playvalorant.com", "garena.com", "freefiremobile.com", "ff.garena.com", "supercell.com",
    "clashofclans.com", "clashroyale.com", "brawlstars.com", "brawlstarsgame.com",
    "pubgmobile.com", "pubg.com", "igamecj.com", "callofduty.com", "activision.com",
    "blizzard.com", "battle.net", "ea.com", "easports.com", "ubisoft.com", "ubi.com",
    "rockstargames.com", "playstation.net", "playstation.com", "xboxlive.com", "xbox.com",
    "nintendo.net", "psyonix.com", "rocketleague.com", "mihoyo.com", "hoyoverse.com",
    "moonton.com", "mobilelegends.com", "gog.com", "itch.io",
}


def question(packet):
    """Nombre preguntado y dónde termina la pregunta."""
    position, labels = 12, []
    while True:
        size = packet[position]
        if size == 0:
            break
        if size > 63:
            raise ValueError("nombre comprimido")
        labels.append(packet[position + 1:position + 1 + size].decode("ascii", "replace").lower())
        position += size + 1
    return labels, position + 5


def blocked(labels, names):
    return any(".".join(labels[i:]) in names for i in range(len(labels) - 1))


def refuse(packet, end):
    return packet[:2] + struct.pack(">HHHHH", 0x8183, 1, 0, 0, 0) + packet[12:end]  # no existe


class _Reply(asyncio.DatagramProtocol):
    def __init__(self, packet):
        self.packet = packet
        self.answer = asyncio.get_running_loop().create_future()

    def connection_made(self, transport):
        transport.sendto(self.packet)

    def datagram_received(self, data, address):
        if data[:2] == self.packet[:2] and not self.answer.done():
            self.answer.set_result(data)

    def error_received(self, error):
        if not self.answer.done():
            self.answer.set_exception(error)


async def ask_udp(packet, servers):
    for server in servers:
        transport, reply = await asyncio.get_running_loop().create_datagram_endpoint(
            lambda: _Reply(packet), remote_addr=(server, 53))
        try:
            return await asyncio.wait_for(reply.answer, 2.5)
        except (OSError, asyncio.TimeoutError):
            continue
        finally:
            transport.close()
    return None


async def ask_tcp(packet, servers):
    for server in servers:
        writer = None
        try:
            reader, writer = await asyncio.wait_for(asyncio.open_connection(server, 53), 3)
            writer.write(struct.pack(">H", len(packet)) + packet)
            size = await asyncio.wait_for(reader.readexactly(2), 3)
            return await asyncio.wait_for(reader.readexactly(struct.unpack(">H", size)[0]), 3)
        except (OSError, asyncio.TimeoutError, asyncio.IncompleteReadError):
            continue
        finally:
            if writer:
                writer.close()
    return None


async def answer(packet, names, servers, ask):
    try:
        labels, end = question(packet)
    except (IndexError, ValueError):
        return None
    return refuse(packet, end) if blocked(labels, names) else await ask(packet, servers)


class _Server(asyncio.DatagramProtocol):
    def __init__(self, names, servers):
        self.names, self.servers, self.tasks = names, servers, set()

    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data, address):
        if len(self.tasks) < 500:
            task = asyncio.ensure_future(self.reply(data, address))
            self.tasks.add(task)
            task.add_done_callback(self.tasks.discard)

    async def reply(self, data, address):
        found = await answer(data, self.names, self.servers, ask_udp)
        if found:
            self.transport.sendto(found, address)


async def start(categories, port=PORT, servers=None):
    names = GAMES if "games" in categories else set()
    servers = servers or UPSTREAM[frozenset(categories) - {"games"}]

    async def client(reader, writer):
        try:
            size = struct.unpack(">H", await asyncio.wait_for(reader.readexactly(2), 5))[0]
            packet = await asyncio.wait_for(reader.readexactly(size), 5)
            found = await answer(packet, names, servers, ask_tcp)
            if found:
                writer.write(struct.pack(">H", len(found)) + found)
                await writer.drain()
        except (OSError, asyncio.TimeoutError, asyncio.IncompleteReadError):
            pass
        finally:
            writer.close()

    loop = asyncio.get_running_loop()
    await loop.create_datagram_endpoint(
        lambda: _Server(names, servers), local_addr=("127.0.0.1", port))
    await asyncio.start_server(client, "127.0.0.1", port)
