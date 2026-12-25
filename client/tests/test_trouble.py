"""What people hear when something is wrong: one sentence that says what to do, and never the key."""

import socket
import subprocess
import sys

import anyio
import httpx2
import pytest
from fake import KEY, Fake
from mcp import MCPError, types

from quack_the_microduck.dashboard import BadSettings, Dashboard, Trouble, address, credential

HTML = {"content-type": "text/html"}
JSON = {"content-type": "application/json"}


def ask(dashboard, tool=None):
    """The trouble that listing the tools, or calling one, runs into."""

    async def go():
        async with dashboard.connected():
            with pytest.raises(Trouble) as caught:
                if tool:
                    await dashboard.call(types.CallToolRequestParams(name=tool, arguments={}))
                else:
                    await dashboard.tools()
            return caught.value

    trouble = anyio.run(go)
    assert KEY not in str(trouble) and KEY not in repr(trouble)
    return trouble


@pytest.mark.parametrize(
    ("answer", "says", "down"),
    [
        ((401, JSON, '{"detail": "no"}'), "does not accept this key", False),
        ((403, JSON, '{"detail": "no"}'), "exactly the address you open your dashboard at", False),
        ((404, JSON, '{"detail": "Not Found"}'), "update your dashboard", False),
        ((405, JSON, '{"detail": "Method Not Allowed"}'), "update your dashboard", False),
        ((200, HTML, "<h1>Welcome</h1>"), "AI apps cannot connect there", False),
        ((413, JSON, "{}"), "too long", False),
        ((429, JSON, "{}"), "Wait a minute", False),
        ((500, HTML, "oops"), "error 500", False),
        ((502, HTML, "Bad gateway"), "the dashboard behind it does not answer", True),
        ((530, HTML, "Tunnel error"), "the dashboard behind it does not answer", True),
        ("hang up", "error 500", False),
    ],
)
def test_answers_of_the_dashboard(fake, answer, says, down):
    fake.answer = answer
    trouble = ask(Dashboard(fake.url, KEY))
    assert says in str(trouble) and trouble.down is down


def test_a_dashboard_of_another_time(fake):
    newer = (
        '{"jsonrpc": "2.0", "id": 1, "error": {"code": -32022, "message": "Unsupported protocol version"}}'
    )
    fake.answer = (400, JSON, newer)
    assert "uvx quack-the-microduck@latest" in str(ask(Dashboard(fake.url, KEY)))
    fake.answer = (200, JSON, '{"jsonrpc": "2.0", "id": 1, "result": {"tools": "all of them"}}')
    assert "does not understand" in str(ask(Dashboard(fake.url, KEY)))


def test_what_the_dashboard_says_itself_is_passed_on(fake):
    fake.answer = (
        404,
        JSON,
        '{"jsonrpc": "2.0", "id": 1, "error": {"code": -32601, "message": "Method not found"}}',
    )

    async def go():
        dashboard = Dashboard(fake.url, KEY)
        async with dashboard.connected():
            with pytest.raises(MCPError) as caught:
                await dashboard.tools()
            return caught.value

    said = anyio.run(go)
    assert (said.code, said.message) == (types.METHOD_NOT_FOUND, "Method not found")


def test_a_wrong_a_removed_and_a_missing_key(fake):
    assert "does not accept this key" in str(ask(Dashboard(fake.url, "quack_wrong")))
    assert "needs a key" in str(ask(Dashboard(fake.url)))

    async def removed():
        dashboard = Dashboard(fake.url, KEY)
        async with dashboard.connected():
            await dashboard.tools()
            fake.key = "quack_other"
            with pytest.raises(Trouble, match="somebody removed it"):
                await dashboard.tools()

    anyio.run(removed)


def test_without_a_key_nothing_is_sent_in_its_place(fake):
    fake.key = None

    async def go():
        dashboard = Dashboard(fake.url)
        async with dashboard.connected():
            return await dashboard.greet()

    assert anyio.run(go).instructions == fake.instructions
    assert {auth for _, _, auth in fake.requests} == {None}


@pytest.mark.parametrize("status", [301, 302, 303, 307, 308])
def test_a_redirect_is_never_followed(fake, status):
    other = Fake()
    other.start()
    try:
        fake.answer = (status, {"location": f"http://localhost:{other.port}/mcp?state=secret"}, "")
        trouble = ask(Dashboard(fake.url, KEY))
        assert "leads on to localhost. Your key was not sent there." in str(trouble)
        assert "secret" not in str(trouble)
        assert not other.requests and len(fake.requests) == 1
    finally:
        other.stop()


def test_a_proxy_does_not_see_what_stays_on_this_computer(fake, monkeypatch):
    proxy = Fake()
    proxy.start()
    try:
        for name in ("http_proxy", "HTTP_PROXY", "all_proxy", "ALL_PROXY"):
            monkeypatch.setenv(name, proxy.url)

        async def go():
            dashboard = Dashboard(fake.url, KEY)
            async with dashboard.connected():
                await dashboard.tools()

        anyio.run(go)
        assert fake.requests and not proxy.requests
    finally:
        proxy.stop()


def test_nothing_runs_there(fake):
    fake.stop()
    trouble = ask(Dashboard(fake.url, KEY))
    assert f"No dashboard answers at {fake.url}. Start it" in str(trouble) and trouble.down
    fake.start()


def test_no_https_where_it_should_be(fake):
    trouble = ask(Dashboard(fake.url.replace("http:", "https:"), KEY))
    assert "no valid https, so your key was not sent" in str(trouble)
    assert not fake.requests


def test_no_internet(monkeypatch):
    def lost(*_, **__):
        raise socket.gaierror(8, "nodename nor servname provided, or not known")

    monkeypatch.setattr(socket, "getaddrinfo", lost)
    trouble = ask(Dashboard("https://duck.example.com", KEY))
    assert "cannot find https://duck.example.com. Check your internet connection" in str(trouble)
    assert trouble.down


def test_an_address_that_never_answers():
    dashboard = Dashboard("https://duck.example.com", KEY)
    trouble = dashboard._unreachable(httpx2.ConnectTimeout(""))
    assert "does not answer. Check your internet connection" in str(trouble) and trouble.down


@pytest.mark.parametrize("status", [500, 502, 504, 524])
def test_a_lost_answer_says_that_the_duck_may_be_moving_and_is_not_asked_again(fake, status):
    fake.answer = (status, HTML, "oops")
    trouble = ask(Dashboard(fake.url, KEY), "duck_perform")
    assert "may still be doing this" in str(trouble) and "Stop" in str(trouble)
    assert len(fake.requests) == 1


def test_a_dashboard_that_dies_during_a_walk(fake):
    async def go():
        dashboard = Dashboard(fake.url, KEY)
        async with dashboard.connected(), anyio.create_task_group() as tasks:

            async def crash():
                await anyio.to_thread.run_sync(fake.wandering.wait, 10)
                await anyio.to_thread.run_sync(fake.stop)

            tasks.start_soon(crash)
            with anyio.fail_after(20), pytest.raises(Trouble, match="may still be doing this"):
                await dashboard.call(types.CallToolRequestParams(name="duck_wander", arguments={}))

    anyio.run(go)
    assert [name for name, _ in fake.calls] == ["duck_wander"]


@pytest.mark.parametrize(
    ("given", "used"),
    [
        ("https://duck.example.com", "https://duck.example.com"),
        (" https://Duck.Example.com/ \n", "https://duck.example.com"),
        ("https://duck.example.com/mcp", "https://duck.example.com"),
        ("https://duck.example.com/mcp/", "https://duck.example.com"),
        ("https://duck.example.com/#talk", "https://duck.example.com"),
        ("https://duck.example.com:8443", "https://duck.example.com:8443"),
        ("http://127.0.0.1:8098", "http://127.0.0.1:8098"),
        ("http://localhost:8098/", "http://127.0.0.1:8098"),
        ("http://[::1]:8098", "http://[::1]:8098"),
    ],
)
def test_addresses(given, used):
    assert address(given) == used
    assert Dashboard(given).url == used


@pytest.mark.parametrize(
    ("given", "says"),
    [
        ("duck.example.com", "whole address"),
        ("ftp://duck.example.com", "whole address"),
        ("https://", "whole address"),
        ("https://duck.example.com:port", "whole address"),
        ("${QUACK_URL}", "whole address"),
        ("https://me:secret@duck.example.com", "without a name or password"),
        ("http://duck.example.com", "https://"),
        ("http://192.0.2.7:8098", "https://"),
        ("http://duck.local:8098", "https://"),
        ("http://127.0.0.1.example.com", "https://"),
        ("http://0.0.0.0:8098", "https://"),
    ],
)
def test_addresses_that_cannot_work(given, says):
    with pytest.raises(BadSettings, match=says) as caught:
        Dashboard(given, KEY)
    assert "secret" not in str(caught.value)


@pytest.mark.parametrize(
    "given", ["sk-something", "quack_", "quack_a b", "quack_ä", "${QUACK_API_KEY}", "a\nb"]
)
def test_what_is_not_a_key_is_not_sent_and_not_repeated(given):
    with pytest.raises(BadSettings, match="start with quack_") as caught:
        credential(given)
    assert given not in str(caught.value).replace("start with quack_", "")
    assert credential(f" {KEY}\n") == KEY


def run(*args, **env):
    return subprocess.run(
        [sys.executable, "-m", "quack_the_microduck", *args],
        env=env,
        capture_output=True,
        text=True,
        timeout=30,
    )


def test_check(fake):
    good = run("check", QUACK_URL=fake.url, QUACK_API_KEY=KEY)
    assert (good.returncode, good.stderr) == (0, "")
    assert (
        good.stdout
        == f"{fake.url} answers and offers 5 tools. It sees Sky and Sun. Duck is standing, 80% battery.\n"
    )
    assert (
        run("check", "--url", fake.url, QUACK_URL="https://no.example", QUACK_API_KEY=KEY).returncode == 0
    )

    wrong = run("check", "--url", fake.url, QUACK_API_KEY="quack_wrong")
    assert wrong.returncode == 1 and "does not accept this key" in wrong.stdout
    assert "quack_wrong" not in wrong.stdout + wrong.stderr
    fake.stop()
    away = run("check", QUACK_URL=fake.url, QUACK_API_KEY=KEY)
    assert away.returncode == 1 and away.stdout.startswith(f"No dashboard answers at {fake.url}.")
    fake.start()


def test_settings_that_cannot_work_stop_the_program_with_a_reason():
    for args in ((), ("check",)):
        tried = run(*args, QUACK_URL="http://192.0.2.7:8098", QUACK_API_KEY=KEY)
        assert tried.returncode == 1 and not tried.stdout
        assert "https:// address of your dashboard" in tried.stderr and KEY not in tried.stderr


def test_help_and_version():
    helped = run("--help").stdout
    assert "QUACK_API_KEY" in helped and "--key" not in helped
    assert run("--version").stdout.startswith("quack-the-microduck ")
    assert run("--key", KEY).returncode == 2
