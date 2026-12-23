"""Read the facts behind the generated reference pages straight from the code, with the standard library only.

The docs build (docs/hooks/gen.py) and the drift tests (tests/test_docs.py) both use this module, so the site
and `make check` read the code the same way. It parses the source and never imports the app, so it needs no
FastAPI, Strands or robot.

    tools()     every function decorated with Strands' @tool in app/, with its signature and docstring
    routes()    every FastAPI route and mount in app/, and who may call it (app/auth.py, app/guests.py)
    settings()  every environment variable that app/, deploy/ and scripts/ read, and the instance profile
"""

from __future__ import annotations

import ast
import html
import re
import subprocess
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
METHODS = {"get", "post", "put", "patch", "delete", "head", "options", "websocket"}


def _modules(root: Path, *folders: str):
    for folder in folders:
        for path in sorted((root / folder).glob("*.py")):
            yield path.relative_to(root).as_posix(), ast.parse(path.read_text(encoding="utf-8"), str(path))


def _functions(tree):
    """Every function in a module, nested ones too, with the names of the scopes around it, in source order."""
    found, stack = [], [(tree, ())]
    while stack:
        node, scope = stack.pop()
        for child in ast.iter_child_nodes(node):
            if isinstance(child, (ast.FunctionDef, ast.AsyncFunctionDef)):
                found.append((child, scope))
                stack.append((child, (*scope, child.name)))
            elif isinstance(child, ast.ClassDef):
                stack.append((child, (*scope, child.name)))
            else:
                stack.append((child, scope))
    return sorted(found, key=lambda pair: pair[0].lineno)


def _text(node):
    return ast.unparse(node) if node is not None else ""


# ------------------------------------------------------------------ agent tools


@dataclass
class Arg:
    name: str
    kind: str
    default: str | None
    about: str = ""


@dataclass
class Tool:
    name: str
    module: str
    line: int
    owner: str
    summary: str
    args: list[Arg]
    returns: str

    @property
    def signature(self) -> str:
        parts = [f"{a.name}: {a.kind}" if a.kind else a.name for a in self.args]
        parts = [p + ("" if a.default is None else f" = {a.default}") for p, a in zip(parts, self.args)]
        tail = f" -> {self.returns}" if self.returns else ""
        one = f"{self.name}({', '.join(parts)}){tail}"
        if len(one) <= 88:
            return one
        return f"{self.name}(\n" + "".join(f"    {p},\n" for p in parts) + f"){tail}"


def _tool_names(tree):
    """The local names Strands' tool decorator goes by in a module."""
    names = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.ImportFrom) and (node.module or "").split(".")[0] in ("strands", "tools"):
            names |= {a.asname or a.name for a in node.names if a.name == "tool"}
    return names


def _is_tool(decorator, names):
    target = decorator.func if isinstance(decorator, ast.Call) else decorator
    if isinstance(target, ast.Name):
        return target.id in names
    return isinstance(target, ast.Attribute) and target.attr == "tool" and _text(target.value) == "strands"


def _docstring(doc: str):
    """Split a Google-style docstring into its summary and the text for each argument."""
    summary, about, section, indent, current = [], {}, "", None, None
    for line in doc.splitlines():
        heading = re.fullmatch(
            r"\s*(Args|Arguments|Parameters|Returns|Raises|Yields|Example|Examples):\s*", line
        )
        if heading:
            section, indent, current = heading[1], None, None
            continue
        if section in ("Args", "Arguments", "Parameters"):
            if not line.strip():
                continue
            depth = len(line) - len(line.lstrip())
            indent = depth if indent is None else indent
            start = re.match(r"\s*\*{0,2}(\w+)(?:\s*\([^)]*\))?:\s*(.*)", line)
            if depth == indent and start:
                current = start[1]
                about[current] = start[2].strip()
            elif current:
                about[current] = f"{about[current]} {line.strip()}".strip()
        elif not section:
            summary.append(line)
    return "\n".join(summary).strip(), about


def _arguments(node):
    args = node.args
    plain = [*args.posonlyargs, *args.args]
    defaults = [None] * (len(plain) - len(args.defaults)) + list(args.defaults)
    pairs = list(zip(plain, defaults)) + list(zip(args.kwonlyargs, args.kw_defaults))
    found = [Arg(a.arg, _text(a.annotation), None if d is None else _text(d)) for a, d in pairs]
    if args.vararg:
        found.append(Arg("*" + args.vararg.arg, _text(args.vararg.annotation), None))
    if args.kwarg:
        found.append(Arg("**" + args.kwarg.arg, _text(args.kwarg.annotation), None))
    return [a for a in found if a.name not in ("self", "cls")]


def tools(root: Path = ROOT) -> list[Tool]:
    """Every function decorated with Strands' @tool in app/, in source order, module by module."""
    found = []
    for module, tree in _modules(root, "app"):
        names = _tool_names(tree)
        for node, scope in _functions(tree):
            if not any(_is_tool(d, names) for d in node.decorator_list):
                continue
            summary, about = _docstring(ast.get_docstring(node) or "")
            args = _arguments(node)
            for arg in args:
                arg.about = about.get(arg.name.lstrip("*"), "")
            owner = ".".join(scope)
            found.append(Tool(node.name, module, node.lineno, owner, summary, args, _text(node.returns)))
    return found


# ------------------------------------------------------------------ HTTP routes


@dataclass
class Route:
    method: str
    path: str
    module: str
    line: int
    handler: str
    params: list[str] = field(default_factory=list)
    body: str = ""
    access: str = ""


def _string(node):
    return node.value if isinstance(node, ast.Constant) and isinstance(node.value, str) else None


def _models(root: Path):
    """Pydantic models by module: name -> field names, following bases and `from .x import Name` across app/."""
    classes, imports = {}, {}
    for module, tree in _modules(root, "app"):
        local = classes.setdefault(module, {})
        for node in tree.body:
            if isinstance(node, ast.ClassDef):
                fields = [
                    s.target.id
                    for s in node.body
                    if isinstance(s, ast.AnnAssign)
                    and isinstance(s.target, ast.Name)
                    and s.target.id != "model_config"
                ]
                local[node.name] = ([_text(b) for b in node.bases], fields)
            elif isinstance(node, ast.ImportFrom) and node.level == 1:
                for alias in node.names:
                    if node.module:  # from .fleet import DuckForm
                        target = (f"app/{node.module}.py", alias.name)
                    else:  # from . import providers, then providers.ModelChoice
                        target = (f"app/{alias.name}.py", "")
                    imports.setdefault(module, {})[alias.asname or alias.name] = target

    def resolve(module, name, seen=()):
        name = re.sub(r"\s*\|\s*None$|^Optional\[(.*)\]$", r"\1", name)
        if (module, name) in seen or not name:
            return None
        if "." in name:
            alias, _, rest = name.partition(".")
            source = imports.get(module, {}).get(alias)
            return resolve(source[0], rest, (*seen, (module, name))) if source and not source[1] else None
        if name in classes.get(module, {}):
            bases, fields = classes[module][name]
            inherited = []
            for base in bases:
                if base == "BaseModel":
                    return inherited + fields
                parent = resolve(module, base, (*seen, (module, name)))
                if parent is not None:
                    return parent + fields
            return None
        if name in imports.get(module, {}):
            return resolve(*imports[module][name], seen)
        return None

    return resolve


def _public(root: Path):
    """The /api paths app/auth.py lets through without signing in: the set `admit` checks `path in`."""
    tree = ast.parse((root / "app" / "auth.py").read_text(encoding="utf-8"))
    for node, _ in _functions(tree):
        if node.name != "admit":
            continue
        for compare in ast.walk(node):
            if (
                isinstance(compare, ast.Compare)
                and isinstance(compare.ops[0], ast.In)
                and isinstance(compare.comparators[0], ast.Set)
                and _text(compare.left) == "path"
            ):
                return {_string(e) for e in compare.comparators[0].elts}
    raise LookupError(
        "app/auth.py: Gate.admit no longer checks `path in {...}`; update docs/hooks/codedoc.py"
    )


def _guests(root: Path):
    """What friends reach, as (method, pattern, feature). The feature is "" for what every friend can use."""
    tree = ast.parse((root / "app" / "guests.py").read_text(encoding="utf-8"))
    values = {
        node.targets[0].id: node.value
        for node in tree.body
        if isinstance(node, ast.Assign) and isinstance(node.targets[0], ast.Name)
    }
    found = []
    try:
        parts = [("", values["OPEN"])]
        parts += [(_string(k), v) for k, v in zip(values["FEATURES"].keys, values["FEATURES"].values)]
        for feature, value in parts:
            for text in value.args if isinstance(value, ast.Call) else ():
                method, path = _string(text).split()
                pattern = re.escape(path).replace(r"\{duck\}", "[^/]+").replace(r"\*", ".+")
                found.append((method, re.compile(pattern), feature))
    except (KeyError, AttributeError) as exc:
        raise LookupError("app/guests.py: OPEN or FEATURES moved; update docs/hooks/codedoc.py") from exc
    return found


def _template(path):
    return re.compile("^" + re.sub(r"\\\{[^}]+\\\}", "[^/]+", re.escape(path)) + "$")


def _access(route: Route, handler, public, guests):
    if route.method == "WS":
        if any(isinstance(c, ast.Call) and _text(c.func) == "accept" for c in ast.walk(handler)):
            return "owner · guest"
        if any(_string(n) == "authorization" for n in ast.walk(handler)):
            return "bearer key"
        return "handler"
    if not route.path.startswith("/api/"):
        return "public"
    if route.path in public:
        return "public"
    pattern = _template(route.path)
    some = sorted(p for p in public if pattern.match(p))
    real = re.sub(r"\{[^}]+\}", "x", route.path)
    guest = next(
        (f for verb, path, f in guests if verb in (route.method, "*") and path.fullmatch(real)), None
    )
    if some:
        return "public for " + ", ".join(f"`{p}`" for p in some) + " · owner"
    if guest is None:
        return "owner"
    return f"owner · guest with `{guest}`" if guest else "owner · guest"


SPECIAL = {"Request", "WebSocket", "Response", "BackgroundTasks"}


def routes(root: Path = ROOT) -> list[Route]:
    """Every route and static mount the app declares, sorted by path."""
    models = _models(root)
    public = _public(root)
    guests = _guests(root)
    found = []
    for module, tree in _modules(root, "app"):
        routers = {}
        for node in ast.walk(tree):
            if isinstance(node, ast.Assign) and isinstance(node.value, ast.Call):
                if _text(node.value.func) in ("APIRouter", "FastAPI"):
                    prefix = next((_string(k.value) for k in node.value.keywords if k.arg == "prefix"), "")
                    for target in node.targets:
                        if isinstance(target, ast.Name):
                            routers[target.id] = prefix or ""
            if (
                isinstance(node, ast.Call)
                and isinstance(node.func, ast.Attribute)
                and node.func.attr == "include_router"
                and any(k.arg == "prefix" for k in node.keywords)
            ):
                raise LookupError(
                    f"{module}: include_router(prefix=...) is not understood by docs/hooks/codedoc.py"
                )
        for node, _ in _functions(tree):
            for decorator in node.decorator_list:
                if not (isinstance(decorator, ast.Call) and isinstance(decorator.func, ast.Attribute)):
                    continue
                owner, verb = _text(decorator.func.value), decorator.func.attr
                if owner not in routers or verb not in METHODS or not decorator.args:
                    continue
                path = routers[owner] + (_string(decorator.args[0]) or "")
                route = Route(
                    "WS" if verb == "websocket" else verb.upper(), path, module, decorator.lineno, node.name
                )
                holes = set(re.findall(r"\{(\w+)", path))
                args = node.args.args + node.args.kwonlyargs
                defaults = [None] * (len(node.args.args) - len(node.args.defaults)) + list(
                    node.args.defaults
                )
                defaults += list(node.args.kw_defaults)
                for arg, default in zip(args, defaults):
                    kind = _text(arg.annotation)
                    fields = models(module, kind) if kind else None
                    if fields is None and (kind in SPECIAL or (not kind and arg.arg in ("req", "ws"))):
                        continue
                    if fields is not None:
                        optional = bool(re.search(r"\|\s*None$|^Optional\[", kind)) or default is not None
                        name = re.sub(r"\s*\|\s*None$|^Optional\[(.*)\]$", r"\1", kind).rpartition(".")[2]
                        route.body = f"`{name}`" + (" (optional)" if optional else "")
                        route.body += ": " + ", ".join(f"`{f}`" for f in fields) if fields else ""
                    elif arg.arg in holes:
                        route.params.append(f"`{arg.arg}` path" + (f" · {kind}" if kind else ""))
                    else:
                        if isinstance(default, ast.Call) and _text(default.func) in ("Query", "Path"):
                            default = default.args[0] if default.args else None  # Query(0, ge=0) -> 0
                        shown = "" if default is None else _text(default)
                        query = f"`{arg.arg}` query" + (f" · {kind}" if kind else "")
                        route.params.append(query + (f" = `{shown}`" if shown and shown != "''" else ""))
                route.params[:0] = [f"`{h}` path" for h in sorted(holes) if h not in {a.arg for a in args}]
                route.access = _access(route, node, public, guests)
                found.append(route)
        for node in ast.walk(tree):
            if (
                isinstance(node, ast.Call)
                and isinstance(node.func, ast.Attribute)
                and node.func.attr == "mount"
                and _text(node.func.value) in routers
                and node.args
            ):
                path = routers[_text(node.func.value)] + (_string(node.args[0]) or "")
                kind = (
                    _text(node.args[1].func)
                    if len(node.args) > 1 and isinstance(node.args[1], ast.Call)
                    else ""
                )
                route = Route("GET", path.rstrip("/") + "/{file}", module, node.lineno, kind or "mount")
                route.params, route.access = ["`file` path"], "public"
                found.append(route)
    order = {"GET": 0, "HEAD": 1, "POST": 2, "PUT": 3, "PATCH": 4, "DELETE": 5, "OPTIONS": 6, "WS": 7}
    return sorted(found, key=lambda r: (r.path, order.get(r.method, 9)))


# ------------------------------------------------------------------ environment settings


@dataclass
class Setting:
    name: str
    default: str | None = None
    switch: str = ""
    readers: list[tuple[str, int]] = field(default_factory=list)
    profile: bool = False


def _environ(node):
    return _text(node) in ("os.environ", "environ")


def _mentions_environ(node):
    return any(_environ(n) for n in ast.walk(node))


def _profile(root: Path):
    tree = ast.parse((root / "deploy" / "profiles.py").read_text(encoding="utf-8"))
    for node in tree.body:
        if isinstance(node, ast.Assign) and any(_text(t) == "FIELDS" for t in node.targets):
            return list(ast.literal_eval(node.value))
    raise LookupError("deploy/profiles.py: FIELDS moved; update docs/hooks/codedoc.py")


def settings(root: Path = ROOT) -> list[Setting]:
    """Every variable read from the environment in app/, deploy/ and scripts/, plus the instance profile fields."""
    found: dict[str, Setting] = {}

    def note(name, module, line, default=None, switch=""):
        if not re.fullmatch(r"[A-Z][A-Z0-9_]+", name or ""):
            return
        item = found.setdefault(name, Setting(name))
        item.readers.append((module, line))
        if default is not None and item.default is None:
            item.default = default
        item.switch = item.switch or switch

    for module, tree in _modules(root, "app", "deploy", "scripts"):
        parents = {child: node for node in ast.walk(tree) for child in ast.iter_child_nodes(node)}
        aliases = set()
        for node in ast.walk(tree):
            # get = (os.environ if values is None else values).get
            if (
                isinstance(node, ast.Assign)
                and isinstance(node.value, ast.Attribute)
                and node.value.attr == "get"
            ):
                if _mentions_environ(node.value.value):
                    aliases |= {t.id for t in node.targets if isinstance(t, ast.Name)}
        for node in ast.walk(tree):
            name, default = None, None
            if isinstance(node, ast.Call) and node.args:
                func = node.func
                is_get = isinstance(func, ast.Attribute) and (
                    (func.attr == "getenv" and _text(func.value) == "os")
                    or (func.attr == "get" and _environ(func.value))
                )
                if is_get or (isinstance(func, ast.Name) and func.id in aliases):
                    name = _string(node.args[0])
                    if len(node.args) > 1:
                        value = node.args[1]
                        default = repr(value.value) if isinstance(value, ast.Constant) else _text(value)
            elif isinstance(node, ast.Subscript) and _environ(node.value):
                name = _string(node.slice)
            if not name:
                continue
            switch = ""
            parent = parents.get(node)
            if (
                isinstance(parent, ast.Compare)
                and parent.left is node
                and isinstance(parent.ops[0], ast.Eq)
            ):
                switch = _string(parent.comparators[0]) or ""
            note(name, module, node.lineno, default, switch)
    for name in _profile(root):
        found.setdefault(name, Setting(name)).profile = True
    return sorted(found.values(), key=lambda s: s.name)


def commit(root: Path = ROOT) -> str:
    """The checked-out commit, or "" outside a git checkout."""
    try:
        out = subprocess.run(
            ["git", "rev-parse", "HEAD"], cwd=root, capture_output=True, text=True, timeout=5
        )
        return out.stdout.strip() if out.returncode == 0 else ""
    except (OSError, subprocess.SubprocessError):
        return ""


def providers(root: Path = ROOT) -> list[str]:
    """The model providers Settings offers (app/providers.py PROVIDERS), without the offline local commands."""
    tree = ast.parse((root / "app" / "providers.py").read_text(encoding="utf-8"))
    for node in tree.body:
        if isinstance(node, ast.Assign) and any(_text(t) == "PROVIDERS" for t in node.targets):
            return [
                _string(value.args[0])
                for key, value in zip(node.value.keys, node.value.values)
                if _string(key) != "local" and isinstance(value, ast.Call) and value.args
            ]
    return []


def api_version(root: Path = ROOT) -> str:
    """The MicroDuck API version the dashboard advertises (app/protocol.py API_VERSION)."""
    tree = ast.parse((root / "app" / "protocol.py").read_text(encoding="utf-8"))
    for node in tree.body:
        if isinstance(node, ast.Assign) and any(_text(t) == "API_VERSION" for t in node.targets):
            return str(ast.literal_eval(node.value))
    return ""


# ------------------------------------------------------------------ markdown


def escape(text: str) -> str:
    """Plain text as Markdown that renders exactly as written."""
    text = html.escape(text, quote=False)
    text = re.sub(r"([\\`*_\[\]|])", r"\\\1", text)
    return re.sub(r"^(\s*)([#>+-]|\d+\.)", r"\1\\\2", text, flags=re.M)


def prose(text: str, links: dict[str, str] | None = None) -> str:
    """A docstring as Markdown paragraphs, with known names turned into code links."""
    links = links or {}
    pattern = re.compile(r"\b(" + "|".join(map(re.escape, sorted(links, key=len, reverse=True))) + r")\b")
    paragraphs = []
    for block in re.split(r"\n\s*\n", text.strip()):
        line = " ".join(part.strip() for part in block.splitlines())
        if not links:
            paragraphs.append(escape(line))
            continue
        out, last = [], 0
        for match in pattern.finditer(line):
            out += [escape(line[last : match.start()]), f"[`{match[1]}`]({links[match[1]]})"]
            last = match.end()
        paragraphs.append("".join([*out, escape(line[last:])]))
    return "\n\n".join(p for p in paragraphs if p)


def cell(text: str) -> str:
    return text.replace("|", "\\|").replace("\n", " ")
