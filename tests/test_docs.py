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
    assert set(nav) - {"index.md"} - set(openers) == set(), "Give these pages a dek in docs/hooks/pages.yml"
    assert set(openers) - set(nav) == set(), "docs/hooks/pages.yml describes pages that are not in the nav"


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
    templates = sorted((DOCS / "overrides").glob("*.html"))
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
