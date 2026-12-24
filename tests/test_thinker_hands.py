import asyncio
import itertools
import json
import time
from contextlib import asynccontextmanager

import httpx
import openai
import pytest

from app import astra, providers, robot_thinker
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
