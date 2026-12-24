import os
import re
from dataclasses import dataclass, field
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent.parent
SLUG = re.compile(r"[a-z][a-z0-9-]{0,30}[a-z0-9]|[a-z]")
COLORS = ("cream", "sky", "lavender", "graphite")
# What puts names on the things in the camera picture: YOLOX runs everywhere, Locate Anything needs an NVIDIA GPU.
VISION = ("yolox", "locate-anything")
LOCAL = {"127.0.0.1", "localhost"}


@dataclass(frozen=True)
class Config:
    slug: str
    name: str
    origin: str
    folder: Path
    color: str = "cream"
    mode: str = "sim"
    host: str = ""
    robot_id: str = ""
    setup: str = field(default="", repr=False)
    owner: str = field(default="", repr=False)
    model: str = ""
    region: str = "us-east-1"
    preview: bool = False
    allow_motion: bool = False
    receiver: str = field(default="", repr=False)
    bluetooth: bool = False
    vision: str = "yolox"

    def __post_init__(self):
        if not SLUG.fullmatch(self.slug) or not 1 <= len(self.name) <= 32 or not self.name.isprintable():
            raise ValueError("Use a short lowercase DUCK_ID and a printable DUCK_NAME of 1–32 characters")
        if self.color not in COLORS or self.mode not in ("sim", "robot"):
            raise ValueError("Invalid DUCK_COLOR or DUCK_MODE")
        if self.vision not in VISION:
            raise ValueError(f"DUCK_VISION is {' or '.join(VISION)}")
        if self.receiver:
            dest = urlsplit(self.receiver)
            if (
                dest.scheme != "wss"
                or not dest.hostname
                or dest.username is not None
                or dest.query
                or dest.fragment
                or not re.fullmatch(r"[a-zA-Z0-9.-]+(:[0-9]+)?", dest.netloc)
                or not self.receiver.isprintable()
                or dest.port == 0
                or len(self.receiver) > 512
            ):
                raise ValueError("Use a trusted wss:// receiver without credentials, query or fragment")
        url = urlsplit(self.origin)
        if (
            not url.hostname
            or url.username is not None
            or url.password is not None
            or url.hostname.endswith(".")
            or url.scheme not in {"http", "https"}
            or self.origin != f"{url.scheme}://{url.netloc}"
            or url.netloc != url.netloc.lower()
            or not re.fullmatch(r"[a-z0-9.-]+(:[0-9]+)?", url.netloc)
            or (url.scheme == "http" and url.hostname not in LOCAL)
        ):
            raise ValueError("DUCK_ORIGIN must be an exact HTTPS origin, or a loopback development origin")
        if url.port in (0, 80, 443):
            raise ValueError("Omit default ports from DUCK_ORIGIN")
        if self.preview and (url.hostname not in LOCAL or self.mode != "sim" or self.model):
            raise ValueError("Preview requires loopback, simulation and the offline agent")
        if not self.preview and (
            not 32 <= len(self.owner) <= 512
            or not self.owner.isascii()
            or not self.owner.isprintable()
            or " " in self.owner
        ):
            raise ValueError("Configure a random DUCK_OWNER_TOKEN of at least 32 characters")
        if self.mode == "robot":
            if not self.host and not self.bluetooth:
                raise ValueError("Set DUCK_HOST or enable Bluetooth for setup")
            if self.host and (
                not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9.-]{0,252}", self.host) or ".." in self.host
            ):
                raise ValueError("Set DUCK_HOST to the robot's LAN hostname or IPv4 address")
            match = re.fullmatch(r"md1:([A-Za-z0-9_-]{1,128}):[a-fA-F0-9]{64}", self.setup)
            if not match or match[1] != self.robot_id:
                raise ValueError("DUCK_SETUP_CODE must match the factory DUCK_ROBOT_ID")

    @property
    def secure(self):
        return self.origin.startswith("https://")

    @property
    def authority(self):
        return urlsplit(self.origin).netloc

    @property
    def rp(self):
        return urlsplit(self.origin).hostname

    @classmethod
    def env(cls, values=None):
        get = (os.environ if values is None else values).get
        slug = get("DUCK_ID", "duck")
        return cls(
            slug=slug,
            name=get("DUCK_NAME", "Duck").strip(),
            origin=get("DUCK_ORIGIN", "http://127.0.0.1:8098"),
            folder=Path(get("DUCK_DATA", str(ROOT / ".data"))) / slug,
            color=get("DUCK_COLOR", "cream"),
            mode=get("DUCK_MODE", "sim"),
            host=get("DUCK_HOST", ""),
            robot_id=get("DUCK_ROBOT_ID", ""),
            setup=get("DUCK_SETUP_CODE", ""),
            owner=get("DUCK_OWNER_TOKEN", ""),
            model=get("STRANDS_MODEL_ID", "").strip(),
            region=get("AWS_REGION", "us-east-1"),
            preview=get("DUCK_PREVIEW") == "1",
            allow_motion=get("DUCK_ALLOW_MOTION") == "1",
            receiver=get("DUCK_FRAME_RECEIVER", ""),
            bluetooth=get("DUCK_BLUETOOTH") == "1",
            vision=get("DUCK_VISION", "yolox"),
        )
