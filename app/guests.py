import hashlib
import json
import secrets
import time
from dataclasses import asdict, dataclass

from pydantic import BaseModel, ConfigDict, Field

from .protocol import Refused

MAX_GUESTS = 20
OPEN_WITHIN = 24 * 3600
HOURS = (1, 24, 168, 720)


GUEST_PATHS = {
    ("GET", "/api/config"),
    ("GET", "/api/camera/snapshot"),
    ("POST", "/api/control/stop"),
    ("POST", "/api/auth/logout"),
}
GUEST_FOLDERS = ("/api/sounds/", "/api/emotions/")


class Invitation(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    name: str = Field(min_length=1, max_length=40)
    ducks: list[str] = Field(min_length=1, max_length=8)
    control: bool = True
    supervised: bool = True
    hours: int = 24


@dataclass(eq=False)
class Guest:
    id: int
    name: str
    ducks: list
    control: bool
    supervised: bool
    hours: int
    code: str
    session: str
    created: float
    expires: float
    seen: float

    @property
    def joined(self):
        return bool(self.session)


def digest(secret):
    return hashlib.sha256(secret.encode()).hexdigest()


def allowed(method, path):
    return (method, path) in GUEST_PATHS or method == "GET" and path.startswith(GUEST_FOLDERS)


class Guests:
    def __init__(self, cfg, store):
        self.cfg, self.store = cfg, store
        self.people = {}
        for row in store.guests():
            self.people[row["id"]] = Guest(
                **{
                    **row,
                    "ducks": json.loads(row["ducks"]),
                    "control": bool(row["control"]),
                    "supervised": bool(row["supervised"]),
                }
            )

    def save(self, guest):
        row = {
            **asdict(guest),
            "ducks": json.dumps(guest.ducks),
            "control": int(guest.control),
            "supervised": int(guest.supervised),
            "id": guest.id or None,
        }
        guest.id = self.store.save_guest(row)

    def current(self):
        now = time.time()
        for key in [k for k, g in self.people.items() if g.expires <= now]:
            self.store.remove_guest(key)
            del self.people[key]
        return list(self.people.values())

    def invite(self, form, known):
        name = " ".join(form.name.split())
        if self.cfg.preview:
            raise Refused("Friends can join a deployed dashboard, not the local preview")
        if (
            not name
            or not name.isprintable()
            or form.hours not in HOURS
            or not set(form.ducks) <= set(known)
        ):
            raise Refused("Check the name and the ducks")
        if len(self.current()) >= MAX_GUESTS:
            raise Refused("Remove someone first")
        code, now = secrets.token_urlsafe(24), time.time()
        guest = Guest(
            0,
            name,
            [d for d in known if d in form.ducks],
            form.control,
            form.supervised,
            form.hours,
            digest(code),
            "",
            now,
            now + OPEN_WITHIN,
            0,
        )
        self.save(guest)
        self.people[guest.id] = guest
        self.store.add("owner", "access", f"Invited {name}")
        return f"{self.cfg.origin}/#invite={code}"

    def find(self, part, secret):
        wanted = digest(secret)
        return next(
            (
                g
                for g in self.current()
                if (held := getattr(g, part)) and secrets.compare_digest(held, wanted)
            ),
            None,
        )

    def redeem(self, code):
        guest = self.find("code", code)
        if guest is None:
            return None, ""
        token = secrets.token_urlsafe(32)
        guest.code, guest.session = "", digest(token)
        guest.seen = time.time()
        guest.expires = guest.seen + guest.hours * 3600
        self.save(guest)
        self.store.add(guest.name, "access", "Opened the invitation")
        return guest, token

    def remove(self, key, left=""):
        guest = self.people.pop(key, None)
        if guest is None:
            return None
        self.store.remove_guest(key)
        self.store.add(guest.name if left else "owner", "access", left or f"Ended access for {guest.name}")
        return guest

    def forget_duck(self, key):
        for guest in self.current():
            if key in guest.ducks:
                guest.ducks.remove(key)
                self.save(guest)

    def seen(self, guest):
        guest.seen = time.time()
        self.save(guest)

    def listing(self, online):
        return [
            {
                "id": g.id,
                "name": g.name,
                "ducks": g.ducks,
                "control": g.control,
                "supervised": g.supervised,
                "hours": g.hours,
                "joined": g.joined,
                "expires": g.expires,
                "seen": g.seen,
                "online": g.id in online,
            }
            for g in self.current()
        ]
