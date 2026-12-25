import asyncio
import base64
import io
import json
import time
import wave
from dataclasses import replace

import httpx
import openai
import pytest
from PIL import Image
from starlette.websockets import WebSocketDisconnect

from app import astra
from app.protocol import Refused
from app.providers import Choice
from tests.conftest import run_async
from tests.test_server import browser, packet, send, sign_in, websocket

MODEL = "gpt-6.3-astra"
CHOICE = Choice("openai", MODEL, "test-fixture-key")
READ = {
    "type": "video_read_call",
    "id": "vrc_1",
    "execution": "client",
    "call_id": "read",
    "status": "completed",
    "video_id": "current",
    "start_seconds": 1,
    "end_seconds": 3,
    "modalities": ["frames", "audio"],
    "frames": {
        "fps": 2,
        "crop": {"x": 1, "y": 2, "width": 12, "height": 10},
        "size": {"width": 6, "height": 5},
    },
    "compression": 0.05,
}


def picture(i):
    buf = io.BytesIO()
    Image.new("RGB", (32, 24), (i * 10, 20, 70)).save(buf, "JPEG")
    return buf.getvalue()


def clip():
    return astra.Clip([picture(i) for i in range(astra.SAMPLES)], b"\x01\x02" * astra.RATE * astra.SECONDS)


def test_video_read_samples_crops_and_returns_synced_audio():
    video = clip()
    assert video.metadata() == {
        "width": 32,
        "height": 24,
        "duration_seconds": 4,
        "source_fps": 4,
        "has_audio": True,
    }
    result = video.fulfill(READ)
    assert result["call_id"] == "read" and result["status"] == "completed"
    output = result["output"]
    assert [x["timestamp_seconds"] for x in output["frames"]] == [1, 1.5, 2, 2.5]
    data = base64.b64decode(output["frames"][0]["image_url"].split(",")[1])
    with Image.open(io.BytesIO(data)) as image:
        assert image.size == (6, 5)
    assert output["audio"]["start_seconds"] == 1
    audio = base64.b64decode(output["audio"]["audio_url"].split(",")[1])
    with wave.open(io.BytesIO(audio)) as w:
        assert w.getframerate() == 16000 and w.getnframes() == 32000 and w.readframes(1) == b"\x01\x02"
    assert isinstance(video.fulfill({**READ, "start_seconds": 9})["output"], str)
    with pytest.raises(Refused):
        video.fulfill({**READ, "video_id": "elsewhere"})


def mock_api(monkeypatch, expression="curious", modalities=("frames", "audio")):
    requests = []

    def reply(request):
        req = json.loads(request.content)
        requests.append(req)
        match len(requests):
            case 1:
                item = {
                    "type": "video_metadata_call",
                    "execution": "client",
                    "video_id": "current",
                    "id": "meta",
                    "call_id": "meta",
                }
            case 2:
                item = {**READ, "modalities": list(modalities)}
            case _:
                content = json.dumps({"expression": expression, "message": "Hello!"})
                item = {
                    "type": "message",
                    "id": "msg",
                    "status": "completed",
                    "role": "assistant",
                    "content": [{"type": "output_text", "text": content, "annotations": []}],
                }
        return httpx.Response(
            200,
            json={
                "id": "resp",
                "status": "completed",
                "object": "response",
                "service_tier": "fast" if req.get("service_tier") == "fast" else "default",
                "model": MODEL,
                "output": [item],
            },
        )

    original = openai.AsyncOpenAI
    monkeypatch.setattr(
        openai,
        "AsyncOpenAI",
        lambda **opts: original(
            **opts, http_client=httpx.AsyncClient(transport=httpx.MockTransport(reply))
        ),
    )
    return requests


@run_async
async def test_stateless_astra_sdk_video_round_trip(monkeypatch):
    seen = mock_api(monkeypatch)
    result, count = await astra.react(
        replace(CHOICE, tier="fast"),
        clip(),
        ["curious"],
        [{"channel": "telegram", "text": "A wave"}],
        "Duck",
    )
    assert result._tier == "Fast"
    assert all(req["service_tier"] == "fast" for req in seen)
    assert "A wave" in seen[0]["input"][0]["content"][1]["text"]
    assert count == 4 and result.expression == "curious"
    assert len(seen) == 3
    for req in seen:
        assert req["store"] is False and req["include"] == ["reasoning.encrypted_content"]
        assert (
            req["reasoning"] == {"effort": "max", "summary": "auto"} and req["max_output_tokens"] == 128000
        )
        assert req["tools"] == [{"type": "video_read", "execution": "client"}]
        assert req["input"][0]["content"][0]["type"] == "input_video_reference"
        assert req["text"]["format"]["schema"]["properties"]["expression"]["enum"] == ["curious", "stop"]
    assert seen[1]["input"][-1]["output"]["has_audio"]
    assert seen[2]["input"][-2]["compression"] == 0.05
    assert seen[2]["input"][-1]["output"]["audio"]["audio_url"].startswith("data:audio/wav;base64,")


@run_async
@pytest.mark.parametrize(
    ("action", "modalities"), [("walk", ["frames", "audio"]), ("yes", ["frames"]), ("yes", ["audio"])]
)
async def test_requires_both_media_and_an_allowed_reaction(monkeypatch, action, modalities):
    mock_api(monkeypatch, action, modalities)
    with pytest.raises(Refused):
        await astra.react(CHOICE, clip(), ["yes"], [], "Duck")


def configure(client, cfg, gestures=True):
    sign_in(client, cfg)
    assert client.put(
        "/api/config",
        json={
            "agent": {"provider": "openai", "model": MODEL, "api_key": CHOICE.key},
            "agent_gestures": True,
            "agent_camera": True,
            "personality": "",
        },
    ).is_success
    settings = {"on": False, "minutes": 15, "gestures": gestures, "telegram": False, "photos": False}
    assert client.put("/api/agents/thinker", json=settings).json()["thinker"]["video"]


def enter(ws, main):
    state = packet(main)
    ws.send_json(
        {"peer": state["peer"], "duck": "duck", "epoch": state["state"]["control"]["epoch"], "seconds": 6}
    )
    return ws.receive_json()


def live(client, cfg):
    return client.websocket_connect(
        cfg.origin.replace("http", "ws", 1) + "/ws/thinker", headers={"origin": cfg.origin}
    )


def test_live_requires_owner_and_gesture_permission(config):
    with browser(config) as client:
        with pytest.raises(WebSocketDisconnect), live(client, config) as ws:
            ws.receive_json()
        configure(client, config, False)
        with websocket(client, config) as main, live(client, config) as ws:
            assert "gestures" in enter(ws, main)["text"]


def test_hardware_needs_own_controls_and_a_fresh_duck_camera(hardware_config, robot):
    with browser(hardware_config, robot) as client:
        configure(client, hardware_config)
        with websocket(client, hardware_config) as main:
            with live(client, hardware_config) as ws:
                assert "Controls" in enter(ws, main)["text"]
            send(main, "arm")
            packet(main, "ack")
            with live(client, hardware_config) as ws:
                assert "camera" in enter(ws, main)["text"]
            robot.frame = picture(0)
            robot.frame_time = time.monotonic()
            with live(client, hardware_config) as ws:
                assert enter(ws, main)["type"] == "ready"
                robot.frame_time = 0
                ws.send_bytes(astra.PCM_BYTES.to_bytes(4, "big") + bytes(astra.PCM_BYTES))
                assert "camera" in ws.receive_json()["text"]
            assert not any("express" in method for method, _ in robot.sent)


def test_large_handshake_still_closes_before_parsing(config):
    with browser(config) as client:
        sign_in(client, config)
        with live(client, config) as ws:
            ws.send_text("🦆" * 1025)
            with pytest.raises(WebSocketDisconnect) as closed:
                ws.receive_json()
            assert closed.value.code == 1009


def test_live_refuses_wrong_tab_and_malformed_frames(config):
    with browser(config) as client:
        configure(client, config)
        with live(client, config) as ws:
            ws.send_json({"peer": "other", "duck": "duck", "epoch": 0, "seconds": 6})
            assert "reconnected" in ws.receive_json()["text"]
        with websocket(client, config) as main, live(client, config) as ws:
            assert enter(ws, main)["type"] == "ready"
            ws.send_bytes(b"\xff" * 4)
            assert "size" in ws.receive_json()["text"]


@pytest.mark.parametrize("interrupted", [False, True])
def test_action_needs_the_same_live_controls(monkeypatch, config, interrupted):
    mock_api(monkeypatch)
    with browser(config) as client:
        configure(client, config)
        with websocket(client, config) as main, live(client, config) as ws:
            assert enter(ws, main)["type"] == "ready"
            assert client.get("/api/agents").json()["thinker"]["live"] == "duck"
            with live(client, config) as duplicate:
                assert "already" in enter(duplicate, main)["text"]
            for i in range(astra.SAMPLES):
                if i:
                    time.sleep(0.22)
                payload = bytes(astra.PCM_BYTES) + picture(i)
                body = len(payload).to_bytes(4, "big") + payload
                for offset in range(0, len(body), 2048):
                    ws.send_bytes(body[offset : offset + 2048])
            assert ws.receive_json()["type"] == "thinking"
            challenge = ws.receive_json()
            assert challenge["type"] == "confirm"
            if interrupted:
                assert client.post("/api/control/stop", json={"ducks": ["duck"]}).is_success
            ws.send_text(challenge["id"])
            result = ws.receive_json()
            if interrupted:
                assert result["type"] == "end" and "Controls changed" in result["text"]
            else:
                assert result == {
                    "type": "reaction",
                    "expression": "curious",
                    "message": "Hello!",
                    "turn": 1,
                    "frames": 4,
                    "tier": "Standard",
                }
            log = client.get("/api/log").json()["rows"]
            assert (
                bool([r for r in log if r["channel"] == "thinker" and r["kind"] == "tool"]) != interrupted
            )
            rows = client.get("/api/chat/history").json()["rows"]
            if interrupted:
                assert "Hello!" not in json.dumps(log) and not rows
            else:
                assert len(rows) == 1 and rows[0]["text"] == "Hello!" and rows[0]["duck"] == "Duck"
                assert rows[0]["parts"][0]["name"] == "expression"
                assert "audio_url" not in json.dumps(rows)


@run_async
async def test_continuous_overlaps_turns_and_discards_late_work(monkeypatch, config, store):
    from types import SimpleNamespace

    from app import live_thinker, providers
    from app.agents import Agents
    from app.control import Controller
    from app.sim import Simulator
    from tests.conftest import brain_of

    providers.save(store, CHOICE)
    store.put("thinker:duck.gestures", "on")
    control = Controller(config, Simulator(), store)
    brain = brain_of(control)
    fleet = brain.fleet
    peer = fleet.join("owner")
    agents = Agents(fleet, brain)
    start = live_thinker.Start(peer=peer.id, duck="duck", epoch=control.epoch, seconds=4)
    session = live_thinker.LiveThinker(agents, start, lambda: "owner")
    t = time.monotonic()
    monkeypatch.setattr(live_thinker, "time", SimpleNamespace(monotonic=lambda: t))
    first = asyncio.Event()
    second = asyncio.Event()
    sent = []
    delivered = []
    calls = []

    async def react(choice, clip, expressions, previous, duck, **_):
        n = len(calls) + 1
        calls.append(previous)
        await (first if n == 1 else second).wait()
        return astra.Reaction(expression="yes", message=f"Turn {n}"), 16

    async def send_json(data):
        sent.append(data)
        if data["type"] == "confirm":
            session.confirmed.set()

    async def perform(reaction, seen):
        delivered.append(reaction.message)

    async def progress(condition):
        async with asyncio.timeout(1):
            while not condition():
                await asyncio.sleep(0.001)

    def feed():
        session.frames.extend(
            (t - 3.75 + i / 4, picture(i), bytes(astra.PCM_BYTES)) for i in range(astra.SAMPLES)
        )
        session.fresh.set()

    monkeypatch.setattr(astra, "react", react)
    monkeypatch.setattr(session, "perform", perform)
    main = asyncio.create_task(session.interact(SimpleNamespace(send_json=send_json)))
    try:
        feed()
        await progress(lambda: len(calls) == 1)
        store.add("Ada", "user", "A red scarf", "telegram")
        store.add("operator", "user", "There it is", "voice")
        t += 4
        control.effect_until = t + 2
        feed()
        await progress(lambda: len(calls) == 2)
        assert [row["channel"] for row in calls[1]] == ["telegram", "voice"]
        assert agents.thinker.analyzing == 2
        second.set()
        await progress(lambda: len(session.jobs) == 1)
        assert not delivered
        t += 2
        feed()
        await progress(lambda: delivered)
        first.set()
        await progress(lambda: not session.jobs)
        assert delivered == ["Turn 2"] and not main.done()
        assert [r["turn"] for r in sent if r["type"] == "thinking"] == [1, 2]
    finally:
        main.cancel()
        await asyncio.gather(main, return_exceptions=True)
        fleet.leave(peer)


def test_live_sessions_and_schedule_settings_are_per_duck(config):
    with browser(config) as client:
        configure(client, config)
        client.post("/api/ducks", json={"name": "Sky"}).raise_for_status()
        settings = {"on": False, "minutes": 60, "gestures": True, "telegram": False, "photos": False}
        assert client.get("/api/agents").json()["thinkers"]["sky"]["gestures"] is False
        state = client.put("/api/agents/thinker/sky", json=settings).json()["thinkers"]
        assert state["sky"]["minutes"] == 60 and state["duck"]["minutes"] == 15
        assert client.post("/api/agents/thinker/missing/now").status_code == 409
        with websocket(client, config) as main, live(client, config) as one, live(client, config) as two:
            assert enter(one, main)["type"] == "ready"
            state = packet(main)
            two.send_json(
                {
                    "peer": state["peer"],
                    "duck": "sky",
                    "epoch": state["ducks"]["sky"]["control"]["epoch"],
                    "seconds": 4,
                }
            )
            assert two.receive_json()["type"] == "ready"
            active = client.get("/api/agents").json()["thinkers"]
            assert all(active[key]["live"] == key for key in active)
            one.send_bytes(b"\xff" * 4)
            assert one.receive_json()["type"] == "end"
            active = client.get("/api/agents").json()["thinkers"]
            assert active["sky"]["live"] and not active["duck"]["live"]
            two.send_bytes(b"\xff" * 4)
            assert two.receive_json()["type"] == "end"
    with browser(config) as client:
        sign_in(client, config)
        assert client.get("/api/agents").json()["thinkers"]["sky"]["minutes"] == 60
        client.delete("/api/ducks/sky").raise_for_status()
        client.post("/api/ducks", json={"name": "Sky"}).raise_for_status()
        fresh = client.get("/api/agents").json()["thinkers"]["sky"]
        assert not fresh["gestures"] and fresh["minutes"] == 0


def test_robot_checks_work_without_panel_and_release_the_microphone(hardware_config, robot, monkeypatch):
    from itertools import count

    from app import robot_thinker

    ticks = count()
    monkeypatch.setattr(robot, "snapshot", lambda: b"\xff\xd8" + str(next(ticks)).encode())
    turns = []

    async def react(choice, clip, expressions, previous, duck, **_):
        turns.append((duck, clip, expressions, previous))
        return astra.Reaction(expression="observe", message="A person is waving."), 16

    monkeypatch.setattr(astra, "react", react)
    cfg = hardware_config
    with browser(cfg, robot) as client:
        configure(client, cfg)
        key = client.post("/api/agents/device/duck/pair").json()["key"]
        settings = {
            "on": True,
            "minutes": 0,
            "gestures": True,
            "telegram": False,
            "photos": False,
            "senses": True,
        }
        path = "/api/agents/thinker/duck"
        assert client.put(path, json=settings).status_code == 409

        def duck():
            return client.get("/api/agents").json()["thinkers"]["duck"]

        assert not duck()["set_up"] and client.put(path + "/on", json={"on": True}).status_code == 409, (
            "What it costs is said on its page, before the first time"
        )
        del client.headers["Origin"]
        connection = client.websocket_connect(
            cfg.origin.replace("http", "ws", 1) + "/ws/duck-audio/duck",
            headers={"Authorization": "Bearer " + key},
        )
        client.headers["Origin"] = cfg.origin
        with connection as device:
            assert client.put(path, json=settings).is_success
            ready = device.receive_json()
            assert ready["type"] == "ready" and ready["capture_only"]
            assert not client.app.state.fleet.tabs
            # A microphone goes on for as long as it is on. A pause in it makes the Thinker listen anew.
            for _ in range(80):
                for n in range(2):
                    device.send_bytes(b"\x01\x02" * 2000)
                time.sleep(0.22)
                if rows := client.get("/api/chat/history").json()["rows"]:
                    break
            assert rows and rows[-1]["duck"] == "Duck" and rows[-1]["text"] == "A person is waving."
            assert (
                turns[0][0] == "Duck"
                and len(turns[0][1].audio) == 4 * 16000 * 2
                and turns[0][2] == ["observe"]
            )
            assert not any("express" in method for method, _ in robot.sent)
            assert client.put(path, json={**settings, "on": False, "senses": False}).is_success
            assert device.receive_json()["type"] == "end"
            assert not duck()["listening"]
            assert client.get(path + "/turns").json()["turns"][-1]["parts"][0]["type"] == "frames"
            # The switch in the header brings it back as it was, with its eyes and ears.
            for _ in range(2):
                on = client.put(path + "/on", json={"on": True}).json()["thinkers"]["duck"]
                assert on["on"] and on["senses"] and on["minutes"] == 0 and on["gestures"] and on["set_up"]
                assert device.receive_json()["type"] == "ready"
                off = client.put(path + "/on", json={"on": False}).json()["thinkers"]["duck"]
                assert not off["on"] and not off["senses"]
                assert device.receive_json()["type"] == "end"
            deaf = {**settings, "senses": False, "minutes": 15}
            assert (
                client.put(path, json=deaf).is_success
                and client.put(path + "/on", json={"on": False}).is_success
            )
            on = client.put(path + "/on", json={"on": True}).json()["thinkers"]["duck"]
            assert on["on"] and not on["senses"] and on["minutes"] == 15, (
                "It listens only when that was chosen"
            )
            assert client.put(path, json=settings).is_success
            assert client.put(path + "/on", json={"on": False}).is_success
        # Without its bridge it says what is missing, and does not go on half blind.
        for _ in range(50):
            missing = client.put(path + "/on", json={"on": True})
            if missing.status_code == 409:
                break
            client.put(path + "/on", json={"on": False})
            time.sleep(0.02)
        assert "audio bridge" in missing.json()["detail"] and not duck()["on"], missing.text
    assert len(robot_thinker.convert(24000, b"\x00\x10" * 480)) == 640


@run_async
async def test_robot_thinker_only_moves_when_nobody_pressed_stop(ctl, store, robot, monkeypatch):
    from app import providers, robot_thinker
    from app.agents import Agents
    from app.control import Command
    from tests.conftest import brain_of

    providers.save(store, CHOICE)
    store.put("agent_gestures", "on")
    store.put("thinker:duck.gestures", "on")
    store.put("thinker:duck.senses", "on")
    brain = brain_of(ctl)
    thinker = Agents(brain.fleet, brain).thinker
    link = object()
    monkeypatch.setattr(thinker, "bridge", lambda: link)
    monkeypatch.setattr(robot, "snapshot", lambda: b"image")
    owner = brain.fleet.join("owner")
    await ctl.perform(owner, Command(action="arm", epoch=0, stamp=time.monotonic()))
    robot.last_state = robot.last_health = time.monotonic()
    changes = []

    async def mock_react(choice, clip, expressions, previous, duck, **_):
        assert "curious" in expressions
        if changes:
            await ctl.stop("operator")
        return astra.Reaction(expression="curious", message="Hello!"), 16

    monkeypatch.setattr(astra, "react", mock_react)

    async def express(*args, **_):
        changes.append(args)
        return {}, 0

    monkeypatch.setattr(robot_thinker, "express", express)
    await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), link)
    assert len(changes) == 1 and changes[0][0] is ctl and changes[0][1].identity == "house"
    await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), link)
    assert len(changes) == 1
    await ctl.stop("operator", release=True)
    assert not robot_thinker.available(thinker)


@run_async
async def test_live_interaction_hears_through_the_duck_microphone(ctl, store, robot, monkeypatch):
    from types import SimpleNamespace

    from app import live_thinker, providers
    from app.agents import Agents
    from app.control import Command
    from tests.conftest import brain_of

    providers.save(store, CHOICE)
    for key in ("agent_gestures", "agent_camera", "thinker:duck.gestures"):
        store.put(key, "on")
    brain = brain_of(ctl)
    agents = Agents(brain.fleet, brain)
    owner = brain.fleet.join("owner")
    await ctl.perform(owner, Command(action="arm", epoch=0, stamp=time.monotonic()))
    robot.last_state = robot.last_health = time.monotonic()
    monkeypatch.setattr(robot, "snapshot", lambda: b"image")
    start = live_thinker.Start(peer=owner.id, duck="duck", epoch=ctl.epoch, seconds=4)
    session = live_thinker.LiveThinker(agents, start, lambda: "owner")
    session.heard = bytearray()
    sound, messages = asyncio.Queue(), asyncio.Queue()
    jobs = [
        asyncio.create_task(session.hear(sound)),
        asyncio.create_task(session.receive(SimpleNamespace(receive=messages.get))),
    ]
    try:
        await sound.put((24000, b"\x07\x00" * 48000))
        await asyncio.sleep(0.01)
        assert len(session.heard) == astra.FPS * astra.PCM_BYTES, "Only the latest second is kept"
        silence = astra.PCM_BYTES.to_bytes(4, "big") + bytes(astra.PCM_BYTES)
        await messages.put({"type": "websocket.receive", "bytes": silence})
        async with asyncio.timeout(1):
            while not session.frames:
                await asyncio.sleep(0.001)
        assert session.frames[0][1:] == (b"image", b"\x07\x00" * (astra.PCM_BYTES // 2))
    finally:
        for job in jobs:
            job.cancel()
        await asyncio.gather(*jobs, return_exceptions=True)
        brain.fleet.leave(owner)


@run_async
async def test_astra_watches_a_longer_recording_without_sound(monkeypatch):
    seen = mock_api(monkeypatch)
    recording = astra.Clip([picture(i) for i in range(6 * astra.FPS)], bytes(6 * astra.RATE * 2), 6, False)
    answer, count = await astra.watch(CHOICE, recording, "Did anyone walk past?", "Duck")
    assert count == 4 and json.loads(answer)["message"] == "Hello!"
    assert "text" not in seen[0], "A free-text answer, not a reaction"
    assert "6-second recording" in seen[0]["instructions"] and "no sound" in seen[0]["instructions"]
    assert seen[0]["input"][0]["content"][1]["text"] == "Question: Did anyone walk past?"
    assert seen[1]["input"][-1]["output"] == {**seen[1]["input"][-1]["output"], "duration_seconds": 6}
    assert not seen[1]["input"][-1]["output"]["has_audio"]
    assert "audio" not in seen[2]["input"][-1]["output"], "No sound is sent for a silent recording"
