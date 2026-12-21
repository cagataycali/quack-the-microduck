import asyncio
import json
from contextlib import asynccontextmanager

from websockets.client import ClientProtocol
from websockets.frames import Opcode
from websockets.http11 import Response
from websockets.protocol import State
from websockets.uri import parse_uri

from .config import Config

MAX_RECORD = 16 * 1024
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


class Signaller:
    def __init__(self, reader, writer, noise):
        self.reader, self.writer, self.noise = reader, writer, noise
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
async def gateway(cfg: Config):
    async with asyncio.timeout(6):
        reader, writer = await asyncio.open_connection(cfg.host, 9443)
    try:
        async with asyncio.timeout(10):
            link = Signaller(reader, writer, await authenticate(reader, writer, cfg))
            await link.open()
        yield link
    finally:
        writer.close()
        await writer.wait_closed()
