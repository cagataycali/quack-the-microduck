import asyncio
import contextlib
import json
import logging
import math
import re
import secrets
import shutil
import sqlite3
import time
from collections import deque
from contextvars import ContextVar
from dataclasses import dataclass, field

from . import navigate
from .conversation import SECRET
from .footage import Footage
from .protocol import vector

FPS = 10
TAIL = 1.0
SEGMENT = 120
RESERVE = 1 << 30
MAX_PENDING = 512
FIELDS = {
    "drive": "x y turn speed camera",
    "head": "yaw pitch roll neck alpha",
    "aim": "x y aspect",
    "pose": "height roll pitch",
    "mouth": "level points",
    "express": "name",
    "sound": "name on",
    "light": "name level on",
    "play": "name on alone",
    "seat": "name",
    "move": "name command",
    "combo": "steps",
    "photo": "",
    "volume": "level",
}
SCHEMA = """
PRAGMA journal_mode=WAL;
CREATE TABLE IF NOT EXISTS runs (
    id TEXT PRIMARY KEY, group_id TEXT, duck TEXT, mode TEXT, source TEXT,
    ts REAL, task TEXT, model TEXT, reply TEXT DEFAULT '',
    status TEXT DEFAULT 'active', frames INTEGER DEFAULT 0, images INTEGER DEFAULT 0,
    seconds REAL DEFAULT 0, outcome TEXT DEFAULT 'unrated', note TEXT DEFAULT '',
    setup TEXT DEFAULT '{}', title TEXT DEFAULT '', prompt TEXT DEFAULT '', footage TEXT DEFAULT '{}'
);
CREATE INDEX IF NOT EXISTS recent ON runs(ts DESC);
CREATE TABLE IF NOT EXISTS samples (
    run TEXT REFERENCES runs ON DELETE CASCADE, i INTEGER, data TEXT, jpeg BLOB,
    PRIMARY KEY (run,i)
) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS events (
    run TEXT REFERENCES runs ON DELETE CASCADE, data TEXT
);
CREATE INDEX IF NOT EXISTS timeline ON events(run);
UPDATE runs SET status='interrupted' WHERE status='active';
"""
# Columns newer than the first dataset, added to an older runs.db when the dashboard starts.
ADDED = {"setup": "{}", "title": "", "prompt": "", "footage": "{}"}
# What exports and syncs share, each on unless the owner turns it off.
SHARED = ("camera", "audio", "text")
HEAD_IMU = ("t_ns", "gyro", "accel", "quat")
trace = ContextVar("trace", default=None)
origin = ContextVar("origin", default=None)


def identifier():
    return secrets.token_hex(12)


def public_text(text):
    if (
        not isinstance(text, str)
        or SECRET.search(text)
        or re.search(r"md1:|sk-|bearer\s|https?://|[\w+-]{40,}", text, re.I)
    ):
        return ""
    return text.strip()


@dataclass
class Turn:
    prompt: str
    model: str
    group: str = field(default_factory=identifier)
    runs: list = field(default_factory=list)
    # What the agent said and reasoned, message by message, before the actions that follow.
    thoughts: list = field(default_factory=list)

    def think(self, said="", reasoning=""):
        said, reasoning = public_text(said), public_text(reasoning)
        if said or reasoning:
            self.thoughts.append((said, reasoning))

    def finish(self, reply):
        for dataset, key in self.runs:
            dataset.queue("UPDATE runs SET reply=? WHERE id=?", public_text(reply), key)


@contextlib.contextmanager
def action_source(channel, tool="", turn=None):
    call = identifier()
    token = origin.set((channel, tool, turn, turn.group if turn else call, call))
    try:
        yield call
    finally:
        origin.reset(token)


def connect(path):
    db = sqlite3.connect(path, timeout=2)
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA foreign_keys=ON")
    return db


def initialize(path):
    with contextlib.closing(connect(path)) as db:
        db.executescript(SCHEMA)
        have = {row[1] for row in db.execute("PRAGMA table_info(runs)")}
        for column, default in ADDED.items():
            if column not in have:
                db.execute(f"ALTER TABLE runs ADD COLUMN {column} TEXT DEFAULT '{default}'")
        db.commit()


def finite(value):
    """Telemetry made safe for strict JSON: non-finite numbers become null."""
    if isinstance(value, float):
        return value if math.isfinite(value) else None
    if isinstance(value, dict):
        return {k: finite(v) for k, v in value.items()}
    if isinstance(value, list | tuple):
        return [finite(v) for v in value]
    return value


def fresh(device, view, now, within=0.5):
    return now - device.samples.get(view, -math.inf) <= within


def setup(device):
    """What a run needs once to read its sensors: camera calibration, sensor geometry and joint order."""
    return finite(
        {
            "camera": {k: v for k, v in device.video.items() if k not in ("mono_ns", "real_ns")},
            "model": device.model,
            "depth": device.sensors.get("depth"),
            "head_imu": device.sensors.get("imu"),
        }
    )


def encode(value):
    return json.dumps(value, ensure_ascii=False, allow_nan=False, separators=(",", ":"))


def flush(path, pending):
    if shutil.disk_usage(path.parent).free < RESERVE:
        raise OSError("Low disk space")
    with contextlib.closing(connect(path)) as db, db:
        for sql, args in pending:
            db.execute(sql, tuple(encode(x) if isinstance(x, dict) else x for x in args))


class Dataset:
    def __init__(self, fleet):
        self.fleet = fleet
        self.path = fleet.cfg.folder / "runs.db"
        self.footage = fleet.cfg.folder / "footage"
        self.enabled = fleet.store.get("runs", "on") == "on"
        # Runs record everything. These choose what exports and syncs share for training, all by default.
        self.share = {kind for kind in SHARED if fleet.store.get("run_" + kind, "on") == "on"}
        # The audio bridges, once agents are ready, to record each run's sound.
        self.devices = None
        self.finishing = set()
        self.pending = []
        self.worker = None
        self.error = ""
        self.ready = False
        self.wake = asyncio.Event()
        self.closed = False

    def start(self):
        try:
            initialize(self.path)
            self.ready = True
        except sqlite3.Error:
            self.fail()
        self.worker = asyncio.create_task(self.write())

    def configure(self, enabled, camera, audio, text):
        shared = {"camera": camera, "audio": audio, "text": text}
        for key, value in (("runs", enabled), *(("run_" + k, v) for k, v in shared.items())):
            self.fleet.store.put(key, "on" if value else "off")
        self.enabled = enabled
        self.share = {k for k, v in shared.items() if v}
        if not enabled:
            for control in self.fleet.controls:
                control.capture.end("paused")

    def fail(self):
        logging.getLogger(__name__).error("Run recording paused. Check disk space and dataset storage.")
        self.error = "Recording paused. Check storage and restart the dashboard."
        self.pending.clear()
        for control in self.fleet.controls:
            if control.capture:
                control.capture.key = ""

    def queue(self, sql, *args):
        if self.error or self.closed:
            return
        if len(self.pending) >= MAX_PENDING:
            self.fail()
            return
        self.pending.append((sql, args))
        self.wake.set()

    async def write(self):
        while not self.closed or self.pending:
            await self.wake.wait()
            if not self.closed:
                await asyncio.sleep(0.2)
            self.wake.clear()
            if self.pending:
                batch, self.pending = self.pending, []
                try:
                    await asyncio.to_thread(flush, self.path, batch)
                except (sqlite3.Error, ValueError, TypeError, OSError):
                    self.fail()

    def finish(self, key, footage, reason):
        """Close a run once its video and sound are complete, so nothing lists a run with half a file."""

        async def close():
            info = await asyncio.to_thread(footage.close)
            self.queue("UPDATE runs SET footage=?,status=? WHERE id=?", info, reason, key)

        task = asyncio.create_task(close())
        self.finishing.add(task)
        task.add_done_callback(self.finishing.discard)

    def microphone(self, slug):
        return self.devices.links.get(slug) if self.devices else None

    async def close(self):
        while self.finishing:
            # Gathering finished tasks does not yield, so their own callbacks cannot empty the set here.
            closing = list(self.finishing)
            await asyncio.gather(*closing, return_exceptions=True)
            self.finishing.difference_update(closing)
        self.closed = True
        self.wake.set()
        if self.worker:
            await self.worker


class Capture:
    def __init__(self, dataset, control):
        self.dataset, self.control = dataset, control
        self.key = ""
        # The Record button's take, and the group its dataset runs share.
        self.take, self.take_group = None, ""
        self.footage = self.heard = None
        # The last pictures, also of the run before, and the one that Locate Anything answered about last.
        self.pictures, self.found_time = deque(maxlen=20 * FPS), None
        self.chores = set()

    def begin(self, now, source, group, task, turn, title="", prompt=""):
        self.key, self.group = identifier(), group
        self.source, self.task, self.turn = source, task, turn
        self.title, self.prompt = title or task, prompt
        self.began = self.last = self.due = now
        self.image_time, self.image_index = None, None
        self.count = 0
        self.calls = set()
        self.thought_at = 0
        self.where = navigate.Where(self.control.device)
        cfg = self.control.cfg
        self.dataset.queue(
            "INSERT INTO runs(id,group_id,duck,mode,source,ts,task,model,setup,title,prompt) "
            "VALUES(?,?,?,?,?,?,?,?,?,?,?)",
            self.key,
            group,
            cfg.slug,
            cfg.mode,
            source,
            time.time(),
            task,
            turn.model if turn else "",
            setup(self.control.device),
            self.title,
            prompt,
        )
        if turn:
            turn.runs.append((self.dataset, self.key))
        if not self.control.sim:
            self.footage = Footage(self.dataset.footage, self.key, now, RESERVE)
            self.control.device.recorders.add(self.footage.frame)
        self.sample(now)

    def listen(self):
        """Record the duck's microphone into the run's sound whenever its audio bridge is connected."""
        link = self.dataset.microphone(self.control.cfg.slug) if self.footage else None
        if link is (self.heard[0] if self.heard else None):
            return
        self.unlisten()
        if link is not None:
            self.heard = (link, self.footage.sound)
            self.chore(link.hear(self.footage.sound))

    def unlisten(self):
        if self.heard:
            link, tap = self.heard
            self.heard = None
            self.chore(link.unhear(tap))

    def chore(self, work):
        task = asyncio.create_task(work)
        self.chores.add(task)
        task.add_done_callback(self.chores.discard)

    def event(self, action, **details):
        if not self.key:
            return
        self.last = time.monotonic()
        data = {"t": round(self.last - self.began, 6), "action": action, **details}
        self.dataset.queue("INSERT INTO events VALUES(?,?)", self.key, data)

    def accept(self, peer, cmd, title, **details):
        if cmd.action not in FIELDS or not self.dataset.enabled or self.dataset.error:
            return
        try:
            source, tool, turn, group, call = origin.get() or ("manual", "", None, identifier(), "")
            if peer.guest:
                source = "guest"
            now = time.monotonic()
            if self.key and (
                source != self.source
                or turn is not self.turn
                or (cmd.action == "combo" and not turn)
                or (
                    cmd.action in ("move", "seat", "express", "play") and not self.control.show and not turn
                )
            ):
                self.end("next")
            if not self.key:
                prompt = public_text(turn.prompt) if turn else ""
                self.begin(now, source, group, prompt or title, turn, title, prompt)
            args = {k: getattr(cmd, k) for k in FIELDS[cmd.action].split()}
            if cmd.action == "move":
                move = self.control.device.moves().get(cmd.name)
                if move and move.source:
                    details["policy_source"] = move.source
            if cmd.action == "combo":
                args["steps"] = [step.label for step in self.control.show.steps]
            show = self.control.show
            if show and cmd.action != "combo":
                details["step"] = show.at
            if tool:
                self.calls.add(call)
                details.update(tool=tool, call=call)
            if turn and len(turn.thoughts) > self.thought_at:
                # The first action after the agent spoke or reasoned carries it: the chain of thought.
                said, reasoned = zip(*turn.thoughts[self.thought_at :], strict=True)
                self.thought_at = len(turn.thoughts)
                for name, parts in (("thought", said), ("reasoning", reasoned)):
                    if text := "\n\n".join(filter(None, parts)):
                        details[name] = text
            self.event(cmd.action, args=args, **details)
        except Exception:
            self.dataset.fail()

    def scanned(self, scan):
        """An NFC tag held to the duck's head or put into its beak while this is recorded."""
        records = [{**r, "value": public_text(r["value"])} for r in scan["records"]]
        self.event("nfc", uid=scan["uid"], place=scan["place"], kind=scan["kind"], records=records)

    def tool_result(self, call, ok, text):
        if self.key and call in self.calls:
            self.calls.remove(call)
            self.event("tool_result", call=call, ok=ok, result=public_text(text))

    def found(self):
        """Writes a new answer of Locate Anything to the picture it is about. That picture is a second or so old, and
        the run it belongs to may be over already."""
        finder = self.control.finder
        if not finder or not self.pictures:
            return
        look = finder.at(self.control.cfg.slug)
        if look.state != "ok" or look.taken == self.found_time:
            return
        self.found_time = look.taken
        stamp, key, i, began = min(self.pictures, key=lambda picture: abs(picture[0] - look.taken))
        if abs(stamp - look.taken) > 1 / FPS:
            return
        answer = {
            "image_t": round(look.taken - began, 6),
            "words": [word for word in look.words if public_text(word)],
            "boxes": look.boxes,
        }
        self.dataset.queue(
            "UPDATE samples SET data=json_set(data,'$.found',json(?)) WHERE run=? AND i=?", answer, key, i
        )

    def sample(self, now):
        c = self.control
        d = c.device
        s = d.state
        move = s["move"]
        safety = s["safety"]
        for view in ("map", "depth"):
            d.watch(view)
        if not c.sim and self.active(now):
            c.request_link()
        self.listen()
        pose = self.where.now()
        frame = {
            "i": self.count,
            "t": round(now - self.began, 6),
            "state_age": round(max(0, now - d.last_state), 6),
            "robot_time": s.get("t"),
            "policy": s["policy"],
            "effect": c.effect if c.effect_until > now else None,
            "joints": s["joints"],
            "head": s["head"],
            "pose": s.get("sim_pose"),
            "body": s.get("sim_body"),
            "room": s.get("sim_room"),
            "odom": s.get("odom"),
            "imu": s.get("imu"),
            "head_imu": {k: d.imu.get(k) for k in HEAD_IMU} if d.imu and fresh(d, "imu", now) else None,
            "map_pose": [round(v, 4) for v in pose] if pose else None,
            "map_lost": self.where.lost() or None,
            "route": [[round(v, 4) for v in point] for point in c.route()] or None,
            "depth": d.depths() if fresh(d, "depth", now) else None,
            "sensor_frames": s.get("frames"),
            "hearing": s.get("hearing"),
            "impact_guard": s.get("impact_guard"),
            "loop": s.get("loop"),
            "requested": move["requested"],
            "applied": move["applied"],
            "limited_by": move.get("limited_by", []),
            "safety": {k: safety.get(k) for k in ("fallen", "picked_up", "limp", "gravity")},
            "games": list(c.games),
            "detections": d.boxes(),
            "found": None,
            "step": c.show.at if c.show else None,
            "stance": dict(c.stance),
            "talking": c.talking,
            "api_version": d.version.get("api_version"),
            "locomotion": d.locomotion(),
            "battery": ((d.health or {}).get("battery") or {}).get("percent")
            if now - d.last_health < 4
            else None,
            "image": None,
            "image_t": None,
            "apriltags": None,
        }
        for k in ("targets", "velocities", "currents_ma"):
            frame[k] = s[k] if vector(s.get(k), 15) else None
        jpeg = None
        if not c.sim:
            d.watch("apriltags")
            if c.finder:
                d.watch("camera")
            stamp, shot, tags = d.observation(now, self.image_time)
            if shot and now - stamp <= 0.25:
                if stamp != self.image_time and len(shot) <= 1 << 20:
                    self.image_time, self.image_index = stamp, self.count
                    self.pictures.append((stamp, self.key, self.count, self.began))
                    jpeg = shot
                if self.image_time == stamp:
                    frame["image"] = self.image_index
                    frame["image_t"] = round(stamp - self.began, 6)
                    frame["apriltags"] = tags
        self.dataset.queue(
            "INSERT INTO samples VALUES (?,?,?,?)", self.key, self.count, finite(frame), jpeg
        )
        self.count += 1
        self.dataset.queue(
            "UPDATE runs SET frames=?,images=images+?,seconds=? WHERE id=?",
            self.count,
            int(jpeg is not None),
            frame["t"],
            self.key,
        )
        self.due += (1 + math.floor(max(0, now - self.due) * FPS)) / FPS

    def active(self, now):
        """Something is going on that the run is for. A duck merely not idle, such as one being held, keeps
        its run open only while the link stays up for other reasons."""
        c = self.control
        return bool(
            c.recording is not None or c.driver or c.show or c.busy or c.games or c.effect_until > now
        )

    def recording_wanted(self):
        """A take is being recorded with the Record button, so the dataset keeps a run open for it."""
        d = self.dataset
        return (
            self.control.recording is not None
            and d.enabled
            and not d.error
            and not d.closed
            and self.control.device.online()
        )

    def end(self, reason):
        if self.key:
            self.unlisten()
            if self.footage:
                self.control.device.recorders.discard(self.footage.frame)
                self.dataset.finish(self.key, self.footage, reason)
                self.footage = None
            else:
                self.dataset.queue("UPDATE runs SET status=? WHERE id=?", reason, self.key)
            self.key = ""
            self.turn = None
            self.task = ""

    async def run(self):
        while True:
            await asyncio.sleep(0.02)
            now = time.monotonic()
            c = self.control
            try:
                self.found()
                if not self.key and self.recording_wanted():
                    if c.recording != self.take:
                        self.take, self.take_group = c.recording, identifier()
                    self.begin(now, "recording", self.take_group, "Recording", None)
                if not self.key or now < self.due:
                    continue
                if not c.device.online():
                    self.end("offline")
                    continue
                if now - self.began >= SEGMENT:
                    task, turn, title, prompt = self.task, self.turn, self.title, self.prompt
                    self.end("continued")
                    self.begin(now, self.source, self.group, task, turn, title, prompt)
                    self.event("continue")
                else:
                    self.sample(now)
                if self.active(now) or not c.device.idle():
                    self.last = now
                elif now - self.last >= TAIL:
                    self.end("idle")
            except Exception:
                self.dataset.fail()
