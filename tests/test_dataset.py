import asyncio
import io
import json
import time
from types import SimpleNamespace
from zipfile import ZipFile

import pytest

from app import episodes
from app.control import Command, Controller
from app.dataset import archive, timeline
from app.episodes import connect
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
        assert client.get("/api/runs").json()["enabled"]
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
                "/api/runs/settings", json={"enabled": False, "camera": False, "text": False}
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
    ds.configure(True, False, True)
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
    ds.configure(True, True, False)
    try:
        robot.frame, robot.frame_time = b"jpeg", time.monotonic()
        for action in ("arm", "head"):
            await ctl.perform(peer, Command(action=action, epoch=ctl.epoch, stamp=time.monotonic(), yaw=5))
        await asyncio.sleep(0.35)
        key = ctl.capture.key
    finally:
        await fleet.close()
    db = connect(ds.path)
    (row,) = db.execute("SELECT * FROM runs")
    assert row["status"] == "shutdown" and row["images"] == 1
    frames, _ = timeline(db, key)
    assert frames[0]["image"] == 0 and frames[-1]["image"] is None
    with ZipFile(io.BytesIO(b"".join(archive(ds.path, [key])))) as z:
        assert z.read(f"episodes/{key}/camera/000000.jpg") == b"jpeg"
    db.execute("UPDATE runs SET status='active'")
    db.commit()
    episodes.initialize(ds.path)
    assert db.execute("SELECT status FROM runs").fetchone()[0] == "interrupted"
    db.close()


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
        ds.configure(False, False, False)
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
async def test_default_agent_recording_keeps_actions_without_conversation_text(config, store):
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
    assert row["status"] == "stopped" and not row["reply"] and "Please" not in row["task"]
    assert any(e["action"] == "tool_result" and e["result"] == "" for e in events)
    assert events[-1]["action"] == "stop"
    db.close()


def test_export_distinguishes_late_samples_from_missing_intervals():
    options = SimpleNamespace(mode="", outcome="", camera=False, render_sim=False, action="applied")
    run = {"mode": "sim", "status": "idle"}
    frames = [{"t": t, "state_age": 0.01, "applied": [0, 0, 0]} for t in (0, 0.124, 0.27, 0.312)]
    assert exclude(options, run, frames, 10) == ""
    assert exclude(options, run, frames[:1] + frames[2:], 10)
    frames[1]["state_age"] = 0.3
    assert exclude(options, run, frames, 10)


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
