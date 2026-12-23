"""mkdocs hook: how a page opens, GitHub alerts, tables that fit a phone, the gallery of moves, and the build facts.

Every page opens with its title and one sentence. The sentence is the page's own first paragraph, so the Markdown reads
the same on GitHub; pages whose text is fixed or generated have it as `dek` in docs/hooks/pages.yml instead. It is also
the page's description for search engines and link previews. `needs` becomes one line under it.

A page with `open` in pages.yml opens like a chapter: the title, the sentence and one large scene, film or picture across
the whole page, above the sidebars (docs/overrides/main.html puts it there).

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


def figure(spec: str, base: str) -> str:
    """What a chapter opens with: `scene drive`, `clip arena`, `picture media/x.webp | what it shows` or `drawing home`."""
    what, _, label = (part.strip() for part in spec.partition("|"))
    kind, _, name = what.partition(" ")
    if kind == "scene":
        return _sibling("motion").scene(name, base, size="open", label=label)
    if kind == "clip":
        return _sibling("motion").clip(name, base, size="open")
    if kind == "drawing":
        drawn = (HERE / f"{name}.html").read_text(encoding="utf-8")
        return f'<figure class="drawing">{drawn.replace("{base}", base)}</figure>'
    if kind != "picture" or not (DOCS / name).is_file():
        raise FileNotFoundError(f"docs/hooks/pages.yml: nothing to open with at {spec!r}")
    return f'<figure class="picture"><img src="{base}{name}" alt="{escape(label)}" fetchpriority="high"></figure>'


def opening(title: str, dek: str, info: dict, base: str) -> str:
    """The head of a page. `title` is the page's rendered H1, id and all."""
    title = re.sub(r'<a class="headerlink".*?</a>', "", title, flags=re.S).strip()
    text = f'<p class="dek">{escape(dek, quote=False)}</p>' if dek else ""
    if info.get("needs"):
        text += f'<p class="needs">You need {info["needs"].replace(" · ", " and ")}.</p>'
    if not info.get("open"):
        return f'<header class="head">{title}{text}</header>\n'
    kind = info["open"].split()[0]
    # md-content is where Material looks for the title it shows in the header once the page has scrolled past it.
    return (
        f'<header class="md-content open open--{kind}"><div class="open__text md-typeset">{title}{text}</div>'
        f"{figure(info['open'], base)}</header>"
    )


# ------------------------------------------------------------------ pictures

_PICTURE = re.compile(r"<picture>.*?</picture>", re.S)


def pictures(markdown: str, base: str) -> str:
    """A <picture> with one screen for wide pages and one for phones is plain HTML, whose paths MkDocs leaves alone."""
    return _PICTURE.sub(
        lambda m: re.sub(r'((?:src|srcset)=")(?!https?:|\.\./)', rf"\g<1>{base}", m[0]), markdown
    )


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
    # On GitHub the picture a page opens with stands in its text; here it is already above it.
    opens = PAGES.get(page.file.src_uri, {}).get("open", "").partition("|")[0].split()
    if opens[:1] == ["picture"]:
        markdown = re.sub(rf"^!\[[^\]]*\]\({re.escape(opens[1])}\)\n+", "", markdown, flags=re.M)
    page.meta.setdefault("description", dek)
    base = "../" * page.url.count("/") or "./"
    markdown = _GALLERY.sub(lambda _: gallery(config.extra.get("moves", []), base), markdown)
    return pictures(markdown, base)


def on_page_content(html: str, page, config, files):
    if page.meta.get("template"):
        return html
    html = _TABLE.sub(lambda m: table(m[0]), html)
    title = _H1.search(html)
    if not title:
        return html
    info = PAGES.get(page.file.src_uri, {})
    base = "../" * page.url.count("/") or "./"
    head = opening(title[0], page.meta.get("dek", ""), info, base)
    rest = html[: title.start()] + html[title.end() :]
    if info.get("open"):
        page.meta["opening"] = head
        return rest
    return head + rest
