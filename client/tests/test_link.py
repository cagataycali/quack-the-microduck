"""The program as an app runs it: started over stdio, with a dashboard that works."""

import base64
import signal
import subprocess
import sys

import anyio
import pytest
from fake import BIG, KEY, PIXEL, TOOLS
from mcp import Client, MCPError, StdioServerParameters, stdio_client, types

PROGRAM = [sys.executable, "-m", "quack_the_microduck"]


def program(url, key=KEY):
    return StdioServerParameters(
        command=PROGRAM[0],
        args=PROGRAM[1:],
        env={"QUACK_URL": url} | ({"QUACK_API_KEY": key} if key else {}),
    )


def words(result):
    return " ".join(part.text for part in result.content if part.type == "text")


# Apps of today open with a handshake, newer ones without. Both have to work.
@pytest.fixture(params=["legacy", "auto"])
def app(request, fake):
    return lambda **options: Client(program(fake.url), mode=request.param, **options)


def test_the_tools_arrive_as_the_dashboard_describes_them(app, fake):
    async def go():
        async with app() as client:
            first = await client.list_tools()
            rest = await client.list_tools(cursor=first.next_cursor)
            return first.tools + rest.tools

    assert anyio.run(go) == TOOLS
    assert {auth for _, _, auth in fake.requests} == {f"Bearer {KEY}"}
    assert {(method, path) for method, path, _ in fake.requests} == {("POST", "/mcp")}


def test_the_dashboards_instructions_arrive(fake):
    async def go():
        async with Client(program(fake.url)) as client:
            return client.instructions, client.server_info.name

    assert anyio.run(go) == (fake.instructions, "quack")


def test_calls_pictures_and_failures_pass_through(app, fake):
    async def go():
        async with app() as client:
            await client.list_tools()
            picture = await client.call_tool("duck_camera", {})
            big = await client.call_tool("duck_camera", {"big": True})
            failed = await client.call_tool("duck_sit", {"name": None})
            with pytest.raises(MCPError) as unknown:
                await client.call_tool("duck_fly", {})
            return picture, big, failed, unknown.value

    picture, big, failed, unknown = anyio.run(go)
    assert (
        base64.b64decode(picture.content[1].data) == PIXEL and picture.content[1].mime_type == "image/png"
    )
    assert base64.b64decode(big.content[1].data) == BIG
    assert failed.is_error and words(failed) == "Controls are off."
    assert (unknown.code, unknown.message, unknown.data) == (
        types.INVALID_PARAMS,
        "No tool called duck_fly",
        {"tool": "duck_fly"},
    )
    # Once each, with the arguments as they were given.
    assert fake.calls == [
        ("duck_camera", {}),
        ("duck_camera", {"big": True}),
        ("duck_sit", {"name": None}),
        ("duck_fly", {}),
    ]


def test_progress_passes_through(app):
    heard = []

    async def hear(progress, total, message):
        heard.append((progress, total, message))

    async def go():
        async with app() as client:
            done = await client.call_tool(
                "duck_perform", {"steps": ["chirp", "sit"]}, progress_callback=hear
            )
            with anyio.fail_after(5):
                while len(heard) < 2:
                    await anyio.sleep(0.01)
            return done

    assert words(anyio.run(go)) == "Done."
    assert heard == [(1, 2, "chirp"), (2, 2, "sit")]


def test_cancelling_reaches_the_duck_and_the_link_stays(app, fake):
    async def go():
        async with app() as client:
            async with anyio.create_task_group() as tasks:
                tasks.start_soon(client.call_tool, "duck_wander", {})
                assert await anyio.to_thread.run_sync(fake.wandering.wait, 10)
                assert not fake.stopped.is_set()
                tasks.cancel_scope.cancel()
            assert await anyio.to_thread.run_sync(fake.stopped.wait, 10)
            return await client.call_tool("duck_status", {})

    assert "80%" in words(anyio.run(go))


def start(url):
    pipes = dict.fromkeys(("stdin", "stdout", "stderr"), subprocess.PIPE)
    env = {"QUACK_URL": url, "QUACK_API_KEY": KEY, "PYTHONWARNINGS": "always"}
    return subprocess.Popen(PROGRAM, env=env, text=True, **pipes)


HELLO = """\
{"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {"protocolVersion": "2025-06-18", \
"capabilities": {}, "clientInfo": {"name": "app", "version": "1"}}}
{"jsonrpc": "2.0", "method": "notifications/initialized"}
"""


def test_an_app_that_quits_ends_its_calls(fake):
    with start(fake.url) as process:
        process.stdin.write(HELLO)
        process.stdin.write(
            '{"jsonrpc": "2.0", "id": 2, "method": "tools/call", "params": {"name": "duck_wander"}}\n'
        )
        process.stdin.flush()
        assert fake.wandering.wait(10) and not fake.stopped.is_set()
        process.stdin.close()
        assert process.wait(10) == 0
    assert fake.stopped.wait(10)


def test_several_calls_at_once(app, fake):
    async def go():
        async with app() as client:
            async with anyio.create_task_group() as tasks:
                tasks.start_soon(client.call_tool, "duck_wander", {})
                assert await anyio.to_thread.run_sync(fake.wandering.wait, 10)
                with anyio.fail_after(10):
                    status = await client.call_tool("duck_status", {})
                tasks.cancel_scope.cancel()
            return status

    assert "80%" in words(anyio.run(go))


def test_only_the_protocol_is_on_stdout_and_the_key_is_nowhere(fake):
    fake.answer = (500, {"content-type": "text/plain"}, "oh no")
    with start(fake.url) as process:
        process.stdin.write(HELLO)
        process.stdin.write(
            '{"jsonrpc": "2.0", "id": 2, "method": "tools/call", "params": {"name": "duck_status"}}\n'
        )
        process.stdin.write("not a message\n")
        process.stdin.write('{"jsonrpc": "2.0", "id": 3, "method": "tools/list"}\n')
        process.stdin.flush()
        said = [process.stdout.readline() for _ in range(3)]
        rest, log = process.communicate(timeout=10)
    assert process.returncode == 0
    for line in [*said, *rest.splitlines()]:
        assert types.jsonrpc_message_adapter.validate_json(line)
    assert "error 500" in log and "error 500" in "".join(said)
    assert KEY not in "".join(said) + rest + log


def test_a_dashboard_that_is_down_at_the_start_and_comes_back(app, fake):
    fake.stop()

    async def go():
        changed = anyio.Event()

        async def hear(message):
            if isinstance(message, types.ToolListChangedNotification):
                changed.set()

        async with app(message_handler=hear) as client:
            with pytest.raises(MCPError, match="No dashboard answers at http://127.0.0.1"):
                await client.list_tools()
            missed = await client.call_tool("duck_status", {})
            assert missed.is_error and "No dashboard answers" in words(missed)
            fake.start()
            if client.protocol_version < "2026":
                with anyio.fail_after(20):
                    await changed.wait()
            else:
                async with client.listen(tools_list_changed=True) as events:
                    with anyio.fail_after(20):
                        await anext(aiter(events))
            return [tool.name for tool in (await client.list_tools()).tools]

    assert "duck_status" in anyio.run(go)


def test_a_dashboard_that_restarts(app, fake):
    async def go():
        async with app() as client:
            before = await client.call_tool("duck_status", {})
            fake.stop()
            during = await client.call_tool("duck_status", {})
            fake.start()
            after = await client.call_tool("duck_status", {})
            return before, during, after

    before, during, after = anyio.run(go)
    assert during.is_error and "No dashboard answers" in words(during)
    assert words(before) == words(after) == "Duck is standing, 80% battery."


def test_the_log_says_what_went_wrong(fake, tmp_path):
    fake.key = "quack_another"
    log = tmp_path / "log"

    async def go():
        with log.open("w") as errors:
            async with Client(stdio_client(program(fake.url), errlog=errors)) as client:
                with pytest.raises(MCPError, match="does not accept this key"):
                    await client.list_tools()
                return client.instructions

    assert "does not accept this key" in anyio.run(go)
    assert "does not accept this key" in log.read_text() and KEY not in log.read_text()


@pytest.mark.skipif(sys.platform == "win32", reason="Windows has no such signals")
@pytest.mark.parametrize("how", [signal.SIGINT, signal.SIGTERM])
def test_an_app_that_stops_the_program_with_a_signal(fake, how):
    # Claude Code sends SIGINT and leaves stdin open.
    with start(fake.url) as process:
        process.stdin.write(HELLO)
        process.stdin.write(
            '{"jsonrpc": "2.0", "id": 2, "method": "tools/call", "params": {"name": "duck_wander"}}\n'
        )
        process.stdin.flush()
        assert fake.wandering.wait(10)
        process.send_signal(how)
        process.wait(5)
        assert not process.stderr.read()
    assert fake.stopped.wait(10)
