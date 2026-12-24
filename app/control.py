import asyncio
import contextlib
import json
import logging
import math
import secrets
import time
from collections import deque
from dataclasses import dataclass, field, replace
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

from . import beak, facing, lidar, navigate, sightings, steps
from .config import Config
from .protocol import (
    API_VERSION,
    GAMES,
    LEVEL,
    LIGHTS,
    NEUTRAL,
    ROBOT_ONLY,
    SOUNDS,
    TRACKS,
    ZERO,
    Device,
    Refused,
    vector,
)
from .store import Store

log = logging.getLogger(__name__)

# After somebody used the beak, it is left alone for so many seconds before it goes along with the duck's voice. By then
# it is known whether it holds something.
LET_GO = 1.5
SMALL = ("head", "aim", "pose", "mouth", "express", "sound", "light", "volume")

ALONGSIDE = ("head", "aim", "mouth", "sound", "light", "volume")
PLAYFUL = ("sound", "light", "volume", "play", "drive")
LASTING = {"photo": "Only the owner takes photos", "volume": "Only the owner changes the volume"}
# Agents that work without a dashboard.
REMOTE = ("telegram", "thinker", "mcp", "tag")
# What takes the duck's whole body, so only one of them goes on at a time. A person's press ends the one before.
BODY = ("combo", "move", "seat", "express", "photo", "play", "pose")
PACE = {
    "head": 0.05,
    "pose": 0.05,
    "mouth": 0.05,
    "light": 0.05,
    "volume": 0.05,
    "aim": 0.15,
    "drive": 0.048,
    "wheee": 0.1,
}
SETTLE = 1.5
PHOTO = 8
# How long telemetry may stall before a combination and a game end too. Driving stops at once.
STALL_GRACE = 5.0
# A drive button counts as let go when nothing came from it for this long. Pages say so themselves, with "release".
LET_GO = 1.5
# Somebody who drives by tapping lets go many times. What waits in line begins only after a pause of this length.
TAPPING = 1.0
# How long a press may take until whoever pressed is told that it comes next, and how long anything waits in line.
SOON = 1.2
PATIENCE = 120
OFF = "Motion is switched off. The owner can switch it on under Drive."
STOPPED = "Somebody pressed Stop."
FIRST = "A person asked for something else, which comes first."
# A real duck glances around by itself once nobody has steered its head for two seconds. That is `[idle]` in its
# robotd.toml, which counts only when the robot starts. Telling it every HOLD seconds where its head is keeps it still.
# A look that was asked for needs SETTLED seconds to arrive, and the glancing 1.5 to fade out.
HOLD, SETTLED, ASTRAY = 0.8, 1.2, 4.0
# The watchdog looks every 0.04 seconds. When it comes this late, the app itself stood still.
LATE = 0.3


class Command(BaseModel):
    model_config = ConfigDict(extra="forbid", allow_inf_nan=False, strict=True)
    action: Literal[
        "arm",
        "stop",
        "drive",
        "release",
        "head",
        "aim",
        "pose",
        "mouth",
        "express",
        "sound",
        "light",
        "volume",
        "photo",
        "play",
        "seat",
        "move",
        "combo",
    ]
    epoch: int = -1
    stamp: float = 0
    x: float = Field(default=0, ge=-1, le=1)
    y: float = Field(default=0, ge=-1, le=1)
    turn: float = Field(default=0, ge=-1, le=1)
    alpha: float | None = Field(default=None, ge=0, le=1)
    command: list[float] | None = Field(default=None, min_length=3, max_length=3)
    camera: bool = False
    speed: float = Field(default=0.2, ge=0.03, le=steps.TOP_SPEED)
    # Degrees, and millimetres for height. A head command goes as far as the joints do; see steps.REACH and
    # steps.POSE.
    yaw: float = 0
    pitch: float = 0
    roll: float = 0
    neck: float = 0
    height: float = 0
    level: float = Field(default=1, ge=0, le=1)
    # A beak motion instead of one opening: [seconds from its start, opening] for each point.
    points: list[list[float]] = []
    on: bool = False
    alone: bool = False
    keep: bool = False
    aspect: float = Field(default=1.33, ge=0.2, le=5)
    name: str = Field(default="", max_length=40)
    steps: list[str] = []


@dataclass(eq=False)
class Peer:
    identity: str
    id: str = field(default_factory=lambda: secrets.token_urlsafe(16))
    guest: object = None
    selected: list = field(default_factory=list)
    views: list = field(default_factory=list)
    last_write: dict = field(default_factory=dict)

    @property
    def name(self):
        return self.guest.name if self.guest else "Another tab"

    @property
    def who(self):
        return self.guest or self.identity


@dataclass(eq=False)
class Press:
    """A drive button that somebody holds, from its first packet until they let go. `over` says why it counts no more."""

    at: float = 0.0
    over: str = ""
    told: bool = False


@dataclass(eq=False)
class Turn:
    """A place in line for the duck's body."""

    label: str
    peer: Peer
    # Whether the duck's own Thinker wants it, which gives way to everyone.
    own: bool = False
    over: str = ""
    # Whether it is this one's turn now, and whether nobody waits for its answer any more.
    going: bool = False
    told: bool = False


@dataclass(eq=False)
class Show:
    peer: Peer
    steps: list
    epoch: int
    at: int = 0
    task: asyncio.Task | None = None
    # Whether the duck's own Thinker began it. A person's request then takes over, for the reason in `over`.
    own: bool = False
    over: str = ""
    # The call of an AI app that waits for it. See mcp_server.py.
    app: object = None
    # What steps had to say about how they went, such as where a trip ended.
    said: list = field(default_factory=list)
    # A trip walks in many short legs. The log says once that it walks.
    walked: bool = False
    # Follows the tip of the beak while a learned move plays.
    dip: object = None


# Steps that walk on the duck's own map: see navigate.py.
TRIPS = ("go", "explore", "survey")


def seats(name):
    return any(k.get("skill") for k in TRACKS.get(name, ()))


def newer(by, to=None):
    """Why something ends: `by` began something else. Said to `to`, or in the log."""
    if by.guest and by is not to:
        return f"{by.guest.name} took over."
    return (
        "The owner took over."
        if to is not None and to.guest and by is not to
        else "Something newer came first."
    )


def switch(game, on, alone=False):
    if game == "ball":
        return {"active": on, "autonomous": on and alone}
    if game == "follow" and on:
        return {"active": True, "target": "person", "walk": True}
    return {"active": on}


def rounded(values):
    return [None if v is None else round(v, 4) for v in values] if isinstance(values, list) else values


class Controller:
    def __init__(self, cfg: Config, device: Device, store: Store):
        self.cfg, self.device, self.store = cfg, device, store
        self.device.unverified.update(json.loads(store.get(f"tuned:{cfg.slug}", "[]")))
        self.sim = cfg.mode == "sim"
        # The one switch for everybody. A real duck starts with it off, until a person switched motion on once. Older
        # versions kept that choice under another name.
        before = "on" if self.sim else store.get(f"keep_controls:{cfg.slug}", "off")
        self.off = store.get(f"motion:{cfg.slug}", before) != "on"
        self.peers = {}
        # Who drives by hand or walks in a combination at this moment, every button that is held, and what waits.
        self.driver = None
        self.presses = {}
        self.line = []
        self.jobs = set()
        self.let_go = -math.inf
        self.driving_by_camera = False
        self.deadline = 0
        # Whether the duck was fine when the watchdog last looked. Only a change is worth a line in the log.
        self.fit = False
        self.stalled_since = 0.0
        # Leg readings while driving a real duck, to nudge a walking policy that keeps standing.
        self.legs, self.swung_at, self.moved_at, self.moving_since = None, 0.0, 0.0, 0.0
        self.kick_until, self.kick_soft = 0.0, False
        # When the watchdog last looked, and whether it came late, see stood_still.
        self.looked, self.late = math.inf, False
        # robotd keeps the last head command, including a clamped camera tap, and shows it again as soon as
        # the duck moves. Unknown after a restart, so the first walk re-centres it.
        self.head_held = not self.sim
        # Whether a real duck may glance around by itself. Else `gaze` is where its head stays, and None while a look that
        # somebody asked for is on its way.
        self.lively = store.get(f"idle:{cfg.slug}", "on") == "on"
        self.gaze, self.hold_at, self.sure_until, self.astray = list(NEUTRAL.values()), 0.0, 0.0, None
        # How often somebody pressed Stop. What was asked for before the last one moves nothing any more.
        self.epoch = 0
        self.stopping = self.busy = False
        self.loading = False
        self.revision = device.revision
        # Whether this duck answered since it last went away. Trying to reach it is not news, coming and going is.
        self.answered = self.sim
        self.effect = None
        self.effect_until = 0.0
        self.read_until = 0.0
        self.film = deque(maxlen=20)
        self.recording = None
        self.capture = None
        self.finder = None
        self.show = None
        self.cue = ("", 0, "")
        # Edges of the map explored already, so exploring moves on to new ones, and the trip under way.
        self.explored = []
        self.journey = None
        self.games = {}
        self.ended = {}
        # The game that the duck's own Thinker began last, and who began the last game of all.
        self.begun, self.player = "", None
        self.ending = set(store.get(f"games:{cfg.slug}").split()) & GAMES.keys()
        self.winding = None
        self.stance = {"height": 0.0, "roll": 0.0, "pitch": 0.0, "open": 0.0}
        self.leaning = False
        # The beak motion under way, and whether the shut beak holds something.
        self.beak, self.grip = None, beak.Grip()
        # When somebody last used the beak for something, and how far the duck's voice has it open.
        self.beak_used, self.talking = -LET_GO, 0.0
        self.ride = -math.inf
        self.lamp = {"color": "white", "level": 1.0}
        # The last NFC tag somebody held to it, see scans.py.
        self.scanned = None
        self.attended = lambda: True
        # When Stop was last pressed, by whom. An AI app's key stands for itself, "" for everyone else.
        self.stops = {}

    def note(self, actor, kind, text, channel="chat"):
        self.store.add(actor, kind, text, channel, self.cfg.name)

    def frames(self, seconds=0):
        current = self.device.snapshot()
        if current is None:
            return []
        oldest = time.monotonic() - seconds
        past = (
            [frame for ts, frame in self.film if ts >= oldest and frame is not current] if seconds else []
        )
        step = max(1, math.ceil(len(past) / 4))
        return [*past[::step], current]

    def remember_frame(self):
        if self.store.get("agent_camera", "off") != "on":
            self.film.clear()
        elif frame := self.device.snapshot():
            self.film.append((time.monotonic(), frame))

    def request_link(self):
        if not self.sim:
            self.read_until = time.monotonic() + 12
            self.device.wanted.set()

    def join(self, peer):
        if not isinstance(peer, Peer):
            peer = Peer(peer)
        self.peers[peer.id] = peer
        if not self.sim:
            self.device.wanted.set()
        return peer

    def leave(self, peer):
        """Somebody closes the page. What they hold, asked for or walk ends. A game or a pose stays while anybody is
        here."""
        self.peers.pop(peer.id, None)
        self.presses.pop(peer, None)
        gone = "Whoever asked for it left."
        for turn in self.line:
            if turn.peer is peer:
                turn.over = turn.over or gone
        if self.show and self.show.peer is peer:
            self.show.over = self.show.over or gone
        if self.driver is peer:
            self.release(peer)
        if not self.peers:
            self.leaning = self.leaning or any(self.stance.values())
            self.at_ease()
            if not self.roaming:
                self.ending |= self.games.keys()
                self.games = {}
        self.rest_link()

    def rest_link(self):
        if self.sim:
            return
        if self.ending or self.leaning:
            self.device.wanted.set()
        elif not self.peers and not self.roaming and time.monotonic() >= self.read_until:
            self.device.wanted.clear()

    @property
    def house(self):
        """The duck itself, for its agents. They need no dashboard to be open."""
        return Peer("house")

    @property
    def roaming(self):
        """The game that the duck's own Thinker began, while it runs."""
        return self.begun if self.begun in self.games else ""

    def end_roaming(self):
        """End that game without waiting for the robot, which goes on reporting it for a moment."""
        if self.roaming:
            self.ended |= dict.fromkeys(GAMES, time.monotonic() + 2 * SETTLE)
            self.ending.add(self.begun)
            self.games.pop(self.begun)
            self.keep_games()

    def performing(self):
        return (
            self.effect == "photo" or self.effect in self.device.moves()
        ) and time.monotonic() < self.effect_until + SETTLE

    def elsewhere(self):
        for key, why in ROBOT_ONLY.items():
            if self.device.state.get(key):
                return why
        if "solo" in self.games:
            return None
        now = time.monotonic()
        foreign = [
            GAMES[g].label
            for g in self.device.games()
            if g not in self.games and now > self.ended.get(g, 0)
        ]
        return f"{foreign[0]} is running. End it first." if foreign else None

    def forbidden(self):
        if not self.device.online():
            return self.device.error if not self.device.state else "Stale robot telemetry"
        if not self.sim and not self.cfg.allow_motion:
            return "Monitoring only. Motion is off for this duck."
        return None

    def blocked(self, gentle=False):
        d = self.device
        if reason := self.forbidden():
            return reason
        if not self.sim:
            if type(d.version.get("api_version")) is not int or d.capabilities.get("accepted") is not True:
                return "Waiting for robot capabilities"
            if d.capabilities.get("unavailable"):
                return "The robot reports that its policy is unavailable"
            if time.monotonic() - d.last_health > 4 or d.health.get("healthy") is not True:
                return d.health.get("reason") or "Waiting for a healthy robot"
            safety, performing = d.state["safety"], self.performing()
            for flag, reason, known in (
                ("fallen", "Fallen", "It has fallen over"),
                ("picked_up", "Picked up", "Picked up"),
                ("limp", "Limp", "Limp"),
            ):
                if (
                    safety.get(flag) is not False
                    and not (flag == "fallen" and performing)
                    and not (gentle and self.games and flag != "limp")
                ):
                    return known if safety.get(flag) is True else f"{reason} or unknown safety state"
            if reason := self.elsewhere():
                return reason
            if d.policies.get("mode") not in ("walk", "roller"):
                return "Waiting for the robot's walking mode"
            if type(d.policies.get("sitting")) is not bool:
                return "Robot does not report posture"
            if self.loading:
                return None
            if d.policies.get("enabled") is not True:
                return "The duck has not started. Start it on its Care page."
            if d.policies.get("homed") is not True:
                return "The duck has not started. Press Start."
            if (
                not self.games
                and d.state["policy"] not in ("stand", "walk", "sit", "rise")
                # The robot calls the wind-down at the end of a move "<move>:unwind".
                and not (performing and d.state["policy"].removesuffix(":unwind") == self.effect)
            ):
                return "Wait for a standing, walking or seated policy"
        return None

    def standing(self):
        return self.device.policies.get("sitting") is False and (
            self.sim or self.device.state.get("policy") in ("stand", "walk")
        )

    def stalled(self):
        d = self.device
        return not d.online() or time.monotonic() - d.last_health > 4

    def switch(self, on):
        """Motion on or off, for everybody and until somebody changes it."""
        if self.off is on:
            self.off = not on
            self.store.put(f"motion:{self.cfg.slug}", "on" if on else "off")

    def occupied(self, peer=None):
        """Whether the duck's body is at something. A walk of `peer` itself does not count."""
        now = time.monotonic()
        return bool(
            self.show
            or self.driver
            and self.driver is not peer
            or self.busy
            or self.stopping
            or self.effect_until > now
            or (self.sim or now < self.effect_until + SETTLE)
            and not self.device.idle()
        )

    def give_way(self, by):
        """End what goes on and everything in line, for something newer that `by` wants. A move that a real duck
        plays goes on to its end, because nothing can cut it short there."""
        for turn in self.line:
            turn.over = turn.over or (FIRST if turn.own else newer(by, turn.peer))
        for peer, press in self.presses.items():
            press.over = press.over or newer(by, peer)
        if self.show:
            self.show.over = self.show.over or (FIRST if self.show.own else newer(by, self.show.peer))
        self.release(self.driver)

    def steer(self, peer):
        """A packet from somebody who holds a drive button. The newest press has the duck, whoever makes it. Returns
        what to answer while the duck is not ready to walk for them, or "" when it is."""
        now = time.monotonic()
        press = self.presses.get(peer)
        broke_off = press and now - press.at > LET_GO
        if press is None or broke_off and press.told:
            self.end_roaming()
            self.give_way(peer)
            press = self.presses[peer] = Press()
        elif broke_off:
            # Nobody let go, so this is no new press: the connection hung, and meanwhile somebody else may have the duck.
            press.over = press.over or "The connection was gone for a moment. Let go and press again."
        press.at = now
        if press.over:
            press.told = True
            raise Refused(press.over)
        return "Waiting" if self.occupied(peer) else ""

    async def clear_way(self, turn, pause=0.0):
        """Wait in line until the duck's body is free for this turn."""
        since = time.monotonic()
        while True:
            now = time.monotonic()
            if turn.over:
                raise Refused(turn.over)
            if self.line[0] is turn:
                if not self.occupied() and now - self.let_go >= pause:
                    turn.going = True
                    return
                under_way = self.show or self.driver or self.busy or self.stopping
                if not under_way and (problem := self.blocked()):
                    raise Refused(problem)
            if now - since > PATIENCE:
                raise Refused(f"{self.cfg.name} was busy for two minutes. Ask again.")
            await asyncio.sleep(0.04)

    @contextlib.asynccontextmanager
    async def turn(self, peer, label, *, now=False, own=False):
        """An agent's turn with the duck's body: after what goes on, or instead of it. The duck's own Thinker never
        takes it from a person, and gives it to everyone who asks."""
        if own:
            if self.driver or self.show and not self.show.own or any(not turn.own for turn in self.line):
                raise Refused(f"{self.cfg.name} is doing what somebody asked for. Let it finish.")
        else:
            if self.show and self.show.own:
                self.show.over = self.show.over or FIRST
            for turn in self.line:
                if turn.own:
                    turn.over = turn.over or FIRST
        if now:
            self.give_way(peer)
        turn = Turn(label, peer, own)
        self.line.append(turn)
        try:
            await self.clear_way(turn, 0.0 if now or own else TAPPING)
            if now and self.games:
                await self.end_and_stand(list(self.games), "agent")
            yield
        finally:
            self.line.remove(turn)

    async def insist(self, peer, cmd, who):
        """A press on a button while the duck is at something else. It ends that and comes next. When a move has to
        play to its end first, whoever pressed is told so and need not wait."""
        self.give_way(peer)
        turn = Turn(self.title(cmd), peer)
        self.line.append(turn)
        job = asyncio.create_task(self.take_turn(turn, cmd, who))
        self.jobs.add(job)
        job.add_done_callback(self.jobs.discard)
        job.add_done_callback(lambda done: done.cancelled() or done.exception())
        done, _ = await asyncio.wait({job}, timeout=SOON)
        if done:
            return job.result()
        turn.told = True
        return f"Next · {turn.label}"

    async def take_turn(self, turn, cmd, who):
        try:
            await self.clear_way(turn)
            if self.roaming or self.in_the_way(cmd):
                await self.end_and_stand(list(self.games), who)
            cmd = cmd.model_copy(update={"stamp": time.monotonic()})
            return await self.perform(turn.peer, cmd, turn=turn)
        except Refused as exc:
            if turn.told and not turn.over:
                self.note(who, "warning", f"{turn.label}: {exc}")
            raise
        finally:
            self.line.remove(turn)

    def in_the_way(self, cmd):
        """Whether a game that runs does not go together with this."""
        return bool(
            self.games
            and cmd.action not in PLAYFUL
            and not (cmd.action == "move" and "solo" not in self.games)
        )

    def title(self, cmd):
        if cmd.action == "combo":
            return ", ".join(cmd.steps)
        if cmd.action == "move" and (move := self.device.moves().get(cmd.name)):
            return move.label
        if cmd.action == "play" and cmd.name in GAMES:
            return GAMES[cmd.name].label
        return (cmd.name or cmd.action).replace("_", " ").capitalize()

    def whose(self, peer):
        """Who else moves the duck at this moment, as `peer` should read it."""
        busy = self.driver or self.show and self.show.peer
        if not busy or busy is peer or busy.identity in ("house", *REMOTE):
            return None
        if busy.guest:
            return busy.guest.name
        return "The owner" if peer and peer.guest else "Another screen"

    def centre_head(self):
        """Walking starts with the head ahead, so a look held from before cannot pull it aside mid-walk."""
        if self.head_held and not self.sim:
            with contextlib.suppress(Refused):
                self.device.tell("robot.head", dict(NEUTRAL))
                self.head_held = False
                self.gaze = list(NEUTRAL.values())

    def look_around(self, on, actor):
        """Let a real duck glance around while it is idle, or keep its head still, until somebody changes it. It holds
        while the dashboard is connected to the duck, and also with motion off, because it only ends a movement."""
        if self.sim:
            raise Refused("Only a real duck glances around by itself")
        self.lively = on
        self.store.put(f"idle:{self.cfg.slug}", "on" if on else "off")
        self.gaze, self.hold_at, self.astray = list(NEUTRAL.values()), 0.0, None
        self.sure_until = time.monotonic() + SETTLED + HOLD
        said = "Glances around while idle" if on else "Keeps its head still while idle"
        self.note(actor, "head", said)
        return said + ("." if self.device.online() else ", from when it is back online.")

    def keep_still(self, now):
        """A duck that glances around also opens its beak now and then. So with something in it, it stays still too."""
        device, holds = self.device, self.grip.holds
        if self.lively and not holds or self.sim or now < self.hold_at:
            return
        self.hold_at = now + HOLD
        waits = holds and self.show and self.show.steps[self.show.at].kind == "wait"
        if not device.online() or not device.idle() or self.occupied() and not waits or device.games():
            # The head belongs to that now. Glancing starts two seconds after it at the earliest.
            self.sure_until = now + SETTLED + HOLD
            return
        head = device.state["head"]

        def far(there, limit):
            return any(abs(a - b) > limit for a, b in zip(head, there))

        if self.gaze is None:
            self.gaze = list(head)
        elif now > self.sure_until and far(self.gaze, 0.06):
            # Somebody else steers it, such as a gamepad. Where they leave it, it stays.
            since, before = self.astray or (now, head)
            self.astray = since, head
            if since == now or far(before, 0.02) and now - since < ASTRAY:
                return
            if not far(before, 0.02):
                self.gaze = list(head)
        self.astray = None
        with contextlib.suppress(Refused):
            device.tell("robot.head", dict(zip(NEUTRAL, self.gaze)))

    def starts_alone(self):
        """Whether another walking policy than the official one is loaded. It gets every command as it is."""
        slots = self.device.policies.get("slots") or ()
        walk = next((s for s in slots if isinstance(s, dict) and s.get("slot") == "walk"), {})
        return walk.get("origin") not in (None, "official")

    def gait(self, twist, now):
        """Add a short sideways nudge while a moving command leaves a real duck's legs still.

        The official walking policy often keeps standing when asked to walk backward, slowly or to turn on
        the spot, yet always starts stepping to its right and then follows any command. See steps.KICK_SIDE.
        """
        if self.sim or not any(twist.values()):
            return twist
        if now - self.moved_at > 0.5:
            self.moving_since, self.legs = now, None
        self.moved_at = now
        if len(joints := self.device.state.get("joints") or ()) == 15:
            legs = [joints[i] for i in steps.LEGS]
            if self.legs and max(abs(a - b) for a, b in zip(legs, self.legs)) > steps.STEP_SWING:
                self.swung_at = now
            self.legs = legs
        if twist["vy"] or self.legs is None or self.starts_alone():
            return twist
        hard = twist["vx"] < steps.KICK_BELOW
        if now < self.kick_until and self.kick_soft and not hard:
            # A stick passes through slow on its way to brisk, and a brisk walk starts by itself.
            self.kick_until = now
            return twist
        if now >= self.kick_until:
            still = min(now - self.swung_at, now - self.kick_until)
            if still < steps.STILL_SECONDS or not hard and now - self.moving_since < steps.STILL_SECONDS:
                return twist
            self.kick_until, self.kick_soft = now + steps.KICK_SECONDS, hard
        return {**twist, "vy": steps.KICK_SIDE}

    def heading(self):
        yaw = (self.device.state.get("odom") or {}).get("yaw")
        return float(yaw) if isinstance(yaw, (int, float)) and math.isfinite(yaw) else None

    def agent_moves(self):
        return self.sim or self.store.allows("agent_moves")

    def down(self):
        """A real duck lying on the floor or not started yet: what get_up is for."""
        if self.sim or not self.device.online():
            return False
        fallen = self.device.state.get("safety", {}).get("fallen") is not False
        return fallen or self.device.policies.get("homed") is not True

    async def get_up(self, actor="operator"):
        """Stand a fallen duck back up, or start one that has not started.

        robotd never refuses Start for a robot lying on the floor. It powers the joints, ramps them
        to the home pose and hands the robot to its standing policy, which gets up from there. A
        duck that has already started needs Start twice, robotd's own cure for a stand-up that
        stalled: off returns the joints home and ends a park, and on hands the robot over again.
        """
        if self.sim:
            return f"{self.cfg.name} is already up"
        if problem := self.forbidden():
            raise Refused(problem)
        if actor != "operator":
            if self.off:
                raise Refused(OFF)
            if not self.agent_moves():
                raise Refused("Agent walking and moves are off. Turn them on in Settings.")
        epoch = self.epoch
        self.device.policies = await self.device.ask("robot.policies", {})
        if not self.down():
            return f"{self.cfg.name} is already up"
        started = self.device.policies.get("homed") is True
        fallen = self.device.state.get("safety", {}).get("fallen") is not False
        self.ending |= self.games.keys()
        self.games = {}
        if started:
            await self.device.ask("robot.enable", {"on": False, "toggle": False})
            await self.device.ticked()
        if self.epoch != epoch:
            raise Refused("Somebody pressed Stop, so it stays down.")
        await self.device.ask("robot.enable", {"on": True, "toggle": False})
        return f"{self.cfg.name} is getting up" if fallen else f"{self.cfg.name} is starting"

    def about(self):
        d = self.device
        recent = d.online() and time.monotonic() - d.last_health < 4
        return {
            "id": self.cfg.slug,
            "name": self.cfg.name,
            "color": self.cfg.color,
            "mode": self.cfg.mode,
            "allow_motion": self.cfg.allow_motion,
            "version": d.version if d.online() else {},
            "client_version": API_VERSION,
            "beacon": d.own_beacon() if d.online() else None,
            "expressions": d.expressions() if recent else [],
            "moves": [
                {
                    "name": name,
                    "label": m.label,
                    "seconds": round(m.seconds, 1),
                    "about": m.about,
                    "source": m.source,
                    "trusted": m.trusted,
                    "travel": m.travel,
                    "height": m.height,
                    "tipped": m.tipped,
                }
                for name, m in d.moves().items()
            ]
            if recent
            else [],
        }

    def live(self, peer=None, detailed=True):
        d, now = self.device, time.monotonic()
        online = d.online()
        state = d.state if online else {}
        data = {key: state.get(key) for key in ("t", "policy", "loop", "move", "safety")}
        data |= {
            key: rounded(state.get(key)) for key in ("joints", "head", "sim_pose", "sim_body", "sim_room")
        }
        for measurement in ("targets", "velocities", "currents_ma") if detailed else ():
            values = state.get(measurement)
            data[measurement] = rounded(values) if vector(values, 15) else None
        recent = online and now - d.last_health < 4
        for view in peer.views if peer and detailed else ():
            if view == "updates":
                data["updates"] = {"progress": d.progress, "error": d.trouble.get(view)}
            elif online and d.watched(view):
                if view == "diagnostics":
                    data[view] = d.diagnostics()
                elif view == "pad":
                    data[view] = {**d.sensor(view), "imu": d.sensor("pad_imu")}
                elif view == "map":
                    data[view] = {
                        **d.sensor(view),
                        "places": self.store.places(self.cfg.slug),
                        "route": [[round(v, 3) for v in point] for point in self.route()],
                        "sightings": [
                            {key: r[key] for key in ("label", "x", "y", "last", "seen")}
                            for r in self.store.sightings(self.cfg.slug, after=time.time() - 1800, limit=40)
                            if r["x"] is not None
                        ],
                    }
                elif view == "depth":
                    data[view] = d.sensor(view)
                    if seen := data[view]["seen"]:
                        # Where the zones are in the camera picture, so that every screen draws them at the same place.
                        data[view]["seen"] = {**seen, "at": lidar.spots(d)}
                else:
                    data[view] = d.sensor(view)
        return {
            **data,
            "locomotion": d.locomotion() if online else None,
            "online": online,
            "away": online and d.away,
            "error": "" if online else self.blocked(),
            "health": d.health if recent else {},
            "games": d.games() if online else [],
            "play": d.play() if online else {},
            "sees": d.boxes() if online else [],
            **({"found": self.finder.packet(self)} if self.finder and not self.sim else {}),
            "nearby": d.nearby() if online else [],
            "stance": self.stance,
            # How far open the beak really is, and whether it is shut on something. Null when nobody can tell.
            "beak": {"open": beak.reading(state), "holds": self.grip.holds} if online else None,
            "scanned": self.scanned,
            "light": {"on": bool(d.switches.get("flashlight")), **self.lamp} if recent else None,
            "volume": d.loudness if recent else None,
            "glances": None if self.sim else self.lively,
            "petted": bool((state.get("hearing") or {}).get("petting")),
            "readiness": {
                key: d.policies.get(key) if recent else None for key in ("enabled", "homed", "sitting")
            },
            "seat": d.policies.get("sitting") if recent and d.capabilities.get("sitstand") else None,
            "camera": d.snapshot() is not None,
            "collecting": bool(self.capture and self.capture.key),
            "capture_error": bool(self.capture and self.capture.dataset.error),
            "recording": None if self.recording is None else int(now - self.recording),
            "cue": self.cue[1:] if peer and self.cue[0] == peer.id else None,
            "control": {
                "pause_reason": "Motion is off" if self.off else "",
                "armed": not self.off and not self.guest_limit(peer),
                "paused": self.off,
                "epoch": self.epoch,
                "stamp": now,
                # The apps show their button that lets a real duck go for "holding", and know "busy" and "holder" from
                # when one screen had the controls. Now nobody has them for themselves.
                "holding": bool(peer and not peer.guest and not self.sim and not self.off),
                "keep": not self.off,
                "busy": False,
                "holder": None,
                "guest": False,
                "by": self.whose(peer),
                "next": [turn.label for turn in self.line if not turn.going],
                "blocked": self.blocked() or self.guest_limit(peer),
                "driving": self.driver is not None,
                "effect": self.effect if self.effect_until > now else None,
                "combo": {"steps": [s.label for s in self.show.steps], "at": self.show.at}
                if self.show
                else None,
            },
        }

    def state(self, peer=None):
        return {**self.about(), **self.live(peer)}

    def release(self, peer):
        if self.driver is not peer or peer is None:
            return
        self.driver = None
        self.driving_by_camera = False
        self.deadline = 0
        if not self.show:
            self.let_go = time.monotonic()
        try:
            self.device.drive(ZERO.copy())
            if self.capture:
                self.capture.event("release", step=self.show.at if self.show else None)
            if not self.show:
                self.note(peer.guest.name if peer.guest else "operator", "drive", "Released drive")
        except Refused as exc:
            self.note("system", "warning", f"Zero velocity unconfirmed. {exc}")

    def halt(self, why, log=True):
        """End everything at once: driving, the combination, what waits in line and games."""
        for one in (*self.line, *([self.show] if self.show else [])):
            one.over = one.over or why
        for press in self.presses.values():
            press.over = "The duck was stopped. Let go and press again."
        self.release(self.driver)
        if self.capture:
            self.capture.end("disarmed" if self.device.online() else "offline")
        self.leaning = self.leaning or any(self.stance.values())
        self.at_ease()
        self.ending |= self.games.keys()
        self.games = {}
        if self.sim:
            self.effect = None
            self.effect_until = 0
        self.stalled_since = 0.0
        if log:
            self.note("system", "control", why)

    def level(self):
        """Stand upright again, as walking and every move need it. The beak is not part of that: the duck may be about to
        take hold of something, or hold it already."""
        lean = ("height", "roll", "pitch")
        if any(self.stance[key] for key in lean):
            with contextlib.suppress(Refused):
                self.device.tell("robot.pose", {**LEVEL, "active": False})
        self.stance |= dict.fromkeys(lean, 0.0)

    def at_ease(self):
        """Upright, and the beak shut."""
        self.level()
        self.end_beak()
        if self.stance["open"] or self.talking:
            with contextlib.suppress(Refused):
                self.device.tell("robot.mouth", {"open": 0})
        self.stance["open"] = self.talking = 0.0

    def end_beak(self):
        motion, self.beak = self.beak, None
        if motion:
            motion.cancel()

    async def move_beak(self, way, began):
        """The rest of a beak motion, beside everything else the duck does. Whatever ends it cancels this."""
        while (at := time.monotonic() - began) < way[-1][0]:
            await asyncio.sleep(min(beak.PACE, way[-1][0] - at))
            wide = beak.opening(way, time.monotonic() - began)
            if wide != self.stance["open"]:
                try:
                    self.device.tell("robot.mouth", {"open": round(wide, 3)})
                except Refused:
                    # Without a connection nothing arrives. If it stays away, everything ends, this too.
                    continue
                self.stance["open"], self.beak_used = wide, time.monotonic()
        self.beak = None

    def talk(self, wide):
        """The beak goes along with the duck's voice, see lips.py. Everything else that uses the beak comes first: what
        somebody told it, a thing between its halves, and moves, expressions and songs, which have a motion for it."""
        now, before = time.monotonic(), self.talking
        if (
            self.beak
            or self.stance["open"]
            or self.grip.holds
            or now - self.beak_used < LET_GO
            or self.effect_until > now
            or self.games.keys() & {"solo", "theremin"}
        ):
            if before and not self.beak and not self.stance["open"]:
                # It was open for a word when something else began.
                with contextlib.suppress(Refused):
                    self.device.tell("robot.mouth", {"open": 0})
            self.talking = 0.0
            return
        if (
            self.off
            or self.stopping
            or self.blocked(gentle=True)
            or not self.sim
            and not self.store.allows("agent_gestures")
        ):
            wide = 0.0
        if wide != before:
            with contextlib.suppress(Refused):
                self.device.tell("robot.mouth", {"open": wide})
                self.talking = wide

    async def wind_down(self):
        if self.leaning:
            await self.device.command("robot.pose", {**LEVEL, "active": False})
            await self.device.command("robot.mouth", {"open": 0})
            self.leaning = False
        failed = None
        for game in list(self.ending):
            try:
                await self.device.command(GAMES[game].method, switch(game, False))
            except Refused as refused:
                if "unknown method" in str(refused) and game not in self.device.games():
                    # Firmware that does not know a game does not play it, so there is nothing to end.
                    self.ending.discard(game)
                else:
                    # The others still have to end.
                    failed = failed or refused
                continue
            self.ended |= dict.fromkeys(GAMES if game == "solo" else [game], time.monotonic() + SETTLE)
            self.ending.discard(game)
            self.note("system", "play", f"Ended · {GAMES[game].label}")
        self.keep_games()
        if failed:
            raise failed

    def keep_games(self):
        self.store.put(f"games:{self.cfg.slug}", " ".join(sorted(self.games.keys() | self.ending)))

    def look_after_games(self, now):
        if self.device.online():
            for game in [
                g for g, since in self.games.items() if now - since > 3 and g not in self.device.games()
            ]:
                del self.games[game]
                self.keep_games()
                self.note("system", "play", f"The robot ended it · {GAMES[game].label}")
            if (
                (self.ending or self.leaning)
                and not self.stopping
                and (self.winding is None or self.winding.done())
            ):

                async def again():
                    with contextlib.suppress(Refused):
                        await self.wind_down()
                    await asyncio.sleep(0.5)

                self.winding = asyncio.create_task(again())

    def watch(self):
        now = time.monotonic()
        self.rest_link()
        self.grip.see(self.device.state)
        self.look_after_games(now)
        self.keep_still(now)
        if self.roaming and not (self.agent_moves() and (self.sim or self.store.allows("agent_gestures"))):
            self.end_roaming()
        if self.revision != self.device.revision:
            self.revision = self.device.revision
            self.halt("Robot link changed", log=self.answered)
            self.answered = self.sim
            self.fit = False
        if not self.answered and self.device.online():
            self.answered = True
            self.note("system", "control", "The duck is online")
        problem = self.blocked(gentle=True)
        if problem and self.stalled():
            # A Wi-Fi stall stops driving at once. A combination and a game get a few seconds.
            self.stalled_since = self.stalled_since or now
            self.release(self.driver)
            if self.fit and now - self.stalled_since >= STALL_GRACE:
                self.fit = False
                self.halt(problem)
        elif problem:
            self.stalled_since = 0.0
            if self.fit:
                self.fit = False
                self.halt(problem)
        else:
            self.stalled_since, self.fit = 0.0, True
        if not self.attended() and any(
            peer and peer.guest and peer.guest.supervised
            for peer in (self.driver, self.show and self.show.peer, self.games and self.player)
        ):
            self.halt("The owner left")
        if self.driver and (
            self.driving_by_camera
            and not self.device.snapshot()
            or not self.standing()
            # Nothing came from the button for a moment, or the app walks the duck itself and was slow. The duck stands
            # still, and the next packet of the same hold or walk passes every check again.
            or now >= self.deadline
        ):
            self.release(self.driver)

    async def watchdog(self):
        self.looked = time.monotonic()
        try:
            while True:
                now = time.monotonic()
                gap, self.looked = now - self.looked, now
                self.late = gap > LATE and not self.late
                if self.late:
                    # The event loop itself stalled: let the telemetry that queued up land before judging it.
                    log.warning("%s: event loop stalled for %.0f ms", self.cfg.slug, gap * 1000)
                else:
                    self.watch()
                await asyncio.sleep(0.04)
        finally:
            self.looked, self.late = math.inf, False

    def stood_still(self):
        """Whether the app itself just stood still. What the robot told meanwhile is then still on its way."""
        return self.late or time.monotonic() - self.looked > LATE

    async def catch_up(self):
        """Before an agent acts: read what the robot told while the app itself stood still. This decides nothing. The
        checks come after it and see a robot that is silent, or a Stop meanwhile."""
        if self.stood_still() and self.stalled():
            with contextlib.suppress(Refused):
                await self.device.ticked()

    async def film_camera(self):
        while not self.sim:
            self.remember_frame()
            await asyncio.sleep(0.5)

    async def stop(self, actor, source="", release=False, by=""):
        self.stops[by] = time.monotonic()
        if self.capture:
            self.capture.event("stop")
            self.release(self.driver)
            self.capture.end("stopped")
        self.epoch += 1
        if release:
            self.switch(False)
        self.halt(
            (f"{actor} switched motion off" if release else f"{actor} pressed Stop")
            + (f" · {source}" if source else "")
        )
        if self.stopping:
            raise Refused("Stop already pending")
        self.stopping = True
        try:
            self.ending |= set(self.device.games())
            playing = bool(self.ending)
            await self.device.command("robot.stop", {})
            await self.wind_down()
            self.note(actor, "stop", "Zero velocity acknowledged")
            still = next((why for key, why in ROBOT_ONLY.items() if self.device.state.get(key)), "")
            return " ".join(
                filter(
                    None,
                    (
                        "Drive and games stopped." if playing else "Drive stopped.",
                        "The move it plays goes on to its end."
                        if not self.sim and self.effect_until > time.monotonic()
                        else "",
                        "Motion is off." if self.off else "",
                        still,
                    ),
                )
            )
        except Refused as exc:
            self.note(actor, "warning", f"Stop unconfirmed. {exc}")
            raise Refused(f"Stop unconfirmed. {exc}") from exc
        finally:
            self.stopping = False

    def guest_limit(self, peer):
        if peer is None or peer.guest is None:
            return None
        if not peer.guest.control:
            return "You can watch this duck, but not control it"
        if peer.guest.supervised and not self.attended():
            return "Wait for the owner to open the dashboard"
        return None

    async def perform(self, peer: Peer | None, cmd: Command, *, actor="operator", show=None, turn=None):
        """Do one thing, for a person, an agent or a step of a combination (`show`). `turn` waited in line for it."""
        action = cmd.action
        who = peer.name if actor == "operator" and peer and peer.guest else actor
        if action == "stop":
            return await self.stop(who)
        if peer is None or peer.identity != "house" and peer.id not in self.peers:
            raise Refused("Open the dashboard to control this duck")
        if action == "release":
            self.presses.pop(peer, None)
            self.watch()
            if not self.show:
                self.release(peer)
            return "Released"
        if limit := (
            self.guest_limit(peer) or peer.guest and not peer.guest.may("photos") and LASTING.get(action)
        ):
            raise Refused(limit)
        if action == "play" and not cmd.on:
            return await self.end_games([cmd.name] if cmd.name in GAMES else self.device.games(), who)
        self.watch()
        now = time.monotonic()
        if cmd.epoch != self.epoch:
            raise Refused("Controls changed. Try again.")
        if not 0 <= now - cmd.stamp <= (0.45 if action == "drive" else 1.5):
            raise Refused("Control packet expired")
        if action == "arm":
            if actor != "operator":
                raise Refused("Only a person can switch motion on")
            if not self.sim and not self.cfg.allow_motion:
                raise Refused(self.forbidden())
            if self.off:
                if peer.guest:
                    raise Refused(OFF)
                self.switch(True)
                self.note(who, "control", "Motion is on")
            return "Motion is on"
        if self.off:
            raise Refused(OFF)
        if reason := self.blocked():
            raise Refused(reason)
        if show and show.over:
            raise Refused(show.over)
        if show is None and turn is None and actor == "operator":
            if action == "drive":
                # This never waits, because the same connection carries Stop.
                if said := self.steer(peer):
                    return said
            elif action in BODY and (self.line or self.occupied() or self.roaming or self.in_the_way(cmd)):
                return await self.insist(peer, cmd, who)
        beside = action in ALONGSIDE
        if self.show and show is not self.show and not beside:
            raise Refused("A combo is running. Press Stop to end it.")
        if actor != "operator" and not (
            action in SMALL
            or action == "combo"
            or (show or action in ("play", "photo"))
            and self.agent_moves()
        ):
            raise Refused("This control is manual")
        if self.in_the_way(cmd):
            raise Refused(f"{GAMES[next(iter(self.games))].label} is running. End it first.")
        if action == "drive":
            if cmd.camera and not self.sim and not self.device.snapshot():
                raise Refused("No fresh camera frames")
            if (
                self.driver not in (None, peer)
                or self.busy
                or self.effect_until > now
                or not self.standing()
                or self.sim
                and not self.device.idle()
            ):
                raise Refused("Wait for the duck to be standing and idle")
            if now - peer.last_write.get((self.cfg.slug, action), -math.inf) < 0.048:
                return "Throttled"
            norm = max(1, math.hypot(cmd.x, cmd.y))
            twist = {
                "vx": min(steps.TOP_SPEED, max(-steps.BACK_SPEED, cmd.x * cmd.speed / norm)),
                "vy": min(steps.SIDE_SPEED, max(-steps.SIDE_SPEED, cmd.y * cmd.speed / norm)),
                "vyaw": cmd.turn * steps.TURN_RATE,
            }
            if not self.driver:
                self.level()
                self.centre_head()
            twist = self.gait(twist, now)
            self.device.drive(twist)
            if self.capture:
                self.capture.accept(peer, cmd, "Drive", twist=list(twist.values()))
            if not self.driver and not (show and show.walked):
                self.note(who, "drive", "Walking in a combo" if show else "Driving by hand")
                if show:
                    show.walked = True
            self.driver, self.deadline = peer, now + 0.32
            self.driving_by_camera = cmd.camera and not self.sim
            peer.last_write[self.cfg.slug, action] = now
            return "Sent"
        # The beak moves during a move too: the robot leaves it to whoever steers it, unless the move has it for itself.
        playing = self.effect_until > now or self.sim and not self.device.idle()
        if (
            self.busy
            and not (action == "mouth" and (self.show or playing))
            or self.driver
            and not beside
            or playing
            and action != "mouth"
        ):
            raise Refused("Wait for the current action to finish")
        riding = action == "sound" and cmd.name == "wheee"
        pace = "wheee" if riding else action
        if now - peer.last_write.get((self.cfg.slug, pace), -math.inf) < PACE.get(pace, 0.35) and not (
            riding and not cmd.on
        ):
            raise Refused("Wait a moment between commands")
        if action == "combo":
            result = self.start_combo(peer, cmd, actor, who)
            if self.capture:
                self.capture.accept(peer, cmd, result.removeprefix("Combo started · "))
            return result
        if cmd.command is not None and (peer.guest or self.sim or actor != "operator" or action != "move"):
            raise Refused("Only an owner can set a command on a robot move")
        send, title, duration = self.request(cmd, actor, show)
        self.busy = self.busy or not beside
        peer.last_write[self.cfg.slug, pace] = now
        if duration and not self.sim:
            self.effect, self.effect_until = cmd.name or action, now + duration
        try:
            if action in ("move", "seat", "express", "photo"):
                self.level()
            said = await send()
            if self.epoch != cmd.epoch:
                raise Refused("Controls changed during the action. Check the robot.")
            if action == "play":
                self.player = peer
            if self.capture:
                self.capture.accept(peer, cmd, title)
            if action not in ("aim", "pose", "mouth") and cmd.name != "wheee":
                self.note(who, action, title)
            if duration:
                self.effect, self.effect_until = cmd.name or action, time.monotonic() + duration
            if (
                self.sim
                and action in ("sound", "express")
                and not (riding and (not cmd.on or self.riding(now)))
            ):
                path = (
                    f"emotions/{cmd.name}/audio"
                    if action == "express"
                    else f"sounds/{cmd.name}/{secrets.randbelow(2)}"
                )
                self.cue = (peer.id, self.cue[1] + 1, "/api/" + path)
            return said or f"{title} accepted"
        except Refused as exc:
            self.note(who, "warning", str(exc))
            raise
        finally:
            self.busy = self.busy and beside

    def riding(self, now):
        before, self.ride = self.ride, now
        return now - before < 0.6

    def request(self, cmd, actor, show):
        action, device = cmd.action, self.device

        def call(method, params):
            return lambda: self.accepted(method, params)

        if action in ("head", "aim"):
            self.head_held = True
            self.gaze, self.hold_at = None, time.monotonic() + SETTLED
        if action == "head":
            wanted = {key: getattr(cmd, key) for key in steps.REACH}
            angle = {key: min(high, max(low, wanted[key])) for key, (low, high) in steps.REACH.items()}
            return (
                call(
                    "robot.head",
                    {
                        **NEUTRAL,
                        **({"alpha": cmd.alpha} if cmd.alpha is not None else {}),
                        "neck_pitch": math.radians(angle["neck"]),
                        "head_pitch": math.radians(angle["pitch"]),
                        "head_yaw": math.radians(angle["yaw"]),
                        "head_roll": math.radians(angle["roll"]),
                    },
                ),
                f"Gaze yaw {angle['yaw']:g}°, pitch {angle['pitch']:g}°, roll {angle['roll']:g}°"
                + (", as far as the head turns" if angle != wanted else ""),
                0,
            )
        if action == "aim":
            return lambda: device.aim(cmd.x, cmd.y, cmd.aspect), "Gaze", 0
        if action == "pose":
            for key, (low, high) in steps.POSE.items():
                if not low <= getattr(cmd, key) <= high:
                    unit = "millimetres" if key == "height" else "degrees"
                    raise Refused(f"The body {key} goes from {low:g} to {high:g} {unit}")
            if not self.standing():
                raise Refused("The duck must be standing first")
            wanted = {"height": cmd.height, "roll": cmd.roll, "pitch": cmd.pitch}
            params = {
                "z": cmd.height / 1000,
                "roll": math.radians(cmd.roll),
                "pitch": math.radians(cmd.pitch),
                "active": any(wanted.values()),
            }

            async def pose():
                self.stance |= wanted
                await self.accepted("robot.pose", params)

            return pose, "Pose", 0
        if action == "mouth":
            way = beak.course(cmd.points) if cmd.points else ((0, cmd.level),)

            async def mouth():
                self.end_beak()
                began, first = time.monotonic(), way if way[0][0] == 0 else ((0, self.stance["open"]), *way)
                self.stance["open"], self.beak_used = first[0][1], time.monotonic()
                if len(first) > 1:
                    self.beak = asyncio.create_task(self.move_beak(first, began))
                await self.accepted("robot.mouth", {"open": first[0][1]})

            return mouth, "Beak", 0
        if action == "sound":
            if cmd.name not in SOUNDS:
                raise Refused("Unknown voice-bank sound")
            hold = {"hold": cmd.on} if cmd.name == "wheee" else {}
            return call("robot.sound", {"tag": cmd.name, **hold}), f"Sound · {cmd.name}", 0
        if action == "light":
            if cmd.name and cmd.name not in LIGHTS:
                raise Refused(f"The light can be {', '.join(LIGHTS)}")

            async def light():
                if cmd.on:
                    self.lamp = {"color": cmd.name or self.lamp["color"], "level": cmd.level}
                await self.accepted(
                    "robot.flashlight",
                    {
                        "on": cmd.on,
                        "toggle": False,
                        "color": self.lamp["color"],
                        "brightness": self.lamp["level"],
                    },
                )
                device.switches = {**device.switches, "flashlight": cmd.on}

            return light, f"Light · {(cmd.name or self.lamp['color']) if cmd.on else 'off'}", 0
        if action == "volume":

            async def volume():
                done = await device.ask("robot.setVolume", {"volume": round(cmd.level * 100)})
                device.loudness = done.get("volume")
                return f"Volume {device.loudness}%" + (
                    "" if done.get("applies") else ". This board has no volume control."
                )

            return volume, f"Volume · {cmd.level * 100:.0f}%", 0
        if action == "photo":
            if not self.standing():
                raise Refused("The duck must be standing first")
            return call("photo.take", {}), "Photo", PHOTO
        if device.locomotion() == "roller":
            if action == "play" and cmd.name == "solo":
                raise Refused("Switch to walk mode before starting autonomous play")
            if (action == "seat" and cmd.name == "sit") or (action == "express" and seats(cmd.name)):
                raise Refused("Switch to walk mode before sitting down")
        if action == "play":
            if cmd.name not in GAMES:
                raise Refused("Unknown game")
            if device.policies.get("sitting") is not False:
                raise Refused("The duck must be standing first")
            return lambda: self.start_game(cmd.name, cmd.alone), GAMES[cmd.name].label, 0
        if action == "express":
            if cmd.name not in device.expressions():
                raise Refused("Expression unavailable on this duck")
            if actor != "operator" and seats(cmd.name) and not (show and self.agent_moves()):
                raise Refused("That expression changes posture. Use the controls.")
            return (
                call("robot.do", {"skill": cmd.name}),
                f"Expression · {cmd.name}",
                TRACKS[cmd.name][-1]["t"],
            )
        if action == "move":
            if not (move := device.moves().get(cmd.name)):
                raise Refused("This duck does not have that move")
            if actor != "operator" and not self.sim and not move.trusted:
                raise Refused("That move has not passed a rehearsal. Only a person can run it.")
            if device.policies.get("sitting") is not move.seated or not (move.seated or self.standing()):
                raise Refused(
                    "Sit the duck down first" if move.seated else "The duck must be standing first"
                )
            params = {"skill": cmd.name}
            if cmd.command is not None:
                skill = device.skills.get(cmd.name)
                if not skill or skill.get("error") or cmd.name == "ground_pick":
                    raise Refused("Choose a loaded, configured skill")
                params["command"] = cmd.command
            return call("robot.do", params), f"Move · {move.label}", move.seconds
        if action == "seat":
            if not device.capabilities.get("sitstand") or device.policies.get("sitting") is None:
                raise Refused("Sit and stand are unavailable")
            title = "Stand" if device.policies["sitting"] else "Sit"
            if cmd.name != title.lower():
                raise Refused("Posture changed. Check the robot first.")
            return call("robot.do", {"skill": "sit_toggle"}), title, self.seat_seconds
        raise Refused("Unsupported action")

    async def accepted(self, method, params):
        await self.device.command(method, params)

    async def start_game(self, name, alone):
        for other in (set(self.device.games()) | self.games.keys()) - {name}:
            self.games.pop(other, None)
            self.ending.add(other)
        await self.wind_down()
        self.at_ease()
        self.games[name] = time.monotonic()
        self.keep_games()
        try:
            await self.device.command(GAMES[name].method, switch(name, True, alone))
        except Refused as refused:
            self.games.pop(name, None)
            unknown = "unknown method" in str(refused)
            if not unknown:
                self.ending.add(name)
            self.keep_games()
            if unknown:
                raise Refused(
                    f"This duck's firmware can't start {GAMES[name].label} yet: it has no {GAMES[name].method}"
                ) from None
            raise
        return f"{GAMES[name].label} started"

    async def end_games(self, names, actor):
        self.ending |= set(names)
        for name in names:
            self.games.pop(name, None)
        await self.wind_down()
        if self.capture:
            self.capture.event("end_game")
        self.note(actor, "play", "Ended the game")
        return "Game ended"

    @contextlib.asynccontextmanager
    async def settled(self, *, homing=False, repair=False):
        if problem := self.forbidden() if repair else self.blocked():
            raise Refused(problem)
        if (
            self.busy
            or self.driver
            or self.show
            or self.games
            or self.effect_until > time.monotonic()
            or not (repair or self.device.idle())
        ):
            raise Refused("Wait for the duck to be idle")
        self.at_ease()
        self.busy, self.loading = True, homing
        try:
            yield
        finally:
            self.busy = self.loading = False

    @property
    def seat_seconds(self):
        return 1.2 if self.sim else 3

    def plan(self, texts, actor="operator"):
        if not texts:
            raise Refused("Give at least one step")
        sitting = self.device.policies.get("sitting") is True
        moves, faces, name = self.device.moves(), self.device.expressions(), self.cfg.name
        plan = []

        def seat(down):
            nonlocal sitting
            if down and self.device.locomotion() == "roller":
                raise Refused("Switch to walk mode before sitting down")
            if not self.device.capabilities.get("sitstand"):
                raise Refused(f"{name} cannot sit or stand up by itself")
            word = "sit" if down else "stand"
            plan.append(steps.Step("seat", word, word, seconds=self.seat_seconds))
            sitting = down

        for text in texts:
            own = steps.exact_move(text, moves)
            step = steps.Step("move", own, own) if own else steps.parse(text)
            if step.kind == "seat":
                if (step.name == "sit") != sitting:
                    seat(not sitting)
                continue
            seated = None
            if step.kind == "move":
                key = steps.find_move(step.name, moves)
                if key is None:
                    has = (
                        f"Its moves are {', '.join(moves)}."
                        if moves
                        else "It has not learned any moves yet."
                    )
                    raise Refused(
                        f"{name} has no step called “{step.label}”. {has} Find more under Find moves. "
                        f"Other steps look like {steps.EXAMPLES}."
                    )
                step = replace(step, name=key, label=moves[key].label.lower(), seconds=moves[key].seconds)
                seated = moves[key].seated
                if actor != "operator" and not self.sim and not moves[key].trusted:
                    raise Refused(
                        f"{moves[key].label} has not passed a rehearsal. Only a person can run it."
                    )
            elif step.kind == "express" and step.name not in faces:
                raise Refused(f"{name} cannot play {step.label} right now")
            elif (
                step.kind in ("drive", "pose", "go", "explore", "survey") or step.kind == "face" and step.on
            ):
                seated = False
            if step.kind == "go" and step.name:
                step = self.place(step)
            if seated is not None and seated != sitting:
                seat(seated)
            plan.append(step)
            if step.kind == "express" and seats(step.name):
                if self.device.locomotion() == "roller":
                    raise Refused("Switch to walk mode before sitting down")
                sitting = True
        if not plan:
            raise Refused(f"{name} is already {'sitting' if sitting else 'standing'}")
        if (
            actor != "operator"
            and not self.agent_moves()
            and any(
                s.kind in ("move", "seat", "drive", *TRIPS)
                or s.kind == "face"
                and s.on
                or s.kind == "express"
                and seats(s.name)
                for s in plan
            )
        ):
            raise Refused("Agent walking and moves are off. Turn them on in Settings.")
        return plan

    def place(self, step):
        """A trip to a named place, with the place's coordinates filled in."""
        places = self.store.places(self.cfg.slug)
        wanted = step.name.strip().lower()
        found = next((p for p in places if p["name"].lower() == wanted), None) or next(
            (p for p in places if wanted in p["name"].lower() or p["name"].lower() in wanted), None
        )
        if found is None:
            seen = next(
                (
                    r
                    for r in self.store.sightings(self.cfg.slug)
                    if r["x"] is not None and sightings.matches(r, wanted)
                ),
                None,
            )
            if seen:
                living = seen["label"] == "person" or seen["label"] in sightings.ANIMALS
                return replace(
                    step,
                    label=f"go to the {seen['label']}",
                    x=seen["x"],
                    y=seen["y"],
                    name=f"the {seen['label']}",
                    short=0.6 if living else 0.3,
                )
            known = ", ".join(p["name"] for p in places)
            raise Refused(
                f"{self.cfg.name} has no place called “{step.name}” on its map. "
                + (f"Its places are {known}." if known else "Name places on the map first.")
            )
        return replace(step, label=f"go to {found['name']}", x=found["x"], y=found["y"], name=found["name"])

    def start_combo(self, peer, cmd, actor, who):
        plan = self.plan(cmd.steps, actor)
        self.show = Show(peer, plan, self.epoch)
        self.show.task = asyncio.create_task(self.run_combo(self.show, actor, who))
        return f"Combo started · {', '.join(s.label for s in plan)}"

    async def stop_roaming(self):
        """End the game that the duck's Thinker began, and let the duck come to a stand before the next thing."""
        if self.roaming:
            await self.end_and_stand([self.begun], "thinker")

    async def end_and_stand(self, games, actor):
        await self.end_games(games, actor)
        for _ in range(75):
            if self.blocked() is None and self.device.idle():
                break
            await asyncio.sleep(0.04)

    async def combo(self, peer, texts, *, epoch, actor="operator", own=False, app=None):
        await self.perform(
            peer,
            Command(action="combo", epoch=epoch, stamp=time.monotonic(), steps=list(texts)),
            actor=actor,
        )
        show = self.show
        show.own, show.app = own, app
        try:
            problem = await asyncio.shield(show.task)
        except asyncio.CancelledError:
            if app:
                show.over = "The app that asked for it stopped waiting."
            raise
        if problem:
            raise Refused(problem)
        return ". ".join(["Finished " + ", ".join(s.label for s in show.steps), *show.said])

    async def run_combo(self, show, actor, who):
        labels = ", ".join(s.label for s in show.steps)
        self.note(who, "combo", labels)
        began = time.monotonic()
        try:
            for at, step in enumerate(show.steps):
                show.at = at
                await self.step(show, step, actor)
            return ""
        except Refused as exc:
            if self.capture:
                self.capture.event("combo_failed", step=show.at)
            pressed = any(at >= began for at in self.stops.values())
            why = "Somebody pressed Stop." if pressed else exc
            problem = f"Stopped at {show.steps[show.at].label}. {why}"
            self.note("system", "warning", problem)
            return problem
        finally:
            if self.show is show:
                self.show = None
            if any(step.kind == "pose" for step in show.steps):
                self.level()

    async def stride(self, show, actor, speed=steps.WALK_SPEED, **way):
        """One drive command of a walk that the app makes itself."""
        if self.stood_still():
            # The walk is no reason to act on old readings, and old readings are no reason to end the walk.
            self.release(show.peer)
            await self.device.ticked()
        cmd = Command(action="drive", epoch=show.epoch, stamp=time.monotonic(), speed=speed, **way)
        await self.perform(show.peer, cmd, actor=actor, show=show)

    async def turn_head(self, show, actor, action, **where):
        cmd = Command(action=action, epoch=show.epoch, stamp=time.monotonic(), **where)
        return await self.perform(show.peer, cmd, actor=actor, show=show)

    async def step(self, show, step, actor):
        if step.kind == "wait":
            return await self.rest(show, step.seconds)
        if step.kind in TRIPS:
            return await self.trip(show, step, actor)
        if step.kind == "face":
            return await facing.Facing(self, show, step, actor).run()
        if step.kind == "drive":
            heading = self.heading() if step.angle else None
            began = time.monotonic()
            # A turn with a known heading stops at its angle. Taking three times the expected time means it is stuck.
            until = began + step.seconds * (3 if heading is not None else 1)
            turned, share = 0.0, 1.0
            try:
                while time.monotonic() < until:
                    if heading is not None and (now_heading := self.heading()) is not None:
                        turned += math.remainder(now_heading - heading, math.tau)
                        heading = now_heading
                        left = step.angle - abs(turned)
                        if left <= 0.03:
                            break
                        share = min(1, max(steps.TURN_SLOWEST, left / (steps.TURN_RATE * steps.TURN_EASE)))
                    await self.stride(show, actor, x=step.x, y=step.y, turn=step.turn * share)
                    await asyncio.sleep(0.08)
            finally:
                self.release(show.peer)
                if step.angle and heading is not None:
                    self.note(
                        actor,
                        "drive",
                        f"Turned {math.degrees(abs(turned)):.0f}° of {math.degrees(step.angle):.0f}°",
                    )
            stepped = self.sim or self.legs is None or self.swung_at >= began
            if not stepped and time.monotonic() - began > 1.5:
                raise Refused("Its legs never stepped. The walking policy kept it standing still.")
            return await self.rest(show, 0.3)

        async def run(**more):
            await self.perform(
                show.peer,
                Command(
                    action=step.kind,
                    epoch=show.epoch,
                    stamp=time.monotonic(),
                    name=step.name,
                    yaw=step.yaw,
                    pitch=step.pitch,
                    roll=step.roll,
                    height=step.height,
                    level=step.level,
                    points=[list(point) for point in step.points],
                    on=step.on,
                    **more,
                ),
                actor=actor,
                show=show,
            )

        if step.kind == "sound" and step.name == "wheee":
            until = time.monotonic() + step.seconds
            while time.monotonic() < until:
                await run()
                await self.rest(show, 0.15)
            return
        show.dip = beak.Dip() if step.kind == "move" else None
        await run()
        if step.points:
            # It goes on beside the next steps. Only another word to the beak needs this moment.
            return await self.rest(show, PACE["mouth"])
        await self.rest(show, step.seconds + 0.1)
        if step.kind == "mouth" and not step.level and self.grip.holds is not None:
            show.said.append(self.held())
        if step.kind in ("seat", "move", "express"):
            await self.settle(
                show, {"sit": True, "stand": False}.get(step.name) if step.kind == "seat" else None
            )
        if show.dip and (said := show.dip.told()):
            show.said.append(f"{step.label.capitalize()}: {said[0].lower()}{said[1:]}")
            if self.grip.holds is not None:
                show.said.append(self.held())

    def held(self):
        return (
            "The beak closed on something and holds it" if self.grip.holds else "The beak is shut and empty"
        )

    async def trip(self, show, step, actor):
        """Walk somewhere on the duck's own map, explore it, or look all around to grow it."""
        if self.sim and self.device.map is None:
            self.device.watch("map")

        async def drive(x, turn, pace):
            speed = max(0.03, steps.WALK_SPEED * pace) if pace else steps.WALK_SPEED
            await self.stride(show, actor, x=float(x), turn=float(turn), speed=speed)

        async def release():
            self.release(show.peer)

        said = []
        trip = navigate.Trip(self.device, drive, lambda seconds: self.rest(show, seconds), release, said)
        self.journey = trip
        try:
            if step.kind == "go":
                outcome = await trip.go(step.x, step.y, step.name, step.short)
            elif step.kind == "explore":
                outcome = await trip.explore(self.explored)
            else:
                outcome = await trip.survey()
        finally:
            self.journey = None
            for x, y in trip.met:
                self.store.meet(self.cfg.slug, x, y)
        self.note(actor, "drive", outcome)
        show.said.append("; ".join([outcome, *said]))
        return await self.rest(show, 0.3)

    def route(self):
        """The path of the trip under way, from where the duck is, in map metres."""
        trip = self.journey
        if not trip or not trip.points:
            return []
        here = trip.where.now()
        return [*([here[:2]] if here else []), *trip.points[trip.at :]]

    async def rest(self, show, seconds):
        until = time.monotonic() + seconds
        while (left := until - time.monotonic()) > 0:
            await asyncio.sleep(min(0.04, left))
            if show.dip:
                show.dip.see(self.device.state, self.device.model)
            if show.over:
                raise Refused(show.over)
            if self.epoch != show.epoch:
                raise Refused(STOPPED)

    async def settle(self, show, sitting=None):
        for _ in range(125):
            idle = not self.busy and time.monotonic() >= self.effect_until
            if idle and self.device.idle():
                if sitting is None or self.device.policies.get("sitting") is sitting:
                    return
            await self.rest(show, 0.04)
        raise Refused("The duck did not settle in time")
