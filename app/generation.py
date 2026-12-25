import re
from dataclasses import dataclass, replace

from strands.models._model_info import lookup_model_info

LEVELS = ("low", "medium", "high")
EXTRA = (*LEVELS, "xhigh")
MAXIMUM = (*EXTRA, "max")


@dataclass(frozen=True)
class Profile:
    levels: tuple[str, ...] = ()
    output: int | None = None
    verbosity: bool = False
    mode: str = ""
    budget: int | None = None
    fast: bool = False

    def effort(self, choice):
        if choice.effort == "default" or not self.levels:
            return None
        return choice.effort if choice.effort in self.levels else self.levels[-1]


def openai(name):
    name = re.sub(r"-\d{4}-\d{2}-\d{2}$", "", name)
    if name in {
        "gpt-6.3-astra",
        "gpt-6.2-astra",
        "gpt-6.2-sol",
        "gpt-6.1-sol",
        "gpt-6.1-terra",
        "gpt-6-astra",
        "gpt-6-sol",
        "gpt-6-luna",
    }:
        return Profile(MAXIMUM, 128_000, True, fast=True)
    if name in {"gpt-5.5", "gpt-5.4", "gpt-5.4-mini", "gpt-5.4-nano", "gpt-5.2"}:
        return Profile(("none", *EXTRA), 128_000, True)
    if name in {"gpt-5.3-codex", "gpt-5.2-codex", "gpt-5.1-codex-max"}:
        return Profile(EXTRA, 128_000)
    if name in {"gpt-5.4-pro", "gpt-5.5-pro", "gpt-5.2-pro"}:
        return Profile(("medium", "high", "xhigh"), 128_000)
    if name in {"gpt-5.1", "gpt-5", "gpt-5-mini", "gpt-5-nano"}:
        return Profile(("none" if name == "gpt-5.1" else "minimal", *LEVELS), 128_000, True)
    if name in {"o1", "o3", "o3-mini", "o4-mini"}:
        return Profile(LEVELS, 100_000)
    if name in {"gpt-4.1", "gpt-4.1-mini", "gpt-4.1-nano"}:
        return Profile(output=32_768)
    if name in {"gpt-4o", "gpt-4o-mini"}:
        return Profile(output=16_384)
    return Profile()


def claude(name):
    output = lookup_model_info(name).limits.max_output_tokens
    if re.match(r"claude-(?:opus-4-[78]|(?:opus|sonnet|haiku|mythos|fable)-5)(?:-|$)", name):
        return Profile(MAXIMUM, output, mode="adaptive")
    if re.match(r"claude-(?:(?:opus|sonnet)-4-6|mythos-preview)(?:-|$)", name):
        return Profile((*LEVELS, "max"), output, mode="adaptive")
    if name.startswith("claude-opus-4-5"):
        return Profile(LEVELS, output, mode="effort")
    if output and re.match(r"claude-(?:3-7-sonnet|(?:opus|sonnet|haiku)-4)(?:-|$)", name):
        return Profile(("enabled",), output, mode="budget", budget=output - 1)
    return Profile(output=output)


def gemini(name):
    if name.startswith(("gemini-4-neon", "gemini-4-hydrogen")):
        return Profile(EXTRA, 65_536)
    if name.startswith(("gemini-4-carbon", "gemini-3.1-pro", "gemini-3.8-flash")):
        return Profile(LEVELS, 65_536)
    if name.startswith("gemini-3-pro"):
        return Profile(("low", "high"), 65_536)
    if re.match(r"gemini-3(?:\.\d+)?-flash", name):
        return Profile(("minimal", *LEVELS), 65_536)
    if name.startswith(("gemini-2.5-pro", "gemini-2.5-flash")):
        return Profile(("enabled",), 65_536, mode="budget", budget=32768 if "-pro" in name else 24576)
    return Profile()


def profile(choice):
    name = choice.model.lower()
    if choice.provider == "openai":
        return openai(name)
    if choice.provider == "compatible":
        model = name.removeprefix("openai/")
        if model.startswith("gpt-oss-"):
            return Profile(LEVELS)
        return replace(openai(model), verbosity=False, fast=False)
    if choice.provider == "gemini":
        return gemini(name.removeprefix("models/"))
    if choice.provider == "anthropic":
        return claude(name)
    if choice.provider == "bedrock":
        if "anthropic.claude-" in name:
            return claude(name.partition("anthropic.")[2].replace(".", "-"))
        if "amazon.nova-2-lite" in name or "amazon.nova-2-pro" in name:
            return Profile(LEVELS, mode="nova")
    return Profile()


def claude_params(info, effort):
    if not effort:
        return {}
    if info.mode == "budget":
        return {"thinking": {"type": "enabled", "budget_tokens": info.budget}}
    params = {"output_config": {"effort": effort}}
    if info.mode == "adaptive":
        # Newer models keep the text of their thinking back unless it is asked for.
        params["thinking"] = {"type": "adaptive", "display": "summarized"}
    return params


def discover_claude(client, model):
    from anthropic import Anthropic

    with Anthropic(**client) as api:
        details = api.models.retrieve(model)
    capabilities = details.capabilities
    limits = details.max_tokens
    if capabilities and capabilities.effort.supported:
        levels = tuple(
            k for k in MAXIMUM if getattr(getattr(capabilities.effort, k, None), "supported", False)
        )
        mode = "adaptive" if capabilities.thinking.types.adaptive.supported else "effort"
        return Profile(levels, limits, mode=mode)
    if capabilities and limits and capabilities.thinking.types.enabled.supported:
        return Profile(("enabled",), limits, mode="budget", budget=limits - 1)
    return Profile(output=limits)


def ollama_thinking(choice):
    import httpx

    if choice.effort == "default":
        return {}
    try:
        response = httpx.post(choice.url + "/api/show", json={"model": choice.model}, timeout=5)
        details = response.raise_for_status().json()
    except (httpx.HTTPError, ValueError):
        details = {}
    if not isinstance(details, dict):
        return {}
    thinking = details.get("thinking")
    values = thinking.get("values") if isinstance(thinking, dict) else None
    if isinstance(values, list) and values:
        for value in (*reversed(MAXIMUM), True):
            if value in values:
                return {"think": value}
        return {}
    if choice.model.split(":")[0] == "gpt-oss":
        return {"think": "high"}
    if "thinking" in (details.get("capabilities") or []):
        return {"think": True}
    return {}
