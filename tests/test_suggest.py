# ruff: noqa: F811 (pytest fixtures shared with test_agents.py)
import asyncio
import base64
import json
import time
from types import SimpleNamespace

import pytest
from strands.models.model import Model

import app.agent as agent_module
from app import astra, providers, robot_thinker, suggest
from app.agent import DuckScope, make_tools
from app.fleet import DuckForm
from app.store import Store
from app.voice import Voice
from tests.conftest import brain_of, run_async
from tests.test_agents import agents_of, ask, scripted, sim, speech, until  # noqa: F401
from tests.test_fleet import another_browser, invite, join
from tests.test_live_thinker import CHOICE, READ, clip
from tests.test_server import browser, packet, pair, sign_in, websocket
from tests.test_thinker_hands import answered, called, scripted_astra, thinker  # noqa: F401
from tests.test_voice_bridge import call

HOME = {"label": "Go home", "say": "Walk back to your charger"}
WAVE = {"label": "Say hi", "say": "Say hi"}


def said(store, duck="duck"):
    return [chip["label"] for chip in store.chips().get(duck, {"items": []})["items"]]


def test_a_chip_shows_all_that_it_sends():
    assert suggest.read([{"label": " Go\n home ", "say": "Walk back to your charger"}, WAVE, "Say hi"]) == [
        HOME,
        WAVE,
    ]
    assert suggest.read([{"label": "Nap"}, {"say": "Dance"}, {"label": "\x00", "say": " "}, {}]) == [
        {"label": "Nap", "say": "Nap"},
        {"label": "Dance", "say": "Dance"},
    ]
    # Characters that nobody sees could turn the words around, or carry others along.
    smuggled = "".join(chr(0xE0000 + ord(c)) for c in "go outside")
    assert suggest.plain("Sit\u202e down\u200b\x07" + smuggled + "\ud800") == "Sit down"
    assert suggest.plain("Hallo 👩‍👧 می‌خواهم ❤️") == "Hallo 👩‍👧 می‌خواهم ❤️", "Joiners belong to what is seen"
    long = suggest.read([{"label": "a" * 200}])[0]
    assert len(long["label"]) == suggest.LABEL and long["label"].endswith("…") and long["say"] == "a" * 200
    assert suggest.read([{"label": "Read this", "say": "b" * (suggest.WORDS + 1)}]) == []
    assert len(suggest.read([str(i) for i in range(50)])) == suggest.MOST


class Counted(Model):
    """A model that answers from a list and counts how often it is asked."""

    def __init__(self, *answers):
        self.answers, self.asked = answers, []

    def get_config(self):
        return {"model_id": "m"}

    def update_config(self, **_):
        pass

    def structured_output(self, *args, **kwargs):
        raise NotImplementedError

    async def stream(self, messages, tool_specs=None, system_prompt=None, **_):
        self.asked.append(json.dumps(messages))
        words, *calls = self.answers[len(self.asked) - 1]
        yield {"messageStart": {"role": "assistant"}}
        if words:
            yield {"contentBlockStart": {"start": {}}}
            yield {"contentBlockDelta": {"delta": {"text": words}}}
            yield {"contentBlockStop": {}}
        for i, (name, args) in enumerate(calls):
            use = {"toolUseId": f"{len(self.asked)}-{i}", "name": name}
            yield {"contentBlockStart": {"start": {"toolUse": use}}}
            yield {"contentBlockDelta": {"delta": {"toolUse": {"input": json.dumps(args)}}}}
            yield {"contentBlockStop": {}}
        yield {"messageStop": {"stopReason": "tool_use" if calls else "end_turn"}}


@pytest.mark.parametrize(
    "answers",
    [
        # The answer and its chips together: the model is not asked again only to hear that they are set.
        [("I am home.", ("set_chips", {"chips": [WAVE]}))],
        # Beside another tool they ride along with a request that is needed anyway.
        [("", ("duck_status", {}), ("set_chips", {"chips": [WAVE]})), ("I am home.",)],
        # Chips before a word was said: the person still gets an answer.
        [("", ("set_chips", {"chips": [WAVE]})), ("I am home.",)],
        [("One moment. ", ("duck_status", {})), ("I am home.", ("set_chips", {"chips": [WAVE]}))],
    ],
)
@run_async
async def test_chips_come_with_the_answer_and_cost_no_request(sim, store, monkeypatch, answers):
    model = Counted(*answers)
    monkeypatch.setattr(providers, "build", lambda choice: model)
    providers.save(store, providers.Choice("openai", "m", "key"))
    brain = brain_of(sim)
    tools, reply = await ask(brain, brain.fleet.join("owner"), "Are you home?")
    assert len(model.asked) == len(answers) and reply.endswith("I am home.")
    assert said(store) == ["Say hi"]
    assert next(t for t in tools if t["name"] == "set_chips")["text"] == "On the screens now: Say hi"
    assert [r["text"] for r in store.recent(chat=True)] == ["Are you home?", reply]


@run_async
async def test_every_agent_shares_the_chips_and_telegram_leaves_them_alone(sim, store, scripted):
    agents = agents_of(sim)
    fleet, brain = agents.fleet, agents.brain
    await fleet.add(DuckForm(name="Sky"))
    peer = fleet.join("owner")
    peer.selected = ["sky"]

    async def use(tools):
        assert (await tools["set_chips"]([HOME]))["status"] == "success"

    scripted.use = use
    await ask(brain, peer, "Hello")
    assert said(store, "sky") == ["Go home"] and not said(store), "They are for the duck that is open"
    peer.selected = ["duck", "sky"]
    await ask(brain, peer, "Hello all")
    assert said(store, "") == ["Go home"], "Two ducks are the flock's screen"

    async def think(tools):
        assert (await tools["set_chips"]([WAVE], "all"))["status"] == "success"

    scripted.use = think
    await agents.worker("duck").subject.cycle()
    assert said(store) == ["Say hi"] and said(store, "") == ["Go home"], "A Thinker speaks for its own duck"

    scripted.use = None
    await ask(brain, None, "Hello", channel="telegram", speaker="Ada")
    chat, _, check, telegram = scripted.calls[:4]
    assert "set_chips" in {t.tool_name for t in chat["tools"]} & {t.tool_name for t in check["tools"]}
    assert "set_chips" not in {t.tool_name for t in telegram["tools"]}
    assert "uggestion chips" not in telegram["system_prompt"]
    prompt = agent_module.instructions(fleet, peer, "voice")
    assert "for Duck, 0 s ago: Say hi" in prompt and "for the whole flock, 0 s ago: Go home" in prompt
    # The log that agents share has room for a few deeds only. The chips are in every prompt anyway.
    assert not any("Say hi" in r["text"] for r in store.shared())
    assert any(r["kind"] == "chips" and r["duck"] == "Duck" for r in store.recent())


@run_async
async def test_who_the_chips_are_for(sim):
    fleet = brain_of(sim).fleet
    assert suggest.whose(fleet) == suggest.whose(fleet, "all") == ["duck"], "One duck has one screen"
    for name in ("Sky", "Ash"):
        await fleet.add(DuckForm(name=name))
    assert suggest.whose(fleet) == suggest.whose(fleet, "everyone") == [""]
    assert suggest.whose(fleet, "Sky and Ash") == ["sky", "ash"]
    assert suggest.whose(fleet, speaker="Sky") == ["sky"], "A duck's own voice"
    assert suggest.whose(DuckScope(fleet, fleet.get("ash")), "all") == ["ash"]
    kit = make_tools(fleet, None, None, None, None)
    tool = next(t for t in kit if t.tool_name == "set_chips")
    assert "No duck named Bob" in (await tool([WAVE], "Bob"))["content"][0]["text"]


def test_a_taken_chip_is_gone_and_old_ones_go_by_themselves(config, monkeypatch):
    store = Store(config.folder)
    store.put_chips("duck", [HOME, WAVE])
    store.put_chips("", [WAVE])
    before = store.chips()["duck"]["ts"]
    store.use_chip("Walk back to your charger")
    assert said(store) == ["Say hi"] and store.chips()["duck"]["ts"] == before
    store.use_chip("Say hi")
    assert store.chips() == {}
    store.put_chips("duck", [HOME])
    store.close()
    store = Store(config.folder)
    assert said(store) == ["Go home"], "A restart keeps them"
    now = time.time()
    monkeypatch.setattr("app.store.time", SimpleNamespace(time=lambda: now + Store.chip_seconds + 1))
    assert store.chips() == {}
    store.close()


def test_every_open_screen_gets_the_chips_and_a_person_can_clear_them(config):
    with browser(config) as client:
        sign_in(client, config)
        client.post("/api/ducks", json={"name": "Sky"})
        store = client.app.state.fleet.store

        def put(*args):
            client.portal.call(store.put_chips, *args)

        with websocket(client, config) as one, websocket(client, config) as two:
            assert packet(one, "chips") == {"type": "chips", "all": [], "ducks": {}}
            put("duck", [HOME])
            wanted = {"type": "chips", "all": [], "ducks": {"duck": [HOME]}}
            for sock in (one, two):
                assert packet(sock, "chips", lambda m: m["ducks"]) == wanted
            with websocket(client, config) as late:
                kinds = [late.receive_json()["type"] for _ in range(3)]
                assert kinds == ["flock", "chips", "state"], "They are there before the first state"
            put("", [WAVE])
            put("sky", [WAVE])
            assert client.delete("/api/chips", params={"duck": "duck"}).json()["ducks"] == {"sky": [WAVE]}
            assert packet(one, "chips", lambda m: "duck" not in m["ducks"] and not m["all"])
            put("", [WAVE])
            assert client.delete("/api/chips").json() == {
                "type": "chips",
                "all": [],
                "ducks": {"sky": [WAVE]},
            }
            assert client.delete("/api/chips", params={"duck": "nobody"}).status_code == 409
            key = client.post("/api/phones/claim", json={"code": pair(client, config)}).json()["token"]
            phone = another_browser(client, config, Authorization="Bearer " + key)
            assert phone.delete("/api/chips?duck=sky").json() == {"type": "chips", "all": [], "ducks": {}}
        put("sky", [HOME])
        client.delete("/api/ducks/sky")
        assert client.portal.call(store.chips) == {}, "They go with their duck"


def test_a_guest_neither_sees_nor_changes_the_chips(config):
    with browser(config) as client:
        sign_in(client, config)
        store = client.app.state.fleet.store
        client.portal.call(store.put_chips, "duck", [HOME])
        friend, _ = join(client, config, invite(client, ducks=["duck"]).json()["url"])
        with websocket(friend, config) as sock:
            kinds = {sock.receive_json()["type"] for _ in range(20)}
            assert kinds == {"flock", "state"}
            assert friend.delete("/api/chips?duck=duck").status_code == 403
            assert friend.post("/api/chat", json={"message": "suggest Go away"}).status_code == 403
        assert another_browser(client, config).delete("/api/chips").status_code == 401
        assert client.portal.call(said, store) == ["Go home"]


def test_short_commands_can_try_chips_without_a_model(config):
    with browser(config) as client:
        sign_in(client, config)
        store = client.app.state.fleet.store
        words = {"message": "Suggest Battery? | Go home = Walk back to your charger"}
        assert "Battery? · Go home" in client.post("/api/chat", json=words).json()["reply"]
        assert client.portal.call(store.chips)["duck"]["items"][1] == HOME
        assert "86%" in client.post("/api/chat", json={"message": "Battery?"}).json()["reply"]
        assert client.portal.call(said, store) == ["Go home"], "The one that was taken is used up"
        client.post("/api/chat", json={"message": "suggest"})
        assert client.portal.call(store.chips) == {}


@run_async
async def test_astra_gives_chips_with_its_answer_and_mostly_leaves_them(thinker, store, monkeypatch):
    store.put_chips("duck", [HOME])
    answers = (
        answered(chips=None),
        answered(chips=[{"label": "Say hi", "say": ""}]),
        answered(expression="stop", chips=[HOME]),
        answered(chips=[]),
    )
    requests = scripted_astra(monkeypatch, *([item] for answer in answers for item in (READ, answer)))

    # Without gestures, so that a turn without tools only watches.
    thinker.control.switch(False)

    async def react(hands=None):
        await robot_thinker.react(thinker, CHOICE, clip(), time.monotonic(), thinker.bridge(), hands)

    await react(thinker.hands(CHOICE))
    assert said(store) == ["Go home"] and len(requests) == 2
    for body in requests:
        assert "set_chips" not in {t.get("name") for t in body["tools"]}, "A call would cost a request"
        assert "for Duck" in body["instructions"] and "Go home" in body["instructions"]
    schema = requests[0]["text"]["format"]["schema"]
    assert schema["properties"]["chips"]["type"] == ["array", "null"] and "chips" in schema["required"]
    await react()
    assert said(store) == ["Say hi"] and "Go home" in requests[2]["instructions"]
    await react()
    assert said(store) == ["Say hi"], "Stop comes before everything else"
    await react()
    assert store.chips() == {} and len(requests) == 8
    assert astra.Reaction(expression="observe", message="Hi").chips is None


@pytest.mark.parametrize("spoke", [True, False])
@run_async
async def test_a_voice_sets_chips_without_speaking_again(sim, store, speech, spoke):
    agents = agents_of(sim)
    async with call(Voice(agents.fleet, agents.brain, "Duck"), agents.fleet.join("owner")):
        assert "set_chips" in {t["name"] for t in speech.received[0]["session"]["tools"]}
        speech.push(type="response.created", response={"id": "r1"})
        item = called("set_chips", "c1", chips=[HOME])
        words = {"type": "message", "role": "assistant"}
        words["content"] = [{"type": "output_audio", "transcript": "I am here."}]
        speech.push(type="response.output_item.done", response_id="r1", item=item)
        await until(lambda: said(store))
        speech.push(
            type="response.done",
            response={"id": "r1", "status": "completed", "output": [*([words] if spoke else []), item]},
        )

        def sent(kind):
            return [e for e in speech.received if e["type"] == kind]

        await until(lambda: any(e["item"].get("call_id") == "c1" for e in sent("conversation.item.create")))
        if not spoke:
            await until(lambda: sent("response.create"))
        # Another tool still gets its answer, and only one.
        speech.push(type="response.created", response={"id": "r2"})
        speech.push(type="response.output_item.done", item=called("duck_status", "c2"))
        speech.push(type="response.done", response={"id": "r2", "status": "completed", "output": []})
        await until(lambda: len(sent("response.create")) == 1 + (not spoke))
    assert said(store) == ["Go home"]


@pytest.mark.parametrize(
    ("answers", "asked"),
    [
        # It nods beside its words, and that is all there is to say.
        ([("I am home.", ("duck_look", {"yaw": 20}), ("duck_light", {"color": "green"}))], 1),
        # What failed has to be told.
        ([("Listen! ", ("duck_sound", {"sound": "moo"})), ("That did not work.",)], 2),
        # A gesture before a word was said: the person still gets an answer.
        ([("", ("duck_look", {"yaw": 20})), ("I am home.",)], 2),
        # What it finds out is worth an answer.
        ([("Let me see. ", ("duck_look", {"yaw": 20}), ("duck_status", {})), ("I am fine.",)], 2),
    ],
)
@run_async
async def test_a_gesture_beside_the_words_costs_no_request(sim, store, monkeypatch, answers, asked):
    model = Counted(*answers)
    monkeypatch.setattr(providers, "build", lambda choice: model)
    providers.save(store, providers.Choice("openai", "m", "key"))
    brain = brain_of(sim)
    tools, reply = await ask(brain, brain.fleet.join("owner"), "Are you home?")
    assert len(model.asked) == asked and reply == "".join(words for words, *_ in answers)
    assert len(tools) == sum(len(calls) for _, *calls in answers)


@pytest.mark.parametrize(
    ("spoke", "sound", "again"), [(True, "coo", 0), (True, "moo", 1), (False, "coo", 1)]
)
@run_async
async def test_a_voice_does_not_talk_about_its_own_gesture(sim, store, speech, spoke, sound, again):
    agents = agents_of(sim)

    def sent(kind):
        return [e for e in speech.received if e["type"] == kind]

    async with call(Voice(agents.fleet, agents.brain, "Duck"), agents.fleet.join("owner")):
        speech.push(type="response.created", response={"id": "r1"})
        if spoke:
            silence = base64.b64encode(bytes(480)).decode()
            speech.push(
                type="response.output_audio.delta",
                response_id="r1",
                item_id="a1",
                content_index=0,
                delta=silence,
            )
        speech.push(
            type="response.output_item.done", response_id="r1", item=called("duck_sound", "c1", sound=sound)
        )
        speech.push(type="response.done", response={"id": "r1", "status": "completed", "output": []})
        await until(lambda: any(e["item"].get("call_id") == "c1" for e in sent("conversation.item.create")))
        await asyncio.sleep(2)
        assert len(sent("response.create")) == again
