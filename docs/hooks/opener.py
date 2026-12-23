"""mkdocs hook: how a page opens, GitHub alerts, tables that fit a phone, the gallery of moves, and the build facts.

Every page opens with its title and one sentence. The sentence is the page's own first paragraph, so the Markdown reads
the same on GitHub; pages whose text is fixed or generated have it as `dek` in docs/hooks/pages.yml instead. It is also
the page's description for search engines and link previews. `needs` becomes one line under it.

A page with `open` in pages.yml opens like a chapter: the title, the sentence and one large film or picture across the
whole page, above the sidebars (docs/overrides/main.html puts it there). A `shot` is the site's own duck in 3D, which
the reader's scrolling flies around while the title makes room for the first thing to do (frontend/src/docs/opening.ts,
stylesheets/open.css). That first thing is the page's first paragraph that begins in bold; what stands before it, such
as the commands of the Quickstart, stays with the title.

GitHub alerts (`> [!WARNING]` and friends) become admonitions, so a page can call something out in a way that reads well
on GitHub and on the site alike.

Tables: every cell learns the title of its column, so a phone can show a row as a short block (stylesheets/duck.css)
instead of squeezing the columns. This happens at build time and works without JavaScript.

The gallery: docs/moves.md holds a table of moves for GitHub between two comments. The site draws the same moves, from
extra.moves in mkdocs.yml, as a shelf.

The ledger (config.extra.ledger) holds what the footer shows: the source commit and the day of the build.
"""

from __future__ import annotations

import datetime
import importlib.util
import logging
import re
import sys
from html import escape, unescape
from pathlib import Path

import yaml

HERE = Path(__file__).resolve().parent
DOCS = HERE.parent
log = logging.getLogger("mkdocs.hooks.opener")

_ALERT = re.compile(r"^> \[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\][ \t]*\n((?:>.*\n?)*)", re.M)
ALERTS = {"NOTE": "note", "TIP": "tip", "IMPORTANT": "info", "WARNING": "warning", "CAUTION": "danger"}
PAGES: dict = {}


def _sibling(name: str):
    """Another hook of this folder, loaded once."""
    if name not in sys.modules:
        spec = importlib.util.spec_from_file_location(name, HERE / f"{name}.py")
        module = importlib.util.module_from_spec(spec)
        sys.modules[name] = module
        spec.loader.exec_module(module)
    return sys.modules[name]


def alerts(markdown: str) -> str:
    def admonition(m):
        kind = m.group(1)
        body = re.sub(r"^> ?", "", m.group(2), flags=re.M).rstrip("\n")
        indented = "\n".join(("    " + line) if line.strip() else "" for line in body.splitlines())
        return f'!!! {ALERTS[kind]} "{kind.title()}"\n{indented}\n'

    return _ALERT.sub(admonition, markdown)


# ------------------------------------------------------------------ the opening of a page

# The title and the paragraph after it, when that paragraph is plain words: no link, picture, list, table or code.
_LEAD = re.compile(r"\A\s*(# [^\n]+)\n+(?![-*>|`!<:#]|\d+\. )([^\n\[`<]+)(?:\n+|\Z)")
_H1 = re.compile(r"<h1[^>]*>.*?</h1>\s*", re.S)


def lead(markdown: str) -> tuple[str, str]:
    """(the page's first sentence, the page without it), or ("", the page) when it does not start with one."""
    m = _LEAD.match(markdown)
    return (m[2].strip(), f"{m[1]}\n\n{markdown[m.end() :]}") if m else ("", markdown)


def mark(markdown: str) -> str:
    """The text of a page with a shot, with marks around what belongs to the title and around the first thing to do."""
    start = markdown.index("\n", markdown.index("# ")) + 1
    end = re.search(r"^## ", markdown[start:], re.M)
    intro = markdown[start : start + end.start()] if end else markdown[start:]
    first = re.search(r"^\*\*[^\n]+\n", intro, re.M)
    if not first:
        raise ValueError("a page with a shot needs a paragraph that begins in bold: the first thing to do")
    parts = intro[: first.start()], first[0], intro[first.end() :]
    marks = "<!--open:more-->", "<!--open:first-->", "<!--open:end-->"
    made = "\n\n".join(text.strip() for pair in zip(marks, parts, strict=True) for text in pair)
    return f"{markdown[:start]}\n{made}\n\n{markdown[start + len(intro) :]}"


_MARKED = re.compile(r"<!--open:more-->(.*?)<!--open:first-->(.*?)<!--open:end-->", re.S)
# The duck acts out a recorded scene. Where that scene is about keys or a chat, they stand beside the first thing to do.
CUES = ("drive", "talk", "teach")
# The measures around the duck of "What is MicroDuck?". The page's first paragraph says the same in words.
FACTS = (
    '<div class="open__facts" aria-hidden="true"><i></i><b>25 cm</b><span class="is-head">Camera and distance sensor</span>'
    '<span class="is-legs">15 motors</span><span class="is-feet">825 g</span></div>'
)


def shot(spec: str, title: str, more: str, first: str, base: str) -> str:
    """The head of a page with a shot. `spec` is its line in pages.yml: shot <name> <scene> | <what it shows>."""
    what, _, label = (part.strip() for part in spec.partition("|"))
    _, name, scene = what.split()
    cue = f'<div class="open__cue">{_sibling("motion").cue(scene)}</div>' if name in CUES else ""
    for needed in (f"media/scenes/{scene}.json", f"media/open/{name}.webp"):
        if not (DOCS / needed).is_file():
            raise FileNotFoundError(f"docs/hooks/pages.yml: {spec!r} needs docs/{needed}")
    stills = "".join(
        f'<img class="open__still{f" only-{only}" if only else ""}" src="{base}{src}" '
        f'srcset="{base}{src.replace(".webp", "-small.webp")} 450w, {base}{src} 900w" '
        f'sizes="(max-width: 59.9375em) 42vh, 70vh" width="900" height="900" '
        f'alt="{escape(label)}" fetchpriority="high">'
        for src, only in drawn(f"media/open/{name}.webp")
    )
    pad = f' data-pad="{base}media/scenes/pad.json"' if name == "drive" else ""
    then = f'<div class="open__first md-typeset">{first}{cue}</div>' if first else ""
    return (
        f'<header class="md-content open open--shot open--{name}" data-opening="{name}" '
        f'data-scene="{base}media/scenes/{scene}.json" data-model="{base}assets/motion/duck.bin" '
        f'data-motion="{base}assets/motion/motion.js"{pad}><div class="open__stick">'
        f'<div class="open__stage">{stills}{FACTS if name == "about" else ""}</div>'
        f'<div class="open__text md-typeset">{title}{more}</div>{then}</div></header>'
    )


def drawing(name: str, base: str, tag: str = "figure") -> str:
    """A drawing beside this file. Its parts are numbered (data-part), so that it can grow (docs/stylesheets/open.css)."""
    drawn = (HERE / f"{name}.html").read_text(encoding="utf-8")
    return f'<{tag} class="drawing">{drawn.replace("{base}", base)}</{tag}>'


SETUP = '<div class="setup" markdown>'


def setup(markdown: str, base: str) -> str:
    """The numbered steps of "Give your duck a home" stand in a <div class="setup">. On the site the house stands beside
    them and has what the reader has done so far (docs/js/docs.js)."""
    house = " ".join(drawing("home", base, "div").split())
    figure = f'<figure class="setup__house" aria-hidden="true">{house}</figure>'
    return re.sub(rf"({re.escape(SETUP)}\n+## [^\n]+\n)", lambda m: f"{m[1]}\n{figure}\n", markdown)


def figure(spec: str, base: str) -> str:
    """What a chapter opens with: `clip arena`, `picture media/x.webp | what it shows` or `drawing home`."""
    what, _, label = (part.strip() for part in spec.partition("|"))
    kind, _, name = what.partition(" ")
    if kind == "clip":
        return _sibling("motion").clip(name, base, size="open")
    if kind == "drawing":
        return drawing(name, base)
    if kind != "picture" or not (DOCS / name).is_file():
        raise FileNotFoundError(f"docs/hooks/pages.yml: nothing to open with at {spec!r}")
    return f'<figure class="picture"><img src="{base}{name}" alt="{escape(label)}" fetchpriority="high"></figure>'


def opening(title: str, dek: str, info: dict, base: str, more: str = "", first: str = "") -> str:
    """The head of a page. `title` is the page's rendered H1, id and all."""
    title = re.sub(r'<a class="headerlink".*?</a>', "", title, flags=re.S).strip()
    text = f'<p class="dek">{escape(dek, quote=False)}</p>' if dek else ""
    if info.get("needs"):
        text += f'<p class="needs">You need {info["needs"].replace(" · ", " and ")}.</p>'
    if not info.get("open"):
        return f'<header class="head">{title}{text}</header>\n'
    kind = info["open"].split()[0]
    if kind == "shot":
        return shot(info["open"], title, text + more, first, base)
    # md-content is where Material looks for the title it shows in the header once the page has scrolled past it.
    return (
        f'<header class="md-content open open--{kind}"><div class="open__text md-typeset">{title}{text}</div>'
        f"{figure(info['open'], base)}</header>"
    )


# ------------------------------------------------------------------ pictures


def drawn(name: str) -> list[tuple[str, str]]:
    """A picture and the theme it is for: name.webp alone suits both, name-dark.webp beside it takes over in the dark."""
    dark = name.replace(".webp", "-dark.webp")
    return [(name, "light"), (dark, "dark")] if (DOCS / dark).is_file() else [(name, "")]


def turn(info: dict) -> list[tuple[str, str]]:
    """What the page before shows of this one, beside the link that leads here: `turn` in pages.yml, or its opening."""
    opens = info.get("open", "").partition("|")[0].split()
    if info.get("turn"):
        return drawn(info["turn"])
    if opens[:1] == ["shot"]:
        return drawn(f"media/open/{opens[1]}-turn.webp")
    return drawn(opens[1]) if opens[:1] == ["picture"] else []


_PICTURE = re.compile(r"<picture>.*?</picture>", re.S)


def pictures(markdown: str, base: str) -> str:
    """A <picture> with one screen for wide pages and one for phones is plain HTML, whose paths MkDocs leaves alone."""
    return _PICTURE.sub(
        lambda m: re.sub(r'((?:src|srcset)=")(?!https?:|\.\./)', rf"\g<1>{base}", m[0]), markdown
    )


# ------------------------------------------------------------------ what people say

_SAID = re.compile(r"<ul>\n(?:<li>“.*</li>\n)+</ul>")


def said(html: str) -> str:
    """A list in which every item begins with “ is what people say to a duck. The site shows it in large words."""

    def large(m: re.Match) -> str:
        words = re.sub(r"“[^”]+”", r"<span>\g<0></span>", m[0].replace("<ul>", '<ul class="said">', 1))
        return words.replace("</span>, <span>", "</span> <span>")

    return _SAID.sub(large, html)


# ------------------------------------------------------------------ tables

_TABLE = re.compile(r"<table>.*?</table>", re.S)
_ROW = re.compile(r"<tr>.*?</tr>", re.S)
_CELL = re.compile(r"<(t[hd])((?: [^>]*)?)>(.*?)</\1>", re.S)


def _words(cell: str) -> str:
    return unescape(re.sub(r"<[^>]+>", "", cell)).strip()


def table(html: str) -> str:
    """One table whose cells know their column. data-shape says how a phone shows a row: `pair` for a name and its
    meaning, `values` when the other columns are a few words each and need their names, `text` when the second column
    says it in a sentence."""
    rows = [_CELL.findall(row) for row in _ROW.findall(html)]
    heads = [_words(text) for _, _, text in rows[0]]
    longest = max((len(_words(cell[2])) for row in rows[1:] for cell in row[1:]), default=0)
    second = max((len(_words(row[1][2])) for row in rows[1:] if len(row) > 1), default=0)
    shape = "pair" if len(heads) == 2 else "values" if longest <= 40 or second <= 12 else "text"

    def row(match: re.Match) -> str:
        column = iter(heads)

        def cell(m: re.Match) -> str:
            label = next(column, "")
            role = "columnheader" if m[1] == "th" else "cell"
            named = f' data-label="{escape(label)}"' if m[1] == "td" and label else ""
            named += " data-none" if m[1] == "td" and _words(m[3]) in ("", "—") else ""
            return f'<{m[1]} role="{role}"{m[2]}{named}>{m[3]}</{m[1]}>'

        return _CELL.sub(cell, match[0]).replace("<tr>", '<tr role="row">', 1)

    return _ROW.sub(row, html).replace("<table>", f'<table role="table" data-shape="{shape}">', 1)


# ------------------------------------------------------------------ the gallery of moves

_GALLERY = re.compile(r"<!-- moves:gallery.*?-->.*?<!-- /moves:gallery -->", re.S)


def gallery(moves: list, root: str) -> str:
    """The moves of mkdocs.yml as a shelf of clips. `root` leads from the page to the site's root."""
    cards = "".join(
        f'<li><a href="https://huggingface.co/{m["repo"]}"><picture>'
        f'<source srcset="{root}{m["still"]}" media="(prefers-reduced-motion: reduce)">'
        f'<img src="{root}{m["clip"]}" width="360" height="202" loading="lazy" decoding="async" alt=""></picture>'
        f"<b>{m['name']}</b><span>{m['about']}</span></a></li>"
        for m in moves
    )
    return f'<ul class="moves" tabindex="0" aria-label="Moves to try">{cards}</ul>'


def still(clip: str) -> str:
    """The reduced-motion frame beside a move clip: media/policies/x.webp -> media/policies/x-still.webp."""
    path = Path(clip)
    return str(path.with_name(f"{path.stem}-still{path.suffix}")) if clip else ""


# ------------------------------------------------------------------ mkdocs events


def on_config(config, **kwargs):
    PAGES.clear()
    PAGES.update(yaml.safe_load((HERE / "pages.yml").read_text(encoding="utf-8")) or {})
    config.extra["ledger"] = {
        "commit": _sibling("codedoc").commit(),
        "built": datetime.date.today().isoformat(),
    }
    docs = Path(config.docs_dir)
    for move in config.extra.get("moves", []):
        move.setdefault("clip", "")
        move.setdefault("still", still(move["clip"]))
        for kind in ("clip", "still"):
            if not (docs / move[kind]).is_file():
                log.warning(
                    "mkdocs.yml extra.moves: %s has no %s at docs/%s", move.get("name"), kind, move[kind]
                )
    return config


def on_page_markdown(markdown: str, page, config, files):
    markdown = alerts(markdown)
    if page.meta.get("template"):
        return markdown
    if page.file.src_uri not in PAGES:
        log.warning("%s has no opening: add it to docs/hooks/pages.yml", page.file.src_uri)
    dek = PAGES.get(page.file.src_uri, {}).get("dek")
    if not dek:
        dek, markdown = lead(markdown)
    if not dek:
        log.warning("%s: start with one plain sentence, or give it a dek in pages.yml", page.file.src_uri)
    page.meta["dek"] = dek
    page.meta["turn"] = turn(PAGES.get(page.file.src_uri, {}))
    # On GitHub the picture a page opens with stands in its text; here it is already above it.
    opens = PAGES.get(page.file.src_uri, {}).get("open", "").partition("|")[0].split()
    if opens[:1] == ["picture"]:
        markdown = re.sub(rf"^!\[[^\]]*\]\({re.escape(opens[1])}\)\n+", "", markdown, flags=re.M)
    if opens[:1] == ["shot"]:
        markdown = mark(markdown)
    page.meta.setdefault("description", dek)
    base = "../" * page.url.count("/") or "./"
    markdown = _GALLERY.sub(lambda _: gallery(config.extra.get("moves", []), base), markdown)
    return pictures(setup(markdown, base), base)


def on_page_content(html: str, page, config, files):
    if page.meta.get("template"):
        return html
    html = said(_TABLE.sub(lambda m: table(m[0]), html))
    title = _H1.search(html)
    if not title:
        return html
    info = PAGES.get(page.file.src_uri, {})
    base = "../" * page.url.count("/") or "./"
    rest = html[: title.start()] + html[title.end() :]
    marked = _MARKED.search(rest)
    rest = _MARKED.sub("", rest)
    head = opening(title[0], page.meta.get("dek", ""), info, base, *(marked.groups() if marked else ()))
    if info.get("open"):
        page.meta["opening"] = head
        return rest
    return head + rest


def measure(path: Path) -> tuple[int, int] | None:
    """The width and height of a PNG, JPEG, WebP or SVG, from its first bytes."""
    if path.suffix == ".svg":
        box = re.search(r'viewBox="[\d.-]+ [\d.-]+ ([\d.]+) ([\d.]+)"', path.read_text(encoding="utf-8"))
        return (round(float(box[1])), round(float(box[2]))) if box else None
    data = path.read_bytes()
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return int.from_bytes(data[16:20], "big"), int.from_bytes(data[20:24], "big")
    if data[8:12] == b"WEBP":
        if data[12:16] == b"VP8X":
            return 1 + int.from_bytes(data[24:27], "little"), 1 + int.from_bytes(data[27:30], "little")
        if data[12:16] == b"VP8L":
            bits = int.from_bytes(data[21:25], "little")
            return (bits & 0x3FFF) + 1, (bits >> 14 & 0x3FFF) + 1
        return int.from_bytes(data[26:28], "little") & 0x3FFF, int.from_bytes(
            data[28:30], "little"
        ) & 0x3FFF
    at = 2
    while data[:2] == b"\xff\xd8" and at < len(data):
        kind, length = data[at + 1], int.from_bytes(data[at + 2 : at + 4], "big")
        if 0xC0 <= kind <= 0xCF and kind not in (0xC4, 0xC8, 0xCC):
            return int.from_bytes(data[at + 7 : at + 9], "big"), int.from_bytes(
                data[at + 5 : at + 7], "big"
            )
        at += 2 + length
    return None


_SIZES: dict[Path, tuple[int, int] | None] = {}


def on_post_page(output: str, page, config) -> str:
    """Gives every picture its width and height, so the page does not jump when it arrives."""

    def sized(m: re.Match) -> str:
        tag, src = m[0], re.search(r'\ssrc="([^":]+)"', m[0])
        if not src or re.search(r"\sheight=", tag):
            return tag
        path = (DOCS / page.url / unescape(src[1])).resolve()
        if path not in _SIZES:
            _SIZES[path] = measure(path) if path.is_file() else None
        if not (size := _SIZES[path]):
            return tag
        given = re.search(r'\swidth="(\d+)"', tag)
        height = round(int(given[1]) * size[1] / size[0]) if given else size[1]
        return tag.replace("<img", f'<img{"" if given else f' width="{size[0]}"'} height="{height}"', 1)

    return re.sub(r"<img\b[^>]*>", sized, output)
