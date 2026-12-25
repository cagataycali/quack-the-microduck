import hashlib
import json
import re
import secrets
import time
from dataclasses import asdict, dataclass, field
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

from .protocol import Refused

MAX_GUESTS = 20
OPEN_WITHIN = 24 * 3600
HOURS = (1, 24, 168, 720)


def routes(*texts):
    """Routes as patterns. `{duck}` stands for one duck of the invitation and a `*` at the end for all below."""
    found = []
    for text in texts:
        method, path = text.split()
        pattern = re.escape(path).replace(r"\{duck\}", "(?P<duck>[^/]+)").replace(r"\*", ".+")
        found.append((method, re.compile(pattern)))
    return found


# What every friend can reach.
OPEN = routes(
    "GET /api/config",
    "GET /api/camera/snapshot",
    "PUT /api/look/{duck}",
    "GET /api/sounds/*",
    "GET /api/emotions/*",
    "GET /api/moves/previews",
    "POST /api/control/stop",
    "POST /api/auth/logout",
)
# What the owner can switch on for a friend, each with the routes that come with it. Driving is `control`. Together
# they are the whole dashboard, except what lets somebody in: passkeys, phones, AI apps, people on Telegram, the audio
# bridge's key and invitations. A visit would not end with those.
FEATURES = {
    # The owner's own conversation, with the same agent. A picture's name in it is a random secret, see Frames.
    "talk": routes(
        "GET /api/chat/history", "POST /api/chat/stream", "DELETE /api/chips", "GET /api/chat/images/*"
    ),
    # Calls from the friend's page go through `/ws/voice`, those through the duck begin here.
    "voice": routes("POST /api/agents/device/{duck}/start", "POST /api/agents/device/{duck}/stop"),
    "teach": routes(
        "GET /api/moves",
        "GET /api/moves/gallery",
        "POST /api/moves/rehearse",
        "POST /api/moves",
        "DELETE /api/moves/{duck}/*",
    ),
    # The map and the depth picture, through `/ws`.
    "map": [],
    # What stays behind afterwards, see LASTING in control.py.
    "photos": routes("PUT /api/idle/{duck}"),
    "care": routes("* /api/firmware/{duck}", "* /api/firmware/{duck}/*"),
    "runs": routes("* /api/runs", "* /api/runs/*", "* /api/recordings", "* /api/recordings/*"),
    # Live interaction goes through `/ws/thinker`.
    "agents": routes(
        "GET /api/agents",
        "PUT /api/agents/voice",
        "PUT /api/agents/thinker/{duck}",
        "PUT /api/agents/thinker/{duck}/on",
        "GET /api/agents/thinker/{duck}/turns",
        "POST /api/agents/thinker/{duck}/now",
        "* /api/memory",
        "* /api/memory/past",
        "* /api/notes",
        "* /api/notes/*",
    ),
    "settings": routes(
        "PUT /api/config",
        "POST /api/models",
        "POST /api/models/options",
        "GET /api/ducks",
        "POST /api/ducks",
        "PUT /api/ducks/{duck}",
        "DELETE /api/ducks/{duck}",
        "POST /api/arena",
    ),
    # Everything that was said and done, so also what people wrote to the duck on Telegram.
    "log": routes("GET /api/log"),
}
# Where the log says that a friend changed something. Care and the ducks say it themselves.
CHANGES = {"runs": "Runs", "agents": "Agents", "settings": "Settings"}


class Rights(BaseModel):
    """What a friend may do. The owner can change it while they are here."""

    model_config = ConfigDict(extra="forbid", strict=True)
    control: bool = True
    supervised: bool = True
    features: list[Literal[*FEATURES]] = Field([], max_length=20)


class Invitation(Rights):
    name: str = Field(min_length=1, max_length=40)
    ducks: list[str] = Field(min_length=1, max_length=8)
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
    features: list = field(default_factory=list)

    @property
    def joined(self):
        return bool(self.session)

    def may(self, feature):
        return feature in self.features

    def about(self):
        return {
            "name": self.name,
            "control": self.control,
            "features": self.features,
            "expires": self.expires,
        }


def digest(secret):
    return hashlib.sha256(secret.encode()).hexdigest()


def wanted(form):
    """Its features, each once. A call is part of the conversation, so it needs that one."""
    return [f for f in FEATURES if f in form.features and (f != "voice" or "talk" in form.features)]


def feature_of(method, path, guest):
    """What this friend reaches a route with: a feature, "" when everybody may, or None when they may not."""
    for feature, patterns in (("", OPEN), *((f, FEATURES[f]) for f in guest.features)):
        for verb, pattern in patterns:
            if verb in (method, "*") and (found := pattern.fullmatch(path)):
                duck = found.groupdict().get("duck")
                if duck is None or duck in guest.ducks:
                    return feature
    return None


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
                    "features": [f for f in row["features"].split() if f in FEATURES],
                }
            )

    def save(self, guest):
        row = {
            **asdict(guest),
            "ducks": json.dumps(guest.ducks),
            "control": int(guest.control),
            "supervised": int(guest.supervised),
            "features": " ".join(guest.features),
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
            wanted(form),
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

    def lend(self, guest, duck):
        """A duck that they added themselves is theirs to use too."""
        guest.ducks.append(duck)
        self.save(guest)

    def change(self, key, form):
        """Give a friend other rights. They keep their link and their place."""
        guest = next((g for g in self.current() if g.id == key), None)
        if guest is None:
            raise Refused("That friend is gone")
        guest.control, guest.supervised, guest.features = form.control, form.supervised, wanted(form)
        self.save(guest)
        self.store.add("owner", "access", f"Changed what {guest.name} may do")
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
                "features": g.features,
                "hours": g.hours,
                "joined": g.joined,
                "expires": g.expires,
                "seen": g.seen,
                "online": g.id in online,
            }
            for g in self.current()
        ]
