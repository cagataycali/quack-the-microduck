import asyncio
import io
import itertools
import math
import threading
import time
from types import SimpleNamespace

import pytest
from PIL import Image

from app import mapview, navigate, steps
from app.agent import make_tools
from app.control import Command, Controller, Peer
from app.protocol import Refused
from app.sim import Simulator
from tests.conftest import brain_of, run_async, run_async_live


def room(rows, res=0.1, origin=(0.0, 0.0)):
    """A grid answer drawn top row first, the way a map is read."""
    rows = rows[::-1]
    return {
        "res_m": res,
        "origin": list(origin),
        "width": len(rows[0]),
        "height": len(rows),
        "cells": "".join(rows),
        "keyframes": [],
    }


WALLED = room(
    [
        "....................",
        "....................",
        ".........#..........",
        ".........#..........",
        ".........#..........",
        ".........#..........",
        ".........#..........",
        ".........#..........",
        "....................",
        "....................",
    ]
)


def crosses_wall(grid, points):
    for a, b in itertools.pairwise(points):
        for i in range(41):
            t = i / 40
            x, y = a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t
            if grid.at(*grid.cell(x, y)) == "#":
                return True
    return False


def test_a_path_goes_around_the_wall_and_keeps_only_the_corners():
    grid = navigate.Grid(WALLED)
    points, end, exact = navigate.Planner(grid).route((0.35, 0.45), (1.65, 0.45))
    assert exact and end == (1.65, 0.45) and points[-1] == end
    assert not crosses_wall(grid, [(0.35, 0.45), *points])
    assert len(points) <= 4, "A straight run needs no waypoints in between"
    assert any(y < 0.2 or y > 0.8 for _, y in points), "Around an end of the wall"


def test_a_goal_inside_furniture_stops_on_the_nearest_floor():
    grid = navigate.Grid(WALLED)
    _, end, exact = navigate.Planner(grid).route((0.35, 0.45), (0.95, 0.45))
    assert not exact and grid.at(*grid.cell(*end)) == "." and math.dist(end, (0.95, 0.45)) <= 0.3


def test_no_way_through_is_refused():
    shut = room(["#####", "#...#", "#...#", "#...#", "#####"], origin=(0, 0))
    for at, c in enumerate(shut["cells"]):
        if c == ".":
            shut["cells"] = shut["cells"][:at] + "." + shut["cells"][at + 1 :]
    with pytest.raises(Refused, match="no way"):
        navigate.Planner(navigate.Grid(shut)).route((0.25, 0.25), (2.0, 2.0))


def test_unseen_floor_may_be_crossed_but_costs_more():
    grid = navigate.Grid(room(["....??????", "....??????", "....??????"]))
    points, _, exact = navigate.Planner(grid).route((0.05, 0.15), (0.95, 0.15))
    assert exact and points[-1] == (0.95, 0.15), "The map holds only where it looked"


def test_exploring_heads_for_the_biggest_nearby_edge():
    grid = navigate.Grid(
        room(
            [
                "??????????????????????",
                "??????????????????????",
                "#....................#",
                "#....................#",
                "#....................#",
                "#....................#",
                "#..............#?????#",
                "#..............#?????#",
                "######################",
            ]
        )
    )
    found = navigate.Planner(grid).frontiers((0.5, 0.25))
    assert len(found) == 2 and found[0][2] > 0.5, "The long edge along the top beats the pocket"
    rest = navigate.Planner(grid).frontiers((0.5, 0.25), [found[0][1:3]])
    assert [f[1:] for f in rest] == [f[1:] for f in found[1:]], "Explored edges are skipped"


def facing(beams_down):
    """A level duck with its ToF at the trunk origin, 20 cm up, looking straight ahead."""
    beams = [[math.cos(d), 0.0, -math.sin(d)] for d in beams_down]
    state = {
        "frames": {"tof": {"pos": [0.0, 0.0, 0.0], "quat": [1, 0, 0, 0]}},
        "safety": {"gravity": [0, 0, -1]},
        "odom": {"position": [0, 0, 0.2], "yaw": 0},
    }
    return beams, state


def test_the_tof_tells_the_floor_from_a_box_ahead():
    beams, state = facing([math.radians(30), math.radians(30), 0.0, 0.0])
    floor = 0.2 / math.sin(math.radians(30))
    frame = {"distance_mm": [round(floor * 1000)] * 2 + [400, 410], "status": [5, 5, 5, 9]}
    points = navigate.hits(frame, beams, state)
    assert len(points) == 2 and all(abs(p[0] - 0.4) < 0.02 for p in points), "The floor is not in the way"
    gap, _ = navigate.ahead(points)
    assert abs(gap - (0.4 - navigate.BEAK)) < 0.02
    lone = navigate.ahead(points[:1])[0]
    assert lone == math.inf, "One zone alone is noise until another confirms it"
    frame["status"] = [5, 5, 255, 255]
    assert navigate.hits(frame, beams, state) == [], "No target is clear, not in the way"
    assert navigate.hits(frame, beams, {**state, "frames": {}}) is None


def test_tilted_trunk_is_levelled_by_gravity():
    pitch = math.radians(20)
    gravity = [math.sin(pitch), 0.0, -math.cos(pitch)]
    level = navigate.levelling(gravity)
    assert [round(v, 6) for v in navigate.rotate(level, gravity)] == [0.0, 0.0, -1.0]


class Odometer:
    def __init__(self):
        self.state = {"t_ns": 1, "odom": {"position": [0, 0, 0.2], "yaw": 0.0}}
        self.map = {"t_ns": 1, "pose": {"x": 1.0, "y": 0.0, "yaw": math.pi / 2}, "keyframes": 3}
        self.samples = {"map": time.monotonic()}


def test_the_pose_between_map_updates_follows_odometry():
    device = Odometer()
    where = navigate.Where(device)
    assert where.now() == (1.0, 0.0, math.pi / 2)
    device.state = {"t_ns": 2, "odom": {"position": [0.5, 0, 0.2], "yaw": 0.1}}
    x, y, yaw = where.now()
    assert (round(x, 6), round(y, 6), round(yaw, 6)) == (1.0, 0.5, round(math.pi / 2 + 0.1, 6))
    device.map = {"t_ns": 2, "lost": "carried", "keyframes": 3}
    assert where.now() is None and where.lost() == "carried"
    device.samples["map"] = time.monotonic() - 10
    assert where.lost() == "waiting"


def test_trips_parse_from_plain_words():
    assert steps.parse("go to 1.2, -0.4") == steps.Step("go", "go to (1.20, -0.40)", x=1.2, y=-0.4)
    assert steps.parse("walk to x 1 y 2").kind == "go"
    assert steps.parse("go back to the charger") == steps.Step("go", "go to charger", "charger")
    assert steps.parse("walk to the left").kind == "drive", "Directions stay walks"
    assert steps.parse("explore the room").kind == "explore"
    assert steps.parse("look all around").kind == "survey"


def test_the_agent_map_has_a_grid_a_duck_and_coordinates():
    answer = {**WALLED, "pose": {"x": 0.35, "y": 0.45, "yaw": 0.0}}
    picture = Image.open(io.BytesIO(mapview.picture(answer, [{"name": "door", "x": 1.6, "y": 0.5}])))
    assert picture.format == "PNG" and min(picture.size) > 200
    text = mapview.text(answer, [{"name": "door", "x": 1.6, "y": 0.5}])
    assert "@" in text and "1" in text.split("\n", 1)[1] and "+0.45 |" in text


async def start(config, store):
    device = Simulator()
    ctl = Controller(config, device, store)
    worker = asyncio.create_task(device.run())
    peer = Peer("owner")
    ctl.join(peer)
    await asyncio.sleep(0.1)
    await ctl.perform(peer, Command(action="arm", epoch=0, stamp=time.monotonic()))
    return device, ctl, peer, worker


@run_async
async def test_a_simulated_duck_walks_to_a_spot_and_a_named_place(config, store):
    device, ctl, peer, worker = await start(config, store)
    try:
        said = await ctl.combo(peer, ["go to 0.3 0.7"], epoch=ctl.epoch)
        assert "Arrived at (0.30, 0.70)" in said
        assert math.dist(device.pose[:2], (0.3, 0.7)) <= navigate.ARRIVED + 0.02
        assert not ctl.driver and not ctl.show and ctl.route() == []
        with pytest.raises(Refused, match="no place called “kitchen”"):
            await ctl.combo(peer, ["go to the kitchen"], epoch=ctl.epoch)
        store.put_place(config.slug, "Kitchen door", 0.2, -0.3)
        said = await ctl.combo(peer, ["go to the kitchen"], epoch=ctl.epoch)
        assert "Arrived at Kitchen door" in said and math.dist(device.pose[:2], (0.2, -0.3)) < 0.12
        ctl.device.watch("map")
        assert ctl.live(Peer("x"))["control"]["combo"] is None
    finally:
        worker.cancel()


@run_async
async def test_the_tof_steers_a_trip_around_what_the_map_never_saw(config, store):
    device, ctl, peer, worker = await start(config, store)
    cone = (1.05, 0.09)
    closest = math.inf

    async def track():
        nonlocal closest
        while True:
            closest = min(closest, math.dist(device.pose[:2], cone))
            await asyncio.sleep(0.02)

    watcher = asyncio.create_task(track())
    try:
        said = await ctl.combo(peer, ["go to 1.3 0.1"], epoch=ctl.epoch)
        assert "Arrived" in said and "went around something the map did not show" in said
        assert closest > 0.15, "The duck never walked into the cone"
        met = store.sightings(config.slug, label="obstacle")
        # A second cone stands just behind the goal, and on some walks the duck meets that one as well.
        near = min(met, key=lambda spot: math.dist((spot["x"], spot["y"]), cone))
        assert math.dist((near["x"], near["y"]), cone) < 0.4, "It learns where something stands"
        known = {spot["id"] for spot in met}
        assert store.meet(config.slug, near["x"] + 0.1, near["y"]) in known, "Meeting it again adds nothing"
    finally:
        watcher.cancel()
        worker.cancel()


@run_async
async def test_a_trip_forgets_old_obstacles_before_it_gives_up(config, store, monkeypatch):
    """A real duck met so many things in a minute and a half that they walled it in, 1.4 m from where it had begun."""
    device, ctl, peer, worker = await start(config, store)
    x, y, _ = device.pose
    ring = [(x + 0.45 * math.cos(a / 10), y + 0.45 * math.sin(a / 10)) for a in range(63)]
    begin, trips = navigate.Trip.__post_init__, []

    def walled(old):
        def init(trip):
            begin(trip)
            # Either all of the ring was met long ago, or the duck has only just seen it.
            trip.seen, trip.latest = [*ring], len(ring) if old else 0
            trips.append(trip)

        monkeypatch.setattr(navigate.Trip, "__post_init__", init)

    try:
        walled(old=False)
        with pytest.raises(Refused, match="Something stands in every way there"):
            await ctl.combo(peer, ["go to 0.3 0.7"], epoch=ctl.epoch)
        assert math.dist(device.pose[:2], (x, y)) < 0.05 and trips[-1].forgot == 0, (
            "What it sees now counts"
        )
        walled(old=True)
        said = await ctl.combo(peer, ["go to 0.3 0.7"], epoch=ctl.epoch)
        assert "Arrived" in said and trips[-1].forgot == 1
    finally:
        worker.cancel()


def test_forgetting_ends():
    trip = navigate.Trip(SimpleNamespace(state={}, samples={}, map=None), None, None, None, [])
    for lap in range(navigate.FORGETS + 1):
        trip.seen, trip.latest = [(0, 0), (1, 1)], 1
        assert trip.forget() == (lap < navigate.FORGETS), (
            "It does not go back and forth between two walls forever"
        )
    trip.forgot, trip.latest = 0, 0
    assert not trip.forget() and trip.seen, "The latest obstacle stays"


@run_async
async def test_a_duck_that_loses_its_place_stands_and_then_walks_on(config, store):
    device, ctl, peer, worker = await start(config, store)
    watchdog = asyncio.create_task(ctl.watchdog())
    try:
        trip = asyncio.create_task(ctl.combo(peer, ["go to 0.9 0.9"], epoch=ctl.epoch))
        while not any(device.twist.values()):
            await asyncio.sleep(0.02)
        sense, device.sense = device.sense, lambda *_: None
        await asyncio.sleep(navigate.POSE_STALE + 0.5)
        assert not ctl.driver and not trip.done()
        here = device.pose[:2]
        await asyncio.sleep(0.5)
        assert device.pose[:2] == here, "It stands while it does not know where it is"
        device.sense = sense
        assert "Arrived" in await trip
    finally:
        watchdog.cancel()
        worker.cancel()


@run_async
async def test_stop_ends_a_trip(config, store):
    device, ctl, peer, worker = await start(config, store)
    try:
        ctl.store.put("agent_moves", "on")
        trip = asyncio.create_task(ctl.combo(peer, ["go to 1.5 1.5"], epoch=ctl.epoch))
        while not ctl.route():
            await asyncio.sleep(0.05)
        assert len(ctl.route()) >= 2, "The dashboard sees the planned path"
        await asyncio.sleep(0.5)
        await ctl.perform(peer, Command(action="stop", epoch=ctl.epoch, stamp=time.monotonic()))
        with pytest.raises(Refused):
            await trip
        assert math.dist(device.pose[:2], (1.5, 1.5)) > 1 and not ctl.driver
    finally:
        worker.cancel()


@pytest.mark.parametrize("words, work", [("go to 1.5 1.5", "route"), ("explore", "frontiers")])
@run_async_live
async def test_everything_goes_on_while_a_duck_plans_its_way(config, store, monkeypatch, words, work):
    # On a big map this takes seconds. Here it takes until the test lets it end.
    began, end, let_go = threading.Event(), threading.Event(), []
    plan = getattr(navigate.Planner, work)

    def slow(*args):
        began.set()
        let_go.append(end.wait(3))
        return plan(*args)

    monkeypatch.setattr(navigate.Planner, work, slow)
    _, ctl, peer, worker = await start(config, store)
    try:
        for x, y in ((0, 0), (0.05, 0)):
            ctl.device.room.mark(x, y, ".")
        trip = asyncio.create_task(ctl.combo(peer, [words], epoch=ctl.epoch))
        while not began.is_set():
            await asyncio.sleep(0.01)
        assert not let_go, "The watchdogs of all ducks run while it plans"
        await ctl.perform(peer, Command(action="stop", epoch=ctl.epoch, stamp=time.monotonic()))
        with pytest.raises(Refused, match="pressed Stop"):
            await trip
        assert not let_go, "Stop does not wait for the plan"
        assert not ctl.show and ctl.route() == []
    finally:
        end.set()
        worker.cancel()


@run_async
async def test_a_map_for_an_agent_is_drawn_beside_the_watchdogs(config, store, monkeypatch):
    device, ctl, peer, worker = await start(config, store)
    threads = []

    def noted(draw):
        return lambda *args: threads.append(threading.current_thread()) or draw(*args)

    for name in ("text", "picture"):
        monkeypatch.setattr(mapview, name, noted(getattr(mapview, name)))
    try:
        brain = brain_of(ctl)
        tools = make_tools(brain.fleet, brain.moves, brain.firmware, peer, asyncio.Queue())
        answer = await next(t for t in tools if t.tool_name == "duck_map")(name="")
        assert answer["status"] == "success" and len(threads) == 2
        assert threading.main_thread() not in threads
    finally:
        worker.cancel()


@run_async
async def test_agents_see_the_map_name_places_and_send_the_duck(config, store):
    device, ctl, _, worker = await start(config, store)
    try:
        brain = brain_of(ctl)
        owner = brain.fleet.join("owner")
        await ctl.perform(owner, Command(action="arm", epoch=ctl.epoch, stamp=time.monotonic()))
        events = asyncio.Queue()
        tools = {
            t.tool_name: t for t in make_tools(brain.fleet, brain.moves, brain.firmware, owner, events)
        }
        assert {"duck_map", "duck_go_to", "duck_explore", "duck_place"} <= tools.keys()
        await ctl.combo(owner, ["look all around"], epoch=ctl.epoch)
        seen = await tools["duck_map"]()
        assert seen["status"] == "success" and "It stands at x 0.00" in seen["content"][0]["text"]
        assert seen["content"][1]["image"]["format"] == "png"
        kit = make_tools(brain.fleet, brain.moves, brain.firmware, owner, events, "voice")
        spoken = await next(t for t in kit if t.tool_name == "duck_map")()
        assert spoken == {**seen, "content": seen["content"][:1]}, "A picture would end a voice call"
        named = await tools["duck_place"](place="start")
        assert named["status"] == "success" and store.places(config.slug)[0]["name"] == "start"
        went = await tools["duck_go_to"](x=-0.4, y=0.2)
        assert went["status"] == "success" and "Arrived" in went["content"][0]["text"]
        back = await tools["duck_go_to"](place="start")
        assert back["status"] == "success" and math.dist(device.pose[:2], (0, 0)) < 0.12
        seen = {
            "label": "cat",
            "x": 1.0,
            "y": 0.0,
            "from_x": 0.0,
            "from_y": 0.0,
            "bearing": 0.0,
            "score": 0.9,
        }
        store.add_sighting(config.slug, seen, time.time())
        roaming = await tools["duck_wander"]()
        assert roaming["status"] == "success", roaming
        async with asyncio.timeout(3):
            while ctl.device.games() != ["solo"]:
                await asyncio.sleep(0.05)
        refused = await tools["duck_go_to"](x=0.3, y=0.3)
        assert refused["status"] == "error", "A trip waits until the wandering ends"
        ended = await tools["duck_wander"](on=False)
        assert ended["status"] == "success", ended
        async with asyncio.timeout(3):
            while ctl.device.games():
                await asyncio.sleep(0.05)
        await brain.firmware.call(ctl, "map.wipe", {})
        assert store.places(config.slug) == [], "A new map forgets the old one's places"
        assert store.sightings(config.slug) == [], "and where things were seen on it"
    finally:
        worker.cancel()


@run_async
async def test_the_thinker_has_every_tool_and_lives_as_a_character(config, store):
    ctl = Controller(config, Simulator(), store)
    brain = brain_of(ctl)
    owner = brain.fleet.join("owner")

    def names(channel):
        tools = make_tools(brain.fleet, brain.moves, brain.firmware, owner, asyncio.Queue(), channel)
        return {t.tool_name for t in tools}

    assert names("thinker") == names("chat"), "Every agent gets every tool"
    from app.thinker import Thinker

    mute = SimpleNamespace(can_speak=lambda _: False)
    thinker = Thinker(brain.fleet, brain, None, ctl, mute)
    store.put(thinker.prefix + ".gestures", "on")
    goals = thinker.goals(False)
    assert "duck_explore" in goals and "the person" in goals and "duck_get_up" in goals
    store.put(thinker.prefix + ".gestures", "off")
    assert "may not move" in thinker.goals(False)
