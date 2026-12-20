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
from contextvars import ContextVar
from dataclasses import dataclass, field

from .conversation import SECRET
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
    "mouth": "level",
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
    seconds REAL DEFAULT 0, outcome TEXT DEFAULT 'unrated', note TEXT DEFAULT ''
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

    def finish(self, reply):
        for dataset, key in self.runs:
            if dataset.text:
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
        self.enabled = fleet.store.get("runs", "on") == "on"
        self.camera = fleet.store.get("run_camera") == "on"
        self.text = fleet.store.get("run_text") == "on"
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

    def configure(self, enabled, camera, text):
        for key, value in (("runs", enabled), ("run_camera", camera), ("run_text", text)):
            self.fleet.store.put(key, "on" if value else "off")
        self.enabled, self.camera, self.text = enabled, camera, text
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

    async def close(self):
        self.closed = True
        self.wake.set()
        if self.worker:
            await self.worker


class Capture:
    def __init__(self, dataset, control):
        self.dataset, self.control = dataset, control
        self.key = ""

    def begin(self, now, source, group, task, turn):
        self.key, self.group = identifier(), group
        self.source, self.task, self.turn = source, task, turn
        self.began = self.last = self.due = now
        self.image_time, self.image_index = None, None
        self.count = 0
        self.calls = set()
        cfg = self.control.cfg
        self.dataset.queue(
            "INSERT INTO runs(id,group_id,duck,mode,source,ts,task,model) VALUES(?,?,?,?,?,?,?,?)",
            self.key,
            group,
            cfg.slug,
            cfg.mode,
            source,
            time.time(),
            task,
            turn.model if turn else "",
        )
        if turn and self.dataset.text:
            turn.runs.append((self.dataset, self.key))
        self.sample(now)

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
                task = public_text(turn.prompt) if turn and self.dataset.text else ""
                self.begin(now, source, group, task or title, turn)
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
            self.event(cmd.action, args=args, **details)
        except Exception:
            self.dataset.fail()

    def tool_result(self, call, ok, text):
        if self.key and call in self.calls:
            self.calls.remove(call)
            self.event(
                "tool_result", call=call, ok=ok, result=public_text(text) if self.dataset.text else ""
            )

    def sample(self, now):
        c = self.control
        d = c.device
        s = d.state
        move = s["move"]
        safety = s["safety"]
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
            "requested": move["requested"],
            "applied": move["applied"],
            "limited_by": move.get("limited_by", []),
            "safety": {k: safety.get(k) for k in ("fallen", "picked_up", "limp", "gravity")},
            "games": list(c.games),
            "detections": d.boxes(),
            "step": c.show.at if c.show else None,
            "stance": dict(c.stance),
            "api_version": d.version.get("api_version"),
            "locomotion": d.locomotion(),
            "battery": ((d.health or {}).get("battery") or {}).get("percent")
            if now - d.last_health < 4
            else None,
            "image": None,
            "image_t": None,
        }
        for k in ("targets", "velocities", "currents_ma"):
            frame[k] = s[k] if vector(s.get(k), 15) else None
        jpeg = None
        if self.dataset.camera and not c.sim and now - d.frame_time <= 0.25 and (shot := d.snapshot()):
            if d.frame_time != self.image_time and len(shot) <= 1 << 20:
                self.image_time, self.image_index = d.frame_time, self.count
                jpeg = shot
            if self.image_time == d.frame_time:
                frame["image"] = self.image_index
                frame["image_t"] = round(self.image_time - self.began, 6)
        self.dataset.queue("INSERT INTO samples VALUES (?,?,?,?)", self.key, self.count, frame, jpeg)
        self.count += 1
        self.dataset.queue(
            "UPDATE runs SET frames=?,images=images+?,seconds=? WHERE id=?",
            self.count,
            int(jpeg is not None),
            frame["t"],
            self.key,
        )
        self.due += (1 + math.floor(max(0, now - self.due) * FPS)) / FPS

    def end(self, reason):
        if self.key:
            self.dataset.queue("UPDATE runs SET status=? WHERE id=?", reason, self.key)
            self.key = ""
            self.turn = None
            self.task = ""

    async def run(self):
        while True:
            await asyncio.sleep(0.02)
            now = time.monotonic()
            if not self.key or now < self.due:
                continue
            try:
                c = self.control
                if not c.device.online():
                    self.end("offline")
                    continue
                if now - self.began >= SEGMENT:
                    task, turn = self.task, self.turn
                    self.end("continued")
                    self.begin(now, self.source, self.group, task, turn)
                    self.event("continue")
                else:
                    self.sample(now)
                if c.driver or c.show or c.busy or c.games or c.effect_until > now or not c.device.idle():
                    self.last = now
                elif now - self.last >= TAIL:
                    self.end("idle")
            except Exception:
                self.dataset.fail()
