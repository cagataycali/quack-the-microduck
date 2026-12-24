import asyncio
import time
from types import SimpleNamespace

import pytest

from app import control
from app.agent import make_tools
from app.control import Command
from app.protocol import Device, Refused
from tests.conftest import RecordingDuck, brain_of, run_async


@pytest.fixture
def now(monkeypatch):
    """The control loop's clock, which a test moves by hand."""

    class Now:
        at = time.monotonic()

    monkeypatch.setattr(control.time, "monotonic", lambda: Now.at)
    return Now


def heads(duck):
    return [
        [round(v, 2) for v in params.values()] for method, params in duck.sent if method == "robot.head"
    ]


def wait(ctl, now, seconds):
    for _ in range(round(seconds / 0.1)):
        now.at += 0.1
        ctl.keep_still(now.at)


@pytest.fixture
def duck(ctl, now):
    device = ctl.device
    assert isinstance(device, RecordingDuck) and not ctl.sim
    device.state = {**device.state, "policy": "stand", "head": [0.0, 0.1, 0.4, 0.0]}
    # As a real duck tells it.
    device.idle = lambda: Device.idle(device)
    device.sent.clear()
    return device


def test_it_glances_around_until_somebody_switches_that_off(ctl, duck, now):
    wait(ctl, now, 5)
    assert not heads(duck) and ctl.live()["glances"] is True
    ctl.look_around(False, "operator")
    assert ctl.live()["glances"] is False
    wait(ctl, now, 1)
    duck.state["head"] = [0.0] * 4
    wait(ctl, now, 9)
    sent = heads(duck)
    assert 10 <= len(sent) <= 14, "The robot begins to glance around two seconds after the last one"
    assert all(head == [0, 0, 0, 0] for head in sent), "Straight ahead"
    ctl.look_around(True, "operator")
    duck.sent.clear()
    wait(ctl, now, 5)
    assert not heads(duck)


def test_the_choice_stays_for_this_duck(ctl, duck, store):
    ctl.look_around(False, "operator")
    assert not control.Controller(ctl.cfg, RecordingDuck(), store).lively
    store.forget_robot(ctl.cfg.slug)
    assert control.Controller(ctl.cfg, RecordingDuck(), store).lively


def test_it_stays_where_somebody_points_it(ctl, duck, now):
    ctl.look_around(False, "operator")
    duck.state["head"] = [0.0] * 4
    wait(ctl, now, 3)
    ctl.request(Command(action="head", yaw=30), "operator", None)
    duck.sent.clear()
    wait(ctl, now, 1)
    assert not heads(duck), "The look is still on its way"
    duck.state["head"] = [0.0, 0.0, 0.52, 0.0]
    wait(ctl, now, 4)
    assert set(map(tuple, heads(duck))) == {(0, 0, 0.52, 0)}


def test_a_gamepad_is_not_fought_and_a_passing_gesture_leaves_no_mark(ctl, duck, now):
    ctl.look_around(False, "operator")
    duck.state["head"] = [0.0] * 4
    wait(ctl, now, 3)
    duck.sent.clear()
    for step in range(20):
        duck.state["head"] = [0.0, 0.0, 0.1 + step * 0.03, 0.0]
        wait(ctl, now, 0.1)
    assert not heads(duck), "Somebody else is moving it"
    duck.state["head"] = [0.0, 0.0, 0.7, 0.0]
    wait(ctl, now, 3)
    assert heads(duck)[-1] == [0, 0, 0.7, 0], "Where they leave it, it stays"
    duck.sent.clear()
    for step in range(60):
        duck.state["head"] = [0.0, 0.3 if step % 2 else -0.3, 0.0, 0.0]
        ctl.keep_still(now.at)
        now.at += 0.81
    assert heads(duck) and all(head == [0, 0, 0.7, 0] for head in heads(duck))


def test_games_and_a_fallen_duck_keep_their_head(ctl, duck, now, monkeypatch):
    ctl.look_around(False, "operator")
    duck.sent.clear()
    monkeypatch.setattr(duck, "games", lambda: ["follow"])
    wait(ctl, now, 5)
    monkeypatch.setattr(duck, "games", lambda: [])
    duck.state["policy"] = "getup"
    wait(ctl, now, 5)
    assert not heads(duck)


@run_async
async def test_an_agent_can_switch_it_also_with_motion_off(ctl, duck, store):
    fleet, said = SimpleNamespace(controls=[ctl], names=["Duck"], store=store, pick=lambda *_: [ctl]), []

    async def each(controls, job):
        for one in controls:
            try:
                said.append((True, await job(one)))
            except Refused as exc:
                said.append((False, str(exc)))
        return [{"id": "duck", "name": "Duck", "ok": ok, "text": text} for ok, text in said[-1:]]

    fleet.each = each
    brain = brain_of(ctl)
    make = lambda: {  # noqa: E731
        t.tool_name: t
        for t in make_tools(fleet, brain.moves, brain.firmware, None, asyncio.Queue(), "chat")
    }
    ctl.switch(False)
    store.put("agent_gestures", "off")
    assert (await make()["duck_idle"](False))["status"] == "error" and ctl.lively
    store.put("agent_gestures", "on")
    assert (await make()["duck_idle"](False))["status"] == "success" and not ctl.lively
    assert store.recent()[-1]["text"], "It is in the log"
    ctl.sim = True
    assert (await make()["duck_idle"](True))["status"] == "error" and "real duck" in said[-1][1]
