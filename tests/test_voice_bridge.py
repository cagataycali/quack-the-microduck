# ruff: noqa: F811 (pytest fixtures shared with test_agents.py)
import asyncio
import base64
import json
import time
from contextlib import asynccontextmanager
from dataclasses import replace
from types import SimpleNamespace

import pytest

from app import astra, providers, robot_thinker, voice_bridge
from app.agent import make_tools
from app.agents import ThinkerSettings
from app.device_voice import Link, fingerprint
from app.fleet import DuckForm
from app.protocol import Refused
from app.store import Store
from app.voice import Requests, Voice
from tests.conftest import run_async, run_async_live
from tests.tag_chart import CAMERA, chart
from tests.test_agents import Line, agents_of, scripted, sim, speech, until  # noqa: F401
from tests.test_live_thinker import CHOICE, clip, mock_api


@asynccontextmanager
async def call(voice, peer):
    line = Line()
    task = asyncio.create_task(voice.converse(peer, line.hear, line.say, lambda: True))
    await until(lambda: voice.brain.calls.get(voice.duck) is voice or task.done())
    try:
        yield line
    finally:
        line.mic.put_nowait(None)
        await asyncio.gather(task, return_exceptions=True)


def typed(socket):
    """The text input the speech model got."""
    return [
        part["text"]
        for event in socket.received
        if event["type"] == "conversation.item.create" and event["item"]["type"] == "message"
        for part in event["item"]["content"]
    ]


def spoken(socket, text, key="r1", audio=b""):
    """The speech model says something out loud."""
    socket.push(type="response.created", response={"id": key})
    if audio:
        delta = base64.b64encode(audio).decode()
        socket.push(type="response.output_audio.delta", response_id=key, item_id="a" + key, delta=delta)
    socket.push(
        type="response.output_audio_transcript.delta",
        response_id=key,
        item_id="a" + key,
        content_index=0,
        delta=text,
    )
    content = [{"type": "output_audio", "transcript": text}]
    socket.push(
        type="response.done",
        response={
            "id": key,
            "status": "completed",
            "output": [{"type": "message", "role": "assistant", "content": content}],
        },
    )


@run_async
async def test_a_check_in_speaks_through_the_call_and_reads_its_own_words(sim, store, scripted, speech):
    agents = agents_of(sim)
    thinker = agents.thinker

    async def use(tools):
        assert (await tools["voice_say"]("I can see a\n red scarf."))["status"] == "success"
        assert (await tools["voice_say"]("  "))["status"] == "error"

    scripted.use, scripted.reply = use, "I noticed a scarf."
    async with call(Voice(agents.fleet, agents.brain, "Duck"), agents.fleet.join("owner")):
        instructions = speech.received[0]["session"]["instructions"]
        assert voice_bridge.LINES.strip() in instructions
        await thinker.cycle()
        prompt = scripted.calls[0]["system_prompt"]
        assert voice_bridge.SPEAKING["call"] in prompt and voice_bridge.hearing("Duck") in prompt
        await until(lambda: typed(speech))
        assert typed(speech) == ["[VOICE_SAY] I can see a red scarf."]
        await until(lambda: speech.received[-1]["type"] == "response.create")
        spoken(speech, "Ooh, a red scarf!")
        await until(lambda: store.recent(chat=True))
        store.add("operator", "user", "That one is mine", "voice", "Duck")
        store.add("agent", "reply", "I want one too", "voice", "Sky")
        scripted.use = None
        await thinker.cycle()
    prompt = scripted.calls[1]["system_prompt"]
    assert "you: voice_say · I can see a red scarf." in prompt
    assert "you, out loud: Ooh, a red scarf!" in prompt
    assert "a person talking to you: That one is mine" in prompt
    assert len(typed(speech)) == 1, "Each line is said once"
    assert not agents.brain.calls
    await thinker.cycle()
    call_ended = scripted.calls[2]
    assert "voice_say" not in {t.tool_name for t in call_ended["tools"]}
    assert voice_bridge.SPEAKING[""] in call_ended["system_prompt"]


@run_async
async def test_a_line_waits_for_quiet_and_an_urgent_one_only_for_the_speaker(
    sim, store, speech, monkeypatch
):
    monkeypatch.setattr(voice_bridge, "LULL", 30)
    agents = agents_of(sim)
    thinker = agents.thinker
    async with call(Voice(agents.fleet, agents.brain, "Duck"), agents.fleet.join("owner")) as line:
        speech.push(type="input_audio_buffer.speech_started", item_id="q1")
        await until(lambda: any(p["type"] == "transcript" for p in line.packets if isinstance(p, dict)))
        thinker.speak("Someone is at the door.", urgent=True)
        thinker.speak("The light changed.")
        await asyncio.sleep(0.6)
        assert not typed(speech), "A person is talking"
        speech.push(
            type="conversation.item.input_audio_transcription.completed", item_id="q1", transcript="Hello"
        )
        spoken(speech, "Hi!", audio=b"\x01\x02" * 24000)
        await until(lambda: any(isinstance(p, bytes) for p in line.packets))
        await asyncio.sleep(0.5)
        assert not typed(speech), "The duck is still playing its reply"
        await until(lambda: typed(speech))
        assert typed(speech) == ["[VOICE_SAY] Someone is at the door."]
        monkeypatch.setattr(voice_bridge, "LULL", 0.2)
        await until(lambda: len(typed(speech)) == 2)
        assert typed(speech)[1] == "[VOICE_SAY] The light changed."


@run_async
async def test_a_new_connection_does_not_leave_the_duck_waiting(sim, speech, monkeypatch):
    from strands.bidi import BidiAgent
    from strands.bidi.types.events import BidiConnectionRestartEvent

    receive = BidiAgent.receive
    restart = asyncio.Event()

    async def interrupted(self):
        async for event in receive(self):
            yield event
            if event.get("type") == "bidi_transcript_start":
                yield BidiConnectionRestartEvent(reason="scheduled", turn_interrupted=True)
                restart.set()

    monkeypatch.setattr(BidiAgent, "receive", interrupted)
    monkeypatch.setattr(voice_bridge, "LULL", 0.1)
    agents = agents_of(sim)
    async with call(Voice(agents.fleet, agents.brain, "Duck"), agents.fleet.join("owner")):
        speech.push(type="input_audio_buffer.speech_started", item_id="q1")
        await asyncio.wait_for(restart.wait(), 2)
        agents.thinker.speak("Still here.")
        await until(lambda: typed(speech))


@run_async
async def test_the_dashboard_call_speaks_for_ducks_without_their_own(sim, store, speech, monkeypatch):
    monkeypatch.setattr(voice_bridge, "LULL", 0)
    agents = agents_of(sim)
    await agents.fleet.add(DuckForm(name="Sky"))
    duck, sky = (agents.worker(slug).subject for slug in ("duck", "sky"))
    with pytest.raises(Refused, match="no voice call"):
        duck.speak("Anyone there?")
    async with call(agents.voice, agents.fleet.join("owner")):
        own = agents.brain.calls["Duck"] = Voice(agents.fleet, agents.brain, "Duck")
        assert own.speaks_for() == ["Duck"] and agents.voice.speaks_for() == ["Sky"]
        duck.speak("Mine to say.")
        sky.speak("A cat!")
        await until(lambda: typed(speech))
        await asyncio.sleep(0.4)
        assert typed(speech) == ["[VOICE_SAY] Sky: A cat!"]
        assert [r["text"] for r in store.take_lines(["Duck"])] == ["Mine to say."]
        store.put("thinker:sky.speak", "off")
        assert not sky.outlet() and duck.outlet() == "call"
        with pytest.raises(Refused, match="off"):
            sky.speak("Hello")


def test_lines_are_handed_out_once_in_order_and_expire(config, store, monkeypatch):
    other = Store(config.folder)
    other.leave_line("Duck", "first")
    other.leave_line("Duck", "second", urgent=True)
    other.leave_line("Sky", "elsewhere")
    other.close()
    assert [r["text"] for r in store.take_lines(["Duck"], urgent=True)] == ["second"]
    assert [r["text"] for r in store.take_lines(["Duck"])] == ["first"]
    assert store.take_lines(["Duck"]) == [] == store.take_lines([])
    now = time.time()
    monkeypatch.setattr(time, "time", lambda: now + store.line_seconds + 1)
    assert store.take_lines(["Sky"]) == []
    store.leave_line("Duck", "old")
    monkeypatch.setattr(time, "time", lambda: now + 3 * store.line_seconds)
    store.leave_line("Sky", "new")
    assert [r["text"] for r in store.db.execute("SELECT text FROM voice_bridge")] == ["new"]


def test_the_timeline_says_whose_words_are_whose():
    def who(kind, channel, duck="", actor="agent"):
        return voice_bridge.who({"kind": kind, "channel": channel, "duck": duck, "actor": actor}, "Duck")

    assert who("reply", "voice", "Duck") == "you, out loud"
    assert who("reply", "voice", "Sky") == "Sky, another duck, out loud"
    assert "speaks for you too" in who("reply", "voice")
    assert who("user", "voice", "Duck", "operator") == "a person talking to you"
    assert who("user", "voice", "Sky", "operator") == "a person talking to Sky"
    assert (
        who("user", "telegram", actor="Ada") == "Ada"
        and who("user", "chat", actor="operator") == "a person"
    )
    assert (
        who("thought", "thinker", "Duck") == "you" and who("tool", "thinker", "Sky") == "Sky, another duck"
    )


@run_async
async def test_astra_is_asked_for_a_line_only_while_a_call_runs(monkeypatch):
    rows = [
        {"kind": "reply", "channel": "voice", "duck": "Duck", "text": "Hello!", "ts": time.time() - 5},
        {"kind": "user", "channel": "voice", "duck": "Duck", "text": "Hi duck", "ts": time.time() - 3},
    ]
    seen = mock_api(monkeypatch)
    quiet, _ = await astra.react(CHOICE, clip(), ["curious"], rows, "Duck")
    assert quiet.voice_say == ""
    schema = seen[0]["text"]["format"]["schema"]
    fields = ["heard", "expression", "message", "chips", "remember"]
    assert schema["required"] == list(schema["properties"]) == fields
    assert voice_bridge.SPEAKING[""] in seen[0]["instructions"]
    context = json.loads(seen[0]["input"][0]["content"][1]["text"].split("Context: ")[1])
    assert [(r["who"], r["seconds_ago"]) for r in context["shared_timeline"]] == [
        ("you, out loud", 5),
        ("a person talking to you", 3),
    ]
    body = astra.request(CHOICE, ["curious"], rows, "Duck", aloud="alone")
    schema = body["text"]["format"]["schema"]
    assert schema["required"] == list(schema["properties"]) == [*fields, "voice_say"]
    assert "default" not in json.dumps(schema) and schema["additionalProperties"] is False
    assert voice_bridge.SPEAKING["alone"] in body["instructions"] and body["tools"] == seen[0]["tools"]


@run_async
async def test_what_astra_sees_is_spoken_unless_it_came_too_late(ctl, store, robot, monkeypatch):
    providers.save(store, CHOICE)
    store.put("thinker:duck.senses", "on")
    agents = agents_of(ctl)
    thinker, link, asked = agents.thinker, object(), []
    monkeypatch.setattr(thinker, "bridge", lambda: link)
    answer = {"expression": "observe", "message": "A cat walked in."}

    async def react(*args, aloud, **_):
        asked.append(aloud)
        return astra.Reaction(**answer, voice_say="Hello, cat!" if aloud else ""), 16

    monkeypatch.setattr(astra, "react", react)
    await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), link)
    assert store.take_lines(["Duck"]) == []
    agents.brain.calls["Duck"] = SimpleNamespace(hears=True)
    await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), link)
    assert [r["text"] for r in store.take_lines(["Duck"])] == ["Hello, cat!"] and asked == ["", "call"]
    assert "voice_say · Hello, cat!" in {r["text"] for r in store.shared()}
    await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic() - 31, link)
    assert store.take_lines(["Duck"]) == []

    async def hung_up(*args, aloud, **_):
        agents.brain.calls.clear()
        return astra.Reaction(**answer, voice_say="Hello, cat!"), 16

    monkeypatch.setattr(astra, "react", hung_up)
    count = len(store.thoughts(20))
    await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), link)
    assert store.take_lines(["Duck"]) == [] and len(store.thoughts(20)) == count + 1


@run_async
async def test_live_interaction_speaks_with_its_gesture(sim, store, monkeypatch):
    from app import live_thinker

    providers.save(store, CHOICE)
    store.put("thinker:duck.gestures", "on")
    agents = agents_of(sim)
    owner = agents.fleet.join("owner")
    start = live_thinker.Start(peer=owner.id, duck="duck", epoch=sim.epoch, seconds=4)
    session = live_thinker.LiveThinker(agents, start, lambda: "owner")
    agents.brain.calls[""] = SimpleNamespace(hears=True)
    face = session.expressions()[0]
    await session.perform(astra.Reaction(expression=face, message="Hi!", voice_say="You waved!"), 16)
    assert [r["text"] for r in store.take_lines(["Duck"])] == ["You waved!"]
    with pytest.raises(Refused, match="cannot play"):
        await session.perform(astra.Reaction(expression="nothing", message="Hi!", voice_say="No"), 16)
    assert store.take_lines(["Duck"]) == []


def test_speaking_is_on_until_someone_turns_it_off(sim, store):
    agents = agents_of(sim)
    providers.save(store, replace(CHOICE))
    settings = {"on": False, "minutes": 0, "gestures": False, "telegram": False, "photos": False}
    assert agents.describe()["thinkers"]["duck"]["speak"] is True
    agents.change_thinker(ThinkerSettings(**settings, speak=False))
    assert agents.describe()["thinkers"]["duck"]["speak"] is False


def test_an_idea_of_its_own_is_not_the_answer_to_the_last_request():
    requests = Requests("m")
    requests.hear("user", "Wave at me")
    asked = requests.turn
    requests.hear("assistant", "Waving!")
    requests.end()
    requests.hear("assistant", "Ooh, a cat!")
    assert requests.turn is None and [said for said, _ in asked.thoughts] == ["Waving!"]


class Bridge:
    """The duck's end of its audio bridge."""

    def __init__(self):
        self.events, self.sound = [], b""

    async def send_json(self, event):
        self.events.append(event)

    async def send_bytes(self, sound):
        self.sound += sound


def connected(agents):
    control = agents.fleet.first
    agents.store.put("audio.duck", fingerprint(control, "key"))
    link = agents.devices.links["duck"] = Link(Bridge(), control, fingerprint(control, "key"))
    return link


@run_async
async def test_a_duck_speaks_through_its_bridge_without_a_call(ctl, store, speech, monkeypatch):
    monkeypatch.setattr(voice_bridge, "LINGER", 0.6)
    agents = agents_of(ctl)
    thinker, link = agents.thinker, connected(agents)
    assert thinker.outlet() == "alone"
    thinker.speak("I can see you!")
    thinker.speak("Come closer.")
    await until(lambda: typed(speech))
    assert typed(speech) == ["[VOICE_SAY] I can see you!\n[VOICE_SAY] Come closer."]
    assert link.ws.events == [{"type": "ready", "input": 16000, "output": 24000, "barge": True}]
    assert link.active and link.mic is None and thinker.outlet() == "alone"
    assert not agents.devices.describe()[0]["active"], "Nobody is on a call"
    session = speech.received[0]["session"]
    assert not session.get("tools"), "What the camera saw cannot reach a tool"
    spoken(speech, "Hey, I see you! Come closer!", audio=b"\x01\x02" * 24000)
    await until(lambda: link.ws.sound)
    await asyncio.sleep(0.9)
    assert link.active, "It does not hang up on its own words"
    await until(lambda: not link.active)
    assert link.ws.events[-1] == {"type": "end"} and not link.error and not agents.brain.calls
    assert not any(e["type"] == "input_audio_buffer.append" for e in speech.received)
    assert store.recent(chat=True)[-1]["duck"] == "Duck"


@run_async
async def test_a_silenced_or_failing_duck_does_not_keep_calling(ctl, store, speech):
    agents = agents_of(ctl)
    thinker, link = agents.thinker, connected(agents)
    thinker.speak("Hello?")
    await until(lambda: typed(speech))
    store.put("thinker:duck.speak", "off")
    await until(lambda: not link.active)
    assert not link.error and thinker.outlet() == ""
    store.put("thinker:duck.speak", "on")
    assert thinker.outlet() == "alone"
    thinker.speak("Hello again?")
    await until(lambda: len(typed(speech)) == 2)
    speech.push(type="error", error={"code": "invalid_api_key", "message": "no"})
    await until(lambda: not link.active)
    assert "rejected the API key" in link.error and thinker.outlet() == ""
    link.retry = 0
    assert thinker.outlet() == "alone"
    store.put("key.openai", "")
    assert thinker.outlet() == "", "No voice provider is set up"


@run_async
async def test_voice_gets_maps_and_sightings_without_pictures(ctl, store, monkeypatch):
    agents = agents_of(ctl)
    fleet, brain = agents.fleet, agents.brain
    now = time.time()
    seen = {"label": "cat", "x": 1.0, "y": 2.0, "from_x": 0, "from_y": 0, "bearing": 0, "score": 0.9}
    store.add_sighting("duck", seen, now)
    monkeypatch.setattr(fleet.sightings, "picture", lambda key: b"jpeg")
    for channel, pictured in (("voice", False), ("telegram", True)):
        kit = make_tools(fleet, brain.moves, brain.firmware, fleet.join("owner"), asyncio.Queue(), channel)
        tools = {t.tool_name: t for t in kit}
        answer = await tools["duck_sightings"](pictures=True)
        assert any("image" in part for part in answer["content"]) is pictured
        assert "cat" in answer["content"][0]["text"]


def asks(socket, key, words=None):
    """Someone says something. Without words it is only a noise, and with None its words are not known yet."""
    socket.push(type="input_audio_buffer.speech_started", item_id=key)
    if words is not None:
        completed = "conversation.item.input_audio_transcription.completed"
        socket.push(type=completed, item_id=key, transcript=words)


def begins(socket, key, audio=b"\0" * 48000):
    """The speech model begins a reply, and is a second of sound ahead of what is heard."""
    socket.push(type="response.created", response={"id": key})
    delta = base64.b64encode(audio).decode()
    socket.push(type="response.output_audio.delta", response_id=key, item_id="a" + key, delta=delta)


def uses(socket, key, *steps):
    socket.push(
        type="response.output_item.done",
        item={
            "type": "function_call",
            "status": "completed",
            "call_id": key,
            "name": "duck_perform",
            "arguments": json.dumps({"steps": steps}),
        },
    )


def results(socket):
    return {
        e["item"]["call_id"]: e["item"]["output"]
        for e in socket.received
        if e["type"] == "conversation.item.create" and e["item"]["type"] == "function_call_output"
    }


@run_async
async def test_the_words_of_a_request_do_not_cut_off_its_answer(sim, store, speech):
    agents = agents_of(sim)

    def cancelled():
        return [e["type"] for e in speech.received].count("response.cancel")

    async with call(Voice(agents.fleet, agents.brain, "Duck"), agents.fleet.join("owner")) as line:
        asks(speech, "q1")
        begins(speech, "r1")
        await until(lambda: bytes(32768) in line.packets)
        # The words come once the answer has begun.
        delta = "conversation.item.input_audio_transcription.delta"
        speech.push(type=delta, item_id="q1", delta="Can you walk?")
        speech.push(
            type="conversation.item.input_audio_transcription.completed",
            item_id="q1",
            transcript="Can you walk?",
        )
        await until(lambda: any(r["text"] == "Can you walk?" for r in store.recent(chat=True)))
        assert not cancelled() and {"type": "flush"} not in line.packets
        asks(speech, "q2")
        await until(lambda: {"type": "flush"} in line.packets)
        await until(cancelled)
        assert cancelled() == 1, "Talking over the duck still stops it at once"


@run_async
async def test_nothing_stops_a_tool_the_voice_called(sim, store, speech):
    agents = agents_of(sim)
    async with call(Voice(agents.fleet, agents.brain, "Duck"), agents.fleet.join("owner")) as line:
        # The voice model understood, but the other model that writes the transcript did not.
        asks(speech, "q1", "")
        begins(speech, "r1")
        uses(speech, "c1", "wait 0.5", "look down")
        speech.push(type="response.done", response={"id": "r1", "status": "completed", "output": []})
        await until(lambda: sim.show)
        asks(speech, "q2", "")
        await until(lambda: {"type": "flush"} in line.packets)
        assert sim.show, "Talking over the duck stops its words, not its move"
        await until(lambda: "c1" in results(speech))
        assert "look down" in results(speech)["c1"] and "Finished" in results(speech)["c1"]


@run_async
async def test_a_persons_request_ends_what_the_thinker_began(sim, store):
    agents = agents_of(sim)
    brain, fleet = agents.brain, agents.fleet
    owner = fleet.join("owner")

    def kit(channel):
        tools = make_tools(fleet, brain.moves, brain.firmware, owner, asyncio.Queue(), channel)
        return {t.tool_name: t for t in tools}

    store.put("agent_gestures", "on")
    # Without a loop of its own the duck falls silent, and what is asked of it after a moment is refused.
    alive = asyncio.create_task(sim.device.run())
    own = asyncio.create_task(kit("thinker")["duck_perform"](["wait 30"]))
    await until(lambda: sim.show)
    async with asyncio.timeout(3):
        turned = await kit("voice")["duck_perform"](["look left"])
        left = await own
    assert turned["status"] == "success" and "Finished look left" in turned["content"][0]["text"]
    assert left["status"] == "error" and "A person asked for something else" in left["content"][0]["text"]
    assert not sim.show

    asked = asyncio.create_task(kit("chat")["duck_perform"](["wait 1"]))
    await until(lambda: sim.show)
    refused = await kit("thinker")["duck_perform"](["look right"])
    assert refused["status"] == "error" and "Let it finish" in refused["content"][0]["text"]
    said = await kit("voice")["duck_perform"](["look right"])
    assert said["status"] == "success" and asked.done(), "The next request waits for the one before"
    assert (await asked)["status"] == "success", "Only the Thinker gives way"
    alive.cancel()


def shown(socket):
    """The pictures the speech model got, each with the words around it."""
    messages = [e["item"]["content"] for e in socket.received if e["type"] == "conversation.item.create"]
    return [parts for parts in messages if any(part["type"] == "input_image" for part in parts)]


@pytest.fixture
def watched(ctl, store, robot, monkeypatch):
    """A real duck with a camera that sees AprilTags, whose voice and chat use the same service."""
    providers.save(store, CHOICE)
    store.put("agent_camera", "on")
    robot.video = CAMERA
    monkeypatch.setattr(robot, "snapshot", chart)
    return agents_of(ctl)


@run_async_live
async def test_a_call_sees_what_the_duck_sees_before_anybody_asks(watched, store, speech):
    thinker = watched.thinker
    thinker.think("Find out who took the sock.")
    store.put_place("duck", "the couch", 1.0, 0.5)
    async with call(Voice(watched.fleet, watched.brain, "Duck"), watched.fleet.join("owner")) as line:
        await until(lambda: shown(speech))
        [parts] = shown(speech)
        words = " ".join(part.get("text", "") for part in parts)
        assert words.startswith("[CAMERA] This is what Duck sees now") and "do not answer it" in words
        assert "194 “Lane near left”" in words, "Tags come with their names"
        [picture] = [part["image_url"] for part in parts if part["type"] == "input_image"]
        assert base64.b64decode(picture.removeprefix("data:image/jpeg;base64,")).startswith(b"\xff\xd8")
        await until(lambda: any(p.get("name") == "camera" for p in line.packets if isinstance(p, dict)))
        await asyncio.sleep(0.4)
        assert not any(e["type"] == "response.create" for e in speech.received), "Nobody asked for anything"
        assert len(shown(speech)) == 1
        prompt = speech.received[0]["session"]["instructions"]
        assert "Find out who took the sock." in prompt and "Places you know: the couch." in prompt
        assert "answer at once from the newest [CAMERA] picture" in prompt
        assert "without the camera tool" in words, "It need not look a second time"
    row = store.recent()[-1]
    assert row["text"].startswith("camera · Looked: ") and "Lane near left" in row["text"]
    [part] = store.conversation()[-1]["parts"]
    assert part["images"], "Talk shows the picture that the call got"


@run_async_live
async def test_a_call_waits_for_the_first_picture_and_a_new_connection_gets_its_own(
    watched, speech, robot, monkeypatch
):
    monkeypatch.setattr(robot, "snapshot", lambda: None)
    voice = Voice(watched.fleet, watched.brain, "Duck")
    models = []
    from app import voice as module

    build = module.build

    def built(*args):
        kind, model = build(*args)
        models.append(model)
        return kind, model

    monkeypatch.setattr(module, "build", built)
    async with call(voice, watched.fleet.join("owner")):
        await asyncio.sleep(0.4)
        assert voice.active and not shown(speech), "The call does not wait for the camera"
        monkeypatch.setattr(robot, "snapshot", chart)
        await until(lambda: len(shown(speech)) == 1)
        await models[0].restart("Prompt", [], [])
        await until(lambda: len(shown(speech)) == 2)

        async def broken(content):
            raise RuntimeError("gone")

        monkeypatch.setattr(models[0], "show", broken)
        models[0].renewed()
        await asyncio.sleep(0.4)
        assert voice.active, "A picture that does not get through ends no call"


@run_async_live
@pytest.mark.parametrize("why", ["camera off", "another service", "only speaks", "simulated"])
async def test_a_picture_only_goes_where_people_agreed_to(watched, store, speech, why, monkeypatch):
    if why == "camera off":
        store.put("agent_camera", "off")
    if why == "another service":
        providers.save(store, providers.Choice("anthropic", "m", "sk-" + "x" * 40))
    if why == "simulated":
        monkeypatch.setattr(watched.fleet.first, "sim", True)
    voice, line = Voice(watched.fleet, watched.brain, "Duck"), Line()
    hear = None if why == "only speaks" else line.hear
    peer = watched.fleet.join("owner")
    task = asyncio.create_task(voice.converse(peer, hear, line.say, lambda: True))
    await until(lambda: watched.brain.calls)
    await asyncio.sleep(0.5)
    assert not shown(speech) and not task.done()
    task.cancel()
    await asyncio.gather(task, return_exceptions=True)
