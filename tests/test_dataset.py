import asyncio
import gzip
import io
import json
import math
import time
import wave
from types import SimpleNamespace
from zipfile import ZipFile

import pytest

from app import episodes
from app.control import Command, Controller
from app.dataset import archive, listing, timeline
from app.episodes import connect
from app.finder import Look
from app.recorder import Recorder
from app.sim import Simulator
from scripts.export_dataset import exclude
from tests.conftest import brain_of, run_async
from tests.test_agent import ask
from tests.test_fleet import invite, join
from tests.test_server import browser, packet, send, sign_in, websocket


def saved(client, size=1):
    for _ in range(60):
        data = client.get("/api/runs").json()
        assert not data["error"]
        if data["count"] == size:
            return data["runs"]
        time.sleep(0.05)
    pytest.fail("Run did not finish")


def test_automatic_runs_are_private_replayable_and_reviewable(config):
    with browser(config) as client:
        assert client.get("/api/runs").status_code == 401
        sign_in(client, config)
        settings = client.get("/api/runs").json()
        assert all(settings[k] for k in ("enabled", "camera", "audio", "text")), (
            "Everything is on by default"
        )
        client.post("/api/ducks", json={"name": "Sky"})
        friend, _ = join(client, config, invite(client).json()["url"])
        for path in ("runs", "runs/export", "runs/bad", "runs/id/camera/0"):
            assert friend.get("/api/" + path).status_code == 403
        with websocket(client, config) as sock:
            send(sock, "move", name="nope")
            packet(sock, "error")
            assert not client.get("/api/runs").json()["active"]
            send(sock, "drive", x=1, ducks=("sky", "duck"))
            packet(sock, "ack")
            left, right = saved(client, 2)
            assert left["group_id"] == right["group_id"] and left["id"] != right["id"]
            assert left["mode"] == "sim" and left["status"] == "idle" and left["images"] == 0
            key = left["id"]
            path = "/api/runs/" + key
            detail = client.get(path).json()
            assert [e["action"] for e in detail["events"]] == ["drive", "release"]
            assert any(f["applied"][0] > 0 for f in detail["frames"])
            assert len(detail["frames"]) >= 10 and detail["frames"][0]["t"] == 0
            label = {"task": "Cross the room", "note": "Stopped early", "outcome": "partial"}
            assert client.post(path, json=label).is_success
            assert client.get("/api/runs?outcome=partial").json()["count"] == 1
            assert left["picture"] is None
            # Every word has to be in the task, the title, the note or the duck's name.
            for words, count in (
                ("ROOM early", 1),
                ("room " + left["duck"], 1),
                ("room later", 0),
                ("100%", 0),
            ):
                found = client.get("/api/runs", params={"q": words}).json()
                assert found["count"] == len(found["runs"]) == count, words
            assert client.get("/api/runs/export?q=nowhere").status_code == 404
            assert client.get("/api/runs/export?q=room").is_success
            assert client.get("/api/runs/export?outcome=success").status_code == 404
            data = client.get("/api/runs/export?outcome=partial")
            with ZipFile(io.BytesIO(data.content)) as z:
                assert z.testzip() is None
                assert len(z.namelist()) == 5
                assert len(json.loads(z.read("schema.json"))["joints"]) == 15
                folder = f"episodes/{key}/"
                trace = json.loads(z.read(folder + "ecot.json"))
                assert trace["task"] == label["task"] and trace["outcome"] == "partial"
                assert trace["action_chunks"][0]["tool_use_id"] == trace["messages"][2]["tool_call_id"]
                assert config.owner not in repr(trace)
            assert client.delete(path).is_success
            assert client.get(path).status_code == 404
            assert client.post(
                "/api/runs/settings",
                json={"enabled": False, "camera": False, "audio": False, "text": False},
            ).is_success
        with websocket(client, config) as sock:
            send(sock, "head", yaw=12)
            packet(sock, "ack")
            assert not client.get("/api/runs").json()["active"]
    with browser(config) as client:
        sign_in(client, config)
        data = client.get("/api/runs").json()
        assert not data["enabled"] and data["count"] == 1


@run_async
async def test_motion_turn_is_linked_without_idle_or_private_memory(config, store):
    ctl = Controller(config, Simulator(), store)
    brain = brain_of(ctl)
    fleet = brain.fleet
    fleet.start()
    peer = fleet.join("tester")
    ds = fleet.dataset
    try:
        await ask(brain, peer, "How are you?")
        assert not ctl.capture.key
        await ask(brain, peer, "Look left, then chirp")
        assert ctl.capture.key
        await asyncio.sleep(1.35)
    finally:
        await fleet.close()
    db = connect(ds.path)
    (row,) = db.execute("SELECT * FROM runs")
    assert row["task"] == "Look left, then chirp" and row["reply"]
    assert row["source"] == "chat" and row["status"] == "idle"
    frames, events = timeline(db, row["id"])
    assert events[0]["tool"] == "duck_perform" and events[0]["action"] == "combo"
    assert frames[-1]["t"] > events[-1]["t"]
    assert events[-1]["action"] == "tool_result" and events[-1]["ok"]
    assert events[-1]["call"] == events[0]["call"] and events[-1]["result"]
    assert "How are you?" not in repr(dict(row))
    assert not episodes.public_text("my password is XYZ")
    db.close()


@run_async
async def test_optional_camera_and_interruptions(hardware_config, robot, store):
    ctl = Controller(hardware_config, robot, store)
    fleet = brain_of(ctl).fleet
    fleet.start()
    peer = fleet.join("test")
    ds = fleet.dataset
    try:
        robot.frame, robot.frame_time = b"jpeg", time.monotonic()
        tags = {"tags": [{"id": 197}]}
        robot.tagged = (robot.frame_time, robot.frame, tags)
        for action in ("arm", "head"):
            await ctl.perform(peer, Command(action=action, epoch=ctl.epoch, stamp=time.monotonic(), yaw=5))
        await asyncio.sleep(0.35)
        key = ctl.capture.key
    finally:
        await fleet.close()
    db = connect(ds.path)
    (row,) = db.execute("SELECT * FROM runs")
    assert row["status"] == "shutdown" and row["images"] == 1
    # Its middle has no picture, so the only one there is stands for the run.
    assert row["frames"] > 2 and listing(db, 0, "", "")["runs"][0]["picture"] == 0
    frames, _ = timeline(db, key)
    assert frames[0]["image"] == 0 and frames[-1]["image"] is None
    assert frames[0]["apriltags"] == tags and frames[-1]["apriltags"] is None
    with ZipFile(io.BytesIO(b"".join(archive(ds.path, [key])))) as z:
        assert not any("camera" in name for name in z.namelist()), "The camera is shared only when chosen"
        assert json.loads(z.read(f"episodes/{key}/frames.jsonl").splitlines()[0])["apriltags"] is None
    with ZipFile(io.BytesIO(b"".join(archive(ds.path, [key], {"camera"})))) as z:
        assert z.read(f"episodes/{key}/camera/000000.jpg") == b"jpeg"
        assert json.loads(z.read(f"episodes/{key}/frames.jsonl").splitlines()[0])["apriltags"] == tags
    db.execute("UPDATE runs SET status='active'")
    db.commit()
    episodes.initialize(ds.path)
    assert db.execute("SELECT status FROM runs").fetchone()[0] == "interrupted"
    db.close()


@run_async
async def test_runs_keep_the_camera_odometry_imu_map_and_depth(hardware_config, robot, store):
    ctl = Controller(hardware_config, robot, store)
    fleet = brain_of(ctl).fleet
    fleet.start()
    peer = fleet.join("test")
    robot.video.update(width=1280, height=720, rotate=0, intrinsics={"calibrated": True, "fx": 900.0})
    feel = robot.update
    robot.update = lambda state: feel(
        {
            **state,
            "imu": {"gyro": [math.nan, 0.0, 0.1], "quat": [1.0, 0.0, 0.0, 0.0]},
            "impact_guard": [0] * 15,
        }
    )
    look = Look(
        words=["sock"],
        state="ok",
        boxes=[{"label": "cup", "box": [0, 0, 1, 1]}],
        taken=time.monotonic() - 5,
    )
    ctl.finder = SimpleNamespace(at=lambda slug: look, packet=lambda control: None)
    robot.sensors["imu"] = {"sensor": "LSM6DSV16X", "hz": 60}
    robot.imu = {
        "seq": 5,
        "t_ns": 7,
        "gyro": [0.1, 0.0, 0.0],
        "accel": [0.0, 0.0, 9.8],
        "quat": [1, 0, 0, 0],
    }
    robot.samples["imu"] = time.monotonic() + 9
    try:
        robot.frame, robot.frame_time = b"jpeg", time.monotonic()
        for action in ("arm", "head"):
            await ctl.perform(peer, Command(action=action, epoch=ctl.epoch, stamp=time.monotonic(), yaw=5))
        ctl.effect_until = time.monotonic() + 5
        await asyncio.sleep(0.5)
        key = ctl.capture.key
        assert robot.watched("camera"), "Locate Anything looks during a run also when nobody watches"
        assert ctl.read_until > time.monotonic(), (
            "Recording the camera keeps the video coming while it plays"
        )
        assert robot.watched("map") and robot.watched("depth"), "A run keeps the map and depth streams on"
        # Most runs are over before the answer about their pictures is there. The one so far was about an older picture.
        ctl.capture.end("idle")
        look.taken = robot.frame_time + 0.03
        look.boxes = [{"label": "sock", "box": [0.1, 0.2, 0.3, 0.4]}]
        await asyncio.sleep(0.1)
    finally:
        await fleet.close()
    with ZipFile(io.BytesIO(b"".join(archive(fleet.dataset.path, [key])))) as z:
        run = json.loads(z.read(f"episodes/{key}/run.json"))
        frames = [json.loads(line) for line in z.read(f"episodes/{key}/frames.jsonl").splitlines()]
        schema = json.loads(z.read("schema.json"))
    with ZipFile(io.BytesIO(b"".join(archive(fleet.dataset.path, [key], {"camera"})))) as z:
        whole = [json.loads(line) for line in z.read(f"episodes/{key}/frames.jsonl").splitlines()]
        talk = json.loads(z.read(f"episodes/{key}/ecot.json"))
    assert {frame["found"] for frame in frames} == {None}, (
        "What was found in a picture is shared with the pictures"
    )
    [(at, found)] = [(frame["image_t"], frame["found"]) for frame in whole if frame["found"]]
    assert found == {"words": ["sock"], "boxes": look.boxes, "image_t": pytest.approx(at + 0.03, abs=1e-5)}
    assert json.loads(talk["messages"][2]["content"])["observation"]["found"] == found
    assert run["setup"]["head_imu"]["sensor"] == "LSM6DSV16X"
    assert frames[-1]["head_imu"] == {k: robot.imu[k] for k in ("t_ns", "gyro", "accel", "quat")}
    assert run["setup"]["camera"]["intrinsics"]["fx"] == 900 and run["setup"]["model"]["tof_beams"]
    last = frames[-1]
    assert len(last["odom"]["position"]) == 3 and last["imu"]["gyro"] == [None, 0.0, 0.1]
    assert len(last["map_pose"]) == 3 and last["map_lost"] is None
    assert last["depth"]["rows"] * last["depth"]["cols"] == len(last["depth"]["mm"])
    assert last["sensor_frames"]["tof"]["quat"] and last["impact_guard"] == [0] * 15
    assert {"odom", "imu", "head_imu", "found", "map_pose", "depth", "setup"} <= schema.keys()


@run_async
async def test_a_take_with_the_record_button_is_also_a_dataset_run(hardware_config, robot, store):
    ctl = Controller(hardware_config, robot, store)
    fleet = brain_of(ctl).fleet
    fleet.start()
    recorder = Recorder(ctl)
    try:
        await robot.ticked()
        robot.frame, robot.frame_time = b"jpeg", time.monotonic()
        recorder.start()
        await asyncio.sleep(1.6)
        assert ctl.capture.key, "Still open while recording, though the duck stands idle"
        await recorder.stop()
        await asyncio.sleep(1.4)
        assert not ctl.capture.key, "Closed once the take ends"
    finally:
        await fleet.close()
    db = connect(fleet.dataset.path)
    (row,) = db.execute("SELECT * FROM runs")
    assert row["source"] == "recording" and row["seconds"] > 1.5
    take = json.loads(gzip.decompress(recorder.path(recorder.takes()[0]["id"]).read_bytes()))
    assert take["frames"][-1]["odom"]["position"] and len(take["frames"][-1]["map_pose"]) == 3
    db.close()


@run_async
async def test_a_held_duck_does_not_keep_its_own_run_and_camera_going(hardware_config, robot, store):
    ctl = Controller(hardware_config, robot, store)
    fleet = brain_of(ctl).fleet
    fleet.start()
    robot.idle = lambda: False
    recorder = Recorder(ctl)
    try:
        await robot.ticked()
        recorder.start()
        await asyncio.sleep(0.4)
        await recorder.stop()
        await asyncio.sleep(0.3)
        assert ctl.capture.key and not robot.idle(), "Held, so the run stays open while the link is up"
        asked = ctl.read_until
        await asyncio.sleep(0.5)
        assert ctl.read_until == asked, "The run alone does not keep asking for the camera"
    finally:
        await fleet.close()


def test_recorder_storage_failure_does_not_block_stop(config, monkeypatch):
    monkeypatch.setattr(episodes, "RESERVE", 1 << 60)
    with browser(config) as client:
        sign_in(client, config)
        with websocket(client, config) as sock:
            send(sock, "drive", x=1)
            packet(sock, "ack")
            packet(sock, where=lambda m: m["state"]["capture_error"])
            assert client.post("/api/control/stop", json={}).is_success
            assert client.get("/api/runs").json()["error"]


@run_async
async def test_long_game_segments_and_pausing_are_explicit(config, store, monkeypatch):
    monkeypatch.setattr(episodes, "SEGMENT", 0.3)
    ctl = Controller(config, Simulator(), store)
    fleet = brain_of(ctl).fleet
    fleet.start()
    ds = fleet.dataset
    try:
        peer = fleet.join("tester")
        await ctl.perform(
            peer, Command(action="play", name="ball", on=True, epoch=ctl.epoch, stamp=time.monotonic())
        )
        first = ctl.capture.key
        await asyncio.sleep(0.42)
        assert first and ctl.capture.key and ctl.capture.key != first
        ds.configure(False, False, False, False)
        assert not ctl.capture.key and "ball" in ctl.games
        await ctl.end_games(["ball"], "operator")
    finally:
        await fleet.close()
    db = connect(ds.path)
    records = db.execute("SELECT * FROM runs ORDER BY ts").fetchall()
    assert len(records) >= 2
    assert len({r["group_id"] for r in records}) == 1
    assert records[0]["status"] == "continued" and records[-1]["status"] == "paused"
    db.close()


@run_async
async def test_agent_text_is_recorded_and_shared_only_when_chosen(config, store):
    ctl = Controller(config, Simulator(), store)
    brain = brain_of(ctl)
    fleet = brain.fleet
    fleet.start()
    try:
        peer = fleet.join("tester")
        await ask(brain, peer, "Please look left")
        await ctl.stop("operator")
    finally:
        await fleet.close()
    db = connect(fleet.dataset.path)
    (row,) = db.execute("SELECT * FROM runs")
    _, events = timeline(db, row["id"])
    assert (
        row["status"] == "stopped" and row["reply"] and row["task"] == row["prompt"] == "Please look left"
    )
    assert any(e["action"] == "tool_result" and e["result"] for e in events)
    assert events[-1]["action"] == "stop"
    db.close()
    folder = f"episodes/{row['id']}/"
    for share, said in (((), False), (("text",), True)):
        with ZipFile(io.BytesIO(b"".join(archive(fleet.dataset.path, [row["id"]], share)))) as z:
            run = json.loads(z.read(folder + "run.json"))
            trace = z.read(folder + "ecot.json").decode() + z.read(folder + "events.jsonl").decode()
        assert ("Please" in run["task"] + trace) == said and bool(run["reply"]) == said
        assert run["task"] and run["shared"] == list(share)


@run_async
async def test_runs_record_full_rate_video_and_sound_and_share_them_only_when_chosen(
    hardware_config, robot, store
):
    import av
    import numpy as np

    ctl = Controller(hardware_config, robot, store)
    fleet = brain_of(ctl).fleet
    fleet.start()
    peer = fleet.join("test")

    class Bridge:
        def __init__(self):
            self.taps = set()

        async def hear(self, tap):
            self.taps.add(tap)

        async def unhear(self, tap):
            self.taps.discard(tap)

    bridge = Bridge()
    fleet.dataset.devices = SimpleNamespace(links={ctl.cfg.slug: bridge})
    picture = av.VideoFrame.from_ndarray(np.zeros((240, 320, 3), np.uint8), format="rgb24")
    try:
        for action in ("arm", "head"):
            await ctl.perform(peer, Command(action=action, epoch=ctl.epoch, stamp=time.monotonic(), yaw=5))
        ctl.effect_until = time.monotonic() + 5
        for _ in range(45):
            for record in tuple(robot.recorders):
                record(time.monotonic(), picture)
            for tap in tuple(bridge.taps):
                tap(24000, bytes(2 * 800))
            await asyncio.sleep(1 / 30)
        key = ctl.capture.key
    finally:
        await fleet.close()
    assert not robot.recorders and not bridge.taps, "The finished run lets go of the camera and microphone"
    db = connect(fleet.dataset.path)
    (row,) = db.execute("SELECT * FROM runs")
    db.close()
    made = json.loads(row["footage"])
    assert made["video"]["frames"] >= 30 and made["video"]["fps"] > 15 and made["audio"]["heard_s"] > 1
    folder = f"episodes/{key}/"
    with ZipFile(io.BytesIO(b"".join(archive(fleet.dataset.path, [key])))) as z:
        assert not {folder + "camera.mp4", folder + "microphone.wav"} & set(z.namelist())
        assert json.loads(z.read(folder + "run.json"))["footage"]["video"] is None
        assert json.loads(z.read(folder + "ecot.json"))["media"] == {"video": None, "audio": None}
    with ZipFile(io.BytesIO(b"".join(archive(fleet.dataset.path, [key], {"camera", "audio"})))) as z:
        media = json.loads(z.read(folder + "ecot.json"))["media"]
        assert (
            media["video"]["path"] == folder + "camera.mp4"
            and media["audio"]["path"] == folder + "microphone.wav"
        )
        assert media["video"]["start_t"] == made["video"]["start_t"] and media["audio"]["rate"] == 16000
        film = z.read(folder + "camera.mp4")
        with wave.open(io.BytesIO(z.read(folder + "microphone.wav"))) as sound:
            assert sound.getframerate() == 16000 and sound.getnframes() >= 16000
    with av.open(io.BytesIO(film)) as container:
        frames = list(container.decode(video=0))
    assert len(frames) == made["video"]["frames"] and frames[0].width == 320
    assert abs(frames[0].time - made["video"]["start_t"]) < 0.002, "Video time is the run's time"


@run_async
async def test_what_an_agent_says_and_reasons_goes_with_the_action_it_leads_to(config, store, monkeypatch):
    from app.agent import LocalCommands

    spoken = LocalCommands.stream

    async def thoughtful(self, messages, *args, **kwargs):
        asked = "toolResult" not in messages[-1]["content"][0]
        async for chunk in spoken(self, messages, *args, **kwargs):
            yield chunk
            if asked and "messageStart" in chunk:
                for delta in (
                    {"reasoningContent": {"text": "The door is on my left."}},
                    {"text": "Turning to the door."},
                ):
                    yield {"contentBlockStart": {"start": {}}}
                    yield {"contentBlockDelta": {"delta": delta}}
                    yield {"contentBlockStop": {}}

    monkeypatch.setattr(LocalCommands, "stream", thoughtful)
    ctl = Controller(config, Simulator(), store)
    brain = brain_of(ctl)
    fleet = brain.fleet
    fleet.start()
    try:
        await ask(brain, fleet.join("tester"), "Look left")
        await ctl.stop("operator")
    finally:
        await fleet.close()
    db = connect(fleet.dataset.path)
    (row,) = db.execute("SELECT * FROM runs")
    frames, events = timeline(db, row["id"])
    db.close()
    first = events[0]
    assert first["tool"] and first["thought"] == "Turning to the door."
    assert first["reasoning"] == "The door is on my left."
    assert not any("thought" in e or "reasoning" in e for e in events[1:]), "Each thought is recorded once"
    folder = f"episodes/{row['id']}/"
    for share in ((), ("text",)):
        with ZipFile(io.BytesIO(b"".join(archive(fleet.dataset.path, [row["id"]], share)))) as z:
            trace = json.loads(z.read(folder + "ecot.json"))
            listed = z.read(folder + "events.jsonl").decode()
        step = trace["messages"][1]
        start, end = step["_meta"]["time_span"]
        assert step["tool_calls"] and start == first["t"] and start <= end <= frames[-1]["t"]
        if share:
            assert step["content"] == "Turning to the door."
            assert step["reasoning_content"] == "The door is on my left."
        else:
            assert step["content"] == "" and "reasoning_content" not in step
            assert "door" not in json.dumps(trace) + listed, "Thoughts are text, shared only when chosen"


@run_async
async def test_each_thing_said_to_a_duck_by_voice_is_its_runs_request(config, store):
    from app.agent import make_tools
    from app.voice import Requests

    ctl = Controller(config, Simulator(), store)
    brain = brain_of(ctl)
    fleet = brain.fleet
    fleet.start()
    requests = Requests("voice-model")
    try:
        owner = fleet.join("owner")
        tools = {
            t.tool_name: t
            for t in make_tools(
                fleet,
                brain.moves,
                brain.firmware,
                owner,
                asyncio.Queue(),
                "voice",
                request=lambda: requests.turn,
            )
        }
        requests.hear("user", "  Look left please ")
        requests.hear("assistant", "Looking at the door.")
        await tools["duck_perform"](steps=["look left"])
        requests.hear("user", "Now chirp")
        await tools["duck_perform"](steps=["chirp"])
        requests.hear("assistant", "Chirped!")
        requests.close()
        await ctl.stop("operator")
    finally:
        await fleet.close()
    db = connect(fleet.dataset.path)
    first, second = db.execute("SELECT * FROM runs ORDER BY ts")
    _, events = timeline(db, first["id"])
    db.close()
    assert first["source"] == "voice" and first["prompt"] == first["task"] == "Look left please"
    assert first["model"] == "voice-model" and first["reply"] == "Looking at the door."
    assert events[0]["thought"] == "Looking at the door."
    assert second["prompt"] == "Now chirp" and second["reply"] == "Chirped!", (
        "Words said after acting are the reply"
    )


def test_export_distinguishes_late_samples_from_missing_intervals():
    options = SimpleNamespace(mode="", outcome="", camera=False, render_sim=False, action="applied")
    run = {"mode": "sim", "status": "idle"}
    frames = [{"t": t, "state_age": 0.01, "applied": [0, 0, 0]} for t in (0, 0.124, 0.27, 0.312)]
    assert exclude(options, run, frames, 10) == ""
    assert exclude(options, run, frames[:1] + frames[2:], 10)
    frames[1]["state_age"] = 0.3
    assert exclude(options, run, frames, 10)
    frames[1]["state_age"] = 0.01
    options.sensors = True
    assert exclude(options, run, frames, 10) == "missing odometry or IMU"
    for f in frames:
        f["odom"] = {"position": [0.1, 0.2, 0.04], "yaw": 0.3}
        f["imu"] = {"gyro": [0.0, 0.0, 0.1], "quat": [1.0, 0.0, 0.0, 0.0]}
    assert exclude(options, run, frames, 10) == ""


def test_shared_turn_text_preserves_long_markdown_and_checks_the_tail():
    from app.episodes import public_text

    text = "## Rehearsal\n\n" + "- A **successful** landing.\n" * 800 + "\nDone."
    assert public_text(text) == text
    assert public_text(text + " password") == ""


def test_hub_sync_verifies_archives_and_only_updates_changed_runs(config, monkeypatch):
    from app import hub_sync
    from tests.hub import DatasetHub

    hub = DatasetHub()
    monkeypatch.setattr(hub_sync, "client", lambda token: hub)
    path = "/api/runs/hub"
    with browser(config) as client:
        assert client.get(path).status_code == 401
        sign_in(client, config)
        with websocket(client, config) as sock:
            send(sock, "drive", x=1)
            packet(sock, "ack")
            key = saved(client)[0]["id"]
        form = {"repo": "https://huggingface.co/datasets/my-org/data/", "token": "hf_testonly", "count": 1}
        assert client.post(path, json={**form, "repo": "other.host/../../files"}).status_code == 422

        def sync(**extra):
            response = client.post(path, json={**form, **extra})
            assert response.status_code == 200 and response.json()["running"]
            for _ in range(200):
                status = client.get(path)
                assert form["token"] not in status.text
                data = status.json()
                if not data["running"]:
                    return data
                time.sleep(0.02)
            pytest.fail("still uploading")

        assert "not found" in sync()["error"]
        result = sync(create=True, duck="duck")
        assert result["changed"] == result["checked"] == 1, result
        prefix = f"{key[:2]}/{key}"
        blob = hub.files[f"microduck/runs/{prefix}.zip"]
        with ZipFile(io.BytesIO(blob)) as z:
            assert (
                z.read("episodes/" + key + "/ecot.json") + b"\n"
                == hub.files[f"microduck/ecot/{prefix}.jsonl"]
            )
        assert sync(id=key)["changed"] == 0 and hub.commits == 1
        assert client.post(
            "/api/runs/" + key, json={"outcome": "success", "task": "Forward", "note": "Revised"}
        ).is_success
        hub.private = False
        assert "public" in sync()["error"] and hub.commits == 1
        assert sync(public=True, outcome="success")["changed"] == 1 and hub.commits == 2
