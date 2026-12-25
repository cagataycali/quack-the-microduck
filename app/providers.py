import asyncio
import ipaddress
import json
import re
import time
from dataclasses import dataclass, field, replace
from typing import Literal
from urllib.parse import urlsplit

from pydantic import BaseModel, ConfigDict, Field

from . import generation
from .protocol import Refused

TIMEOUT = 600
# OpenAI gives summaries of the reasoning only to some accounts. After a refusal it is asked again an hour later.
REFUSED = 3600
silent = {}
REGION = re.compile(r"[a-z]{2}(?:-[a-z]+)+-[0-9]")
NOT_CHAT = re.compile(
    r"embed|tts|whisper|dall-e|image|moderation|realtime|transcribe|audio|sora|babbage"
    r"|davinci|instruct"
)


@dataclass(frozen=True)
class Provider:
    label: str
    key: str = ""
    model: str = ""
    url: str | None = None
    region: bool = False


PROVIDERS = {
    "local": Provider("Short commands"),
    "anthropic": Provider("Anthropic", "required", "claude-opus-5-5"),
    "openai": Provider("OpenAI", "required"),
    "gemini": Provider("Google Gemini", "required"),
    "bedrock": Provider("Amazon Bedrock", "optional", region=True),
    "ollama": Provider("Ollama", url="http://127.0.0.1:11434"),
    "compatible": Provider("OpenAI-compatible", "optional", url=""),
}


class ModelChoice(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    provider: Literal["local", "anthropic", "openai", "gemini", "bedrock", "ollama", "compatible"]
    model: str = Field(default="", max_length=200)
    api_key: str | None = Field(default=None, max_length=2048, repr=False)
    url: str | None = Field(default=None, max_length=300)
    region: str | None = Field(default=None, max_length=32)
    effort: (
        Literal["auto", "default", "enabled", "none", "minimal", "low", "medium", "high", "xhigh", "max"]
        | None
    ) = None
    tier: Literal["auto", "default", "fast"] | None = None
    verbosity: Literal["default", "low", "medium", "high"] | None = None


@dataclass(frozen=True)
class Choice:
    provider: str
    model: str = ""
    key: str = field(default="", repr=False)
    url: str = ""
    region: str = ""
    effort: str = "auto"
    verbosity: str = "default"
    tier: str = "auto"

    @property
    def service(self):
        return {"service_tier": self.tier} if self.tier != "auto" and generation.profile(self).fast else {}

    @property
    def settings_key(self):
        return "generation." + json.dumps([self.provider, self.model, self.url])

    @property
    def info(self):
        return PROVIDERS[self.provider]

    @property
    def cloud(self):
        return self.provider != "local"


def preferences(store, choice):
    values = store.get(choice.settings_key)
    return replace(choice, **json.loads(values)) if values else choice


def generation_options(choice):
    info = generation.profile(choice)
    return {
        "levels": info.levels,
        "output": info.output,
        "can_set_verbosity": info.verbosity,
        "fast_supported": info.fast,
        "tier": choice.tier,
        "effort": choice.effort,
        "verbosity": choice.verbosity,
    }


def saved(cfg, store, provider=""):
    provider = provider or store.get("provider") or ("bedrock" if cfg.model else "local")
    info = PROVIDERS[provider]
    default = cfg.model if provider == "bedrock" else info.model
    return preferences(
        store,
        Choice(
            provider,
            store.get("model." + provider) or default,
            store.get("key." + provider),
            store.get("url." + provider) or info.url or "",
            (store.get("region") or cfg.region) if info.region else "",
        ),
    )


def describe(cfg, store):
    options = []
    for name, info in PROVIDERS.items():
        item = saved(cfg, store, name)
        options.append(
            {
                "id": name,
                "label": info.label,
                "model": item.model,
                "key": info.key,
                "has_key": bool(item.key),
                "url": None if info.url is None else item.url,
                "region": item.region if info.region else None,
                "generation": generation_options(item),
            }
        )
    return {"provider": saved(cfg, store).provider, "locked": False, "options": options}


def clean_url(text):
    text = text.strip().rstrip("/")
    try:
        url = urlsplit(text)
        host, _ = url.hostname or "", url.port
    except ValueError:
        host = ""
    if (
        not host
        or not text.isascii()
        or not text.isprintable()
        or " " in text
        or url.scheme not in ("http", "https")
        or url.username is not None
        or url.query
        or url.fragment
    ):
        raise Refused("Enter a base URL such as https://example.com/v1")
    try:
        ip = ipaddress.ip_address(host)
        ip = getattr(ip, "ipv4_mapped", None) or ip
    except ValueError:
        ip = None
    if ip and (ip.is_link_local or ip.is_multicast or ip.is_unspecified):
        raise Refused("That address cannot host a model")
    nearby = (
        ip.is_private
        if ip
        else (
            host in ("localhost", "host.docker.internal")
            or host.endswith((".local", ".lan"))
            or ("." not in host and host[0].isalpha())
        )
    )
    if url.scheme == "http" and not nearby:
        raise Refused("Use HTTPS for a server outside your own network")
    return text


def propose(cfg, store, body):
    old = saved(cfg, store, body.provider)
    info = old.info
    if body.provider == "local":
        return old
    model = body.model.strip()
    if not model.isprintable():
        raise Refused("Check the model ID")
    url = old.url
    if info.url is not None and body.url is not None:
        url = clean_url(body.url) if body.url.strip() else info.url
    region = old.region
    if info.region and body.region is not None:
        region = body.region.strip()

        if not REGION.fullmatch(region):
            raise Refused("Enter an AWS region such as us-east-1")
    key = old.key
    if body.api_key is not None:
        key = body.api_key.strip() if info.key else ""
        if not key.isascii() or not key.isprintable() or " " in key:
            raise Refused("Paste the API key on its own, without spaces")
    elif url != old.url:
        key = ""
    choice = preferences(store, Choice(body.provider, model, key, url, region))
    profile = generation.profile(choice)
    if body.tier not in (None, "auto") and not profile.fast:
        raise Refused("This model does not support the selected processing tier.")
    if body.effort and body.effort not in ("auto", "default", *profile.levels):
        raise Refused("Choose a reasoning level supported by this model.")
    if body.verbosity and body.verbosity != "default" and not profile.verbosity:
        raise Refused("This model does not support verbosity control.")
    return replace(
        choice,
        effort=body.effort or choice.effort,
        verbosity=body.verbosity or choice.verbosity,
        tier=body.tier or choice.tier,
    )


def usable(choice, *, model=True):
    if choice.info.key == "required" and not choice.key:
        raise Refused(f"Add an API key for {choice.info.label}")
    if choice.info.url is not None and not choice.url:
        raise Refused("Enter the server's base URL")
    if model and choice.cloud and not choice.model:
        raise Refused("Choose a model")
    return choice


def save(store, choice):
    store.put("provider", choice.provider)
    if not choice.cloud:
        return
    store.put("model." + choice.provider, choice.model)
    store.put(
        choice.settings_key,
        json.dumps({"effort": choice.effort, "verbosity": choice.verbosity, "tier": choice.tier}),
    )
    if choice.info.key:
        store.put("key." + choice.provider, choice.key)
    if choice.info.url is not None:
        store.put("url." + choice.provider, choice.url)
    if choice.info.region:
        store.put("region", choice.region)


def explains(key):
    """Whether OpenAI may be asked for a summary of the reasoning with this key."""
    return time.monotonic() >= silent.get(key, 0)


def unexplained(exc):
    """Whether OpenAI refused a request because the account gets no summaries of the reasoning."""
    return getattr(exc, "status_code", None) in (400, 403) and "summar" in str(exc).lower()


def hush(key):
    silent[key] = time.monotonic() + REFUSED
    print("OpenAI gives this account no summaries of the reasoning")


def openai_model(client, choice, params):
    """OpenAI's model, which says how it came to its answer where the account gets that."""
    from strands.models.openai_responses import OpenAIResponsesModel

    class Explaining(OpenAIResponsesModel):
        async def stream(self, *args, **kwargs):
            asked = explains(choice.key)
            if asked:
                self.config["params"] = {
                    **params,
                    "reasoning": {**params.get("reasoning", {}), "summary": "auto"},
                }
            begun = False
            try:
                async for chunk in paragraphs(super().stream(*args, **kwargs)):
                    begun = True
                    yield chunk
                return
            except Exception as exc:
                if begun or not asked or not unexplained(exc):
                    raise
            self.config["params"] = params
            async for chunk in super().stream(*args, **kwargs):
                if not begun:
                    begun = True
                    hush(choice.key)
                yield chunk

    return Explaining(client_args=client, model_id=choice.model, params=params)


async def paragraphs(chunks):
    """A summary comes in several parts, which run into each other in the stream. The finished item holds them apart."""
    held = []
    async for chunk in chunks:
        delta = (chunk.get("contentBlockDelta") or {}).get("delta") or {}
        thought = delta.get("reasoningContent") or {}
        if "text" in thought:
            held.append(thought["text"])
            continue
        parts = ((thought.get("providerData") or {}).get("data") or {}).get("summary") or []
        if apart := [text for part in parts if (text := part.get("text", "").strip())]:
            held = ["\n\n".join(apart)]
        if held and (thought or "contentBlockStop" in chunk):
            yield {"contentBlockDelta": {"delta": {"reasoningContent": {"text": "".join(held)}}}}
            held = []
        yield chunk


def build(choice):
    client = {"api_key": choice.key, "timeout": TIMEOUT, "max_retries": 1}
    info = generation.profile(choice)
    effort = info.effort(choice)
    params = {}
    if choice.provider == "anthropic":
        from strands.models.anthropic import AnthropicModel

        if not info.output:
            info = generation.discover_claude(client, choice.model)
        if not info.output:
            raise Refused("Anthropic did not report this model's output limit. Check the model ID.")
        return AnthropicModel(
            client_args=client,
            model_id=choice.model,
            max_tokens=info.output,
            params=generation.claude_params(info, info.effort(choice)),
        )
    if choice.provider == "openai":
        params.update(choice.service)
        if effort:
            params["reasoning"] = {"effort": effort}
        if info.verbosity and choice.verbosity != "default":
            params["text"] = {"verbosity": choice.verbosity}
        if info.output:
            params["max_output_tokens"] = info.output
        if info.levels:
            return openai_model(client, choice, params)
        from strands.models.openai_responses import OpenAIResponsesModel

        return OpenAIResponsesModel(client_args=client, model_id=choice.model, params=params)
    if choice.provider == "gemini":
        from strands.models.gemini import GeminiModel

        if info.output:
            params["max_output_tokens"] = info.output
        if effort:
            params["thinking_config"] = (
                {"thinking_budget": info.budget} if info.budget else {"thinking_level": effort.upper()}
            )
            params["thinking_config"]["include_thoughts"] = True
        return GeminiModel(
            client_args={"api_key": choice.key, "http_options": {"timeout": TIMEOUT * 1000}},
            model_id=choice.model,
            params=params,
        )
    if choice.provider == "ollama":
        from strands.models.ollama import OllamaModel

        return OllamaModel(
            choice.url,
            ollama_client_args={"timeout": TIMEOUT},
            model_id=choice.model,
            max_tokens=-1,
            additional_args=generation.ollama_thinking(choice),
        )
    if choice.provider == "compatible":
        from strands.models.openai import OpenAIModel

        if effort:
            params["reasoning_effort"] = effort
        if info.output:
            params["max_completion_tokens"] = info.output
        return OpenAIModel(
            client_args={**client, "api_key": choice.key or "none", "base_url": choice.url},
            model_id=choice.model,
            params=params,
        )
    from strands.models import BedrockModel

    config = {"api_key": choice.key} if choice.key else {}
    if effort:
        if info.mode == "nova":
            config["additional_request_fields"] = {
                "reasoningConfig": {"type": "enabled", "maxReasoningEffort": effort}
            }
            if effort == "high":
                config["max_tokens"] = None
        else:
            config["additional_request_fields"] = generation.claude_params(info, effort)
    return BedrockModel(model_id=choice.model, region_name=choice.region, **config)


def bedrock_models(choice):
    import boto3
    from botocore import UNSIGNED
    from botocore.config import Config

    options = {"connect_timeout": 3, "read_timeout": 5, "retries": {"total_max_attempts": 1}}
    if choice.key:
        options["signature_version"] = UNSIGNED
    client = boto3.Session().client("bedrock", region_name=choice.region, config=Config(**options))
    if choice.key:

        def bearer(request, **_):
            request.headers["Authorization"] = "Bearer " + choice.key

        client.meta.events.register("before-send.bedrock.*", bearer)
    profiles = client.list_inference_profiles(maxResults=1000)["inferenceProfileSummaries"]
    direct = client.list_foundation_models(byInferenceType="ON_DEMAND", byOutputModality="TEXT")
    return [p["inferenceProfileId"] for p in profiles if p["status"] == "ACTIVE"] + [
        m["modelId"] for m in direct["modelSummaries"]
    ]


async def fetch_models(choice):
    client = {"api_key": choice.key or "none", "timeout": 6, "max_retries": 0}
    if choice.provider == "anthropic":
        from anthropic import AsyncAnthropic

        async with AsyncAnthropic(**client) as api:
            return [m.id async for m in api.models.list(limit=100)]
    if choice.provider in ("openai", "compatible"):
        from openai import AsyncOpenAI

        if choice.provider == "compatible":
            client["base_url"] = choice.url
        async with AsyncOpenAI(**client) as api:
            names = [m.id async for m in api.models.list()]
        return [n for n in names if choice.provider == "compatible" or not NOT_CHAT.search(n)]
    if choice.provider == "gemini":
        from google import genai

        api = genai.Client(api_key=choice.key, http_options={"timeout": 6000}).aio
        try:
            return [
                m.name.removeprefix("models/")
                async for m in await api.models.list()
                if "generateContent" in (m.supported_actions or [])
            ]
        finally:
            await api.aclose()
    if choice.provider == "ollama":
        from ollama import AsyncClient

        return [m.model for m in (await AsyncClient(choice.url, timeout=6).list()).models]
    return bedrock_models(choice)


async def catalog(choice):
    if not choice.cloud:
        return []
    usable(choice, model=False)
    try:
        names = await asyncio.to_thread(asyncio.run, asyncio.wait_for(fetch_models(choice), 7))
    except Exception as exc:
        raise Refused(explain(choice.info.label, exc)) from None
    return sorted({n for n in names if n and len(n) <= 200})


def status_of(exc):
    response = getattr(exc, "response", None)

    for value in (
        getattr(exc, "status_code", None),
        getattr(exc, "code", None),
        getattr(response, "status_code", None),
    ):
        if isinstance(value, int) and 400 <= value < 600:
            return value
    return (
        response.get("ResponseMetadata", {}).get("HTTPStatusCode") if isinstance(response, dict) else None
    )


# What a provider writes when it breaks off an answer that it had begun. By then the answer has the status 200.
BROKEN_OFF = {
    "invalid_api_key": 401,
    "model_not_found": 404,
    "insufficient_quota": 429,
    "billing_not_active": 429,
    "rate_limit_exceeded": 429,
    "server_error": 500,
    "server_is_overloaded": 503,
}


def spent(codes):
    """Whether a limit that the account has set for itself is reached. That is not the same as being out of credit."""
    return any("spend_limit" in code or "hard_limit" in code for code in codes)


def meant(codes):
    """The HTTP status that such an error has when it comes before the answer, or None."""
    return next(filter(None, map(BROKEN_OFF.get, codes)), None) or (429 if spent(codes) else None)


def codes_of(exc):
    """The provider's own names for what went wrong, the most exact one first."""
    body = getattr(exc, "body", None)
    body = body if isinstance(body, dict) else {}
    found = (getattr(exc, "code", None), body.get("code"), body.get("type"))
    return list(dict.fromkeys(c for c in found if isinstance(c, str) and c))


def said_by(exc):
    """The provider's own words, without anything that belongs to the account."""
    body = getattr(exc, "body", None)
    words = body.get("message") if isinstance(body, dict) else None
    if not isinstance(words, str) or re.search(r"(?i)bearer|password|secret|api.?key", words):
        return ""
    words = re.sub(r"\b(?:org|proj|req|resp|sk|user|key)[-_][\w-]+", "…", " ".join(words.split()))
    return words if len(words) <= 240 else words[:239].rstrip() + "…"


def explain(label, exc, hint="Choose a chat model that supports tools."):
    status, names, said, capped = None, set(), "", False
    bad_key = False
    while exc is not None and len(names) < 20:
        names.update(c.__name__ for c in type(exc).__mro__)
        status = status or status_of(exc) or meant(codes_of(exc))
        said = said or said_by(exc)
        capped = capped or spent(codes_of(exc))

        reason = str(exc).lower()
        bad_key = bad_key or "api key not valid" in reason or "invalid_api_key" in reason
        if "is not found for api version" in reason or "model_not_found" in reason:
            status = status or 404
        exc = exc.__cause__ or exc.__context__
    if capped:
        return (
            f"The {label} account has reached its spending limit. Raise the limit there. More credit or another key "
            "of the same account does not help."
        )
    if status == 401 or bad_key:
        return f"{label} rejected the API key. Check it in Settings."
    if names & {"NoCredentialsError", "TokenRetrievalError", "SSOError"}:
        return "No AWS credentials found. Add a Bedrock API key in Settings."
    if status == 403:
        return f"{label} denied access. Check the key's permissions and the model."
    if status == 404:
        return f"{label} could not find that model or address. Check it in Settings."
    if status == 429 or "ModelThrottledException" in names:
        return f"{label} is limiting requests, or the account is out of credit."
    if status and status >= 500:
        return f"{label} is having problems. Try again shortly."
    if status:
        return f"{label} refused the request. {hint}"
    if "MaxTokensReachedException" in names:
        return "The reply reached its length limit. Try a shorter question."
    if names & {"TimeoutError", "APITimeoutError", "TimeoutException", "ReadTimeoutError"}:
        return f"{label} took too long to answer."
    if names & {"APIConnectionError", "ConnectionError", "TransportError", "HTTPClientError"}:
        return f"Could not reach {label}."
    if said:
        return f"{label} broke off the answer. It says: {said}"
    return "Agent unavailable. Check the provider, model and key in Settings."
