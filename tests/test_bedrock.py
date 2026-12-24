import copy
import os
import time
from dataclasses import replace

from botocore.client import BaseClient
from botocore.validate import validate_parameters

from app.control import Controller
from app.sim import Simulator
from tests.conftest import brain_of, run_async


def response(index):
    yield {"messageStart": {"role": "assistant"}}
    if index == 1:
        tool = {"name": "duck_status", "toolUseId": "read1"}
        yield {"contentBlockStart": {"start": {"toolUse": tool}, "contentBlockIndex": 0}}
        delta = {"toolUse": {"input": "{}"}}
        stop = "tool_use"
    else:
        delta = {"text": "I am at 86%."}
        stop = "end_turn"
    yield {"contentBlockDelta": {"delta": delta, "contentBlockIndex": 0}}
    yield {"contentBlockStop": {"contentBlockIndex": 0}}
    yield {"messageStop": {"stopReason": stop}}
    yield {
        "metadata": {
            "usage": {"inputTokens": 18, "outputTokens": 7, "totalTokens": 25},
            "metrics": {"latencyMs": 12},
        }
    }


@run_async
async def test_real_provider_conversation_against_aws_schema(config, store, monkeypatch):
    for name in list(os.environ):
        if name.startswith("AWS_"):
            monkeypatch.delenv(name)
    for name in ("AWS_SHARED_CREDENTIALS_FILE", "AWS_CONFIG_FILE"):
        monkeypatch.setenv(name, os.devnull)
    monkeypatch.setenv("AWS_EC2_METADATA_DISABLED", "true")
    monkeypatch.setenv("AWS_BEARER_TOKEN_BEDROCK", "test-fixture")
    requests = []

    def converse(self, operation_name, api_params):
        assert self.meta.service_model.service_name == "bedrock-runtime"
        assert operation_name == "ConverseStream"
        schema = self.meta.service_model.operation_model(operation_name)
        validate_parameters(api_params, schema.input_shape)
        requests.append(copy.deepcopy(api_params))
        return {"stream": response(len(requests))}

    monkeypatch.setattr(BaseClient, "_make_api_call", converse)
    cfg = replace(config, model="us.anthropic.claude-sonnet-4-5-20250929-v1:0")
    device = Simulator()
    device.frame, device.frame_time = b"test-camera-jpeg", time.monotonic()
    ctl = Controller(cfg, device, store)
    peer = ctl.join("operator")
    brain = brain_of(ctl)
    events = [event async for event in brain.turn(peer, "Check battery", picture=True)]
    assert any(e["type"] == "tool" and e["name"] == "status" and e["ok"] for e in events)
    assert "".join(e["text"] for e in events if e["type"] == "text") == "I am at 86%."
    assert len(requests) == 2
    first, second = requests
    assert first["modelId"] == cfg.model and first["inferenceConfig"]["maxTokens"] == 64_000
    image = first["messages"][-1]["content"][2]["image"]
    assert image == {"format": "jpeg", "source": {"bytes": device.frame}}
    assert set(t["toolSpec"]["name"] for t in first["toolConfig"]["tools"]) == {
        "duck_look",
        "duck_look_at",
        "duck_beak",
        "duck_lidar",
        "duck_read_tag",
        "duck_write_tag",
        "duck_stop",
        "duck_get_up",
        "duck_map",
        "duck_sightings",
        "duck_go_to",
        "duck_explore",
        "duck_wander",
        "duck_place",
        "duck_expression",
        "duck_status",
        "duck_sound",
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
    result = second["messages"][-1]["content"][0]["toolResult"]
    assert result["toolUseId"] == "read1" and "86%" in result["content"][0]["text"]
    assert cfg.owner not in repr(requests) and "test-fixture" not in repr(requests)
    assert [event async for event in brain.turn(peer, "Again")]
    assert len(requests) == 3
    assert "test-camera-jpeg" not in repr(requests[-1]) and "test-camera-jpeg" not in repr(store.recent())
