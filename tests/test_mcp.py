import asyncio
import contextlib
import logging
import socket
import time

import httpx2
import pytest
import uvicorn
from mcp import MCPError
from mcp.client.client import Client
from mcp.client.streamable_http import streamable_http_client
from starlette.websockets import WebSocketDisconnect

from app import keys, mcp_server
from app.agent import READ_ONLY, make_tools
from app.config import Config
from app.control import OFF, Command
from app.dataset import timeline
from app.episodes import connect
from app.fleet import DuckForm
from app.server import create_app
from app.store import Store
from tests.conftest import run_async_live
from tests.test_server import browser, pair, sign_in

# The newest protocol version, which the client finds out by asking, and the older ones with a session.
MODES = ("auto", "legacy")


@contextlib.asynccontextmanager
async def dashboard(cfg=None, device=None, folder=None):
    """A dashboard on a port of its own, because what counts here is how streams begin, flow and break."""
    with socket.create_server(("127.0.0.1", 0)) as sock:
        port = sock.getsockname()[1]
        cfg = cfg or Config("duck", "Duck", f"http://127.0.0.1:{port}", folder / "duck", preview=True)
        app = create_app(cfg, device)
        server = uvicorn.Server(
            uvicorn.Config(app, access_log=False, log_level="debug", timeout_graceful_shutdown=1)
        )
        server.install_signal_handlers = lambda: None
        running = asyncio.create_task(server.serve(sockets=[sock]))
        while not server.started:
            await asyncio.sleep(0.01)
        try:
            yield Dashboard(cfg, app, f"http://127.0.0.1:{port}/mcp")
        finally:
            server.should_exit = True
            await running


class Dashboard:
    def __init__(self, cfg, app, url):
        self.cfg, self.url, self.fleet, self.gate = cfg, url, app.state.fleet, app.state.gate
        self.duck, self.store = self.fleet.first, self.fleet.store

    def key(self, access="act", name="Test app"):
        """Make a key as the owner's page does. Returns its ID and the key."""
        token = keys.PREFIX + f"{name}-{access}".replace(" ", "-").ljust(43, "x")
        self.store.add_api_key(token[-9:] + name, name, keys.digest(token), access)
        return token[-9:] + name, token

    async def remove(self, key):
        self.store.remove_api_key(key)
        await self.gate.keys.cut(key)

    def http(self, token=None, **headers):
        headers = {"Host": self.cfg.authority, **headers}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        return httpx2.AsyncClient(headers=headers, timeout=30)

    @contextlib.asynccontextmanager
    async def app(self, token=None, mode="auto"):
        async with self.http(token) as http:
            async with Client(streamable_http_client(self.url, http_client=http), mode=mode) as client:
                yield client

    def spot(self):
        return self.duck.device.state["sim_pose"][:2]

    async def until(self, true, seconds=5):
        end = time.monotonic() + seconds
        while not true():
            assert time.monotonic() < end, "It never happened"
            await asyncio.sleep(0.02)


def text(result):
    return "\n".join(part.text for part in result.content if part.type == "text")


def rows(store, channel="mcp"):
    return [r["text"] for r in store.recent(500) if r["channel"] == channel]


def modern(method, params=None, **headers):
    """The parts of a bare request of the newest protocol version."""
    meta = {
        "io.modelcontextprotocol/protocolVersion": "2026-07-28",
        "io.modelcontextprotocol/clientInfo": {"name": "test", "version": "1"},
        "io.modelcontextprotocol/clientCapabilities": {},
    }
    return {
        "json": {"jsonrpc": "2.0", "id": 1, "method": method, "params": {**(params or {}), "_meta": meta}},
        "headers": {
            "MCP-Protocol-Version": "2026-07-28",
            "Mcp-Method": method,
            "Accept": "application/json, text/event-stream",
            **({"Mcp-Name": params["name"]} if params else {}),
            **headers,
        },
    }


async def session(http, url, version="2025-11-25"):
    """Open a session of an older protocol version by hand. Returns the headers that go with it."""
    head = {"Accept": "application/json, text/event-stream"}
    hello = {"protocolVersion": version, "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}}
    body = {"jsonrpc": "2.0", "id": 0, "method": "initialize", "params": hello}
    opened = await http.post(url, json=body, headers=head)
    head |= {"Mcp-Session-Id": opened.headers["mcp-session-id"], "MCP-Protocol-Version": version}
    await http.post(url, json={"jsonrpc": "2.0", "method": "notifications/initialized"}, headers=head)
    return head


@pytest.mark.parametrize("mode", MODES)
@run_async_live
async def test_an_app_gets_the_tools_of_the_chat_with_the_same_words(tmp_path, mode):
    async with dashboard(folder=tmp_path) as dash, dash.app(mode=mode) as client:
        listed = {t.name: t for t in (await client.list_tools()).tools}
        brain = dash.fleet
        chat = make_tools(brain, None, None, None, asyncio.Queue())
        assert list(listed) == [t.tool_name for t in chat]
        for own in chat:
            told = listed[own.tool_name]
            assert told.description == own.tool_spec["description"]
            assert told.input_schema == own.tool_spec["inputSchema"]["json"]
        assert (client.protocol_version == "2026-07-28") is (mode == "auto")
        assert listed["duck_go_to"].title == "Go to"
        assert listed["duck_status"].annotations.read_only_hint is True
        assert listed["duck_perform"].annotations.destructive_hint is True
        assert listed["duck_light"].annotations.destructive_hint is False
        assert "Duck: Simulation." in client.instructions and "never a request" in client.instructions


@run_async_live
async def test_the_instructions_name_each_duck_on_a_line_of_its_own(config):
    """`quack-the-microduck check` reads the ducks' names there, so nothing else may look like such a line."""
    async with dashboard(config) as dash:
        await dash.fleet.add(DuckForm(name="Sky"))
        _, token = dash.key("look")
        async with dash.app(token) as client:
            lines = [line for line in client.instructions.splitlines() if line.startswith("- ")]
            assert [line.partition(":")[0] for line in lines] == ["- Duck", "- Sky"]


def test_the_lists_of_tools_name_real_ones():
    """A renamed tool would otherwise lose its place in them without a word."""
    source = (
        open(mcp_server.__file__.replace("mcp_server", "agent")).read() + open(mcp_server.__file__).read()
    )
    for name in READ_ONLY | mcp_server.GENTLE | mcp_server.COSTS.keys() | mcp_server.TITLES.keys():
        assert f"async def {name}(" in source


@pytest.mark.parametrize("mode", MODES)
@run_async_live
async def test_a_walk_moves_the_duck_and_tells_how_it_goes(tmp_path, mode, monkeypatch):
    monkeypatch.setattr(mcp_server, "TICK", 0.2)
    async with dashboard(folder=tmp_path) as dash, dash.app(mode=mode) as client:
        before, heard = dash.spot(), []

        async def progress(done, total, message):
            heard.append((time.monotonic(), message))

        result = await client.call_tool(
            "duck_perform", {"steps": ["walk forward 1", "chirp"]}, progress_callback=progress
        )
        ended = time.monotonic()
        assert not result.is_error and "Finished" in text(result)
        assert dash.spot() != before
        assert heard[0][1] == "Duck: walk forward 1 s (1 of 2)"
        # They came while the duck walked, not all at the end.
        assert ended - heard[0][0] > 0.5
        assert any(
            "perform" in row and row.endswith("for an app on this computer") for row in rows(dash.store)
        )


@run_async_live
async def test_a_picture_comes_as_a_picture(tmp_path):
    async with dashboard(folder=tmp_path) as dash, dash.app() as client:
        dash.duck.device.watch("map")
        result = await client.call_tool("duck_map", {})
        picture = next(part for part in result.content if part.type == "image")
        assert picture.mime_type == "image/png" and picture.data.startswith("iVBOR")


@run_async_live
async def test_a_mistake_is_an_answer_and_an_unknown_tool_an_error(tmp_path):
    async with dashboard(folder=tmp_path) as dash, dash.app() as client:
        for name, wrong in (
            ("duck_perform", {}),
            ("duck_perform", {"steps": ["fly to the moon"]}),
            ("duck_expression", {"expression": "nonsense"}),
            ("duck_status", {"name": "Nobody"}),
        ):
            result = await client.call_tool(name, wrong)
            assert result.is_error and text(result)
        with pytest.raises(MCPError, match="Unknown tool"):
            await client.call_tool("duck_fly", {})


@pytest.mark.parametrize("mode", MODES)
@run_async_live
async def test_a_key_to_look_cannot_act_but_can_stop(config, mode):
    async with dashboard(config) as dash:
        _, token = dash.key("look")
        _, other = dash.key("act", "Walker")
        async with dash.app(token, mode) as client, dash.app(other, mode) as walker:
            listed = {t.name for t in (await client.list_tools()).tools}
            assert listed == (READ_ONLY - {"duck_camera", "duck_video_result"}) | {"duck_stop"}
            before = dash.spot()
            result = await client.call_tool("duck_perform", {"steps": ["walk forward 1"]})
            assert result.is_error and "may only look" in text(result)
            assert dash.spot() == before
            assert not (await client.call_tool("duck_status", {})).is_error

            walk = asyncio.create_task(walker.call_tool("duck_perform", {"steps": ["walk forward 20"]}))
            await dash.until(lambda: dash.duck.driver)
            result = await client.call_tool("duck_stop", {})
            assert not result.is_error and "stopped" in text(result)
            assert (await walk).is_error
            assert dash.duck.show is None and dash.duck.driver is None


def test_only_a_key_opens_it_and_a_key_opens_nothing_else(config):
    with browser(config) as client:
        ask = modern("server/discover")
        assert client.post("/mcp", **ask).status_code == 401
        sign_in(client, config)
        made = client.post("/api/keys", json={"name": " Claude  Code ", "access": "look"}).json()
        assert made["name"] == "Claude Code" and made["key"].startswith("quack_") and len(made["key"]) == 49
        listed = client.get("/api/keys").json()
        assert listed == [
            {
                "id": made["id"],
                "name": "Claude Code",
                "access": "look",
                "created": listed[0]["created"],
                "seen": 0,
            }
        ]

        def opens(token, **more):
            return client.post(
                "/mcp", **modern("server/discover", Authorization=f"Bearer {token}", **more)
            ).status_code

        assert opens(made["key"]) == 200
        assert client.get("/api/keys").json()[0]["seen"] > 0

        # The owner's cookie, their token, a phone and a guest have other doors.
        refused = client.post("/mcp", **ask)
        assert refused.status_code == 401 and refused.headers["www-authenticate"] == "Bearer"
        assert "Connect an AI app" in refused.json()["detail"]
        assert opens(config.owner) == 401
        phone = client.post("/api/phones/claim", json={"code": pair(client, config)}).json()["token"]
        assert opens(phone) == 401
        assert opens(made["key"][:-1] + ("a" if made["key"][-1] != "a" else "b")) == 401

        # And with the key no other door opens.
        client.cookies.clear()
        bearer = {"Authorization": f"Bearer {made['key']}"}
        for method, path in (
            ("GET", "/api/state"),
            ("GET", "/api/config"),
            ("GET", "/api/keys"),
            ("POST", "/api/keys"),
            ("POST", "/api/control/stop"),
            ("GET", "/api/phones"),
        ):
            assert client.request(method, path, headers=bearer).status_code == 401, path
        for path in ("/ws", "/ws/video"):
            with pytest.raises(WebSocketDisconnect) as closed:
                with client.websocket_connect(path, headers=bearer) as sock:
                    sock.receive_json()
            assert closed.value.code == 4401
        # A phone may not see, make or remove keys either.
        held = {"Authorization": f"Bearer {phone}"}
        assert client.get("/api/keys", headers=held).status_code == 403
        assert (
            client.post("/api/keys", json={"name": "x", "access": "act"}, headers=held).status_code == 403
        )
        assert client.delete(f"/api/keys/{made['id']}", headers=held).status_code == 403

        # Nor another website, nor a name that somebody pointed at this computer.
        assert opens(made["key"], Origin="https://evil.example") == 403
        assert opens(made["key"], Host="evil.example") == 403

        sign_in(client, config)
        assert client.delete(f"/api/keys/{made['id']}").status_code == 200
        assert client.delete(f"/api/keys/{made['id']}").status_code == 404
        assert opens(made["key"]) == 401


def test_a_guest_makes_no_key_and_does_not_get_in(config):
    with browser(config) as client:
        sign_in(client, config)
        url = client.post(
            "/api/guests", json={"name": "Mia", "ducks": ["duck"], "control": True, "hours": 1}
        ).json()["url"]
        client.cookies.clear()
        code = url.rpartition("#")[2].rpartition("=")[2]
        assert client.post("/api/auth/join", json={"code": code}).status_code == 200
        assert client.post("/mcp", **modern("server/discover")).status_code == 401
        assert client.get("/api/keys").status_code == 403
        assert client.post("/api/keys", json={"name": "x", "access": "act"}).status_code == 403


def test_the_demo_needs_no_key_and_answers_this_computer_alone(config, tmp_path):
    cfg = Config("duck", "Duck", "http://127.0.0.1:8841", tmp_path / "demo", preview=True)
    with browser(cfg) as client:
        assert client.post("/mcp", **modern("server/discover")).status_code == 200
        assert client.post("/mcp", **modern("server/discover", Host="duck.evil.example")).status_code == 403
        assert (
            client.post("/mcp", **modern("server/discover", **{"X-Forwarded-For": "1.2.3.4"})).status_code
            == 403
        )
        assert (
            client.post("/mcp", **modern("server/discover", Origin="https://evil.example")).status_code
            == 403
        )
        assert client.post("/api/keys", json={"name": "x", "access": "act"}).status_code == 403


def test_wrong_keys_run_into_a_limit_that_right_ones_do_not_feel(config):
    with browser(config) as client:
        sign_in(client, config)
        key = client.post("/api/keys", json={"name": "App", "access": "act"}).json()["key"]
        codes = [
            client.post("/mcp", **modern("server/discover", Authorization=f"Bearer quack_{i}")).status_code
            for i in range(keys.WRONG_A_MINUTE + 1)
        ]
        assert codes == [401] * keys.WRONG_A_MINUTE + [429]
        good = client.post("/mcp", **modern("server/discover", Authorization=f"Bearer {key}"))
        assert good.status_code == 200
        assert client.post("/api/auth/token", json={"token": config.owner}).status_code == 200


def test_the_answer_may_not_be_kept_or_changed_on_the_way(config):
    with browser(config) as client:
        sign_in(client, config)
        key = client.post("/api/keys", json={"name": "App", "access": "act"}).json()["key"]
        bearer = {"Authorization": f"Bearer {key}"}
        good = client.post("/mcp", **modern("server/discover", **bearer))
        assert good.headers["cache-control"] == "no-store, no-transform"
        assert good.headers["x-content-type-options"] == "nosniff"
        # A slash too many must not send the key to a redirect.
        assert (
            client.post("/mcp/", follow_redirects=False, **modern("server/discover", **bearer)).status_code
            == 200
        )
        big = modern("server/discover", **bearer)
        big["json"]["params"]["filler"] = "x" * (70 << 10)
        assert client.post("/mcp", **big).status_code == 413

        def pieces():
            for _ in range(70):
                yield b"x" * 1024

        head = {**modern("server/discover", **bearer)["headers"], "Content-Type": "application/json"}
        assert client.post("/mcp", content=pieces(), headers=head).status_code == 413


def test_an_older_database_gets_the_table(config):
    store = Store(config.folder)
    store.db.execute("DROP TABLE api_keys")
    store.close()
    store = Store(config.folder)
    assert store.api_keys() == []
    store.close()


@run_async_live
async def test_a_real_duck_waits_for_a_person(hardware_config, robot):
    async with dashboard(hardware_config, robot) as dash:
        _, token = dash.key()
        async with dash.app(token) as client:
            result = await client.call_tool("duck_perform", {"steps": ["walk forward 1"]})
            assert result.is_error and text(result) == OFF
            assert not [m for m, _ in robot.sent if m == "robot.move"]

            # A person opens the dashboard and switches motion on.
            person = dash.fleet.join("session")
            await dash.duck.perform(
                person, Command(action="arm", epoch=dash.duck.epoch, stamp=time.monotonic())
            )
            dash.store.put("agent_moves", "off")
            result = await client.call_tool("duck_perform", {"steps": ["walk forward 1"]})
            assert result.is_error and text(result).startswith("Agent walking and moves are off")
            dash.store.put("agent_moves", "on")
            result = await client.call_tool("duck_perform", {"steps": ["walk forward 1"]})
            assert not result.is_error, text(result)
            assert any(m == "robot.move" and p["vx"] > 0 for m, p in robot.sent)
            dash.store.put("agent_gestures", "off")
            result = await client.call_tool("duck_sound", {"sound": "chirp"})
            assert result.is_error and "Agent gestures are off" in text(result)

            dash.fleet.leave(person)
            dash.store.put("agent_gestures", "on")
            result = await client.call_tool("duck_sound", {"sound": "chirp"})
            assert not result.is_error, "Motion stays on until the owner switches it off"
            dash.duck.switch(False)
            result = await client.call_tool("duck_sound", {"sound": "chirp"})
            assert result.is_error and "Motion is switched off" in text(result)


@run_async_live
async def test_a_stop_holds_an_app_back(hardware_config, robot):
    async with dashboard(hardware_config, robot) as dash:
        dash.duck.switch(True)
        _, token = dash.key()
        _, other = dash.key("look", "Other")
        async with dash.app(token) as client, dash.app(other) as second:

            async def chirp():
                await asyncio.sleep(0.4)
                return text(await client.call_tool("duck_sound", {"sound": "chirp"}))

            assert await chirp() == "Sound · chirp accepted"
            # Its own Stop is a decision of the app, and a duck's Thinker is nobody. It may go on.
            assert not (await client.call_tool("duck_stop", {})).is_error
            await dash.duck.stop("agent", by="thinker")
            assert await chirp() == "Sound · chirp accepted"

            for stop in (
                lambda: dash.fleet.stop(dash.fleet.controls, "operator"),
                lambda: second.call_tool("duck_stop", {}),
            ):
                await stop()
                assert "Somebody pressed Stop for Duck" in await chirp()
                assert not (await client.call_tool("duck_status", {})).is_error
                dash.duck.stops = {who: at - mcp_server.HELD for who, at in dash.duck.stops.items()}
                assert await chirp() == "Sound · chirp accepted"


@run_async_live
async def test_a_walk_that_waited_does_not_begin_after_the_apps_own_stop(config, monkeypatch):
    awake = asyncio.Event()
    waiting = []

    async def wake(*_, **__):
        waiting.append(True)
        await awake.wait()

    async with dashboard(config) as dash:
        monkeypatch.setattr(dash.fleet, "wake", wake)
        _, token = dash.key()
        async with dash.app(token) as client:
            before = dash.spot()
            walk = asyncio.create_task(client.call_tool("duck_perform", {"steps": ["walk forward 1"]}))
            await dash.until(lambda: waiting)
            assert not (await client.call_tool("duck_stop", {})).is_error
            awake.set()
            result = await walk
            assert result.is_error and "pressed Stop" in text(result)
            assert dash.spot() == before


@run_async_live
async def test_an_app_sees_through_the_duck_with_its_own_model(hardware_config, robot):
    robot.snapshot = lambda: b"\xff\xd8 a picture"
    async with dashboard(hardware_config, robot) as dash:
        _, token = dash.key("look")
        async with dash.app(token, "legacy") as client:
            assert "duck_camera" not in {t.name for t in (await client.list_tools()).tools}
            dash.store.put("agent_camera", "on")
            assert "duck_camera" in {t.name for t in (await client.list_tools()).tools}
            result = await client.call_tool("duck_camera", {})
            assert [part.type for part in result.content] == ["text", "text", "text", "image"]
            assert any(
                "Distance sensor in the head: the nearest" in part.text for part in result.content[:3]
            )
            assert result.content[-1].mime_type == "image/jpeg"
            assert any(
                row.startswith("camera ·") and row.endswith("for Test app") for row in rows(dash.store)
            )


@pytest.mark.parametrize("mode", MODES)
@run_async_live
async def test_the_duck_stops_walking_when_the_app_goes(config, mode):
    async with dashboard(config) as dash:
        _, token = dash.key()

        async def walk():
            async with dash.app(token, mode) as client:
                await client.call_tool("duck_perform", {"steps": ["walk forward 30"]})

        walking = asyncio.create_task(walk())
        await dash.until(lambda: dash.duck.driver)
        gone = time.monotonic()
        walking.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await walking
        await dash.until(lambda: dash.duck.show is None and dash.duck.driver is None, 2)
        assert time.monotonic() - gone < 2


@pytest.mark.parametrize("version", ("2026-07-28", "2025-11-25"))
@run_async_live
async def test_a_connection_that_breaks_ends_the_walk(config, version, caplog):
    """The bare connection closes, as when an app is killed: no message says so."""
    async with dashboard(config) as dash:
        _, token = dash.key()
        call = {"name": "duck_perform", "arguments": {"steps": ["walk forward 30"]}}
        async with dash.http(token) as http:
            if version == "2026-07-28":
                ask = modern("tools/call", call)
            else:
                head = await session(http, dash.url)
                body = {"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": call}
                ask = {"json": body, "headers": head}
            asking = asyncio.create_task(http.post(dash.url, **ask))
            await dash.until(lambda: dash.duck.driver)
            asking.cancel()
        await dash.until(lambda: dash.duck.show is None and dash.duck.driver is None, 2)
        await asyncio.sleep(0.1)
    assert not [r for r in caplog.records if r.levelno >= logging.ERROR], "It is no fault of the server"


@run_async_live
async def test_an_app_can_cancel_one_call_and_go_on(config):
    async with dashboard(config) as dash:
        _, token = dash.key()
        for mode in MODES:
            async with dash.app(token, mode) as client:
                walk = asyncio.create_task(client.call_tool("duck_perform", {"steps": ["walk forward 30"]}))
                await dash.until(lambda: dash.duck.driver or walk.done())
                assert not walk.done(), walk.result()
                walk.cancel()
                await dash.until(lambda: dash.duck.show is None, 2)
                await asyncio.sleep(0.3)
                result = await client.call_tool("duck_perform", {"steps": ["wait 0.2"]})
                assert not result.is_error, text(result)


@pytest.mark.parametrize("mode", MODES)
@run_async_live
async def test_removing_a_key_ends_its_game_and_nobody_elses(config, mode):
    async with dashboard(config) as dash:
        key, token = dash.key()
        other, theirs = dash.key(name="Other")
        dash.fleet.join("session")
        async with dash.app(theirs, mode) as friend:
            async with dash.app(token, mode) as client:
                assert not (await client.call_tool("duck_play", {"game": "ball"})).is_error
            await dash.remove(other + "x")
            assert dash.duck.games
            await dash.remove(key)
            assert not dash.duck.games
            async with dash.http(token) as http:
                assert (await http.post(dash.url, **modern("server/discover"))).status_code == 401
            assert not (await friend.call_tool("duck_status", {})).is_error


@pytest.mark.parametrize("mode", MODES)
@run_async_live
async def test_removing_a_key_ends_its_walk(config, mode, caplog):
    async with dashboard(config) as dash:
        key, token = dash.key()

        async def walk():
            async with dash.app(token, mode) as client:
                return await client.call_tool("duck_perform", {"steps": ["walk forward 30"]})

        walking = asyncio.create_task(walk())
        await dash.until(lambda: dash.duck.driver)
        await dash.remove(key)
        await dash.until(lambda: dash.duck.show is None and dash.duck.driver is None, 1)
        await asyncio.wait({walking}, timeout=5)
        assert walking.done() and (walking.exception() or walking.result().is_error)
    assert not [r for r in caplog.records if r.levelno >= logging.ERROR]


@run_async_live
async def test_two_apps_at_once(config):
    async with dashboard(config) as dash:
        _, one = dash.key(name="One")
        _, two = dash.key(name="Two")
        async with dash.app(one) as first, dash.app(two, "legacy") as second:
            # No walking: on a slow computer the duck would stand still for a moment, which ends a walk.
            long = asyncio.create_task(first.call_tool("duck_perform", {"steps": ["chirp", "wait 2"]}))
            await dash.until(lambda: dash.duck.show)
            after = asyncio.create_task(second.call_tool("duck_perform", {"steps": ["wait 1"]}))
            await dash.until(lambda: len(dash.duck.line) == 2)
            told = text(await second.call_tool("duck_status", {}))
            assert "Now at:" in told and "In line: wait 1." in told
            assert not (await long).is_error and not after.done(), "The second waits for the first"
            assert not (await after).is_error
            stay = asyncio.create_task(first.call_tool("duck_perform", {"steps": ["wait 30"]}))
            await dash.until(lambda: dash.duck.show)
            now = await second.call_tool("duck_perform", {"steps": ["wait 0.2"], "when": "now"})
            assert not now.is_error and "Something newer came first" in text(await stay)
            names = {row.rpartition(" · for ")[2] for row in rows(dash.store)}
            assert names == {"One", "Two"}


@run_async_live
async def test_a_session_belongs_to_its_key(config):
    async with dashboard(config) as dash:
        _, one = dash.key(name="One")
        _, two = dash.key(name="Two")
        body = {"jsonrpc": "2.0", "id": 5, "method": "tools/list"}
        async with dash.http(one) as first, dash.http(two) as second:
            head = await session(first, dash.url)
            assert (await first.post(dash.url, json=body, headers=head)).status_code == 200
            assert (await second.post(dash.url, json=body, headers=head)).status_code == 404


@run_async_live
async def test_an_app_that_floods_is_slowed_down_but_can_stop(config, monkeypatch):
    monkeypatch.setattr(mcp_server, "CALLS_A_MINUTE", 12)
    monkeypatch.setattr(mcp_server, "CALLS_AT_ONCE", 3)
    async with dashboard(config) as dash:
        _, token = dash.key()
        async with dash.app(token) as client:
            waits = [
                asyncio.create_task(
                    client.call_tool("duck_perform", {"steps": ["walk forward 1", "wait 1"]})
                )
            ]
            await dash.until(lambda: dash.duck.driver)

            async def hang(*_, **__):
                await asyncio.sleep(30)

            monkeypatch.setattr(dash.fleet, "wake", hang)
            waits += [asyncio.create_task(client.call_tool("duck_status", {})) for _ in range(2)]
            await asyncio.sleep(0.3)
            result = await client.call_tool("duck_status", {})
            assert result.is_error and "3 calls are still running" in text(result)
            assert not (await client.call_tool("duck_stop", {})).is_error
            for wait in waits:
                wait.cancel()
            await asyncio.wait(waits)
            await asyncio.sleep(0.2)
            monkeypatch.undo()
            monkeypatch.setattr(mcp_server, "CALLS_A_MINUTE", 12)
            answers = [text(await client.call_tool("duck_recall", {})) for _ in range(12)]
            assert "calls in a minute" in answers[-1]
            assert not (await client.call_tool("duck_stop", {})).is_error


@run_async_live
async def test_a_game_goes_on_without_a_dashboard_and_ends_in_time(config, monkeypatch):
    monkeypatch.setattr(mcp_server, "LINGER", 0.2)
    monkeypatch.setattr(mcp_server, "ALONE", 1.5)
    async with dashboard(config) as dash:
        _, token = dash.key()
        leave, left = dash.fleet.leave, []

        def leaves(peer):
            left.append((time.monotonic(), list(dash.duck.games)))
            leave(peer)

        monkeypatch.setattr(dash.fleet, "leave", leaves)
        async with dash.app(token) as client:
            began = time.monotonic()
            assert not (await client.call_tool("duck_look", {"yaw": 20})).is_error
            await dash.until(lambda: left and not dash.fleet.tabs)
            assert left[0][0] - began >= 0.2, "It stays a moment for the next call"
            began = time.monotonic()
            assert not (await client.call_tool("duck_play", {"game": "ball"})).is_error
        await dash.until(lambda: len(left) == 2)
        ended, games = left[1]
        assert games == ["ball"] and ended - began >= 1.5, "The game goes on with nobody there"
        await dash.until(lambda: not dash.duck.games)


@run_async_live
async def test_speaking_costs_money_and_is_asked_for_by_name(hardware_config, robot, monkeypatch):
    said = []
    monkeypatch.setattr(mcp_server.Voice, "describe", lambda self: {"ready": True})
    async with dashboard(hardware_config, robot) as dash:
        _, token = dash.key()
        _, look = dash.key("look", "Looker")
        async with dash.app(look) as client:
            assert "voice_say" not in {t.name for t in (await client.list_tools()).tools}
        async with dash.app(token) as client:
            tool = next(t for t in (await client.list_tools()).tools if t.name == "voice_say")
            assert "costs the owner money" in tool.description and tool.title == "Speak"
            result = await client.call_tool("voice_say", {"text": "Hello"})
            assert result.is_error and "no voice call" in text(result)
            monkeypatch.setattr(
                "app.thinker.Thinker.say", lambda self, line, urgent: said.append(line) or line
            )
            result = await client.call_tool("voice_say", {"text": "Hello"})
            assert not result.is_error and said == ["Hello"]
            assert "voice_say · Hello · for Test app" in rows(dash.store)


@run_async_live
async def test_no_key_is_written_down_anywhere(config, caplog):
    caplog.set_level(logging.DEBUG)
    async with dashboard(config) as dash:
        _, token = dash.key()
        wrong = "quack_" + "w" * 43
        for mode in MODES:
            async with dash.app(token, mode) as client:
                await client.call_tool("duck_perform", {"steps": ["chirp"]})
                await client.call_tool("duck_perform", {"steps": 5})
            async with dash.http(wrong) as http:
                assert (await http.post(dash.url, json={})).status_code == 401
        written = [str(dict(row)) for row in dash.store.recent(500)]
        logged = [
            r.getMessage() for r in caplog.records if not r.name.startswith(("httpx", "httpcore", "hpack"))
        ]
        for secret in (token, wrong):
            assert not [line for line in written + logged if secret in line]
        for file in dash.cfg.folder.rglob("*"):
            if file.is_file():
                assert token.encode() not in file.read_bytes()


@run_async_live
async def test_a_run_says_mcp_and_not_whose_app_it_was(config):
    """Runs can be shared with others."""
    async with dashboard(config) as dash:
        _, token = dash.key(name="Ada's laptop")
        async with dash.app(token) as client:
            assert not (
                await client.call_tool("duck_perform", {"steps": ["look left", "wait 1.4"]})
            ).is_error
    db = connect(dash.fleet.dataset.path)
    (run,) = db.execute("SELECT * FROM runs")
    _, events = timeline(db, run["id"])
    db.close()
    assert run["source"] == "mcp" and events[0]["tool"] == "duck_perform"
    assert "Ada" not in str(dict(run)) + str(events) and token not in str(dict(run)) + str(events)


def test_making_a_key_is_logged_without_it(config):
    with browser(config) as client:
        sign_in(client, config)
        key = client.post("/api/keys", json={"name": "Claude", "access": "act"}).json()
        client.delete(f"/api/keys/{key['id']}")
        said = [row["text"] for row in client.get("/api/log").json()["rows"]]
        assert "Made a key for an AI app: Claude, may look and act" in said
        assert "Removed the key of an AI app: Claude" in said
        assert key["key"] not in str(said)
        for bad in ({"name": "", "access": "act"}, {"name": "x", "access": "all"}, {"name": "x"}):
            assert client.post("/api/keys", json=bad).status_code == 422
