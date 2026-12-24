import asyncio
import time
from dataclasses import replace

import pytest
from strands import models

from app import agent as module
from app.agent import LocalCommands
from app.control import Command, Controller
from app.protocol import Refused, Unsent
from app.sim import Simulator
from tests.conftest import brain_of, run_async


@pytest.mark.parametrize(
    ("prompt", "tool"),
    [
        ("How are you?", "duck_status"),
        ("Stop now!", "duck_stop"),
        ("Please look down", "duck_perform"),
        ("Chirp", "duck_perform"),
        ("Act curious", "duck_perform"),
        ("Walk forward 2, then sit", "duck_perform"),
        ("Find moves hop", "duck_find_moves"),
        ("Learn tiny hop", "duck_learn_move"),
        ("Follow me", "duck_play"),
        ("Chase the laser", "duck_play"),
        ("Don't stop", None),
        ("Enable the motors", None),
        ("Change hosts", None),
        ("Chirp and buy milk", None),
    ],
)
def test_local_intent_is_closed_world(prompt, tool, config, store):
    intent = LocalCommands(brain_of(Controller(config, Simulator(), store)).fleet).intent(prompt)
    assert (intent and intent[0]) == tool


def test_follow_me_is_the_follow_game(config, store):
    local = LocalCommands(brain_of(Controller(config, Simulator(), store)).fleet)
    assert local.intent("Follow me")[1]["game"] == "follow"
    assert local.intent("Follow the laser")[1]["game"] == "laser"


@run_async
async def test_get_up_reaches_a_fallen_duck_through_any_agent(monkeypatch, ctl, robot):
    brain = brain_of(ctl)
    local = LocalCommands(brain.fleet)
    assert local.intent("Get up")[0] == "duck_perform", "A standing duck just stands"
    robot.state["safety"]["fallen"] = True
    robot.policies["homed"] = False
    robot.answers["robot.policies"] = robot.policies
    assert local.intent("Get up") == ("duck_get_up", {"name": ""})
    assert local.intent("Wake up")[0] == "duck_get_up"
    captured = {}
    monkeypatch.setattr(module, "Agent", lambda **kwargs: captured.update(kwargs))
    peer = brain.fleet.join("owner")
    await module.build_agent(brain.fleet, brain.moves, brain.firmware, peer, asyncio.Queue(), [])
    get_up = next(t for t in captured["tools"] if t.tool_name == "duck_get_up")
    refused = await get_up()
    assert refused["status"] == "error" and "Motion is switched off" in refused["content"][0]["text"]
    ctl.switch(True)
    done = await get_up()
    assert done["status"] == "success" and "getting up" in done["content"][0]["text"]
    assert ("robot.enable", {"on": True, "toggle": False}) in robot.sent


@run_async
async def test_getting_up_asks_the_same_permission_as_everything_else(monkeypatch, ctl, robot):
    brain, store = brain_of(ctl), ctl.store
    captured = {}
    monkeypatch.setattr(module, "Agent", lambda **kwargs: captured.update(kwargs))
    peer = brain.fleet.join("owner")

    async def built(**options):
        """The tool of an answer that begins now."""
        await module.build_agent(
            brain.fleet, brain.moves, brain.firmware, peer, asyncio.Queue(), [], **options
        )
        tool = next(t for t in captured["tools"] if t.tool_name == "duck_get_up")

        async def get_up():
            robot.sent.clear()
            result = await tool()
            up = ("robot.enable", {"on": True, "toggle": False}) in robot.sent
            assert up == (result["status"] == "success"), result
            return "up" if up else result["content"][0]["text"]

        return get_up

    ctl.switch(True)
    ctl.watch()
    before = await built()
    # It falls while the agent works.
    robot.state["safety"]["fallen"] = True
    robot.policies["homed"] = False
    robot.answers["robot.policies"] = robot.policies
    ctl.watch()
    assert await before() == "up", "The fall itself takes nothing away from it"

    assert "gestures are off" in await (await built(gestures=False))(), "Such as the Thinker's own switch"
    for key in ("agent_gestures", "agent_moves"):
        store.put(key, "off")
        assert "are off" in await before(), key
        store.put(key, "on")

    robot.answers["robot.stop"] = {"accepted": True}
    await ctl.stop("operator")
    assert "pressed Stop" in await before(), "Somebody pressed Stop since this answer began"
    assert await (await built())() == "up", "The next answer may again"


async def ask(brain, peer, text, **kwargs):
    events = [ev async for ev in brain.turn(peer, text, **kwargs)]
    assert events[-1]["type"] == "done"
    return (
        [ev for ev in events if ev["type"] == "tool"],
        "".join(ev["text"] for ev in events if ev["type"] == "text"),
    )


@run_async
async def test_real_strands_loop_combines_steps(config, store):
    device = Simulator()
    # The walk is checked by what reached the duck, not by its pose: the simulator drops a drive older than
    # 0.35 s, as the duck does, so a short stall on a busy machine could swallow this 0.4 s walk whole.
    driven, drive = [], device.drive
    device.drive = lambda twist: (driven.append(twist), drive(twist))
    ctl = Controller(config, device, store)
    brain = brain_of(ctl)
    peer = brain.fleet.join("owner")
    worker = asyncio.create_task(device.run())
    try:
        tools, text = await ask(brain, peer, "Look left, chirp then walk forward 0.4")
        assert len(tools) == 1 and tools[0]["ok"] and "look left, chirp, walk forward" in text
        assert any(twist["vx"] > 0 for twist in driven) and not ctl.driver and not ctl.show
        assert ctl.live(peer)["cue"][1].startswith("/api/sounds/chirp/")
    finally:
        worker.cancel()
    tools, text = await ask(brain, peer, "stop")
    assert not tools and ctl.epoch == 1 and "Drive stopped" in text, "Stop never waits for the model"
    tools, _ = await ask(brain, peer, "Look up")
    assert tools[0]["ok"], "Stop ends what goes on, and the next request counts again"
    assert sum(row["kind"] == "reply" for row in store.recent()) == 3


@run_async
async def test_agent_gestures_are_on_until_turned_off_and_need_motion_on(ctl, robot):
    brain = brain_of(ctl)
    peer = brain.fleet.join("owner")

    def connected():
        # A connected duck streams telemetry all the time. Here it is fresh at each step, so a slow machine,
        # where a model turn can outlast STALE, sees the same duck.
        robot.last_state = time.monotonic()

    async def turn(text):
        connected()
        return await ask(brain, peer, text)

    ctl.store.put("agent_gestures", "off")
    tools, _ = await turn("Chirp")
    assert not tools[0]["ok"] and "off" in tools[0]["text"] and not robot.sent
    ctl.store.db.execute("DELETE FROM settings WHERE key='agent_gestures'")
    assert ctl.store.allows("agent_gestures"), "A new dashboard lets agents gesture"
    tools, _ = await turn("Chirp")
    assert not tools[0]["ok"] and "Motion is switched off" in tools[0]["text"] and not robot.sent
    connected()
    await ctl.perform(peer, Command(action="arm", epoch=0, stamp=time.monotonic()))
    tools, _ = await turn("Chirp")
    assert tools[0]["ok"] and robot.sent == [("robot.sound", {"tag": "chirp"})]
    assert not ctl.live(peer)["cue"], "A real duck makes its own sound"
    ctl.store.put("agent_moves", "off")
    tools, _ = await turn("Walk forward")
    assert not tools[0]["ok"] and "moves are off" in tools[0]["text"] and len(robot.sent) == 1


@run_async
async def test_delayed_model_actions_cannot_cross_stop(monkeypatch, ctl, robot):
    captured = {}
    monkeypatch.setattr(module, "Agent", lambda **kwargs: captured.update(kwargs))
    brain = brain_of(ctl)
    peer = brain.fleet.join("owner")
    ctl.store.put("agent_gestures", "on")
    await ctl.perform(peer, Command(action="arm", epoch=0, stamp=time.monotonic()))
    await module.build_agent(brain.fleet, brain.moves, brain.firmware, peer, asyncio.Queue(), [])
    tools = {tool.tool_name: tool for tool in captured["tools"]}
    assert set(tools) == {
        "duck_status",
        "duck_look",
        "duck_look_at",
        "duck_beak",
        "duck_lidar",
        "duck_read_tag",
        "duck_write_tag",
        "duck_expression",
        "duck_sound",
        "duck_stop",
        "duck_get_up",
        "duck_map",
        "duck_sightings",
        "duck_go_to",
        "duck_explore",
        "duck_wander",
        "duck_place",
        "duck_remember",
        "duck_recall",
        "duck_forget",
        "duck_perform",
        "duck_find_moves",
        "duck_learn_move",
        "duck_forget_move",
        "set_chips",
        "duck_report",
        "duck_light",
        "duck_play",
        "duck_photo",
        "duck_volume",
        "duck_idle",
    }
    await ctl.stop("operator")
    failed = await tools["duck_look"](yaw=10)
    assert failed["status"] == "error" and "pressed Stop" in failed["content"][0]["text"]
    assert robot.sent == [("robot.stop", {})]
    await module.build_agent(brain.fleet, brain.moves, brain.firmware, peer, asyncio.Queue(), [])
    tools = {tool.tool_name: tool for tool in captured["tools"]}
    robot.sent.clear()
    worker = asyncio.create_task(robot.run())

    done = await asyncio.gather(
        tools["duck_sound"]("greet"), tools["duck_look"](yaw=10), tools["duck_sound"]("coo")
    )
    worker.cancel()
    assert [d["status"] for d in done] == ["success"] * 3
    assert [method for method, _ in robot.sent] == ["robot.sound", "robot.head", "robot.sound"]


@run_async
async def test_cloud_adapter_history_image_opt_in_and_busy_guard(monkeypatch, config, store):
    captured = {}
    release = asyncio.Event()

    class FakeAgent:
        def __init__(self, **kwargs):
            captured.update(kwargs)

        async def stream_async(self, prompt):
            captured["prompt"] = prompt
            await release.wait()
            yield {"data": "Ready"}

    def fake_model(**kwargs):
        captured["model_args"] = kwargs
        return object()

    monkeypatch.setattr(module, "Agent", FakeAgent)
    monkeypatch.setattr(models, "BedrockModel", fake_model)
    device = Simulator()
    device.frame, device.frame_time = b"private-camera", time.monotonic()
    ctl = Controller(replace(config, model="my-model", region="us-west-2"), device, store)
    brain = brain_of(ctl)
    peer = brain.fleet.join("owner")
    store.add("operator", "user", "Unanswered request")
    store.add("operator", "user", "Last question")
    store.add("agent", "reply", "Last answer")
    task = asyncio.create_task(ask(brain, peer, "What can you see?", picture=True))
    async with asyncio.timeout(2):
        while "prompt" not in captured:
            await asyncio.sleep(0.005)
        expected = {"model_id": "my-model", "region_name": "us-west-2"}
        assert captured["model_args"] == expected
        assert captured["prompt"][2]["image"]["source"]["bytes"] == device.frame
        assert [m["content"][0]["text"] for m in captured["messages"]] == ["Last question", "Last answer"]
        assert config.owner not in captured["system_prompt"]
        # Somebody may write again before the answer is there, and the agent knows what it is still at.
        more = [asyncio.create_task(ask(brain, peer, f"More {n}")) for n in range(3)]
        while captured["prompt"] != [{"text": "More 2"}]:
            await asyncio.sleep(0.005)
        assert [m["content"][0]["text"] for m in captured["messages"]][2:6] == [
            "What can you see?",
            "I am still at this.",
            "More 0",
            "I am still at this.",
        ]
        with pytest.raises(Unsent, match="still being answered"):
            await ask(brain, peer, "One too many")
        assert "One too many" not in repr(store.recent())
        release.set()
        assert (await task)[1] == "Ready" and [(await one)[1] for one in more] == ["Ready"] * 3
    await ask(brain, peer, "Next")
    assert captured["prompt"] == [{"text": "Next"}]
    said = [m["content"][0]["text"] for m in captured["messages"]]
    assert said[-6:] == ["More 0", "Ready", "More 1", "Ready", "More 2", "Ready"]
    assert "private-camera" not in repr(store.recent())
    assert "private-camera" not in repr(captured["messages"])


@run_async
async def test_provider_failure_is_sanitized_and_unlocks_turn(monkeypatch, config, store):
    async def fail(*args):
        raise ValueError(config.owner)

    monkeypatch.setattr(module, "build_agent", fail)
    brain = brain_of(Controller(config, Simulator(), store))
    with pytest.raises(Refused, match="unavailable") as failure:
        await ask(brain, None, "status")
    assert config.owner not in str(failure.value) and config.owner not in repr(store.recent())
    assert not brain.busy
