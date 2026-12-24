import asyncio
import json
from contextlib import asynccontextmanager

from websockets.client import ClientProtocol
from websockets.frames import Opcode
from websockets.http11 import Response
from websockets.protocol import State
from websockets.uri import parse_uri

from .config import Config
from .duck_wifi import PACKETS

MAX_RECORD = 16 * 1024
# How long the local network gets to answer, in seconds, when the duck can also come by itself: a duck that says it is on
# this network, and one that says it is on another.
PATIENT, SOON = 3.5, 1
PATTERN = b"Noise_NNpsk0_25519_ChaChaPoly_SHA256"
CLIENT_PROOF, ROBOT_PROOF = b"microduck client confirmed v1", b"microduck robot confirmed v1"


async def read_record(reader):
    size = int.from_bytes(await reader.readexactly(2), "big")
    if not 0 < size <= MAX_RECORD:
        raise ConnectionError("Invalid gateway record")
    return await reader.readexactly(size)


async def write_record(writer, data):
    if not 0 < len(data) <= MAX_RECORD:
        raise ConnectionError("Invalid outgoing record")
    writer.write(len(data).to_bytes(2, "big") + data)
    await writer.drain()


def handshake(cfg: Config):
    from noise.connection import NoiseConnection

    noise = NoiseConnection.from_name(PATTERN)
    noise.set_as_initiator()
    noise.set_psks(psk=bytes.fromhex(cfg.setup.split(":")[2]))
    noise.set_prologue(f"microduck-ble-auth-v1:{cfg.robot_id}".encode())
    noise.start_handshake()
    return noise


async def authenticate(reader, writer, cfg: Config):
    noise = handshake(cfg)
    await write_record(writer, noise.write_message())
    if noise.read_message(await read_record(reader)):
        raise ConnectionError("Unexpected handshake payload")
    await write_record(writer, noise.encrypt(CLIENT_PROOF))
    if noise.decrypt(await read_record(reader)) != ROBOT_PROOF:
        raise ConnectionError("Gateway confirmation failed")
    return noise


class Unproven(Exception):
    """Something answered, and it is not the duck with this setup code."""


async def proven(cfg: Config, reader, writer):
    try:
        async with asyncio.timeout(6):
            return reader, writer, await authenticate(reader, writer, cfg)
    except Exception as exc:
        writer.close()
        raise Unproven from exc
    except BaseException:
        writer.close()
        raise


async def at_home(cfg: Config, port, wait, roads=None):
    """A proven connection to a port of the duck's gateway on the local network.

    A duck that says where it is may have another address than the saved one, or be on another network. Then the saved
    one gets little time."""
    told, near = roads.address(cfg.slug) if roads else ("", False)
    if told:
        wait = min(wait, PATIENT if near else SOON)
    trouble = None
    for host in dict.fromkeys(filter(None, (told if near else "", cfg.host))):
        try:
            async with asyncio.timeout(wait):
                ends = await asyncio.open_connection(host, port)
            return await proven(cfg, *ends)
        except Exception as exc:
            trouble = exc
    raise trouble or ConnectionError("No address")


async def reach(cfg: Config, port, to, wait, roads=None):
    """A proven connection to a port of the duck's gateway, and whether it goes over the internet.

    The local network comes first. When the duck does not answer there, or another device does, the duck is asked to
    open the connection itself. Its answer has to prove the same setup code."""
    try:
        return *await at_home(cfg, port, wait, roads), False
    except Exception:
        if not (roads and roads.reaches(cfg.slug)):
            raise
    road = await roads.road(cfg.slug, to)
    return *await proven(cfg, road.reader, road), True


class Signaller:
    def __init__(self, reader, writer, noise, packets=None):
        self.reader, self.writer, self.noise = reader, writer, noise
        # What stands in for the local network once the picture and the commands start, for a duck that is away.
        self.packets = packets
        self.ws = ClientProtocol(parse_uri("ws://127.0.0.1:8443/"))
        self.events = []
        self.frame = bytearray()

    async def flush(self):
        for block in self.ws.data_to_send():
            for start in range(0, len(block), MAX_RECORD - 16):
                await write_record(self.writer, self.noise.encrypt(block[start : start + MAX_RECORD - 16]))

    async def receive(self):
        while not self.events:
            block = await read_record(self.reader)
            self.ws.receive_data(self.noise.decrypt(block))
            self.events.extend(self.ws.events_received())
            await self.flush()
            if self.ws.state in (State.CLOSED, State.CLOSING):
                raise ConnectionError("Signaller closed")
        return self.events.pop(0)

    async def open(self):
        self.ws.send_request(self.ws.connect())
        await self.flush()
        reply = await self.receive()
        if not isinstance(reply, Response) or reply.status_code != 101 or self.ws.state != State.OPEN:
            raise ConnectionError("WebRTC signalling upgrade failed")

    async def send(self, payload):
        self.ws.send_text(json.dumps(payload).encode())
        await self.flush()

    async def message(self):
        while True:
            frame = await self.receive()
            if frame.opcode not in (Opcode.TEXT, Opcode.BINARY, Opcode.CONT):
                continue
            self.frame.extend(frame.data)
            if frame.fin:
                data, self.frame = self.frame, bytearray()
                return json.loads(data)


@asynccontextmanager
async def gateway(cfg: Config, roads=None):
    reader, writer, noise, away = await reach(cfg, 9443, "picture", 6, roads)
    packets = None
    try:
        packets = await roads.road(cfg.slug, PACKETS) if away else None
        async with asyncio.timeout(10):
            link = Signaller(reader, writer, noise, packets)
            await link.open()
        yield link
    finally:
        if packets:
            packets.close()
        writer.close()
        await writer.wait_closed()
