"""The Thinker lives in the room: it is with people when they are there, and up and about when they are not."""

import asyncio
import math
import time
from contextlib import asynccontextmanager
from types import SimpleNamespace

import pytest

from app import astra, providers, robot_thinker, voice_bridge
from app.agent import make_tools, toolkit
from app.agents import Agents
from app.control import Command, Controller
from app.mcp_server import Caller
from app.sim import Simulator
from tests.conftest import brain_of, run_async
from tests.test_agents import scripted  # noqa: F401
from tests.test_live_thinker import CHOICE, READ, clip
from tests.test_thinker_hands import answered, called, outputs, scripted_astra


class HomeDuck(Simulator):
    """The simulated duck behind the rules of a real one, so that it walks, arrives and roams for real."""

    def __init__(self):
        super().__init__()
        self.wanted = asyncio.Event()

    def snapshot(self):
        return b"image"


@asynccontextmanager
async def home(config, store, motion=True):
    """A duck at home with its Thinker, and with no dashboard open."""
    providers.save(store, CHOICE)
    for key in ("agent_gestures", "agent_moves", "agent_camera"):
        store.put(key, "on")
    for key in ("on", "gestures", "senses"):
        store.put("thinker:duck." + key, "on")
    device = HomeDuck()
    ctl = Controller(config, device, store)
    ctl.switch(motion)
    brain = brain_of(ctl)
    thinker = Agents(brain.fleet, brain).thinker
    thinker.bridge = lambda: "link"
    jobs = [asyncio.create_task(device.run()), asyncio.create_task(ctl.watchdog())]
    await until(lambda: not ctl.blocked())
    try:
        yield SimpleNamespace(
            device=device, ctl=ctl, brain=brain, thinker=thinker, fleet=brain.fleet, alive=jobs[0]
        )
    finally:
        for job in jobs:
            job.cancel()


async def until(ready, seconds=4):
    async with asyncio.timeout(seconds):
        while not ready():
            await asyncio.sleep(0.02)


async def turn(thinker):
    await robot_thinker.react(
        thinker, CHOICE, clip(), time.monotonic(), thinker.bridge(), thinker.hands(CHOICE)
    )


def opening(request):
    return request["input"][0]["content"][1]["text"]


def saw(store, label, x, y):
    row = {"label": label, "x": x, "y": y, "from_x": 0.0, "from_y": 0.0, "bearing": 0.0, "score": 0.9}
    store.add_sighting("duck", row, time.time())


def wrote(store):
    return [row["text"] for row in reversed(store.thoughts(50, "Duck"))]


@run_async
async def test_it_roams_meets_someone_talks_and_goes_on(hardware_config, store, monkeypatch):
    requests = scripted_astra(
        monkeypatch,
        # Nobody there: it gets going.
        *(
            [READ],
            [called("duck_wander", "roam")],
            [answered("observe", "", plan="Roam until I find company.")],
        ),
        # Nothing changed: it lets that run.
        *([READ], [answered("observe", "", plan="Still roaming, looking for company.")]),
        # Someone is there.
        *([READ], [called("duck_go_to", "go", place="the person")]),
        [
            answered(
                "observe",
                "",
                plan="Hear what they are up to.",
                voice_say="There you are! What are you making?",
            )
        ],
        # They answer.
        [READ],
        [
            answered(
                "observe",
                "You told me it is soup.",
                plan="Stay for soup.",
                voice_say="Soup! Is there a pond in it?",
            )
        ],
        # They left, so it has an idea of its own and roams on.
        *([READ], [called("duck_explore", "explore")], [called("duck_wander", "again")]),
        [answered("observe", "", plan="Find out where the soup went.")],
    )
    async with home(hardware_config, store) as at:
        thinker, ctl, device = at.thinker, at.ctl, at.device
        at.thinker.devices = SimpleNamespace(can_speak=lambda _: True, speak=lambda *_: None)
        await turn(thinker)
        assert "You are not walking or playing right now." in opening(requests[0])
        assert not wrote(store), "Roaming needs no written thought"
        await until(lambda: math.dist(device.pose[:2], (0, 0)) > 0.1)
        assert ctl.roaming == "solo" and ctl.blocked() is None, "It goes on between two turns"

        await turn(thinker)
        now = opening(requests[3])
        assert "Wander has been running for 0 min. You began it yourself." in now
        assert "Roam until I find company." in now and "wander · " in now
        assert ctl.roaming == "solo" and not wrote(store)

        saw(store, "person", 0.3, 1.4)
        await turn(thinker)
        arrived = outputs(requests[7])["go"][0]["text"]
        assert "Came within" in arrived and 0.5 < math.dist(device.pose[:2], (0.3, 1.4)) < 0.75
        assert not ctl.games, "Its own roaming ended by itself, without another request for that"
        assert [line["text"] for line in store.take_lines(["Duck"])] == [
            "There you are! What are you making?"
        ]

        await turn(thinker)
        now = opening(requests[8])
        assert "Came within" in now and "Hear what they are up to." in now
        assert "Your camera last recognised a person" in now
        assert wrote(store) == ["You told me it is soup."], "Only what someone said is written"
        assert "You told me it is soup." in {row["text"] for row in store.shared()}

        await turn(thinker)
        assert ctl.roaming == "solo" and thinker.plan == "Find out where the soup went."
        assert any(word in outputs(requests[12])["explore"][0]["text"] for word in ("Arrived", "Looked"))
        assert len(requests) == 14 and wrote(store) == ["You told me it is soup."]
        assert "explore · " in thinker.moment()


@run_async
async def test_a_person_comes_before_its_own_roaming(hardware_config, store):
    async with home(hardware_config, store) as at:
        ctl, thinker = at.ctl, at.thinker

        async def roam():
            hands = thinker.hands(CHOICE)
            told = await hands.call(called("duck_wander", "roam"))
            hands.close()
            assert ctl.roaming == "solo", told

        await roam()
        assert not ctl.peers, "It needs no dashboard for that"
        person = at.fleet.join("owner")
        assert ctl.roaming == "solo", "Opening the dashboard changes nothing for the duck"

        def drive():
            return ctl.perform(
                person, Command(action="drive", epoch=ctl.epoch, stamp=time.monotonic(), x=1.0, turn=0.5)
            )

        await drive()
        assert not ctl.games, "Their hands on the sticks end it at once"
        async with asyncio.timeout(3):
            while ctl.driver is not person:
                await asyncio.sleep(0.06)
                await drive()
        assert "A person is driving you right now." in thinker.moment()
        hands = thinker.hands(CHOICE)
        refused = await hands.call(called("duck_wander", "again"))
        hands.close()
        assert "what somebody asked for" in refused["output"][0]["text"] and not ctl.games
        await until(lambda: not ctl.driver and not ctl.device.games())

        await roam()
        tools = {
            t.tool_name: t
            for t in make_tools(
                at.fleet, at.brain.moves, at.brain.firmware, person, asyncio.Queue(), "voice"
            )
        }
        assert (await tools["duck_light"]("blue"))["status"] == "success" and ctl.roaming, (
            "Light goes along"
        )
        turned = await tools["duck_perform"](["look left"])
        assert turned["status"] == "success" and not ctl.games, "What a person asks for in a call ends it"

        await roam()
        await ctl.stop("operator")
        assert not ctl.games
        await until(lambda: not ctl.device.games())
        assert "Someone stopped you or ended your game" in thinker.moment()

        await asyncio.sleep(0.4)
        ball = Command(
            action="play", name="ball", on=True, alone=True, epoch=ctl.epoch, stamp=time.monotonic()
        )
        await ctl.perform(person, ball)
        assert not ctl.roaming and "Someone else began it, so leave it to them." in thinker.moment()
        hands = thinker.hands(CHOICE)
        refused = await hands.call(called("duck_go_to", "go", x=0.3, y=0.3))
        hands.close()
        assert "Ball game is running" in refused["output"][0]["text"] and "ball" in ctl.games

        await tools["duck_play"]("ball", on=False)
        await until(lambda: not ctl.device.games())
        asked = asyncio.create_task(ctl.combo(person, ["wait 1"], epoch=ctl.epoch))
        await until(lambda: ctl.show)
        assert "You are doing what someone asked for: wait 1" in thinker.moment()
        assert "not walking" not in thinker.moment() and "Finished" in await asked


@run_async
async def test_a_person_drives_away_from_its_own_walk(hardware_config, store):
    async with home(hardware_config, store) as at:
        ctl = at.ctl
        hands = at.thinker.hands(CHOICE)
        walk = asyncio.create_task(hands.call(called("duck_go_to", "go", x=1.5, y=1.5)))
        await until(lambda: ctl.driver)
        person = at.fleet.join("owner")
        assert ctl.show, "Opening the dashboard changes nothing for the duck"

        async def drive():
            sent = Command(action="drive", epoch=ctl.epoch, stamp=time.monotonic(), x=1.0)
            return await ctl.perform(person, sent)

        assert await drive() == "Waiting"
        told = await walk
        hands.close()
        assert "A person asked for something else" in told["output"][0]["text"]
        await asyncio.sleep(0.06)
        assert await drive() == "Sent" and ctl.driver is person


@pytest.mark.parametrize("seconds", [0.35, 0.5, 1.2, 6])
@run_async
async def test_its_walk_and_its_turn_outlive_a_slow_moment_of_the_app(
    hardware_config, store, clock, seconds
):
    async with home(hardware_config, store) as at:
        ctl, device = at.ctl, at.device
        hands = at.thinker.hands(CHOICE)
        walk = asyncio.create_task(hands.call(called("duck_go_to", "go", x=0.6, y=0.9)))
        await until(lambda: any(device.twist.values()))
        sent = []
        device.drive = lambda twist: (sent.append(twist), Simulator.drive(device, twist))
        for _ in range(3):
            sent.clear()
            clock.stand_still(seconds)
            await until(lambda: sent)
            assert not any(sent[0].values()), "First of all it stands still"
            await until(lambda: ctl.driver and any(device.twist.values()))
        told = (await walk)["output"][0]["text"]
        assert "Arrived" in told and math.dist(device.pose[:2], (0.6, 0.9)) < 0.12
        await hands.call(called("duck_wander", "roam"))
        hands.close()
        assert ctl.roaming == "solo", "What it does next in the same turn is not refused"
        clock.stand_still(seconds)
        await asyncio.sleep(4)
        assert ctl.roaming == "solo" and device.games() == ["solo"]


def looker(at, who):
    """`duck_look` as the Thinker has it with no dashboard open, or as an AI app has it over MCP."""
    if who == "thinker":
        hands = at.thinker.hands(CHOICE)

        async def look():
            told = await hands.call(called("duck_look", "look", yaw=20))
            hands.close()
            return told["output"][0]["text"]

        return look
    kit = toolkit(
        at.fleet,
        at.brain.moves,
        at.brain.firmware,
        at.fleet.join("mcp"),
        asyncio.Queue(),
        "mcp",
        None,
        app=Caller(SimpleNamespace(id="key", name="App", access="act")),
        epochs=lambda: {"duck": at.ctl.epoch},
    )
    look = next(t for t in kit if t.tool_name == "duck_look")

    async def ask():
        return (await look(yaw=20))["content"][0]["text"]

    return ask


@pytest.mark.parametrize("who", ["thinker", "app"])
@pytest.mark.parametrize(
    "then, words",
    [
        ("speaks", ("Gaze yaw 20°", "Gaze yaw 20°")),
        ("is silent", ("Stale robot telemetry", "Stale robot telemetry")),
        ("is stopped", ("Somebody pressed Stop", "Somebody pressed Stop")),
    ],
)
@run_async
async def test_an_agent_does_not_blame_the_duck_for_a_slow_moment_of_the_app(
    hardware_config, store, clock, who, then, words
):
    async with home(hardware_config, store) as at:
        look, sent = looker(at, who), []
        command = at.device.command

        async def noted(method, *args, **kwargs):
            sent.append(method)
            return await command(method, *args, **kwargs)

        at.device.command = noted
        at.alive.cancel()
        await asyncio.sleep(0)
        # As when it makes the tools for a turn. What the duck told meanwhile has not been read yet.
        clock.stand_still(1.2)
        asked = asyncio.create_task(look())
        await asyncio.sleep(0.1)
        assert not asked.done() and not sent, "It waits for the duck before it judges it"
        if then == "is stopped":
            await at.ctl.stop("A person")
            sent.clear()
        if then != "is silent":
            at.fresh = asyncio.create_task(at.device.run())
        told = await asked
        assert ("robot.head" in sent) == (then == "speaks"), told
        assert told.startswith(words[who == "app"]), told


@pytest.mark.parametrize("seconds", [0, 1.2])
@run_async
async def test_a_silent_duck_ends_its_own_walk(hardware_config, store, clock, seconds):
    async with home(hardware_config, store) as at:
        hands = at.thinker.hands(CHOICE)
        walk = asyncio.create_task(hands.call(called("duck_go_to", "go", x=1.5, y=1.5)))
        await until(lambda: any(at.device.twist.values()))
        at.alive.cancel()
        began = time.monotonic()
        clock.stand_still(seconds)
        told = await walk
        hands.close()
        assert "Stopped at go to" in told["output"][0]["text"] and not at.ctl.driver
        assert time.monotonic() - began - seconds < 1 and not any(at.device.twist.values())


@run_async
async def test_nothing_it_began_goes_on_without_it(hardware_config, store):
    async with home(hardware_config, store) as at:
        ctl, thinker = at.ctl, at.thinker

        async def roam():
            hands = thinker.hands(CHOICE)
            await hands.call(called("duck_wander", "roam"))
            hands.close()
            await until(lambda: at.device.games() == ["solo"])

        ready = asyncio.Event()

        async def live_on(_):
            ready.set()
            await asyncio.Event().wait()

        thinker.live_on = live_on
        job = asyncio.create_task(thinker.run(lambda *_: None))
        await ready.wait()
        await roam()
        job.cancel()
        await asyncio.gather(job, return_exceptions=True)
        await until(lambda: not at.device.games() and not ctl.peers)

        await roam()
        store.put("agent_moves", "off")
        await until(lambda: not at.device.games())
        assert "Walking and moves are switched off" in thinker.moment()


@run_async
async def test_check_ins_go_on_with_what_they_began(hardware_config, store, scripted):  # noqa: F811
    async with home(hardware_config, store) as at:
        providers.save(store, providers.Choice("openai", "m", "sk-" + "x" * 40))

        async def roam(tools):
            assert (await tools["duck_wander"]())["status"] == "success"

        scripted.use, scripted.reply = roam, "Nothing new. I am off to find the cat, because it hid."
        await at.thinker.cycle()
        assert at.ctl.roaming == "solo" and not wrote(store), "The log has its tools, so it need not tell"
        assert at.thinker.plan == "I am off to find the cat, because it hid."

        async def arrive(tools):
            told = await tools["duck_go_to"](x=0.3, y=0.3)
            assert "Arrived" in told["content"][0]["text"]

        scripted.use, scripted.reply = arrive, "I found a sock and it did not even say hello."
        await at.thinker.cycle()
        prompt = scripted.calls[1]["system_prompt"]
        assert "Wander has been running" in prompt and "I am off to find the cat, because it hid." in prompt
        assert wrote(store) == [scripted.reply] and not at.ctl.games
        await until(lambda: not at.ctl.peers)


@run_async
async def test_motion_off_low_battery_and_a_fall(hardware_config, store):
    async with home(hardware_config, store, motion=False) as at:
        ctl, thinker = at.ctl, at.thinker
        assert "Your owner switched motion off" in thinker.moment()
        hands = thinker.hands(CHOICE)
        refused = await hands.call(called("duck_wander", "roam"))
        hands.close()
        assert "Motion is switched off" in refused["output"][0]["text"] and not ctl.games

        at.device.health["battery"] = {"percent": 12}
        told = thinker.hands(CHOICE).instructions
        assert "Battery 12%" in told and "Battery below 20 percent: rest. End your wandering" in told
        store.put("thinker:duck.gestures", "off")
        still = thinker.hands(CHOICE).instructions
        assert "You may not move or gesture right now." in still and "duck_get_up." not in still
        assert "switched motion off" not in thinker.moment()


@run_async
async def test_after_a_fall_it_gets_up_before_anything_else(ctl, store, robot, monkeypatch):
    for key in ("agent_gestures", "agent_moves", "thinker:duck.gestures"):
        store.put(key, "on")
    ctl.switch(True)
    providers.save(store, CHOICE)
    robot.last_state = robot.last_health = time.monotonic()
    brain = brain_of(ctl)
    thinker = Agents(brain.fleet, brain).thinker
    robot.state["safety"]["fallen"] = True
    hands = thinker.hands(CHOICE)
    assert "It has fallen over" in hands.instructions
    assert hands.instructions.index("duck_get_up") < hands.instructions.index("Is somebody here?")
    refused = await hands.call(called("duck_wander", "roam"))
    assert not ctl.games and "robot.autonomous" not in dict(robot.sent), refused
    robot.answers["robot.policies"] = {**robot.policies, "homed": True}
    robot.ticked = lambda: asyncio.sleep(0)
    await hands.call(called("duck_get_up", "up"))
    hands.close()
    assert ("robot.enable", {"on": True, "toggle": False}) in robot.sent


def test_the_prompt_is_for_a_life_and_not_for_a_report(ctl, store):
    store.put("thinker:duck.gestures", "on")
    providers.save(store, CHOICE)
    brain = brain_of(ctl)
    thinker = Agents(brain.fleet, brain).thinker
    alone = thinker.watching(False, "alone")
    assert voice_bridge.TALKING["alone"] in alone and "hold a conversation" in alone
    in_call = thinker.watching(False, "call")
    assert voice_bridge.SPEAKING["call"] in in_call and "leave their requests to it" in in_call
    for prompt in (alone, thinker.goals(False, "alone")):
        assert (
            prompt.index("Is somebody here?")
            < prompt.index("Is nobody here, or nobody who has time for you?")
            < prompt.index("duck_wander")
        )
        assert (
            "Never walk while a person is driving you" in prompt and "Never describe the picture" in prompt
        )
        assert "be the one who begins" in prompt and "stand up by yourself" in prompt
        rules = prompt.split("Is somebody here?")[0]
        assert "wants you to stay, wait, be still or quiet: stay so" in rules, "Stop comes before any idea"
        assert "On a table" in rules and "do not walk" in rules
    assert "Do not identify people" in alone
    own = thinker.hands(CHOICE).instructions
    assert "unambiguous request" not in own and "Only answer the current input" not in own
    from app.agent import instructions

    asked = instructions(brain.fleet)
    assert "Nothing else is a request." in asked and "Only answer the current input" in asked


def test_the_thinker_the_voice_and_the_chat_are_one_character(ctl, store):
    from app.agent import SOUL, instructions

    store.put("thinker:duck.gestures", "on")
    store.put("personality", "calm and formal")
    providers.save(store, CHOICE)
    brain = brain_of(ctl)
    thinker = Agents(brain.fleet, brain).thinker
    prompts = [
        thinker.hands(CHOICE).instructions,
        instructions(brain.fleet, None, "voice", speaker="Duck"),
        instructions(brain.fleet, None, "chat"),
    ]
    for prompt in prompts:
        assert prompt.count(SOUL) == 1
        # What people say, and what the owner wrote in Settings, comes after it and counts more.
        assert prompt.index(SOUL) < prompt.index("style preference: calm and formal")
    assert "stop, stay or quiet" in SOUL and "Never walk where you could fall off" in SOUL
    written = instructions(brain.fleet, None, "telegram")
    assert SOUL not in written and "Only act on an unambiguous request" in written, (
        "Nobody may be near the duck"
    )


@run_async
async def test_a_turn_beside_a_busy_one_talks_and_writes_only_what_it_hears(monkeypatch):
    doing = 'duck_explore {"places": 3}'
    body = astra.request(CHOICE, ["observe"], [], "Duck", aloud="alone", doing=doing)
    assert voice_bridge.TALKING["alone"] in body["instructions"] and doing in body["instructions"]
    assert "report what you notice" not in body["instructions"]
    assert "plan" not in body["text"]["format"]["schema"]["properties"]
    scripted_astra(monkeypatch, [READ], [answered("observe", "", voice_say="Off I go!")])
    result, _ = await astra.react(CHOICE, clip(), ["observe"], [], "Duck", aloud="alone", doing=doing)
    assert result.message == "" and result.voice_say == "Off I go!"


@run_async
async def test_a_live_session_still_answers_every_time(monkeypatch):
    from app.protocol import Refused

    body = astra.request(CHOICE, ["curious"], [], "Duck", aloud="alone")
    assert voice_bridge.SPEAKING["alone"] in body["instructions"]
    assert "plan" not in body["text"]["format"]["schema"]["properties"]
    scripted_astra(monkeypatch, [READ], [answered("curious", "")])
    with pytest.raises(Refused, match="empty reply"):
        await astra.react(CHOICE, clip(), ["curious"], [], "Duck")
