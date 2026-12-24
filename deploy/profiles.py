import os
import re
import secrets
import tempfile
from pathlib import Path
from zoneinfo import available_timezones

from app.config import ROOT, SLUG, Config

BASE = ROOT / "instances"
FIELDS = (
    "DUCK_ID",
    "DUCK_NAME",
    "DUCK_PORT",
    "DUCK_ORIGIN",
    "DUCK_COLOR",
    "DUCK_MODE",
    "DUCK_HOST",
    "DUCK_ROBOT_ID",
    "DUCK_SETUP_CODE",
    "DUCK_ALLOW_MOTION",
    "DUCK_OWNER_TOKEN",
    "STRANDS_MODEL_ID",
    "AWS_REGION",
    "AWS_BEARER_TOKEN_BEDROCK",
    "AWS_ACCESS_KEY_ID",
    "AWS_SECRET_ACCESS_KEY",
    "AWS_SESSION_TOKEN",
    "DUCK_BLUETOOTH",
    "DUCK_VISION",
    "DUCK_FRAME_RECEIVER",
    "TZ",
)
LATER = {"DUCK_BLUETOOTH": "0", "DUCK_VISION": "yolox", "DUCK_FRAME_RECEIVER": "", "TZ": ""}
DOMAIN = re.compile(r"(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}")


def folder(slug):
    if not SLUG.fullmatch(slug):
        raise ValueError("Use 1–32 lowercase letters, digits or internal dashes. Start with a letter.")
    path = BASE / slug
    if BASE.is_symlink() or path.is_symlink():
        raise ValueError("Use an ordinary directory for deployment settings")
    return path


def private_file(path, text):
    path.parent.mkdir(exist_ok=True, parents=True, mode=0o700)
    with tempfile.NamedTemporaryFile(dir=path.parent, mode="w", encoding="utf-8", delete=False) as f:
        try:
            f.write(text)
            f.flush()
            os.fsync(f.fileno())
            os.replace(f.name, path)
        finally:
            Path(f.name).unlink(missing_ok=True)


def read_secret(path):
    if path.is_symlink() or (path.stat().st_mode & 0o077):
        raise ValueError(f"Use a private file. Run chmod 600 {path}")
    return path.read_text(encoding="utf-8")


def token_path(slug):
    return folder(slug) / "tunnel.token"


def tunnel_token(slug):
    path = token_path(slug)
    if not path.exists():
        return ""
    return check_token(read_secret(path).strip())


def check_token(token):
    if not re.fullmatch(r"[A-Za-z0-9_/+=.-]{32,8192}", token):
        raise ValueError("Expected a single Cloudflare tunnel token")
    return token


def validate(slug, env):
    if set(env) != set(FIELDS) or env["DUCK_ID"] != slug:
        raise ValueError(f"Check keys in {slug}/.env against .env.example and keep DUCK_ID equal to {slug}")
    if not all(value.isprintable() and value == value.strip() for value in env.values()):
        raise ValueError("Remove whitespace at line ends, line breaks and control characters from settings")
    cfg = Config.env(env)
    if not cfg.secure or not DOMAIN.fullmatch(cfg.authority) or len(cfg.authority) > 253:
        raise ValueError("A deployment needs a valid public HTTPS hostname with no port")
    port = env["DUCK_PORT"]
    if (
        not port.isdecimal()
        or not port.isascii()
        or len(port) > 5
        or not 1024 <= int(port) <= 65535
        or str(int(port)) != port
    ):
        raise ValueError("DUCK_PORT must be an integer from 1024 to 65535")
    if env["DUCK_ALLOW_MOTION"] not in ("0", "1"):
        raise ValueError("Use DUCK_ALLOW_MOTION=0 or 1")
    if env["DUCK_BLUETOOTH"] not in ("0", "1"):
        raise ValueError("Use DUCK_BLUETOOTH=0 or 1")
    if env["TZ"] and env["TZ"] not in available_timezones():
        raise ValueError("TZ must be a time zone such as Europe/Berlin, or empty for UTC")
    if cfg.mode == "sim" and (cfg.allow_motion or cfg.setup or cfg.host or cfg.robot_id):
        raise ValueError("Keep device credentials and motion off in a simulation deployment")
    return cfg


def read(slug):
    path = folder(slug) / ".env"
    if not path.is_file():
        raise ValueError(f"Run python3 scripts/duck.py init {slug} first")
    entries = {}
    for line in read_secret(path).splitlines():
        if line.startswith("#") or not line:
            continue
        key, separator, value = line.partition("=")
        if not separator or key not in FIELDS or key in entries:
            raise ValueError(f"Check {slug}/.env for unknown or repeated settings")
        entries[key] = value
    entries = {**LATER, **entries}
    validate(slug, entries)
    return entries


def profiles():
    return {p.parent.name: read(p.parent.name) for p in sorted(BASE.glob("*/.env"))}


def unique(env, others, token=None):
    slug = env["DUCK_ID"]
    token = tunnel_token(slug) if token is None else token
    for name, other in others.items():
        if name == slug:
            continue
        for key in ("DUCK_PORT", "DUCK_ORIGIN", "DUCK_OWNER_TOKEN", "DUCK_ROBOT_ID", "DUCK_HOST"):
            if env[key] and env[key].casefold() == other[key].casefold():
                raise ValueError(f"{key} is already assigned to {name}")
        if env["DUCK_SETUP_CODE"] and (
            env["DUCK_SETUP_CODE"].split(":")[-1].lower() == other["DUCK_SETUP_CODE"].split(":")[-1].lower()
        ):
            raise ValueError(f"The setup secret is already assigned to {name}")
        if token and tunnel_token(name) == token:
            raise ValueError(f"The tunnel is already assigned to {name}")


def save(env):
    slug = env["DUCK_ID"]
    validate(slug, env)
    unique(env, profiles())
    private_file(folder(slug) / ".env", "".join(f"{k}={env[k]}\n" for k in FIELDS))


def init(slug, *, name=None, port=None, domain="example.com", color="cream", vision="yolox"):
    directory = folder(slug)
    if directory.exists():
        raise ValueError(f"{slug} already exists. Existing credentials were preserved.")
    existing = profiles()
    used = {int(v["DUCK_PORT"]) for v in existing.values()}
    if port is None:
        port = next(i for i in range(8098, 65536) if i not in used)
    env = dict.fromkeys(FIELDS, "")
    env.update(
        DUCK_ID=slug,
        DUCK_NAME=name or slug.capitalize(),
        DUCK_PORT=str(port),
        DUCK_ORIGIN=f"https://{slug}.{domain}",
        DUCK_MODE="sim",
        DUCK_COLOR=color,
        DUCK_ALLOW_MOTION="0",
        DUCK_BLUETOOTH="0",
        DUCK_VISION=vision,
        DUCK_OWNER_TOKEN=secrets.token_urlsafe(40),
        AWS_REGION="us-east-1",
    )
    validate(slug, env)
    unique(env, existing)
    BASE.mkdir(mode=0o700, exist_ok=True)
    directory.mkdir(mode=0o700)
    save(env)
    return env


def attach(env, host, robot_id, setup_code):
    setup_code = setup_code.strip()
    if ":md1:" in setup_code:
        setup_code = setup_code[setup_code.index("md1:") :]
    attached = {
        **env,
        "DUCK_HOST": host,
        "DUCK_ROBOT_ID": robot_id,
        "DUCK_SETUP_CODE": setup_code,
        "DUCK_MODE": "robot",
        "DUCK_ALLOW_MOTION": "0",
    }
    save(attached)
    return attached


def motion(env, robot_id, enabled):
    if env["DUCK_MODE"] != "robot" or robot_id != env["DUCK_ROBOT_ID"]:
        raise ValueError("Specify the factory ID of this instance's attached duck")
    updated = {**env, "DUCK_ALLOW_MOTION": "1" if enabled else "0"}
    save(updated)
    return updated


def vision(env, choice):
    updated = {**env, "DUCK_VISION": choice}
    save(updated)
    return updated


def set_token(env, token):
    unique(env, profiles(), check_token(token))
    private_file(token_path(env["DUCK_ID"]), token + "\n")
