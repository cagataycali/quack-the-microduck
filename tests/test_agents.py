import asyncio
import base64
import json
import sqlite3
import time
from dataclasses import replace

import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

import app.agent as agent_module
from app import memory, providers
from app.agent import DuckScope, LocalCommands, build_agent
from app.agents import Agents, Service
from app.control import Command, Controller
from app.protocol import Refused
from app.sim import Simulator
from app.store import Store
from app.voice import Hangup, VoiceChoice
from tests.conftest import brain_of, run_async
from tests.standins import TOKEN, FakeSpeech, FakeTelegram
from tests.test_server import browser, packet, sign_in, websocket

SECRET = "sk-test-secret-value"


async def ask(brain, peer, text, **kwargs):
    events = [e async for e in brain.turn(peer, text, **kwargs)]
    return [e for e in events if e["type"] == "tool"], "".join(
        e["text"] for e in events if e["type"] == "text"
    )


async def until(check):
    async with asyncio.timeout(4):
        while not check():
            await asyncio.sleep(0.005)


@pytest.fixture
def sim(config, store):
    return Controller(config, Simulator(), store)


def agents_of(control):
    brain = brain_of(control)
    return Agents(brain.fleet, brain)


class Scripted:
    calls = []
    reply = "All quiet here."
    use = None

    def __init__(self, **kwargs):
        self.kwargs = kwargs

    async def stream_async(self, prompt):
        Scripted.calls.append({**self.kwargs, "prompt": prompt})
        if Scripted.use:
            tools = {t.tool_name: t for t in self.kwargs["tools"]}
            await Scripted.use(tools)
        yield {"data": Scripted.reply}


@pytest.fixture
def scripted(monkeypatch, store):
    Scripted.calls, Scripted.use, Scripted.reply = [], None, "All quiet here."
    monkeypatch.setattr(agent_module, "Agent", Scripted)
    monkeypatch.setattr(providers, "build", lambda choice: object())
    providers.save(store, providers.Choice("openai", "m", SECRET))
    return Scripted


@run_async
async def test_telegram_splits_long_replies_and_captions_without_loss(sim, monkeypatch):
    telegram = agents_of(sim).telegram
    sent = []

    async def send(method, **fields):
        sent.append(fields["caption"] if method == "sendPhoto" else fields["text"])

    monkeypatch.setattr(telegram, "call", send)
    reply = "🐣 Looking for ducks. " * 900
    await telegram.send_frame(1, b"frame", reply)
    assert len(sent) > 2 and "".join(sent) == reply
    assert len(sent[0]) <= 1000 and all(0 < len(msg) <= 4000 for msg in sent)


def test_old_database_gains_channels(config):
    store = Store(config.folder)
    path = store.db.execute("PRAGMA database_list").fetchone()["file"]
    store.close()
    db = sqlite3.connect(path)
    db.executescript("""DROP TABLE activity; DROP TABLE notes;
        CREATE TABLE activity (id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL NOT NULL, actor TEXT NOT NULL,
            kind TEXT NOT NULL, text TEXT NOT NULL);
        INSERT INTO activity(ts, actor, kind, text) VALUES (1, 'operator', 'user', 'From before');""")
    db.commit()
    db.close()
    for _ in range(2):
        store = Store(config.folder)
        assert (
            store.recent(chat=True)[0]["channel"] == "chat" and store.last_chat == 1 and store.notes() == []
        )
        store.close()


@run_async
async def test_local_commands_share_notes(sim, store):
    brain = brain_of(sim)
    peer = brain.fleet.join("owner")
    tools, _ = await ask(brain, peer, "Remember that Ada waters the plants")
    assert tools[0]["ok"] and store.notes()[0]["text"] == "Ada waters the plants"
    await ask(brain, peer, "remember ada waters the plants")
    assert len(store.notes()) == 1
    _, reply = await ask(brain, peer, "What do you remember?")
    assert "Ada waters the plants" in reply and "Recent conversation" not in reply
    assert LocalCommands(brain.fleet).intent("stop") == ("duck_stop", {"name": ""})


def test_notes_are_searched(store):
    keys = [
        store.add_note(text) for text in ("Ada likes tea", "The charger is in the hall", "Tea is at four")
    ]
    assert [n["id"] for n in memory.search(store, "ada tea")] == [keys[0], keys[2]]
    assert memory.search(store, "bicycle") == []
    assert store.remove_note(keys[0]) and not store.remove_note(keys[0])


@run_async
async def test_channels_share_context_but_keep_their_own_thread(sim, store, scripted):
    store.add("Ada", "user", "I am bringing cake at noon", "telegram")
    store.add("agent", "reply", "Lovely, see you then", "telegram")
    store.add("operator", "user", "Earlier question")
    store.add("agent", "reply", "Earlier answer")
    store.add("thinker", "thought", "PRIVATE-THOUGHT", "thinker")
    store.add_note("Ada is the owner's sister")
    await ask(brain_of(sim), None, "What is new?")
    call = scripted.calls[0]
    assert [m["content"][0]["text"] for m in call["messages"]] == ["Earlier question", "Earlier answer"]
    prompt = call["system_prompt"]
    assert "Ada: I am bringing cake" in prompt and "owner's sister" in prompt
    assert "PRIVATE-THOUGHT" not in prompt and "Earlier question" not in prompt and SECRET not in prompt


@run_async
async def test_agents_need_no_dashboard_only_motion(ctl, store, robot):
    store.put("agent_gestures", "on")
    brain = brain_of(ctl)
    tools, _ = await ask(brain, None, "Chirp", channel="telegram")
    assert not tools[0]["ok"] and "Motion is switched off" in tools[0]["text"] and not robot.sent
    ctl.switch(True)
    robot.last_state = time.monotonic()
    tools, _ = await ask(brain, None, "Chirp", channel="telegram")
    assert tools[0]["ok"] and robot.sent == [("robot.sound", {"tag": "chirp"})]
    await ctl.stop("operator")
    robot.last_state = time.monotonic()
    tools, _ = await ask(brain, None, "Look left", channel="telegram")
    assert tools[0]["ok"] and robot.sent[-1][0] == "robot.head", "A request after Stop counts again"
    await ctl.stop("operator", release=True)
    tools, _ = await ask(brain, None, "Look left", channel="telegram")
    assert not tools[0]["ok"]


@run_async
async def test_remote_turn_in_simulation_leaves_no_peer_behind(sim):
    tools, _ = await ask(brain_of(sim), None, "Chirp", channel="telegram")
    assert tools[0]["ok"] and not sim.peers


@run_async
async def test_camera_tool_needs_the_switch_and_reviews_recent_frames(ctl, store, robot, scripted):
    brain = brain_of(ctl)

    async def names():
        built = await build_agent(brain.fleet, brain.moves, brain.firmware, None, asyncio.Queue(), [])
        return {t.tool_name: t for t in built.kwargs["tools"]}

    robot.frame, robot.frame_time = b"\xff\xd8now", time.monotonic()
    assert "duck_camera" not in await names()
    ctl.remember_frame()
    assert not ctl.film
    store.put("agent_camera", "on")
    for number in range(8):
        ctl.film.append((time.monotonic() - 4 + number / 2, b"\xff\xd8old%d" % number))
    ctl.film.append((time.monotonic() - 60, b"\xff\xd8ancient"))
    seen = await (await names())["duck_camera"](seconds=5)
    images = [c["image"]["source"]["bytes"] for c in seen["content"] if "image" in c]
    assert 2 < len(images) <= 5 and images[-1] == robot.frame and b"\xff\xd8ancient" not in images
    assert "xd8" not in repr(store.recent())
    store.put("agent_camera", "off")
    ctl.remember_frame()
    assert not ctl.film


@run_async
async def test_telegram_pairing_conversation_and_stop(sim, store, monkeypatch):
    api = FakeTelegram(monkeypatch.setattr)
    agents = agents_of(sim)
    bot, service = agents.telegram, agents.services["telegram"]
    task = asyncio.create_task(service.supervise())
    try:
        with pytest.raises(Refused, match="BotFather"):
            bot.change_token("not a token")
        bot.change_token(TOKEN)
        service.switch(True)
        await until(lambda: service.state == "on" and bot.username)
        api.message(7, "/start")
        api.message(7, "status")
        api.message(7, "/start wrong-code")
        first = bot.invite()["url"]
        code = first.split("start=")[1]
        assert first.startswith("https://t.me/test_duck_bot?start=")
        api.message(5, f"/start {code}", chat="group")
        await until(lambda: store.get("telegram.offset") == "5")
        assert api.texts() == [] and bot.people() == [], "Strangers and groups get no answer"
        api.message(5, f"/start {code}")
        api.message(7, f"/start {code}")
        await until(lambda: store.get("telegram.offset") == "7")
        assert bot.people() == [{"id": 5, "name": "Person5"}] and api.texts(7) == []
        api.message(5, "battery?")
        await until(lambda: len(api.texts(5)) == 2)
        assert "%" in api.texts(5)[1]
        assert [(r["actor"], r["channel"]) for r in store.recent(chat=True)] == [
            ("Person5", "telegram"),
            ("agent", "telegram"),
        ]
        api.message(5, "Chirp", age=600)
        await until(lambda: len(api.texts(5)) == 3)
        assert "offline" in api.texts(5)[2]
        api.message(5, "/photo")
        await until(lambda: len(api.texts(5)) == 4)
        assert "no camera" in api.texts(5)[3]
        epoch = sim.epoch
        api.message(5, "Stop!", age=600)
        await until(lambda: len(api.texts(5)) == 5)
        assert sim.epoch == epoch + 1 and any(
            r["actor"] == "Person5" and r["kind"] == "stop" for r in store.recent()
        )
        api.message(5, "/clear")
        await until(lambda: len(api.texts(5)) == 6)
        assert agent_module.talk(store.shared()) == []
        assert bot.remove(5) and not bot.remove(5)
        api.message(5, "battery?")
        await until(lambda: store.get("telegram.offset") == str(api.number + 1))
        await asyncio.sleep(0.02)
        assert len(api.texts(5)) == 6
        assert TOKEN not in repr(store.recent()) + json.dumps(agents.describe())
    finally:
        task.cancel()
        await asyncio.gather(task, return_exceptions=True)


@run_async
async def test_telegram_stop_never_waits_for_a_command(sim, store, monkeypatch):
    api = FakeTelegram(monkeypatch.setattr)
    agents = agents_of(sim)
    bot, awake = agents.telegram, asyncio.Event()

    async def asleep(controls, camera=False):
        await awake.wait()

    monkeypatch.setattr(bot.fleet, "wake", asleep)
    bot.change_token(TOKEN)
    bot.keep([{"id": 5, "name": "Ada"}])
    epoch = sim.epoch
    api.message(5, "/status")
    api.message(5, "/stop")
    task = asyncio.create_task(bot.run(lambda: None))
    try:
        await until(lambda: api.texts(5))
        assert sim.epoch == epoch + 1 and "%" not in api.texts(5)[0], "The duck still wakes up for /status"
        awake.set()
        await until(lambda: len(api.texts(5)) == 2)
        assert "%" in api.texts(5)[1]
        api.fail["sendMessage"] = 403
        api.message(5, "/help")
        await until(lambda: any("blocked the bot" in r["text"] for r in store.recent()))
        assert not task.done(), "One person who blocked the bot does not end it for the others"
    finally:
        task.cancel()
        await asyncio.gather(task, return_exceptions=True)


@run_async
async def test_people_are_allowed_on_telegram_by_their_number(sim, store, monkeypatch):
    api = FakeTelegram(monkeypatch.setattr)
    agents = agents_of(sim)
    bot = agents.telegram
    with pytest.raises(Refused, match="token"):
        bot.allow(7)
    bot.change_token(TOKEN)
    task = asyncio.create_task(bot.run(lambda: None))

    def shown(what):
        return agents.describe()["telegram"][what]

    try:
        await until(lambda: bot.username)
        for user in (1, 2, 3, 4, 7, 8, 7):
            api.message(user, "Let me in")
        await until(lambda: store.get("telegram.offset") == "8")
        strangers = [person["id"] for person in shown("strangers")]
        assert strangers == [7, 8, 4, 3, 2] and not api.sent[2:], (
            "The newest first, and nobody gets an answer"
        )
        assert not any("Let me in" in row["text"] for row in store.recent())

        # A friend comes first, and is not the owner for that.
        bot.allow(7)
        assert shown("people") == [{"id": 7, "name": "7", "owner": False}]
        assert 7 not in [person["id"] for person in shown("strangers")]
        assert not store.telegram_owner() and not agents.thinker.reach()
        api.message(7, "battery?")
        await until(lambda: len(api.texts(7)) == 1)
        assert "%" in api.texts(7)[0]
        assert shown("people")[0]["name"] == "Person7", "Telegram says who it is with the first message"

        bot.allow(5, "  Cem  ", owner=True)
        api.message(5, "battery?")
        await until(lambda: len(api.texts(5)) == 1)
        assert shown("people")[1] == {"id": 5, "name": "Cem", "owner": True}, (
            "The name that was given stays"
        )
        bot.allow(7, owner=True)
        assert [person["owner"] for person in shown("people")] == [True, False], "There is one owner"
        assert shown("people")[0]["name"] == "Person7" and len(bot.people()) == 2
        bot.allow(5, "Jem")
        assert store.telegram_owner() == "7" and shown("people")[1]["name"] == "Jem"
        assert "Allowed Cem to write on Telegram as the owner" in str([r["text"] for r in store.recent()])

        for key in range(100, 106):
            bot.allow(key)
        with pytest.raises(Refused, match="Too many"):
            bot.allow(200)
        bot.change_token(TOKEN[:-1] + "x")
        assert not shown("people") and not shown("strangers"), "Another bot starts with nobody"
    finally:
        task.cancel()
        await asyncio.gather(task, return_exceptions=True)


@run_async
async def test_telegram_errors_hide_the_token_and_wait(sim, store, monkeypatch):
    api = FakeTelegram(monkeypatch.setattr)
    agents = agents_of(sim)
    service = agents.services["telegram"]
    agents.telegram.change_token(TOKEN)
    for code, words in ((401, "rejected"), (409, "Another program")):
        api.fail["getUpdates"] = code
        with pytest.raises(Refused, match=words) as failure:
            await agents.telegram.run(service.ready)
        assert failure.value.wait >= 30 and TOKEN not in str(failure.value)
    assert agents.telegram.http is None

    def warnings():
        return [r["text"] for r in store.recent() if r["kind"] == "warning"]

    for _ in range(5):
        service.ready()
        service.fail("Another program is using this bot.")
    assert len(warnings()) == 1 and service.error, "A bot that two programs share fails again and again"
    service.restart()
    service.fail("Another program is using this bot.")
    assert len(warnings()) == 2, "After a change by the owner it is news again"
    with pytest.raises(Refused, match="Turn the bot on"):
        agents.telegram.invite()
    agents.telegram.keep([{"id": 5, "name": "Ada"}])
    agents.telegram.change_token(TOKEN[:-1] + "x")
    assert agents.telegram.people() == []


@run_async
async def test_telegram_photo_reaches_a_vision_model(sim, store, monkeypatch, scripted):
    api = FakeTelegram(monkeypatch.setattr)
    agents = agents_of(sim)
    agents.telegram.change_token(TOKEN)
    agents.telegram.keep([{"id": 5, "name": "Ada"}])
    api.message(
        5, photo=[{"file_id": "small", "file_size": 10}, {"file_id": "big", "file_size": 9_000_000}]
    )
    task = asyncio.create_task(agents.telegram.run(lambda: None))
    await until(lambda: api.texts(5))
    task.cancel()
    await asyncio.gather(task, return_exceptions=True)
    assert scripted.calls[0]["prompt"][1]["image"]["source"]["bytes"] == b"\xff\xd8photo"
    assert json.loads(next(body for method, body in api.sent if method == "getFile"))["file_id"] == "small"


@run_async
async def test_thinker_notes_messages_and_silence(sim, store, scripted):
    agents = agents_of(sim)
    thinker, sent = agents.thinker, []

    async def tell(text, frame=None):
        sent.append(text)
        return "Ada"

    agents.telegram.http, agents.telegram.tell = object(), tell
    agents.telegram.keep([{"id": 5, "name": "Ada"}])
    store.put("thinker:duck.telegram", "on")

    async def use(tools):
        assert (await tools["duck_message"]("Battery is low"))["status"] == "success"
        assert (await tools["duck_message"]("Again " * 2000))["status"] == "success", (
            "No rate or length limit"
        )
        assert (await tools["duck_remember"]("The hall gets dark at five"))["status"] == "success"
        refused = await tools["duck_sound"]("greet")
        assert refused["status"] == "error" and "off" in refused["content"][0]["text"]

    scripted.use, scripted.reply = use, "The battery is low, so I told Ada."
    await thinker.cycle()
    assert (
        sent == ["Battery is low", ("Again " * 2000).strip()]
        and store.notes()[0]["text"] == "The hall gets dark at five"
    )
    assert store.thoughts(5)[0]["text"] == scripted.reply
    assert store.conversation()[-1]["text"] == scripted.reply
    assert store.conversation()[-1]["channel"] == "thinker"
    assert not any("Take a moment" in row["text"] for row in store.shared())
    assert not store.recent(chat=True), "Its own prompt is not a conversation"
    scripted.use, scripted.reply = None, "Nothing new."
    store.put("thinker:duck.telegram", "off")
    await thinker.cycle()
    assert len(store.thoughts(5)) == 1 and thinker.last == "Nothing new."
    call = scripted.calls[-1]
    assert "duck_message" not in {t.tool_name for t in call["tools"]}
    assert "so I told Ada" in call["system_prompt"] and not sim.peers


@run_async
async def test_thinker_keeps_its_rhythm_after_a_failure(sim, store, monkeypatch, scripted):
    agents = agents_of(sim)
    thinker, service = agents.thinker, agents.services["thinker"]

    async def fail():
        raise Refused("OpenAI is limiting requests")

    thinker.cycle = fail
    store.put("thinker:duck.on", "on")
    task = asyncio.create_task(service.supervise())
    await until(lambda: service.state == "on")
    thinker.now.set()
    await until(lambda: service.error)
    assert service.state == "on" and thinker.next > time.time() + 14 * 60
    providers.save(store, providers.Choice("local"))
    service.restart()
    await until(lambda: service.state == "error")
    assert "Choose a model provider" in service.error
    service.switch(False)
    await until(lambda: service.state == "off")
    task.cancel()
    await asyncio.gather(task, return_exceptions=True)


@run_async
async def test_service_retries_and_switches(store):
    runs = []

    async def run(ready):
        runs.append(1)
        ready()
        if len(runs) == 1:
            raise ValueError(SECRET)
        await asyncio.sleep(60)

    service = Service("thinker", run, store)
    task = asyncio.create_task(service.supervise())
    service.switch(True)
    await until(lambda: service.state == "error")
    assert "unexpectedly" in service.error and SECRET not in repr(store.recent())
    service.restart()
    await until(lambda: service.state == "on" and len(runs) == 2)
    task.cancel()
    await asyncio.gather(task, return_exceptions=True)


class Line:
    def __init__(self):
        self.mic, self.packets = asyncio.Queue(), []

    async def hear(self):
        audio = await self.mic.get()
        if audio is None:
            raise Hangup
        return audio

    async def say(self, packet):
        self.packets.append(packet)


@pytest.fixture
def speech(monkeypatch, store):
    import strands.bidi.models.openai.realtime as realtime

    socket = FakeSpeech()

    async def connect(url, additional_headers):
        socket.url, socket.headers = url, dict(additional_headers)
        return socket

    monkeypatch.setattr(realtime.websockets, "connect", connect)
    store.put("key.openai", SECRET)
    return socket


@run_async
async def test_voice_session_through_the_real_adapter(sim, store, speech):
    agents, line = agents_of(sim), Line()
    peer = agents.voice.fleet.join("owner")
    store.add("Ada", "user", "I am bringing cake", "telegram")
    task = asyncio.create_task(agents.voice.converse(peer, line.hear, line.say, lambda: True))
    await until(lambda: line.packets)
    assert line.packets[0] == {"type": "ready", "input": 24000, "output": 24000, "barge": True}
    assert speech.headers["Authorization"] == "Bearer " + SECRET and "gpt-realtime-2.1" in speech.url
    session = speech.received[0]["session"]
    assert (
        "I am bringing cake" in session["instructions"] and session["audio"]["output"]["voice"] == "marin"
    )
    assert "duck_sound" in {t["name"] for t in session["tools"]}
    store.add(
        "thinker",
        "thought",
        "A friendly wave",
        "thinker",
        parts=[{"type": "text", "text": "A friendly wave"}],
    )
    await until(lambda: len([e for e in speech.received if e["type"] == "session.update"]) == 2)
    assert "A friendly wave" in speech.received[-1]["session"]["instructions"]
    assert not any(e["type"] == "response.create" for e in speech.received)
    with pytest.raises(Refused, match="another tab"):
        await agents.voice.converse(peer, line.hear, line.say, lambda: True)

    line.mic.put_nowait(b"\x01\x02" * 64)
    await until(lambda: any(e["type"] == "input_audio_buffer.append" for e in speech.received))
    speech.push(type="input_audio_buffer.speech_started", item_id="q1")
    speech.push(type="response.created", response={"id": "r1"})
    speech.push(
        type="response.output_audio.delta",
        response_id="r1",
        delta=base64.b64encode(b"\x05\x06" * 8).decode(),
    )
    speech.push(
        type="response.output_audio_transcript.delta",
        response_id="r1",
        item_id="a1",
        content_index=0,
        delta="Chirping now.",
    )
    speech.push(
        type="response.output_item.done",
        item={
            "type": "function_call",
            "status": "completed",
            "call_id": "c1",
            "name": "duck_sound",
            "arguments": '{"sound":"chirp"}',
        },
    )
    speech.push(
        type="response.done",
        response={
            "id": "r1",
            "status": "completed",
            "output": [
                {
                    "type": "message",
                    "role": "assistant",
                    "content": [{"type": "output_audio", "transcript": "Chirping now."}],
                }
            ],
        },
    )
    await until(lambda: any(isinstance(p, dict) and p["type"] == "tool" for p in line.packets))
    assert b"\x05\x06" * 8 in line.packets
    chirp = next(p for p in line.packets if isinstance(p, dict) and p["type"] == "tool")
    assert chirp["ok"] and sim.live(peer)["cue"][1].startswith("/api/sounds/chirp/")
    await until(lambda: any(p.get("final") for p in line.packets if isinstance(p, dict)))
    assert [r["text"] for r in store.recent(chat=True)] == ["I am bringing cake"], "Wait for the question"
    speech.push(
        type="conversation.item.input_audio_transcription.completed", item_id="q1", transcript="Chirp!"
    )
    await until(lambda: len(store.recent(chat=True)) == 3)
    assert [(r["kind"], r["text"], r["channel"]) for r in store.recent(chat=True)[1:]] == [
        ("user", "Chirp!", "voice"),
        ("reply", "Chirping now.", "voice"),
    ]

    speech.push(type="response.created", response={"id": "r2"})
    speech.push(
        type="response.done",
        response={"id": "r2", "status": "cancelled", "status_details": {"reason": "turn_detected"}},
    )
    await until(lambda: {"type": "flush"} in line.packets)
    line.mic.put_nowait(None)
    with pytest.raises(Hangup):
        await task
    assert speech.closed and not agents.voice.active and SECRET not in repr(store.recent())


@run_async
async def test_voice_reports_problems_and_ends(sim, store, speech, monkeypatch):
    agents, line = agents_of(sim), Line()
    peer = agents.voice.fleet.join("owner")

    def start(alive=lambda: True):
        line.packets.clear()
        return asyncio.create_task(agents.voice.converse(peer, line.hear, line.say, alive))

    task = start()
    await until(lambda: line.packets)
    speech.push(type="response.created", response={"id": "r"})
    speech.push(
        type="response.done",
        response={
            "id": "r",
            "status": "failed",
            "status_details": {"error": {"code": "insufficient_quota", "message": SECRET}},
        },
    )
    with pytest.raises(Refused, match="out of credit"):
        await task
    assert "out of credit" in agents.voice.error and SECRET not in repr(store.recent())
    for code, words in (
        ("invalid_api_key", "rejected the API key"),
        ("model_not_found", "could not find"),
        ("organization_spend_limit_exceeded", "reached its spending limit"),
    ):
        task = start()
        await until(lambda: line.packets)
        speech.push(type="error", error={"code": code, "message": SECRET})
        with pytest.raises(Refused, match=words):
            await task
    task = start(alive=lambda: False)
    with pytest.raises(Refused, match="reconnected"):
        await task
    line.mic.put_nowait(b"odd")
    with pytest.raises(Refused, match="Unexpected audio"):
        await start()
    store.put("key.openai", "")
    with pytest.raises(Refused, match="API key"):
        await start()
    for bad in (
        {"provider": "other"},
        {"provider": "openai", "model": "a b"},
        {"provider": "openai", "voice": "nobody"},
        {"provider": "openai", "api_key": "two words"},
    ):
        with pytest.raises(Refused):
            agents.voice.change(VoiceChoice(**bad))


@run_async
async def test_a_voice_gesture_from_before_a_stop_does_not_count(ctl, robot, store):
    store.put("agent_gestures", "on")
    brain = brain_of(ctl)
    peer = brain.fleet.join("owner")
    await ctl.perform(peer, Command(action="arm", epoch=0, stamp=time.monotonic()))
    began = {"duck": ctl.epoch}
    tools = {
        t.tool_name: t
        for t in agent_module.make_tools(
            brain.fleet, brain.moves, brain.firmware, peer, asyncio.Queue(), "voice", epochs=lambda: began
        )
    }
    voice = Agents(brain.fleet, brain).voice
    await voice.hush("Please stop now.")
    assert robot.sent == [("robot.stop", {})], "A spoken stop does not wait for the model"
    robot.sent.clear()
    assert (await tools["duck_sound"]("greet"))["status"] == "error" and not robot.sent
    began = voice.epochs()
    robot.last_state = time.monotonic()
    for key in ("duck_sound", "duck_expression"):
        assert (await tools[key]("walk forward 1"))["status"] == "error"
    assert not robot.sent
    assert (await tools["duck_sound"]("greet"))["status"] == "success"


def test_agent_routes(config):
    thinker = {"on": True, "minutes": 15, "gestures": False, "telegram": False, "photos": False}
    with browser(config) as client:
        for method, path in (
            ("get", "agents"),
            ("put", "agents/telegram"),
            ("post", "agents/telegram/link"),
            ("post", "agents/telegram/people"),
            ("put", "agents/thinker"),
            ("post", "agents/thinker/now"),
            ("put", "agents/voice"),
            ("post", "notes"),
            ("delete", "notes/1"),
            ("delete", "agents/telegram/people/1"),
        ):
            assert getattr(client, method)("/api/" + path).status_code == 401
        with pytest.raises(WebSocketDisconnect), client.websocket_connect("/ws/voice") as sock:
            sock.receive_json()
        sign_in(client, config)
        assert client.get("/api/health").headers["permissions-policy"].startswith("microphone=(self)")
        about = client.get("/api/agents").json()
        assert not about["locked"] and about["thinker"]["state"] == "off" and not about["voice"]["ready"]
        assert client.put("/api/agents/telegram", json={"on": True}).status_code == 409
        for person, code in (
            ({"id": 7}, 409),
            ({"id": "7"}, 422),
            ({"id": 0}, 422),
            ({"name": "Ada"}, 422),
        ):
            assert client.post("/api/agents/telegram/people", json=person).status_code == code, person
        assert client.put("/api/agents/thinker", json=thinker).status_code == 409
        assert client.put("/api/agents/thinker", json={**thinker, "minutes": 1}).status_code == 422
        saved = client.put(
            "/api/agents/voice", json={"provider": "gemini", "voice": "Kore", "api_key": SECRET}
        )
        assert saved.json()["voice"]["ready"] and SECRET not in saved.text
        assert SECRET not in client.get("/api/config").text
        notes = client.post("/api/notes", json={"text": "  The charger is in the hall "}).json()["notes"]
        assert notes[0]["text"] == "The charger is in the hall"
        assert client.delete(f"/api/notes/{notes[0]['id']}").json()["notes"] == []
        assert client.delete(f"/api/notes/{notes[0]['id']}").status_code == 404
        address = config.origin.replace("http", "ws", 1) + "/ws/voice"
        with client.websocket_connect(address, headers={"Origin": config.origin}) as voice:
            voice.send_text("someone-else")
            assert "reconnected" in voice.receive_json()["text"]
        client.put("/api/agents/voice", json={"provider": "gemini", "api_key": ""})
        with websocket(client, config) as sock:
            peer = packet(sock)["peer"]
            with client.websocket_connect(address, headers={"Origin": config.origin}) as voice:
                voice.send_text(peer)
                assert "API key" in voice.receive_json()["text"]


def test_preview_runs_only_the_chat_agent(config):
    cfg = replace(config, preview=True, origin="http://127.0.0.1:8098", owner="")
    with TestClient(
        browser(cfg).app, base_url=cfg.origin, client=("127.0.0.1", 40222), headers={"Origin": cfg.origin}
    ) as client:
        page = client.get("/api/agents")
        assert page.json()["locked"] and "microphone=()," in page.headers["permissions-policy"]
        assert (
            client.put("/api/agents/voice", json={"provider": "openai", "api_key": SECRET}).status_code
            == 409
        )
        assert client.put("/api/agents/telegram", json={"on": True, "token": TOKEN}).status_code == 409


@run_async
async def test_shared_observations_reach_every_channel_without_starvation(sim, store, scripted):
    agents = agents_of(sim)
    store.put("thinker:duck.minutes", "5")
    assert agents.thinker.minutes == 0 and agents.thinker.period == 4
    store.put("thinker:duck.on", "on")
    assert agents.thinker.minutes == 5
    store.put("thinker:duck.interval", "0")
    assert agents.thinker.period == 4
    store.add("operator", "user", "Keep an eye out", "voice")
    store.add("Ada", "user", "Watch for the red scarf", "telegram")
    store.add("operator", "user", "I'm back", "chat")
    scripted.reply = "I see a red scarf."
    await agents.thinker.cycle()
    prompt = scripted.calls[-1]["system_prompt"]
    assert all(line in prompt for line in ("Keep an eye out", "Watch for the red scarf", "I'm back"))
    for i in range(42):
        store.add(
            "thinker", "thought", f"Wave {i}", "thinker", parts=[{"type": "text", "text": f"Wave {i}"}]
        )
    rows = store.conversation()
    assert len(rows) == 40 and store.conversation(rows[0]["id"])[-1]["text"] == "Wave 1"
    assert store.conversation(after=rows[-2]["id"]) == rows[-1:]
    store.put("telegram.owner", "1")
    for channel in ("chat", "telegram", "voice", "thinker"):
        prompt = agent_module.instructions(agents.thinker.fleet, channel=channel, person="1")
        assert "Wave 41" in prompt and "Keep an eye out" in prompt
        if channel != "telegram":
            assert "Watch for the red scarf" in prompt
    assert "Wave 41" in json.dumps(agents.describe()["thinker"]["thoughts"])


@run_async
async def test_independent_thinkers_keep_voice_context_and_target_only_their_duck(sim, store, scripted):
    from app.fleet import DuckForm

    agents = agents_of(sim)
    fleet = agents.fleet
    await fleet.add(DuckForm(name="Sky"))
    store.add("operator", "user", "Open the blue box", "voice", "Sky")
    store.add("agent", "reply", "I see three buttons", "voice", "Sky")
    store.add("operator", "user", "Browser request", "voice")
    for n in range(35):
        store.add("agent", "reply", f"Playing {n}", "voice", "Duck")
    store.put("telegram.owner", "1")
    for channel in ("chat", "telegram", "voice", "thinker"):
        prompt = agent_module.instructions(fleet, channel=channel, person="1")
        assert all(
            s in prompt
            for s in (
                "Open the blue box",
                "Sky, out loud: I see three buttons",
                "Playing 34",
                "Browser request",
            )
        )
    rows = store.shared(limit=6)
    assert [r["id"] for r in rows] == sorted(set(r["id"] for r in rows))
    assert "I see three buttons" in str(rows)
    workers = [agents.worker(slug).subject for slug in ("duck", "sky")]
    for worker in workers:
        store.put(worker.prefix + ".gestures", "on")
    both = asyncio.Barrier(2)

    async def use(tools):
        await asyncio.wait_for(both.wait(), 2)
        response = await tools["duck_sound"]("chirp")
        assert response["status"] == "success", response
        access = [(await tools["duck_status"](name))["status"] for name in ("Duck", "Sky")]
        assert sorted(access) == ["error", "success"]
        other = "Sky" if access[0] == "success" else "Duck"
        assert (await tools["duck_sound"]("coo", name=other))["status"] == "error"

    scripted.use = use
    await asyncio.gather(*(w.cycle() for w in workers))
    assert {r["duck"] for r in store.thoughts(5)} == {"Sky", "Duck"}
    assert all("I see three buttons" in call["system_prompt"] for call in scripted.calls)
    assert all(not c.peers and c.cue[1] == 1 for c in fleet.controls)
    assert not agents.brain.busy


def test_legacy_thinker_follows_first_saved_duck_when_original_is_gone(config):
    with browser(config) as client:
        sign_in(client, config)
        for name in ("Cream", "Sky", "Lavender", "Graphite"):
            client.post("/api/ducks", json={"name": name}).raise_for_status()
        client.delete("/api/ducks/duck").raise_for_status()
    db = Store(config.folder)
    db.put("thinker.gestures", "on")
    db.put("thinker.interval", "60")
    db.put("thinker.on", "off")
    db.close()
    with browser(config) as client:
        sign_in(client, config)
        thinkers = client.get("/api/agents").json()["thinkers"]
        assert [key for key, t in thinkers.items() if t["gestures"]] == ["cream"]
        assert thinkers["cream"]["minutes"] == 60
        assert not any(t["on"] for t in thinkers.values())
        client.delete("/api/ducks/cream").raise_for_status()
    with browser(config) as client:
        sign_in(client, config)
        assert not any(t["gestures"] for t in client.get("/api/agents").json()["thinkers"].values())


@run_async
async def test_video_tool_records_with_the_duck_microphone_for_astra(
    ctl, store, robot, scripted, monkeypatch
):
    import contextlib

    from app import astra

    brain = brain_of(ctl)
    robot.frame, robot.frame_time = b"\xff\xd8now", time.monotonic()
    monkeypatch.setattr(robot, "snapshot", lambda: b"\xff\xd8now")
    store.put("agent_camera", "on")

    async def tools():
        built = await build_agent(
            brain.fleet, brain.moves, brain.firmware, None, asyncio.Queue(), [], devices=devices
        )
        return {t.tool_name: t for t in built.kwargs["tools"]}

    class Link:
        @contextlib.asynccontextmanager
        async def listen_for_thinker(self):
            sound = asyncio.Queue()
            for _ in range(40):
                sound.put_nowait((16000, b"\x05\x00" * 1600))
            yield sound

    link = Link()
    devices = type(
        "Devices", (), {"links": {"duck": link}, "valid": lambda self, slug, found: found is link}
    )()
    store.put("agent_camera", "off")
    assert "duck_record_video" not in await tools(), "Recording needs agent camera access"
    store.put("agent_camera", "on")
    watched = []

    async def watch(choice, clip, question, duck):
        watched.append((choice.model, clip, question, duck))
        return "It waved twice.", 8

    monkeypatch.setattr(astra, "watch", watch)
    monkeypatch.setattr(astra, "FPS", 4)
    kit = await tools()
    assert "duck_video_result" in kit
    started = await kit["duck_record_video"](name="Duck", seconds=2, question="Did I wave?")
    assert "Recording video 1 on Duck" in started["content"][0]["text"], "It returns while recording"
    assert not watched, "Astra has not watched yet"
    early = await kit["duck_video_result"](video=1, wait=False)
    assert "still recording" in early["content"][0]["text"]
    result = await kit["duck_video_result"]()
    assert result["status"] == "success", result
    assert "It waved twice." in result["content"][0]["text"]
    model, clip, question, duck = watched[0]
    assert (model, question, duck) == ("gpt-6.3-astra", "Did I wave?", "Duck"), "Astra on the OpenAI key"
    assert len(clip.frames) == 8 and clip.seconds == 2 and clip.has_audio
    assert len(clip.audio) == 2 * astra.RATE * 2 and set(clip.audio[:4]) == {0, 5}
    assert sum("image" in c for c in result["content"]) == 3
    assert "with sound" in result["content"][0]["text"]
    devices.links = {}
    result = await (await tools())["duck_record_video"](name="Duck", seconds=2, wait=True)
    assert not watched[1][1].has_audio and "without sound" in result["content"][0]["text"]

    # The Thinker films through a scope of its own duck. Numbers never repeat, even once old answers go.
    scope = DuckScope(brain.fleet, ctl)
    thinker = await build_agent(
        scope, brain.moves, brain.firmware, None, asyncio.Queue(), [], "thinker", devices=devices
    )
    kit = {t.tool_name: t for t in thinker.kwargs["tools"]}
    brain.fleet.videos.clear()
    started = await kit["duck_record_video"](name="Duck", seconds=1)
    assert "Recording video 3 on Duck" in started["content"][0]["text"]
    assert (await kit["duck_video_result"](video=3))["status"] == "success"
    assert "No video 1" in (await kit["duck_video_result"](video=1))["content"][0]["text"]


def test_every_agent_knows_what_the_others_and_people_did(sim, store):
    brain = brain_of(sim)

    def noted(actor, kind, text, channel, duck="", **more):
        store.add(actor, kind, text, channel, duck, **more)

    noted("Ada", "user", "I am at the door", "telegram")
    noted("operator", "user", "What a nice day", "voice", "Duck")
    noted("thinker", "thought", "Someone sits on the sofa.", "thinker", "Duck", parts=[{"type": "text"}])
    noted("operator", "user", "Wave at us", "chat")
    noted("operator", "drive", "Driving by hand", "chat", "Duck")
    noted("operator", "drive", "Released drive", "chat", "Duck")
    noted("operator", "drive", "Driving by hand", "chat", "Duck")
    noted("operator", "stop", "Zero velocity acknowledged", "chat", "Duck")
    noted("system", "control", "Robot link changed", "chat", "Duck")
    for n in range(40):
        noted("agent", "tool", f"look · {n}", "thinker", "Duck")
    store.put("telegram.owner", "1")
    for channel, speaker in (
        ("chat", ""),
        ("telegram", ""),
        ("voice", ""),
        ("voice", "Duck"),
        ("thinker", ""),
    ):
        prompt = agent_module.instructions(brain.fleet, channel=channel, speaker=speaker, person="1")
        me = "you" if speaker or channel == "thinker" else "Duck"
        wanted = [
            f"a person talking to {me}: What a nice day"
            if me == "you"
            else "a person talking to Duck: What",
            f"{me}: Someone sits on the sofa.",
            f"a person, with the controls of {me}: Driving by hand",
            "Zero velocity acknowledged",
            "look · 39",
            *(["Ada: I am at the door"] if channel != "telegram" else []),
            *(["a person: Wave at us"] if channel != "chat" else []),
        ]
        assert [line for line in wanted if line not in prompt] == [], channel
        assert prompt.count("Driving by hand") == 1 and "Released drive" not in prompt
        assert "Robot link changed" not in prompt


@run_async
async def test_an_agent_busy_with_tools_learns_what_happens_meanwhile(sim, store):
    from types import SimpleNamespace

    brain = brain_of(sim)
    news = agent_module.News(brain.fleet, "thinker")
    watcher = [{"type": "text", "text": "x"}]
    store.add("agent", "tool", "go to · sofa", "thinker", "Duck")
    assert news.take() == "", "Its own tools are no news"
    store.add("operator", "user", "Do you see me?", "voice", "Duck")
    store.add("thinker", "thought", "Someone asked me to wave.", "thinker", "Duck", parts=watcher)
    result = {
        "role": "user",
        "content": [{"toolResult": {"toolUseId": "1", "content": [{"text": "Walked"}]}}],
    }
    news.tell(SimpleNamespace(agent=SimpleNamespace(messages=[result])))
    told = result["content"][0]["toolResult"]["content"]
    assert told[0] == {"text": "Walked"} and "a person talking to you: Do you see me?" in told[1]["text"]
    assert "Someone asked me to wave." in told[1]["text"] and news.take() == "", "Once only"
    store.add("operator", "user", "Its own question", "chat")
    chat = agent_module.News(brain.fleet, "chat")
    store.add("operator", "stop", "Zero velocity acknowledged", "chat", "Duck")
    store.add("operator", "user", "No, the other way", "chat")
    assert "Zero velocity" in (text := chat.take()) and "Its own question" not in text
    assert "No, the other way" in text, "Somebody wrote again before it was done"
