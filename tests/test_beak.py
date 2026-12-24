"""The beak: it stays the way it was put, moves beside everything else, and tells where it was and what it holds."""

import asyncio
import contextlib
import json
import math
import time

import pytest

from app import beak, marks
from app.agent import make_tools, status_text
from app.control import Command, Controller
from app.protocol import STAND, Refused
from app.sim import Simulator
from app.steps import parse
from tests.conftest import brain_of, run_async
from tests.test_control import arm, command
from tests.test_games import settle

SHUT, WIDE = beak.SHUT, beak.WIDE


class Diver(Simulator):
    """A duck with a learned move that brings its head down to the floor. It notes how far open its beak was told to be."""

    def __init__(self):
        super().__init__()
        self.told = []

    def tell(self, method, params):
        if method == "robot.mouth":
            self.told.append((time.monotonic(), params["open"]))
        super().tell(method, params)


@contextlib.asynccontextmanager
async def duck(config, store):
    device = Diver()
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


def test_a_motion_goes_evenly_from_point_to_point():
    way = beak.course([[0, 1], [1, 1], [1.5, 0]])
    assert [beak.opening(way, at) for at in (0, 0.9, 1.25, 1.5, 9)] == [1, 1, 0.5, 0, 0]
    assert beak.opening(beak.course([[0, 0], [1, 0], [1, 1]]), 1) == 1, "it may also jump"
    for wrong in ([], [[0, 2]], [[1, 0], [0.5, 1]], [[-1, 0]], [[0]], [[0, math.nan]], [["now", 1]]):
        with pytest.raises(Refused, match="made of points"):
            beak.course(wrong)
    step = parse("beak 0:1 1.4:1 1.6:0")
    assert step.kind == "mouth" and step.points == ((0, 1), (1.4, 1), (1.6, 0))
    assert parse("open beak").points == ()


@run_async
async def test_an_open_beak_stays_open_through_a_move_and_a_walk(ctl, robot):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "mouth", level=1))
    before = len(robot.sent)
    await ctl.perform(peer, command(ctl, "express", name="curious"))
    ctl.effect_until = 0
    peer.last_write.clear()
    await ctl.perform(peer, command(ctl, "drive", x=1))
    assert (
        not [sent for sent in robot.sent[before:] if sent[0] == "robot.mouth"] and ctl.stance["open"] == 1
    )
    # Stop shuts it, whatever it was at.
    await ctl.stop("owner")
    assert ("robot.mouth", {"open": 0}) in robot.sent[before:] and ctl.stance["open"] == 0


@run_async
async def test_the_beak_moves_while_a_move_plays(ctl, robot):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "express", name="curious"))
    assert ctl.effect_until > time.monotonic()
    with pytest.raises(Refused, match="Wait for the current action"):
        await ctl.perform(peer, command(ctl, "light", name="red", on=True))
    await ctl.perform(peer, command(ctl, "mouth", points=[[0, 1], [0.2, 1], [0.4, 0]]))
    await asyncio.sleep(0.6)
    told = [params["open"] for method, params in robot.sent if method == "robot.mouth"]
    assert told[0] == 1 and told[-1] == 0 and any(0 < wide < 1 for wide in told)
    assert told == sorted(told, reverse=True)


@run_async
async def test_stop_and_the_next_word_to_the_beak_end_a_motion(ctl, robot):
    peer = await arm(ctl)
    talk = [[i / 10, i % 2] for i in range(40)]
    await ctl.perform(peer, command(ctl, "mouth", points=talk))
    await asyncio.sleep(0.25)
    await ctl.perform(peer, command(ctl, "mouth", level=0.5))
    await asyncio.sleep(0.15)
    assert robot.sent[-1] == ("robot.mouth", {"open": 0.5})
    await ctl.perform(peer, command(ctl, "mouth", points=talk))
    await asyncio.sleep(0.25)
    await ctl.stop("owner")
    count = len(robot.sent)
    await asyncio.sleep(0.2)
    assert len(robot.sent) == count and ctl.beak is None and ctl.stance["open"] == 0


@run_async
async def test_an_agent_designs_a_motion_beside_its_steps(config, store):
    async with duck(config, store) as (device, ctl, _, tools):
        began = time.monotonic()
        done = await tools["duck_beak"](
            points=[[0, 1], [0.6, 1], [0.8, 0.2]], steps=["curious", "wait 0.5"]
        )
        assert done["status"] == "success" and "move beak, curious" in done["content"][0]["text"]
        told = [(at - began, wide) for at, wide in device.told]
        assert told[0][1] == 1 and told[0][0] < 0.4, "it does not wait for the step"
        assert told[-1][1] == 0.2 and ctl.stance["open"] == 0.2, "and stays as the last point left it"
        shut = next(at for at, wide in told if wide < 1)
        assert 0.55 < shut - told[0][0] < 0.85

        began = time.monotonic()
        alone = await tools["duck_beak"](points=[[0, 0], [2, 1]])
        assert alone["status"] == "success" and time.monotonic() - began < 0.5, "it goes on by itself"
        assert ctl.beak and not ctl.beak.done()
        # Something else goes on beside it.
        assert (await tools["duck_perform"](steps=["look left"]))["status"] == "success"
        assert ctl.beak and not ctl.beak.done()
        wrong = await tools["duck_beak"](points=[[0, 3]])
        assert wrong["status"] == "error" and "from 0 (shut) to 1" in wrong["content"][0]["text"]


def told(height, ahead=0.0, wide=0.0, target=None, at=(0, 0), yaw=0.0):
    """What a duck tells whose head looks straight ahead, with the tip of its beak so high and so far ahead of its toes."""
    # The camera looks ahead: its right, down and ahead in the body's directions.
    quat = [0.5, -0.5, 0.5, -0.5]
    joints = [*STAND]
    joints[beak.JOINT] = SHUT + wide * (WIDE - SHUT)
    targets = [*joints]
    targets[beak.JOINT] = joints[beak.JOINT] if target is None else target
    right, down, front = beak.TIP
    pos = [ahead + beak.TOES - front, right, height - 0.12 + down]
    return {
        "frames": {"camera": {"pos": pos, "quat": quat}},
        "odom": {"position": [*at, 0.12], "yaw": yaw},
        "safety": {"gravity": [0, 0, -1]},
        "joints": joints,
        "targets": targets,
    }


def test_a_dip_is_told_from_the_toes_and_in_the_time_of_the_move():
    dip = beak.Dip()
    for i, height in enumerate((0.16, 0.16, 0.06, 0.032, 0.03, 0.035, 0.1, 0.2)):
        dip.began = time.monotonic() - i * 0.4
        dip.see(told(height, ahead=0.05, wide=0.9))
    assert dip.told() == (
        "Its beak was down from 1.2 to 2.0 s after the start. At its lowest the tip was 3 cm above the floor, "
        "5 cm ahead of its toes, with the beak 90% open. It passes over what lies flatter than that"
    )
    dip = beak.Dip()
    dip.see(told(0.16))
    dip.see(told(0.004, ahead=-0.001))
    assert "0 cm above the floor, 0 cm ahead" in dip.told() and "passes over" not in dip.told()
    # Where it stood at first counts, also when it turned or went on.
    dip = beak.Dip()
    dip.see(told(0.16, at=(1, 2), yaw=math.pi / 2))
    dip.see(told(0.02, ahead=0.05, at=(1, 2.1), yaw=math.pi / 2))
    assert "15 cm ahead of its toes" in dip.told()
    up = beak.Dip()
    for height in (0.16, 0.15, 0.17):
        up.see(told(height))
    up.see({"joints": STAND})
    assert up.told() == "" and beak.Dip().told() == ""


def test_a_shut_beak_feels_what_is_between_its_halves(monkeypatch):
    now = [100.0]
    monkeypatch.setattr(beak.time, "monotonic", lambda: now[0])
    grip = beak.Grip()

    def see(degrees, target=SHUT, seconds=0.6):
        for _ in range(6):
            now[0] += seconds / 5
            grip.see(told(0.16, wide=(math.radians(degrees) - SHUT) / (WIDE - SHUT), target=target))
        return grip.holds

    assert see(-2.2) is False
    assert see(20, target=WIDE) is None
    assert see(10, seconds=0.2) is None, "on its way"
    assert see(-2.0) is False
    see(20, target=WIDE)
    assert see(1.5) is True
    assert see(-2.3) is False, "it fell out"


@run_async
async def test_a_duck_that_holds_something_does_not_open_its_beak_by_glancing(ctl, robot):
    peer = await arm(ctl)
    assert ctl.lively
    robot.state = {**robot.state, **told(0.16, wide=0.08, target=SHUT)}
    ctl.grip.empty, ctl.grip.since = 0.05, time.monotonic() - 1
    ctl.hold_at = 0
    robot.sent.clear()
    ctl.watch()
    assert ctl.grip.holds is False and not robot.sent
    robot.state = {**robot.state, **told(0.16, wide=0.3, target=SHUT)}
    ctl.watch()
    await settle()
    assert ctl.grip.holds and robot.sent[-1][0] == "robot.head"
    assert "holds it" in status_text(ctl) and ctl.live(peer)["beak"]["holds"]
    json.dumps(ctl.live(peer)["beak"])


def test_a_thing_in_the_picture_is_told_from_the_toes(ctl, robot):
    robot.state = {**robot.state, **told(0.16)}
    robot.video = {"width": 960, "height": 540, "hfov_deg": 62}
    place = marks.standing(ctl)
    low = {"label": "sock", "score": 0.9, "box": [0.4, 0.6, 0.6, 0.9]}
    far = {"label": "sofa", "score": 0.9, "box": [0.1, 0.2, 0.9, 0.52]}
    text = marks.words(None, [low, far], place)
    assert "sock (90%) in the middle, if it is on the floor" in text and "ahead of the duck's toes" in text
    assert "sofa (90%) in the middle." in text
