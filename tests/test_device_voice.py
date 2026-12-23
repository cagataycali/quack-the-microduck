import asyncio
import json
import sys
import time
from types import SimpleNamespace

import numpy as np
import pytest
from starlette.websockets import WebSocketDisconnect

from app import duck_audio
from app.agent import make_tools
from app.control import Command
from app.fleet import DuckForm
from tests.conftest import brain_of, run_async, run_async_live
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
            assert device.receive_json() == {
                "type": "ready",
                "input": 24000,
                "output": 24000,
                "barge": True,
            }
            assert len(sessions) == 2
            browser_session, device_session = [s.received[0]["session"] for s in sessions]
            tools = {t["name"] for t in browser_session["tools"]}
            assert tools == {t["name"] for t in device_session["tools"]}
            assert {"duck_look", "duck_stop", "duck_perform", "duck_sound", "duck_learn_move"} <= tools
            assert "You are Duck" in device_session["instructions"]
            for _ in range(5):
                device.send_bytes(b"\x01\x02" * 480)
            assert len(device.receive_bytes()) == 14400
            device.send_text(json.dumps({"type": "barge", "dropped_ms": 100}))
            assert device.receive_json() == {"type": "flush"}
            for _ in range(80):
                cuts = [e for e in sessions[1].received if e["type"] == "conversation.item.truncate"]
                if cuts:
                    break
                time.sleep(0.02)
            assert cuts == [
                {
                    "type": "conversation.item.truncate",
                    "item_id": "a1",
                    "content_index": 0,
                    "audio_end_ms": 200,
                }
            ], "The reply is cut to the 0.2 s that played"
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
                if (
                    "Duck, out loud: Sure, here it comes." in updates[-1]
                    and "Can you chirp for me?" in updates[-1]
                ):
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

    async def communicate(self):
        return None, None


def speech(seconds, rate, seed, level=8000):
    """Noise in syllable-length bursts with gaps between them, like a voice."""
    rng = np.random.default_rng(seed)
    out = np.zeros(int(seconds * rate), dtype=np.float32)
    at = 0
    while at < len(out):
        size = int(rng.uniform(0.08, 0.3) * rate)
        burst = rng.normal(0, level, size) * np.hanning(size)
        out[at : at + size] = burst[: len(out) - at]
        at += size + int(rng.uniform(0.03, 0.2) * rate)
    return out


def cancelled(person=None, start=0.0):
    """The microphone after the echo canceller, as the duck talks and someone may join in."""
    rate = 16000
    echo = duck_audio.Echo(rate)
    voice = speech(4, 24000, seed=1)
    echo.played(0.0, voice.astype("<i2").tobytes(), 24000)
    heard = np.zeros(4 * rate, dtype=np.float32)
    played = duck_audio.resample(voice, 24000, rate)
    delay = int(0.06 * rate)
    heard[delay:] = 0.4 * played[: len(heard) - delay]
    heard += np.random.default_rng(2).normal(0, 6, len(heard))
    if person is not None:
        at = int(start * rate)
        heard[at : at + len(person)] += person[: len(heard) - at]
    frames = [
        echo.clean(
            np.clip(heard[k * 320 : (k + 1) * 320], -32768, 32767).astype("<i2").tobytes(), (k + 1) * 0.02
        )
        for k in range(len(heard) // 320)
    ]
    return np.concatenate(frames).astype(np.float32), np.sqrt(np.mean(heard**2))


def test_the_duck_hears_a_person_but_not_itself():
    alone, raw = cancelled()
    level = np.sqrt(np.mean(alone[16000:] ** 2))
    assert level < raw / 20, "The duck's own voice is cancelled"
    person = speech(1.5, 16000, seed=3, level=2000)
    joined, _ = cancelled(person, start=1.5)
    assert np.sqrt(np.mean(joined[24000:48000] ** 2)) > 4 * level, (
        "A person is passed on to the speech model"
    )


@run_async
async def test_bridge_passes_the_microphone_on_and_stops_when_the_dashboard_says(monkeypatch):
    processes = []

    async def pcm(program, device, rate):
        assert rate == (16000 if program == "arecord" else 24000), "Echo cancellation records at 16 kHz"
        processes.append(Pipe())
        return processes[-1]

    monkeypatch.setattr(duck_audio, "pcm", pcm)
    incoming, outgoing = asyncio.Queue(), asyncio.Queue()
    socket = SimpleNamespace(send=outgoing.put, recv=incoming.get)
    audio = duck_audio.Audio(socket, "input", "output")
    async with asyncio.timeout(5):
        task = asyncio.create_task(audio.call({"input": 24000, "output": 24000}))
        reply = speech(1, 24000, seed=4).astype("<i2").tobytes()
        await incoming.put(reply)
        while len(processes) < 2:
            await asyncio.sleep(0)
        mic, speaker = processes[0], processes[1]
        assert await speaker.data.get() == reply
        loud = np.random.default_rng(5).normal(0, 3000, 320).astype("<i2").tobytes()
        for _ in range(3):
            mic.write(loud)
        for _ in range(3):
            packet = await outgoing.get()
            assert isinstance(packet, bytes) and abs(len(packet) - 960) <= 2, (
                "Every frame goes on, at 24 kHz"
            )
        assert any(packet), "Nothing is muted while the duck talks"
        assert speaker.returncode is None, "Only the dashboard stops the duck"
        await incoming.put('{"type":"flush"}')
        while speaker.returncode is None:
            await asyncio.sleep(0)
        assert len(processes) == 2, "A flush stops the speaker at once and leaves it to the robot"
        await incoming.put(reply[:960])
        while len(processes) < 3:
            await asyncio.sleep(0)
        assert await processes[2].data.get() == reply[:960], "The next reply plays"
        await incoming.put('{"type":"end"}')
        await task


@run_async
async def test_bridge_mutes_echo_and_releases_both_audio_devices(monkeypatch):
    monkeypatch.setattr(duck_audio, "EchoCanceller", None)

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
        while not processes:
            await asyncio.sleep(0)
        sound = b"\x01\x02" * 320
        processes[0].write(sound)
        assert await outgoing.get() == sound
        await incoming.put(sound)
        while len(processes) < 2:
            await asyncio.sleep(0)
        assert await processes[1].data.get() == sound
        processes[0].write(sound)
        assert await outgoing.get() == bytes(len(sound))
        await incoming.put('{"type":"flush"}')
        while processes[1].returncode is None:
            await asyncio.sleep(0)
        await incoming.put('{"type":"end"}')
        await task
        assert all(p.returncode is not None for p in processes)


async def program(code, **pipes):
    return await asyncio.create_subprocess_exec(sys.executable, "-c", code, **pipes)


@run_async_live
async def test_the_bridge_ends_a_recorder_nobody_read_during_a_network_stall():
    flood = "import sys\nwhile True: sys.stdout.buffer.write(bytes(4096))"
    mic = await program(flood, stdout=asyncio.subprocess.PIPE)
    await mic.stdout.readexactly(100)
    await asyncio.sleep(0.4)
    await asyncio.wait_for(duck_audio.terminate(mic), 3)
    assert mic.returncode is not None


@run_async_live
async def test_the_bridge_takes_turns_at_the_speaker_with_the_robot(monkeypatch, tmp_path, capsys):
    """aplay ends at once while the robot plays a sound of its own. The words wait, and the call goes on."""
    monkeypatch.setattr(duck_audio, "SURE", 0.4)
    monkeypatch.setattr(duck_audio, "LET_GO", 0.1)
    robot, played = tmp_path / "robot-is-playing", tmp_path / "played"
    robot.touch()
    opened = []

    async def pcm(name, device, rate):
        pipe = asyncio.subprocess.PIPE
        if name == "arecord":
            return await program(
                "import sys, time\nwhile True:\n sys.stdout.buffer.write(bytes(640))\n"
                " sys.stdout.flush()\n time.sleep(0.02)",
                stdout=pipe,
            )
        opened.append(time.monotonic())
        return await program(
            f"import os, sys\nif os.path.exists({str(robot)!r}): sys.exit(1)\n"
            f"with open({str(played)!r}, 'ab', 0) as f:\n while s := sys.stdin.buffer.read1(): f.write(s)",
            stdin=pipe,
        )

    monkeypatch.setattr(duck_audio, "pcm", pcm)
    incoming, outgoing = asyncio.Queue(), asyncio.Queue()
    audio = duck_audio.Audio(SimpleNamespace(send=outgoing.put, recv=incoming.get), "in", "out")
    words = [bytes([n]) * 960 for n in (1, 2, 3)]

    async def until(check):
        while not check():
            await asyncio.sleep(0.01)

    async with asyncio.timeout(12):
        task = asyncio.create_task(audio.call({"input": 16000, "output": 24000}))
        await outgoing.get()
        assert not opened, "The speaker is the robot's until there is something to say"
        await incoming.put(words[0])
        await incoming.put(words[1])
        await until(lambda: len(opened) >= 2)
        assert not task.done() and not played.exists()
        heard = outgoing.qsize()
        await until(lambda: outgoing.qsize() > heard + 3)
        robot.unlink()
        await until(lambda: played.exists() and played.stat().st_size == 1920)
        assert played.read_bytes() == words[0] + words[1], "Nothing is lost or said twice"
        await until(lambda: audio.speaker is None)
        tries = len(opened)
        await incoming.put(words[2])
        await until(lambda: played.stat().st_size == 2880)
        assert len(opened) == tries + 1, "It takes the speaker again for the next words"

        # A speaker that never comes free costs the words, not the call.
        await until(lambda: audio.speaker is None)
        monkeypatch.setattr(duck_audio, "GIVE_UP", 0.3)
        robot.touch()
        await incoming.put(words[0])
        await until(lambda: "stayed busy" in capsys.readouterr().err)
        assert not task.done()
        await incoming.put('{"type":"end"}')
        await task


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


@run_async
async def test_a_recording_run_keeps_the_microphone_open_and_hears_everything():
    from app.device_voice import Link

    packets, heard = [], []

    async def send(value):
        packets.append(value)

    link = Link(SimpleNamespace(send_json=send), None, "")

    def tap(rate, pcm):
        heard.append((rate, len(pcm)))

    await link.hear(tap)
    assert packets[-1]["capture_only"] and link.rate == 16000
    async with link.listen_for_thinker():
        assert len(packets) == 1, "The Thinker joins the open microphone without restarting it"
    assert len(packets) == 1, "The run still needs it"
    voice = {"type": "ready", "input": 24000, "output": 24000}
    await link.say(voice)
    await link.say({"type": "end"})
    assert packets[-1]["capture_only"], "After a call the microphone goes back to the run"
    await link.unhear(tap)
    assert packets[-1] == {"type": "end"} and not link.rate


class Socket:
    """The dashboard's end of a bridge connection that can drop."""

    def __init__(self):
        self.sent, self.inbox, self.closed = [], asyncio.Queue(), False

    async def accept(self):
        pass

    async def receive(self):
        if (message := await self.inbox.get()) is None:
            raise WebSocketDisconnect(1006)
        return {"bytes": message}

    async def send_json(self, event):
        await self.send_bytes(event)

    async def send_bytes(self, event):
        if self.closed:
            raise RuntimeError("closed")
        self.sent.append(event)

    async def close(self):
        self.closed = True


@run_async
async def test_call_and_thinker_hear_the_same_stream_and_survive_a_dropped_bridge(ctl, store, monkeypatch):
    from app import device_voice
    from app.agents import Agents

    brain = brain_of(ctl)
    devices = Agents(brain.fleet, brain).devices
    monkeypatch.setattr(devices, "control", lambda slug: ctl)
    store.put("audio.duck", device_voice.fingerprint(ctl, "key"))
    voice = {"type": "ready", "input": 24000, "output": 24000}
    sockets, tasks, heard, ended = [], [], [], []

    def connect(key="key"):
        sockets.append(Socket())
        tasks.append(asyncio.create_task(devices.connect(sockets[-1], "duck", key)))
        return sockets[-1]

    async def until(check):
        async with asyncio.timeout(4):
            while not check():
                await asyncio.sleep(0.005)

    class Call:
        async def converse(self, peer, hear, say, alive):
            await say(voice)
            try:
                while True:
                    heard.append(await hear())
                    await say(b"answer")
            finally:
                ended.append(True)

    first = connect()
    await until(lambda: "duck" in devices.links and devices.links["duck"].up.is_set())
    link = devices.links["duck"]
    async with link.listen_for_thinker() as thinker, link.listen_for_thinker() as video:
        link.task = asyncio.create_task(link.call(Call(), None, lambda: True))
        await until(lambda: voice in first.sent)
        first.inbox.put_nowait(b"\x01\x01")
        assert await thinker.get() == await video.get() == (24000, b"\x01\x01")
        await until(lambda: heard == [b"\x01\x01"] and first.sent[-1] == b"answer")
        await connect("wrong key").close()
        second = connect()
        await until(lambda: second.closed)
        assert link.ws is first, "A second bridge does not push out one that works"

        first.inbox.put_nowait(None)
        await until(lambda: first.closed)
        assert devices.links["duck"] is link and link.active and not devices.describe()[0]["connected"]
        assert not devices.can_speak("duck")
        words = asyncio.create_task(link.say(b"words said meanwhile"))
        await asyncio.sleep(0.02)
        assert not words.done()
        third = connect()
        await words
        assert third.sent == [voice, b"words said meanwhile"], "It carries on where it was"
        third.inbox.put_nowait(b"\x02\x02")
        assert await thinker.get() == (24000, b"\x02\x02")
        await until(lambda: heard[-1] == b"\x02\x02")
        assert devices.describe()[0]["connected"] and not ended

        monkeypatch.setattr(device_voice, "GRACE", 0.05)
        third.inbox.put_nowait(None)
        await until(lambda: "duck" not in devices.links and not link.active)
        assert ended, "A bridge that stays away ends the call"
    await asyncio.gather(*tasks)
    await devices.close()
