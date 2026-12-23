"""motion.py: the docs site's moving pictures.

A line on its own in a page

    ::scene look-turn | Ask in plain words. The agent does the steps.
    ::clip find-moves | Simulate a move before your duck tries it.

becomes a figure. A scene is a recording from the dashboard's simulator (frontend/tools/scenes.mjs) that plays in
the dashboard's own 3D twin, with the chat that moved the duck beside it; js/docs.js loads the player when it comes
into view, and the transcript is written here so it reads without JavaScript too. A clip is a short video of the
dashboard itself (frontend/tools/clips.mjs). The landing page calls clip() and cue() as Jinja functions. A name
without its recording fails the build.
"""

import json
import re
from html import escape
from pathlib import Path

try:  # MkDocs brings markupsafe; the plain test environment reads this file without it.
    from markupsafe import Markup
except ImportError:  # pragma: no cover
    Markup = str

DOCS = Path(__file__).resolve().parent.parent
LINE = re.compile(r"^::(scene|clip) ([\w-]+)(?: *\| *(.+))?$", re.M)
KEYS = ["Q", "W", "E", "A", "S", "D"]


def _inline(caption: str) -> str:
    """A caption's **bold** and `code`, the only Markdown a caption needs."""
    text = escape(caption, quote=False)
    text = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", text)
    return re.sub(r"`(.+?)`", r"<code>\1</code>", text)


def _plain(caption: str) -> str:
    return re.sub(r"\*\*|`", "", caption)


def _load(kind: str, name: str) -> dict:
    path = DOCS / "media" / f"{kind}s" / f"{name}.json"
    if not path.exists():
        raise FileNotFoundError(f"No {kind} named {name}: record it with frontend/tools/{kind}s.mjs")
    return json.loads(path.read_text())


def _log(data: dict) -> str:
    """The chat of a scene as list items: what was asked, the tool that ran, what the duck answered."""
    lines = []
    for line in data["chat"]:
        text = escape(line["text"])
        if line["who"] == "tool":
            took = escape(line.get("took") or "")
            lines.append(
                f'<li class="scene__tool is-shown is-done"><i></i><b>{text}</b>'
                f'<em data-done="Done{" · " + took if took else ""}"></em></li>'
            )
        else:
            lines.append(f'<li class="scene__{line["who"]} is-shown"><span>{text}</span></li>')
    return "".join(lines)


def _keys(data: dict) -> str:
    if not data.get("keys"):
        return ""
    return (
        '<div class="scene__keys" aria-hidden="true">' + "".join(f"<kbd>{k}</kbd>" for k in KEYS) + "</div>"
    )


def scene(name: str, base: str = "", caption: str = "", size: str = "") -> Markup:
    data = _load("scene", name)
    base = base.rstrip("/") + "/" if base else ""
    lines = _log(data)
    keys = _keys(data)
    asks = any(line["who"] == "you" for line in data["chat"])
    composer = (
        '<div class="scene__composer" aria-hidden="true"><span class="scene__typed"></span>'
        '<span class="scene__ask">Ask Duck…</span><span class="scene__send"></span></div>'
        if asks
        else ""
    )
    said = next((line["text"] for line in data["chat"] if line["who"] == "you"), "")
    label = _plain(caption) or said or "The duck in the dashboard's 3D view"
    chat = (
        '<div class="scene__chat"><div class="scene__head" aria-hidden="true"><b>Chat</b><span>Simulated duck</span></div>'
        f'<ol class="scene__log" aria-label="Chat">{lines}</ol>{composer}</div>'
        if lines
        else ""
    )
    return Markup(
        f'<figure class="scene{" scene--" + size if size else ""}{"" if lines else " scene--solo"}" '
        f'data-scene="{base}media/scenes/{name}.json" data-model="{base}assets/motion/duck.bin" '
        f'data-motion="{base}assets/motion/motion.js" aria-label="{escape(label)}">'
        f'<div class="scene__stage">{keys}</div>{chat}'
        + (f"<figcaption>{_inline(caption)}</figcaption>" if caption else "")
        + "</figure>"
    )


def cue(name: str) -> Markup:
    """What stands in a chapter of the landing page while its duck acts the scene out: the keys, or the chat."""
    data = _load("scene", name)
    log = _log(data)
    return Markup(_keys(data) + (f'<ol class="scene__log" aria-label="Chat">{log}</ol>' if log else ""))


def clip(name: str, base: str = "", caption: str = "", size: str = "", html: bool = False) -> Markup:
    """html: the caption is the landing page's own markup, links and all, rather than a page's Markdown."""
    data = _load("clip", name)
    base = base.rstrip("/") + "/" if base else ""
    src = f"{base}media/clips/{name}"
    size = size or ("tall" if data["height"] > data["width"] else "")  # a phone's screen, not a dashboard's
    return Markup(
        f'<figure class="clip{" clip--" + size if size else ""}">'
        f'<div class="clip__frame"><video muted loop playsinline preload="none" data-autoplay '
        f'width="{data["width"]}" height="{data["height"]}" poster="{src}.jpg" '
        f'aria-label="{escape(data.get("about") or _plain(caption) or name)}">'
        f'<source src="{src}.mp4" type="video/mp4"></video></div>'
        + (f"<figcaption>{caption if html else _inline(caption)}</figcaption>" if caption else "")
        + "</figure>"
    )


def on_env(env, config, files):
    env.globals["scene"] = scene
    env.globals["clip"] = clip
    env.globals["cue"] = cue
    return env


def on_page_markdown(markdown: str, page, config, files):
    depth = page.url.count("/")
    base = "../" * depth or "./"

    def figure(match: re.Match) -> str:
        kind, name, caption = match[1], match[2], (match[3] or "").strip()
        made = scene if kind == "scene" else clip
        return "\n" + made(name, base, caption) + "\n"

    return LINE.sub(figure, markdown)
