import asyncio
import contextlib
import json
import time

from . import bluetooth
from .gateway import Unproven, reach, read_record, write_record
from .protocol import Gone, Refused

PORT = 9444
BACKOFF = 15
MAX_RESPONSE = 2 * 1024 * 1024


class Lane:
    def __init__(self, cfg, notify, roads=None):
        self.cfg, self.notify, self.roads = cfg, notify, roads
        # Whether it goes over the internet, because the duck is on another network.
        self.away = False
        self.reader = self.writer = self.noise = None
        self.buffer = bytearray()
        self.count = 0
        self.idle = None

    async def connect(self):
        if not self.cfg.host and not (self.roads and self.roads.reaches(self.cfg.slug)):
            return False
        if self.writer and not self.reader.at_eof() and not self.writer.is_closing():
            return True
        await self.close()
        try:
            self.reader, self.writer, self.noise, self.away = await reach(
                self.cfg, PORT, "care", 3, self.roads
            )
        except Unproven:
            raise Refused("Cannot authenticate the Wi-Fi link. Check the address and setup code.") from None
        except (OSError, TimeoutError, Refused):
            return False
        return True

    async def say(self, method, params):
        self.count += 1
        body = {"jsonrpc": "2.0", "id": self.count, "method": method, "params": params}
        data = json.dumps(body, allow_nan=False, separators=(",", ":")).encode()
        if len(data) > bluetooth.MAX_REQUEST:
            raise Refused("Request exceeds the robot's 8 KiB limit")
        await write_record(self.writer, self.noise.encrypt(data + b"\n"))
        return self.count

    async def receive(self):
        while True:
            end = self.buffer.find(b"\n")
            if (len(self.buffer) if end < 0 else end) > MAX_RESPONSE:
                raise ValueError("Oversized response")
            if end < 0:
                self.buffer.extend(self.noise.decrypt(await read_record(self.reader)))
                continue
            line = bytes(self.buffer[:end]).strip()
            del self.buffer[: end + 1]
            if line:
                return json.loads(line)

    async def call(self, method, params, timeout):
        try:
            return await bluetooth.exchange(self, method, params, timeout, self.notify, "Wi-Fi")
        except asyncio.CancelledError:
            await self.close()
            raise
        except Refused:
            raise
        except Exception:
            await self.close()
            raise Gone("Wi-Fi connection lost. Check the robot before trying again.") from None

    def cancel_idle(self):
        if self.idle:
            self.idle.cancel()
            self.idle = None

    def release(self):
        self.cancel_idle()
        self.idle = asyncio.get_running_loop().call_later(bluetooth.IDLE, self.disconnect)

    def disconnect(self):
        self.cancel_idle()
        writer, self.writer = self.writer, None
        if writer:
            writer.close()
        self.buffer.clear()
        self.reader = self.noise = None
        self.away = False
        return writer

    async def close(self):
        writer = self.disconnect()
        if writer:
            with contextlib.suppress(OSError, TimeoutError):
                async with asyncio.timeout(2):
                    await writer.wait_closed()


class Management:
    def __init__(self, cfg, scanning, notify, roads=None):
        self.cfg = cfg
        self.lane = Lane(cfg, notify, roads)
        self.ble = bluetooth.Link(cfg, scanning)
        self.ble.notify = notify
        self.lock = asyncio.Lock()
        self.retry = 0

    async def wifi(self):
        if time.monotonic() < self.retry:
            return False
        if await self.lane.connect():
            return True
        self.retry = time.monotonic() + BACKOFF
        return False

    async def status(self):
        if self.lock.locked():
            if self.lane.noise:
                return "wifi", ""
            if self.ble.session and not self.ble.session.closed:
                return "bluetooth", ""
        async with self.lock:
            self.lane.cancel_idle()
            try:
                if await self.wifi():
                    return "wifi", ""
            except Refused as exc:
                return "", str(exc)
            finally:
                if self.lane.writer:
                    self.lane.release()
            ready, why = self.ble.ready()
            return ("bluetooth", "") if ready else ("", f"Wi-Fi management unavailable. {why}")

    async def call(self, method, params, timeout):
        async with self.lock:
            self.lane.cancel_idle()
            if await self.wifi():
                try:
                    return await self.lane.call(method, params, timeout)
                finally:
                    if self.lane.writer:
                        self.lane.release()
            return await self.ble.call(method, params, timeout)

    async def close(self):
        async with self.lock:
            await self.lane.close()
            await self.ble.close()
