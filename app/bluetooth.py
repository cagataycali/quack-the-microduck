import asyncio
import base64
import binascii
import contextlib
import importlib.util
import json
import logging
import socket
import time

from .gateway import CLIENT_PROOF, ROBOT_PROOF, handshake
from .protocol import API_VERSION, Gone, Refused

log = logging.getLogger(__name__)
SERVICE = "6f5d2a10-3b47-4c8e-9a1f-2d7e8c4b6019"
PIPE = "6f5d2a11-3b47-4c8e-9a1f-2d7e8c4b6019"
COMPANY, TWIN, BUSY = 0xFFFF, 1, 2
SMALLEST, LARGEST = 20, 512
MAX_REQUEST, MAX_REPLY = 8 * 1024, 64 * 1024
SCAN, HANDSHAKE = 15, 14
ALIVE = 20
IDLE = 25


async def exchange(session, method, params, timeout, notify, transport):
    pending = None
    try:
        async with asyncio.timeout(timeout):
            key = await session.say(method, params)
            next_ping = time.monotonic() + ALIVE
            while True:
                pending = pending or asyncio.create_task(session.receive())
                delay = next_ping - time.monotonic()
                if delay <= 0 or not (await asyncio.wait([pending], timeout=delay))[0]:
                    await session.say(
                        "hello", {"api_version": API_VERSION, "client": "quack-the-microduck"}
                    )
                    next_ping = time.monotonic() + ALIVE
                    continue
                msg = pending.result()
                pending = None
                if msg.get("method") == "update.progress" and isinstance(msg.get("params"), dict):
                    notify(msg["params"])
                if type(msg.get("id")) is not int or msg["id"] != key:
                    continue
                if "error" in msg:
                    raise Refused(str((msg["error"] or {}).get("message", "Robot refused the call"))[:200])
                result = msg.get("result")
                if isinstance(result, dict) and result.get("accepted") is False:
                    raise Refused(str(result.get("reason") or "Command refused")[:200])
                if not isinstance(result, (dict, list)):
                    raise Refused("Unexpected response from robot")
                return result
    except TimeoutError:
        await session.close()
        raise Gone(f"The robot did not answer over {transport}. Check its state before retrying.") from None
    finally:
        if pending:
            pending.cancel()
            await asyncio.gather(pending, return_exceptions=True)


def marks(data):
    if len(data) in (4, 5):
        return set(data[4:])
    halves = next(
        ((data[:n], data[n:]) for n in (4, 5) if len(data) - n in (4, 5) and data[:4] == data[n : n + 4]),
        (),
    )
    return {mark for half in halves for mark in half[4:]}


def matches(advert, robot_id, address):
    told = advert.service_data.get(SERVICE)
    if told:
        return told == robot_id.encode()
    field = advert.manufacturer_data.get(COMPANY, b"")
    return advert.local_name == robot_id or bool(address) and field[:4] == address


class Radio:
    def __init__(self, heard, gone):
        self.heard, self.gone = heard, gone
        self.client = None
        self.size = SMALLEST

    async def find(self, robot_id, host):
        from bleak import BleakScanner

        address = b""
        if host:
            with contextlib.suppress(OSError):
                found = await asyncio.get_running_loop().getaddrinfo(host, None, family=socket.AF_INET)
                address = socket.inet_aton(found[0][4][0])
        best, busy, deadline = None, False, time.monotonic() + SCAN
        async with BleakScanner(service_uuids=[SERVICE]) as scanner:
            with contextlib.suppress(TimeoutError):
                async with asyncio.timeout(SCAN) as limit:
                    async for device, advert in scanner.advertisement_data():
                        if not matches(advert, robot_id, address):
                            continue
                        told = marks(advert.manufacturer_data.get(COMPANY, b""))
                        if BUSY in told:
                            busy = True
                            continue
                        if best is None:
                            limit.reschedule(min(deadline, asyncio.get_running_loop().time() + 2))
                        best = device
                        if TWIN in told:
                            break
        if best is None:
            raise Refused(
                "A phone is connected to the duck over Bluetooth. Close its app first."
                if busy
                else "The duck is not in Bluetooth range of the dashboard's computer"
            )
        return best

    async def open(self, robot_id, host):
        from bleak import BleakClient
        from bleak.exc import BleakError

        self.client = BleakClient(
            await self.find(robot_id, host), timeout=20, disconnected_callback=lambda _: self.gone()
        )
        await self.client.connect()
        pipe = self.client.services.get_characteristic(PIPE)
        if pipe is None:
            raise Refused("The duck does not offer its Bluetooth service")
        try:
            await self.client.read_gatt_char(pipe)
        except BleakError:
            await self.client.pair()
            await self.client.read_gatt_char(pipe)
        await self.client.start_notify(pipe, lambda _, data: self.heard(bytes(data)))
        self.pipe = pipe
        self.size = max(SMALLEST, min(LARGEST, pipe.max_write_without_response_size))

    async def write(self, chunk):
        await self.client.write_gatt_char(self.pipe, chunk, response=True)

    async def close(self):
        if self.client:
            await self.client.disconnect()


class Session:
    def __init__(self, radio):
        self.radio = radio(self.heard, self.gone)
        self.buffer, self.lines = bytearray(), asyncio.Queue()
        self.noise, self.count, self.closed = None, 0, False

    def heard(self, chunk):
        self.buffer += chunk
        while (end := self.buffer.find(b"\n")) >= 0:
            line = bytes(self.buffer[:end]).strip()
            del self.buffer[: end + 1]
            if line:
                self.lines.put_nowait(line)
        if len(self.buffer) > MAX_REPLY:
            self.gone()

    def gone(self):
        self.closed = True
        self.lines.put_nowait(None)

    async def send(self, kind, data):
        envelope = {"kind": kind, "data": base64.b64encode(data).decode().rstrip("=")}
        line = json.dumps(envelope, separators=(",", ":")).encode() + b"\n"
        if len(line) > MAX_REQUEST:
            raise Refused("That is too long for Bluetooth")
        for start in range(0, len(line), self.radio.size):
            await self.radio.write(line[start : start + self.radio.size])

    async def frame(self, kind):
        line = await self.lines.get()
        if line is None:
            raise Gone("The Bluetooth link ended before the robot answered")
        envelope = json.loads(line)
        if envelope.get("kind") != kind:
            raise ValueError("Unexpected Bluetooth frame")
        return base64.b64decode(envelope["data"] + "=" * (-len(envelope["data"]) % 4), validate=True)

    async def open(self, cfg):
        await self.radio.open(cfg.robot_id, cfg.host)
        async with asyncio.timeout(HANDSHAKE):
            noise = handshake(cfg)
            await self.send("start", noise.write_message())
            if noise.read_message(await self.frame("challenge")):
                raise ValueError("Unexpected handshake payload")
            await self.send("confirm", noise.encrypt(CLIENT_PROOF))
            if noise.decrypt(await self.frame("ready")) != ROBOT_PROOF:
                raise ValueError("Confirmation failed")
        self.noise = noise

    async def say(self, method, params):
        self.count += 1
        body = {"jsonrpc": "2.0", "id": self.count, "method": method, "params": params}
        await self.send("data", self.noise.encrypt(json.dumps(body).encode()))
        return self.count

    async def receive(self):
        return json.loads(self.noise.decrypt(await self.frame("data")))

    async def close(self):
        self.closed = True
        with contextlib.suppress(Exception):
            async with asyncio.timeout(5):
                await self.radio.close()


class Link:
    def __init__(self, cfg, lock, radio=Radio):
        self.cfg, self.radio = cfg, radio
        self.lock = lock
        self.turn = asyncio.Lock()
        self.session = self.sleeper = None
        self.notify = lambda _: None

    def ready(self):
        if not self.cfg.bluetooth:
            return False, "Bluetooth is off on the dashboard's computer"
        if self.radio is Radio and importlib.util.find_spec("bleak") is None:
            return False, "The dashboard was installed without Bluetooth support"
        return True, ""

    async def call(self, method, params, timeout):
        ready, why = self.ready()
        if not ready:
            raise Refused(why)
        async with self.turn:
            if self.sleeper:
                self.sleeper.cancel()
            try:
                if self.session is None or self.session.closed:
                    await self.connect()
                return await exchange(self.session, method, params, timeout, self.notify, "Bluetooth")
            except asyncio.CancelledError:
                await self.hang_up()
                raise
            except Refused:
                raise
            except Exception as exc:
                log.info("Bluetooth failed for %s: %s", self.cfg.slug, type(exc).__name__)
                await self.hang_up()
                raise Refused(reason(exc)) from None
            finally:
                self.sleeper = asyncio.create_task(self.rest())

    async def connect(self):
        async with self.lock:
            self.session = Session(self.radio)
            try:
                await self.session.open(self.cfg)
            except BaseException:
                await self.hang_up()
                raise

    async def rest(self):
        await asyncio.sleep(IDLE)
        async with self.turn:
            await self.hang_up()

    async def hang_up(self):
        session, self.session = self.session, None
        if session:
            await session.close()

    async def close(self):
        if self.sleeper:
            self.sleeper.cancel()
        await self.hang_up()


def reason(exc):
    if (
        isinstance(exc, (ValueError, KeyError, TypeError, binascii.Error))
        or type(exc).__name__ == "InvalidTag"
    ):
        return "The duck did not accept the setup code over Bluetooth"
    if isinstance(exc, TimeoutError):
        return "The duck did not answer over Bluetooth"
    if (
        isinstance(exc, (FileNotFoundError, PermissionError, ConnectionError))
        or type(exc).__name__ == "BleakBluetoothNotAvailableError"
    ):
        return "The dashboard cannot reach the Bluetooth of its computer"
    return "The Bluetooth link failed. Move the duck closer and try again."
