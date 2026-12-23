import functools
import importlib.util
import ipaddress
import posixpath
import re
import subprocess
import sys
from pathlib import Path

import pytest
import yaml

ROOT = Path(__file__).resolve().parent.parent
FENCE = re.compile(r"^```.*?^```", re.MULTILINE | re.DOTALL)
LINK = re.compile(r"\]\(([^)\s]+)[^)]*\)|(?:src|href|srcset)=\"([^\"]+)\"")


def documents():
    if not (ROOT / ".git").exists():
        pytest.skip("Needs a git checkout to tell the docs from ignored files")
    listed = subprocess.run(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "--", "*.md"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=True,
    ).stdout.split()
    return [ROOT / name for name in listed if (ROOT / name).exists()]


def anchors(path):
    seen, found = {}, set()
    for heading in re.findall(r"^#{1,6}\s+(.+)$", FENCE.sub("", path.read_text()), re.MULTILINE):
        slug = re.sub(r"[^\w\- ]", "", heading.strip().lower()).replace(" ", "-")
        count = seen.get(slug, 0)
        seen[slug] = count + 1
        found.add(slug if count == 0 else f"{slug}-{count}")
    return found


def test_every_docs_link_and_anchor_resolves():
    problems = []
    for doc in documents():
        for groups in LINK.findall(FENCE.sub("", doc.read_text())):
            link = groups[0] or groups[1]
            if re.match(r"^(https?:|mailto:)", link):
                continue
            target, _, fragment = link.partition("#")
            dest = (doc.parent / target).resolve() if target else doc
            if not dest.exists():
                problems.append(f"{doc.relative_to(ROOT)}: {link} is missing")
            elif fragment and dest.suffix == ".md" and fragment not in anchors(dest):
                problems.append(f"{doc.relative_to(ROOT)}: {link} has no such section")
    assert documents() and not problems, "\n".join(problems)


def test_the_files_for_coding_agents_name_only_what_exists():
    """Each AGENTS.md is read before a change, so a file that has moved would send the reader astray. Codex stops
    reading at 32 KiB, counted over the main file and the one of the area."""
    listed = subprocess.run(
        ["git", "ls-files"], cwd=ROOT, capture_output=True, text=True, check=True
    ).stdout
    tracked = {"/" + name for name in listed.splitlines()}
    pages = [ROOT / name[1:] for name in tracked if name.endswith("/AGENTS.md")]
    named = re.compile(
        r"`(?:\.\./)*([\w./-]+\.(?:py|tsx?|mjs|js|css|html|ya?ml|sh|md|toml|swift|kt|bin|json))`"
    )
    missing = [
        f"{page.relative_to(ROOT)}: {name}"
        for page in pages
        for name in named.findall(FENCE.sub("", page.read_text()))
        if not any(file.endswith("/" + name) for file in tracked)
    ]
    assert not missing, "\n".join(missing)
    main = ROOT / "AGENTS.md"
    assert main in pages and all(page.stat().st_size + main.stat().st_size < 32 << 10 for page in pages)


# The documentation site (mkdocs.yml). These tests read its hooks and config without MkDocs, so they run in
# the plain test job; the Docs site workflow builds the site itself with --strict.

DOCS = ROOT / "docs"
HOOKS = DOCS / "hooks"
EXAMPLE_NETWORKS = [
    ipaddress.ip_network(net) for net in ("192.0.2.0/24", "198.51.100.0/24", "203.0.113.0/24")
]
SECRET = re.compile(
    r"\b(sk-[\w-]{16,}|AKIA[0-9A-Z]{16}|gh[pousr]_\w{20,}|hf_\w{20,}|xox[abp]-[\w-]+|eyJ[\w-]{20,}\.[\w-]+)"
)

# The one public contact, which the apps' support and privacy pages have to show. It belongs nowhere else.
CONTACT = "cagatay.developer@gmail.com"
CONTACT_PAGES = {DOCS / f"{app}-{page}.md" for app in ("ios", "android") for page in ("support", "privacy")}


@functools.cache
def hook(name):
    spec = importlib.util.spec_from_file_location(f"docs_hook_{name}", HOOKS / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


@functools.cache
def site():
    class Loader(yaml.SafeLoader):
        pass

    # mkdocs.yml names a Python function for heading slugs; the tests only need the data around it.
    Loader.add_multi_constructor("tag:yaml.org,2002:python/", lambda loader, suffix, node: None)
    return yaml.load((ROOT / "mkdocs.yml").read_text(), Loader)


def nav_files(nav):
    for item in nav:
        value = next(iter(item.values())) if isinstance(item, dict) else item
        yield from nav_files(value) if isinstance(value, list) else [value]


def published():
    """The Markdown the site publishes: docs/ (never the ignored handover notes) and the copied root files."""
    gen = hook("gen")
    pages = [doc for doc in documents() if doc.is_relative_to(DOCS)]
    return pages + [ROOT / source for source in gen.COPIES.values()]


def test_handover_notes_stay_out_of_the_site():
    config = site()
    assert "handover.md" in config["exclude_docs"].split()
    assert not [page for page in nav_files(config["nav"]) if "handover" in page]
    assert "handover" not in (HOOKS / "pages.yml").read_text()
    assert DOCS / "handover.md" not in documents()


def test_every_page_is_in_the_nav_once_with_an_opener():
    gen, config = hook("gen"), site()
    nav = list(nav_files(config["nav"]))
    written = {doc.relative_to(DOCS).as_posix() for doc in documents() if doc.is_relative_to(DOCS)}
    virtual = set(gen.GENERATED) | set(gen.COPIES)
    openers = yaml.safe_load((HOOKS / "pages.yml").read_text())
    assert len(nav) == len(set(nav)), "A page is in the nav twice"
    assert written - set(nav) == set(), "Add these docs pages to the nav in mkdocs.yml"
    assert set(nav) - written - virtual == set(), "The nav names pages that do not exist"
    assert set(nav) - {"index.md"} - set(openers) == set(), "Add these pages to docs/hooks/pages.yml"
    assert set(openers) - set(nav) == set(), "docs/hooks/pages.yml describes pages that are not in the nav"


def test_every_page_opens_with_a_sentence_and_its_picture_exists():
    # The sentence is the page's own first paragraph, in plain words, or `dek` where the text is fixed or generated.
    lead = hook("opener").lead
    openers = yaml.safe_load((HOOKS / "pages.yml").read_text())
    folders = {"clip": "media/clips/{}.json", "drawing": "hooks/{}.html"}
    flights = (ROOT / "frontend/src/docs/opening.ts").read_text()
    problems = []
    for page, info in openers.items():
        info = info or {}
        text = (DOCS / page).read_text() if (DOCS / page).is_file() else ""
        if not (info.get("dek") or lead(text)[0]):
            problems.append(f"{page}: start with one plain sentence, or give it a dek")
        if "open" in info:
            kind, _, name = info["open"].split("|")[0].strip().partition(" ")
            if kind == "shot":
                # The first thing to do takes the title's place, and the flight has a wide and a narrow way.
                name, scene = name.split()
                assert "<!--open:first-->\n\n**" in hook("opener").mark(text), page
                assert re.search(
                    rf"^  {name}: \{{\n    wide: \[.*?\n    narrow: \[", flights, re.M | re.S
                ), name
                needed = [f"media/scenes/{scene}.json", f"media/open/{name}.webp"]
            else:
                needed = [folders.get(kind, "{}").format(name)]
            if not all((DOCS / file).is_file() for file in needed):
                problems.append(f"{page}: opens with {info['open']}, which does not exist")
    assert not problems, "\n".join(problems)


def test_every_opening_in_3d_has_its_flight_and_its_pictures():
    flights = (ROOT / "frontend/src/docs/opening.ts").read_text()
    recorder = (ROOT / "frontend/tools/portraits.mjs").read_text()
    names = {
        info["open"].split()[1]
        for info in yaml.safe_load((HOOKS / "pages.yml").read_text()).values()
        if info.get("open", "").startswith("shot ")
    }
    for name in names | {"lost"}:
        assert re.search(rf"^  {name}: \{{$", flights, re.M), f"{name}: add its flight to opening.ts"
        assert re.search(rf"^  {name}: \{{ scene:", recorder, re.M), f"{name}: add it to portraits.mjs"
        for file in (f"{name}.webp", f"{name}-small.webp"):
            assert (DOCS / "media/open" / file).is_file(), f"node tools/portraits.mjs open/{name}"


def test_the_steps_to_a_home_show_the_house_and_the_real_answers():
    opener, text = hook("opener"), (DOCS / "deployment.md").read_text()
    made = opener.setup(text, "../")
    assert made.count('class="setup__house"') == 1 and '="../media/story/duck.webp"' in made
    steps = re.findall(r"^\d\. \*\*", text[text.index(opener.SETUP) : text.index("</div>")], re.M)
    parts = {int(n) for n in re.findall(r'data-part="(\d)"', made)}
    assert parts == set(range(1, len(steps) + 1)), "every step adds something to the house"
    # What the page says a command answers is what scripts/duck.py prints.
    script = (ROOT / "scripts/duck.py").read_text()
    assert "Public HTTPS and anonymous access checks passed" in script and "tunnel {route}" in script
    assert '"configured" if' in script and 'else "pending"' in script


def test_large_sentences_and_captions_for_phones():
    said = hook("opener").said
    assert said("<ul>\n<li>“Hop”, “sit”, when it stands</li>\n</ul>") == (
        '<ul class="said">\n<li><span>“Hop”</span> <span>“sit”</span>, when it stands</li>\n</ul>'
    )
    plain = "<ul>\n<li>Not a “quote” first</li>\n</ul>"
    assert said(plain) == plain
    captions = hook("motion")._captions
    assert captions("**Hold** it.") == "<b>Hold</b> it."
    assert captions("Wide. || Small.") == (
        '<span class="clip__said--wide">Wide.</span><span class="clip__said--phone">Small.</span>'
    )


def test_every_clip_has_its_film_and_its_first_picture():
    # A <name>-phone clip is what phones show instead of <name> (docs/hooks/motion.py).
    clips = DOCS / "media" / "clips"
    names = {path.stem for path in clips.glob("*.json")}
    assert names
    for name in names:
        assert (clips / f"{name}.mp4").is_file() and (clips / f"{name}.jpg").is_file(), name
        assert name.removesuffix("-phone") in names, f"{name} has no wide clip beside it"


def test_reference_pages_read_the_code():
    gen = hook("gen")
    tools, routes, settings = gen.codedoc.tools(), gen.codedoc.routes(), gen.codedoc.settings()
    assert tools and all(tool.summary for tool in tools), "Every @tool needs a docstring"
    assert {tool.owner for tool in tools} <= set(gen.OWNERS), (
        "Group the new tools in docs/hooks/gen.py OWNERS"
    )
    assert routes and all(route.access for route in routes)
    assert {"GET", "POST", "WS"} <= {route.method for route in routes}
    assert settings and any(setting.profile for setting in settings)
    assert gen.codedoc.api_version().isdigit()


def test_reference_pages_link_to_real_sections():
    gen, repo = hook("gen"), site()["repo_url"]
    virtual = set(gen.GENERATED) | set(gen.COPIES)
    problems = []
    for page, (_, kind) in gen.GENERATED.items():
        markdown = gen.BUILDERS[kind](repo)
        assert markdown.count("\n# ") + markdown.startswith("# ") <= 1 and "\n# " in markdown
        for link in re.findall(r"\]\(([^)\s]+)\)", FENCE.sub("", markdown)):
            target, _, fragment = link.partition("#")
            if not target or re.match(r"^https?:", target):
                continue
            path = posixpath.normpath(posixpath.join(posixpath.dirname(page), target))
            if path in virtual:
                continue
            if not (DOCS / path).is_file():
                problems.append(f"{page}: {link} is missing")
            elif fragment and fragment not in anchors(DOCS / path):
                problems.append(f"{page}: {link} has no such section")
    assert not problems, "\n".join(problems)


def test_hand_written_docs_name_every_tool_and_profile_field():
    codedoc = hook("gen").codedoc
    architecture = (DOCS / "architecture.md").read_text()
    deployment = (DOCS / "deployment.md").read_text()
    tools = {tool.name for tool in codedoc.tools()}
    assert tools - set(re.findall(r"(?:duck|voice|set)_\w+", architecture)) == set(), (
        "Describe these in docs/architecture.md"
    )
    fields = [setting.name for setting in codedoc.settings() if setting.profile]
    assert [field for field in fields if field not in deployment] == [], (
        "Describe these in docs/deployment.md"
    )


def test_landing_moves_have_clips_and_reduced_motion_stills():
    moves = site()["extra"]["moves"]
    assert moves
    for move in moves:
        assert {"name", "clip", "repo", "about"} <= move.keys(), move
        clip = DOCS / move["clip"]
        still = clip.with_name(f"{clip.stem}-still{clip.suffix}")
        assert clip.is_file() and still.is_file(), f"{move['name']} needs {clip.name} and {still.name}"
        assert re.fullmatch(r"[\w.-]+/[\w.-]+", move["repo"]), move["repo"]


def test_the_landing_page_names_only_what_exists_and_stands_without_its_script():
    page = (DOCS / "overrides/home.html").read_text()
    for name in re.findall(r"'(media/[^' ]+\.\w+)' \| url", page):
        assert (DOCS / name).is_file(), name
    for scene in re.findall(r'\("\w+", "([\w-]+)", "\w+"\)', page):
        assert (DOCS / f"media/scenes/{scene}.json").is_file(), scene
    # The flight through the chapters needs a stop for each of them, on wide and narrow screens alike.
    chapters = re.findall(r'call chapter\("(\w+)"', page)
    assert chapters == ["drive", "talk", "teach", "roam"], "The order of the story, CONTRIBUTING.md"
    story = (ROOT / "frontend/src/docs/story.ts").read_text()
    for name in chapters:
        assert len(re.findall(rf"^  {name}: \[$", story, re.M)) == 2, f"story.ts: {name}, wide and narrow"
    for screen in re.findall(r'\("(duck|drive|talk|map)", "', page):
        for platform in ("ios", "android"):
            assert (DOCS / f"media/story/app/{platform}-{screen}.webp").is_file()
    css = (DOCS / "stylesheets/landing.css").read_text()
    assert ":is(.no-js, :has(.story.is-failed)) .landing" in css and "prefers-reduced-motion: reduce" in css
    # Material keeps the phone's menu inside .md-main, so only a wide screen, which has no menu button, may hide it.
    for rule in re.findall(r"^.*\.md-main \{ display: none.*$", css, re.M):
        assert rule.startswith("@media (min-width: 76.25em)"), "The menu button would open nothing"


def test_the_search_on_a_phone_is_taller_than_the_header():
    # A blurred header is the frame of everything fixed inside it, and the search that covers a phone's screen is:
    # with the blur on, it is as tall as the header and shows no result.
    css = (DOCS / "stylesheets/duck.css").read_text()
    assert re.search(r"^\.md-header \{[^}]*backdrop-filter: blur", css, re.M), (
        "No blur, no need for this rule"
    )
    opened = re.search(r'\[data-md-toggle="search"\]:checked ~ \.md-header \{([^}]*)\}', css)
    assert opened and opened[1].split() == "-webkit-backdrop-filter: none; backdrop-filter: none;".split()


def test_the_logo_and_icons_are_what_their_script_draws():
    # The pixel maps in scripts/logo.py are the source; an edit to an SVG alone would be lost on the next run.
    spec = importlib.util.spec_from_file_location("quack_logo", ROOT / "scripts/logo.py")
    logo = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(logo)
    drawn = logo.drawn()
    assert {"docs/media/quack.svg", "frontend/src/quack.svg", "frontend/public/favicon.svg"} <= drawn.keys()
    for name, svg in drawn.items():
        assert (ROOT / name).read_text() == svg, f"{name}: run python3 scripts/logo.py"


# What each app shows of the privacy policy, and where its own code may name a page of the site.
APPS = {
    "ios": (ROOT / "ios" / "AppStore" / "privacy-policy.md", "*.swift"),
    "android": (ROOT / "android" / "app" / "src" / "main" / "assets" / "privacy-policy.md", "*.kt"),
}


@pytest.fixture(params=APPS)
def app(request):
    if not APPS[request.param][0].exists():
        pytest.skip(f"The {request.param} app's source is not in this checkout")
    return request.param


def test_the_app_and_the_site_show_the_same_privacy_policy(app):
    policy, page = APPS[app][0], DOCS / f"{app}-privacy.md"
    assert policy.read_text() == page.read_text(), (
        f"{policy.relative_to(ROOT)} and {page.relative_to(ROOT)} differ"
    )


def test_the_apps_links_to_the_site_open(app):
    pages = {
        page.removesuffix("index.md").removesuffix(".md").rstrip("/"): page
        for page in nav_files(site()["nav"])
    }
    url = site()["site_url"]
    link = re.compile(re.escape(url) + r"([\w/-]*)(?:#([\w-]+))?")
    found, problems = 0, []
    for source in (ROOT / app).rglob(APPS[app][1]):
        # Kotlin names the site once and adds the pages to it: site + "android-app/".
        for path, fragment in link.findall(source.read_text().replace('site + "', f'"{url}')):
            found += 1
            page = pages.get(path.rstrip("/"))
            if page is None:
                problems.append(f"{source.relative_to(ROOT)}: no page {path}")
            elif fragment and fragment not in anchors(DOCS / page):
                problems.append(f"{source.relative_to(ROOT)}: {page} has no section #{fragment}")
    assert found and not problems, "\n".join(problems)


def test_published_docs_hold_no_addresses_emails_or_secrets():
    templates = sorted([*(DOCS / "overrides").rglob("*.html"), *HOOKS.glob("*.html")])
    problems = []
    for doc in [*published(), *templates, ROOT / "mkdocs.yml"]:
        text = doc.read_text()
        for address in re.findall(r"(?<![\w.])(?:\d{1,3}\.){3}\d{1,3}(?![\w.])", text):
            ip = ipaddress.ip_address(address)
            if not (ip.is_loopback or ip.is_unspecified or any(ip in net for net in EXAMPLE_NETWORKS)):
                problems.append(f"{doc.relative_to(ROOT)}: {address}, use a placeholder such as <duck-ip>")
        for email in re.findall(r"[\w.%+-]+@[\w-]+(?:\.[\w-]+)*\.[a-z]{2,}", text):
            if email == CONTACT and doc in CONTACT_PAGES:
                continue
            if not email.endswith("users.noreply.github.com"):
                problems.append(f"{doc.relative_to(ROOT)}: {email}")
        problems += [
            f"{doc.relative_to(ROOT)}: a token like {match[:8]}…" for match in SECRET.findall(text)
        ]
    assert not problems, "\n".join(problems)


# What search engines, link previews and AI apps read (docs/hooks/seo.py)

BASE = "https://example.com/quack/"
REPO = "https://github.com/someone/quack"


def test_every_page_has_a_title_and_a_description_of_its_own():
    seo = hook("seo")
    said = seo.load()
    assert seo.problems(said, list(nav_files(site()["nav"]))) == []
    for page, info in said["pages"].items():
        # Search results cut titles at about 60 characters and descriptions at about 160.
        assert 20 <= len(seo.title(info)) <= 62, (page, len(seo.title(info)))
        assert 110 <= len(info["description"]) <= 160, (page, len(info["description"]))
        assert "MicroDuck" in info["description"] and "Quack" in seo.title(info), page


def test_a_page_without_or_with_a_borrowed_description_stops_the_build():
    seo = hook("seo")
    said = {
        "pages": {
            "a.md": {"title": "A", "description": "Same."},
            "b.md": {"title": "B", "description": "Same."},
        }
    }
    said["pages"]["c.md"] = {"title": "C", "description": "Own.", "card": "a card nobody drew"}
    found = seo.problems(said, ["a.md", "b.md", "c.md", "new.md"])
    assert found == [
        "new.md has no title and description",
        "b.md has the same description as a.md",
        "c.md has no card at docs/media/cards/c.jpg",
    ]


def test_link_cards_are_the_size_that_previews_ask_for_and_small():
    from PIL import Image

    seo = hook("seo")
    cards = {DOCS / seo.card(page) for page, info in seo.load()["pages"].items() if "card" in info}
    assert cards == set((DOCS / "media/cards").iterdir())
    for path in cards | {DOCS / seo.SHARED_CARD}:
        with Image.open(path) as image:
            assert image.size == (1280, 640), path.name
        assert path.stat().st_size < 150_000 or path.name == "social-preview.png", path.name
    drawn = (ROOT / "frontend/tools/cards.mjs").read_text(encoding="utf-8")
    assert all(re.search(rf"^  '?{path.stem}'?: {{$", drawn, re.MULTILINE) for path in cards)


def test_structured_data_has_what_search_engines_ask_for_and_claims_no_ratings():
    # Required by Google for each type, in developers.google.com/search/docs/appearance/structured-data.
    # SoftwareApplication also wants a rating for its stars; there is none, so there must be none here.
    required = {
        "SoftwareApplication": {"name", "offers"},
        "MobileApplication": {"name", "offers"},
        "SoftwareSourceCode": {"name", "codeRepository"},
        "BreadcrumbList": {"itemListElement"},
        "TechArticle": {"headline", "image", "author"},
        "VideoObject": {"name", "thumbnailUrl", "uploadDate"},
    }
    seo = hook("seo")
    said = seo.load()
    seo.changed = lambda *paths, first=False: "2026-12-23T10:00:00+01:00"
    shown = {
        page: (DOCS / page).read_text(encoding="utf-8") if (DOCS / page).is_file() else ""
        for page in said["pages"]
    }
    clips = "".join(f'<source src="media/clips/{name}.mp4">' for name in ("games", "games-phone", "flock"))
    for page in said["pages"]:
        data = seo.graph(page, f"{BASE}{page}", "Short", said, clips, BASE, REPO)
        assert data["@context"] == "https://schema.org"
        for thing in data["@graph"]:
            assert required[thing["@type"]] <= thing.keys(), (page, thing["@type"])
            assert not {"aggregateRating", "review"} & thing.keys(), page
        kinds = [thing["@type"] for thing in data["@graph"]]
        assert kinds.count("VideoObject") == (0 if page == "index.md" else 2), page
        for link in ("installUrl", "downloadUrl"):
            for thing in data["@graph"]:
                where = thing.get(link, "").removeprefix(REPO)
                assert where in shown[page], f"{page} does not show {where}"


def test_every_film_on_a_page_has_a_name_for_search():
    seo = hook("seo")
    text = "\n".join(path.read_text(encoding="utf-8") for path in [*published(), HOOKS / "pages.yml"])
    used = set(re.findall(r"^(?:::clip|  open: clip) ([\w-]+)", text, re.MULTILINE))
    assert used and used <= seo.load()["films"].keys()


def test_the_markdown_copy_of_a_page_stands_alone():
    seo = hook("seo")
    page = (
        '# T\n\n<img src="a.webp" alt="A duck">\n\n![Map](m.png){ width=300 }\n\n[Roam](roam.md#games) { .button }\n\n'
        '??? note "More"\n    One.\n\n    ??? note "Inner"\n        Two.\n\n<!-- a remark -->\n```sh\n<id> [x](y)\n```\n'
    )
    assert seo.plain(page, lambda target: f"{BASE}{target}") == (
        f"# T\n\n(Picture: A duck)\n\n(Picture: Map)\n\n[Roam]({BASE}roam.md#games)\n\n"
        "**More**\n\nOne.\n\n**Inner**\n\nTwo.\n\n```sh\n<id> [x](y)\n```\n"
    )
    for name in nav_files(site()["nav"]):
        if (path := DOCS / name).is_file():
            made = re.sub(
                FENCE, "", seo.plain(path.read_text(encoding="utf-8"), lambda target: f"{BASE}{target}")
            )
            assert not re.search(
                r"^ *(\?\?\?|::(scene|clip))|<(img|picture|div|p)\b", made, re.MULTILINE
            ), name


def test_the_list_for_ai_apps_follows_the_llms_txt_format():
    seo = hook("seo")
    text = seo.listing(
        [("Start", [("quickstart.md", "Quickstart", f"{BASE}quickstart/index.md")])], seo.load(), BASE
    )
    lines = text.splitlines()
    assert lines[0].startswith("# ") and lines[2].startswith("> ")
    assert re.search(
        rf"^## Start\n\n- \[Quickstart\]\({BASE}quickstart/index\.md\): \S", text, re.MULTILINE
    )
