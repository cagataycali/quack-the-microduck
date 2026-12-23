import asyncio
import math
import time
from dataclasses import replace

import pytest
from pydantic import ValidationError

from app.control import STALL_GRACE, Command, Controller, Peer
from app.protocol import TRACKS, ZERO, Move, Refused
from tests.conftest import run_async


def command(ctl, action, **values):
    return Command(action=action, epoch=ctl.epoch, stamp=time.monotonic(), **values)


async def arm(ctl):
    peer = ctl.join("owner")
    await ctl.perform(peer, command(ctl, "arm"))
    return peer


@pytest.mark.parametrize(
    "values",
    [
        {"action": "robot.init"},
        {"action": "drive", "speed": 0.401},
        {"action": "drive", "x": float("nan")},
        {"action": "drive", "x": "1"},
        {"action": "head", "yaw": "left"},
        {"action": "drive", "turn": -1.1},
        {"action": "head", "roll": float("inf")},
        {"action": "head", "pitch": float("nan")},
        {"action": "seat", "raw": {}},
    ],
)
def test_invalid_command_shapes(values):
    with pytest.raises(ValidationError):
        Command.model_validate(values)


@run_async
async def test_monitoring_mode_and_stale_commands(hardware_config, store, robot):
    ctl = Controller(replace(hardware_config, allow_motion=False), robot, store)
    peer = ctl.join("viewer")
    assert robot.wanted.is_set()
    with pytest.raises(Refused, match="Monitoring only"):
        await ctl.perform(peer, command(ctl, "arm"))
    assert not robot.sent
    ctl.leave(peer)
    assert not robot.wanted.is_set()
    ctl.request_link()
    assert robot.wanted.is_set()
    ctl.read_until = time.monotonic() - 1
    ctl.watch()
    assert not robot.wanted.is_set()


@run_async
async def test_one_controller_deadman_and_epoch(ctl, robot):
    first = await arm(ctl)
    second = ctl.join("another")
    assert ctl.state(second)["control"]["busy"]
    for action in ("arm", "drive"):
        with pytest.raises(Refused):
            await ctl.perform(second, command(ctl, action))
    old = command(ctl, "drive", x=1, y=1, speed=0.2, turn=-1)
    await ctl.perform(first, old)
    method, params = robot.sent[-1]
    assert method == "robot.move"
    assert math.hypot(params["vx"], params["vy"]) == pytest.approx(0.2)
    assert params["vyaw"] == -1.0, "Full turn is the duck's own pad rate"
    ctl.release(second)
    assert ctl.driver is first
    ctl.deadline = time.monotonic() - 0.001
    ctl.watch()
    assert robot.sent[-1] == ("robot.move", ZERO)
    assert ctl.armed(first) and not ctl.driver, "A late hold stops the duck but keeps control"
    with pytest.raises(Refused, match="changed"):
        await ctl.perform(first, old)
    first.last_write.clear()
    await ctl.perform(first, command(ctl, "drive", x=1))
    assert ctl.driver is first
    ctl.leave(first)
    assert robot.sent[-1][1] == ZERO and not ctl.owner
    await ctl.perform(second, command(ctl, "arm"))
    await ctl.perform(second, command(ctl, "drive", x=1))
    ctl.leave(second)
    assert robot.sent[-1][1] == ZERO and not ctl.owner
    with pytest.raises(Refused, match="dashboard"):
        await ctl.perform(second, command(ctl, "arm"))


@run_async
async def test_drive_keeps_to_the_range_the_walking_policy_follows(ctl, robot):
    robot.state.pop("joints", None)  # Unknown legs get no nudge: this checks the ranges alone
    peer = await arm(ctl)
    for (x, y, turn), want in (
        ((1, 0, 0), (0.4, 0, 0)),
        ((-1, 0, 0), (-0.3, 0, 0)),
        ((0, -1, 0), (0, -0.3, 0)),
        ((0, 0, 1), (0, 0, 1.0)),
    ):
        peer.last_write.clear()
        await ctl.perform(peer, command(ctl, "drive", x=x, y=y, turn=turn, speed=0.4))
        sent = robot.sent[-1][1]
        assert (sent["vx"], sent["vy"], sent["vyaw"]) == pytest.approx(want)


@run_async
async def test_delayed_commands_require_a_new_hold(ctl, robot):
    peer = await arm(ctl)
    for action, age in (("drive", 0.5), ("express", 1.6), ("head", -1)):
        with pytest.raises(Refused, match="expired"):
            await ctl.perform(peer, Command(action=action, epoch=ctl.epoch, stamp=time.monotonic() - age))
    assert not robot.sent
    ctl.watch()
    assert ctl.armed(peer), "Controls stay on without a countdown"
    await ctl.stop("operator")
    assert not ctl.armed(peer)
    with pytest.raises(Refused, match="Enable controls"):
        await ctl.perform(peer, command(ctl, "sound", name="coo"))


@run_async
async def test_a_short_telemetry_stall_keeps_control_and_a_long_one_ends_it(ctl, robot):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "drive", x=1))
    assert ctl.driver is peer
    robot.last_state = time.monotonic() - 1
    ctl.watch()
    assert robot.sent[-1] == ("robot.move", ZERO) and not ctl.driver, "A stall stops driving at once"
    assert ctl.armed(peer) and not ctl.paused
    with pytest.raises(Refused, match="Stale"):
        await ctl.perform(peer, command(ctl, "sound", name="coo"))
    robot.last_state = time.monotonic()
    ctl.watch()
    assert ctl.armed(peer) and not ctl.stalled_since
    await ctl.perform(peer, command(ctl, "sound", name="coo"))
    robot.last_state = time.monotonic() - 1
    ctl.watch()
    ctl.stalled_since -= STALL_GRACE
    ctl.watch()
    assert not ctl.armed(peer) and ctl.paused and ctl.pause_reason == "Stale robot telemetry"


def test_the_log_says_when_a_duck_comes_and_goes_and_not_how_often_it_was_tried(ctl, robot, store):
    def said():
        return [r["text"] for r in store.recent() if r["actor"] == "system"]

    robot.last_state = -math.inf
    for _ in range(5):
        robot.clear()
        ctl.watch()
    assert said() == [], "Nobody was there, and nobody is"
    robot.last_state = time.monotonic()
    ctl.watch()
    ctl.watch()
    assert said() == ["The duck is online"]
    for _ in range(5):
        robot.clear()
        ctl.watch()
    assert said() == ["The duck is online", "Robot link changed"]


@run_async
async def test_kept_controls_survive_stop_falls_and_tabs_until_release(ctl, robot, store):
    peer = ctl.join("owner")
    await ctl.perform(peer, command(ctl, "arm", keep=True))
    assert ctl.keep and store.get(f"keep_controls:{ctl.cfg.slug}") == "on"
    await ctl.perform(peer, command(ctl, "drive", x=1))
    said = await ctl.stop("operator", source="button")
    assert ("robot.move", ZERO) in robot.sent and robot.sent[-1] == ("robot.stop", {})
    assert ctl.armed(peer) and not ctl.paused and "stay on" in said, "Stop halts motion but keeps control"
    robot.state["safety"]["fallen"] = True
    ctl.watch()
    assert not ctl.owner and not ctl.paused and ctl.state(peer)["control"]["blocked"]
    robot.state["safety"]["fallen"] = False
    ctl.watch()
    assert ctl.armed(peer), "Control comes back once the duck is safe again"
    phone = ctl.join("phone")
    ctl.leave(peer)
    assert ctl.armed(phone), "Another of the owner's tabs takes over"
    ctl.join(
        Peer("friend", guest=type("Guest", (), {"name": "Ada", "control": True, "supervised": False})())
    )
    ctl.leave(phone)
    assert not ctl.owner, "A guest never inherits kept controls"
    later = Controller(ctl.cfg, robot, store)
    tab = later.join("owner")
    later.watch()
    assert later.armed(tab), "A restarted dashboard remembers the choice"
    await later.stop("operator", release=True)
    later.watch()
    assert (
        not later.owner
        and later.paused
        and not later.keep
        and later.pause_reason == "operator pressed Release"
    )


def enabled(robot):
    return [params["on"] for method, params in robot.sent if method == "robot.enable"]


async def feed(robot):
    while True:
        await asyncio.sleep(0.01)
        robot.update(dict(robot.state))


@run_async
async def test_get_up_starts_a_duck_lying_on_the_floor(ctl, robot):
    robot.state["safety"]["fallen"] = True
    robot.policies["homed"] = False
    robot.answers["robot.policies"] = robot.policies
    assert ctl.blocked() == "It has fallen over" and ctl.down()
    assert await ctl.get_up(None) == f"{ctl.cfg.name} is getting up"
    assert enabled(robot) == [True], "robotd stands a fallen robot up on Start, from limp"


@run_async
async def test_get_up_on_a_started_duck_is_start_twice(ctl, robot):
    robot.state["safety"]["fallen"] = True
    robot.answers["robot.policies"] = {**robot.policies, "homed": True}
    feeder = asyncio.create_task(feed(robot))
    try:
        await ctl.get_up(None)
    finally:
        feeder.cancel()
    assert enabled(robot) == [False, True], "Off ends a stalled stand-up's park, on hands it over again"


@run_async
async def test_stop_keeps_a_duck_down_that_was_about_to_get_up(ctl, robot):
    robot.state["safety"]["fallen"] = True
    robot.answers["robot.policies"] = {**robot.policies, "homed": True}

    async def pressed():
        robot.last_state = time.monotonic()
        await ctl.stop("operator")

    robot.ticked = pressed
    with pytest.raises(Refused, match="Stop"):
        await ctl.get_up(None)
    assert enabled(robot) == [False], "It was between Off and On"


@run_async
async def test_get_up_leaves_a_standing_duck_alone_and_waits_for_the_robot(ctl, robot, monkeypatch):
    robot.answers["robot.policies"] = {**robot.policies, "homed": True}
    assert not ctl.down() and await ctl.get_up(None) == f"{ctl.cfg.name} is already up"
    assert enabled(robot) == []
    robot.policies["homed"] = False
    assert ctl.blocked() == "The duck has not started. Press Start." and ctl.down()
    robot.state["safety"]["fallen"] = None
    assert ctl.blocked() == "Fallen or unknown safety state"
    monkeypatch.setattr("app.protocol.STALE", 0.01)
    with pytest.raises(Refused, match="stopped sending"):
        await robot.ticked()


@run_async
async def test_agents_get_a_duck_up_only_with_kept_controls_and_moves_on(ctl, robot, store):
    robot.state["safety"]["fallen"] = True
    robot.policies["homed"] = False
    robot.answers["robot.policies"] = robot.policies
    with pytest.raises(Refused, match="keep the controls on"):
        await ctl.get_up(None, actor="agent")
    ctl.keep = True
    store.put("agent_moves", "off")
    with pytest.raises(Refused, match="moves are off"):
        await ctl.get_up(None, actor="agent")
    store.put("agent_moves", "on")
    assert await ctl.get_up(None, actor="agent") == f"{ctl.cfg.name} is getting up"
    assert enabled(robot) == [True]


@pytest.mark.parametrize(
    "field",
    [
        "fallen",
        "picked_up",
        "limp",
        "laser",
        "autonomous",
        "theremin",
        "follow",
        "soccer",
        "chorale",
        "state",
        "health",
        "unhealthy",
        "unhomed",
        "disabled",
        "unknown_posture",
        "link",
        "mode",
        "held",
        "unavailable",
        "rest",
        "ground_pick",
        "rise",
        "sit",
        "other_skill",
    ],
)
@run_async
async def test_faults_disarm_and_clear_velocity(ctl, robot, field):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "drive", x=1))
    if field in ("fallen", "picked_up", "limp"):
        robot.state["safety"][field] = True
    elif field == "state":
        robot.last_state -= 1
        assert not ctl.state()["joints"]
    elif field == "health":
        robot.last_health -= 5
        assert not ctl.state()["health"]
    elif field == "unhealthy":
        robot.health.update(healthy=False, reason="Motor bus")
    elif field == "unhomed":
        robot.policies["homed"] = False
    elif field == "disabled":
        robot.policies["enabled"] = False
    elif field == "unknown_posture":
        del robot.policies["sitting"]
    elif field == "link":
        robot.revision += 1
    elif field == "mode":
        robot.policies["mode"] = "teach"
    elif field == "unavailable":
        robot.capabilities["unavailable"] = "Failed to load policy"
    elif field in {"held", "rest", "ground_pick", "rise", "sit", "other_skill"}:
        robot.state["policy"] = field
    else:
        robot.state[field] = True
    ctl.watch()
    assert not ctl.driver and robot.sent[-1] == ("robot.move", ZERO), "Every fault stops driving at once"
    if field in ("rise", "sit"):
        assert ctl.owner is peer and not ctl.paused, "A posture change stops the drive but keeps control"
        return
    if field in ("state", "health"):
        assert ctl.owner is peer, "A short stall keeps control"
        ctl.stalled_since -= STALL_GRACE
        ctl.watch()
    assert not ctl.owner and ctl.paused


@run_async
async def test_a_move_that_winds_down_keeps_control_to_its_end(ctl, robot):
    peer = await arm(ctl)
    robot.policies["skills"] = ["sway"]
    robot.skills["sway"] = {"name": "sway", "duration": 4.0, "unwind_s": 0.6}
    ctl.device.known["sway"] = Move("Sway", 4.6, trusted=True)
    await ctl.perform(peer, command(ctl, "move", name="sway"))
    assert ctl.effect_until - time.monotonic() == pytest.approx(4.6, abs=0.1)
    # The robot names the last part of a move after the move itself.
    for policy in ("sway", "sway:unwind", "walk"):
        robot.state["policy"] = policy
        ctl.watch()
        assert ctl.owner is peer and not ctl.blocked(), policy
    robot.state["policy"] = "other:unwind"
    ctl.watch()
    assert not ctl.owner, "Something else moving the duck still takes the controls away"


def test_live_diagnostics_drop_missing_or_stale_readings(ctl, robot):
    robot.state.update(velocities=[0.01] * 15, currents_ma=[35] * 15)
    state = ctl.state()
    assert state["readiness"] == {"enabled": True, "homed": True, "sitting": False}
    assert len(state["targets"]) == 15 and state["currents_ma"][3] == 35
    assert state["velocities"][4] == 0.01
    robot.state.update(velocities=[], currents_ma=[float("inf")] * 15)
    robot.last_health -= 5
    state = ctl.state()
    assert state["velocities"] is None and state["currents_ma"] is None
    assert set(state["readiness"].values()) == {None}
    robot.last_state -= 2
    assert ctl.state()["targets"] is None


@run_async
async def test_posture_and_capabilities(ctl, robot):
    peer = await arm(ctl)
    robot.policies["skills"] = ["laugh"]
    assert "laugh" not in ctl.state()["expressions"]
    with pytest.raises(Refused, match="unavailable"):
        await ctl.perform(peer, command(ctl, "express", name="laugh"))
    with pytest.raises(Refused, match="posture"):
        await ctl.perform(peer, command(ctl, "express", name="devastated"), actor="agent")
    with pytest.raises(Refused, match="Posture changed"):
        await ctl.perform(peer, command(ctl, "seat", name="stand"))
    robot.policies["sitting"] = True
    with pytest.raises(Refused, match="standing"):
        await ctl.perform(peer, command(ctl, "drive", x=1))
    await ctl.perform(peer, command(ctl, "seat", name="stand"))
    assert robot.sent == [("robot.do", {"skill": "sit_toggle"})]


@run_async
async def test_stop_does_not_pretend_to_cancel_physical_skills(ctl, robot):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "express", name="curious"))
    await ctl.stop("observer")
    assert robot.sent[-1] == ("robot.stop", {})
    assert ctl.state()["control"]["effect"] == "curious"
    assert ctl.effect_until - time.monotonic() <= TRACKS["curious"][-1]["t"] + 0.001
    await ctl.perform(peer, command(ctl, "arm"))
    with pytest.raises(Refused):
        await ctl.perform(peer, command(ctl, "drive", x=1))


@run_async
async def test_stop_can_overtake_an_in_flight_rpc(ctl, robot):
    peer = await arm(ctl)
    waiting = robot.pending = asyncio.Event()
    task = asyncio.create_task(ctl.perform(peer, command(ctl, "head", yaw=45, pitch=-10)))
    await asyncio.sleep(0)
    assert robot.sent[-1][1]["head_yaw"] == pytest.approx(math.pi / 4)
    robot.pending = None
    await ctl.stop("operator")
    waiting.set()
    with pytest.raises(Refused, match="changed"):
        await task
    assert not ctl.busy and ctl.paused and robot.sent[-1] == ("robot.stop", {})


@run_async
async def test_stop_while_a_skill_is_awaiting_ack_keeps_the_drive_guard(ctl, robot):
    peer = await arm(ctl)
    waiting = robot.pending = asyncio.Event()
    task = asyncio.create_task(ctl.perform(peer, command(ctl, "express", name="laugh")))
    await asyncio.sleep(0)
    robot.pending = None
    await ctl.stop("operator")
    waiting.set()
    with pytest.raises(Refused, match="changed"):
        await task
    await ctl.perform(peer, command(ctl, "arm"))
    with pytest.raises(Refused, match="idle"):
        await ctl.perform(peer, command(ctl, "drive", x=1))
    assert robot.sent[-1] == ("robot.stop", {})


@run_async
async def test_unconfirmed_stop_still_blocks_drive(ctl, robot):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "drive", x=1))
    robot.refuse = True
    with pytest.raises(Refused, match="Stop unconfirmed"):
        await ctl.stop("operator")
    assert not ctl.armed(peer) and not ctl.driver
    assert ctl.store.recent()[-1]["kind"] == "warning"


@run_async
async def test_agent_can_never_enable_or_drive(ctl, robot):
    peer = ctl.join("operator")
    with pytest.raises(Refused):
        await ctl.perform(peer, command(ctl, "arm"), actor="agent")
    await ctl.perform(peer, command(ctl, "arm"))
    for action in ("drive", "seat"):
        with pytest.raises(Refused, match="manual"):
            await ctl.perform(peer, command(ctl, action), actor="agent")
    assert not robot.sent


@run_async
async def test_camera_selected_drive_cannot_restart_after_frame_loss(ctl, robot):
    peer = await arm(ctl)
    with pytest.raises(Refused, match="No fresh camera"):
        await ctl.perform(peer, command(ctl, "drive", camera=True, x=1))
    robot.frame, robot.frame_time = b"video", time.monotonic()
    held = command(ctl, "drive", camera=True, x=1)
    await ctl.perform(peer, held)
    robot.frame_time -= 2
    ctl.watch()
    assert not ctl.driver and ctl.armed(peer) and not ctl.paused, "Losing frames stops driving only"
    assert robot.sent[-1] == ("robot.move", ZERO)
    robot.frame_time = time.monotonic()
    with pytest.raises(Refused, match="changed"):
        await ctl.perform(peer, held)
    peer.last_write.clear()
    await ctl.perform(peer, command(ctl, "drive", camera=True, x=1))
    assert ctl.driver is peer


@run_async
async def test_a_turn_stops_at_the_heading_the_duck_measures(ctl, robot):
    from app import steps
    from app.control import Show

    peer = await arm(ctl)
    robot.state["odom"] = {"yaw": 3.0}

    async def spin():
        while True:
            await asyncio.sleep(0.03)
            robot.state["odom"] = {"yaw": math.remainder(robot.state["odom"]["yaw"] + 0.1, math.tau)}
            robot.last_state = robot.last_health = time.monotonic()

    turning = asyncio.create_task(spin())
    step = steps.parse("turn left 90 degrees")
    ctl.show = Show(peer, [step], ctl.epoch)
    began = time.monotonic()
    try:
        await ctl.step(ctl.show, step, "operator")
    finally:
        turning.cancel()
        ctl.show = None
    moves = [params for method, params in robot.sent if method == "robot.move" and params["vyaw"]]
    assert moves and (moves[0]["vx"], moves[0]["vy"], moves[0]["vyaw"]) == (0, -0.2, 1.0), (
        "On the spot at full rate, nudged to the right"
    )
    assert 0 < moves[-1]["vyaw"] < 1.0, "It eases off near the angle"
    assert time.monotonic() - began < step.seconds * 3, "It stops once the heading has turned, across ±180°"
    assert robot.sent[-1] == ("robot.move", ZERO)


def test_a_moving_command_with_still_legs_gets_a_sideways_nudge(ctl, robot):
    from app import steps

    robot.state["joints"] = [0.0] * 15
    back, turn = {"vx": -0.3, "vy": 0.0, "vyaw": 0.0}, {"vx": 0.0, "vy": 0.0, "vyaw": -0.5}
    forward, side = {"vx": 0.3, "vy": 0.0, "vyaw": 0.0}, {"vx": 0.0, "vy": -0.2, "vyaw": 0.0}

    def drive(twist, start, end):
        """The sideways part of each command sent every 0.1 s, as a held key or a combo sends them."""
        return [ctl.gait(twist, start + i / 10)["vy"] for i in range(round((end - start) * 10) + 1)]

    right = steps.KICK_SIDE
    assert right < 0, "Stepping to its right is what starts the gait"
    assert drive(back, 10, 10.9) == [right] * 6 + [0] * 4, "Backward from a standstill starts with a nudge"
    robot.state["joints"] = [0.3] * 15
    assert drive(back, 11, 11.9) == [0] * 10, "Stepping legs need nothing"
    assert drive(back, 12, 12.1) == [right] * 2, "Legs still for a second get another nudge"
    assert drive({**turn, "vyaw": 0.5}, 20, 20.1) == [right] * 2, "Left turns start to the right too"
    assert drive(forward, 30, 30.9) == [0] * 10, "A brisk walk gets a second to start by itself"
    assert drive(forward, 31, 31.1) == [right] * 2
    assert drive(side, 40, 40.5) == [-0.2] * 6, "A sideways walk already starts"
    assert ctl.gait({"vx": 0, "vy": 0, "vyaw": 0}, 41.0)["vy"] == 0

    # A thumb that pushes a stick forward is slow for a moment. That alone makes no sidestep.
    slow = {"vx": 0.02, "vy": 0.0, "vyaw": 0.0}
    assert drive(slow, 50, 50.1) == [right] * 2, "A slow walk needs the nudge"
    assert drive(forward, 50.2, 51.0) == [0] * 9, "Brisk by now, it starts by itself"
    assert right in drive(forward, 51.1, 51.4), "Unless its legs stay still"


@run_async
async def test_a_trip_of_many_legs_is_one_line_in_the_log(ctl, robot, monkeypatch):
    from app.control import Show

    peer, lines = await arm(ctl), []
    monkeypatch.setattr(ctl, "note", lambda actor, kind, text, *_: lines.append(text))
    ctl.show = Show(peer, [], ctl.epoch)
    try:
        for _ in range(3):
            peer.last_write.clear()
            robot.last_state = robot.last_health = time.monotonic()
            await ctl.stride(ctl.show, "operator", x=1.0)
            assert ctl.driver is peer
            ctl.release(peer)
        assert lines == ["Walking in a combo"]
    finally:
        ctl.show = None
    peer.last_write.clear()
    robot.last_state = robot.last_health = time.monotonic()
    await ctl.perform(peer, command(ctl, "drive", x=1.0), actor="operator")
    ctl.release(peer)
    assert lines[1:] == ["Driving by hand", "Released drive"], "A person's own drive still says both"


@run_async
async def test_a_walk_whose_legs_never_step_is_reported(ctl, robot):
    from app import steps
    from app.control import Show

    peer = await arm(ctl)
    robot.state["joints"] = [0.0] * 15

    async def alive():
        while True:
            await asyncio.sleep(0.03)
            robot.last_state = robot.last_health = time.monotonic()

    beat = asyncio.create_task(alive())
    step = steps.parse("walk backwards 2 seconds")
    try:
        ctl.show = Show(peer, [step], ctl.epoch)
        with pytest.raises(Refused, match="legs never stepped"):
            await ctl.step(ctl.show, step, "operator")
        moves = [p for m, p in robot.sent if m == "robot.move" and p["vx"]]
        assert (moves[0]["vx"], moves[0]["vy"]) == pytest.approx((-0.3, -0.2))
    finally:
        beat.cancel()
        ctl.show = None


@run_async
async def test_walking_recentres_a_head_left_aimed_by_an_earlier_look(ctl, robot):
    peer = await arm(ctl)

    def heads():
        return [p for m, p in robot.sent if m == "robot.head"]

    async def walk():
        await asyncio.sleep(0.06)  # Past the drive throttle, as separate walks are
        await ctl.perform(peer, command(ctl, "drive", x=1))
        ctl.release(peer)

    await walk()
    assert heads() == [{"neck_pitch": 0, "head_pitch": 0, "head_yaw": 0, "head_roll": 0}], (
        "After a restart the stored head command is unknown, so the first walk centres it"
    )
    await walk()
    assert len(heads()) == 1, "A centred head is left alone"
    ctl.head_held = True
    await walk()
    assert len(heads()) == 2, "A look from before is cleared when walking starts"


@run_async
async def test_the_head_goes_as_far_as_its_joints_do(ctl, robot):
    from app import steps

    peer = await arm(ctl)
    low, high = steps.REACH["yaw"]
    assert high > 90 and low < -90, "Read from the duck's model, far past the old 55° cap"
    said = await ctl.perform(peer, command(ctl, "head", yaw=80, pitch=40))
    sent = robot.sent[-1][1]
    assert math.degrees(sent["head_yaw"]) == pytest.approx(80) and math.degrees(
        sent["head_pitch"]
    ) == pytest.approx(40)
    assert "as far" not in said
    peer.last_write.clear()
    said = await ctl.perform(peer, command(ctl, "head", yaw=999))
    assert (
        math.degrees(robot.sent[-1][1]["head_yaw"]) == pytest.approx(high)
        and "as far as the head turns" in said
    )
    peer.last_write.clear()
    with pytest.raises(Refused, match="goes from"):
        await ctl.perform(peer, command(ctl, "pose", roll=steps.POSE["roll"][1] + 1))
