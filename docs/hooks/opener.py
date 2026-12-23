"""mkdocs hook: the page opener, GitHub alerts, the gallery of moves, and the build facts the templates show.

Opener, made from docs/hooks/pages.yml rather than typed into each page:

    # Prepare a MicroDuck                              the page's own H1, untouched
    <p class="dek">Do this once on each ...</p>        `dek` in pages.yml, also the page's meta description
    <p class="page-meta">For owners. You need ...</p>  `for`, `needs`, and the reading time in one quiet line

GitHub alerts (`> [!WARNING]` and friends) become admonitions, so a page can call something out in a way
that reads well on GitHub and on the site alike.

The gallery: docs/moves.md holds a table of moves for GitHub between two comments. The site draws the same moves,
from extra.moves in mkdocs.yml, as a grid that fits a phone.

The ledger (config.extra.ledger) holds what the footer shows: the source commit and the day of the build.
"""

from __future__ import annotations

import datetime
import importlib.util
import logging
import re
import sys
from pathlib import Path

import yaml

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
log = logging.getLogger("mkdocs.hooks.opener")

_H1 = re.compile(r"^# .+$", re.M)
_WORD = re.compile(r"[A-Za-z0-9][\w'’.-]*")
_ALERT = re.compile(r"^> \[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\][ \t]*\n((?:>.*\n?)*)", re.M)
ALERTS = {"NOTE": "note", "TIP": "tip", "IMPORTANT": "info", "WARNING": "warning", "CAUTION": "danger"}
PAGES: dict = {}


def _codedoc():
    """The same module gen.py uses, loaded once."""
    if "codedoc" not in sys.modules:
        spec = importlib.util.spec_from_file_location("codedoc", HERE / "codedoc.py")
        module = importlib.util.module_from_spec(spec)
        sys.modules["codedoc"] = module
        spec.loader.exec_module(module)
    return sys.modules["codedoc"]


def count_words(markdown: str) -> int:
    text = re.sub(r"\A---\n.*?\n---\n", " ", markdown, flags=re.S)
    text = re.sub(r"```.*?```", " ", text, flags=re.S)
    text = re.sub(r"<!--.*?-->|<[^>]+>", " ", text, flags=re.S)
    return len(_WORD.findall(text))


def reading_time(words: int) -> str:
    return f"{max(1, round(words / 220))} min read"


def alerts(markdown: str) -> str:
    def admonition(m):
        kind = m.group(1)
        body = re.sub(r"^> ?", "", m.group(2), flags=re.M).rstrip("\n")
        indented = "\n".join(("    " + line) if line.strip() else "" for line in body.splitlines())
        return f'!!! {ALERTS[kind]} "{kind.title()}"\n{indented}\n'

    return _ALERT.sub(admonition, markdown)


def opener(info: dict, words: int) -> str:
    """The summary and the quiet line under a page's title."""
    facts = []
    if info.get("for"):
        facts.append(f"For {info['for'].replace(' · ', ' and ')}.")
    if info.get("needs"):
        facts.append(f"You need {info['needs'].replace(' · ', ' and ')}.")
    facts.append(reading_time(words) + ".")
    dek = f'<p class="dek">{info["dek"]}</p>\n' if info.get("dek") else ""
    return f'{dek}<p class="page-meta">{" ".join(facts)}</p>'


_GALLERY = re.compile(r"<!-- moves:gallery.*?-->.*?<!-- /moves:gallery -->", re.S)


def gallery(moves: list, root: str) -> str:
    """The moves of mkdocs.yml as a grid of clips. `root` leads from the page to the site's root."""
    cards = "".join(
        f'<li><a href="https://huggingface.co/{m["repo"]}"><picture>'
        f'<source srcset="{root}{m["still"]}" media="(prefers-reduced-motion: reduce)">'
        f'<img src="{root}{m["clip"]}" width="360" height="202" loading="lazy" decoding="async" alt=""></picture>'
        f"<b>{m['name']}</b><span>{m['about']}</span></a></li>"
        for m in moves
    )
    return f'<ul class="moves">{cards}</ul>'


def still(clip: str) -> str:
    """The reduced-motion frame beside a move clip: media/policies/x.webp -> media/policies/x-still.webp."""
    path = Path(clip)
    return str(path.with_name(f"{path.stem}-still{path.suffix}")) if clip else ""


def on_config(config, **kwargs):
    PAGES.clear()
    PAGES.update(yaml.safe_load((HERE / "pages.yml").read_text(encoding="utf-8")) or {})
    codedoc = _codedoc()
    config.extra["ledger"] = {"commit": codedoc.commit(), "built": datetime.date.today().isoformat()}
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
    words = count_words(markdown)
    info = PAGES.get(page.file.src_uri, {})
    if info.get("dek") and not page.meta.get("description"):
        page.meta["description"] = info["dek"]
    if page.meta.get("template") or page.meta.get("hide_opener"):
        return markdown
    if page.file.src_uri not in PAGES:
        log.warning("%s has no opener: add it to docs/hooks/pages.yml", page.file.src_uri)
    markdown = _GALLERY.sub(lambda _: gallery(config.extra.get("moves", []), "../"), markdown)
    after = opener(info, words)
    m = _H1.search(markdown)
    if m:
        return markdown[: m.start()] + m.group(0) + "\n\n" + after + "\n" + markdown[m.end() :]
    return after + "\n\n" + markdown
