import asyncio
import io
import json
import sys
import time
from contextlib import asynccontextmanager
from types import SimpleNamespace

import av
import pytest
from PIL import Image

from app import hardware
from app.hardware import Hardware, jpeg, negotiate
from app.protocol import API_VERSION, ZERO, Device, Refused, Rpc
from app.sim import Simulator
from tests.conftest import run_async


class Signal:
    packets = None

    def __init__(self, *messages):
        self.inbound = asyncio.Queue()
        self.outbound = []
        for message in messages:
            self.inbound.put_nowait(message)

    async def message(self):
        return await self.inbound.get()

    async def send(self, data):
        self.outbound.append(data)


class Channel:
    readyState = "open"
    bufferedAmount = 0
    label = "control"

    def __init__(self):
        self.calls = []
        self.callbacks = {}

    def on(self, key, callback):
        self.callbacks[key] = callback

    def send(self, data):
        self.calls.append(json.loads(data))


def test_unlimited_movement_omits_the_limits_list_on_the_wire():
    state = Simulator().state
    del state["move"]["limited_by"]
    device = Device()
    rpc = Rpc(device, Channel())
    rpc.receive(json.dumps({"jsonrpc": "2.0", "method": "robot.state", "params": state}))
    assert device.online() and device.state["move"]["limited_by"] == []
    stamp = device.last_state
    for malformed in (True, None, "deadman", [3]):
        state["move"]["limited_by"] = malformed
        rpc.receive(json.dumps({"jsonrpc": "2.0", "method": "robot.state", "params": state}))
        assert device.last_state == stamp


def test_only_valid_packets_refresh_telemetry():
    good = Simulator().state
    device = Device()
    rpc = Rpc(device, Channel())
    for packet in [b"broken", "null", "[]", "{}", '{"method":"robot.state"}']:
        rpc.receive(packet)
    for change in [
        {"head": []},
        {"move": {}},
        {"joints": None},
        {"joints": [True] * 15},
        {"joints": [1, 2]},
        {"joints": [float("inf")] * 15},
    ]:
        rpc.receive(json.dumps({"method": "robot.state", "params": {**good, **change}}))
    assert not device.online()
    rpc.receive(json.dumps({"method": "robot.state", "params": good}))
    assert device.online() and device.state == good
    rpc.receive('{"method":"media.video","params":{"rotate":-90}}')
    assert device.rotation == 270
    device.frame, device.frame_time = b"jpeg", time.monotonic()
    assert device.snapshot() == b"jpeg"
    device.frame_time -= 2
    assert device.snapshot() is None
    rpc.close()
    device.clear()
    rpc.receive(json.dumps({"method": "robot.state", "params": good}))
    assert not device.online() and not device.state and not device.snapshot(), (
        "A late message counts no more"
    )


@run_async
async def test_out_of_order_acknowledgements_and_rejections():
    channel = Channel()
    rpc = Rpc(Device(), channel)
    calls = [asyncio.create_task(rpc.call("robot.sound", {"tag": name})) for name in ("coo", "greet")]
    await asyncio.sleep(0)
    assert [p["id"] for p in channel.calls] == [1, 2]
    rpc.receive(json.dumps({"id": 2, "result": {"accepted": False, "reason": "wait"}}))
    rpc.receive(json.dumps({"id": 1, "result": {"accepted": True}}))
    assert await calls[0] == {"accepted": True}
    with pytest.raises(Refused, match="wait"):
        await calls[1]
    with pytest.raises(Refused, match="No acknowledgement"):
        await rpc.call("hello", timeout=0.005)
    rpc.receive('{"id":3,"result":{"accepted":true}}')
    assert not rpc.pending
    task = asyncio.create_task(rpc.call("robot.do"))
    await asyncio.sleep(0)
    rpc.receive('{"id":4,"error":{"code":-32601,"message":"Unknown skill"}}')
    with pytest.raises(Refused, match="Unknown skill"):
        await task
    task = asyncio.create_task(rpc.call("robot.health"))
    await asyncio.sleep(0)
    rpc.close()
    with pytest.raises(Refused, match="Lost control"):
        await task
    assert not rpc.pending


@run_async
async def test_drive_is_a_notification_and_stop_survives_congestion(hardware_config):
    device = Hardware(hardware_config)
    with pytest.raises(Refused):
        device.drive(ZERO)
    channel = Channel()
    device.rpc = Rpc(device, channel)
    device.drive(ZERO)
    assert channel.calls == [{"method": "robot.move", "jsonrpc": "2.0", "params": ZERO}]
    channel.bufferedAmount = 9000
    with pytest.raises(Refused, match="congested"):
        device.drive(ZERO)
    task = asyncio.create_task(device.command("robot.stop", {}))
    await asyncio.sleep(0)
    assert channel.calls[-1]["method"] == "robot.stop"
    device.rpc.receive('{"id":1,"result":{}}')
    with pytest.raises(Refused, match="Missing robot acknowledgement"):
        await task
    channel.readyState = "closed"
    with pytest.raises(Refused, match="closed"):
        await device.command("robot.stop", {})


class PeerConnection:
    remoteDescription = None
    connectionState = "connected"

    def __init__(self, configuration=None):
        self.events = {}
        self.ice = []
        self.closed = False

    def on(self, event):
        def decorate(fn):
            self.events[event] = fn
            return fn

        return decorate

    async def setRemoteDescription(self, value):
        self.remoteDescription = value

    async def createAnswer(self):
        return SimpleNamespace(type="answer", sdp="answer")

    async def setLocalDescription(self, value):
        self.localDescription = SimpleNamespace(sdp=value.sdp + "-with-candidates")

    async def addIceCandidate(self, candidate):
        assert self.remoteDescription
        self.ice.append(candidate)

    async def close(self):
        self.closed = True


def welcome():
    return [
        {"type": "welcome"},
        {"type": "list", "producers": [{"id": "camera"}]},
        {"type": "sessionStarted", "sessionId": "one"},
    ]


@run_async
async def test_signal_transcript_discards_foreign_session_and_buffers_ice():
    pc = PeerConnection()
    signal = Signal(
        *welcome(),
        {"type": "peer", "sessionId": "other", "sdp": {"type": "offer", "sdp": "wrong"}},
        {"type": "peer", "sessionId": "one", "ice": {"candidate": "candidate:host", "sdpMLineIndex": 1}},
        {"type": "peer", "sessionId": "one", "sdp": {"type": "offer", "sdp": "robot"}},
        {"type": "peer", "sessionId": "one", "ice": {"candidate": ""}},
        {"type": "endSession", "sessionId": "one"},
    )
    with pytest.raises(Refused, match="ended"):
        await negotiate(signal, pc, SimpleNamespace, lambda s: SimpleNamespace(parsed=s), None)
    assert pc.remoteDescription.sdp == "robot"
    assert pc.ice[0].sdpMLineIndex == 1 and pc.ice[0].parsed == "host"
    assert pc.ice[1] is None
    assert signal.outbound == [
        {"type": "list"},
        {"type": "startSession", "peerId": "camera"},
        {"type": "peer", "sessionId": "one", "sdp": {"type": "answer", "sdp": "answer-with-candidates"}},
    ]


@pytest.mark.parametrize("producers", [[], [{"id": "one"}, {"id": "two"}]])
@run_async
async def test_ambiguous_media_sources_fail_closed(producers):
    with pytest.raises(Refused, match="one camera"):
        await negotiate(
            Signal({"type": "list", "producers": producers}), PeerConnection(), None, None, None
        )


def test_real_video_frame_rotation_and_bounding():
    source = Image.new("RGB", (1200, 800), "blue")
    source.paste("red", (0, 0, 600, 800))
    frame = av.VideoFrame.from_image(source)
    upright = Image.open(io.BytesIO(jpeg(frame, 90)))
    assert upright.size == (480, 720)
    assert upright.getpixel((20, 20))[0] > 240 and upright.getpixel((20, 700))[2] > 240
    assert Image.open(io.BytesIO(jpeg(frame, 0))).size == (960, 640)


@run_async
async def test_one_on_demand_control_channel_with_real_rpc(monkeypatch, hardware_config):
    pc, source = PeerConnection(), Simulator()
    device = Hardware(hardware_config)
    channel = Channel()
    offer = {"type": "offer", "sdp": "robot"}
    signal = Signal(*welcome(), {"type": "peer", "sessionId": "one", "sdp": offer})

    @asynccontextmanager
    async def fake_gateway(config, roads):
        assert config == hardware_config
        yield signal

    def answer(raw):
        msg = json.loads(raw)
        channel.calls.append(msg)
        responses = {
            "hello": {"api_version": API_VERSION, "daemon_version": "1.0.0"},
            "robot.subscribe": source.capabilities,
            "robot.policies": source.policies,
            "robot.health": source.health,
            "media.video": {"rotate": -90},
            "system.info": {"name": "duck-ab12", "serial": "test-serial", "uptime_seconds": 5},
            "robot.volume": {"volume": 60},
        }
        if msg["method"] == "robot.subscribe":
            channel.callbacks["message"](json.dumps({"method": "robot.state", "params": source.state}))
        if "id" in msg:
            data = responses.get(msg["method"], {"accepted": True})
            channel.callbacks["message"](json.dumps({"id": msg["id"], "result": data}))

    channel.send = answer
    monkeypatch.setattr(hardware, "gateway", fake_gateway)
    monkeypatch.setitem(
        sys.modules,
        "aiortc",
        SimpleNamespace(
            RTCConfiguration=SimpleNamespace,
            RTCPeerConnection=lambda configuration: pc,
            RTCSessionDescription=SimpleNamespace,
        ),
    )
    monkeypatch.setitem(sys.modules, "aiortc.sdp", SimpleNamespace(candidate_from_sdp=None))
    worker = asyncio.create_task(device.run())
    try:
        await asyncio.sleep(0)
        assert not pc.events
        device.wanted.set()
        async with asyncio.timeout(2):
            while not signal.outbound or not pc.remoteDescription:
                await asyncio.sleep(0.005)
            pc.events["datachannel"](channel)
            while device.loudness is None:
                await asyncio.sleep(0.005)
            assert device.online() and device.rotation == 270
            assert device.beacon == 0xAEFF, "the id other ducks hear it by, from its serial"
            assert [m["method"] for m in channel.calls] == [
                "hello",
                "robot.subscribe",
                "media.video",
                "system.info",
                "robot.policies",
                "robot.skills",
                "robot.health",
                "robot.mode",
                "robot.volume",
            ]
            assert channel.calls[0]["params"] == {
                "api_version": API_VERSION,
                "client": "quack-the-microduck",
            }
            assert channel.calls[1]["params"]["hz"] == 15
            await device.command("robot.stop", {})
            device.wanted.clear()
            while not pc.closed:
                await asyncio.sleep(0.005)
            assert not device.online() and not device.rpc
    finally:
        worker.cancel()
        await asyncio.gather(worker, return_exceptions=True)


AHEAD = {"pos": [0.05, 0, 0.2], "quat": [0.5, -0.5, 0.5, -0.5]}


@pytest.mark.parametrize("rotation", [0, 90, 180, 270])
@run_async
async def test_a_click_in_the_picture_becomes_a_point_to_look_at(hardware_config, rotation):
    device, asked = Hardware(hardware_config), []

    class Channel:
        async def call(self, method, params, timeout=5, shape=dict):
            asked.append((method, params))
            return {"head": {}, "clamped": False}

    device.rpc, device.rotation = Channel(), rotation
    device.state = {**Simulator().state, "frames": {"camera": AHEAD}}
    device.video = {
        "width": 1280,
        "height": 720,
        "intrinsics": {"fx": 1065, "fy": 1065, "cx": 640, "cy": 360},
    }
    assert await device.aim(0, 0, 1.33) == "Looking there"
    middle = asked[-1][1]
    assert asked[-1][0] == "robot.look"
    assert (
        middle["x"] == pytest.approx(1.55)
        and middle["y"] == pytest.approx(0)
        and middle["z"] == pytest.approx(0.2)
    )
    await device.aim(1, 0, 1.33)
    right = asked[-1][1]
    await device.aim(0, 1, 1.33)
    down = asked[-1][1]
    assert right["y"] < -0.4 and right["z"] == pytest.approx(0.2, abs=1e-3)
    assert down["z"] < -0.2 and down["y"] == pytest.approx(0, abs=1e-3)
    device.state["frames"] = None
    with pytest.raises(Refused, match="where its camera points"):
        await device.aim(0, 0, 1)


@run_async
async def test_streams_start_when_somebody_looks(hardware_config, monkeypatch):
    device, calls = Hardware(hardware_config), []
    beams = [[1, 0.1 * (c - 1), 0.1 * (r - 1)] for r in range(2) for c in range(2)]
    answers = {
        "map.grid": {"width": 1, "height": 1, "cells": "#"},
        "map.status": {"unavailable": None},
        "robot.model": {"tof_beams": beams},
        "tof.stream": {"accepted": True, "rows": 2, "cols": 2},
    }

    class Channel:
        async def call(self, method, params=None, timeout=5, shape=dict):
            calls.append(method)
            if method == "pad.input":
                raise Refused("No gamepad is paired")
            return answers.get(method, {})

    worker = asyncio.create_task(device._senses(Channel()))
    try:
        await asyncio.sleep(0.05)
        assert not calls
        for view in ("map", "depth", "pad"):
            device.watch(view)
        async with asyncio.timeout(2):
            while device.grid is None:
                await asyncio.sleep(0.02)
        await asyncio.sleep(0.3)
        assert calls.count("map.stream") == calls.count("tof.stream") == calls.count("pad.input") == 1
        assert device.trouble["pad"] == "No gamepad is paired" and device.grid["cells"] == "#"
    finally:
        worker.cancel()
        await asyncio.gather(worker, return_exceptions=True)

    rpc = Rpc(device, SimpleNamespace(readyState="open", bufferedAmount=0, send=lambda data: None))

    def tell(method, params):
        rpc.receive(json.dumps({"jsonrpc": "2.0", "method": method, "params": params}))

    tell("tof.frame", {"rows": 2, "cols": 2, "distance_mm": [100, 200, 300, -5], "status": [5, 9, 5, 5]})

    assert device.depths() == {"rows": 2, "cols": 2, "mm": [None, 300, 200, 100]}
    tell("tof.frame", {"rows": 2, "cols": 2, "distance_mm": [100, 200], "status": []})
    assert device.depths() is None
    tell(
        "media.detections",
        {
            "source": "duck",
            "width": 640,
            "height": 480,
            "boxes": [
                {"x0": 320, "y0": 0, "x1": 640, "y1": 240, "score": 0.91, "label": "duck"},
                {"x0": None},
            ],
        },
    )
    assert device.boxes() == [{"label": "duck", "box": [0.5, 0, 1, 0.5], "score": 0.91}]
    tell("map.state", {"pose": {"x": 1, "y": 2, "yaw": 0}})
    assert device.map["pose"]["x"] == 1
    tell("pad.report", {"report": "attached", "device": {"name": "Xbox Wireless Controller"}})
    for name, kind, value in (("BTN_SOUTH", 1, 1), ("ABS_X", 3, -1200), ("SYN_REPORT", 0, 0)):
        tell(
            "pad.report",
            {"report": "frame", "events": [{"name": name, "kind": kind, "code": 0, "value": value}]},
        )
    assert device.pad == {
        "name": "Xbox Wireless Controller",
        "held": ["BTN_SOUTH"],
        "axes": {"ABS_X": -1200},
        "last": "BTN_SOUTH",
    }
    tell(
        "pad.report",
        {"report": "frame", "events": [{"name": "BTN_SOUTH", "kind": 1, "code": 0, "value": 0}]},
    )
    assert device.pad["held"] == [] and device.pad["last"] == "BTN_SOUTH", "A short press still shows"
    tell("pad.report", {"report": "frame"})
    tell("pad.report", {"report": "detached", "why": "gone"})
    assert device.pad is None
    tell("media.detections", {"source": "duck", "boxes": "broken"})
    device.clear()
    assert device.grid is None and not device.boxes() and not device.wants


def test_progress_has_no_ack_and_one_subscription():
    out = []
    device = Device()
    rpc = Rpc(
        device,
        SimpleNamespace(readyState="open", bufferedAmount=0, send=lambda p: out.append(json.loads(p))),
    )
    rpc.subscribe_updates()
    rpc.subscribe_updates()
    assert len(out) == 1 and out[0]["method"] == "update.subscribe" and not rpc.pending
    rpc.receive('{"method":"update.progress","params":{"component":"daemon","percent":5}}')
    assert device.progress["daemon"]["percent"] == 5
    rpc.receive(json.dumps({"id": out[0]["id"], "error": {"message": "Unavailable"}}))
    assert device.trouble["updates"] == "Unavailable"


def test_attached_pad_drops_and_imu():
    d = Device()
    d.pad_report(
        {
            "report": "attached",
            "device": {
                "name": "One",
                "buttons": [{"name": "A", "pressed": True}],
                "axes": [{"name": "X", "value": 55}],
            },
        }
    )
    assert d.pad["held"] == ["A"] and d.pad["axes"] == {"X": 55}
    d.pad_report({"report": "imu_attached", "device": {"name": "Two", "gyro_per_dps": 5}})
    d.pad_report({"report": "imu", "samples": [{"seq": 1}, {"seq": 2}]})
    d.pad_report({"report": "frame", "after_drop": True, "events": []})
    assert not d.pad["held"] and not d.pad["axes"] and d.pad["dropped"] == 1
    d.pad_report({"report": "detached"})
    assert d.pad is None and d.pad_imu["sample"]["seq"] == 2
    d.pad_report({"report": "imu_detached"})
    assert not d.pad_imu
    d.map = {"pose": {}}
    d.samples["map"] = time.monotonic() - 4
    assert d.sensor("map")["seen"] is None


@pytest.mark.parametrize("first", ["imu", "depth"])
@run_async
async def test_independent_sensor_sessions(hardware_config, monkeypatch, first):
    d = Hardware(hardware_config)
    active = set()

    async def connect(imu=False):
        assert imu
        active.add("imu")
        d.trouble["imu"] = "Sensor disabled"
        try:
            await asyncio.Event().wait()
        finally:
            active.remove("imu")

    class Channel:
        async def call(self, method, timeout=1):
            if method == "tof.stream":
                active.add("depth")
            return {}

    monkeypatch.setattr(d, "connect", connect)
    tasks = [asyncio.create_task(d._senses(Channel())), asyncio.create_task(d._head_sensor())]
    try:
        d.watch(first)
        await asyncio.sleep(0.35)
        assert active == {first}
        d.watch("depth" if first == "imu" else "imu")
        await asyncio.sleep(0.35)
        assert active == {"imu", "depth"} and d.trouble["imu"] == "Sensor disabled"
        d.wants.pop("imu")
        await asyncio.sleep(0.35)
        assert active == {"depth"}
    finally:
        for task in tasks:
            task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)


def test_skills_on_newer_firmware():
    d = Device()
    d.skills = {
        "missing": {"error": "not loaded"},
        "fallback": {"error": "not loaded", "entry_pose": "seated", "duration": 8},
    }
    d.policies = {"skills": ["fallback"]}
    assert set(d.moves()) == {"fallback"}
    fallback = d.moves()["fallback"]
    assert not fallback.seated and not fallback.trusted and fallback.seconds != 8


def test_roller_restrictions(ctl, robot):
    from app.control import Command

    robot.policies["mode"] = "roller"
    for args in ({"action": "play", "name": "solo"}, {"action": "seat", "name": "sit"}):
        with pytest.raises(Refused, match="walk mode"):
            ctl.request(Command(**args), "operator", None)
    with pytest.raises(Refused, match="walk mode"):
        ctl.plan(["sit"])
    robot.policies["sitting"] = True
    assert ctl.plan(["stand"])[0].name == "stand"
    assert ctl.request(Command(action="seat", name="stand"), "operator", None)[1] == "Stand"


def test_manual_skill_parameters_and_smoothing(ctl, robot):
    from app.control import Command

    robot.policies["skills"] = ["hop"]
    with pytest.raises(Refused, match="configured"):
        ctl.request(Command(action="move", name="hop", command=[0, 0, 0]), "operator", None)
    robot.skills = {"hop": {"name": "hop"}}

    async def run():
        for cmd in (
            Command(action="move", name="hop", command=[0.5, 0, 1]),
            Command(action="head", alpha=0.2),
        ):
            send, *_ = ctl.request(cmd, "operator", None)
            await send()
        assert robot.sent[0] == ("robot.do", {"skill": "hop", "command": [0.5, 0, 1]})
        assert robot.sent[1][1]["alpha"] == 0.2

    asyncio.run(run())


def test_simulated_kicks_are_lifetime_skills():
    d = Simulator()
    for i in range(2):
        d.play_game("soccer", {"active": True, "autonomous": True})
        d.room.ball = [0.1, 0.0]
        d.games_now(time.monotonic() + i * 3, 0.02, True)
    assert d.life["skills"]["kick"] == 2
    assert "kicks" not in d.life["tallies"]


@run_async
async def test_head_channel_does_not_replace_motion_or_depth(hardware_config, monkeypatch):
    device = Hardware(hardware_config)
    device.rpc = primary = Rpc(device, Channel())
    primary.told("tof.frame", {"seq": 33})
    channel = Channel()
    pc = PeerConnection()
    signal = Signal(
        *welcome(), {"type": "peer", "sessionId": "one", "sdp": {"type": "offer", "sdp": "robot"}}
    )

    @asynccontextmanager
    async def gateway(config, roads):
        yield signal

    monkeypatch.setattr(hardware, "gateway", gateway)
    monkeypatch.setitem(
        sys.modules,
        "aiortc",
        SimpleNamespace(
            RTCConfiguration=SimpleNamespace,
            RTCPeerConnection=lambda configuration: pc,
            RTCSessionDescription=SimpleNamespace,
        ),
    )
    monkeypatch.setitem(sys.modules, "aiortc.sdp", SimpleNamespace(candidate_from_sdp=None))
    worker = asyncio.create_task(device.connect(imu=True))
    try:
        async with asyncio.timeout(3):
            while not pc.remoteDescription:
                await asyncio.sleep(0.01)
            pc.events["datachannel"](channel)
            while not channel.calls:
                await asyncio.sleep(0.01)
            req = channel.calls[0]
            assert req["method"] == "head_imu.stream"
            message = channel.callbacks["message"]
            message(json.dumps({"id": req["id"], "result": {"accepted": True, "hz": 20}}))
            message('{"method":"tof.frame","params":{"seq":99}}')
            message('{"method":"head_imu.frame","params":{"seq":2}}')
            assert device.imu["seq"] == 2 and device.depth["seq"] == 33
            while "imu" not in device.sensors:
                await asyncio.sleep(0.01)
    finally:
        worker.cancel()
        await asyncio.gather(worker, return_exceptions=True)
    assert pc.closed and device.rpc is primary and device.depth["seq"] == 33
