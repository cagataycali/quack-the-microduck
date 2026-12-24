import asyncio
import io
import math
import threading
import time
from types import SimpleNamespace

import numpy as np
import pytest
from PIL import Image

from app import agent, detector, navigate, sightings
from app.agent import make_tools
from app.control import Command, Controller
from app.sim import Simulator
from tests.conftest import brain_of, run_async

# The OpenCV camera frame (+x right, +y down, +z ahead) in the trunk frame (+x ahead, +y left, +z up),
# scalar first, for a camera looking straight ahead.
AHEAD = [0.5, -0.5, 0.5, -0.5]
VIDEO = {"width": 1280, "height": 720, "intrinsics": {"fx": 640, "fy": 640, "cx": 640, "cy": 360}}


def level_duck(camera=(0.05, 0.0, 0.05), height=0.15):
    return {
        "frames": {"camera": {"pos": list(camera), "quat": AHEAD}},
        "safety": {"gravity": [0, 0, -1]},
        "odom": {"position": [0, 0, height], "yaw": 0},
    }


def test_yolox_boxes_are_decoded_and_overlaps_merged():
    raw = np.zeros((1, len(detector.CELLS), 85), np.float32)
    cat = detector.LABELS.index("cat")
    at = 20 * (detector.SIZE // 8) + 10
    raw[0, at, :4] = [0.5, 0.5, math.log(4), math.log(8)]
    raw[0, at, 4], raw[0, at, 5 + cat] = 0.9, 0.9
    raw[0, at + 1, :4] = [0.0, 0.5, math.log(4), math.log(8)]
    raw[0, at + 1, 4], raw[0, at + 1, 5 + cat] = 0.8, 0.8
    boxes = detector.decode(raw, 1.0, 640, 640)
    assert len(boxes) == 1, "The weaker overlapping box is dropped"
    label, score, *corners = boxes[0]
    assert label == "cat" and score == 0.81
    assert corners == pytest.approx([68 / 640, 132 / 640, 100 / 640, 196 / 640], abs=1e-3)


def test_a_box_foot_is_placed_on_the_floor():
    box = ("cat", 0.9, 0.45, 0.3, 0.55, 488 / 720)
    ahead, left = sightings.floor(level_duck(), VIDEO, 0, box)
    assert abs(ahead - 1.05) < 0.005 and abs(left) < 0.005
    off = sightings.floor(level_duck(), VIDEO, 0, ("cat", 0.9, 0.7, 0.3, 0.8, 488 / 720))
    assert off[1] < -0.2, "Right of the middle is to the duck's right"
    assert sightings.floor(level_duck(), VIDEO, 0, ("cat", 0.9, 0.4, 0.1, 0.6, 0.45)) is None, (
        "Above the horizon"
    )
    assert sightings.floor(level_duck(), VIDEO, 0, ("cat", 0.9, 0.4, 0.5, 0.6, 0.99)) is None, (
        "Foot out of view"
    )
    assert sightings.floor({}, VIDEO, 0, box) is None
    assert sightings.placed((1.0, 2.0, math.pi / 2), 1.0, 0.0) == (1.0, 3.0)


def test_the_same_thing_seen_again_nearby_is_one_sighting(store, tmp_path):
    memory = sightings.Sightings(SimpleNamespace(store=store), tmp_path)
    picture = io.BytesIO()
    Image.new("RGB", (64, 48), "white").save(picture, "JPEG")
    picture = picture.getvalue()
    box = ("cat", 0.8, 0.4, 0.4, 0.6, 0.6)
    first = memory.record("duck", box, (0.0, 0.0, 0.0), (1.0, 0.0), picture, now=100)
    again = memory.record("duck", box, (0.2, 0.0, 0.0), (0.95, 0.1), picture, now=110)
    assert first == again
    row = store.sightings("duck")[0]
    assert row["seen"] == 2 and row["first"] == 100 and row["last"] == 110
    assert 1.0 < row["x"] < 1.15, "It drifts toward the newer reading"
    elsewhere = memory.record("duck", box, (0.0, 0.0, 0.0), (0.0, 2.0), picture, now=120)
    dog = memory.record(
        "duck", ("dog", 0.7, 0.4, 0.4, 0.6, 0.6), (0.0, 0.0, 0.0), (1.0, 0.0), picture, now=130
    )
    later = memory.record(
        "duck", box, (0.0, 0.0, 0.0), (1.0, 0.0), picture, now=100 + sightings.SAME_TIME + 60
    )
    assert len({first, elsewhere, dog, later}) == 4
    unplaced = memory.record("duck", box, (3.0, 3.0, 1.0), None, picture, now=200)
    assert memory.record("duck", box, (3.1, 3.0, 1.1), None, picture, now=210) == unplaced
    assert memory.picture(first) is not None
    found = [r for r in store.sightings("duck") if sightings.matches(r, "animals")]
    assert {r["label"] for r in found} == {"cat", "dog"}
    assert sightings.matches({"label": "person"}, "people") and not sightings.matches(
        {"label": "cup"}, "cat"
    )
    memory.forget("duck")
    assert store.sightings("duck") == [] and memory.picture(first) is None


class Spotter:
    def ready(self):
        return True

    def __call__(self, picture):
        return [("cat", 0.9, 0.45, 0.3, 0.55, 488 / 720)]


@run_async
async def test_the_camera_watch_places_what_it_recognises(hardware_config, robot, store):
    ctl = Controller(hardware_config, robot, store)
    brain = brain_of(ctl)
    memory = sightings.Sightings(brain.fleet, hardware_config.folder, Spotter())
    picture = io.BytesIO()
    Image.new("RGB", (128, 72), "white").save(picture, "JPEG")
    robot.state = {**robot.state, **level_duck()}
    robot.last_state = time.monotonic()
    robot.frame, robot.frame_time = picture.getvalue(), time.monotonic()
    robot.video, robot.rotation = VIDEO, 0
    robot.map = {"pose": {"x": 2.0, "y": 1.0, "yaw": math.pi}, "keyframes": 9}
    robot.samples["map"] = time.monotonic()
    store.put("agent_camera", "on")
    assert memory.allowed()
    await memory.look(ctl)
    row = store.sightings(ctl.cfg.slug)[0]
    assert row["label"] == "cat" and abs(row["x"] - 0.95) < 0.02 and abs(row["y"] - 1.0) < 0.02
    await memory.look(ctl)
    assert store.sightings(ctl.cfg.slug)[0]["seen"] == 1, "One frame is looked at once"


def seeing(control):
    """The duck's camera shows a cat, and it knows where it is."""
    picture = io.BytesIO()
    Image.new("RGB", (128, 72), "white").save(picture, "JPEG")
    device, now = control.device, time.monotonic()
    device.state, device.last_state = {**device.state, **level_duck()}, now
    device.frame, device.frame_time = picture.getvalue(), now
    device.video, device.rotation = VIDEO, 0
    device.map, device.samples["map"] = {"pose": {"x": 2.0, "y": 1.0, "yaw": 0.0}}, now


@run_async
async def test_quicker_boxes_do_not_count_the_same_thing_more_often(
    hardware_config, robot, store, monkeypatch
):
    """With the tags on, the camera is looked through more often. That is for the boxes on the picture."""
    ctl = Controller(hardware_config, robot, store)
    memory = sightings.Sightings(brain_of(ctl).fleet, hardware_config.folder, Spotter())
    seeing(ctl)
    began = time.monotonic()
    for at in (0, 0.4, 0.85, 1.3, 1.7):
        monkeypatch.setattr(time, "monotonic", lambda at=at: began + at)
        robot.frame_time = robot.last_state = robot.samples["map"] = began + at
        await memory.look(ctl)
        assert robot.sights["yolox"][0] == began + at
    assert store.sightings(ctl.cfg.slug)[0]["seen"] == 3


@run_async
async def test_pictures_of_what_a_duck_saw_are_made_beside_the_watchdogs(
    hardware_config, robot, store, monkeypatch
):
    ctl = Controller(hardware_config, robot, store)
    memory = sightings.Sightings(brain_of(ctl).fleet, hardware_config.folder, Spotter())
    seeing(ctl)
    threads, read = [], Image.open
    monkeypatch.setattr(Image, "open", lambda *a: threads.append(threading.current_thread()) or read(*a))
    await memory.look(ctl)
    assert memory.picture(store.sightings(ctl.cfg.slug)[0]["id"])
    assert threads and threading.main_thread() not in threads


@run_async
async def test_a_duck_that_left_while_its_picture_was_looked_at_leaves_no_sighting(
    hardware_config, robot, store
):
    ctl = Controller(hardware_config, robot, store)
    fleet, another = brain_of(ctl).fleet, Controller(hardware_config, robot, store)

    class Leaving(Spotter):
        def __call__(self, picture):
            fleet.ducks[ctl.cfg.slug].control = another
            return super().__call__(picture)

    memory = sightings.Sightings(fleet, hardware_config.folder, Leaving())
    seeing(ctl)
    await memory.look(ctl)
    assert store.sightings() == [] and not list(memory.folder.glob("*")), (
        "Another robot has this name now, with another map"
    )


def test_only_the_newest_sightings_keep_a_picture(store, tmp_path, monkeypatch):
    monkeypatch.setattr(sightings, "PICTURES", 2)
    memory = sightings.Sightings(SimpleNamespace(store=store), tmp_path)
    picture = io.BytesIO()
    Image.new("RGB", (64, 48), "white").save(picture, "JPEG")
    box = ("cat", 0.8, 0.4, 0.4, 0.6, 0.6)
    keys = [
        memory.record("duck", box, (0.0, 0.0, 0.0), (far, 0.0), picture.getvalue(), now=far)
        for far in (1.0, 2.0, 3.0, 4.0)
    ]
    assert [bool(memory.picture(key)) for key in keys] == [False, False, True, True]


@run_async
async def test_agents_ask_what_was_seen_and_walk_to_it(config, store):
    device = Simulator()
    ctl = Controller(config, device, store)
    worker = asyncio.create_task(device.run())
    try:
        await asyncio.sleep(0.1)
        brain = brain_of(ctl)
        owner = brain.fleet.join("owner")
        await ctl.perform(owner, Command(action="arm", epoch=0, stamp=time.monotonic()))
        tools = {
            t.tool_name: t
            for t in make_tools(brain.fleet, brain.moves, brain.firmware, owner, asyncio.Queue())
        }
        empty = await tools["duck_sightings"](what="cat")
        assert "has not seen cat yet" in empty["content"][0]["text"]
        now = time.time()
        row = {
            "label": "cat",
            "x": -0.5,
            "y": 0.4,
            "from_x": 0.0,
            "from_y": 0.0,
            "bearing": 2.5,
            "score": 0.9,
        }
        store.add_sighting(config.slug, row, now - 120)
        store.add_sighting(config.slug, {**row, "label": "cup", "x": 1.0, "y": 1.0}, now - 30)
        seen = await tools["duck_sightings"](what="animal")
        text = seen["content"][0]["text"]
        assert "cat at (-0.50, 0.40), 2 min ago" in text and "cup" not in text
        # The Thinker sees through a scope of its own duck, and can ask too.
        scope = agent.DuckScope(brain.fleet, ctl)
        mine = {
            t.tool_name: t for t in make_tools(scope, brain.moves, brain.firmware, None, asyncio.Queue())
        }
        thought = await mine["duck_sightings"](what="cat", pictures=True)
        assert "cat at (-0.50, 0.40)" in thought["content"][0]["text"]
        assert "Lately seen: cup at (1.00, 1.00), 30 s ago" in agent.introduce(brain.fleet, owner)
        said = await ctl.combo(owner, ["go to the cat"], epoch=ctl.epoch)
        assert "Came within" in said and "of the cat" in said, "It stops a polite distance from an animal"
        assert 0.3 < math.dist(device.pose[:2], (-0.5, 0.4)) <= 0.6 + navigate.ARRIVED
    finally:
        worker.cancel()
