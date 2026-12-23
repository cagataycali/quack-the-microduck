"""motion.py: the docs site's moving pictures.

A line on its own in a page

    ::scene look-turn | Ask in plain words. The agent does the steps.
    ::clip find-moves | Simulate a move before your duck tries it.

becomes a figure. After || a clip may have another caption for phones, whose film shows another screen. A scene is a recording from the dashboard's simulator (frontend/tools/scenes.mjs) that plays in
the dashboard's own 3D twin, with the words that moved the duck beside it; js/docs.js loads the player when it comes
into view, and the transcript is written here so it reads without JavaScript too. A clip is a short video of the
dashboard itself (frontend/tools/clips.mjs). When there is a <name>-phone clip too, phones show that one. The landing
page calls clip() and cue() as Jinja functions. A name without its recording fails the build.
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
    return re.sub(r"\*\*|`", "", caption.partition(" || ")[0])


def _captions(caption: str) -> str:
    """The words under a clip; after || those for a phone, where the film shows a phone's screen."""
    wide, _, small = caption.partition(" || ")
    if not small:
        return _inline(caption)
    return f'<span class="clip__said--wide">{_inline(wide)}</span><span class="clip__said--phone">{_inline(small)}</span>'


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


def scene(name: str, base: str = "", caption: str = "", label: str = "") -> Markup:
    data = _load("scene", name)
    base = base.rstrip("/") + "/" if base else ""
    lines = _log(data)
    said = next((line["text"] for line in data["chat"] if line["who"] == "you"), "")
    label = label or _plain(caption) or said or "The duck in the dashboard's 3D view"
    # While a request is being typed it stands where its bubble will be.
    typing = (
        '<div class="scene__typing" aria-hidden="true"><span class="scene__typed"></span></div>'
        if said
        else ""
    )
    chat = (
        f'<div class="scene__chat">{typing}<ol class="scene__log" aria-label="Chat">{lines}</ol></div>'
        if lines
        else ""
    )
    return Markup(
        f'<figure class="scene{"" if lines else " scene--solo"}" '
        f'data-scene="{base}media/scenes/{name}.json" data-model="{base}assets/motion/duck.bin" '
        f'data-motion="{base}assets/motion/motion.js" aria-label="{escape(label)}">'
        f'<div class="scene__stage"><noscript><img class="scene__still" src="{base}media/story/duck.webp" alt=""></noscript>'
        f"{_keys(data)}</div>{chat}"
        + (f"<figcaption>{_inline(caption)}</figcaption>" if caption else "")
        + "</figure>"
    )


def cue(name: str) -> Markup:
    """What stands in a chapter of the landing page while its duck acts the scene out: the keys, or the chat."""
    data = _load("scene", name)
    log = _log(data)
    return Markup(_keys(data) + (f'<ol class="scene__log" aria-label="Chat">{log}</ol>' if log else ""))


def _video(name: str, base: str, fallback: str = "", kind: str = "") -> str:
    data = _load("clip", name)
    src = f"{base}media/clips/{name}"
    return (
        f'<div class="clip__frame{kind}"><video muted loop playsinline preload="none" data-autoplay '
        f'width="{data["width"]}" height="{data["height"]}" poster="{src}.jpg" '
        f'aria-label="{escape(data.get("about") or fallback or name)}">'
        f'<source src="{src}.mp4" type="video/mp4"></video></div>'
    )


def clip(name: str, base: str = "", caption: str = "", size: str = "", html: bool = False) -> Markup:
    """html: the caption is the landing page's own markup, links and all, rather than a page's Markdown."""
    data = _load("clip", name)
    base = base.rstrip("/") + "/" if base else ""
    size = size or ("tall" if data["height"] > data["width"] else "")  # a phone's screen, not a dashboard's
    small = (DOCS / "media" / "clips" / f"{name}-phone.json").exists()
    films = _video(name, base, _plain(caption), " clip__frame--wide" if small else "")
    if small:
        films += _video(f"{name}-phone", base, _plain(caption), " clip__frame--phone")
    return Markup(
        f'<figure class="clip{" clip--" + size if size else ""}">{films}'
        + (f"<figcaption>{caption if html else _captions(caption)}</figcaption>" if caption else "")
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
