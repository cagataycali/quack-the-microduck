"""mkdocs hook: pages made at build time, so they cannot fall behind the code.

    reference/tools.md      <- every @tool in app/ (docs/hooks/codedoc.py tools())
    reference/api.md        <- every FastAPI route in app/, with who may call it (routes())
    reference/settings.md   <- every environment variable and instance profile field (settings())
    project/contributing.md <- CONTRIBUTING.md
    project/security.md     <- SECURITY.md
    project/credits.md      <- licenses/README.md

None of them is written to docs/: they exist only in the built site, so nothing can be committed stale.
"Edit this page" on them opens the source they come from. Links that leave docs/ (to app/, LICENSE, ...) are
rewritten to GitHub, so every page keeps working links both on GitHub and on the site.

The page builders below use the standard library only; tests/test_docs.py renders them without mkdocs.
"""

from __future__ import annotations

import importlib.util
import posixpath
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]


def _load(name):
    if name in sys.modules:
        return sys.modules[name]
    spec = importlib.util.spec_from_file_location(name, HERE / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules[name] = module
    spec.loader.exec_module(module)
    return module


codedoc = _load("codedoc")

# Site page -> the repository file it is made from. Links between them are rewritten to stay on the site.
COPIES = {
    "project/contributing.md": "CONTRIBUTING.md",
    "project/security.md": "SECURITY.md",
    "project/credits.md": "licenses/README.md",
}
GENERATED = {
    "reference/tools.md": ("app/agent.py", "tools"),
    "reference/api.md": ("app/server.py", "api"),
    "reference/settings.md": ("app/config.py", "settings"),
}

# Who gets each group of tools. The key is the function in app/ that builds the tool.
OWNERS = {
    "make_tools": "every",
    "camera_tool": "seeing",
    "video_tool": "seeing",
    "Voice.camera": "voice",
    "Thinker.message_tool": "thinker",
    "Thinker.voice_tool": "aloud",
    "speech_tool": "apps",
}
GROUPS = {
    "every": (
        "Every agent",
        "Chat, voice calls, Telegram and the Thinker all get these, built per turn by `make_tools` in "
        "`app/agent.py`. Anything that moves a duck still needs the agent switches in **Settings** and a "
        "person with the controls enabled. Telegram goes without `set_chips`, because nobody there sees the "
        "chips. Live video checks with GPT-6.3 Astra fill in a `chips` field with their answer instead of calling it.",
    ),
    "seeing": (
        "Seeing through the ducks",
        "Added when a cloud model is chosen and agent camera access is on in **Settings**. Recording video "
        "also needs GPT-6.3 Astra, from the saved model or a saved OpenAI key.",
    ),
    "voice": (
        "Voice calls",
        "Speech models take no pictures from tools, so a voice call gets its own `duck_camera`, which asks "
        "the chat model to describe the frames.",
    ),
    "thinker": ("The Thinker", "A duck's Thinker gets this when it may message you on Telegram."),
    "aloud": (
        "The Thinker, out loud",
        "A duck's Thinker gets this while a voice call or its audio bridge can speak for it. Live video checks with GPT-6.3 Astra "
        "fill in a `voice_say` line with their answer instead of calling the tool.",
    ),
    "apps": (
        "AI apps over MCP",
        "An AI app that connects over [MCP](../mcp-spec.md) gets the tools of every agent, seeing through the "
        "ducks, and this one to speak through a duck.",
    ),
}


def group(tool) -> tuple[str, str, str]:
    """(key, title, intro) of the group a tool belongs to; an unknown builder gets a group of its own."""
    key = OWNERS.get(tool.owner, tool.owner)
    title, intro = GROUPS.get(key, (f"Defined in `{tool.owner or tool.module}`", ""))
    return key, title, intro


def _source(repo: str, ref: str, module: str, line: int = 0) -> str:
    return f"{repo}/blob/{ref}/{module}" + (f"#L{line}" if line else "")


def _front(title: str, description: str) -> str:
    return f'---\ntitle: {title}\ndescription: "{description}"\n---\n\n'


def tool_anchors(tools) -> list[str]:
    """One id per tool on the page; a name defined twice gets its group added the second time."""
    seen, ids = set(), []
    for tool in tools:
        ids.append(tool.name if tool.name not in seen else f"{tool.name}-{group(tool)[0]}")
        seen.add(tool.name)
    return ids


def _value(code: str, unquote: bool = False) -> str:
    """A default as the code spells it. An empty string reads "empty"; unquote shows other strings as text."""
    literal = re.fullmatch(r"'(.*)'|\"(.*)\"", code)
    text = (literal[1] if literal[1] is not None else literal[2]) if literal else code
    if literal and not text:
        return "empty"
    return f"`{codedoc.cell(text if unquote else code)}`"


def tools_page(repo: str, ref: str = "main", root: Path = ROOT) -> str:
    tools = codedoc.tools(root)
    ids = tool_anchors(tools)
    links = {t.name: f"#{t.name}" for t in tools}
    unique = sorted({t.name for t in tools})
    groups: dict[str, list] = {}
    for tool, anchor in zip(tools, ids):
        groups.setdefault(group(tool), []).append((tool, anchor))
    out = [
        _front(
            "Agent tools",
            f"All {len(unique)} tools the agents can call, read from the @tool functions in app/.",
        ),
        "# Agent tools\n",
        "Every agent works the ducks through these Strands tools and nothing else. Each one is read from the "
        "code at every docs build: the signature, and the docstring the model itself reads. There is no raw "
        "robot call, shell, file system, web fetch or power switch among them. [How it works]"
        "(../architecture.md#strands) explains the guard around them.\n",
        "A tool that concerns a duck takes `name`: one name, several separated by commas, or `all`. Without "
        "one it uses the ducks selected on the dashboard, or the only one.\n",
        '<div class="toolmap" markdown>\n',
        "| Group | Tools |",
        "| --- | --- |",
    ]
    for (_, title, _), items in groups.items():
        slug = re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")
        names = " ".join(f"[`{t.name}`](#{a})" for t, a in items)
        out.append(f"| [{codedoc.cell(title)}](#{slug}) | {names} |")
    out.append("\n</div>\n")
    for (_, title, intro), items in groups.items():
        out += [f"## {title}\n", intro + "\n" if intro else ""]
        for tool, anchor in items:
            label = f"`{tool.name}`" + ("" if anchor == tool.name else f" in {title.lower()}")
            out += [
                f'<div class="tool" markdown>\n\n### {label} {{#{anchor}}}\n',
                f"```python\n{tool.signature}\n```\n",
                codedoc.prose(tool.summary, {k: v for k, v in links.items() if k != tool.name}) + "\n",
            ]
            if tool.args:
                out += ["| Argument | Type | Default | What it means |", "| --- | --- | --- | --- |"]
                for arg in tool.args:
                    default = "required" if arg.default is None else _value(arg.default)
                    kind = f"`{codedoc.cell(arg.kind)}`" if arg.kind else ""
                    about = codedoc.prose(arg.about, links).replace("\n\n", "<br>") if arg.about else ""
                    out.append(f"| `{arg.name}` | {kind} | {default} | {about} |")
                out.append("")
            where = f"{tool.module}:{tool.line}"
            out.append(
                f'<p class="tool__src"><a href="{_source(repo, ref, tool.module, tool.line)}">{where}</a></p>\n\n</div>\n'
            )
    return "\n".join(out)


PILLS = {"public": "public", "owner": "owner", "guest": "guest", "bearer key": "key", "handler": "key"}


def _pill(access: str) -> str:
    parts = []
    for word in re.split(r"\s*·\s*", access):
        if word.startswith("public for "):
            parts.append(
                f'<span class="pill pill--public">public</span> <small>{word[len("public for ") :]}</small>'
            )
        else:
            label = "duck key" if word == "bearer key" else word
            parts.append(f'<span class="pill pill--{PILLS.get(word, "owner")}">{label}</span>')
    return " ".join(parts)


def api_page(repo: str, ref: str = "main", root: Path = ROOT) -> str:
    routes = codedoc.routes(root)
    sections = [
        ("Under /api", "JSON unless the route sends a picture, a file or a stream.", "/api/"),
        ("WebSockets", "Upgrades need the exact public Origin, like browser writes.", "WS"),
        ("App shell", "The page, its icons and its built assets. Only Host and Origin are checked.", ""),
    ]
    out = [
        _front(
            "HTTP API", f"All {len(routes)} routes of the dashboard server, read from app/ at every build."
        ),
        "# HTTP API\n",
        "Every route the dashboard serves, read from the FastAPI decorators in `app/` at each docs build. "
        "**Who** is worked out from the same code that decides it: the public list in `app/auth.py` and the "
        "guest list in `app/guests.py`. [How it works](../architecture.md#api-reference) explains what the "
        "main routes are for.\n",
        "- **owner**: a signed-in session cookie, `Authorization: Bearer` with the owner token for a "
        "trusted local integration, or a [paired phone](../phones.md)'s key. Phones cannot manage phones, "
        "passkeys or the keys of AI apps. Never put a token or key in a URL.",
        "- **guest**: a friend's invitation session. The handler then checks which ducks they were given.",
        "- **public**: no sign-in. Every request still needs the instance's exact Host, and every write the "
        "exact Origin.",
        "- **duck key**: the audio bridge on a paired duck, with its own pairing key.\n",
        "AI apps use `/mcp` with a key of their own, which opens none of these routes. See the "
        "[MCP specification](../mcp-spec.md).\n",
        "The demo (`make demo`) answers loopback requests without a sign-in.\n",
        '<div class="filterable" data-id="route" data-key="2" markdown>\n',
    ]
    for title, intro, match in sections:
        if match == "WS":
            rows = [r for r in routes if r.method == "WS"]
        elif match:
            rows = [r for r in routes if r.method != "WS" and r.path.startswith(match)]
        else:
            rows = [r for r in routes if r.method != "WS" and not r.path.startswith("/api/")]
        out += [
            f"## {title}\n",
            intro + "\n",
            "| Method | Path | Who | Takes | Source |",
            "| --- | --- | --- | --- | --- |",
        ]
        for r in rows:
            takes = "<br>".join([*r.params, *(["body " + r.body] if r.body else [])]) or "—"
            src = f'<a href="{_source(repo, ref, r.module, r.line)}" title="{r.module}:{r.line}">{r.handler}</a>'
            out.append(
                f'| <span class="pill pill--method pill--{r.method.lower()}">{r.method}</span> | `{codedoc.cell(r.path)}` | '
                f"{_pill(r.access)} | {codedoc.cell(takes)} | {src} |"
            )
        out.append("")
    out.append("</div>\n")
    return "\n".join(out)


def settings_page(repo: str, ref: str = "main", root: Path = ROOT) -> str:
    items = codedoc.settings(root)
    out = [
        _front(
            "Settings",
            f"All {len(items)} environment variables the dashboard and its scripts read, and the instance profile.",
        ),
        "# Settings\n",
        "Every environment variable that `app/`, `deploy/` and `scripts/` read, found in the code at each docs "
        "build, with the default the code falls back to. **Profile** marks the fields of an instance's private "
        "`instances/<id>/.env`. `python3 scripts/duck.py init` writes that file, and Compose hands exactly these "
        "fields to the dashboard container. The [deployment guide](../deployment.md#prepare-the-host) says what "
        "each profile field means. The AWS fields are read by the AWS SDK inside Strands, not by our code.\n",
        "Keep real values out of chat, issues, logs and Git.\n",
        '<div class="filterable" data-id="env" data-key="1" markdown>\n',
        "| Variable | Default | Profile | Read by |",
        "| --- | --- | --- | --- |",
    ]
    for s in items:
        if s.switch:
            default = f"off; `{codedoc.cell(s.switch)}` turns it on"
        elif s.default is None:
            default = "required" if s.readers and not s.profile else "—"
        else:
            default = _value(s.default, unquote=True)
        readers = (
            ", ".join(f'<a href="{_source(repo, ref, m, line)}">{m}:{line}</a>' for m, line in s.readers)
            or "—"
        )
        out.append(f"| `{s.name}` | {default} | {'yes' if s.profile else ''} | {readers} |")
    out.append("\n</div>\n")
    return "\n".join(out)


BUILDERS = {"tools": tools_page, "api": api_page, "settings": settings_page}


# ------------------------------------------------------------------ links that leave docs/

_FENCE = re.compile(r"^\s*(```|~~~)")
_LINK = re.compile(r"(\]\()(<?)([^)\s>]+)(>?)|((?:href|src)=\")([^\"]+)(\")")


def rewrite_links(markdown: str, repo_path: str, site_path: str, repo: str) -> str:
    """Point links that leave docs/ at GitHub, and links between copied root files at their site pages."""
    copies = {source: page for page, source in COPIES.items()}
    here = posixpath.dirname(repo_path)
    site_dir = posixpath.dirname(site_path)

    def target(link: str) -> str:
        if re.match(r"^([a-z][a-z0-9+.-]*:|#|/)", link, re.I):
            return link
        path, hash_, fragment = link.partition("#")
        resolved = posixpath.normpath(posixpath.join(here, path))
        if resolved.startswith("docs/") and not resolved.startswith("docs/hooks/"):
            new = posixpath.relpath(resolved[len("docs/") :], site_dir or ".")
        elif resolved in copies:
            new = posixpath.relpath(copies[resolved], site_dir or ".")
        elif resolved.startswith("../"):
            return link
        else:
            kind = "tree" if (ROOT / resolved).is_dir() else "blob"
            return f"{repo}/{kind}/main/{resolved}" + (hash_ + fragment if fragment else "")
        return new + (hash_ + fragment if hash_ else "")

    def swap(m):
        if m.group(1):
            return m.group(1) + m.group(2) + target(m.group(3)) + m.group(4)
        return m.group(5) + target(m.group(6)) + m.group(7)

    out, fence = [], None
    for line in markdown.splitlines(keepends=True):
        opened = _FENCE.match(line)
        if fence:
            fence = None if opened and opened.group(1) == fence else fence
            out.append(line)
        elif opened:
            fence = opened.group(1)
            out.append(line)
        else:
            out.append(_LINK.sub(swap, line))
    return "".join(out)


# ------------------------------------------------------------------ mkdocs events


def on_files(files, config, **kwargs):
    from mkdocs.structure.files import File

    repo, ref = config.repo_url.rstrip("/"), codedoc.commit() or "main"
    for page, (_, kind) in GENERATED.items():
        files.append(File.generated(config, page, content=BUILDERS[kind](repo, ref)))
    for page, source in COPIES.items():
        text = rewrite_links((ROOT / source).read_text(encoding="utf-8"), source, page, repo)
        files.append(File.generated(config, page, content=text))
    return files


def on_page_markdown(markdown, page, config, files, **kwargs):
    src = page.file.src_uri
    repo = config.repo_url.rstrip("/")
    edit = f"{repo}/edit/main/"
    if src in GENERATED:
        page.edit_url = edit + GENERATED[src][0]
    elif src in COPIES:
        page.edit_url = edit + COPIES[src]
    else:
        markdown = rewrite_links(markdown, "docs/" + src, src, repo)
    return markdown
