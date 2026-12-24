import asyncio
import math
import time
from dataclasses import replace

import pytest

from app import playroom, steps
from app.control import Controller, Peer
from app.guests import Guest
from app.protocol import GAMES, LEVEL, ZERO, Refused, beacon_id
from app.sim import Simulator
from tests.conftest import run_async
from tests.test_control import arm, command


def playing(robot, game, value=None):
    robot.state[GAMES[game].block] = {} if value is None else value


def guest(peer, control=True):
    peer.guest = Guest(1, "Ada", ["duck"], control, False, 24, "", "", 0, time.time() + 60, 0)
    return peer


async def settle():
    for _ in range(6):
        await asyncio.sleep(0)


@run_async
async def test_a_game_stays_under_control(ctl, robot, store):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "play", name="ball", on=True, alone=True))
    assert robot.sent[-1] == ("robot.soccer", {"active": True, "autonomous": True})
    playing(robot, "ball", {"autonomous": True, "phase": "searching"})
    assert ctl.live(peer)["games"] == ["ball"] and ctl.blocked() is None
    assert store.get("games:duck") == "ball"

    robot.state["policy"] = "kick"
    ctl.watch()
    assert ctl.games
    robot.state["policy"] = "stand"
    await ctl.perform(peer, command(ctl, "sound", name="chirp"))
    await ctl.perform(peer, command(ctl, "drive", x=1))
    ctl.release(peer)
    with pytest.raises(Refused, match="Ball game is running"):
        await ctl.perform(peer, command(ctl, "head", yaw=5))
    for action, more in (("head", {"yaw": 5}), ("combo", {"steps": ["curious"]})):
        with pytest.raises(Refused, match="Ball game is running"):
            await ctl.perform(peer, command(ctl, action, **more), actor="agent")

    peer.last_write.clear()

    await ctl.perform(peer, command(ctl, "play", name="theremin", on=True))
    assert robot.sent[-2:] == [
        ("robot.soccer", {"active": False, "autonomous": False}),
        ("robot.theremin", {"active": True}),
    ]
    robot.state["soccer"] = None
    playing(robot, "theremin")
    robot.state["safety"]["picked_up"] = True
    ctl.watch()
    assert ctl.games
    robot.state["safety"]["picked_up"] = False

    await ctl.perform(peer, command(ctl, "play", name="theremin", on=False))
    robot.state["theremin"] = None
    assert (
        robot.sent[-1] == ("robot.theremin", {"active": False})
        and not ctl.games
        and not store.get("games:duck")
    )


@run_async
async def test_stop_ends_every_game_and_a_lost_dashboard_ends_its_own(ctl, robot, hardware_config, store):
    peer = await arm(ctl)
    playing(robot, "laser")
    assert "Laser chase is running" in ctl.blocked()
    said = await ctl.stop("operator")
    assert "games stopped" in said and ("robot.laserTrack", {"active": False}) in robot.sent
    robot.state["laser"] = None

    await ctl.perform(peer, command(ctl, "arm"))
    await ctl.perform(peer, command(ctl, "play", name="solo", on=True))
    robot.refuse = True
    ctl.leave(peer)
    ctl.watch()
    await settle()
    assert ctl.ending == {"solo"} and robot.wanted.is_set(), "the link has to stay until the robot confirms"
    assert store.get("games:duck") == "solo"

    robot.refuse, later = False, Controller(hardware_config, robot, store)
    later.watch()
    await settle()
    assert robot.sent[-1] == ("robot.autonomous", {"active": False}) and not store.get("games:duck")
    later.watch()
    assert not robot.wanted.is_set()


@run_async
async def test_what_the_dashboard_cannot_end_is_said(ctl, robot):
    await arm(ctl)
    robot.state["chorale"] = {"part": 1, "voices": 2}
    assert "singing with other ducks" in ctl.blocked()
    ctl.watch()
    assert not ctl.fit
    assert "singing with other ducks" in await ctl.stop("operator")


@run_async
async def test_follow_me_asks_for_a_person_and_stop_ends_it(ctl, robot):
    peer = await arm(ctl)
    said = await ctl.perform(peer, command(ctl, "play", name="follow", on=True))
    assert "Follow me started" in said
    assert robot.sent[-1] == ("robot.follow", {"active": True, "target": "person", "walk": True})
    playing(robot, "follow", {"camera": "looking at 8 Hz", "target": "person", "target_m": [1.2, 0.1]})
    assert robot.games() == ["follow"]
    assert robot.play()["follow"] == {"target": [1.2, 0.1], "what": "person", "camera": "looking at 8 Hz"}
    await ctl.stop("operator")
    assert ("robot.follow", {"active": False}) in robot.sent


@run_async
async def test_following_switched_on_the_robot_is_ended_from_the_dashboard(ctl, robot):
    await arm(ctl)
    robot.state["follow"] = {"camera": "looking at 2 Hz"}
    assert "Follow me is running" in ctl.blocked()
    await ctl.stop("operator")
    assert ("robot.follow", {"active": False}) in robot.sent


@run_async
async def test_firmware_without_robot_follow_is_named(ctl, robot):
    peer = await arm(ctl)

    async def unknown(method, params):
        robot.sent.append((method, params.copy()))
        if method == "robot.follow":
            raise Refused('unknown method "robot.follow"')
        return {"accepted": True}

    robot.command = unknown
    with pytest.raises(Refused, match="firmware can't start Follow me yet: it has no robot.follow"):
        await ctl.perform(peer, command(ctl, "play", name="follow", on=True))
    assert not ctl.games and not ctl.ending
    # An older version kept such a game to be ended, also over a restart. Stop still confirms, and forgets it.
    ctl.ending = {"follow"}
    assert await ctl.stop("operator") == "Drive and games stopped."
    assert not ctl.ending and ctl.store.get(f"games:{ctl.cfg.slug}") == ""


@run_async
@pytest.mark.parametrize("stuck", GAMES)
async def test_stop_ends_every_game_also_when_one_of_them_fails(ctl, robot, stuck):
    await arm(ctl)

    async def one_fails(method, params):
        robot.sent.append((method, params.copy()))
        if method == GAMES[stuck].method:
            raise Refused("No answer")
        return {"accepted": True}

    robot.command = one_fails
    ctl.ending = set(GAMES)
    with pytest.raises(Refused, match="Stop unconfirmed. No answer"):
        await ctl.stop("operator")
    assert {game.method for game in GAMES.values()} <= {method for method, _ in robot.sent}
    assert ctl.ending == {stuck}


@run_async
async def test_a_game_the_robot_reports_is_not_taken_for_unknown(ctl, robot):
    await arm(ctl)
    robot.state["follow"] = {"camera": "looking at 2 Hz"}

    async def unknown(method, params):
        if method == "robot.follow":
            raise Refused('unknown method "robot.follow"')
        return {"accepted": True}

    robot.command = unknown
    with pytest.raises(Refused, match="Stop unconfirmed"):
        await ctl.stop("operator")
    assert ctl.ending == {"follow"}


@run_async
async def test_a_simulated_duck_says_it_cannot_follow():
    with pytest.raises(Refused, match="no camera to follow you"):
        await Simulator().command("robot.follow", {"active": True, "target": "person", "walk": True})


@run_async
async def test_an_unconfirmed_start_is_taken_back(ctl, robot):
    peer = await arm(ctl)
    robot.refuse = True
    with pytest.raises(Refused):
        await ctl.perform(peer, command(ctl, "play", name="laser", on=True))
    assert ctl.ending == {"laser"} and not ctl.games
    robot.refuse = False
    ctl.watch()
    await settle()
    assert robot.sent[-1] == ("robot.laserTrack", {"active": False})


@run_async
async def test_body_pose_never_blocks_walking_or_outlives_the_controls(ctl, robot):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "pose", height=-25, roll=10, pitch=-5))
    method, params = robot.sent[-1]
    assert method == "robot.pose" and params["active"] and params["z"] == -0.025
    assert params["roll"] == pytest.approx(math.radians(10))
    peer.last_write.clear()
    with pytest.raises(Refused, match="15 degrees"):
        await ctl.perform(peer, command(ctl, "pose", roll=18))
    await ctl.perform(peer, command(ctl, "mouth", level=0.5))
    await ctl.perform(peer, command(ctl, "drive", x=1))
    released = [p for m, p in robot.sent if m == "robot.pose"][-1]
    assert released == {**LEVEL, "active": False} and robot.sent[-1][0] == "robot.move"
    ctl.release(peer)

    peer.last_write.clear()
    await ctl.perform(peer, command(ctl, "pose", height=-20))
    robot.refuse = True
    ctl.leave(peer)
    assert ctl.leaning and robot.wanted.is_set()
    robot.refuse = False
    ctl.watch()
    await settle()
    assert ("robot.pose", {**LEVEL, "active": False}) in robot.sent[-2:] and not ctl.leaning


@run_async
async def test_sounds_and_light_go_together_with_walking(ctl, robot):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "drive", x=1))
    robot.pending = asyncio.Event()
    ride = asyncio.create_task(ctl.perform(peer, command(ctl, "sound", name="wheee", on=True)))
    await asyncio.sleep(0.06)
    await ctl.perform(peer, command(ctl, "drive", x=1))
    assert robot.sent[-1][0] == "robot.move", "an unanswered sound must not interrupt the walk"
    robot.pending.set()
    await ride
    await ctl.perform(peer, command(ctl, "sound", name="wheee"))
    assert [p for m, p in robot.sent if m == "robot.sound"] == [
        {"tag": "wheee", "hold": True},
        {"tag": "wheee", "hold": False},
    ]
    await ctl.perform(peer, command(ctl, "light", name="red", on=True, level=0.5))
    assert robot.sent[-1] == (
        "robot.flashlight",
        {"on": True, "toggle": False, "color": "red", "brightness": 0.5},
    )
    await asyncio.sleep(0.4)


@run_async
async def test_guests_change_nothing_that_lasts(ctl, robot):
    peer = guest(await arm(ctl))
    for action in ("photo", "volume"):
        with pytest.raises(Refused, match="Only the owner"):
            await ctl.perform(peer, command(ctl, action))
    await ctl.perform(peer, command(ctl, "light", on=True))
    peer.guest.control = False
    with pytest.raises(Refused, match="not control it"):
        await ctl.perform(peer, command(ctl, "play", name="ball"))
    assert not [m for m, _ in robot.sent if m in ("photo.take", "robot.soccer")]


@run_async
async def test_photo_holds_the_duck_still(ctl, robot):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "photo"))
    assert robot.sent[-1] == ("photo.take", {})
    robot.state["policy"] = "photo"
    ctl.watch()
    assert ctl.fit
    with pytest.raises(Refused, match="current action"):
        await ctl.perform(peer, command(ctl, "sound", name="coo"))


@run_async
async def test_agents_play_only_with_the_moves_switch(ctl, robot, store):
    peer = await arm(ctl)
    store.put("agent_moves", "off")
    start = command(ctl, "play", name="ball", on=True)
    with pytest.raises(Refused, match="manual"):
        await ctl.perform(peer, start, actor="agent")
    store.put("agent_moves", "on")
    await ctl.perform(peer, command(ctl, "play", name="ball", on=True), actor="agent")
    assert robot.sent[-1][0] == "robot.soccer"


@run_async
async def test_a_duck_on_skates_can_be_driven_and_repaired(ctl, robot):
    robot.policies["mode"] = "roller"
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "drive", x=1))
    ctl.release(peer)
    robot.policies["enabled"] = False
    assert "Care page" in ctl.blocked()
    with pytest.raises(Refused, match="Care page"):
        async with ctl.settled():
            pass
    async with ctl.settled(repair=True):
        assert ctl.busy
    assert not ctl.busy


@pytest.mark.parametrize(
    "text, wanted",
    [
        ("lean left", dict(kind="pose", roll=-12, pitch=0)),
        ("lean forward 5", dict(kind="pose", pitch=5)),
        ("crouch", dict(kind="pose", height=-25)),
        ("straighten up", dict(kind="pose", height=0, roll=0)),
        ("open your beak", dict(kind="mouth", level=1)),
        ("close beak", dict(kind="mouth", level=0)),
        ("red light", dict(kind="light", name="red", on=True)),
        ("turn off the light", dict(kind="light", on=False)),
        ("light off", dict(kind="light", on=False)),
        ("flashlight", dict(kind="light", name="", on=True)),
        ("wheeee for 3 seconds", dict(kind="sound", name="wheee", seconds=3)),
        ("alarm", dict(kind="sound", name="alarm")),
    ],
)
def test_new_steps(text, wanted):
    step = steps.parse(text)
    assert {key: getattr(step, key) for key in wanted} == wanted


@run_async
async def test_a_combo_with_poses_ends_level(config, store):
    ctl = Controller(config, Simulator(), store)
    peer = ctl.join(Peer("owner"))
    await ctl.perform(peer, command(ctl, "arm"))
    worker = asyncio.create_task(ctl.device.run())
    try:
        done = ctl.combo(peer, ["crouch", "open beak", "green light", "close beak"], epoch=ctl.epoch)
        assert "crouch" in await asyncio.wait_for(done, 8)
        assert not any(ctl.stance.values()) and ctl.device.level == LEVEL
        assert ctl.device.switches["flashlight"] and ctl.lamp["color"] == "green"
    finally:
        worker.cancel()
        await asyncio.gather(worker, return_exceptions=True)


def run(duck, seconds, each=lambda: None):
    now = time.monotonic()
    for i in range(int(seconds * 50)):
        duck.tick(now + i / 50, 0.02)
        each()


@run_async
async def test_the_simulated_duck_walks_to_its_ball_and_kicks_it():
    duck = Simulator()
    await duck.command("robot.soccer", {"active": True, "autonomous": True})
    before = duck.room.ball.copy()
    phases = set()
    run(duck, 60, lambda: phases.add(duck.state["soccer"]["phase"]))
    assert duck.room.kicks >= 2 and math.dist(before, duck.room.ball) > 0.1
    assert {"approaching", "kicking"} <= phases
    assert all(abs(v) <= playroom.REACH for v in (*duck.room.ball, *duck.pose[:2]))
    told = duck.play()["ball"]
    assert told["kicks"] == duck.room.kicks and told["alone"]
    await duck.command("robot.soccer", {"active": False, "autonomous": False})
    run(duck, 1)
    assert duck.games() == [] and duck.state["loop"] is not None


@run_async
async def test_the_simulated_duck_follows_the_dot_and_wanders():
    duck = Simulator()
    await duck.command("robot.laserTrack", {"active": True})
    run(duck, 25)
    near = math.hypot(*playroom.toward(duck.pose, *duck.room.dot))
    assert near < 0.45 and duck.play()["laser"]["at"]
    await duck.command("robot.soccer", {"active": True, "autonomous": False})
    run(duck, 0.2)
    assert duck.games() == ["ball"], "each of these two ends the other, as on the robot"
    await duck.command("robot.soccer", {"active": False, "autonomous": False})
    await duck.command("robot.autonomous", {"active": True})
    begin = duck.life["distance_m"]
    run(duck, 30)
    assert duck.life["distance_m"] - begin > 0.5 and duck.games() == ["solo"]


@run_async
async def test_simulated_depth_map_and_aim():
    duck = Simulator()
    for view in ("map", "depth"):
        duck.wants[view] = math.inf
    run(duck, 3)
    seen = duck.depths()
    assert (seen["rows"], seen["cols"]) == (8, 8) and len(seen["mm"]) == 64
    far = [v for v in seen["mm"][:8] if v]
    assert all(1000 < v < 3500 for v in far), "the top row looks at the wall ahead"
    assert 250 < seen["mm"][60] < 900, "the bottom row looks at the floor"
    assert len(duck.grid["cells"]) == playroom.SIDE**2 and {"#", "."} < set(duck.grid["cells"])
    assert (await duck.ask("map.wipe", {}))["keyframes"] == 1
    assert await duck.aim(0.5, 0, 1.33) == "Looking there" and duck.head["head_yaw"] < 0
    said = [await duck.aim(-1, 0, 4) for _ in range(4)]
    assert said[0] == "Looking there" and "as far" in said[-1], "Aims add up to the end of the joint"
    with pytest.raises(Refused, match="real duck"):
        await duck.ask("net.status", {})


@run_async
async def test_simulated_body_and_theremin():
    duck = Simulator()
    await duck.command("robot.pose", {"z": 0, "roll": 0.2, "pitch": 0, "active": True})
    run(duck, 1.5)
    assert duck.state["sim_body"][2] == pytest.approx(math.sin(0.1), abs=0.02)
    await duck.command("robot.pose", {**LEVEL, "active": False})
    await duck.command("robot.theremin", {"active": True})
    notes = []
    run(duck, 8, lambda: notes.append(duck.play()["theremin"]["hz"]))
    assert max(notes) > 1.5 * min(notes) and duck.life["theremin_s"] > 7
    assert duck.drive(ZERO) is None


def test_a_duck_lists_the_ducks_it_hears_and_its_own_beacon(ctl, robot):
    assert robot.nearby() == [] and ctl.live(None)["nearby"] == [], "older firmware lists nobody"
    robot.state["ducks"] = [
        {"id": 0x3D2A, "rssi": -55, "age_ms": 40, "singing": True, "willing": True},
        {"id": 0x1F, "age_ms": 900},
        {"id": "not a duck"},
        "junk",
    ]
    assert ctl.live(None)["nearby"] == [
        {"id": 0x3D2A, "rssi": -55, "age": 40, "singing": True},
        {"id": 0x1F, "rssi": None, "age": 900, "singing": False},
    ]
    assert ctl.about()["beacon"] is None
    robot.beacon = 0xAEFF
    assert ctl.about()["beacon"] == 0xAEFF
    robot.state["beacon_id"] = 0x1234
    assert ctl.about()["beacon"] == 0x1234, "the id the robot says wins over the worked-out one"


def test_beacon_ids_match_the_firmware():
    # The firmware's own pinned value: sha256("test-serial") starts c96f1146, mixed to 16 bits.
    assert beacon_id("test-serial") == 0xAEFF


def test_only_whoever_reports_a_game_plays_it(ctl, robot, config, store):
    assert robot.play() == {} and ctl.live(None)["games"] == []
    robot.state["soccer"] = {
        "autonomous": False,
        "ball": {"seen": True, "px": [320, 120], "frame": [640, 480], "radius_px": 32},
        "target_m": [1.2, 0.1],
    }
    assert robot.play()["ball"]["at"] == [0.5, 0.25] and robot.play()["ball"]["r"] == 0.05
    robot.state["soccer"]["ball"] = {"seen": True, "px": ["x", None], "frame": [0, 0]}
    assert robot.play()["ball"]["at"] is None
    assert not Controller(replace(config, slug="other"), Simulator(), store).ending
