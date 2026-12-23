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

from . import navigate, sightings, steps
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

SMALL = ("head", "aim", "pose", "mouth", "express", "sound", "light", "volume")

ALONGSIDE = ("head", "aim", "mouth", "sound", "light", "volume")
PLAYFUL = ("sound", "light", "volume", "play", "drive")
LASTING = {"photo": "Only the owner takes photos", "volume": "Only the owner changes the volume"}
# Agents that work without a dashboard. They borrow the controls that a person kept on.
REMOTE = ("telegram", "thinker", "mcp")
# What a person does by hand that ends whatever the duck's Thinker began by itself.
TAKES_OVER = ("drive", "combo", "move", "seat", "express", "photo", "play")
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
# How long telemetry may stall before an armed owner loses control. Driving stops at once either way.
STALL_GRACE = 5.0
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


# Steps that walk on the duck's own map: see navigate.py.
TRIPS = ("go", "explore", "survey")


def seats(name):
    return any(k.get("skill") for k in TRACKS.get(name, ()))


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
        # Controls the owner chose to keep on: Stop, a stall or a closed tab never needs Enable again.
        self.keep = not self.sim and store.get(f"keep_controls:{cfg.slug}", "off") == "on"
        self.peers = {}
        self.owner = self.driver = None
        self.driving_by_camera = False
        self.pause_reason = ""
        self.deadline = 0
        self.stalled_since = 0.0
        # Leg readings while driving a real duck, to nudge a walking policy that keeps standing.
        self.legs, self.swung_at, self.moved_at, self.moving_since = None, 0.0, 0.0, 0.0
        self.kick_until, self.kick_soft = 0.0, False
        # When the watchdog last looked, and whether it came late, see stood_still.
        self.looked, self.late = math.inf, False
        # robotd keeps the last head command, including a clamped camera tap, and shows it again as soon as
        # the duck moves. Unknown after a restart, so the first walk re-centres it.
        self.head_held = not self.sim
        self.epoch = 0
        # The generation in which a person last enabled the controls or anyone pressed Stop. A fall only adds to
        # `epoch`, so an answer from before it may still get the duck up.
        self.decided = 0
        self.paused = self.stopping = self.busy = False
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
        self.show = None
        self.cue = ("", 0, "")
        # Edges of the map explored already, so exploring moves on to new ones, and the trip under way.
        self.explored = []
        self.journey = None
        self.games = {}
        self.ended = {}
        # The game that the duck's own Thinker began last, and who holds the controls while it goes on between
        # two turns of the Thinker with no dashboard open.
        self.begun, self.lodger = "", None

        self.ending = set(store.get(f"games:{cfg.slug}").split()) & GAMES.keys()
        self.winding = None
        self.stance = {"height": 0.0, "roll": 0.0, "pitch": 0.0, "open": 0.0}
        self.leaning = False
        self.ride = -math.inf
        self.lamp = {"color": "white", "level": 1.0}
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
        self.hand_over(peer)
        if not self.sim:
            self.device.wanted.set()
        return peer

    def hand_over(self, peer):
        """Give a person who opens the dashboard the controls an agent borrowed while nobody was there, or the
        next agent those that only a game between two turns still holds. What goes on is not interrupted."""
        held = self.owner
        if peer.guest or held is None or held.identity not in REMOTE:
            return
        if held is not self.lodger and peer.identity in REMOTE:
            return
        self.owner = peer
        if self.driver is held:
            self.driver = peer
        if self.show and self.show.peer is held:
            self.show.peer = peer
        if held is self.lodger:
            self.lodger = None
            self.peers.pop(held.id, None)

    def leave(self, peer):
        if self.owner is peer and peer.identity in REMOTE and self.roaming:
            self.lodger = peer
            return
        self.peers.pop(peer.id, None)
        if self.owner is peer:
            self.disarm("Controller disconnected")
        elif self.show and self.show.peer is peer:
            self.epoch += 1
        if self.driver is peer:
            self.release(peer)
        if not self.peers and self.sim and not self.roaming:
            self.ending |= self.games.keys()
        self.rest_link()

    def rest_link(self):
        if self.sim:
            return
        if self.ending or self.leaning:
            self.device.wanted.set()
        elif not self.peers and time.monotonic() >= self.read_until:
            self.device.wanted.clear()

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

    def armed(self, peer):
        return self.sim and not self.paused or (peer is not None and self.owner is peer)

    def stalled(self):
        d = self.device
        return not d.online() or time.monotonic() - d.last_health > 4

    def keep_on(self, keep):
        if self.sim or keep == self.keep:
            return
        self.keep = keep
        self.store.put(f"keep_controls:{self.cfg.slug}", "on" if keep else "off")

    def adopt(self):
        if self.sim or not self.keep or self.owner or self.stopping or self.blocked(gentle=True):
            return
        tabs = [peer for peer in self.peers.values() if peer.guest is None]
        if not tabs:
            return
        # A person who is there comes before an agent that only visits.
        self.owner = next((peer for peer in reversed(tabs) if peer.identity not in REMOTE), tabs[-1])
        self.epoch += 1
        self.paused = False
        self.pause_reason = ""
        self.note("system", "control", "Controls back on")

    def centre_head(self):
        """Walking starts with the head ahead, so a look held from before cannot pull it aside mid-walk."""
        if self.head_held and not self.sim:
            with contextlib.suppress(Refused):
                self.device.tell("robot.head", dict(NEUTRAL))
                self.head_held = False

    def gait(self, twist, now):
        """Add a short sideways nudge while a moving command leaves a real duck's legs still.

        Its walking policy often keeps standing when asked to walk backward, slowly or to turn on the spot,
        yet always starts stepping to its right and then follows any command. See steps.KICK_SIDE.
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
        if twist["vy"] or self.legs is None:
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

    def halt_drive(self):
        if self.driver:
            self.release(self.driver)
            self.epoch += 1

    def agent_moves(self):
        return self.sim or self.store.allows("agent_moves")

    def down(self):
        """A real duck lying on the floor or not started yet: what get_up is for."""
        if self.sim or not self.device.online():
            return False
        fallen = self.device.state.get("safety", {}).get("fallen") is not False
        return fallen or self.device.policies.get("homed") is not True

    async def get_up(self, peer, actor="operator"):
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
            if not self.agent_moves():
                raise Refused("Agent walking and moves are off. Turn them on in Settings.")
            # A fall pauses even kept controls, so keeping them on is the person's standing yes.
            if not self.keep and not self.armed(peer):
                raise Refused("Press Get up in the dashboard, or keep the controls on so agents can.")
        decided = self.decided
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
        if self.decided != decided:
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
        holder = self.owner if self.owner is not peer else None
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
                else:
                    data[view] = d.sensor(view)
        return {
            **data,
            "locomotion": d.locomotion() if online else None,
            "online": online,
            "error": "" if online else self.blocked(),
            "health": d.health if recent else {},
            "games": d.games() if online else [],
            "play": d.play() if online else {},
            "sees": d.boxes() if online else [],
            "nearby": d.nearby() if online else [],
            "stance": self.stance,
            "light": {"on": bool(d.switches.get("flashlight")), **self.lamp} if recent else None,
            "volume": d.loudness if recent else None,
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
                "pause_reason": self.pause_reason,
                "armed": self.armed(peer) and not self.guest_limit(peer),
                "paused": self.paused,
                "epoch": self.epoch,
                "stamp": now,
                "holding": bool(peer and self.owner is peer),
                "keep": self.keep,
                "busy": holder is not None,
                "holder": holder.name if holder else None,
                "guest": bool(holder and holder.guest),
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
        try:
            self.device.drive(ZERO.copy())
            if self.capture:
                self.capture.event("release", step=self.show.at if self.show else None)
            if not self.show:
                self.note("operator", "drive", "Released drive")
        except Refused as exc:
            self.note("system", "warning", f"Zero velocity unconfirmed. {exc}")

    def disarm(self, why, log=True, kept=True):
        """Take the controls away. When they are kept, a tab of the owner has them again at once."""
        self.release(self.driver)
        if self.capture:
            self.capture.end("disarmed" if self.device.online() else "offline")
        self.leaning = self.leaning or any(self.stance.values())
        self.level()
        self.ending |= self.games.keys()
        self.games = {}
        self.owner = None
        if self.lodger:
            self.peers.pop(self.lodger.id, None)
            self.lodger = None
        self.epoch += 1
        self.paused = not self.keep
        self.pause_reason = why

        if self.sim:
            self.effect = None
            self.effect_until = 0
        self.stalled_since = 0.0
        if log:
            self.note("system", "control", why)
        if kept:
            self.adopt()

    def level(self):
        with contextlib.suppress(Refused):
            if any(self.stance[key] for key in ("height", "roll", "pitch")):
                self.device.tell("robot.pose", {**LEVEL, "active": False})
            if self.stance["open"]:
                self.device.tell("robot.mouth", {"open": 0})
        self.stance = dict.fromkeys(self.stance, 0.0)

    async def wind_down(self):
        if self.leaning:
            await self.device.command("robot.pose", {**LEVEL, "active": False})
            await self.device.command("robot.mouth", {"open": 0})
            self.leaning = False
        for game in list(self.ending):
            await self.device.command(GAMES[game].method, switch(game, False))
            self.ended |= dict.fromkeys(GAMES if game == "solo" else [game], time.monotonic() + SETTLE)
            self.ending.discard(game)
            self.note("system", "play", f"Ended · {GAMES[game].label}")
        self.keep_games()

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
        self.look_after_games(now)
        if self.roaming and not (self.agent_moves() and (self.sim or self.store.allows("agent_gestures"))):
            self.end_roaming()
        if self.lodger and not self.roaming:
            self.leave(self.lodger)
        if self.revision != self.device.revision:
            self.revision = self.device.revision
            self.disarm("Robot link changed", log=self.answered)
            self.answered = self.sim
        if not self.answered and self.device.online():
            self.answered = True
            self.note("system", "control", "The duck is online")
        problem = self.blocked(gentle=True) if self.owner else None
        if problem and self.stalled():
            # A Wi-Fi stall stops driving at once, but the owner keeps control for a few seconds.
            self.stalled_since = self.stalled_since or now
            self.halt_drive()
            if now - self.stalled_since >= STALL_GRACE:
                self.disarm(problem)
        elif problem:
            self.disarm(problem)
        else:
            self.stalled_since = 0.0
        if self.owner and self.owner.guest and self.owner.guest.supervised and not self.attended():
            self.disarm("The owner left")
        if self.driver and self.driving_by_camera and not self.device.snapshot():
            self.halt_drive()
        if self.driver and not self.standing():
            self.halt_drive()
        if self.driver and now >= self.deadline:
            if self.show:
                # The app walks the duck itself and was slow. Nobody let go of anything: the duck stands still, and
                # the next step of the walk passes every check again.
                self.release(self.driver)
            else:
                self.halt_drive()
        self.adopt()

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
        """Before an agent acts: read what the robot told while the app itself stood still, and arm as the watchdog
        would. This decides nothing. The checks come after it and see a robot that is silent, or a Stop meanwhile."""
        if self.stood_still() and self.stalled():
            with contextlib.suppress(Refused):
                await self.device.ticked()
            self.adopt()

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
        if release:
            self.keep_on(False)
        # A friend who had the controls gives them back to the owner who keeps them on.
        gone = self.owner.name if self.owner and self.owner.guest else None
        self.disarm(
            f"{actor} pressed {'Release' if release else 'Stop'}" + (f" · {source}" if source else "")
        )
        self.decided = self.epoch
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
                        "Controls paused."
                        if not self.keep
                        else "The owner has the controls again."
                        if actor == gone
                        else "Controls stay on.",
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

    async def perform(self, peer: Peer | None, cmd: Command, *, actor="operator", show=None):
        action = cmd.action
        who = peer.name if actor == "operator" and peer and peer.guest else actor
        if action == "stop":
            return await self.stop(who)
        if peer is None or peer.id not in self.peers:
            raise Refused("Open the dashboard to control this duck")
        if action == "release":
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
        if actor == "operator" and action in TAKES_OVER and self.armed(peer):
            asked = time.monotonic()
            if action != "drive":
                await self.take_over()
                cmd = cmd.model_copy(update={"stamp": cmd.stamp + time.monotonic() - asked})
            else:
                # Driving does not wait here, because the same connection carries Stop. Its next packets walk.
                self.end_roaming()
                if self.end_own_show():
                    return "Throttled"
        now = time.monotonic()
        if cmd.epoch != self.epoch or self.stopping:
            raise Refused("Controls changed. Try again.")
        if not 0 <= now - cmd.stamp <= (0.45 if action == "drive" else 1.5):
            raise Refused("Control packet expired")
        reason = self.blocked()
        if reason:
            raise Refused(reason)
        if action == "arm":
            if actor != "operator":
                raise Refused("Only a person can enable the controls")
            if self.owner and self.owner is not peer:
                # The owner and a friend who may drive can take the controls from each other at any time, and the duck
                # stops first. Two friends cannot, and another screen of the owner lets go before, see useFlock.ts.
                if bool(peer.guest) == bool(self.owner.guest):
                    raise Refused("Another controller has this duck")
                self.disarm(
                    f"{peer.name} took over the controls"
                    if peer.guest
                    else f"Took the controls back from {self.owner.name}",
                    kept=False,
                )
            if not self.sim:
                self.owner = peer
                if peer.guest is None:
                    self.keep_on(cmd.keep)
            self.epoch += 1
            self.decided = self.epoch
            self.paused = False
            self.pause_reason = ""
            self.note(who, "control", "Controls enabled")
            return "Controls enabled"
        if not self.armed(peer):
            raise Refused("Enable controls first")
        if self.show and show is not self.show:
            raise Refused("A combo is running. Press Stop to end it.")
        if show and show.over:
            raise Refused(show.over)
        if self.driver and self.driver is not peer:
            raise Refused("Another tab is driving")
        if actor != "operator" and not (
            action in SMALL
            or action == "combo"
            or (show or action in ("play", "photo"))
            and self.agent_moves()
        ):
            raise Refused("This control is manual")
        if self.games and action not in PLAYFUL and not (action == "move" and "solo" not in self.games):
            raise Refused(f"{GAMES[next(iter(self.games))].label} is running. End it first.")
        if action == "drive":
            if cmd.camera and not self.sim and not self.device.snapshot():
                raise Refused("No fresh camera frames")
            if (
                self.busy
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
        beside = action in ALONGSIDE
        if (
            self.busy
            or self.driver
            and not beside
            or self.effect_until > now
            or self.sim
            and not self.device.idle()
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

            async def mouth():
                self.stance["open"] = cmd.level
                await self.accepted("robot.mouth", {"open": cmd.level})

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
        self.level()
        self.games[name] = time.monotonic()
        self.keep_games()
        try:
            await self.device.command(GAMES[name].method, switch(name, True, alone))
        except Refused as refused:
            self.games.pop(name, None)
            self.ending.add(name)
            self.keep_games()
            if "unknown method" in str(refused):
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
        self.level()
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
            elif step.kind in ("drive", "pose", "go", "explore", "survey"):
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
                s.kind in ("move", "seat", "drive", *TRIPS) or s.kind == "express" and seats(s.name)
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

    def end_own_show(self):
        """Tell the walk or combination that the duck's Thinker began by itself to end, because a person wants
        something. Returns it while it still runs."""
        if self.show and self.show.own:
            self.show.over = "A person asked for something else, which comes first."
            return self.show

    async def take_over(self, games=True):
        """End what the Thinker began, and wait for it. Controls stay on. Sounds and light go along with a game."""
        if show := self.end_own_show():
            await asyncio.wait({show.task}, timeout=5)
        if games:
            await self.stop_roaming()

    async def stop_roaming(self):
        """End the game the duck's Thinker began, and let the duck come to a stand before the next thing."""
        if self.roaming:
            await self.end_games([self.begun], "thinker")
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
            if any(step.kind in ("pose", "mouth") for step in show.steps):
                self.level()

    async def stride(self, show, actor, speed=steps.WALK_SPEED, **way):
        """One drive command of a walk that the app makes itself."""
        if self.stood_still():
            # The walk is no reason to act on old readings, and old readings are no reason to end the walk.
            self.release(show.peer)
            await self.device.ticked()
        cmd = Command(action="drive", epoch=show.epoch, stamp=time.monotonic(), speed=speed, **way)
        await self.perform(show.peer, cmd, actor=actor, show=show)

    async def step(self, show, step, actor):
        if step.kind == "wait":
            return await self.rest(show, step.seconds)
        if step.kind in TRIPS:
            return await self.trip(show, step, actor)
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
        await run()
        await self.rest(show, step.seconds + 0.1)
        if step.kind in ("seat", "move", "express"):
            await self.settle(
                show, {"sit": True, "stand": False}.get(step.name) if step.kind == "seat" else None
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
            if show.over:
                raise Refused(show.over)
            if self.epoch != show.epoch:
                raise Refused(self.pause_reason or "Controls changed")

    async def settle(self, show, sitting=None):
        for _ in range(125):
            idle = not self.busy and time.monotonic() >= self.effect_until
            if idle and self.device.idle():
                if sitting is None or self.device.policies.get("sitting") is sitting:
                    return
            await self.rest(show, 0.04)
        raise Refused("The duck did not settle in time")
