"""mkdocs hook: what machines read about the site.

Search engines and link previews get a title, a description and a card for each page (seo.yml), structured data with only
what the page itself shows, and in the sitemap the day the page's source last changed. docs/overrides/main.html puts them
into the page's head.

AI apps get llms.txt, a list of the pages with what each one gives, every page as Markdown beside its HTML (index.md),
and all of them in llms-full.txt. The format is described at https://llmstxt.org.

This hook runs after gen.py, which makes the generated pages and rewrites links that leave docs/, and before opener.py
and motion.py, which turn the Markdown into the site's own openings and figures.
"""

from __future__ import annotations

import functools
import importlib.util
import json
import posixpath
import re
import subprocess
import sys
from pathlib import Path

import yaml

HERE = Path(__file__).resolve().parent
DOCS = HERE.parent
ROOT = DOCS.parent
AUTHOR = {"@type": "Person", "name": "Cagatay Cali", "url": "https://github.com/cagataycali"}
SHARED_CARD = "media/social-preview.png"
SHARED_ALT = "Bring your MicroDuck to life: three MicroDucks, sky blue, cream and lavender"
SEO: dict = {}
MARKDOWN: dict[str, str] = {}
NAV: list = []


@functools.cache
def _sibling(name: str):
    spec = importlib.util.spec_from_file_location(name, HERE / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules.setdefault(name, module)
    spec.loader.exec_module(module)
    return module


def load() -> dict:
    return yaml.safe_load((HERE / "seo.yml").read_text(encoding="utf-8"))


def problems(seo: dict, pages: list[str]) -> list[str]:
    """What seo.yml misses for the pages of the nav."""
    found = [f"{page} has no title and description" for page in pages if page not in seo["pages"]]
    found += [f"{page} is not in the nav" for page in seo["pages"] if page not in pages]
    for field in ("title", "description"):
        said: dict[str, str] = {}
        for page, info in seo["pages"].items():
            text = info.get(field, "")
            if not text or text in said:
                found.append(f"{page} has {f'the same {field} as {said[text]}' if text else f'no {field}'}")
            said[text] = page
    found += [
        f"{page} has no card at docs/{card(page)}"
        for page, info in seo["pages"].items()
        if "card" in info and not (DOCS / card(page)).is_file()
    ]
    return found


def title(info: dict) -> str:
    return info["title"] if "Quack" in info["title"] else f"{info['title']} · Quack"


def card(page: str) -> str:
    return f"media/cards/{Path(page).stem}.jpg"


# ------------------------------------------------------------------ dates


def sources(page: str) -> list[str]:
    """The files a page is made from."""
    gen = _sibling("gen")
    if page in gen.COPIES:
        return [gen.COPIES[page]]
    if page in gen.GENERATED:
        return ["app", "deploy", "scripts"] if page.endswith("settings.md") else ["app"]
    return ["docs/index.md", "docs/overrides/home.html"] if page == "index.md" else [f"docs/{page}"]


@functools.cache
def changed(*paths: str, first: bool = False) -> str:
    """When git last saw a change of these files, or when it first saw them. Empty outside a checkout."""
    command = ["git", "log", "-1", "--format=%cI", *(["--diff-filter=A"] if first else []), "--", *paths]
    try:
        return subprocess.run(command, cwd=ROOT, capture_output=True, text=True, check=True).stdout.strip()
    except (OSError, subprocess.CalledProcessError):
        return ""


# ------------------------------------------------------------------ structured data


def app(kind: str, name: str, systems: str, about: str, url: str, image: str, **more) -> dict:
    """An app that costs nothing. Search engines show stars for apps; Quack has no ratings, so it claims none."""
    return {
        "@type": kind,
        "name": name,
        "description": about,
        "url": url,
        "image": image,
        "applicationCategory": "HomeApplication",
        "operatingSystem": systems,
        "offers": {"@type": "Offer", "price": 0, "priceCurrency": "USD"},
        "isAccessibleForFree": True,
        "author": AUTHOR,
        **more,
    }


def films(html: str, names: dict, base: str) -> list[dict]:
    """The films a page shows. A phone's version of a film is the same film."""
    made = []
    for clip in dict.fromkeys(re.findall(r"media/clips/([\w-]+)\.mp4", html)):
        when = changed(f"docs/media/clips/{clip}.mp4", first=True)
        if clip.endswith("-phone") or not when:
            continue
        data = json.loads((DOCS / f"media/clips/{clip}.json").read_text(encoding="utf-8"))
        made.append(
            {
                "@type": "VideoObject",
                "name": names[clip],
                "description": data["about"],
                "thumbnailUrl": f"{base}media/clips/{clip}.jpg",
                "contentUrl": f"{base}media/clips/{clip}.mp4",
                "uploadDate": when,
                "duration": f"PT{round(data['seconds'])}S",
                "creator": AUTHOR,
            }
        )
    return made


def graph(page: str, url: str, short: str, seo: dict, html: str, base: str, repo: str) -> dict:
    """What a page is about, for search engines (https://schema.org, in the shapes Google documents)."""
    info = seo["pages"][page]
    about, image = info["description"], base + (card(page) if "card" in info else SHARED_CARD)
    if page == "index.md":
        code = {
            "@type": "SoftwareSourceCode",
            "name": "Quack the MicroDuck",
            "description": about,
            "codeRepository": repo,
            "license": "https://opensource.org/license/mit",
            "programmingLanguage": ["Python", "TypeScript", "Swift", "Kotlin"],
            "author": AUTHOR,
        }
        home = app("SoftwareApplication", "Quack the MicroDuck", "macOS, Linux", about, url, image)
        return {"@context": "https://schema.org", "@graph": [home, code]}
    trail = [("Quack the MicroDuck", base), (short, url)]
    things: list[dict] = [
        {
            "@type": "BreadcrumbList",
            "itemListElement": [
                {"@type": "ListItem", "position": n, "name": name, "item": item}
                for n, (name, item) in enumerate(trail, 1)
            ],
        }
    ]
    if page == "ios-app.md":
        install = {"installUrl": "https://apps.apple.com/us/app/quack-microduck-control/id6850831330"}
        name, systems = "Quack: MicroDuck Control", "iOS 26, iPadOS 26, watchOS 26"
        things.append(app("MobileApplication", name, systems, about, url, image, **install))
    elif page == "android-app.md":
        download = {"downloadUrl": f"{repo}/releases/latest/download/Quack.apk"}
        name, systems = "Quack for Android", "Android 9 or later, Wear OS 3 or later"
        things.append(app("MobileApplication", name, systems, about, url, image, **download))
    elif not page.endswith("-privacy.md"):
        article = {
            "@type": "TechArticle",
            "headline": info["title"],
            "description": about,
            "image": image,
            "url": url,
            "inLanguage": "en",
            "author": AUTHOR,
        }
        if when := changed(*sources(page)):
            article["dateModified"] = when
        things.append(article)
    return {"@context": "https://schema.org", "@graph": things + films(html, seo["films"], base)}


# ------------------------------------------------------------------ Markdown for AI apps

_FENCE = re.compile(r"^( *)(```|~~~).*?^\1\2[ \t]*$", re.M | re.S)
_NOTE = re.compile(r'^(?:\?\?\?\+?|!!!) \w+(?: "(.*)")?[ \t]*\n((?:(?: {4}.*)?\n)*(?: {4}.*)?)', re.M)
_FIGURE = re.compile(r"^::(scene|clip) ([\w-]+)(?: *\| *(.+))?$", re.M)
_LINK = re.compile(r"(\]\()([^)\s]+)((?: \"[^\"]*\")?\))")


def _figure(m: re.Match) -> str:
    data = json.loads((DOCS / f"media/{m[1]}s/{m[2]}.json").read_text(encoding="utf-8"))
    said = " ".join(line["text"] for line in data.get("chat", []) if line["who"] == "you")
    return f"(Film: {(m[3] or data.get('about') or said).strip()})"


def plain(markdown: str, link) -> str:
    """A page's source as Markdown that stands alone: no HTML, no signs of our own, and links that lead somewhere.
    `link` turns a target of this page into a full address."""

    def words(text: str) -> str:
        text = re.sub(r"<!--.*?-->\n?", "", text, flags=re.S)
        text = _FIGURE.sub(_figure, text.replace("&nbsp;", " "))
        text = re.sub(r'<picture>.*?alt="([^"]*)".*?</picture>', r"(Picture: \1)", text, flags=re.S)
        text = re.sub(r'<img [^>]*?alt="([^"]*)"[^>]*>', r"(Picture: \1)", text)
        text = re.sub(r"!\[([^\]]*)\]\([^)]*\)(\{[^}\n]*\})?", r"(Picture: \1)", text)
        text = re.sub(r"</?(?:div|a|br|sub|figure|figcaption|kbd|span)\b[^>]*>", "", text)
        text = re.sub(r"[ \t]*\{ ?[#.:][^}\n]*\}[ \t]*$", "", text, flags=re.M)
        return _LINK.sub(lambda m: m[1] + link(m[2]) + m[3], text)

    # A note that opens on a tap is a heading and its text here. Notes can stand inside notes.
    while _NOTE.search(markdown):
        markdown = _NOTE.sub(
            lambda m: f"**{m[1] or 'Note'}**\n\n{re.sub(r'^ {4}', '', m[2], flags=re.M)}", markdown
        )
    made, at = [], 0
    for fence in _FENCE.finditer(markdown):
        made += [words(markdown[at : fence.start()]), fence[0]]
        at = fence.end()
    return re.sub(r"\n{3,}", "\n\n", "".join([*made, words(markdown[at:])])).strip() + "\n"


def listing(sections: list, seo: dict, base: str) -> str:
    """llms.txt. sections: (name, [(page, its short title, the address of its Markdown)])."""
    lines = [
        "# Quack the MicroDuck",
        "",
        f"> {seo['pages']['index.md']['description']}",
        "",
        "MicroDuck is a robot by Pollen Robotics. Quack is an independent, MIT licensed project: a dashboard that people "
        "run themselves (`make start` opens it with a simulated duck), apps for iPhone and Android, and agents that drive "
        "the duck. A dashboard has an HTTP API of its own and no public server.",
        "",
        f"Every page is also in one file: {base}llms-full.txt",
    ]
    for name, pages in sections:
        lines += ["", f"## {name}", ""]
        lines += [f"- [{short}]({url}): {seo['pages'][page]['description']}" for page, short, url in pages]
    return "\n".join(lines) + "\n"


# ------------------------------------------------------------------ mkdocs events


def on_files(files, config):
    SEO.clear()
    SEO.update(load())
    MARKDOWN.clear()
    changed.cache_clear()
    return files


def on_nav(nav, config, files):
    if wrong := problems(SEO, [page.file.src_uri for page in nav.pages]):
        raise ValueError("docs/hooks/seo.yml: " + "; ".join(wrong))
    NAV[:] = nav.items
    return nav


def on_page_markdown(markdown: str, page, config, files):
    source = page.file.src_uri
    if source not in SEO["pages"]:
        return markdown
    page.meta["description"] = SEO["pages"][source]["description"]
    if when := changed(*sources(source)):
        page.update_date = when[:10]
    page.meta["heading"] = re.search(r"^# (.+)$", markdown, re.M)[1]

    def link(target: str) -> str:
        path, _, anchor = target.partition("#")
        if re.match(r"[a-z]+:", target):
            return target
        name = posixpath.normpath(posixpath.join(posixpath.dirname(source), path)) if path else source
        file = files.get_file_from_path(name)
        return (
            config.site_url
            + (file.url.removeprefix("./") if file else name)
            + (f"#{anchor}" if anchor else "")
        )

    MARKDOWN[source] = plain(markdown, link)
    return markdown


def on_page_context(context, page, config, nav):
    source = page.file.src_uri
    if source not in SEO["pages"]:
        return context
    info, own = SEO["pages"][source], "card" in SEO["pages"][source]
    html = page.meta.get("opening", "") + (page.content or "")
    data = graph(source, page.canonical_url, page.title, SEO, html, config.site_url, config.repo_url)
    page.meta["seo"] = {
        "title": title(info),
        "image": config.site_url + (card(source) if own else SHARED_CARD),
        "alt": f"{page.meta['heading'].rstrip('?')}: {info['card']}" if own else SHARED_ALT,
        "data": json.dumps(data, ensure_ascii=False, separators=(",", ":")).replace("</", "<\\/"),
    }
    return context


def _pages(items) -> list:
    return [page for item in items for page in (_pages(item.children) if item.children else [item])]


def on_post_build(config):
    site = Path(config.site_dir)

    def folder(source: str) -> str:
        return "" if source == "index.md" else source.removesuffix(".md") + "/"

    for source, text in MARKDOWN.items():
        (site / folder(source) / "index.md").write_text(text, encoding="utf-8")
    sections = []
    for item in NAV:
        pages = [(p.file.src_uri, p.title) for p in _pages([item])]
        listed = [(src, name, f"{config.site_url}{folder(src)}index.md") for src, name in pages]
        sections.append((item.title, listed))
    (site / "llms.txt").write_text(listing(sections, SEO, config.site_url), encoding="utf-8")
    whole = [
        f"<!-- {config.site_url}{folder(src)} -->\n\n{MARKDOWN[src]}"
        for _, pages in sections
        for src, _, _ in pages
    ]
    (site / "llms-full.txt").write_text("\n".join(whole), encoding="utf-8")
