"""Tools are made anew for every turn, and what they say is read from the code only once."""

import asyncio
import gc
import weakref
from types import SimpleNamespace

import pytest
import strands

from app import agent, tools
from app.control import Controller
from app.sim import Simulator
from app.voice import Voice
from tests.conftest import brain_of, run_async
from tests.test_live_thinker import CHOICE


@pytest.fixture
def kit(config, store):
    brain = brain_of(Controller(config, Simulator(), store))
    store.put("agent_camera", "on")
    peer = brain.fleet.join("owner")
    return lambda channel: agent.toolkit(
        brain.fleet, brain.moves, brain.firmware, peer, asyncio.Queue(), channel, CHOICE
    )


def offered(kit):
    return [
        (t.tool_name, t.tool_spec, t.__doc__, t._metadata.input_model.model_json_schema(), t.tool_type)
        for t in kit
    ]


@pytest.mark.parametrize("channel", ["chat", "voice", "telegram", "thinker", "mcp"])
def test_a_tool_says_what_strands_reads_from_it(kit, monkeypatch, channel):
    # The one before changes what it says, and that must stay its own business.
    kit("telegram" if channel != "telegram" else "chat")
    ours = offered(kit(channel))
    monkeypatch.setattr(agent, "tool", strands.tool)
    assert ours == offered(kit(channel)) and len(ours) > 20


def test_the_eyes_of_a_call_say_what_strands_reads(monkeypatch):
    def eyes():
        return offered([Voice.camera(SimpleNamespace(duck=""), None, CHOICE, None)])

    ours = eyes()
    monkeypatch.setattr("app.voice.tool", strands.tool)
    assert ours == eyes()


def test_the_next_turn_reads_nothing_again(kit, monkeypatch):
    first = kit("chat")
    monkeypatch.setattr(tools, "FunctionToolMetadata", None)
    second = kit("chat")
    assert not {id(t.tool_spec) for t in first} & {id(t.tool_spec) for t in second}


def make(word, default=1):
    @tools.tool
    async def say(times: int = default) -> str:
        """Say it."""
        return word.text * times

    return say


async def call(tool, **given):
    async for event in tool.stream({"toolUseId": "1", "name": "say", "input": given}, {}):
        last = event
    return last.tool_result["status"], last.tool_result["content"][0]["text"]


class Word:
    def __init__(self, text):
        self.text = text


@run_async
async def test_each_turn_keeps_its_own_tools_and_checks():
    one, two = make(Word("a")), make(Word("b"))
    assert await call(one, times="2") == ("success", "aa") and await call(two) == ("success", "b")
    status, text = await call(two, times="often")
    assert status == "error" and "valid integer" in text
    # The same code with another default is another tool.
    three = make(Word("c"), default=3)
    assert await call(three) == ("success", "ccc") and await call(make(Word("d"))) == ("success", "d")
    assert three.tool_spec["inputSchema"]["json"]["properties"]["times"]["default"] == 3


def test_nothing_keeps_a_turn_alive_that_is_over():
    tools.known.clear()
    word = Word("a")
    first, gone = make(word), weakref.ref(word)
    del word, first
    gc.collect()
    assert gone() is None and tools.known
