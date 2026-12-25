import asyncio
import bisect
import math
import time

from . import steps
from .playroom import LENS, VIEW, ZONES, Playroom, toward, walk_to
from .protocol import API_VERSION, LEVEL, NEUTRAL, STAND, TRACKS, ZERO, Device, Refused

ONLY_REAL = "Only a real duck has this"
FOV = math.tan(math.radians(65) / 2)
PICTURE = [640, 480]
# The head ToF's zones as robot.model gives them: unit directions in the sensor frame (+x along the optical
# axis, +y left, +z up), row 0 the top and column 0 the sensor's left, as Playroom.depth draws them.
BEAMS = [
    [math.cos(down) * math.cos(side), math.cos(down) * math.sin(side), -math.sin(down)]
    for row in range(ZONES)
    for col in range(ZONES)
    for down, side in [(((row + 0.5) / ZONES - 0.5) * VIEW, -((col + 0.5) / ZONES - 0.5) * VIEW)]
]


def tof_facing(yaw, pitch):
    """The ToF's orientation in the trunk frame, scalar first: the head's yaw, then its pitch down."""
    c1, s1, c2, s2 = math.cos(yaw / 2), math.sin(yaw / 2), math.cos(pitch / 2), math.sin(pitch / 2)
    return [c1 * c2, -s1 * s2, c1 * s2, s1 * c2]


def emotion(name: str, elapsed: float):
    keys = TRACKS[name]
    index = bisect.bisect_left(keys, elapsed, key=lambda k: k["t"])
    if index >= len(keys):
        return None
    a, b = keys[max(0, index - 1)], keys[index]
    t = (elapsed - a["t"]) / (b["t"] - a["t"]) if index else 0
    return {
        k: a.get(k, 0) * (1 - t) + b.get(k, 0) * t
        for k in ("neck", "head_pitch", "head_yaw", "head_roll", "mouth", "body_pitch")
    }


def heading_of(q):
    w, x, y, z = q
    return math.atan2(2 * (w * z + x * y), 1 - 2 * (y * y + z * z))


def turned(q, yaw):
    c, s = math.cos(yaw / 2), math.sin(yaw / 2)
    w, x, y, z = q
    return [c * w - s * z, c * x - s * y, c * y + s * x, c * z + s * w]


UPRIGHT = [1.0, 0.0, 0.0, 0.0]


class Simulator(Device):
    def __init__(self):
        super().__init__()
        self.version = {"api_version": API_VERSION, "daemon_version": "simulator"}
        self.capabilities = {"accepted": True, "skills": list(TRACKS), "sitstand": "sim"}
        self.policies = {"mode": "walk", "enabled": True, "homed": True, "sitting": False, "skills": []}
        self.health = {
            "healthy": True,
            "battery": {"volts": 8.04, "percent": 86},
            "motors": {"max_c": 32},
            "cpu_temp_c": 41,
        }
        self.start = time.monotonic()
        self.head, self.twist = NEUTRAL.copy(), ZERO.copy()
        self.playing, self.began = "", 0
        self.pose = [0.0, 0.0, 0.0]
        self.sound_at = self.drive_at = -math.inf
        self.targets = STAND.copy()
        self.seat = 0.0
        self.phase = 0.0
        self.runs = {}
        self.base = (0.0, 0.0, 0.0)
        self.body, self.height = UPRIGHT, None
        self.room = Playroom()
        self.on = {}
        self.level, self.beak = LEVEL, 0.0
        self.loudness, self.switches = 70, {"mode": "walk", "flashlight": False}
        self.life = {
            "powered_s": 0.0,
            "walking_s": 0.0,
            "standing_s": 0.0,
            "sitting_s": 0.0,
            "theremin_s": 0.0,
            "distance_m": 0.0,
            "turned_rad": 0.0,
            "boots": 1,
            "sit_downs": 0,
            "stand_ups": 0,
            "skills": {},
            "tallies": {"sounds": 0, "flashlight_s": 0.0},
        }
        self.opened = int(time.time())
        self.model = {"trunk_height_m": LENS, "tof_beams": BEAMS}
        self.beams = BEAMS
        self.tick(self.start, 0)

    def learn(self, name, move, run):
        frames, last = run["frames"], run["frames"][-1]
        end = run["handover"]
        while end < len(frames) - 1 and max(abs(a - b) for a, b in zip(frames[end], last)) > 0.03:
            end += 1
        self.known[name], self.runs[name] = move, frames[: end + 1]
        self.policies = {**self.policies, "skills": list(self.known)}

    def forget(self, name):
        self.known.pop(name, None)
        self.runs.pop(name, None)
        self.policies = {**self.policies, "skills": list(self.known)}

    def idle(self):
        return not self.playing

    def drive(self, params):
        self.twist, self.drive_at = params, time.monotonic()

    def tell(self, method, params):
        if method == "robot.pose":
            self.level = {key: params[key] for key in LEVEL} if params["active"] else LEVEL
        elif method == "robot.mouth":
            self.beak = params["open"]
        else:
            raise Refused("The simulator does not know this command")

    async def command(self, method, params):
        if method == "robot.stop":
            self.drive(ZERO.copy())
            self.finish()
        elif method == "robot.head":
            self.head = params
        elif method in ("robot.pose", "robot.mouth"):
            self.tell(method, params)
        elif method == "robot.sound":
            if params.get("hold") is not False:
                fresh = time.monotonic() - self.sound_at > 0.6
                self.sound_at = time.monotonic()
                self.life["tallies"]["sounds"] += fresh or "hold" not in params
        elif method == "robot.flashlight":
            self.switches = {**self.switches, "flashlight": params["on"]}
        elif method == "robot.follow":
            raise Refused("A simulated duck has no camera to follow you with")
        elif method in self.switch_of:
            self.play_game(self.switch_of[method], params)
        elif method == "robot.do":
            if params["skill"] == "sit_toggle":
                down = self.policies["sitting"] = not self.policies["sitting"]
                self.life["sit_downs" if down else "stand_ups"] += 1
            else:
                self.finish()
                self.playing, self.began = params["skill"], time.monotonic()
                self.base = tuple(self.pose)
                self.life["skills"][self.playing] = self.life["skills"].get(self.playing, 0) + 1
        elif method == "photo.take":
            raise Refused("A simulated duck has no camera of its own")
        else:
            raise Refused("The simulator does not know this command")
        return {"accepted": True}

    switch_of = {
        "robot.soccer": "soccer",
        "robot.laserTrack": "laser",
        "robot.autonomous": "autonomous",
        "robot.theremin": "theremin",
    }

    def play_game(self, name, params):
        if not params["active"]:
            self.on.pop(name, None)
            self.head = NEUTRAL.copy()
            return
        if name in ("soccer", "laser"):
            self.on.pop("laser" if name == "soccer" else "soccer", None)
        self.on[name] = {**params, "since": time.monotonic()}
        self.room.kicks = 0

    async def ask(self, method, params, timeout=5, shape=dict):
        if method == "robot.setVolume":
            self.loudness = params["volume"]
            return {"volume": self.loudness, "applies": True}
        if method == "robot.vetbook":
            return {"schema": 1, "opened": self.opened, "life": self.life, "motors": [], "events": []}
        if method == "robot.health":
            return self.health
        if method == "map.wipe":
            gone = len(self.room.stops)
            self.room.wipe()
            return {"keyframes": gone}
        if method == "map.grid":
            return self.room.grid(self.pose)
        raise Refused(ONLY_REAL)

    async def aim(self, x, y, aspect):
        yaw = self.head["head_yaw"] - math.atan(x * FOV * aspect)
        pitch = self.head["head_pitch"] + math.atan(y * FOV)
        limits = [[math.radians(v) for v in steps.REACH[key]] for key in ("yaw", "pitch")]
        kept = [max(low, min(high, angle)) for angle, (low, high) in zip((yaw, pitch), limits)]
        self.head = {**self.head, "head_yaw": kept[0], "head_pitch": kept[1]}
        return "Looking there" if kept == [yaw, pitch] else "Looking as far that way as the head turns"

    def games_now(self, now, dt, standing):
        told, twist, gaze, beak = {}, None, None, None
        by_hand = now - self.drive_at <= 0.35 and any(self.twist.values())
        if "soccer" in self.on and not self.on["soccer"]["autonomous"]:
            told["soccer"] = {"autonomous": False, "phase": "manual", "camera": "off", "kicks": 0}
        elif "soccer" in self.on:
            kicks = self.room.kicks
            twist, near = self.room.play_ball(now, self.pose)
            if self.room.kicks > kicks:
                skills = self.life["skills"]
                skills["kick"] = skills.get("kick", 0) + self.room.kicks - kicks
            if not standing:
                twist = None
            ahead, left = toward(self.pose, *self.room.ball)
            gaze = math.atan2(left, ahead), math.atan2(0.17, max(0.08, near))
            told["soccer"] = {
                "autonomous": True,
                "phase": self.room.phase,
                "camera": "simulated",
                "ball": self.seen(gaze, 0.03 / max(near, 0.1)),
                "target_m": [round(ahead, 2), round(left, 2)],
                "kicks": self.room.kicks,
            }
        elif "laser" in self.on:
            ahead, left = toward(self.pose, *self.room.dot)
            near = math.hypot(ahead, left)
            twist = walk_to(ahead, left, 0.2)
            gaze = math.atan2(left, ahead), math.atan2(0.2, max(0.08, near))
            told["laser"] = {
                "camera": "simulated",
                "dot": self.seen(gaze, 0.004),
                "target_m": [round(ahead, 2), round(left, 2)],
            }
        elif "autonomous" in self.on:
            twist = self.room.stroll(now, self.pose)
            gaze = 0.5 * math.sin(now * 0.7), 0.12 * math.sin(now * 0.43)
        if "autonomous" in self.on:
            told["autonomous"] = True
        if "theremin" in self.on:
            hand = 0.21 + 0.13 * math.sin(now * 1.1) * math.sin(now * 0.37)
            beak = (0.34 - hand) / 0.26
            told["theremin"] = {
                "hand_range_m": round(hand, 3),
                "note_hz": round(220 * 2 ** (2 * beak), 1),
                "mouth": beak,
                "sensor": "simulated hand",
            }
            twist = None
        return None if by_hand or not standing else twist, gaze, beak, told

    def seen(self, way, size):
        right = -math.tan(max(-1.4, min(1.4, way[0] - self.head["head_yaw"])))
        down = math.tan(max(-1.4, min(1.4, way[1] - self.head["head_pitch"])))
        wide, tall = PICTURE
        at = [wide / 2 + right * tall / 2 / FOV, tall / 2 + down * tall / 2 / FOV]
        if not (0 <= at[0] <= wide and 0 <= at[1] <= tall):
            return {"seen": False}
        return {"seen": True, "px": at, "frame": PICTURE, "radius_px": size * tall / 2 / FOV}

    def finish(self):
        turn = heading_of(self.body)
        self.pose[2] += turn
        self.body = turned(self.body, -turn)
        self.playing = ""

    def tick(self, now, dt):
        elapsed = now - self.start
        frame = moving = None
        if self.playing in self.runs:
            at, run = round((now - self.began) * 50), self.runs[self.playing]
            moving = run[at] if at < len(run) else None
        elif self.playing:
            frame = emotion(self.playing, now - self.began)
            if any(key.get("skill") for key in TRACKS[self.playing]):
                self.policies["sitting"] = True
        if self.playing and not (frame or moving):
            self.finish()
        sitting = self.policies["sitting"]
        self.seat += (int(sitting) - self.seat) * min(1.0, dt * 5)
        if now - self.drive_at > 0.35:
            self.twist = ZERO.copy()
        wish, look, beak, told = self.games_now(now, dt, not sitting and not frame and not moving)
        if look:
            ease = min(1, dt * 6)
            for joint, angle, key in (("head_yaw", look[0], "yaw"), ("head_pitch", look[1], "pitch")):
                low, high = (math.radians(v) for v in steps.REACH[key])
                self.head = {
                    **self.head,
                    joint: self.head[joint] + (max(low, min(high, angle)) - self.head[joint]) * ease,
                }
        requested = [(wish or self.twist)[k] for k in ZERO]
        applied = [0, 0, 0] if sitting or frame or moving else requested
        vx, vy, yaw = applied
        heading = self.pose[2]
        self.pose[0] += dt * (math.cos(heading) * vx - math.sin(heading) * vy)
        self.pose[1] += dt * (math.sin(heading) * vx + math.cos(heading) * vy)
        if moving:
            x, y, yaw0 = self.base
            self.pose[0] = x + math.cos(yaw0) * moving[0] - math.sin(yaw0) * moving[1]
            self.pose[1] = y + math.sin(yaw0) * moving[0] + math.cos(yaw0) * moving[1]

        self.pose[0] = max(-1.82, min(1.82, self.pose[0]))
        self.pose[1] = max(-1.82, min(1.82, self.pose[1]))
        self.pose[2] += dt * yaw
        self.room.step(now, dt, self.pose, math.hypot(vx, vy))
        busy = min(1, math.hypot(vx, vy) * 6 + abs(yaw) * 0.55)
        self.phase += dt * (8 + 7 * busy)
        stride = math.sin(self.phase)
        joints = STAND.copy()
        for side, base in [(1, 0), (-1, 10)]:
            lift = max(0, side * math.cos(self.phase)) * busy
            travel = (vx + yaw * 0.045 * side) * stride
            joints[base] += yaw * stride * 0.13
            joints[base + 1] += (vy * stride + busy * math.sin(self.phase) * 0.055) * side
            joints[base + 2] += travel * 1.5 + side * (0.24 * self.seat + 0.35 * lift)
            joints[base + 3] += side * (1.47 * self.seat + 0.58 * lift)
            joints[base + 4] += side * (0.1 * self.seat + 0.23 * lift) - travel * 1.5
        gaze = [self.head[k] for k in NEUTRAL]
        mouth = max(self.beak, beak or 0, 1 - (now - self.sound_at) * 2.5, 0)
        level = LEVEL if sitting or busy else self.level
        dip = -14 * level["z"]
        for side, base in [(1, 0), (-1, 10)]:
            joints[base + 2] += side * 0.5 * dip
            joints[base + 3] += side * dip
            joints[base + 4] += side * 0.5 * dip
        half = level["roll"] / 2, level["pitch"] / 2
        wanted, height = (
            [
                math.cos(half[0]) * math.cos(half[1]),
                math.sin(half[0]) * math.cos(half[1]),
                math.cos(half[0]) * math.sin(half[1]),
                math.sin(half[0]) * math.sin(half[1]),
            ],
            None,
        )
        if frame:
            gaze = [frame[k] for k in ("neck", "head_pitch", "head_yaw", "head_roll")]
            mouth = frame["mouth"]
            wanted = [math.cos(frame["body_pitch"] / 2), 0.0, math.sin(frame["body_pitch"] / 2), 0.0]
        if moving:
            self.body, height = moving[3:7], moving[2]
        else:
            mixed = [a + (b - a) * min(1, dt * 14) for a, b in zip(self.body, wanted)]
            size = math.sqrt(sum(v * v for v in mixed)) or 1
            self.body = [v / size for v in mixed]
        joints[5] += gaze[0] + self.seat * 0.23 + 0.012 * math.sin(elapsed * 2.4)
        joints[6] += gaze[1] + 0.2 * self.seat + 0.012 * math.sin(elapsed * 2.4)
        joints[7:10] = [gaze[2], gaze[3], math.radians(30) * mouth]
        if moving:
            joints = list(moving[7:])
            # As on the robot, the beak goes where it is told during a move.
            if self.beak:
                joints[9] = max(joints[9], math.radians(30) * self.beak)
        self.targets = (
            joints if moving else [a + (b - a) * min(1, dt * 21) for a, b in zip(self.targets, joints)]
        )
        self.update(
            {
                "t": elapsed,
                "head": gaze,
                "joints": self.targets,
                "targets": joints,
                "policy": self.playing or ("sit" if sitting else "walk" if busy else "stand"),
                "safety": {"fallen": False, "picked_up": False, "limp": False, "gravity": [0, 0, -1]},
                "loop": {"hz": 50, "missed": 0},
                "move": {"applied": applied, "requested": requested, "limited_by": []},
                "sim_pose": self.pose.copy(),
                "odom": {"position": [self.pose[0], self.pose[1], LENS], "yaw": self.pose[2]},
                "frames": {
                    "tof": {
                        "pos": [0.0, 0.0, 0.0],
                        "quat": tof_facing(self.head["head_yaw"], self.head["head_pitch"]),
                    }
                },
                "sim_body": [height, *self.body],
                "sim_room": [*self.room.ball, *self.room.dot],
                **told,
            }
        )
        self.keep_book(dt, sitting, busy, vx, vy, yaw)
        self.sense(now, dt, bool(busy or moving or frame))
        self.last_health = now
        self.health["cpu_temp_c"] = round(41 + 0.8 * math.sin(elapsed / 4) + busy * 2, 1)
        self.health["motors"]["max_c"] = round(32 + 0.5 * math.sin(elapsed / 6) + busy, 1)

    def keep_book(self, dt, sitting, busy, vx, vy, yaw):
        life = self.life
        life["powered_s"] += dt
        life["sitting_s" if sitting else "walking_s" if busy else "standing_s"] += dt
        life["distance_m"] += math.hypot(vx, vy) * dt
        life["turned_rad"] += abs(yaw) * dt
        if "theremin" in self.on:
            life["theremin_s"] += dt
        if self.switches["flashlight"]:
            life["tallies"]["flashlight_s"] += dt

    def sense(self, now, dt, moving):
        yaw, pitch = self.head["head_yaw"], self.head["head_pitch"]
        collecting = self.room.survey(dt, self.pose, yaw, moving)
        if self.watched("map"):
            self.samples["map"] = now
            self.map = {
                "pose": dict(zip(("x", "y", "yaw"), self.pose)),
                "collecting": collecting,
                "keyframes": len(self.room.stops),
            }
            if self.grid is None or len(self.grid["keyframes"]) != len(self.room.stops):
                self.grid = self.room.grid(self.pose)
        if self.watched("depth") and now - self.ranged > 1 / 15:
            self.ranged = self.samples["depth"] = now
            self.depth = {
                "rows": ZONES,
                "cols": ZONES,
                "distance_mm": self.room.depth(self.pose, yaw, pitch),
                "status": [],
            }

    ranged = -math.inf

    async def run(self):
        last = time.monotonic()
        while True:
            now = time.monotonic()
            self.tick(now, min(0.1, now - last))
            last = now
            await asyncio.sleep(0.02)
