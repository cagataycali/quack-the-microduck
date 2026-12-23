import asyncio
import json
from dataclasses import replace
from unittest.mock import AsyncMock

import pytest
from noise.connection import NoiseConnection

from app import bluetooth, lane
from app.gateway import CLIENT_PROOF, PATTERN, ROBOT_PROOF, read_record, write_record
from app.protocol import Gone, Refused
from tests.conftest import run_async, run_async_live


class Gateway:
    def __init__(self, cfg, monkeypatch):
        self.cfg = replace(cfg, host="127.0.0.1", bluetooth=True)
        self.patch = monkeypatch
        self.sessions = 0
        self.progress = []
        self.calls = []
        self.writers = set()

    async def __aenter__(self):
        self.server = await asyncio.start_server(self.serve, "127.0.0.1", 0)
        self.patch.setattr(lane, "PORT", self.server.sockets[0].getsockname()[1])
        self.link = lane.Management(self.cfg, asyncio.Lock(), self.progress.append)
        self.link.ble.call = AsyncMock(return_value={"via": "bluetooth"})
        return self

    async def __aexit__(self, *args):
        await self.link.close()
        for writer in self.writers:
            writer.close()
        self.server.close()
        await self.server.wait_closed()

    async def serve(self, reader, writer):
        self.sessions += 1
        self.writers.add(writer)
        noise = NoiseConnection.from_name(PATTERN)
        noise.set_as_responder()
        noise.set_psks(psk=bytes.fromhex(self.cfg.setup.split(":")[2]))
        noise.set_prologue(f"microduck-ble-auth-v1:{self.cfg.robot_id}".encode())
        noise.start_handshake()

        async def send(data):
            for i in range(0, len(data), 5000):
                await write_record(writer, noise.encrypt(data[i : i + 5000]))

        async def read():
            msg = json.loads(noise.decrypt(await read_record(reader)))
            self.calls.append(msg["method"])
            return msg

        try:
            noise.read_message(await read_record(reader))
            await write_record(writer, noise.write_message())
            assert noise.decrypt(await read_record(reader)) == CLIENT_PROOF
            await send(ROBOT_PROOF)
            while True:
                msg = await read()
                method = msg["method"]
                if method == "drop":
                    return
                if method == "huge":
                    await send(b"x" * 500)
                    return
                if method == "slow":
                    for _ in range(10):
                        await send(b'{"method":"update.progress","params":{"component":"daemon"}}\n')
                        await asyncio.sleep(0.004)
                    await read()
                body = json.dumps({"id": msg["id"], "result": {"data": "a" * 22000}})
                await send(b'{"id":-1,"result":{}}\n' + body.encode() + b"\n")
        except (ConnectionError, asyncio.IncompleteReadError):
            pass
        finally:
            self.writers.remove(writer)
            writer.close()


@run_async_live
async def test_records_and_idle(hardware_config, monkeypatch):
    monkeypatch.setattr(bluetooth, "IDLE", 0.02)
    async with Gateway(hardware_config, monkeypatch) as server:
        assert await server.link.status() == ("wifi", "")
        answers = await asyncio.gather(*(server.link.call("photo.get", {}, 2) for _ in range(2)))
        assert all(len(item["data"]) == 22000 for item in answers)
        assert server.sessions == 1
        await asyncio.sleep(0.05)
        assert not server.link.lane.writer
        await server.link.call("photo.get", {}, 2)
        assert server.sessions == 2


@run_async_live
async def test_keepalive_despite_progress(hardware_config, monkeypatch):
    monkeypatch.setattr(bluetooth, "ALIVE", 0.015)
    async with Gateway(hardware_config, monkeypatch) as server:
        await server.link.call("slow", {}, 2)
        assert "hello" in server.calls
        assert len(server.progress) == 10


@run_async_live
async def test_no_replay_on_lost_reply_or_invalid_data(hardware_config, monkeypatch):
    async with Gateway(hardware_config, monkeypatch) as server:
        monkeypatch.setattr(lane, "MAX_RESPONSE", 250)
        for method in ("drop", "huge"):
            with pytest.raises(Gone):
                await server.link.call(method, {}, 1)
        server.link.ble.call.assert_not_called()
        assert server.calls == ["drop", "huge"]


@run_async_live
async def test_failed_authentication_does_not_fall_back(hardware_config, monkeypatch):
    async with Gateway(hardware_config, monkeypatch) as server:
        server.link.lane.cfg = replace(server.cfg, setup="md1:duck-ab12:" + "aa" * 32)
        with pytest.raises(Refused, match="authenticate"):
            await server.link.call("net.connect", {}, 2)
        server.link.ble.call.assert_not_called()
        assert server.calls == []


@run_async
async def test_no_host_or_unreachable_uses_bluetooth(hardware_config, monkeypatch):
    connect = AsyncMock(side_effect=OSError)
    monkeypatch.setattr(asyncio, "open_connection", connect)
    for host in ("", "unavailable.test"):
        cfg = replace(hardware_config, host=host, bluetooth=True)
        link = lane.Management(cfg, asyncio.Lock(), lambda p: None)
        link.ble.call = AsyncMock(return_value={"ok": True})
        assert await link.status() == ("bluetooth", "")
        assert await link.call("net.status", {}, 5) == {"ok": True}
        link.ble.call.assert_awaited_once()
        await link.close()
    connect.assert_awaited_once()
