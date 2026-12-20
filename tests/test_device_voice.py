import asyncio
import time
from types import SimpleNamespace

import pytest
from starlette.websockets import WebSocketDisconnect

from app import duck_audio
from app.agent import make_tools
from app.control import Command
from app.fleet import DuckForm
from tests.conftest import brain_of, run_async
from tests.standins import FakeSpeech, chirp_reply
from tests.test_server import browser, packet, sign_in, websocket


def test_simulation_has_no_device_audio(config):
    with browser(config) as client:
        assert client.get("/api/agents/device/bridge").status_code == 401
        sign_in(client, config)
        assert client.get("/api/agents").json()["voice"]["devices"] == []
        assert client.post("/api/agents/device/duck/pair").status_code == 409


def test_device_and_browser_can_talk_together(hardware_config, robot, monkeypatch):
    import strands.bidi.models.openai.realtime as realtime

    sessions = []

    async def connect(url, additional_headers):
        session = FakeSpeech(chirp_reply)
        sessions.append(session)
        return session

    monkeypatch.setattr(realtime.websockets, "connect", connect)

    cfg = hardware_config
    host = cfg.origin.replace("http", "ws", 1)
    action = "/api/agents/device/duck"
    with browser(cfg, robot) as client:

        def bridge(key):
            del client.headers["Origin"]
            try:
                return client.websocket_connect(
                    host + "/ws/duck-audio/duck", headers={"Authorization": "Bearer " + key}
                )
            finally:
                client.headers["Origin"] = cfg.origin

        sign_in(client, cfg)
        assert "arecord" in client.get("/api/agents/device/bridge").text
        client.put(
            "/api/agents/voice", json={"provider": "openai", "api_key": "test-fixture-key"}
        ).raise_for_status()
        key = client.post(action + "/pair").json()["key"]
        assert key not in client.get("/api/agents").text
        assert client.post(action + "/pair").status_code == 409
        with pytest.raises(WebSocketDisconnect), bridge("wrong"):
            pytest.fail("wrong key accepted")
        with (
            websocket(client, cfg) as tab,
            bridge(key) as device,
            client.websocket_connect(host + "/ws/voice") as panel,
        ):
            peer = packet(tab)["peer"]
            assert not sessions
            panel.send_text(peer)
            assert panel.receive_json()["type"] == "ready"
            assert client.post(action + "/start", json={"peer": "other"}).status_code == 409
            assert client.post(action + "/start", json={"peer": peer}).is_success
            assert device.receive_json() == {"type": "ready", "input": 24000, "output": 24000}
            assert len(sessions) == 2
            browser_session, device_session = [s.received[0]["session"] for s in sessions]
            tools = {t["name"] for t in browser_session["tools"]}
            assert tools == {t["name"] for t in device_session["tools"]}
            assert {"duck_look", "duck_stop", "duck_perform", "duck_sound", "duck_learn_move"} <= tools
            assert "You are Duck" in device_session["instructions"]
            for _ in range(5):
                device.send_bytes(b"\x01\x02" * 480)
            assert len(device.receive_bytes()) == 14400
            for _ in range(80):
                rows = client.get("/api/chat/history").json()["rows"]
                if {"user", "reply", "tool"} <= {r["kind"] for r in rows}:
                    break
                time.sleep(0.02)
            else:
                pytest.fail("missing shared transcript")
            assert all(row["channel"] == "voice" and row["duck"] == "Duck" for row in rows)
            for _ in range(80):
                updates = [
                    e["session"]["instructions"]
                    for e in sessions[0].received
                    if e["type"] == "session.update"
                ]
                if "Duck: Sure, here it comes." in updates[-1] and "Can you chirp for me?" in updates[-1]:
                    break
                time.sleep(0.02)
            else:
                pytest.fail("panel voice did not receive device conversation")
            assert client.post(action + "/stop").is_success
            assert device.receive_json()["type"] == "end"
            assert sessions[1].closed and not sessions[0].closed
            assert client.post(action + "/start", json={"peer": peer}).is_success
            assert device.receive_json()["type"] == "ready"
            assert client.delete(action).is_success
            assert device.receive_json()["type"] == "end"
            panel.send_text("end")
            assert panel.receive()["type"] == "websocket.close"
            assert device.receive()["type"] == "websocket.close"
        with pytest.raises(WebSocketDisconnect), bridge(key):
            pytest.fail("revoked key accepted")


@run_async
async def test_bridge_mutes_echo_and_releases_both_audio_devices(monkeypatch):
    class Pipe:
        def __init__(self):
            self.data = asyncio.Queue()
            self.stdin = self.stdout = self
            self.returncode = None

        def write(self, sound):
            self.data.put_nowait(sound)

        async def drain(self):
            await asyncio.sleep(0)

        async def readexactly(self, n):
            buf = await self.data.get()
            assert len(buf) == n
            return buf

        def kill(self):
            self.returncode = -9

        async def wait(self):
            return self.returncode

    processes = []

    async def pcm(program, device, rate):
        assert device == ("input" if program == "arecord" else "output")
        assert rate == (16000 if program == "arecord" else 24000)
        pipe = Pipe()
        processes.append(pipe)
        return pipe

    monkeypatch.setattr(duck_audio, "pcm", pcm)
    incoming, outgoing = asyncio.Queue(), asyncio.Queue()
    socket = SimpleNamespace(send=outgoing.put, recv=incoming.get)
    audio = duck_audio.Audio(socket, "input", "output")
    async with asyncio.timeout(3):
        task = asyncio.create_task(audio.call({"input": 16000, "output": 24000}))
        while len(processes) < 2:
            await asyncio.sleep(0)
        sound = b"\x01\x02" * 320
        processes[0].write(sound)
        assert await outgoing.get() == sound
        await incoming.put(sound)
        assert await processes[1].data.get() == sound
        processes[0].write(sound)
        assert await outgoing.get() == bytes(len(sound))
        await incoming.put('{"type":"flush"}')
        while len(processes) < 3:
            await asyncio.sleep(0)
        assert processes[1].returncode is not None
        await incoming.put('{"type":"end"}')
        await task
        assert all(p.returncode is not None for p in processes)


def test_device_voice_interrupts_sustained_playback():
    gate = duck_audio.EchoGate()
    quiet = b"\x20\x00" * 480
    loud = b"\x00\x40" * 480
    assert all(not any(gate.filter(quiet, True)) for _ in range(50))
    assert not any(gate.filter(loud, True))
    for _ in range(10):
        out = gate.filter(loud, True)
    assert out == loud
    assert gate.filter(quiet, False) == quiet


@run_async
async def test_device_motion_uses_callers_controls_and_speaking_duck(ctl, robot, store):
    store.put("agent_gestures", "on")
    brain = brain_of(ctl)
    await brain.fleet.add(DuckForm(name="Sky"))
    peer = brain.fleet.join("owner")
    peer.selected = ["sky"]
    await ctl.perform(peer, Command(action="arm", epoch=0, stamp=time.monotonic()))
    robot.last_state = time.monotonic()
    kit = {
        t.tool_name: t
        for t in make_tools(
            brain.fleet, brain.moves, brain.firmware, peer, asyncio.Queue(), "voice", speaker="Duck"
        )
    }
    result = await kit["duck_look"](yaw=7)
    assert result["status"] == "success", result
    assert robot.sent and peer.selected == ["sky"]
    await ctl.stop("operator")
    robot.sent.clear()
    assert (await kit["duck_look"](yaw=3))["status"] == "error"
    assert not robot.sent


@run_async
async def test_shared_microphone_keeps_running_until_last_consumer_leaves():
    from app.device_voice import Link

    packets = []

    async def send(value):
        packets.append(value)

    link = Link(SimpleNamespace(send_json=send), None, "")
    voice = {"type": "ready", "input": 24000, "output": 24000}
    async with link.listen_for_thinker():
        assert packets[-1]["capture_only"]
        await link.say(voice)
        assert packets[-2:] == [{"type": "end"}, voice]
        await link.say({"type": "end"})
        assert packets[-1]["capture_only"]
    assert packets[-1] == {"type": "end"} and not link.rate
    await link.say(voice)
    async with link.listen_for_thinker():
        assert packets[-1] == voice
    assert packets[-1] == voice and link.rate == 24000
    await link.say({"type": "end"})
    assert not link.rate
