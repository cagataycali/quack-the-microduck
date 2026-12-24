import asyncio
import base64
import time
from dataclasses import replace

import pytest
from fastapi import HTTPException

from app import firmware as module
from app.firmware import CALLS, TAGS
from app.protocol import Gone, Refused
from tests.conftest import brain_of, run_async
from tests.test_control import arm, command
from tests.test_server import browser, packet, sign_in, websocket

ANY_PARAMS = {
    "system.setName": {"name": "Sky"},
    "system.setLooks": {"colour": "graphite", "pattern": "wave"},
    "system.logs": {"unit": "robotd.service", "lines": 50, "boot": -1},
    "telemetry.set": {"enabled": False},
    "account.login": {"force": True},
    "pad.bind": {"button": "a", "skill": "hop"},
    "pad.forget": {"mac": "AA:BB:CC:DD:EE:FF"},
    "robot.rebootMotors": {"ids": [1, 2]},
    "media.stream": {"action": "status", "encoding": "h264", "fps": 5, "quality": 70, "longest": 640},
    "robot.setSkill": {
        "name": "hop",
        "duration": 1.1,
        "gain_ratio": 1.1,
        "action_scale": 0.5,
        "chain": False,
        "unwind_s": 0.2,
        "command": [0, 0, 0],
        "unwind": [0, 0, 0],
        "entry_pose": "standing",
    },
    "robot.removeSkill": {"name": "hop"},
    "policy.search": {"query": "walk"},
    "robot.enable": {"on": True, "toggle": False},
    "robot.loadPolicy": {"slot": "walk", "reset_all": False, "disable": False},
    "policy.install": {"version": "v3"},
    "detector.check": {"detector": "person"},
    "detector.install": {"detector": "duck", "version": "v2"},
    "update.check": {"component": "daemon"},
    "update.listInstalled": {"component": "daemon"},
    "update.log": {"limit": 5},
    "update.show": {"run": 3},
    "os.apply": {"build": "20261201120000"},
    "os.set": {"auto_updates": True, "ring": "none"},
    "update.apply": {"component": "daemon", "version": "1.5.0", "dry_run": False},
    "update.rollback": {"component": "daemon"},
    "update.select": {"component": "daemon", "version": "1.2.3"},
    "net.connect": {"ssid": "Pond", "psk": "quack quack"},
    "net.forget": {"ssid": "Pond"},
    "wifi.save": {"ssid": "Pond", "psk": "quack quack"},
    "wifi.order": {"order": ["Pond", "Garden"]},
    "wifi.use": {"ssid": "Pond"},
    "wifi.forget": {"ssid": "Pond"},
    "pad.pair": {"mac": "AA:BB:CC:DD:EE:FF"},
    "robot.setMode": {"mode": "roller"},
    "robot.vetbookNote": {"text": "New left foot"},
    "vetbook.share": {"listed": True},
    "nfc.write": {"text": "walk_mode"},
    "nfc.hold": {"on": True},
    "photo.delete": {"name": "duck-1"},
    "photo.get": {"name": "duck-1", "preview": True},
}


class Radio:
    def __init__(self, answers=None):
        self.sent, self.answers, self.cfg = [], answers or {}, None

    async def call(self, method, params, timeout):
        self.sent.append((method, params))
        answer = self.answers.get(method, {"accepted": True})
        answer = answer(params) if callable(answer) else answer
        if isinstance(answer, Exception):
            raise answer
        return answer


@pytest.fixture
def care(ctl, monkeypatch):
    service = brain_of(ctl).firmware
    service.link = Radio()
    monkeypatch.setattr(service, "radio", lambda control: service.link)
    monkeypatch.setattr(module.asyncio, "sleep", lambda seconds, pause=asyncio.sleep: pause(0))
    return service


@run_async
async def test_every_call_has_one_way_to_the_robot(care, ctl, robot):
    robot.policies.update(homed=True, skills=["hop"], slots=[{"slot": "walk", "overridden": False}])
    robot.answers = {
        "robot.policies": robot.policies,
        "robot.skills": {"skills": [{"name": "hop", "overridden": True}]},
    }
    send = robot.ask

    async def respond(method, params, **kw):
        if method == "robot.removeSkill":
            robot.answers["robot.skills"] = {"skills": []}
        return await send(method, params, **kw)

    robot.ask = respond
    care.link.answers.update({key: {"outcome": "applied", "to": "1.5.0"} for key in module.UPDATES})
    care.link.answers["robot.setMode"] = lambda p: robot.policies.update(p) or {"accepted": True}
    for name, spec in CALLS.items():
        if name == "photo.get" or spec.listed:
            continue
        robot.sent.clear()
        care.link.sent.clear()
        await care.call(ctl, name, ANY_PARAMS.get(name))
        route = care.link.sent if spec.radio else robot.sent
        assert name in [method for method, _ in route], name
        assert spec.radio or not care.link.sent
    assert set(ANY_PARAMS) <= set(CALLS)
    for name, spec in CALLS.items():
        assert set(ANY_PARAMS.get(name, {})) == set(spec.takes.model_fields), name


@pytest.mark.parametrize(
    "call, params",
    [
        ("net.connect", {"ssid": "Pond", "psk": "secret", "extra": 1}),
        ("robot.setMode", {"mode": "fly"}),
        ("system.logs", {"unit": "../../etc/passwd; rm"}),
        ("photo.get", {"name": "../key"}),
        ("pad.forget", {"mac": "nope"}),
        ("robot.loadPolicy", {"slot": "walk", "path": "/etc/passwd"}),
        ("update.apply", {"component": "daemon", "from_dir": "/tmp"}),
        ("nfc.write", {"text": ""}),
    ],
)
@run_async
async def test_bad_parameters_never_leave_the_dashboard(care, ctl, robot, call, params):
    with pytest.raises(HTTPException) as refused:
        await care.call(ctl, call, params)
    assert refused.value.status_code == 422 and "secret" not in str(refused.value.detail)
    assert not robot.sent and not care.link.sent
    with pytest.raises(HTTPException):
        await care.call(ctl, "update.resetToGolden")


@run_async
async def test_power_calls_need_a_duck_that_stands_still(care, ctl, robot, store):
    peer = await arm(ctl)
    await ctl.perform(peer, command(ctl, "drive", x=1))
    with pytest.raises(Refused, match="Stop the duck first"):
        await care.call(ctl, "robot.relax")
    ctl.release(peer)
    ctl.games["ball"] = time.monotonic()
    await care.call(ctl, "robot.rest")
    assert robot.sent[-1] == ("robot.rest", {}) and ctl.ending == {"ball"} and not ctl.games
    ctl.cfg = replace(ctl.cfg, allow_motion=False)
    with pytest.raises(Refused, match="Motion is off"):
        await care.call(ctl, "robot.enable")
    await care.call(ctl, "robot.vetbook")
    notes = [row["text"] for row in store.recent()]
    assert "Rest" in notes and not any("vetbook" in text for text in notes)


@run_async
async def test_a_duck_that_stands_up_again_is_left_alone(care, ctl, robot):
    robot.policies.update(homed=True, slots=[{"slot": "walk", "overridden": False}])
    states = [{**robot.policies, "homed": False}, robot.policies]
    robot.ask, plain = None, robot.ask

    async def ask(method, params, timeout=5, shape=dict):
        if method == "robot.policies":
            assert ctl.busy and ctl.loading
            return states.pop(0)
        return await plain(method, params, timeout, shape)

    robot.ask = ask
    await care.call(ctl, "robot.loadPolicy", {"slot": "walk"})
    assert not states and not ctl.busy
    states[:] = [{**robot.policies, "change_error": "wrong shape"}]
    with pytest.raises(Refused, match="wrong shape"):
        await care.call(ctl, "robot.reloadPolicies")
    assert not ctl.busy


@run_async
async def test_calls_that_end_the_link_count_as_started(care, ctl, robot):
    robot.answers = {
        "system.reboot": Gone("Lost control channel"),
        "robot.vetbook": Gone("Lost control channel"),
    }
    assert await care.call(ctl, "system.reboot") == {"started": True}
    with pytest.raises(Refused, match="Lost"):
        await care.call(ctl, "robot.vetbook")
    care.link.answers = {
        "update.apply": Gone("gone"),
        "net.connect": {"outcome": "failed", "reason": "bad_key"},
    }
    assert await care.call(ctl, "update.apply", {"component": "daemon"}) == {"started": True}
    with pytest.raises(Refused, match="password is wrong"):
        await care.call(ctl, "net.connect", {"ssid": "Pond", "psk": "nope nope"})


@run_async
async def test_a_public_policy_goes_into_a_slot(care, ctl, robot, store):
    robot.policies |= {
        "homed": True,
        "slots": [{"slot": "walk", "path": "/data/policies/x.onnx", "origin": "community"}],
    }
    found = (await care.library.search(slot="walk"))[0]
    robot.answers = {
        "policy.fetch": {"commit": found.sha, "path": "/data/policies/x.onnx"},
        "robot.policies": robot.policies,
    }
    said = await care.use_policy(ctl, module.SlotPolicy(slot="walk", id=found.id, sha=found.sha))
    assert "now uses" in said["text"]
    assert ("robot.loadPolicy", {"slot": "walk", "path": "/data/policies/x.onnx"}) in robot.sent
    robot.policies["slots"][0]["error"] = "walk needs 14 outputs"
    with pytest.raises(Refused, match="kept its old policy"):
        await care.use_policy(ctl, module.SlotPolicy(slot="walk", id=found.id, sha=found.sha))


@run_async
async def test_photos_arrive_in_pieces_and_stay_here(care, ctl):
    picture = b"\xff\xd8" + bytes(range(256)) * 200

    def piece(params):
        part = picture[params["offset"] : params["offset"] + params["len"]]
        return {
            "name": params["name"],
            "total": len(picture),
            "offset": params["offset"],
            "data": base64.b64encode(part).decode(),
        }

    care.link.answers = {"photo.get": piece}
    assert await care.call(ctl, "photo.get", {"name": "duck-1"}) == {"name": "duck-1", "preview": False}
    assert (care.folder(ctl) / "duck-1.jpg").read_bytes() == picture and len(care.link.sent) == 4
    await care.call(ctl, "photo.get", {"name": "duck-1"})
    assert len(care.link.sent) == 4
    care.link.answers = {"photo.get": {"total": 5, "data": base64.b64encode(b"<html").decode()}}
    with pytest.raises(Refused, match="not a photo"):
        await care.call(ctl, "photo.get", {"name": "duck-2"})
    care.drop_photo(ctl, "duck-1")
    assert not list(care.folder(ctl).iterdir())


@run_async
async def test_slow_answers_become_jobs(care, monkeypatch):
    monkeypatch.setattr(module, "WAIT", 0.01)
    done = asyncio.Event()

    async def slow():
        await done.wait()
        return {"installed": "v3"}

    key = (await care.run(slow()))["job"]
    assert await care.wait(key) == {"job": key}
    done.set()
    assert await care.wait(key) == {"result": {"installed": "v3"}}
    with pytest.raises(HTTPException):
        await care.wait(key)


@run_async
async def test_agents_read_reports_without_private_things(care, ctl, robot):
    robot.answers = {"robot.vetbook": {"life": {"distance_m": 12}}}
    assert "distance_m" in await care.report(ctl, "lifetime")
    for topic in ("network", "account", "logs"):
        with pytest.raises(Refused, match="Choose one"):
            await care.report(ctl, topic)


def test_only_the_owner_reaches_the_care_page(config):
    with browser(config) as client:
        for method, path in (
            ("get", ""),
            ("post", ""),
            ("post", "/slot"),
            ("post", "/get-up"),
            ("get", "/jobs/x"),
            ("get", "/photos/x"),
        ):
            assert getattr(client, method)("/api/firmware/duck" + path).status_code == 401
        sign_in(client, config)
        about = client.get("/api/firmware/duck").json()
        assert about["sim"] and not about["radio"] and about["tags"] == TAGS
        life = client.post("/api/firmware/duck", json={"call": "robot.vetbook"}).json()["result"]["life"]
        assert life["boots"] == 1
        refused = client.post("/api/firmware/duck", json={"call": "net.status"})
        assert refused.status_code == 409 and "real duck" in refused.json()["detail"]
        assert client.post("/api/firmware/duck", json={"call": "robot.move"}).status_code == 404
        up = client.post("/api/firmware/duck/get-up", json={}).json()["result"]
        assert up == {"accepted": True, "reason": "Duck is already up"}
        invited = client.post(
            "/api/guests",
            json={"name": "Ada", "ducks": ["duck"], "control": True, "supervised": False, "hours": 24},
        ).json()["url"]
        code = invited.rsplit("#", 1)[-1].rsplit("=", 1)[-1]
        client.cookies.clear()
        assert client.post("/api/auth/join", json={"code": code}).is_success
        assert client.get("/api/firmware/duck").status_code == 403
        assert client.post("/api/firmware/duck", json={"call": "robot.relax"}).status_code == 403
        assert client.post("/api/firmware/duck/get-up", json={}).status_code == 403


def test_views_only_travel_while_somebody_looks(config):
    with browser(config) as client:
        sign_in(client, config)
        with websocket(client, config) as sock:
            assert "map" not in packet(sock)["state"]
            sock.send_json({"select": ["duck"]})
            sock.send_json({"watch": ["map"]})
            grid = packet(sock, "grid")
            assert grid["duck"] == "duck" and len(grid["grid"]["cells"]) == grid["grid"]["width"] ** 2
            assert packet(sock, where=lambda m: m["state"].get("map"))["state"]["map"]["seen"]["pose"]
            sock.send_json({"watch": ["depth"]})
            seen = packet(sock, where=lambda m: (m["state"].get("depth") or {}).get("seen"))["state"]
            assert len(seen["depth"]["seen"]["mm"]) == 64
            sock.send_json({"watch": ["everything"]})
            assert packet(sock, "error")["message"] == "Invalid command"


@run_async
async def test_management_only_recovery(care, ctl, robot):
    robot.last_state = 0
    care.link.answers["net.status"] = {"state": "disconnected"}
    assert (await care.call(ctl, "net.status"))["state"] == "disconnected"
    assert not robot.sent


@pytest.mark.parametrize(
    ("outcome", "expected"), [("rolled_back", "1.3.1"), ("stuck", "stuck"), ("unexpected", "Unconfirmed")]
)
@run_async
async def test_update_failed(care, ctl, outcome, expected):
    care.link.answers["update.apply"] = {
        "outcome": outcome,
        "version": "1.4.0",
        "reverted_to": "1.3.1",
        "reason": "bad",
    }
    with pytest.raises(Refused, match=expected):
        await care.call(ctl, "update.apply", {"component": "daemon", "version": "1.4.0"})
    assert care.link.sent[-1][1]["target"] == {"exact": "1.4.0"}


@run_async
async def test_pairing_choices(care, ctl):
    result = {"outcome": "failed", "reason": "ambiguous", "candidates": [{"name": "A"}, {"name": "B"}]}
    care.link.answers["pad.pair"] = result
    assert await care.call(ctl, "pad.pair") == result


@run_async
async def test_stream_and_local_report(care, ctl, robot):
    import json
    from dataclasses import replace

    from app import support
    from tests.robot_answers import answer

    with pytest.raises(HTTPException):
        await care.call(ctl, "media.stream", {"url": "wss://arbitrary.test"})
    with pytest.raises(Refused, match="trusted"):
        await care.call(ctl, "media.stream", {"action": "start"})
    ctl.cfg = replace(ctl.cfg, receiver="wss://owned.example/video")
    robot.answers["media.stream"] = {"streaming": True, "url": ctl.cfg.receiver}
    assert await care.call(ctl, "media.stream", {"action": "start"}) == {"streaming": True}
    assert robot.sent[-1][1]["url"] == ctl.cfg.receiver
    await care.call(ctl, "media.stream", {"action": "stop"})
    assert robot.sent[-1][1] == {"url": None}
    robot.answers = {m: answer(m) for m in support.FIELDS.values()}
    robot.answers.update(
        {"system.logs": {"lines": ["bearer abc", "10.0.0.1", "ok"]}, "robot.health": Refused("failed")}
    )
    report = await support.build(care, ctl)
    assert report["robot"]["account"] == {"signed_in": True}
    assert report["errors"]["robot.health"] == "Unavailable"
    assert "robotd.service" in report["logs_previous_boot"]
    for part in ("duckowner", "78:86:2E", "Pond", "10.0.0.1", "abc"):
        assert part not in json.dumps(report)


@run_async
async def test_mode_requires_confirmation(care, ctl, robot):
    for state in ({"mode": "roller"}, {"mode": "walk", "homed": True}):
        robot.answers = {"robot.policies": state}
        with pytest.raises(Refused, match="confirm"):
            await care.call(ctl, "robot.setMode", {"mode": "roller"})


@run_async
async def test_policy_slot_validation(care, ctl, robot):
    with pytest.raises(HTTPException):
        await care.call(ctl, "robot.loadPolicy", {"slot": "walk", "disable": True})
    gait = (await care.library.search(slot="walk"))[0]
    assert not gait.fits("stand", "walk") and not gait.fits("walk", "roller")
    assert not (await care.library.search("hop"))[0].fits("walk", "walk")


@run_async
async def test_failed_skill_refresh_is_not_confirmed(care, ctl, robot):
    robot.answers = {
        "robot.policies": {"homed": True, "skills": ["hop"]},
        "robot.skills": {"skills": [{"name": "hop", "duration": 2, "error": "Incompatible"}]},
    }
    with pytest.raises(Refused, match="Incompatible"):
        await care.call(ctl, "robot.setSkill", {"name": "hop", "duration": 1})
    assert not robot.moves()["hop"].trusted
    assert robot.moves()["hop"].seconds != 2
