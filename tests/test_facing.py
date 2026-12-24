"""Turning to an AprilTag: a simulated duck with a camera that sees tags where they would be in its picture."""

import asyncio
import contextlib
import math
import time

import pytest

from app import facing
from app.agent import make_tools
from app.control import Command, Controller
from app.protocol import Refused
from app.sim import FOV, Simulator
from app.steps import parse
from app.tags import TAGS, called, number_of
from tests.conftest import brain_of, run_async

WIDE, TALL = 640, 480


class Seeing(Simulator):
    """`around` has each tag's direction in the room: radians to the left of where the duck stood at first, and down."""

    def __init__(self, around):
        self.around, self.blind = around, 0
        super().__init__()

    def tick(self, now, dt):
        super().tick(now, dt)
        if now - self.frame_time < 0.08:
            return
        self.frame, self.frame_time = b"picture", time.monotonic()
        # Every third picture misses all of them, as real ones do.
        self.blind += 1
        tags = []
        for number, (left, down) in self.around.items():
            aside = math.remainder(self.pose[2] + self.head["head_yaw"] - left, math.tau)
            if abs(aside) > 1.2 or not self.blind % 3:
                continue
            x = math.tan(aside) / (FOV * WIDE / TALL)
            y = math.tan(down - self.head["head_pitch"]) / FOV
            if max(abs(x), abs(y)) < 0.95:
                at = [(x + 1) / 2 * WIDE - 0.5, (y + 1) / 2 * TALL - 0.5]
                tags.append({"id": number, "center_px": at, "distance_m": 0.8})
        self.tagged = (self.frame_time, self.frame, {"size": [WIDE, TALL], "tags": tags})


@contextlib.asynccontextmanager
async def duck(config, store, **around):
    device = Seeing({int(name[1:]): at for name, at in around.items()})
    ctl = Controller(config, device, store)
    worker = asyncio.create_task(device.run())
    brain = brain_of(ctl)
    owner = brain.fleet.join("owner")
    while not device.online():
        await asyncio.sleep(0.02)
    await ctl.perform(owner, Command(action="arm", epoch=ctl.epoch, stamp=time.monotonic()))
    tools = make_tools(brain.fleet, brain.moves, brain.firmware, owner, asyncio.Queue())
    try:
        yield device, ctl, owner, {tool.tool_name: tool for tool in tools}
    finally:
        worker.cancel()


def off(device, number):
    left, down = device.around[number]
    aside = math.remainder(device.pose[2] + device.head["head_yaw"] - left, math.tau)
    return max(abs(aside), abs(device.head["head_pitch"] - down))


def test_a_tag_goes_by_its_name_its_number_or_both():
    for number, tag in TAGS.items():
        assert {number_of(called(number)), number_of(tag.name), number_of(str(number))} == {number}
        assert parse(f"look at {called(number)}").name == str(number)
    assert [number_of(text) for text in ("tag 1", "Tag 12", "basket")] == [1, 12, 198]
    assert [number_of(text) for text in ("", "waypoint", "tag 900", "the couch", "-1.5")] == [None] * 5
    # What these words meant before, they still mean.
    said = ("look left", "turn to the left", "turn around", "turn 90", "look all around", "look at my hat")
    assert [parse(text).kind for text in said] == ["head", "drive", "drive", "drive", "survey", "move"]


@run_async
async def test_the_head_goes_from_one_tag_to_the_next(config, store):
    async with duck(config, store, t198=(0.5, 0.3), t110=(-0.4, 0.1), t7=(2.0, 0.1)) as (
        device,
        ctl,
        _,
        tools,
    ):
        start = device.pose
        done = await tools["duck_look_at"](tags=["Sock basket (tag 198)", "waypoint 1"])
        text = done["content"][0]["text"]
        assert done["status"] == "success" and off(device, 110) < 0.1, text
        assert "looks at Sock basket (tag 198), 0.80 m" in text and "to the right of the way" in text
        assert math.dist(device.pose, start) < 0.05, "It stood still"
        # It is behind the edge of every picture until the head has turned far.
        assert (await tools["duck_look_at"](tags=["7"]))["status"] == "success" and off(device, 7) < 0.1
        lost = await tools["duck_look_at"](tags=["Home station"])
        assert (
            lost["status"] == "error"
            and "does not see Home station (tag 100)" in lost["content"][0]["text"]
        )
        unknown = await tools["duck_look_at"](tags=["198", "my hat"])
        assert unknown["status"] == "error" and "no tag “my hat”" in unknown["content"][0]["text"]


@run_async
async def test_the_body_turns_until_it_faces_the_tag(config, store):
    async with duck(config, store, t198=(1.1, 0.2)) as (device, ctl, owner, tools):
        done = await tools["duck_look_at"](tags=["198"], body=True)
        assert done["status"] == "success" and "faces Sock basket" in done["content"][0]["text"], done
        assert abs(device.pose[2] - 1.1) < 0.2 and off(device, 198) < 0.1
        # The head may look when an agent may not walk. Stop ends it at once.
        ctl.agent_moves = lambda: False
        refused = await tools["duck_look_at"](tags=["198"], body=True)
        assert refused["status"] == "error" and "moves are off" in refused["content"][0]["text"]
        device.around = {}
        search = asyncio.create_task(ctl.combo(owner, ["look at tag 198"], epoch=ctl.epoch))
        await asyncio.sleep(0.5)
        await ctl.stop("operator")
        with pytest.raises(Refused, match="Stop"):
            await search


@run_async
async def test_a_duck_without_a_picture_says_so(ctl, monkeypatch):
    monkeypatch.setattr(facing, "PICTURE", 0.2)
    owner = ctl.join("owner")
    worker = asyncio.create_task(ctl.device.run())
    await ctl.perform(owner, Command(action="arm", epoch=ctl.epoch, stamp=time.monotonic()))
    with pytest.raises(Refused, match="no camera picture"):
        await ctl.combo(owner, ["look at tag 198"], epoch=ctl.epoch)
    worker.cancel()
