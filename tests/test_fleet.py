import asyncio
import secrets
import sqlite3
import time
from dataclasses import replace
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from app import names, server
from app.control import Command, Controller, Show
from app.fleet import DuckForm, Fleet, summary
from app.protocol import Refused
from app.sim import Simulator
from app.store import Store
from tests.conftest import RecordingDuck, brain_of, run_async
from tests.test_server import browser, packet, send, sign_in, websocket

CODE = "md1:duck-{}:" + "ab" * 32


def robot(name, number=1, **more):
    return DuckForm(name=name, mode="robot", host=f"duck-{number}.local", setup=CODE.format(number), **more)


@pytest.fixture
def fleet(config, store):
    return Fleet(config, store, lambda cfg: Simulator())


@run_async
async def test_four_ducks_survive_a_restart_with_their_own_settings(fleet, config, store):
    for name in ("Sage", "Sky", "Sun"):
        await fleet.add(DuckForm(name=name, color="sky"))
    assert fleet.names == ["Duck", "Sage", "Sky", "Sun"]
    await fleet.change("sky", DuckForm(name="Cloud", color="lavender"))
    again = Fleet(config, store, lambda cfg: Simulator())
    assert again.names == ["Duck", "Sage", "Cloud", "Sun"]
    assert (
        again.get("sky").cfg.color == "lavender"
        and again.get("sky").cfg.folder == config.folder / "ducks" / "sky"
    )
    sighting = {
        "label": "cat",
        "x": 1.0,
        "y": 2.0,
        "from_x": 0.0,
        "from_y": 0.0,
        "bearing": 0.0,
        "score": 0.9,
    }
    store.put_place("sage", "kitchen", 1.0, 2.0)
    store.add_sighting("sage", sighting, 1.0)
    store.put("keep_controls:sage", "on")
    await again.remove("sage")
    assert Fleet(config, store, lambda cfg: Simulator()).names == ["Duck", "Cloud", "Sun"]
    with pytest.raises(Refused, match="not on this dashboard"):
        again.get("sage")
    # A new duck that takes the same name starts with nothing of the old one's map or settings.
    assert (
        not store.places("sage") and not store.sightings("sage") and store.get("keep_controls:sage") == ""
    )


@run_async
async def test_names_stay_clear_of_commands_and_each_other(fleet):
    for wrong in ("all", "Both", "stop", "Stop now", "  ", "!!", "a, b", "duck", "DUCK!"):
        with pytest.raises(Refused):
            await fleet.add(DuckForm(name=wrong))
    for number in range(12):
        await fleet.add(DuckForm(name=f"Duck {number}"))
    assert len(fleet.names) == 13, "A dashboard holds as many ducks as you add"


@run_async
async def test_real_ducks_need_their_own_setup_code(fleet):
    with pytest.raises(Refused, match="setup code"):
        await fleet.add(DuckForm(name="Sky", mode="robot", host="duck-1.local"))
    for host in ("http://duck", "duck 1", "a..b", ""):
        with pytest.raises(Refused, match="IP address"):
            await fleet.add(robot("Sky").model_copy(update={"host": host}))
    key = await fleet.add(robot("Sky"))
    cfg = fleet.get(key).cfg
    assert (cfg.robot_id, cfg.allow_motion, fleet.get(key).sim) == ("duck-1", True, False)
    with pytest.raises(Refused, match="already on this dashboard"):
        await fleet.add(robot("Sun"))
    assert "ab" * 8 not in repr(fleet.details()) and fleet.details()["ducks"][1]["has_setup"]

    control = fleet.get(key)
    await fleet.change(key, DuckForm(name="Blue", mode="robot", host="duck-1.local", allow_motion=False))
    assert (
        fleet.get(key) is control
        and control.cfg.setup.startswith("md1:duck-1:")
        and not control.cfg.allow_motion
    )
    await fleet.change(key, DuckForm(name="Blue", mode="robot", host="10.0.0.9"))
    assert fleet.get(key) is not control and fleet.get(key).epoch > control.epoch


SIGHTING = {"label": "cat", "x": 1.0, "y": 2.0, "from_x": 0.0, "from_y": 0.0, "bearing": 0.0, "score": 0.9}
HOP = {
    "name": "hop",
    "source": "ada/hop@" + "a" * 40,
    "about": "",
    "seconds": 2.0,
    "seated": 0,
    "trusted": 1,
    "travel": 0.0,
    "height": 0.0,
    "run": "",
    "tipped": 0,
}


def settle_in(control, store):
    """What is kept for a duck after a while in use."""
    key = control.cfg.slug
    store.put(f"keep_controls:{key}", "on")
    store.put(f"tuned:{key}", '["sway"]')
    store.put(f"games:{key}", "ball")
    store.put(f"starter:{key}", "done")
    store.put(f"thinker:{key}.on", "on")
    store.put(f"audio.{key}", "paired")
    store.save_move({"duck": key, **HOP})
    store.put_place(key, "kitchen", 1.0, 2.0)
    store.add_sighting(key, SIGHTING, 1.0)
    for folder in ("recordings", "photos"):
        (control.cfg.folder / folder).mkdir(parents=True, exist_ok=True)
        (control.cfg.folder / folder / "take").write_text("x")


def kept(control, store):
    key = control.cfg.slug
    switches = ("keep_controls:", "tuned:", "games:", "starter:", "thinker:%s.on", "audio.")
    found = {name for name in switches if store.get(name % key if "%" in name else name + key)}
    found |= {"moves"} if store.moves(key) else set()
    found |= {"places"} if store.places(key) else set()
    found |= {"sightings"} if store.sightings(key) else set()
    return found | {path.parent.name for path in control.cfg.folder.glob("*/take")}


@pytest.mark.parametrize(
    ("before", "after"),
    [
        (robot("Sky"), robot("Sky", 2)),
        (DuckForm(name="Sky"), robot("Sky")),
        (robot("Sky"), DuckForm(name="Sky")),
    ],
    ids=["another robot", "from simulated to real", "from real to simulated"],
)
@run_async
async def test_another_robot_under_an_old_name_starts_with_nothing(config, store, before, after):
    fleet = Fleet(config, store, lambda cfg: RecordingDuck())
    key = await fleet.add(before)
    settle_in(fleet.get(key), store)
    # So that it holds them, as after a restart.
    await fleet.change(key, before.model_copy(update={"host": before.host and "10.0.0.9"}))
    peer = fleet.join("owner")
    fleet.get(key).watch()
    assert fleet.get(key).owner is (None if before.mode == "sim" else peer)

    await fleet.change(key, after)
    control = fleet.get(key)
    control.watch()
    assert not control.owner and not control.keep, "Nobody has enabled the controls of this robot yet"
    assert not kept(control, store) and not control.ending and not control.device.unverified


@run_async
async def test_a_removed_duck_leaves_nothing_behind_for_the_next_of_its_name(config, store):
    fleet = Fleet(config, store, lambda cfg: RecordingDuck())
    control = fleet.get(await fleet.add(robot("Sky")))
    settle_in(control, store)
    await fleet.remove("sky")
    assert not kept(control, store)
    # A version before this one left the photos of a removed duck on the disk.
    settle_in(control, store)
    assert await fleet.add(robot("Sky", 2)) == "sky"
    assert not kept(fleet.get("sky"), store)


@run_async
async def test_a_robot_with_another_address_stays_the_same_robot(config, store):
    fleet = Fleet(config, store, lambda cfg: RecordingDuck())
    key = await fleet.add(robot("Sky"))
    settle_in(fleet.get(key), store)
    everything = kept(fleet.get(key), store)
    peer = fleet.join("owner")
    await fleet.change(key, DuckForm(name="Cloud", mode="robot", host="10.0.0.9"))
    control = fleet.get(key)
    assert control.cfg.host == "10.0.0.9" and len(everything) == 11 and kept(control, store) == everything
    control.watch()
    assert control.owner is peer and control.ending == {"ball"} and control.device.unverified == {"sway"}


@run_async
async def test_a_trip_that_a_new_robot_ends_leaves_no_obstacle_on_its_map(config, store):
    fleet = Fleet(config, store, lambda cfg: RecordingDuck())
    key = await fleet.add(robot("Sky"))
    control = fleet.get(key)

    async def trip():
        while control.epoch == began:
            await asyncio.sleep(0.04)
        store.meet(key, 1.0, 1.0)

    began = control.epoch
    control.show = Show(None, [], began, task=asyncio.create_task(trip()))
    await fleet.change(key, robot("Sky", 2))
    await control.show.task
    assert not store.sightings(key)


@run_async
async def test_another_robot_from_the_environment_starts_with_nothing_too(hardware_config, store):
    def start(cfg):
        return Fleet(cfg, store, lambda own: RecordingDuck()).first

    settle_in(start(hardware_config), store)
    moved = start(replace(hardware_config, host="10.0.0.9"))
    assert moved.keep and len(kept(moved, store)) == 11
    code = CODE.format(2)
    other = start(replace(hardware_config, robot_id="duck-2", setup=code))
    assert not other.keep and not kept(other, store)


def test_a_friend_of_the_simulated_duck_cannot_drive_the_real_one(config, monkeypatch):
    monkeypatch.setattr(server, "Hardware", lambda own: RecordingDuck())
    with browser(config) as client:
        sign_in(client, config)
        client.post("/api/ducks", json={"name": "Sky"})
        friend, _ = join(client, config, invite(client).json()["url"])
        form = {"name": "Sky", "mode": "robot", "host": "duck-1.local", "setup": CODE.format(1)}
        with websocket(friend, config) as sock:
            assert [d["mode"] for d in packet(sock, "flock")["ducks"]] == ["sim"]
            assert client.put("/api/ducks/sky", json=form).is_success
            assert packet(sock, "flock")["ducks"] == []
        assert client.get("/api/guests").json()["friends"][0]["ducks"] == []


@run_async
async def test_the_duck_from_the_environment_keeps_its_connection(hardware_config, store):
    fleet = Fleet(hardware_config, store, lambda cfg: Simulator())
    await fleet.change("duck", DuckForm(name="Boss", color="graphite"))
    cfg = fleet.first.cfg
    assert (cfg.name, cfg.mode, cfg.host, cfg.setup) == (
        "Boss",
        "robot",
        "duck.local",
        hardware_config.setup,
    )
    assert fleet.details()["ducks"][0]["locked"]
    await fleet.add(DuckForm(name="Sky"))
    with pytest.raises(Refused, match="environment"):
        await fleet.remove("duck")


@run_async
async def test_named_ducks_act_together_and_one_refusal_holds_up_nobody(config, store):
    ctl = Controller(config, Simulator(), store)
    brain = brain_of(ctl)
    fleet = brain.fleet
    for name in ("Sage", "Sky", "Sun"):
        await fleet.add(DuckForm(name=name))
    peer = fleet.join("owner")
    workers = [asyncio.create_task(c.device.run()) for c in fleet.controls]

    async def ask(text):
        events = [e async for e in brain.turn(peer, text)]
        return "".join(e["text"] for e in events if e["type"] == "text")

    try:
        assert await ask("Sky and Sun, chirp then look left") == "Sky, Sun: Finished chirp, look left."
        assert "Say which duck" in await ask("Chirp")
        peer.selected = ["sage"]
        assert await ask("Chirp") == "Finished chirp"
        await fleet.get("sky").stop("operator")
        answer = await ask("Everyone, chirp")
        assert "Duck, Sage, Sun: Finished chirp." in answer and "Sky: Enable controls first." in answer
        began = time.monotonic()
        assert "Finished wait 1 s" in await ask("All ducks wait 1") and time.monotonic() - began < 2

        job = asyncio.create_task(ask("Sun walk forward 4"))
        async with asyncio.timeout(3):
            while not fleet.get("sun").driver:
                await asyncio.sleep(0.01)
        assert "Controls paused" in await ask("Sun, stop!")
        assert "Stopped at walk forward" in await job
        assert fleet.get("sun").paused and not fleet.get("sage").paused
        await ask("stop")
        assert all(c.paused for c in fleet.controls)
    finally:
        for worker in workers:
            worker.cancel()


def test_names_in_plain_text():
    flock = ["Sky", "Sun", "Big Sky"]
    assert names.take("Big Sky and Sun, hop", flock) == ("and hop", ["Sun", "Big Sky"], False)
    assert (
        names.resolve("sun, big sky", flock) == ["Sun", "Big Sky"] and names.resolve("ALL", flock) == flock
    )
    with pytest.raises(Refused, match="No duck named Moon"):
        names.resolve("Sun and Moon", flock)
    assert names.stop_target("Sky, please stop!", flock) == ["Sky"]
    assert names.stop_target("stop everything", flock) == []
    assert names.stop_target("stop chirping so loud", flock) is None
    assert names.stop_target("Sky don't stop", flock) is None
    assert summary([{"text": "Sent", "name": "Sky"}]) == "Sent"


def test_old_dashboard_becomes_a_flock_of_one(config):
    store = Store(config.folder)
    store.put("color", "lavender")
    path = store.db.execute("PRAGMA database_list").fetchone()["file"]
    store.close()
    db = sqlite3.connect(path)
    db.executescript(
        "DROP TABLE ducks; DROP TABLE guests; DROP TABLE moves; DROP INDEX by_duck_channel;"
        "ALTER TABLE activity DROP COLUMN duck;"
        "INSERT INTO activity (ts,actor,kind,text,channel) VALUES (1,'operator','user','Welcome','voice');"
    )
    db.close()
    store = Store(config.folder)
    fleet = Fleet(config, store, lambda cfg: Simulator())
    assert fleet.names == ["Duck"] and fleet.first.cfg.color == "lavender"
    assert store.shared()[-1]["text"] == "Welcome" and store.shared()[-1]["duck"] == ""
    fleet.first.note("operator", "drive", "Driving by hand")
    assert store.recent()[-1]["duck"] == "Duck"
    store.close()


def test_one_tab_drives_several_ducks(config):
    with browser(config) as client:
        sign_in(client, config)
        for name in ("Sage", "Sky"):
            assert client.post("/api/ducks", json={"name": name}).is_success
        with websocket(client, config) as sock:
            flock = packet(sock, "flock")["ducks"]
            assert [d["name"] for d in flock] == ["Duck", "Sage", "Sky"]
            sock.send_json({"select": ["sky"]})
            seen = packet(sock, where=lambda m: "targets" in m["ducks"]["sky"])["ducks"]
            assert "targets" not in seen["duck"], "Only the duck on the main view sends every measurement"
            send(sock, "drive", ducks=("sage", "sky"), x=1)
            ack = packet(sock, "ack")
            assert ack["message"] == "Sage, Sky: Sent." and len(ack["results"]) == 2
            moving = packet(sock, where=lambda m: m["ducks"]["sky"]["control"]["driving"])["ducks"]
            assert moving["sage"]["control"]["driving"] and not moving["duck"]["control"]["driving"]
            assert client.post("/api/control/stop", json={"ducks": ["sky"]}).is_success
            packet(sock, where=lambda m: m["ducks"]["sky"]["control"]["paused"])
            seen = packet(sock, where=lambda m: not m["ducks"]["sage"]["control"]["driving"])["ducks"]
            assert seen["sky"]["control"]["paused"] and not seen["sage"]["control"]["paused"]
            send(sock, "sound", ducks=("sage", "sky"), name="chirp")
            error = packet(sock, "error")
            assert "Sage: Sound" in error["message"] and "Sky: Enable controls first" in error["message"]
            assert client.post("/api/control/stop").json()["results"][2]["name"] == "Sky"
            packet(sock, where=lambda m: all(d["control"]["paused"] for d in m["ducks"].values()))
            for wrong in ({"to": {"sage": [1]}}, {"to": []}, {"epoch": 3}, {"to": {"sage": ["a", 1]}}):
                sock.send_json({"action": "arm", "to": {}, **wrong})
                assert packet(sock, "error")["message"] == "Invalid command"
            assert client.delete("/api/ducks/sky").is_success
            left = packet(sock, "flock", where=lambda m: len(m["ducks"]) < 3)["ducks"]
            assert [d["name"] for d in left] == ["Duck", "Sage"]
            sock.send_json({"action": "sound", "name": "chirp", "id": "x", "to": {"sky": [0, 0]}})
            assert "not on this dashboard" in packet(sock, "error")["message"]


def test_moves_over_the_api(config, hub):
    with browser(config) as client:
        sign_in(client, config)
        client.post("/api/ducks", json={"name": "Sky"})
        found = client.get("/api/moves", params={"q": "hop"}).json()["moves"]
        hop = next(m for m in found if m["author"] == "friend")
        assert hop["url"].startswith("https://huggingface.co/friend/microduck-tiny-hop/tree/")
        lesson = {"id": hop["id"], "sha": hop["sha"]}
        run = client.post("/api/moves/rehearse", json=lesson).json()
        assert run["ok"] and run["tipped"] is False
        assert client.post("/api/moves", json=lesson).status_code == 409
        learned = client.post("/api/moves", json={**lesson, "ducks": ["duck", "sky"]}).json()
        assert learned["names"] == {"duck": "tiny-hop", "sky": "tiny-hop"}
        with websocket(client, config) as sock:
            flock = packet(sock, "flock")["ducks"]
            assert "tiny-hop" in [m["name"] for m in flock[1]["moves"]]
            send(sock, "move", ducks=("duck", "sky"), name="tiny-hop")
            packet(sock, "ack")
            packet(sock, where=lambda m: m["ducks"]["sky"]["policy"] == "tiny-hop")
        for _ in range(100):
            if client.get("/api/state", params={"duck": "sky"}).json()["policy"] != "tiny-hop":
                break
            time.sleep(0.05)
        assert client.delete("/api/moves/sky/tiny-hop").is_success
        assert client.delete("/api/moves/sky/tiny-hop").status_code == 409


def invite(client, **more):
    form = {"name": "Ada", "ducks": ["sky"], "control": True, "supervised": True, "hours": 24, **more}
    return client.post("/api/guests", json=form)


def another_browser(client, config, **headers):
    other = TestClient(
        client.app,
        base_url=config.origin,
        client=("127.0.0.1", 40333),
        headers={"Origin": config.origin, **headers},
    )
    other.portal = client.portal
    return other


def join(client, config, url):
    friend = another_browser(client, config)
    code = url.split("#invite=")[1]
    return friend, friend.post("/api/auth/join", json={"code": code})


def test_a_friend_controls_only_the_ducks_they_were_given(config):
    with browser(config) as client:
        sign_in(client, config)
        client.post("/api/ducks", json={"name": "Sky"})
        url = invite(client).json()["url"]
        assert url.startswith(config.origin + "/#invite=") and url.split("=")[1] not in repr(
            client.get("/api/guests").json()
        )
        friend, joined = join(client, config, url)
        cookie = joined.headers["set-cookie"]
        for attribute in ("__Host-duck-duck-guest=", "HttpOnly", "Secure", "SameSite=strict"):
            assert attribute in cookie
        status = friend.get("/api/auth/status").json()
        assert status["authenticated"] and status["guest"]["name"] == "Ada"
        about = friend.get("/api/config").json()
        assert about["guest"]["control"] and not {"agent", "personality", "robot_id"} & about.keys()
        for method, path in (
            ("get", "ducks"),
            ("get", "guests"),
            ("get", "log"),
            ("get", "moves"),
            ("get", "state"),
            ("get", "chat/history"),
            ("get", "agents"),
            ("get", "recordings"),
            ("post", "chat"),
            ("post", "guests"),
            ("post", "ducks"),
            ("post", "moves"),
            ("put", "config"),
            ("get", "auth/credentials"),
            ("post", "auth/register/begin"),
            ("get", "phones"),
            ("post", "phones/pairing"),
            ("delete", "phones/abc"),
            ("get", "camera/stream"),
            ("delete", "moves/sky/bob"),
            ("post", "models"),
        ):
            assert getattr(friend, method)("/api/" + path).status_code in (401, 403), path
        assert friend.get("/api/camera/snapshot", params={"duck": "duck"}).status_code == 409
        with websocket(friend, config) as sock:
            assert [d["name"] for d in packet(sock, "flock")["ducks"]] == ["Sky"]
            seen = packet(sock)["ducks"]
            assert list(seen) == ["sky"] and "Wait for the owner" in seen["sky"]["control"]["blocked"]
            with websocket(client, config):
                packet(sock, where=lambda m: not m["ducks"]["sky"]["control"]["blocked"])
                send(sock, "sound", ducks=("sky",), name="chirp")
                packet(sock, "ack")
                sock.send_json({"action": "sound", "name": "chirp", "id": "2", "to": {"duck": [0, 0]}})
                assert "not on this dashboard" in packet(sock, "error")["message"]
                assert client.get("/api/guests").json()["friends"][0]["online"]
                assert friend.post("/api/control/stop").json()["results"][0]["id"] == "sky"
                assert friend.post("/api/control/stop", json={"ducks": ["duck"]}).status_code == 409
            assert any(
                r["actor"] == "Ada" and r["duck"] == "Sky" for r in client.get("/api/log").json()["rows"]
            )
            key = client.get("/api/guests").json()["friends"][0]["id"]
            assert client.delete(f"/api/guests/{key}").json()["friends"] == []
            with pytest.raises(WebSocketDisconnect) as closed:
                for _ in range(20):
                    sock.receive_json()
            assert closed.value.code == 4401
        assert friend.get("/api/config").status_code == 401
        voice = config.origin.replace("http", "ws", 1) + "/ws/voice"
        with (
            pytest.raises(WebSocketDisconnect),
            friend.websocket_connect(voice, headers={"Origin": config.origin}) as ws,
        ):
            ws.receive_json()


def test_invitations_work_once_and_run_out(config, monkeypatch):
    with browser(config) as client:
        sign_in(client, config)
        url = invite(client, ducks=["duck"], control=False, hours=1).json()["url"]
        friend, joined = join(client, config, url)
        assert joined.is_success
        other, refused = join(client, config, url)
        assert refused.status_code == 404 and other.get("/api/config").status_code == 401
        with websocket(client, config), websocket(friend, config) as sock:
            assert "watch" in packet(sock)["state"]["control"]["blocked"]
            send(sock, "sound", name="chirp")
            assert "not control it" in packet(sock, "error")["message"]
        late = invite(client, ducks=["duck"]).json()["url"]
        now = time.time()
        monkeypatch.setattr("app.guests.time", SimpleNamespace(time=lambda: now + 3700))
        assert friend.get("/api/config").status_code == 401, "One hour is over"
        monkeypatch.setattr("app.guests.time", SimpleNamespace(time=lambda: now + 25 * 3600))
        assert join(client, config, late)[1].status_code == 404, "An unopened link dies after a day"
        for wrong in ({"ducks": ["nobody"]}, {"hours": 5}, {"name": " "}):
            assert invite(client, **{"ducks": ["duck"], **wrong}).status_code == 409
        assert invite(client, ducks=[]).status_code == 422


def test_friends_survive_a_restart_and_leave_for_good(config):
    with browser(config) as client:
        sign_in(client, config)
        friend, _ = join(client, config, invite(client, ducks=["duck"]).json()["url"])
        token = friend.cookies.get("__Host-duck-duck-guest")
    with browser(config) as client:
        friend = another_browser(client, config, Cookie=f"__Host-duck-duck-guest={token}")
        assert friend.get("/api/config").json()["guest"]["name"] == "Ada"
        assert friend.post("/api/auth/logout", json={}).is_success
        assert friend.get("/api/config").status_code == 401
        sign_in(client, config)
        assert client.get("/api/guests").json()["friends"] == []


@run_async
async def test_the_owner_takes_controls_back_from_a_friend(ctl, robot):
    class Friend:
        name, control, supervised = "Ada", True, False

    friend, owner = ctl.join("guest"), ctl.join("owner")
    friend.guest = Friend()

    async def do(peer, action, **more):
        robot.last_state = time.monotonic()
        return await ctl.perform(
            peer, Command(action=action, epoch=ctl.epoch, stamp=time.monotonic(), **more)
        )

    await do(friend, "arm")
    await do(friend, "drive", x=1)
    assert ctl.live(owner)["control"]["holder"] == "Ada" and ctl.live(owner)["control"]["guest"]
    await do(owner, "arm")
    assert ctl.owner is owner and robot.sent[-1] == ("robot.move", {"vx": 0, "vy": 0, "vyaw": 0})
    with pytest.raises(Refused, match="Another controller"):
        await do(friend, "arm")
    with pytest.raises(Refused, match="Enable controls first"):
        await do(friend, "sound", name="chirp")
    await do(friend, "stop")
    assert ctl.owner is None, "Anyone who can see a duck can stop it"


def test_preview_has_no_friends_and_no_real_ducks(config):
    local = replace(config, origin="http://127.0.0.1:8098", preview=True, owner="")
    with browser(local) as client:
        assert "deployed dashboard" in invite(client, ducks=["duck"]).json()["detail"]
        answer = client.post(
            "/api/ducks",
            json={
                "name": "Sky",
                "mode": "robot",
                "host": "duck.local",
                "setup": "md1:a:" + secrets.token_hex(32),
            },
        )
        assert answer.status_code == 409 and "simulated" in answer.json()["detail"]


@run_async
async def test_bluetooth_setup_then_save_address(config, store):
    flock = Fleet(replace(config, bluetooth=True), store, lambda cfg: Simulator())
    initial = robot("Blue").model_copy(update={"host": ""})
    key = await flock.add(initial)
    assert flock.details()["bluetooth"] and not flock.get(key).cfg.host
    await flock.change(key, initial.model_copy(update={"host": "192.0.2.11", "setup": ""}))
    cfg = flock.get(key).cfg
    assert cfg.setup == initial.setup and cfg.host == "192.0.2.11"
