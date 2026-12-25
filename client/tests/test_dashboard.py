"""The program with a real dashboard and a simulated duck: start one with make start, and give its address and a key."""

import os
import re
import subprocess

import anyio
import pytest
from mcp import Client, types
from test_link import PROGRAM, program, words

URL, KEY = os.getenv("QUACK_TEST_URL", ""), os.getenv("QUACK_TEST_KEY", "")
pytestmark = pytest.mark.skipif(not URL, reason="QUACK_TEST_URL names no dashboard")


@pytest.fixture(params=["legacy", "auto"])
def app(request):
    return lambda: Client(program(URL, key=KEY), mode=request.param)


def test_an_app_looks_left_reads_the_status_and_gets_a_picture(app):
    async def go():
        async with app() as client:
            tools = {tool.name: tool for tool in (await client.list_tools()).tools}
            left = await client.call_tool("duck_perform", {"steps": ["look left"]})
            status = await client.call_tool("duck_status", {})
            # A simulated duck has no camera of its own, but its map is a picture too.
            seen = await client.call_tool("duck_map", {})
            return client.instructions, tools, left, status, seen

    about, tools, left, status, seen = anyio.run(go)
    assert "Quack is the dashboard" in about
    assert tools["duck_status"].title == "Status" and tools["duck_status"].annotations.read_only_hint
    assert not left.is_error and "look left" in words(left)
    assert "Battery" in words(status)
    assert [part.mime_type for part in seen.content if isinstance(part, types.ImageContent)] == [
        "image/png"
    ]


def test_a_cancelled_call_ends_the_turn(app):
    async def go():
        notes = []

        async def note(done, total, message):
            notes.append(message)

        async with app() as client:

            async def facing():
                return int(re.search(r"facing (-?\d+)°", words(await client.call_tool("duck_map", {})))[1])

            with anyio.move_on_after(3) as patience:
                await client.call_tool(
                    "duck_perform", {"steps": ["turn left 3000"]}, progress_callback=note
                )
            await anyio.sleep(1.5)
            stopped = await facing()
            await anyio.sleep(1.5)
            return patience.cancelled_caught, notes, stopped, await facing()

    cancelled, notes, stopped, later = anyio.run(go)
    assert cancelled and "turn left" in notes[0]
    assert abs(later - stopped) <= 2


def test_what_the_dashboard_refuses_is_said_in_its_words(app):
    async def go():
        async with app() as client:
            return await client.call_tool("duck_photo", {})

    refused = anyio.run(go)
    assert refused.is_error and "no camera of its own" in words(refused)


def test_check():
    done = subprocess.run(
        [*PROGRAM, "check", "--url", URL],
        env={**os.environ, "QUACK_API_KEY": KEY},
        capture_output=True,
        text=True,
        timeout=30,
    )
    assert done.returncode == 0 and not done.stderr
    assert re.search(r"answers and offers \d+ tools\. It sees .+\. .*Battery", done.stdout)
