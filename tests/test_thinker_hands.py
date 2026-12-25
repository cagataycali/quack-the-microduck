import asyncio
import itertools
import json
import time
from contextlib import asynccontextmanager
from types import SimpleNamespace

import httpx
import openai
import pytest

from app import astra, providers, robot_thinker, voice_bridge
from app.agents import Agents
from app.protocol import Refused
from tests.conftest import brain_of, run_async
from tests.tag_chart import CAMERA, chart
from tests.test_live_thinker import CHOICE, MODEL, READ, clip


def called(name, key, **args):
    return {
        "type": "function_call",
        "id": "fc_" + key,
        "call_id": key,
        "name": name,
        "arguments": json.dumps(args),
        "status": "completed",
    }


def answered(expression="observe", message="I looked left.", **more):
    text = json.dumps({"expression": expression, "message": message, **more})
    return {
        "type": "message",
        "id": "msg",
        "status": "completed",
        "role": "assistant",
        "content": [{"type": "output_text", "text": text, "annotations": []}],
    }


def scripted_astra(monkeypatch, *turns):
    """Astra answers with these output items, one list per request. The last one repeats."""
    requests = []

    def reply(request):
        requests.append(json.loads(request.content))
        output = turns[min(len(requests), len(turns)) - 1]
        body = {"id": "r", "status": "completed", "object": "response", "model": MODEL, "output": output}
        return httpx.Response(200, json=body)

    original = openai.AsyncOpenAI
    transport = httpx.MockTransport(reply)
    monkeypatch.setattr(
        openai, "AsyncOpenAI", lambda **o: original(**o, http_client=httpx.AsyncClient(transport=transport))
    )
    return requests


@pytest.fixture
def thinker(ctl, store, robot, monkeypatch):
    providers.save(store, CHOICE)
    ctl.switch(True)
    for key in ("agent_gestures", "agent_camera"):
        store.put(key, "on")
    for key in ("gestures", "senses"):
        store.put("thinker:duck." + key, "on")
    robot.last_state = robot.last_health = time.monotonic()
    count = itertools.count()
    monkeypatch.setattr(robot, "snapshot", lambda: b"image %d" % next(count))
    brain = brain_of(ctl)
    subject = Agents(brain.fleet, brain).thinker
    link = Microphone()
    monkeypatch.setattr(subject, "bridge", lambda: link)
    return subject


class Microphone:
    @asynccontextmanager
    async def listen_for_thinker(self):
        yield self

    async def get(self):
        await asyncio.sleep(0.005)
        return astra.RATE, bytes(astra.PCM_BYTES)


def outputs(request):
    return {i["call_id"]: i["output"] for i in request["input"] if i.get("type") == "function_call_output"}


@run_async
async def test_a_turn_works_the_tools_after_it_watched_the_clip(thinker, ctl, robot, store, monkeypatch):
    look = called("duck_look", "look", yaw=20)
    requests = scripted_astra(
        monkeypatch, [look], [READ], [{**look, "call_id": "again"}, called("nothing", "odd")], [answered()]
    )
    hands = thinker.hands(CHOICE)
    assert not ctl.peers
    await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), thinker.bridge(), hands)
    offered = {t.get("name", t["type"]) for t in requests[0]["tools"]}
    assert {
        "video_read",
        "duck_perform",
        "duck_go_to",
        "duck_map",
        "duck_remember",
        "duck_get_up",
    } <= offered
    assert (
        "is asked" not in requests[0]["instructions"] and "do it now" in requests[0]["instructions"].lower()
    )
    results = outputs(requests[-1])
    assert "Read the clip" in results["look"][0]["text"], "It acts on what it saw, so it watches first"
    assert "Unknown tool" in results["odd"][0]["text"]
    moves = [method for method, _ in robot.sent if method == "robot.head"]
    assert moves, results
    row = store.thoughts(1)[-1]
    assert row["text"] == "I looked left."
    assert not ctl.peers


@run_async
async def test_tools_refuse_without_permission_or_after_someone_took_over(thinker, ctl, robot, store):
    store.put("thinker:duck.gestures", "off")
    hands = thinker.hands(CHOICE)
    refused = await hands.call(called("duck_look", "a", yaw=20))
    assert "gestures are off" in refused["output"][0]["text"]
    hands.close()
    store.put("thinker:duck.gestures", "on")
    hands = thinker.hands(CHOICE)
    await ctl.stop("operator")
    refused = await hands.call(called("duck_look", "b", yaw=20))
    assert "pressed Stop" in refused["output"][0]["text"]
    hands.close()
    assert not [method for method, _ in robot.sent if method == "robot.head"]


@run_async
async def test_calling_tools_without_watching_ends(thinker, monkeypatch):
    requests = scripted_astra(monkeypatch, [called("duck_look", "look", yaw=20)])
    hands = thinker.hands(CHOICE)
    with pytest.raises(Refused, match="too many reads"):
        await astra.react(CHOICE, clip(), ["observe"], [], "Duck", hands=hands)
    assert len(requests) == 5 and not hands.used


@run_async
async def test_it_keeps_watching_while_its_tools_are_busy(thinker, ctl, store, monkeypatch):
    monkeypatch.setattr(astra, "SAMPLES", 2)
    monkeypatch.setattr(astra, "SECONDS", 0)
    release, seen = asyncio.Event(), []

    async def react(choice, clip, expressions, previous, duck, *, aloud, hands, doing, notes, offered):
        seen.append((hands, doing))
        if len(seen) == 1:
            hands.used = True
            hands.running["go"] = 'duck_go_to {"place": "the couch"}'
            await release.wait()
            del hands.running["go"]
            return astra.Reaction(expression="observe", message="I am at the couch."), 16
        if len(seen) == 2:
            raise Refused("Astra returned an empty reply.")
        if len(seen) == 3:
            return astra.Reaction(expression="stop", message="You said stop."), 16
        await asyncio.sleep(0.01)
        return astra.Reaction(expression="observe", message="Quiet."), 16

    monkeypatch.setattr(astra, "react", react)
    epoch = ctl.epoch
    job = asyncio.create_task(robot_thinker.observe(thinker, lambda: None))
    try:
        async with asyncio.timeout(5):
            while len(seen) < 4:
                await asyncio.sleep(0.005)
        assert seen[0][0] and not seen[0][1]
        assert all(hands is None and "the couch" in doing for hands, doing in seen[1:4])
        assert not job.done(), "One failed look does not end what the duck is doing"
        assert ctl.epoch > epoch, "It heard stop while it was walking"
        release.set()
        async with asyncio.timeout(5):
            while "I am at the couch." not in {r["text"] for r in store.thoughts(50)} or not seen[-1][0]:
                await asyncio.sleep(0.005)
    finally:
        job.cancel()
        await asyncio.gather(job, return_exceptions=True)
    assert not thinker.thinking


@run_async
async def test_the_thinker_knows_the_tags_in_its_film_by_name(thinker, robot, monkeypatch):
    """A tag in a film of small pictures is too small for a model to read."""
    robot.video = CAMERA
    requests = scripted_astra(monkeypatch, [READ], [answered()])
    film = clip()
    film.frames[-1] = chart()
    await robot_thinker.react(
        thinker, CHOICE, film, time.monotonic(), thinker.bridge(), thinker.hands(CHOICE)
    )
    assert "In the last picture: AprilTags: 194 “Lane near left”" in json.dumps(
        requests[0]["input"], ensure_ascii=False
    )


class Room(Microphone):
    """A microphone on the test's clock. Each quarter of a second of its sound has a number."""

    def __init__(self):
        self.at = 0

    async def get(self):
        await asyncio.sleep(1 / astra.FPS)
        self.at += 1
        return astra.RATE, self.at.to_bytes(2, "little") * (astra.PCM_BYTES // 2)


def quarters(clip):
    return [
        int.from_bytes(clip.audio[i : i + 2], "little") for i in range(0, len(clip.audio), astra.PCM_BYTES)
    ]


@asynccontextmanager
async def watching(thinker, monkeypatch, *, takes=7.0, answer=None):
    """The Thinker at its camera and microphone, with a model that needs `takes` seconds for a turn."""
    clips, moments, room = [], [], Room()

    async def react(choice, clip, *args, hands, **_):
        clips.append(clip)
        moments.append(hands.moment if hands else "")
        await asyncio.sleep(takes)
        return astra.Reaction(expression="observe", message="", **(answer or {})), 16

    monkeypatch.setattr(thinker, "bridge", lambda: room)
    monkeypatch.setattr(astra, "react", react)
    job = asyncio.create_task(robot_thinker.observe(thinker, lambda: None))
    try:
        yield clips, moments, job
    finally:
        job.cancel()
        await asyncio.gather(job, return_exceptions=True)


@run_async
@pytest.mark.parametrize("takes", [2.0, 7.0, 15.0])
async def test_no_word_falls_between_two_turns(thinker, robot, monkeypatch, takes):
    async with watching(thinker, monkeypatch, takes=takes) as (clips, _, job):
        await asyncio.sleep(60)
        assert not job.done() and len(clips) > 3
        heard = [n for clip in clips for n in quarters(clip)]
        assert heard == list(range(1, len(heard) + 1)), "Each moment is heard once, and none is left out"
        assert all(len(clip.frames) == len(quarters(clip)) == clip.seconds * astra.FPS for clip in clips)
        assert len(clips[0].frames) == astra.SAMPLES and clips[1].seconds >= max(4, takes - 1)


def test_a_longer_clip_does_not_cost_more_pictures():
    def pictures(seconds):
        fps = float(astra.Clip([], b"", seconds).reading.split(" at ")[1].split()[0])
        return seconds * fps

    assert astra.Clip([], b"").reading == "Read 0–4 seconds at 4 fps with audio."
    assert all(pictures(seconds) <= astra.SAMPLES + 1 for seconds in (4, 6.5, 7.25, 12, 16))
    assert astra.Clip([], b"", 20).reading == "Read 0–20 seconds at 1 fps with audio."


@run_async
async def test_it_listens_on_while_the_camera_pauses(thinker, robot, monkeypatch):
    async with watching(thinker, monkeypatch) as (clips, moments, job):
        await asyncio.sleep(12)
        fresh, asked = robot.snapshot, len(clips)
        monkeypatch.setattr(robot, "snapshot", lambda: None)
        await asyncio.sleep(8)
        assert not job.done() and len(clips) > asked
        assert "Your camera has had no new picture for" in moments[-1]
        monkeypatch.setattr(robot, "snapshot", fresh)
        await asyncio.sleep(8)
        assert "no new picture" not in moments[-1]
        heard = [n for clip in clips for n in quarters(clip)]
        assert heard == list(range(1, len(heard) + 1))
        monkeypatch.setattr(robot, "snapshot", lambda: None)
        await asyncio.sleep(robot_thinker.PATIENCE + 1)
        with pytest.raises(Refused, match="Lost the duck camera"):
            await job


@run_async
async def test_what_people_say_is_written_down_once_and_known_in_the_next_turn(thinker, store, monkeypatch):
    thinker.devices = SimpleNamespace(can_speak=lambda _: True, speak=lambda *_: None)
    words = "Can you find my sock?"
    say = called("voice_say", "say", text="On my way!", heard=words)
    requests = scripted_astra(
        monkeypatch,
        [READ],
        [say],
        [called("duck_status", "how")],
        [answered("observe", "", heard=words + " Please.", plan="Find the sock.")],
        [READ],
        [answered("observe", "", heard="", plan="Look below the couch.")],
        [READ],
        [answered("stop", "", heard="Stop now!", plan="")],
        [READ],
        [answered("observe", "", heard="")],
    )

    async def turn():
        link, hands = thinker.bridge(), thinker.hands(CHOICE)
        await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), link, hands)

    def talk():
        return [r["text"] for r in store.conversation() if r["channel"] == "voice" and r["kind"] == "user"]

    await turn()
    schema = requests[0]["text"]["format"]["schema"]
    assert next(iter(schema["properties"])) == "heard" and voice_bridge.HEARD in requests[0]["instructions"]
    assert talk() == [words], "One turn hears its clip once, and Talk shows it"
    told = json.dumps(outputs(requests[3])["how"], ensure_ascii=False)
    assert words not in told, "It does not hear of its own note as news"
    store.add("agent", "reply", "On my way!", "voice", "Duck")
    await turn()
    opening = requests[4]["input"][0]["content"][1]["text"]
    assert f"a person talking to you: {words}" in opening and "you, out loud: On my way!" in opening
    assert opening.endswith("Then live this moment.") and "Find the sock." in opening
    await turn()
    opening = requests[6]["input"][0]["content"][1]["text"]
    before, now = opening.split("What you told yourself at the end of your last turn")
    assert "What you told yourself before, oldest first:" in before and "Find the sock." in before
    assert "Look below the couch." in now
    assert talk() == [words, "Stop now!"]
    await turn()
    opening = requests[8]["input"][0]["content"][1]["text"]
    assert "sock." not in opening and "couch" not in opening, "Stop ends what it was up to as well"


@run_async
async def test_a_call_writes_down_what_people_say_itself(thinker, store, monkeypatch):
    thinker.brain.calls["Duck"] = SimpleNamespace(hears=True)
    requests = scripted_astra(monkeypatch, [READ], [answered("observe", "")])
    link, hands = thinker.bridge(), thinker.hands(CHOICE)
    await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), link, hands)
    assert "heard" not in requests[0]["text"]["format"]["schema"]["properties"]
    await hands.kit["voice_say"]("Hello!", heard="Hi duck")
    assert not [r for r in store.conversation() if r["kind"] == "user"]


def why(*texts):
    return {
        "type": "reasoning",
        "id": "rs",
        "summary": [{"type": "summary_text", "text": text} for text in texts],
        "encrypted_content": "sealed",
    }


@run_async
async def test_people_see_how_it_came_to_what_it_does(thinker, store, monkeypatch):
    requests = scripted_astra(
        monkeypatch,
        [why("**Watching the clip**\n\nSomebody waves."), READ],
        [why("I wave back."), answered("observe", "Hello you!", plan="Stay with them.")],
        [READ],
        [answered("observe", "", plan="See what they do next.")],
    )
    link = thinker.bridge()
    for _ in range(2):
        await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), link, thinker.hands(CHOICE))
    assert all(r["reasoning"]["summary"] == "auto" for r in requests)
    how = "**Watching the clip**\n\nSomebody waves.\n\nI wave back."
    [row] = [r for r in store.conversation() if r["channel"] == "thinker"]
    assert row["text"] == "Hello you!" and row["parts"] == [
        {"type": "reasoning", "text": "**Watching the clip**\n\nSomebody waves."},
        {"type": "reasoning", "text": "I wave back."},
        {"type": "text", "text": "Hello you!"},
    ]
    seen = [(m["plan"], m["reasoning"]) for m in thinker.musings()]
    assert seen == [("Stay with them.", how), ("See what they do next.", "")]
    first, second = thinker.turns_after(0)
    assert first["row"] == row["id"] and first["over"] and first["parts"][1:] == row["parts"]
    assert not second["row"], "A quiet turn shows in Talk too, without a line in the log"
    assert [p["type"] for p in second["parts"]] == ["frames"]
    [image] = second["parts"][0]["images"]
    assert store.glimpses.get(image["key"])[2] == clip().frames[-1], "People see what it saw"
    assert not store.frames.items, "What it sees pushes no picture out of the chat"
    assert thinker.turns_after(first["id"]) == [second]
    assert "Somebody waves" not in str(store.shared()), (
        "Other agents get what it wrote, not how it came to it"
    )


@pytest.mark.parametrize("refusal", ["summary", "other"])
@run_async
async def test_an_account_without_summaries_still_has_a_thinker(thinker, monkeypatch, refusal):
    monkeypatch.setattr(providers, "silent", {})
    bodies = []

    def reply(request):
        bodies.append(body := json.loads(request.content))
        if "summary" in body["reasoning"]:
            why = "Your organization must be verified to generate reasoning summaries."
            error = {"message": why if refusal == "summary" else "The input is too long.", "param": "x"}
            return httpx.Response(400, json={"error": error})
        output = [READ] if len(body["input"]) == 1 else [answered("observe", "", plan="Go on.")]
        answer = {"id": "r", "status": "completed", "object": "response", "model": MODEL, "output": output}
        return httpx.Response(200, json=answer)

    original, transport = openai.AsyncOpenAI, httpx.MockTransport(reply)
    monkeypatch.setattr(
        openai, "AsyncOpenAI", lambda **o: original(**o, http_client=httpx.AsyncClient(transport=transport))
    )

    async def turn():
        hands = thinker.hands(CHOICE)
        await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), thinker.bridge(), hands)

    if refusal == "other":
        with pytest.raises(Refused):
            await turn()
        assert len(bodies) == 1, "Any other refusal is not asked twice"
        return
    await turn()
    assert ["summary" in b["reasoning"] for b in bodies] == [True, False, False], "It is refused once"
    assert [m["plan"] for m in thinker.musings()] == ["Go on."]


@run_async
async def test_people_watch_a_turn_while_it_goes_on(thinker, robot, store, monkeypatch):
    monkeypatch.setattr(thinker.control, "frames", lambda seconds=0: [chart()])
    scripted_astra(
        monkeypatch,
        [why("What is over there?"), READ],
        [called("duck_camera", "see"), called("duck_look", "turn", yaw=20)],
        [why("A sock!"), answered("observe", "", voice_say="Aha, a sock!", plan="Go and get it.")],
    )
    hands, stages = thinker.hands(CHOICE), []
    monkeypatch.setattr(hands, "shown", lambda: (thinker.bump(), stages.append(thinker.turns_after(0)[-1])))
    monkeypatch.setattr(thinker, "outlet", lambda: "alone")
    monkeypatch.setattr(thinker, "speak", lambda text: None)
    await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), thinker.bridge(), hands)
    kinds = [[p["type"] for p in stage["parts"]] for stage in stages]
    assert kinds[0] == ["frames", "reasoning"] and kinds[1] == ["frames", "reasoning", "tool_start"]
    assert not any(stage["over"] for stage in stages)
    [turn] = thinker.turns_after(0)
    assert turn["over"] and turn["plan"] == "Go and get it."
    told = [(p["type"], p.get("name") or p.get("text")) for p in turn["parts"][1:]]
    assert told == [
        ("reasoning", "What is over there?"),
        ("tool", "camera"),
        ("tool", "look"),
        ("reasoning", "A sock!"),
        ("tool", "voice_say"),
    ]
    [picture] = turn["parts"][2]["images"]
    assert store.glimpses.get(picture["key"]), "The pictures of its tools are there to look at"
    assert turn["parts"][-1]["text"] == "Aha, a sock!"


@run_async
async def test_a_turn_that_came_to_nothing_leaves_no_trace(thinker, monkeypatch):
    async def failed(*_, **__):
        raise Refused("OpenAI is limiting requests, or the account is out of credit.")

    monkeypatch.setattr(astra, "react", failed)
    before = thinker.turns
    with pytest.raises(Refused):
        await robot_thinker.react(
            thinker, CHOICE, clip(), time.monotonic(), thinker.bridge(), thinker.hands(CHOICE)
        )
    assert not thinker.mind and thinker.turns > before


@run_async
async def test_its_own_stop_is_nobody_elses(thinker, store, monkeypatch):
    scripted_astra(
        monkeypatch, [READ], [answered("stop", "")], [READ], [answered("stop", "", heard="Stop it, duck!")]
    )

    async def turn():
        hands = thinker.hands(CHOICE)
        await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), thinker.bridge(), hands)

    await turn()
    assert (
        any(r["kind"] == "stop" for r in store.recent()) and "Someone stopped you" not in thinker.moment()
    )
    await turn()
    assert "Someone stopped you" in thinker.moment(), "Somebody said so"


@run_async
async def test_it_knows_how_long_nobody_saw_or_heard_anything_of_it(thinker, store, monkeypatch):
    monkeypatch.setattr(thinker, "outlet", lambda: "alone")
    assert "You have not said anything out loud for a long time." in thinker.moment()
    store.add("thinker", "tool", "voice_say · Hello!", "thinker", "Duck")
    store.add("thinker", "tool", "light · blue", "thinker", "Duck")
    store.add("agent", "reply", "Hi, I am Sky.", "voice", "Sky")
    assert not thinker.pace(), "A moment ago needs no words"
    store.db.execute("UPDATE activity SET ts=ts-240 WHERE duck='Duck'")
    assert thinker.pace() == [
        "You have not said anything out loud for 4 min.",
        "You have not shown anything with your body for 4 min.",
    ]
    store.add("thinker", "tool", "recall · 3 notes", "thinker", "Duck")
    store.add("agent", "reply", "Hello again!", "voice", "Duck")
    assert thinker.pace() == ["You have not shown anything with your body for 4 min."]


@run_async
async def test_it_knows_its_posture_and_how_long_it_stood_around(thinker, ctl, robot):
    def now():
        return " ".join(thinker.situation())

    robot.policies = {**robot.policies, "sitting": True}
    robot.state = {**robot.state, "odom": {"position": [0.0, 0.0, 0.1], "yaw": 0.0}}
    assert "You are sitting." in now() and "at this spot" not in now()
    robot.policies = {**robot.policies, "sitting": False}
    await asyncio.sleep(180)
    robot.state = {**robot.state, "odom": {"position": [0.05, 0.0, 0.1], "yaw": 1.0}}
    assert "You are on your feet. You have been at this spot for 3 min." in now(), "Turning is no walk"
    robot.state = {**robot.state, "odom": {"position": [0.6, 0.0, 0.1], "yaw": 1.0}}
    assert "at this spot" not in now()
    robot.state = {**robot.state, "safety": {**(robot.state.get("safety") or {}), "picked_up": True}}
    assert "Somebody is holding you in their hands." in now()
