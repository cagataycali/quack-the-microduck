import json
import secrets
import time
from dataclasses import replace
from urllib.parse import parse_qs, urlsplit

import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from app import phones
from app.auth import Gate
from app.server import create_app


def browser(config, device=None):
    return TestClient(
        create_app(config, device),
        base_url=config.origin,
        client=("127.0.0.1", 40222),
        headers={"Origin": config.origin},
    )


def sign_in(client, cfg):
    response = client.post("/api/auth/token", json={"token": cfg.owner})
    assert response.status_code == 200
    return response.headers["set-cookie"]


def websocket(client, cfg, origin=None):
    return client.websocket_connect(
        cfg.origin.replace("http", "ws", 1) + "/ws", headers={"Origin": origin or cfg.origin}
    )


def packet(sock, kind="state", where=lambda msg: True, duck="duck"):
    # By time and not by number: packets that queued up while the test did something else do not count.
    until = time.monotonic() + 10
    while time.monotonic() < until:
        msg = sock.receive_json()
        if msg["type"] == "state":
            msg["state"] = msg["ducks"].get(duck)
        if msg["type"] == kind and where(msg):
            return msg
    pytest.fail(f"No socket packet of type {kind}")


def send(sock, action, key="1", ducks=("duck",), **values):
    """Act on the newest state, as a browser does. An older one has queued up, and its stamp may have expired."""

    def new(msg):
        return all(time.monotonic() - msg["ducks"][duck]["control"]["stamp"] < 0.2 for duck in ducks)

    seen = packet(sock, where=new)["ducks"]
    sock.send_json(
        {
            "action": action,
            "id": key,
            **values,
            "to": {
                duck: [seen[duck]["control"]["epoch"], seen[duck]["control"]["stamp"]] for duck in ducks
            },
        }
    )


@pytest.mark.parametrize(
    "path",
    [
        "config",
        "telemetry",
        "state",
        "log",
        "chat/history",
        "camera/snapshot",
        "camera/stream",
        "auth/credentials",
        "emotions/curious/audio",
        "sounds/greet/0",
        "ducks",
        "guests",
        "moves",
        "phones",
    ],
)
def test_sensitive_endpoints_require_a_session(config, path):
    with browser(config) as client:
        res = client.get("/api/" + path)
        assert res.status_code == 401 and res.headers["cache-control"] == "no-store"


def test_owner_login_and_host_origin_checks(config):
    with browser(config) as client:
        assert client.get("/api/health").json() == {"ok": True}
        assert client.get("/api/auth/status").json()["authenticated"] is False
        for path in ("auth/register/begin", "chat", "control/stop"):
            assert client.post("/api/" + path, json={}).status_code == 401
        assert client.post("/api/auth/token", json={"token": "wrong"}).status_code == 401
        cookie = sign_in(client, config)
        for attribute in ("__Host-duck-duck=", "HttpOnly", "Secure", "SameSite=strict", "Path=/"):
            assert attribute in cookie
        assert "Domain=" not in cookie
        foreign = "other.example.com"
        for headers in [{"host": foreign}, {"origin": "https://" + foreign}, {"origin": "null"}]:
            assert client.get("/api/config", headers=headers).status_code == 403
        assert client.put("/api/config", content=b"x" * 65537).status_code == 413
        assert client.get("/api/auth/status").json()["authenticated"] is True
        settings = client.get("/api/config")
        assert "frame-ancestors 'none'" in settings.headers["content-security-policy"]
        assert config.owner not in settings.text and "setup" not in settings.text
        assert settings.json()["mode"] == "sim"
        assert client.post("/api/auth/logout").is_success
        assert client.get("/api/state").status_code == 401

        assert client.get("/api/config", headers={"cookie": cookie.split(";")[0]}).status_code == 401


def test_unauthenticated_and_foreign_websockets_cannot_join(config):
    with browser(config) as client:
        with pytest.raises(WebSocketDisconnect) as closed, websocket(client, config):
            pass
        assert closed.value.code == 4401
        sign_in(client, config)
        with pytest.raises(WebSocketDisconnect), websocket(client, config, "https://other.example.com"):
            pass
        assert not client.app.state.fleet.tabs


def test_passkey_challenges_are_one_time_and_session_bound(config):
    with browser(config) as client:
        assert client.post("/api/auth/login/begin", json={}).status_code == 409
        sign_in(client, config)
        result = client.post("/api/auth/register/begin", json={}).json()
        assert result["options"]["rp"]["id"] == config.rp
        assert result["options"]["authenticatorSelection"]["userVerification"] == "required"
        assert result["ticket"] != result["options"]["challenge"]
        bad = {"ticket": result["ticket"], "credential": {}}
        sign_in(client, config)
        resp = client.post("/api/auth/register/finish", json=bad)
        assert resp.status_code == 400
        assert "expired" in client.post("/api/auth/register/finish", json=bad).json()["detail"]
        assert client.get("/api/auth/credentials").json() == []


def test_attempt_budget_is_bounded(config):
    with browser(config) as client:
        for _ in range(60):
            res = client.post("/api/auth/token", json={"token": "invalid"})
            assert res.status_code == 401
        assert client.post("/api/auth/token", json={"token": "invalid"}).status_code == 429


def test_service_auth_and_cookie_csrf(config):
    with TestClient(create_app(config), base_url=config.origin) as client:
        assert client.post("/api/auth/token", json={"token": config.owner}).status_code == 403
        auth = {"Authorization": "Bearer " + config.owner}
        assert client.get("/api/telemetry", headers=auth).json()["online"]
        assert client.post("/api/control/stop", headers=auth, json={}).status_code == 200
        assert client.get("/api/telemetry", headers={"Authorization": "Bearer wrong"}).status_code == 401


def pair(client, cfg, name="Test phone"):
    """Show a pairing code as the signed-in owner, and return what the phone reads from the QR code."""
    response = client.post("/api/phones/pairing", json={"name": name}, headers={"Origin": cfg.origin})
    assert response.status_code == 200, response.text
    link = urlsplit(response.json()["link"])
    assert (link.scheme, link.netloc) == ("quack", "pair")
    query = parse_qs(link.query)
    assert query["url"] == [cfg.origin]
    return query["code"][0]


def test_a_paired_phone_acts_for_the_owner_until_it_is_removed(config):
    with TestClient(create_app(config), base_url=config.origin, client=("127.0.0.1", 40222)) as client:
        owner = {"Origin": config.origin}
        assert client.post("/api/phones/pairing", json={"name": "x"}, headers=owner).status_code == 401
        assert client.post("/api/auth/token", json={"token": config.owner}, headers=owner).is_success
        code = pair(client, config)
        cookies = dict(client.cookies)
        client.cookies.clear()

        assert client.post("/api/phones/claim", json={"code": "wrong"}).status_code == 404
        claimed = client.post("/api/phones/claim", json={"code": code}).json()
        assert claimed["name"] == "Test phone" and claimed["url"] == config.origin
        assert client.post("/api/phones/claim", json={"code": code}).status_code == 404, (
            "codes are single use"
        )
        phone = {"Authorization": "Bearer " + claimed["token"]}

        assert client.get("/api/auth/status", headers=phone).json()["authenticated"]
        assert client.get("/api/telemetry", headers=phone).json()["online"]
        assert client.post("/api/control/stop", headers=phone, json={}).status_code == 200, (
            "a key in the header needs no Origin, like the owner token"
        )
        for method, path in [
            ("GET", "/api/phones"),
            ("POST", "/api/phones/pairing"),
            ("DELETE", "/api/phones/" + claimed["id"]),
            ("GET", "/api/auth/credentials"),
            ("POST", "/api/auth/register/begin"),
        ]:
            assert client.request(method, path, headers=phone, json={"name": "x"}).status_code == 403, path

        url = config.origin.replace("http", "ws", 1) + "/ws"
        with client.websocket_connect(url, headers=phone) as sock:
            assert packet(sock)["state"]["online"]
        with pytest.raises(WebSocketDisconnect), client.websocket_connect(url) as sock:
            sock.receive_json()

        client.cookies.update(cookies)
        listed = client.get("/api/phones").json()
        assert [(p["id"], p["name"]) for p in listed] == [(claimed["id"], "Test phone")]
        assert set(listed[0]) == {"id", "name", "created", "seen"}, "the key never leaves the server"
        assert client.delete("/api/phones/" + claimed["id"], headers=owner).json()["ok"]
        assert client.delete("/api/phones/" + claimed["id"], headers=owner).status_code == 404
        client.cookies.clear()
        assert client.get("/api/telemetry", headers=phone).status_code == 401
        with pytest.raises(WebSocketDisconnect), client.websocket_connect(url, headers=phone) as sock:
            sock.receive_json()
        client.cookies.update(cookies)
        texts = [row["text"] for row in client.get("/api/log").json()["rows"]]
        assert "Paired a phone: Test phone" in texts and "Removed a phone" in texts


def test_phone_keys_are_kept_hashed_and_codes_run_out(config, monkeypatch):
    with browser(config) as client:
        sign_in(client, config)
        code = pair(client, config)
        token = client.post("/api/phones/claim", json={"code": code}).json()["token"]
        monkeypatch.setattr(phones, "PAIRING_SECONDS", -1)
        late = pair(client, config)
        assert client.post("/api/phones/claim", json={"code": late}).status_code == 404
    stored = b"".join(path.read_bytes() for path in config.folder.glob("memory.db*"))
    assert token.encode() not in stored and phones.digest(token).encode() in stored
    with TestClient(create_app(config), base_url=config.origin) as client:
        assert client.get("/api/telemetry", headers={"Authorization": "Bearer " + token}).is_success, (
            "a paired phone stays paired across restarts"
        )


def test_an_update_signs_nobody_out(config, monkeypatch):
    with browser(config) as client:
        sign_in(client, config)
        cookies = dict(client.cookies)

    def after(cfg=config, **changes):
        """What the same browser is told by the next version of the dashboard."""
        with browser(replace(cfg, **changes)) as later:
            later.cookies.update(cookies)
            return later.get("/api/auth/status").json()["authenticated"]

    assert after() and after(), "However often it starts"
    stored = b"".join(path.read_bytes() for path in config.folder.glob("memory.db*"))
    assert not any(value.encode() in stored for value in cookies.values()), (
        "A copy of the database opens nothing"
    )
    assert not after(owner=secrets.token_urlsafe(40)), "A new owner token signs everybody out"
    now = time.time()
    monkeypatch.setattr("app.store.time.time", lambda: now + Gate.max_age + 1)
    assert not after(), "A session ends after its time"
    monkeypatch.undo()
    with browser(config) as client:
        client.cookies.update(cookies)
        assert client.post("/api/auth/logout", json={}).is_success
    assert not after(), "Locked stays locked"


def test_only_a_link_from_its_own_terminal_opens_a_dashboard_on_this_computer(config):
    local = replace(config, origin="http://127.0.0.1:8098")
    with browser(local) as client:
        assert client.post("/api/auth/start", json={"code": "x"}).status_code == 401, (
            "Nobody asked for a link"
        )
        page, _, code = client.app.state.sign_in().partition("/#start=")
        assert page == local.origin and client.app.state.sign_in().endswith(code), "Each start has one link"
        assert client.post("/api/auth/start", json={"code": code + "x"}).status_code == 401
        assert client.get("/api/config").status_code == 401
        assert client.post("/api/auth/start", json={"code": code}).is_success
        assert client.get("/api/config").is_success
    with browser(local) as client:
        assert client.post("/api/auth/start", json={"code": code}).status_code == 401, (
            "The next start has another"
        )
    beside = replace(local, origin="http://127.0.0.1:8099", folder=config.folder / "beside")
    assert Gate(local, None).cookie != Gate(beside, None).cookie, (
        "Two on one computer keep their own sign-in"
    )
    with browser(config) as client, pytest.raises(AssertionError):
        client.app.state.sign_in()


def test_four_independent_databases_and_credentials(config, tmp_path):
    saved = []
    for i, name in enumerate(["duck", "sage", "sky", "sun"]):
        item = replace(
            config,
            slug=name,
            name=name.capitalize(),
            folder=tmp_path / name,
            origin=f"https://{name}.example.com",
            owner=config.owner + str(i),
        )
        with browser(item) as client:
            other = {"authorization": "Bearer " + config.owner}
            assert client.get("/api/config", headers=other).status_code == 401
            sign_in(client, item)
            assert client.get("/api/log").json()["rows"] == []
            data = {"personality": name, "agent_gestures": False, "agent_moves": True}
            assert client.put("/api/config", json=data).is_success
            assert client.put("/api/config", json={**data, "mode": "robot"}).status_code == 422
        saved.append(item)
    for item in saved:
        with browser(item) as client:
            sign_in(client, item)
            cfg = client.get("/api/config").json()
            assert cfg["personality"] == cfg["id"] == item.slug
            assert [r["kind"] for r in client.get("/api/log").json()["rows"]] == ["settings", "control"]


def test_a_setting_that_is_left_out_stays_as_it_is(config):
    with browser(config) as client:
        sign_in(client, config)

        def switches(**sent):
            answer = client.put("/api/config", json={"personality": "", "agent_gestures": True, **sent})
            return [answer.json()[key] for key in ("agent_moves", "agent_camera")]

        assert switches() == [True, False]
        # What every released app sends.
        assert switches(agent_moves=False, agent_camera=True) == [False, True]
        assert switches() == [False, True]
        assert switches(agent_moves=True) == [True, True]


def test_real_ws_command_ack_expiry_stop_resume_and_cleanup(config):
    with browser(config) as client:
        sign_in(client, config)
        with websocket(client, config) as sock:
            state = packet(sock)["state"]
            assert len(state["joints"]) == 15
            assert state["control"]["armed"]
            sock.send_text('{"action":"head","yaw":"far"}')
            assert packet(sock, "error")["message"] == "Invalid command"
            send(sock, "drive", x=1)
            assert packet(sock, "ack")["message"] == "Sent"
            assert packet(sock, where=lambda m: m["state"]["control"]["driving"])
            assert packet(sock, where=lambda m: not m["state"]["control"]["driving"])
            assert client.post("/api/control/stop", json={}).is_success
            packet(sock, where=lambda m: m["state"]["control"]["epoch"] == 1)
            assert client.post("/api/control/stop", json={"release": True}).is_success
            packet(sock, where=lambda m: m["state"]["control"]["paused"])
            send(sock, "drive", x=1)
            assert "Motion is switched off" in packet(sock, "error")["message"]
            send(sock, "arm")
            assert packet(sock, "ack")["message"] == "Motion is on"
            send(sock, "drive", y=-1)
            assert "press again" in packet(sock, "error")["message"], (
                "Whoever holds a button has to let go first"
            )
            send(sock, "release")
            packet(sock, "ack")
            send(sock, "drive", y=-1)
            packet(sock, "ack")
        assert not client.app.state.fleet.first.driver
        assert not client.app.state.fleet.tabs


def test_a_combo_that_is_too_long_is_refused_and_the_page_goes_on(hardware_config, robot):
    # Its web page and its apps set no limit to a combo, so a person can build one of this size.
    steps = ["walk forward 2"] * 300
    with browser(hardware_config, robot) as client:
        sign_in(client, hardware_config)
        control = client.app.state.fleet.first
        with websocket(client, hardware_config) as sock:
            send(sock, "arm")
            packet(sock, "ack")
            send(sock, "combo", key="long", steps=steps)
            refused = packet(sock, "error")
            assert refused["id"] == "long" and "too long" in refused["message"]
            assert packet(sock)["state"]["control"]["armed"] and not control.show
            send(sock, "sound", name="chirp")
            assert "accepted" in packet(sock, "ack")["message"], "The connection goes on"
            # A Stop is never too long.
            send(sock, "stop", steps=steps)
            assert "stopped" in packet(sock, "ack")["message"]
            # Nobody makes a combo again and again within seconds.
            with pytest.raises(WebSocketDisconnect) as closed:
                for _ in range(6):
                    send(sock, "combo", steps=steps)
                    packet(sock, "error")
            assert closed.value.code == 1009
        for text in (json.dumps({"action": "combo", "steps": steps * 20}), "[" * 5000):
            with websocket(client, hardware_config) as sock, pytest.raises(WebSocketDisconnect) as closed:
                for _ in range(6):
                    sock.send_text(text)
                    packet(sock, "error")
            assert closed.value.code == 1009, "Too much of anything else ends it as before"


def test_socket_session_expiration_removes_control(hardware_config, robot):
    with browser(hardware_config, robot) as client:
        sign_in(client, hardware_config)
        with websocket(client, hardware_config) as sock:
            send(sock, "arm")
            packet(sock, "ack")
            send(sock, "drive", x=1)
            packet(sock, "ack")
            client.post("/api/auth/logout", json={})
            with pytest.raises(WebSocketDisconnect) as closed:
                for _ in range(15):
                    sock.receive_json()
            assert closed.value.code == 4401
        assert robot.sent[-1] == ("robot.move", {"vx": 0, "vy": 0, "vyaw": 0})
        assert not client.app.state.fleet.first.driver


def test_frames_and_audio_do_not_invent_camera_data(config):
    with browser(config) as client:
        sign_in(client, config)
        for path in ("snapshot", "stream"):
            assert client.get("/api/camera/" + path).status_code == 503
        assert client.get("/api/emotions/unknown/audio").status_code == 404
        wav = client.get("/api/emotions/curious/audio")
        assert wav.content.startswith(b"RIFF")
        assert wav.headers["content-type"] == "audio/wav"
        device = client.app.state.fleet.first.device
        device.frame, device.frame_time = b"fresh", time.monotonic()
        snapshot = client.get("/api/camera/snapshot")
        assert snapshot.content == b"fresh" and snapshot.headers["content-type"] == "image/jpeg"
        device.frame_time -= 5
        assert client.get("/api/camera/snapshot").status_code == 503


def test_accepted_voice_cues_are_scoped_to_simulated_ducks(config, hardware_config, robot):
    with browser(config) as client:
        sign_in(client, config)
        with websocket(client, config) as sock:
            send(sock, "sound", name="greet")
            packet(sock, "ack")
            number, url = packet(sock)["state"]["cue"]
            assert url in ("/api/sounds/greet/0", "/api/sounds/greet/1")
            assert client.get(url).content.startswith(b"RIFF")
            assert client.get("/api/sounds/greet/-1").status_code == 404
            assert client.get("/api/sounds/anything/1").status_code == 404
            send(sock, "express", name="curious")
            packet(sock, "ack")
            assert packet(sock)["state"]["cue"] == [number + 1, "/api/emotions/curious/audio"]
            send(sock, "sound", name="coo")
            packet(sock, "error")
            assert packet(sock)["state"]["cue"][0] == number + 1
            with websocket(client, config) as other:
                assert packet(other)["state"]["cue"] is None, "Only the tab that asked plays the sound"
    with browser(hardware_config, robot) as client:
        sign_in(client, hardware_config)
        with websocket(client, hardware_config) as sock:
            send(sock, "arm")
            packet(sock, "ack")
            send(sock, "sound", name="chirp")
            packet(sock, "ack")
            assert packet(sock)["state"]["cue"] is None, "A real duck makes its own sound"


def test_physical_identity_only_reaches_authenticated_settings(hardware_config, robot):
    cfg = hardware_config
    with browser(cfg, robot) as client:
        assert cfg.robot_id not in client.get("/api/auth/status").text
        assert client.get("/api/config").status_code == 401
        sign_in(client, cfg)
        config = client.get("/api/config")
        assert config.json()["robot_id"] == cfg.robot_id
        assert all(secret not in config.text for secret in (cfg.host, cfg.setup, cfg.owner))


def test_streaming_chat_and_private_tool_results(config):
    with browser(config) as client:
        sign_in(client, config)
        with websocket(client, config) as sock:
            peer = packet(sock)["peer"]
            response = client.post("/api/chat/stream", json={"message": "Battery?", "peer": peer})
            assert response.status_code == 200 and "ndjson" in response.headers["content-type"]
            events = [json.loads(line) for line in response.text.splitlines()]
            assert events[0]["type"] == "tool_start"
            (result,) = [e for e in events if e["type"] == "tool"]
            assert result["ok"] and result["id"] == events[0]["id"] and events[-1]["type"] == "done"
            assert "86%" in "".join(e["text"] for e in events if e["type"] == "text")
            # What nobody took goes back to whoever wrote it.
            refused = client.post(
                "/api/chat/stream", json={"message": "Camera", "picture": True, "peer": peer}
            )
            assert (
                json.loads(refused.text.splitlines()[-1]).items()
                >= {"type": "error", "unsent": True}.items()
            )
            assert client.post("/api/chat", json={"message": " ", "peer": peer}).status_code == 400
            assert client.post("/api/chat", json={"message": "Camera", "picture": True}).status_code == 409
            result = client.post("/api/chat", json={"message": "Look right", "peer": peer}).json()
            assert result["tools"][0]["ok"] and result["tools"][0]["name"] == "perform"
            sign_in(client, config)
            assert client.post("/api/chat", json={"message": "look left", "peer": peer}).status_code == 409
        assert [r["kind"] for r in client.get("/api/chat/history").json()["rows"]] == ["user", "reply"] * 2
        entries = client.get("/api/log").json()["rows"]
        assert len([r for r in entries if r["kind"] == "tool"]) == 2


def test_body_limits_cover_unknown_lengths_and_validation_does_not_echo_secrets(config):
    with browser(config) as client:
        bad = client.post("/api/auth/token", json={"token": config.owner, "unknown": "ignored?"})
        assert bad.status_code == 422 and config.owner not in bad.text
        sign_in(client, config)
        data = (b" " * 16384 for _ in range(5))
        result = client.put("/api/config", content=data, headers={"content-type": "application/json"})
        assert result.status_code == 413
        with websocket(client, config) as ws:
            ws.send_bytes(b"raw")
            with pytest.raises(WebSocketDisconnect) as closed:
                for _ in range(10):
                    ws.receive_json()
            assert closed.value.code == 1003


def test_home_screen_name_and_cache_validation(config):
    with browser(config) as client:
        manifest = client.get("/manifest.webmanifest").json()
        assert manifest["short_name"] == config.name and manifest["scope"] == "/"
        for icon in manifest["icons"]:
            assert client.get(icon["src"]).content.startswith(b"\x89PNG")
        model = client.get("/duck.bin")
        assert model.content.startswith(b"MDK1")
        response = client.get("/duck.bin", headers={"if-none-match": model.headers["etag"]})
        assert response.status_code == 304 and not response.content
