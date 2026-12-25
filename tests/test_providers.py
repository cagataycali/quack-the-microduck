import json
from dataclasses import replace

import httpx
import openai
import pytest

from app import providers
from app.control import Controller
from app.protocol import Refused
from app.providers import Choice, ModelChoice
from app.sim import Simulator
from tests.conftest import brain_of, run_async
from tests.test_server import browser, sign_in

SECRET = "sk-test-never-return-this"
BASICS = {"personality": "", "agent_gestures": False}


def put(client, **agent):
    return client.put("/api/config", json={**BASICS, "agent": agent})


def option(body, name):
    return next(o for o in body["agent"]["options"] if o["id"] == name)


def test_swapping_remembers_each_provider_and_never_returns_keys(config):
    with browser(config) as client:
        assert client.post("/api/models", json={"provider": "local"}).status_code == 401
        sign_in(client, config)
        assert client.get("/api/config").json()["agent"]["provider"] == "local"
        assert "Add an API key" in put(client, provider="openai", model="gpt-test").json()["detail"]
        assert client.get("/api/config").json()["agent"]["provider"] == "local"
        first = put(client, provider="openai", model="gpt-test", api_key=SECRET)
        assert first.json()["model"] == "gpt-test" and option(first.json(), "openai")["has_key"]
        second = put(client, provider="anthropic", model="claude-opus-5-5", api_key=SECRET + "2")
        assert second.json()["agent"]["provider"] == "anthropic"
        back = put(client, provider="openai", model="gpt-test")
        assert back.is_success and option(back.json(), "anthropic")["has_key"]
        log = client.get("/api/log")
        assert "Agent · OpenAI · gpt-test" in log.text
        for response in (first, second, back, log):
            assert SECRET not in response.text
        assert put(client, provider="local").json()["model"] == "local-commands"
        assert client.put("/api/config", json=BASICS).json()["agent"]["provider"] == "local"
        assert put(client, provider="openai", model="gpt-test", api_key="").status_code == 409
        assert put(client, provider="other").status_code == 422
    with browser(config) as client:
        sign_in(client, config)
        assert option(client.get("/api/config").json(), "openai")["model"] == "gpt-test"


def test_a_saved_key_is_not_sent_to_a_different_server(config, store):
    def propose(**kwargs):
        return providers.propose(config, store, ModelChoice(provider="compatible", **kwargs))

    providers.save(store, propose(model="m", url="https://one.example/v1/", api_key=SECRET))
    assert providers.saved(config, store).url == "https://one.example/v1"
    assert propose(url="https://one.example/v1").key == SECRET
    assert propose(url="https://two.example/v1").key == ""
    assert SECRET not in repr(providers.saved(config, store)) + repr(
        ModelChoice(provider="openai", api_key=SECRET)
    )


@pytest.mark.parametrize(
    "url",
    [
        "file:///etc/passwd",
        "https://user:pass@example.com",
        "https://example.com/v1?key=1",
        "nonsense",
        "http://example.com/v1",
        "http://169.254.169.254/v1",
        "http://[::ffff:169.254.169.254]/v1",
        "http://2852039166/v1",
        "http://0.0.0.0:11434",
        "https://example.com:bad",
    ],
)
def test_unsafe_server_addresses_are_refused(url):
    with pytest.raises(Refused):
        providers.clean_url(url)


@pytest.mark.parametrize(
    "url",
    [
        "https://openrouter.ai/api/v1",
        "http://127.0.0.1:11434",
        "http://192.168.1.20:8000/v1",
        "http://mac.local:1234/v1",
    ],
)
def test_hosted_and_home_servers_are_allowed(url):
    assert providers.clean_url(url + "/") == url


def test_region_cannot_change_the_aws_host(config, store):
    with pytest.raises(Refused, match="region"):
        providers.propose(
            config, store, ModelChoice(provider="bedrock", model="m", region="evil.example/#")
        )


def test_the_model_of_the_host_is_the_default(config, store):
    assert providers.saved(config, store) == Choice("local"), "Without one it knows short commands"
    host = providers.saved(replace(config, model="host-model", region="eu-west-1"), store)
    assert (host.provider, host.model, host.region) == ("bedrock", "host-model", "eu-west-1")


@pytest.mark.parametrize(
    ("provider", "adapter"),
    [
        ("anthropic", "AnthropicModel"),
        ("openai", "OpenAIResponsesModel"),
        ("gemini", "GeminiModel"),
        ("bedrock", "BedrockModel"),
        ("ollama", "OllamaModel"),
        ("compatible", "OpenAIModel"),
    ],
)
def test_every_provider_builds_its_strands_adapter(provider, adapter):
    name = "claude-opus-5-5" if provider == "anthropic" else "test-model"
    model = providers.build(
        Choice(provider, name, SECRET, "http://127.0.0.1:9/v1", "us-east-1", effort="default")
    )
    assert type(model).__name__ == adapter and model.get_config()["model_id"] == name


@run_async
async def test_next_message_uses_the_new_provider_and_failures_hide_the_key(monkeypatch, config, store):
    built = []

    def build(choice):
        built.append(choice.provider)
        error = RuntimeError("bad key " + choice.key)
        error.status_code = 401
        raise error

    monkeypatch.setattr(providers, "build", build)
    brain = brain_of(Controller(config, Simulator(), store))
    assert [e async for e in brain.turn(None, "status")][-1]["type"] == "done" and not built
    for provider in ("openai", "gemini"):
        providers.save(store, Choice(provider, "m", SECRET))
        with pytest.raises(Refused, match="rejected the API key"):
            [e async for e in brain.turn(None, "status")]
    assert built == ["openai", "gemini"] and SECRET not in repr(store.recent()) and not brain.busy


@pytest.mark.parametrize(
    ("name", "limit", "effort"),
    [
        ("gpt-6.3-astra", 128000, "max"),
        ("gpt-5.4-mini-2026-03-17", 128000, "xhigh"),
        ("gpt-5", 128000, "high"),
        ("gpt-4.1", 32768, None),
        ("o4-mini", 100000, "high"),
        ("future-model", None, None),
    ],
)
def test_openai_request_respects_model_capabilities(name, limit, effort):
    model = providers.build(Choice("openai", name, SECRET))
    request = model._format_request([{"role": "user", "content": [{"text": "Hello"}]}])
    assert request.get("max_output_tokens") == limit
    assert request.get("reasoning") == ({"effort": effort} if effort else None)


def test_effort_and_detail_follow_the_model_and_enforce_capabilities(config, store):
    with browser(config) as client:
        sign_in(client, config)
        astra = {"provider": "openai", "model": "gpt-6.3-astra"}
        assert put(client, **astra, api_key=SECRET, effort="xhigh", verbosity="low").is_success
        assert put(client, provider="openai", model="gpt-4.1", effort="max").status_code == 409
        assert put(client, provider="openai", model="gpt-4.1").is_success
        assert providers.saved(config, store).effort == "auto"
        response = client.post("/api/models/options", json=astra)
        assert SECRET not in response.text
        assert response.json()["effort"] == "xhigh"
        assert put(client, **astra).is_success
        model = providers.build(providers.saved(config, store))
        assert model.get_config()["params"] == {
            "max_output_tokens": 128000,
            "reasoning": {"effort": "xhigh"},
            "text": {"verbosity": "low"},
        }
        assert put(client, **astra, effort="default").is_success
        assert "reasoning" not in providers.build(providers.saved(config, store)).get_config()["params"]


def test_claude_and_bedrock_requests_use_the_model_limit():
    msg = [{"role": "user", "content": [{"text": "Hello"}]}]
    opus = providers.build(Choice("anthropic", "claude-opus-5-5", SECRET)).format_request(msg)
    assert opus["max_tokens"] == 128_000
    assert opus["thinking"] == {"type": "adaptive", "display": "summarized"}
    assert opus["output_config"] == {"effort": "max"}
    nova = providers.build(
        Choice("bedrock", "us.amazon.nova-2-lite-v1:0", SECRET, region="us-east-1")
    ).format_request(msg)
    assert nova["additionalModelRequestFields"]["reasoningConfig"]["maxReasoningEffort"] == "high"
    assert "maxTokens" not in nova["inferenceConfig"]
    other = providers.build(Choice("bedrock", "custom-model", SECRET, region="us-east-1")).format_request(
        msg
    )
    assert "maxTokens" not in other["inferenceConfig"]
    assert "additionalModelRequestFields" not in other


def test_gemini_and_local_thinking(monkeypatch):
    import httpx

    model = providers.build(Choice("gemini", "gemini-3.1-pro-preview", SECRET))
    config = model.get_config()["params"]
    thinking = {"thinking_level": "HIGH", "include_thoughts": True}
    assert config == {"max_output_tokens": 65536, "thinking_config": thinking}
    url = "http://localhost:11434"

    def show(path, json, timeout):
        assert path == url + "/api/show" and json["model"] == "local"
        return httpx.Response(
            200, request=httpx.Request("POST", path), json={"thinking": {"values": ["low", "high"]}}
        )

    monkeypatch.setattr(httpx, "post", show)
    model = providers.build(Choice("ollama", "local", url=url))
    request = model.format_request([{"role": "user", "content": [{"text": "test"}]}])
    assert request["think"] == "high" and request["options"]["num_predict"] == -1
    other = providers.build(Choice("compatible", "test", url=url))
    assert not other.get_config().get("params")


def test_fast_is_per_model_and_does_not_change_effort(config, store):
    with browser(config) as client:
        sign_in(client, config)
        astra = {"provider": "openai", "model": "gpt-6.3-astra"}
        assert put(client, **astra, api_key=SECRET, tier="fast").is_success

        def request():
            return providers.build(providers.saved(config, store))._format_request(
                [{"role": "user", "content": [{"text": "Hi"}]}]
            )

        assert request()["service_tier"] == "fast"
        assert request()["reasoning"] == {"effort": "max"}
        assert put(client, provider="openai", model="future-model", tier="fast").status_code == 409
        assert put(client, provider="compatible", model="gpt-6.3-astra", tier="fast").status_code == 409
        assert put(client, provider="openai", model="gpt-6.2-sol").is_success
        assert "service_tier" not in request()
        assert put(client, **astra).is_success
        assert request()["service_tier"] == "fast"
        assert put(client, **astra, tier="default").is_success
        assert request()["service_tier"] == "default"


@pytest.mark.parametrize(
    "error, words",
    [
        (
            {
                "type": "insufficient_quota",
                "code": "organization_spend_limit_exceeded",
                "message": "Your limit.",
            },
            "The OpenAI account has reached its spending limit",
        ),
        (
            {"type": "insufficient_quota", "code": "insufficient_quota", "message": "No quota."},
            "out of credit",
        ),
        ({"type": "server_error", "code": None, "message": "Sorry."}, "having problems"),
        (
            {"code": "invalid_prompt", "message": "This prompt is not allowed\nfor org-AbC123."},
            "OpenAI broke off the answer. It says: This prompt is not allowed for ….",
        ),
        ({"code": "odd", "message": "The api_key sk-abc is odd."}, "Agent unavailable"),
    ],
)
@run_async
async def test_an_answer_that_breaks_off_says_why(error, words):
    """OpenAI has sent the status 200 by then, so only the event tells what is wrong."""
    event = f"event: error\ndata: {json.dumps({'type': 'error', 'error': error})}\n\n"
    transport = httpx.MockTransport(
        lambda _: httpx.Response(200, headers={"content-type": "text/event-stream"}, text=event)
    )
    model = providers.build(Choice("openai", "gpt-6.3-astra", "k"))
    model.client_args["http_client"] = httpx.AsyncClient(transport=transport)
    with pytest.raises(Exception) as broken:
        async for _ in model.stream([{"role": "user", "content": [{"text": "hi"}]}]):
            pass
    said = providers.explain("OpenAI", broken.value)
    assert words in said and "AbC123" not in said and "sk-" not in said


def streamed(*items):
    """An answer of OpenAI as it comes in, with these output items."""
    events = [{"type": "response.created", "response": {"id": "r"}}]
    for item in items:
        if item["type"] == "reasoning":
            events += [
                {"type": "response.reasoning_summary_text.delta", "delta": part["text"]}
                for part in item["summary"]
            ]
        elif item["type"] == "message":
            events.append({"type": "response.output_text.delta", "delta": item["content"][0]["text"]})
        else:
            added = {**item, "arguments": ""}
            events.append({"type": "response.output_item.added", "output_index": 0, "item": added})
        events.append({"type": "response.output_item.done", "output_index": 0, "item": item})
    done = {"id": "r", "object": "response", "status": "completed", "model": "m", "output": list(items)}
    events.append({"type": "response.completed", "response": done})
    text = "".join(f"event: {e['type']}\ndata: {json.dumps(e)}\n\n" for e in events)
    return httpx.Response(200, headers={"content-type": "text/event-stream"}, text=text)


def thought(key, *texts):
    summary = [{"type": "summary_text", "text": text} for text in texts]
    return {"type": "reasoning", "id": key, "summary": summary, "encrypted_content": "sealed"}


STATUS = {
    "type": "function_call",
    "id": "fc",
    "call_id": "one",
    "name": "duck_status",
    "arguments": "{}",
    "status": "completed",
}
FINE = {
    "type": "message",
    "id": "msg",
    "status": "completed",
    "role": "assistant",
    "content": [{"type": "output_text", "text": "I am fine.", "annotations": []}],
}


@pytest.mark.parametrize("given", [True, False])
@run_async
async def test_people_see_how_the_agent_came_to_its_answer(monkeypatch, config, store, given):
    """OpenAI gives summaries only when asked, and to some accounts not at all. Those get their answer without."""
    monkeypatch.setattr(providers, "silent", {})
    bodies = []

    def reply(request):
        bodies.append(body := json.loads(request.content))
        if "summary" in body["reasoning"] and not given:
            why = "Your organization must be verified to generate reasoning summaries."
            return httpx.Response(400, json={"error": {"message": why, "param": "reasoning.summary"}})
        first = not any(item.get("type") == "function_call_output" for item in body["input"])
        words = (
            ("**Looking first**\n\nThey ask how I am.", "**Next**\n\nI read my battery.") if given else ()
        )
        if first:
            return streamed(thought("rs1", *words), STATUS)
        return streamed(thought("rs2", *(["All is well."] if given else [])), FINE)

    original = openai.AsyncOpenAI
    monkeypatch.setattr(
        openai,
        "AsyncOpenAI",
        lambda **o: original(**o, http_client=httpx.AsyncClient(transport=httpx.MockTransport(reply))),
    )
    providers.save(store, Choice("openai", "gpt-6.3-astra", SECRET))
    brain = brain_of(Controller(config, Simulator(), store))
    events = [e async for e in brain.turn(None, "How are you?")]
    asked = ["summary" in body["reasoning"] for body in bodies]
    assert asked == ([True, True] if given else [True, False, False]), "It is refused once"
    seen = [(e["type"], e.get("text")) for e in events if e["type"] in ("reasoning", "tool_start", "text")]
    how = "**Looking first**\n\nThey ask how I am.\n\n**Next**\n\nI read my battery."
    before, after = ([("reasoning", how)], [("reasoning", "All is well.")]) if given else ([], [])
    assert seen == [*before, ("tool_start", None), *after, ("text", "I am fine.")]
    row = store.conversation()[-1]
    kinds = ["reasoning", "tool", "reasoning", "text"] if given else ["tool", "text"]
    assert row["text"] == "I am fine." and [p["type"] for p in row["parts"]] == kinds
    assert "I read my battery" not in str(store.shared()), (
        "Other agents get what it said, not how it came to it"
    )


@run_async
async def test_another_refusal_is_not_asked_twice(monkeypatch):
    monkeypatch.setattr(providers, "silent", {})
    bodies = []

    def reply(request):
        bodies.append(request)
        return httpx.Response(400, json={"error": {"message": "The input is odd.", "param": "x"}})

    model = providers.build(Choice("openai", "gpt-6.3-astra", "k"))
    model.client_args["http_client"] = httpx.AsyncClient(transport=httpx.MockTransport(reply))
    with pytest.raises(openai.BadRequestError):
        async for _ in model.stream([{"role": "user", "content": [{"text": "hi"}]}]):
            pass
    assert len(bodies) == 1 and not providers.silent
