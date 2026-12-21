"""mkdocs hook: the page opener, GitHub alerts, and the build ledger the templates show.

Opener, made from the nav and docs/hooks/pages.yml rather than typed into each page:

    <p class="eyebrow">Real ducks</p>                  the nav section the page lives in
    # Prepare a MicroDuck                              the page's own H1, untouched
    <p class="dek">One-time steps on each ...</p>      `dek` in pages.yml, also the page's meta description
    <ul class="page-meta"> for · needs · 4 min </ul>   `for`, `needs`, and the reading time

GitHub alerts (`> [!WARNING]` and friends) become admonitions, so a page can call something out in a way
that reads well on GitHub and on the site alike.

The ledger (config.extra.ledger) holds the numbers the landing page and the footer show: tools, routes, the
MicroDuck API version, the source commit. They are read from the code, so nobody types them twice.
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


def _section(page) -> str:
    parent = getattr(page, "parent", None)
    return parent.title if parent is not None and getattr(parent, "title", None) else ""


def opener(page, words: int) -> tuple[str, str]:
    info = PAGES.get(page.file.src_uri, {})
    section = _section(page)
    before = f'<p class="eyebrow">{section}</p>\n\n' if section else ""
    chips = []
    if info.get("for"):
        chips.append(f'<li class="chip chip--for"><span>for</span> {info["for"]}</li>')
    if info.get("needs"):
        chips.append(f'<li class="chip chip--needs"><span>needs</span> {info["needs"]}</li>')
    chips.append(f'<li class="chip">{reading_time(words)}</li>')
    dek = f'<p class="dek">{info["dek"]}</p>\n' if info.get("dek") else ""
    meta = '<ul class="page-meta" aria-label="Who this page is for, what you need and how long it takes">'
    return before, dek + meta + "".join(chips) + "</ul>"


def still(clip: str) -> str:
    """The reduced-motion frame beside a move clip: media/policies/x.webp -> media/policies/x-still.webp."""
    path = Path(clip)
    return str(path.with_name(f"{path.stem}-still{path.suffix}")) if clip else ""


def on_config(config, **kwargs):
    PAGES.clear()
    PAGES.update(yaml.safe_load((HERE / "pages.yml").read_text(encoding="utf-8")) or {})
    codedoc = _codedoc()
    ledger = {
        "tools": list(dict.fromkeys(t.name for t in codedoc.tools())),
        "routes": len(codedoc.routes()),
        "api": codedoc.api_version(),
        "providers": codedoc.providers(),
        "commit": codedoc.commit(),
        "built": datetime.date.today().isoformat(),
    }
    config.extra["ledger"] = ledger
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
    before, after = opener(page, words)
    m = _H1.search(markdown)
    if m:
        return markdown[: m.start()] + before + m.group(0) + "\n\n" + after + "\n" + markdown[m.end() :]
    return before + after + "\n\n" + markdown
