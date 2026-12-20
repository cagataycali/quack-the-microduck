import asyncio
import json
from dataclasses import replace

import pytest
from noise.connection import NoiseConnection
from websockets.frames import Opcode
from websockets.http11 import Request
from websockets.server import ServerProtocol

from app.gateway import MAX_RECORD, Signaller, authenticate, read_record, write_record
from tests.conftest import run_async


class GatewayPeer:
    def __init__(self, config):
        self.reader = asyncio.StreamReader()
        self.noise = NoiseConnection.from_name(b"Noise_NNpsk0_25519_ChaChaPoly_SHA256")
        self.noise.set_as_responder()
        self.noise.set_prologue(b"microduck-ble-auth-v1:" + config.robot_id.encode())
        self.noise.set_psks(psk=bytes.fromhex(config.setup.split(":")[-1]))
        self.noise.start_handshake()
        self.stage = 0
        self.ws = ServerProtocol()
        self.events = []
        self.received = []
        self.confirm = b"microduck robot confirmed v1"

    def emit(self, payload):
        record = len(payload).to_bytes(2, "big") + payload
        for start in range(0, len(record), 97):
            self.reader.feed_data(record[start : start + 97])

    def flush(self):
        for block in self.ws.data_to_send():
            for start in range(0, len(block), 3072):
                self.emit(self.noise.encrypt(block[start : start + 3072]))

    async def drain(self):
        await asyncio.sleep(0)

    def write(self, data):
        self.received.append(bytes(data))
        assert int.from_bytes(data[:2], "big") == len(data) - 2 <= 16 * 1024
        body = data[2:]
        if self.stage == 0:
            assert self.noise.read_message(body) == b""
            self.emit(self.noise.write_message())
            self.stage += 1
        elif self.stage == 1:
            assert self.noise.decrypt(body) == b"microduck client confirmed v1"
            self.emit(self.noise.encrypt(self.confirm))
            self.stage += 1
        else:
            self.ws.receive_data(self.noise.decrypt(body))
            for event in self.ws.events_received():
                if isinstance(event, Request):
                    assert event.path == "/"
                    self.ws.send_response(self.ws.accept(event))
                else:
                    self.events.append(event)
            self.flush()


@run_async
async def test_encrypted_upgrade_split_records_and_ping(hardware_config):
    peer = GatewayPeer(hardware_config)
    noise = await authenticate(peer.reader, peer, hardware_config)
    link = Signaller(peer.reader, peer, noise)
    await link.open()
    peer.ws.send_text(b'{"type":"wel', fin=False)
    peer.ws.send_ping(b"ping")
    peer.ws.send_continuation(b'come"}', fin=True)
    peer.flush()
    assert await link.message() == {"type": "welcome"}
    pong = peer.events.pop()
    assert pong.opcode == Opcode.PONG and pong.data == b"ping"
    sdp = {"type": "peer", "sdp": {"sdp": "long-sdp-" * 5000, "type": "answer"}}
    await link.send(sdp)
    assert json.loads(peer.events.pop().data) == sdp
    assert len(peer.received) > 5
    assert all(b"long-sdp" not in packet for packet in peer.received)
    peer.ws.send_text(json.dumps(sdp).encode())
    peer.flush()
    assert await link.message() == sdp
    peer.ws.send_close(1000)
    peer.flush()
    with pytest.raises(ConnectionError):
        await link.message()


@pytest.mark.parametrize("wrong", ["id", "key", "confirmation"])
@run_async
async def test_gateway_rejects_wrong_identity_or_key(hardware_config, wrong):
    from cryptography.exceptions import InvalidTag
    from noise.exceptions import NoiseInvalidMessage

    other = hardware_config
    if wrong == "id":
        other = replace(other, robot_id="duck-two", setup=other.setup.replace("duck-ab12", "duck-two"))
    if wrong == "key":
        other = replace(other, setup="md1:duck-ab12:" + "ff" * 32)
    peer = GatewayPeer(other)
    if wrong == "confirmation":
        peer.confirm = b"not confirmed"
    with pytest.raises((NoiseInvalidMessage, InvalidTag, ConnectionError)):
        await authenticate(peer.reader, peer, hardware_config)
    assert not peer.events


@pytest.mark.parametrize("size", [0, MAX_RECORD + 1, 65535])
@run_async
async def test_gateway_size_bounds(size):
    reader = asyncio.StreamReader()
    reader.feed_data(size.to_bytes(2, "big"))
    with pytest.raises(ConnectionError):
        await read_record(reader)
    with pytest.raises(ConnectionError):
        await write_record(None, bytes(size))
