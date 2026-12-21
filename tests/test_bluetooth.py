import asyncio
import base64
import json
from dataclasses import replace
from types import SimpleNamespace
from unittest.mock import create_autospec

import pytest

from app import bluetooth
from app.bluetooth import Link, marks, matches
from app.gateway import CLIENT_PROOF, PATTERN, ROBOT_PROOF
from app.protocol import Gone, Refused
from tests.conftest import run_async


class Robot:
    size = 20
    secret = ""
    opened = 0
    script = {}
    asked = []

    def __init__(self, heard, gone):
        self.heard, self.gone, self.noise, self.ready = heard, gone, None, False
        self.buffer = b""

    async def open(self, robot_id, host):
        from noise.connection import NoiseConnection

        Robot.opened += 1
        self.noise = NoiseConnection.from_name(PATTERN)
        self.noise.set_as_responder()
        self.noise.set_psks(psk=bytes.fromhex(self.secret))
        self.noise.set_prologue(f"microduck-ble-auth-v1:{robot_id}".encode())
        self.noise.start_handshake()

    async def write(self, chunk):
        assert len(chunk) <= self.size
        self.buffer += chunk
        while b"\n" in self.buffer:
            line, self.buffer = self.buffer.split(b"\n", 1)
            assert len(line) < 8192
            frame = json.loads(line)
            data = base64.b64decode(frame["data"] + "=" * (-len(frame["data"]) % 4))
            await self.take(frame["kind"], data)

    async def take(self, kind, data):
        if kind == "start":
            try:
                self.noise.read_message(data)
            except Exception:
                return self.gone()
            self.say("challenge", self.noise.write_message())
        elif kind == "confirm":
            assert self.noise.decrypt(data) == CLIENT_PROOF
            self.ready = True
            self.say("ready", self.noise.encrypt(ROBOT_PROOF))
        else:
            assert self.ready
            msg = json.loads(self.noise.decrypt(data))
            Robot.asked.append(msg)
            answer = self.script.get(msg["method"], {"accepted": True})
            if isinstance(answer, Exception):
                return self.gone()
            if answer is not None:
                self.say(
                    "data",
                    self.noise.encrypt(
                        json.dumps(
                            {
                                "jsonrpc": "2.0",
                                "id": msg["id"],
                                **({"error": answer["error"]} if "error" in answer else {"result": answer}),
                            }
                        ).encode()
                    ),
                )

    def say(self, kind, data):
        line = (
            json.dumps({"kind": kind, "data": base64.b64encode(data).decode().rstrip("=")}).encode() + b"\n"
        )
        for start in range(0, len(line), self.size):
            self.heard(line[start : start + self.size])

    async def close(self):
        self.gone()


@pytest.fixture
def radio(hardware_config):
    Robot.opened, Robot.asked, Robot.script = 0, [], {}
    Robot.secret = hardware_config.setup.split(":")[2]
    return Robot


@pytest.fixture
def link(hardware_config, radio):
    return Link(replace(hardware_config, bluetooth=True), asyncio.Lock(), radio)


@run_async
async def test_calls_share_one_encrypted_conversation(link, radio):
    photos = {"photos": [{"name": f"duck-{i}", "bytes": i, "taken_s": 1} for i in range(900)]}
    radio.script = {
        "photo.list": photos,
        "pad.pair": {"accepted": False, "reason": "No gamepad"},
        "net.forget": {"error": {"code": -1, "message": "No such network"}},
    }
    assert await link.call("photo.list", {}, 5) == photos
    with pytest.raises(Refused, match="No gamepad"):
        await link.call("pad.pair", {"timeout_seconds": 30}, 5)
    with pytest.raises(Refused, match="No such network"):
        await link.call("net.forget", {"ssid": "x"}, 5)
    assert radio.opened == 1 and [m["method"] for m in radio.asked] == [
        "photo.list",
        "pad.pair",
        "net.forget",
    ]
    await link.close()
    await link.call("photo.list", {}, 5)
    assert radio.opened == 2
    await link.close()


@run_async
async def test_a_long_call_keeps_the_conversation_alive(link, radio, monkeypatch):
    monkeypatch.setattr(bluetooth, "ALIVE", 0.02)
    radio.script = {"nfc.read": None, "hello": {"api_version": 78}}
    with pytest.raises(Refused, match="did not answer"):
        await link.call("nfc.read", {}, 0.1)
    assert [m["method"] for m in radio.asked].count("hello") >= 2
    assert await link.call("photo.list", {}, 1) == {"accepted": True}
    await link.close()


@run_async
async def test_it_hangs_up_when_nobody_needs_it(link, radio, monkeypatch):
    monkeypatch.setattr(bluetooth, "IDLE", 0.01)
    await link.call("photo.list", {}, 1)
    await asyncio.sleep(0.05)
    assert link.session is None


@run_async
async def test_a_lost_link_and_a_wrong_code_are_told_apart(link, radio):
    radio.script = {"update.apply": OSError()}
    with pytest.raises(Gone):
        await link.call("update.apply", {}, 5)
    radio.script = {}
    assert await link.call("update.rollback", {}, 5)
    await link.close()
    radio.secret = "00" * 32
    with pytest.raises(Refused):
        await link.call("photo.list", {}, 5)
    assert link.session is None


@run_async
async def test_it_is_off_until_the_server_allows_it(hardware_config, radio):
    link = Link(hardware_config, asyncio.Lock(), radio)
    assert link.ready() == (False, "Bluetooth is off on the dashboard's computer")
    with pytest.raises(Refused, match="off"):
        await link.call("photo.list", {}, 1)
    assert not radio.opened


class Air:
    heard = []

    def __init__(self, service_uuids):
        assert service_uuids == [bluetooth.SERVICE]

    async def __aenter__(self):
        return self

    async def __aexit__(self, *_):
        pass

    async def advertisement_data(self):
        for item in self.heard:
            yield item
        await asyncio.sleep(60)


@run_async
async def test_the_search_ends_by_itself(monkeypatch):
    import bleak

    monkeypatch.setattr(bleak, "BleakScanner", Air)
    monkeypatch.setattr(bluetooth, "SCAN", 0.05)

    def advert(device, mark):
        return device, SimpleNamespace(
            local_name="duck-1", manufacturer_data={0xFFFF: bytes(4) + mark}, service_data={}
        )

    for heard, says in ([], "not in Bluetooth range"), ([advert("a", b"\2")], "A phone is connected"):
        Air.heard = heard
        with pytest.raises(Refused, match=says):
            await bluetooth.Radio(None, None).find("duck-1", "192.0.2.1")
    Air.heard = [advert("plain", b"")]
    assert await bluetooth.Radio(None, None).find("duck-1", "192.0.2.1") == "plain"
    Air.heard = [advert("plain", b""), advert("twin", b"\1")]
    assert await bluetooth.Radio(None, None).find("duck-1", "192.0.2.1") == "twin"


@run_async
async def test_it_pairs_before_the_first_write(monkeypatch):
    import bleak
    from bleak.exc import BleakError

    pipe = SimpleNamespace(max_write_without_response_size=180)
    client = create_autospec(bleak.BleakClient, instance=True)
    client.services.get_characteristic.return_value = pipe
    client.read_gatt_char.side_effect = [BleakError("not paired"), b""]
    monkeypatch.setattr(bleak, "BleakClient", lambda device, **options: client)

    async def find(self, robot_id, host):
        return "device"

    monkeypatch.setattr(bluetooth.Radio, "find", find)
    heard = []
    radio = bluetooth.Radio(heard.append, None)
    await radio.open("duck-1", "192.0.2.1")
    client.pair.assert_awaited_once()
    client.start_notify.await_args.args[1](pipe, bytearray(b"hi"))
    assert heard == [b"hi"] and radio.size == 180
    await radio.write(b"hello")
    client.write_gatt_char.assert_awaited_once_with(pipe, b"hello", response=True)
    await radio.close()
    client.disconnect.assert_awaited_once()


def test_advertisements():
    ip = bytes([192, 168, 10, 148])
    assert marks(ip) == set() and marks(ip + b"\1") == {1} and marks(ip + b"\2") == {2}
    assert marks(ip + ip + b"\1") == {1} and marks(ip + b"\1" + ip) == {1} and marks(b"xx") == set()

    def advert(name=None, born=None, address=b""):
        return SimpleNamespace(
            local_name=name,
            manufacturer_data={0xFFFF: address} if address else {},
            service_data={bluetooth.SERVICE: born.encode()} if born else {},
        )

    assert matches(advert("Renamed", "duck-ab12"), "duck-ab12", b"")
    assert not matches(advert("duck-ab12", "duck-ffff"), "duck-ab12", b""), (
        "another duck took its first name"
    )
    assert matches(advert("duck-ab12"), "duck-ab12", b"")
    assert matches(advert("Renamed", None, ip + b"\1"), "duck-ab12", ip)
    assert not matches(advert("Renamed", None, ip), "duck-ab12", b"")
