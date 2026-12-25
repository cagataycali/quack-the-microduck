import asyncio
import hashlib
import itertools
import json
import math
import re
import time
from dataclasses import dataclass, replace
from pathlib import Path

API_VERSION = 79
TRACKS = {
    p.stem: json.loads(p.read_text())["keyframes"]
    for p in sorted(Path(__file__).with_name("emotions").glob("*.json"))
}
SOUNDS = ("greet", "chirp", "coo", "inquire", "peck", "bwep", "wheee", "alarm")
LIGHTS = ("white", "red", "green", "blue", "yellow", "cyan", "magenta")
COMMIT = re.compile(r"/[0-9a-f]{40}/")
STAND = [0, -0.0873, -0.4579, -0.0049, 0.453, 0.3491, 0.3491, 0, 0, 0, 0, 0.0873, 0.4579, 0.0049, -0.453]
NEUTRAL = dict(neck_pitch=0, head_pitch=0, head_yaw=0, head_roll=0)
ZERO = dict(vx=0, vy=0, vyaw=0)
LEVEL = dict(z=0, roll=0, pitch=0)
# Seconds without a state frame before the robot counts as offline
STALE = 0.85
# How long a real duck may be silent before its link is given up and made anew, which takes seconds. Wi-Fi pauses for a
# second or two now and then. Driving stops after STALE all the same.
PAUSE = 5.0
# How long a duck that is reached over the internet may be silent, and an answer from it may take. Every two minutes a duck
# looks for its game controller for eight seconds, and on 2.4 GHz its Wi-Fi stands still meanwhile. Some more seconds go by
# until everything that waited has arrived. Connecting again would take even longer.
PATIENCE = 15.0


@dataclass(frozen=True)
class Game:
    label: str
    method: str
    block: str


GAMES = {
    "ball": Game("Ball game", "robot.soccer", "soccer"),
    "laser": Game("Laser chase", "robot.laserTrack", "laser"),
    "solo": Game("Wander", "robot.autonomous", "autonomous"),
    "theremin": Game("Theremin", "robot.theremin", "theremin"),
    "follow": Game("Follow me", "robot.follow", "follow"),
}

ROBOT_ONLY = {
    "chorale": "It is singing with other ducks. End that on the robot.",
}


@dataclass(frozen=True)
class Move:
    label: str
    seconds: float
    seated: bool = False
    about: str = ""
    source: str = ""
    trusted: bool = False
    travel: float | None = None
    height: float | None = None
    # It lay on the floor in its rehearsal, also when it got up again. That is told, and refuses nothing.
    tipped: bool = False


class Refused(Exception):
    pass


class Gone(Refused):
    pass


class Unsent(Refused):
    """Nothing of the message was kept, so whoever wrote it needs it back."""


def vector(values, length):
    return (
        isinstance(values, list)
        and len(values) == length
        and all(type(v) in (int, float) and abs(v) < 1e12 and math.isfinite(v) for v in values)
    )


def valid_state(state):
    if not isinstance(state, dict):
        return False
    move = state.get("move")
    if not isinstance(move, dict):
        return False

    limits = move.get("limited_by", [])
    return (
        vector(state.get("joints"), 15)
        and vector(state.get("head"), 4)
        and isinstance(state.get("safety"), dict)
        and isinstance(state.get("policy"), str)
        and vector(move.get("requested"), 3)
        and vector(move.get("applied"), 3)
        and isinstance(limits, list)
        and all(isinstance(reason, str) for reason in limits)
        and isinstance(state.get("loop"), dict)
    )


def rotate(q, v):
    w, x, y, z = q
    tx, ty, tz = 2 * (y * v[2] - z * v[1]), 2 * (z * v[0] - x * v[2]), 2 * (x * v[1] - y * v[0])
    return [
        v[0] + w * tx + y * tz - z * ty,
        v[1] + w * ty + z * tx - x * tz,
        v[2] + w * tz + x * ty - y * tx,
    ]


def spot(point, frame):
    if not vector(point, 2) or not vector(frame, 2) or min(frame) <= 0:
        return None
    return [round(point[0] / frame[0], 4), round(point[1] / frame[1], 4)]


def pressed(pad, report):
    kind = report.get("report")
    if kind == "attached":
        device = report["device"]
        return {
            "name": str(device["name"])[:60],
            "last": "",
            "held": [b["name"] for b in device.get("buttons", []) if b["pressed"]][:20],
            "axes": {a["name"]: a["value"] for a in device.get("axes", [])[:12]},
        }
    if kind == "detached":
        return None
    if kind != "frame":
        return pad
    pad = pad or {"name": "", "held": [], "axes": {}, "last": ""}
    held, axes, last = list(pad["held"]), dict(pad["axes"]), pad["last"]
    if report.get("after_drop") or report.get("socket_dropped"):
        pad = {**pad, "dropped": pad.get("dropped", 0) + (report.get("socket_dropped") or 1)}
        held, axes, last = [], {}, ""
    for event in report["events"]:
        name, value = str(event["name"])[:24], event["value"]
        if event["kind"] == 1:
            held = [key for key in held if key != name][:20] + ([name] if value else [])
            last = name if value else last
        elif event["kind"] == 3 and type(value) is int and (name in axes or len(axes) < 12):
            axes[name] = value
    return {**pad, "held": held, "axes": axes, "last": last}


def part(state, key):
    return block if isinstance(block := state.get(key), dict) else None


def beacon_id(serial):
    """The id a duck's Bluetooth beacon carries, derived from its serial exactly as the firmware does:
    the first four bytes of sha256(serial) as the seed, mixed down to sixteen bits."""
    seed = int.from_bytes(hashlib.sha256(serial.encode()).digest()[:4], "big")
    return (seed * 2_654_435_761 % 2**32) >> 16


class Device:
    def __init__(self):
        self.state = {}
        # The beacon id other ducks hear this one by, once the robot has said its serial.
        self.beacon: int | None = None
        self.policies = {}
        self.health = {}
        self.capabilities = {}
        self.skills = {}
        self.known: dict[str, Move] = {}
        self.version = {}
        self.error = "Awaiting a dashboard session"
        self.last_state = self.last_health = self.frame_time = -math.inf
        self.frame: bytes | None = None
        self.progress = {}
        self.unverified = set()
        self.revision = 0
        self.arrived = asyncio.Event()
        self.forget_link()

    def forget_link(self):
        self.switches = {}
        self.sights = {}
        self.loudness = None
        self.samples = {}
        # Called with (received, frame) for every decoded camera frame, at the camera's own rate.
        self.recorders = set()
        self.model = {}
        self.sensors = {}
        self.pad_imu = {}
        self.detectors = {}
        self.imu = None
        self.map = self.grid = self.depth = None
        self.pad = None
        self.beams = []
        self.trouble = {}
        self.wants = {}
        self.video, self.rotation = {}, 0
        self.tagged = None
        self.tag_error = False
        # Whether it is on another network, and reached over the internet.
        self.away = False

    async def read_skills(self):
        try:
            rows = (await self.ask("robot.skills", {})).get("skills")
        except Refused:
            return False
        if not isinstance(rows, list):
            return False
        self.skills = {
            row["name"]: row for row in rows if isinstance(row, dict) and isinstance(row.get("name"), str)
        }
        return True

    def locomotion(self):
        return self.policies.get("mode") or self.switches.get("mode")

    def sensor(self, view):
        stamp = self.samples.get(view)
        age = round(time.monotonic() - stamp, 2) if stamp else None
        stale = age is not None and age > 3
        seen = self.depths() if view == "depth" else getattr(self, view)
        return {
            "seen": None if stale else seen,
            "age": age,
            "info": self.sensors.get(view),
            "trouble": self.trouble.get(view) or ("No recent samples" if stale else None),
        }

    def diagnostics(self):
        data = {
            k: self.state[k]
            for k in (
                "t_ns",
                "imu",
                "hearing",
                "odom",
                "impact_guard",
                "frames",
                "skeleton",
                "soccer",
                "laser",
                "theremin",
                "follow",
                "chorale",
            )
            if self.state.get(k) is not None
        }
        if self.video.get("mono_ns") and self.video.get("real_ns") and data.get("t_ns"):
            data["sample_time_ms"] = (
                data["t_ns"] - self.video["mono_ns"] + self.video["real_ns"]
            ) // 1000000
        return {
            **data,
            "model": {k: v for k, v in self.model.items() if k != "tof_beams"},
            "camera": self.video,
            "detectors": self.detectors,
            "frame_age_ms": round((time.monotonic() - self.frame_time) * 1000) if self.frame else None,
        }

    def pad_report(self, report):
        kind = report.get("report")
        if kind == "imu_attached":
            device = report["device"]
            self.pad_imu = {k: device.get(k) for k in ("name", "accel_per_g", "gyro_per_dps")}
        elif kind == "imu_detached":
            self.pad_imu = {}
        elif kind == "imu":
            if report.get("samples"):
                self.pad_imu["sample"] = report["samples"][-1]
                self.pad_imu["dropped"] = self.pad_imu.get("dropped", 0) + report.get("socket_dropped", 0)
                self.samples["pad_imu"] = time.monotonic()
        else:
            self.pad = pressed(self.pad, report)
            self.samples["pad"] = time.monotonic()

    def update_progress(self, params):
        name = params.get("component")
        if not isinstance(name, str) or len(name) > 64:
            return
        if len(self.progress) >= 20 and name not in self.progress:
            self.progress.pop(next(iter(self.progress)))
        self.progress[name] = {**params, "received": time.time()}

    def update(self, state):
        if valid_state(state):
            if "limited_by" not in state["move"]:
                state = {**state, "move": {**state["move"], "limited_by": []}}
            self.state = state
            self.last_state = time.monotonic()
            self.arrived.set()

    def online(self):
        return time.monotonic() - self.last_state < STALE

    def silent(self):
        """It said nothing for so long that waiting any longer is no use."""
        return time.monotonic() - self.last_state > (PATIENCE if self.away else PAUSE)

    async def ticked(self, frames=2):
        """Wait for fresh state frames: proof that the robot's own loop has run since this call."""
        for _ in range(frames):
            self.arrived.clear()
            try:
                await asyncio.wait_for(self.arrived.wait(), STALE)
            except TimeoutError:
                raise Refused("The robot stopped sending telemetry") from None

    def observation(self, now, since=None):
        """Keep each reading with its own JPEG. Never roll a stream back to a late detection."""
        shot = self.snapshot()
        if shot and self.tagged:
            stamp, image, tags = self.tagged
            if (since is None or stamp >= since) and 0 <= now - stamp < 0.25:
                return stamp, image, tags
        return self.frame_time, shot, None

    def snapshot(self):
        if self.online() and time.monotonic() - self.frame_time < 1.5:
            return self.frame
        return None

    def clear(self):
        self.state, self.health, self.policies, self.capabilities, self.version = {}, {}, {}, {}, {}
        self.skills = {}
        self.forget_link()
        self.last_state = self.last_health = self.frame_time = -math.inf
        self.frame = None
        self.revision += 1

    def games(self):
        return [key for key, game in GAMES.items() if self.state.get(game.block) not in (None, False)]

    def play(self):
        state, told = self.state, {}
        if (ball := part(state, "soccer")) is not None:
            seen = part(ball, "ball") or {}
            at = spot(seen.get("px"), seen.get("frame")) if seen.get("seen") else None
            wide = (seen.get("frame") or [0])[0]
            told["ball"] = {
                "alone": bool(ball.get("autonomous")),
                "phase": ball.get("phase"),
                "at": at,
                "r": round(seen["radius_px"] / wide, 4) if at and seen.get("radius_px") else None,
                "target": ball.get("target_m"),
                "kicks": ball.get("kicks"),
                "camera": ball.get("camera"),
            }
        if (laser := part(state, "laser")) is not None:
            dot = part(laser, "dot") or {}
            told["laser"] = {
                "at": spot(dot.get("px"), dot.get("frame")) if dot.get("seen") else None,
                "target": laser.get("target_m"),
                "camera": laser.get("camera"),
            }
        if (theremin := part(state, "theremin")) is not None:
            told["theremin"] = {
                "hz": theremin.get("note_hz"),
                "hand": theremin.get("hand_range_m"),
                "note": theremin.get("sensor"),
            }
        if state.get("autonomous"):
            told["solo"] = {}
        if (follow := part(state, "follow")) is not None:
            told["follow"] = {
                "target": follow.get("target_m"),
                "what": follow.get("target"),
                "camera": follow.get("camera"),
            }
        if (chorale := part(state, "chorale")) is not None:
            told["chorale"] = {"part": chorale.get("part"), "voices": chorale.get("voices")}
        return told

    def own_beacon(self):
        """The beacon id other ducks hear this one by: as the robot says it, from firmware API 93,
        else worked out from its serial."""
        said = self.state.get("beacon_id")
        return said if isinstance(said, int) and not isinstance(said, bool) else self.beacon

    def nearby(self):
        """The other ducks this one hears over Bluetooth, loudest first: firmware API 91 lists them in
        `robot.state` as `ducks`, with their beacon id and signal strength in dBm. Older firmware lists
        nobody."""
        return [
            {
                "id": duck["id"],
                "rssi": duck.get("rssi") if isinstance(duck.get("rssi"), int) else None,
                "age": duck.get("age_ms"),
                "singing": bool(duck.get("singing")),
            }
            for duck in self.state.get("ducks") or []
            if isinstance(duck, dict) and isinstance(duck.get("id"), int)
        ]

    def boxes(self):
        now = time.monotonic()
        return [box for at, found in self.sights.values() if now - at < 1.5 for box in found]

    def zones(self):
        """The zones of the distance sensor as the duck sees them: from the upper left, row by row."""
        frame = self.depth or {}
        rows, cols, values = frame.get("rows"), frame.get("cols"), frame.get("distance_mm")
        if type(rows) is not int or type(cols) is not int or not vector(values, rows * cols) or not values:
            return []
        order = list(range(len(values)))
        if len(self.beams) == len(values) and all(vector(beam, 3) for beam in self.beams):
            order.sort(key=lambda i: -self.beams[i][2])
            order = [
                i
                for r in range(rows)
                for i in sorted(order[r * cols : (r + 1) * cols], key=lambda i: -self.beams[i][1])
            ]
        return order

    def depths(self):
        if not (order := self.zones()):
            return None
        rows, cols = self.depth["rows"], self.depth["cols"]
        values, status = self.depth["distance_mm"], self.depth.get("status") or []
        good = [
            values[i] if values[i] > 0 and (len(status) <= i or status[i] in (5, 9)) else None
            for i in order
        ]
        return {"rows": rows, "cols": cols, "mm": good}

    def watch(self, view):
        self.wants[view] = time.monotonic() + 2

    def watched(self, view):
        return self.wants.get(view, 0) > time.monotonic()

    def expressions(self):
        names = self.capabilities.get("skills", [])
        moves = self.policies.get("skills", [])
        if not isinstance(names, list) or not isinstance(moves, list):
            return []
        return [name for name in TRACKS if name in names and name not in moves]

    def moves(self):
        names = self.policies.get("skills", [])
        names = (
            [n for n in names if isinstance(n, str) and n != "sit_toggle"]
            if isinstance(names, list)
            else []
        )
        if self.capabilities.get("ground_pick") and "ground_pick" not in names:
            names.append("ground_pick")

        learned = {name: at for at, name in enumerate(self.known)}
        names.sort(key=lambda name: -learned.get(name, -1))
        return {name: self.move(name) for name in names}

    def added(self, name):
        """Whether somebody put this move on the robot, so that it can go again. The rest came with its software."""
        return (self.skills.get(name) or {}).get("overridden") is True

    def move(self, name):
        known, skill = self.known.get(name), self.skills.get(name) or {}
        failed = bool(skill.get("error"))
        if failed:
            known, skill = None, {}
        if name in self.unverified:
            known = None
        path = skill.get("path") if isinstance(skill.get("path"), str) else ""
        # The robot keeps each version in a folder with the name of its commit.
        if known and COMMIT.search(path) and known.source.split("@")[-1] not in path:
            known = None
        seconds, unwind = (
            v if type(v) in (int, float) and 0 <= v <= 60 else 0
            for v in (skill.get("duration"), skill.get("unwind_s"))
        )
        words = " ".join(name.replace("-", " ").replace("_", " ").split())
        return replace(
            known
            or Move(
                "",
                4.0,
                trusted=not (failed or name in self.unverified or self.added(name)),
            ),
            label=words[:1].upper() + words[1:],
            seconds=seconds + unwind or (known.seconds if known else 4.0),
            seated=known.seated if known and not skill else skill.get("entry_pose") == "seated",
        )

    def idle(self):
        return (
            self.state.get("policy") in ("stand", "walk", "sit")
            and self.state["safety"].get("fallen") is False
        )


class Rpc:
    def __init__(self, device: Device, channel, imu_only=False):
        self.imu_only = imu_only
        self.device, self.channel = device, channel
        self.pending = {}
        self.ids = itertools.count(1)
        self.updates = None
        self.closed = False

    def send(self, method, params, key=None):
        packet = {"jsonrpc": "2.0", "method": method, "params": params}
        if key is not None:
            packet["id"] = key
        if self.channel.readyState != "open":
            raise Refused("Robot channel closed")
        if method != "robot.stop" and self.channel.bufferedAmount > 8192:
            raise Refused("Robot connection is congested")
        try:
            self.channel.send(json.dumps(packet, allow_nan=False))
        except Exception:
            raise Refused("Robot connection interrupted") from None

    async def call(self, method, params=None, timeout=2, shape=dict):
        key = next(self.ids)
        if self.device.away:
            timeout = max(timeout, PATIENCE)
        future = asyncio.get_running_loop().create_future()
        self.pending[key] = future
        try:
            self.send(method, params or {}, key)
            result = await asyncio.wait_for(future, timeout)
            if not isinstance(result, shape):
                raise Refused("Unexpected response from robot")
            return result
        except TimeoutError:
            raise Refused(f"No acknowledgement for {method}") from None
        finally:
            self.pending.pop(key, None)

    def subscribe_updates(self):
        if self.updates is None:
            key = next(self.ids)
            self.send("update.subscribe", {}, key)
            self.updates = key

    def receive(self, raw):
        # A last message on its way must not bring a duck back that has just gone.
        if self.closed:
            return
        try:
            msg = json.loads(raw, parse_constant=lambda _: None)
            if not isinstance(msg, dict):
                return
            if self.imu_only and msg.get("method") not in (None, "head_imu.frame"):
                return
            if msg.get("method") == "robot.state":
                self.device.update(msg.get("params"))
                return
            if isinstance(msg.get("method"), str):
                if isinstance(msg.get("params"), dict):
                    self.told(msg["method"], msg["params"])
                return
            key = msg.get("id")
            if type(key) is not int:
                return
            if key == self.updates:
                if "error" in msg:
                    self.device.trouble["updates"] = str(
                        msg["error"].get("message", "Progress unavailable")
                    )[:200]
                return
            pending = self.pending.get(key)
            if pending is None or pending.done():
                return
            result = msg.get("result")
            if "error" in msg:
                error = msg["error"] or {}
                pending.set_exception(Refused(str(error.get("message", "Robot refused the call"))[:200]))
            elif isinstance(result, dict) and result.get("accepted") is False:
                why = result.get("reason") or result.get("unavailable") or "Command refused"
                pending.set_exception(Refused(str(why)[:200]))
            else:
                pending.set_result(result)
        except (TypeError, ValueError, KeyError, AttributeError, OverflowError):
            return

    def told(self, method, params):
        device = self.device
        if method == "update.progress":
            device.update_progress(params)
        elif method == "media.video":
            rotation = params.get("rotate")
            if type(rotation) is int and rotation % 90 == 0:
                device.video.update(params)
                device.rotation = rotation % 360
        elif method == "media.detections":
            size = [params.get("width"), params.get("height")]
            found = []
            for box in (params.get("boxes") or [])[:20]:
                a = spot([box.get("x0"), box.get("y0")], size)
                b = spot([box.get("x1"), box.get("y1")], size)
                if a and b:
                    found.append(
                        {
                            "label": str(box.get("label") or params.get("source"))[:24],
                            "box": a + b,
                            "score": round(float(box.get("score") or 0), 2),
                        }
                    )
            source = str(params.get("source"))[:24]
            device.detectors[source] = {k: params[k] for k in ("took_ms", "t_ns") if k in params}
            device.sights[source] = (time.monotonic(), found)
        elif method == "map.state":
            device.samples["map"] = time.monotonic()
            device.map = params
        elif method == "tof.frame":
            device.samples["depth"] = time.monotonic()
            device.sensors.setdefault("depth", {}).update(
                {k: params[k] for k in ("seq", "t_ns", "rows", "cols") if k in params}
            )
            device.depth = params
        elif method == "head_imu.frame":
            device.samples["imu"] = time.monotonic()
            device.imu = params
        elif method == "pad.report":
            device.pad_report(params)

    def close(self):
        self.closed = True
        for pending in self.pending.values():
            if not pending.done():
                pending.set_exception(Gone("Lost control channel"))
        self.pending.clear()
