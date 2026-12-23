import base64
import json
import time
from dataclasses import replace

import pytest

from app import agent
from app.control import Controller
from app.conversation import Frames, Turn
from app.protocol import Refused
from app.sim import Simulator
from tests.conftest import brain_of, run_async
from tests.test_server import browser, sign_in


@run_async
async def test_strands_camera_blocks_survive_history_without_image_data(
    monkeypatch, hardware_config, store, robot
):
    ctl = Controller(replace(hardware_config, model="test-vision"), robot, store)
    brain = brain_of(ctl)
    peer = brain.fleet.join("owner")
    model = agent.LocalCommands(brain.fleet)
    monkeypatch.setattr(model, "intent", lambda prompt: ("duck_camera", {"name": "Duck", "seconds": 3}))
    monkeypatch.setattr(agent.providers, "build", lambda choice: model)
    store.put("agent_camera", "on")
    robot.frame, robot.frame_time = b"\xff\xd8latest-private-frame", time.monotonic()
    ctl.film.append((robot.frame_time - 1, b"\xff\xd8before"))
    events = [e async for e in brain.turn(peer, "What happened?")]
    (call,) = [e for e in events if e["type"] == "tool_start"]
    (result,) = [e for e in events if e["type"] == "tool"]
    assert call["id"] == result["id"] and result["ok"] and result["name"] == "camera"
    assert json.loads(result["input"]) == {"name": "Duck", "seconds": 3}
    assert len(result["images"]) == 2
    assert store.frames.get(result["images"][1]["key"])[2] == robot.frame
    history = store.conversation()
    assert history[-1]["parts"][0] == result
    assert "parts" not in agent.talk(store.shared())[-1]
    for data in (robot.frame[2:].decode(), base64.b64encode(robot.frame).decode()):
        assert data not in json.dumps(history) and data not in str(store.recent())


def test_parallel_out_of_order_and_redaction():
    frames = Frames()
    turn = Turn(frames)

    def send(role, blocks):
        return list(turn.events({"message": {"role": role, "content": blocks}}))

    image = {"format": "png", "source": {"bytes": b"abc"}}
    inputs = {"frame": {"image": image}, "api_key": "hidden-key", "nested": ["data:image/jpeg;base64,YQ=="]}
    calls = send(
        "assistant",
        [
            {"reasoningContent": {"text": "private"}},
            {"toolUse": {"toolUseId": "one", "name": "duck_look", "input": inputs}},
            {"toolUse": {"toolUseId": "two", "name": "duck_status", "input": {}}},
        ],
    )
    assert len(calls) == 2 and len(calls[0]["images"]) == 2
    assert "hidden-key" not in str(calls) and "YQ==" not in str(calls)
    results = send(
        "user",
        [
            {"toolResult": {"toolUseId": "two", "status": "error", "content": [{"text": "Offline"}]}},
            {"toolResult": {"toolUseId": "one", "status": "success", "content": [{"json": {"status": 1}}]}},
        ],
    )
    assert results[0]["name"] == "status" and not results[0]["ok"]
    assert turn.parts == results[::-1] and turn.parts[0]["ok"]
    assert len(turn.parts[0]["images"]) == 2
    assert send("assistant", [{"text": "Done"}]) == [{"type": "text", "text": "Done"}]


def test_images_require_owner_and_expire(config, monkeypatch):
    with browser(config) as client:
        store = client.app.state.fleet.store
        image = store.frames.keep({"format": "jpeg", "source": {"bytes": b"private"}}, "Duck")
        path = "/api/chat/images/" + image["key"]
        assert client.get(path).status_code == 401
        sign_in(client, config)
        result = client.get(path)
        assert result.content == b"private" and "no-store" in result.headers["cache-control"]
        assert result.headers["content-type"] == "image/jpeg"
        _, mime, data = store.frames.items[image["key"]]
        store.frames.items[image["key"]] = (0, mime, data)
        assert client.get(path).status_code == 404 and not store.frames.items


@run_async
async def test_interrupted_call_is_never_left_running(monkeypatch, config, store):
    class Failing:
        async def stream_async(self, blocks):
            use = {"name": "duck_camera", "input": {}, "toolUseId": "1"}
            yield {"message": {"role": "assistant", "content": [{"toolUse": use}]}}
            raise OSError("Unexpected disconnect")

    async def build(*args, **kwargs):
        return Failing()

    monkeypatch.setattr(agent, "build_agent", build)
    brain = brain_of(Controller(config, Simulator(), store))
    with pytest.raises(Refused):
        _ = [e async for e in brain.turn(None, "Check")]
    row = store.conversation()[-1]
    assert row["kind"] == "interrupted"
    assert row["parts"][0]["type"] == "tool" and not row["parts"][0]["ok"]
    assert len(agent.talk(store.shared())) == 1


def test_long_markdown_stream_round_trip(monkeypatch, config):
    prompt = "## A question\n\n" + "🦆 tell me more. " * 5500
    answer = "## Results\n\n" + "- **All done** 🐥\n" * 12000 + "\nThat's all."

    async def build(*args, **kwargs):
        class Agent:
            async def stream_async(self, content):
                assert content[0]["text"] == prompt
                for i in range(0, len(answer), 673):
                    yield {"data": answer[i : i + 673]}

        return Agent()

    monkeypatch.setattr(agent, "build_agent", build)
    with browser(config) as client:
        sign_in(client, config)
        result = client.post("/api/chat/stream", json={"message": prompt})
        assert result.is_success
        events = [json.loads(line) for line in result.iter_lines()]
        assert events[-1] == {"type": "done"}
        assert "".join(e["text"] for e in events if e["type"] == "text") == answer

    with browser(config) as client:
        sign_in(client, config)
        for endpoint in ("chat/history", "log"):
            rows = client.get("/api/" + endpoint).json()["rows"]
            assert [r["text"] for r in rows if r["kind"] in ("user", "reply")] == [prompt, answer]


def test_long_tool_records_preserve_json_and_privacy(store):
    turn = Turn(store.frames)
    text = "## Status\n\n" + "🦆 ready\n" * 2400
    items = [{"i": i} for i in range(128)]
    args = {"note": text, "list": items, "api_key": "sensitive"}
    use = {"name": "duck_test", "toolUseId": "one", "input": args}
    result = {"toolUseId": "one", "content": [{"json": args}]}
    for role, block in [("assistant", {"toolUse": use}), ("user", {"toolResult": result})]:
        list(turn.events({"message": {"role": role, "content": [block]}}))
    turn.text(text)
    store.add("agent", "reply", text, parts=turn.parts)
    row = store.conversation()[0]
    tool, reply = row["parts"]
    assert row["text"] == reply["text"] == text
    for data in (tool["input"], tool["text"]):
        assert json.loads(data) == {"note": text, "list": items, "api_key": "[private]"}


@run_async
async def test_stream_deadline_tracks_inactivity(monkeypatch, config, store):
    import asyncio

    class Active:
        async def stream_async(self, blocks):
            for _ in range(5):
                await asyncio.sleep(0.04)
                yield {"data": "more "}

    async def build(*args, **kwargs):
        return Active()

    monkeypatch.setattr(agent, "IDLE_SECONDS", 0.15)
    monkeypatch.setattr(agent, "build_agent", build)
    brain = brain_of(Controller(config, Simulator(), store))
    assert [e async for e in brain.turn(None, "hello")][-1] == {"type": "done"}


def test_chat_survives_activity_log_cleanup(store, monkeypatch):
    monkeypatch.setattr(store, "log_window", 5)
    monkeypatch.setattr(store, "prune_every", 2)
    store.add("operator", "user", "Question")
    store.add("system", "warning", "old diagnostic")
    store.add("thinker", "thought", "Saw a wave", "thinker", parts=[{"type": "text", "text": "Saw a wave"}])
    store.add("agent", "reply", "Hello", "telegram")
    for i in range(12):
        store.add("system", "status", str(i))
    assert [row["text"] for row in store.conversation()] == ["Question", "Saw a wave", "Hello"]
    assert all(row["text"] != "old diagnostic" for row in store.recent())
