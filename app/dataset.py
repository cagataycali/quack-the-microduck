import asyncio
import contextlib
import json
import shutil
import sqlite3
from bisect import bisect_left, bisect_right
from typing import Literal
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo

from fastapi import APIRouter, HTTPException, Path, Query, Response
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, ConfigDict, Field

from .episodes import FPS, connect, encode
from .hub_sync import Destination, Sync
from .rehearse import JOINTS

SCHEMA = {
    "format": "microduck-runs/v1",
    "fps": FPS,
    "joints": JOINTS,
    "joint_unit": "rad",
    "twist": ["vx_m_s", "vy_m_s", "vyaw_rad_s"],
    "clock": "ts is Unix time. t and image_t are seconds from run start. Frame spans are inclusive.",
    "image": "camera/{image:06d}.jpg relative to the episode, null when missing",
    "action": "Applied twist from device telemetry. Command events and servo targets are separate.",
    "commands": "Command arguments follow the dashboard protocol. Angles are degrees, height is mm and speed is m/s.",
    "messages": "Normalized controls and end-of-span observations. source_tool names the originating agent tool when present.",
}
Outcome = Literal["unrated", "success", "partial", "failure"]


class Options(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    enabled: bool
    camera: bool
    text: bool


class Review(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    task: str = Field(min_length=1)
    outcome: Outcome
    note: str


def listing(db, offset, duck, outcome):
    where = "status!='active' AND (?='' OR duck=?) AND (?='' OR outcome=?)"
    params = (duck, duck, outcome, outcome)
    count, frames, images = db.execute(
        f"SELECT count(*),coalesce(sum(frames),0),coalesce(sum(images),0) FROM runs WHERE {where}", params
    ).fetchone()
    rows = db.execute(
        f"SELECT * FROM runs WHERE {where} ORDER BY ts DESC LIMIT 20 OFFSET ?", (*params, offset)
    )
    return {"count": count, "frames": frames, "images": images, "runs": [dict(row) for row in rows]}


def lookup(db, key):
    row = db.execute("SELECT * FROM runs WHERE id=? AND status!='active'", (key,)).fetchone()
    if not row:
        raise HTTPException(404, "Run unavailable")
    return dict(row)


def timeline(db, key):
    frames = [
        json.loads(r[0]) for r in db.execute("SELECT data FROM samples WHERE run=? ORDER BY i", (key,))
    ]
    events = [
        json.loads(r[0]) for r in db.execute("SELECT data FROM events WHERE run=? ORDER BY rowid", (key,))
    ]
    times = [f["t"] for f in frames]
    for event in events:
        event["frame_index"] = max(0, bisect_right(times, event["t"]) - 1)
    return frames, events


def ecot(index, run, frames, events):
    messages = [{"role": "user", "content": run["task"], "_meta": {"frame_index": 0, "t": 0}}]
    chunks = []
    results = {e["call"]: e for e in events if e["action"] == "tool_result"}
    commands = [
        e for e in events if e.get("step") is None and e["action"] not in ("combo_failed", "tool_result")
    ]
    times = [f["t"] for f in frames]
    for i, event in enumerate(commands):
        lo = min(len(times) - 1, bisect_left(times, event["t"]))
        hi = max(lo, commands[i + 1]["frame_index"]) if i + 1 < len(commands) else len(frames) - 1
        key = event.get("call") or f"action_{i}"
        meta = {
            "t": event["t"],
            "frame_index": event["frame_index"],
            "frame_span": [lo, hi],
            "source_tool": event.get("tool", ""),
        }
        if "policy_source" in event:
            meta["policy_source"] = event["policy_source"]
        fn = {"name": event["action"], "arguments": encode(event.get("args", {}))}
        messages.append(
            {
                "role": "assistant",
                "content": "",
                "tool_calls": [{"type": "function", "id": key, "function": fn}],
                "_meta": meta,
            }
        )
        observed = frames[hi]
        result = {
            "observation": {
                k: observed[k] for k in ("policy", "applied", "limited_by", "safety", "detections", "image")
            }
        }
        if key in results:
            result.update(tool_ok=results[key]["ok"], tool_result=results[key]["result"])
        messages.append(
            {
                "role": "tool",
                "tool_call_id": key,
                "content": encode(result),
                "_meta": {"t": observed["t"], "frame_index": hi},
            }
        )
        chunks.append(
            {"tool_use_id": key, "frames": [lo, hi], "actions": [f["applied"] for f in frames[lo : hi + 1]]}
        )
    if run["reply"]:
        messages.append({"role": "assistant", "content": run["reply"]})
    return {
        "mode": run["mode"],
        "source": run["source"],
        "status": run["status"],
        "action": "applied",
        "episode_index": index,
        "run_id": run["id"],
        "fps": FPS,
        "task": run["task"],
        "model_id": run["model"],
        "outcome": run["outcome"],
        "note": run["note"],
        "messages": messages,
        "action_chunks": chunks,
        "n_events": len(events),
        "steps": [
            {"t": e["t"], "frame_index": e["frame_index"], "step": e["step"], "action": e["action"]}
            for e in events
            if e.get("step") is not None
        ],
    }


class Buffer:
    def __init__(self):
        self.data = bytearray()

    def write(self, data):
        self.data.extend(data)
        return len(data)

    def flush(self):
        pass

    def take(self):
        chunk = bytes(self.data)
        self.data.clear()
        return chunk


def archive(path, ids):
    buffer = Buffer()
    with contextlib.closing(sqlite3.connect(path, check_same_thread=False)) as db:
        db.row_factory = sqlite3.Row
        with ZipFile(buffer, "w", compression=ZIP_DEFLATED, allowZip64=True) as out:

            def entry(name, data, compress_type=ZIP_DEFLATED):
                out.writestr(ZipInfo(name), data, compress_type=compress_type)

            entry("schema.json", encode(SCHEMA))
            for index, key in enumerate(ids):
                db.execute("BEGIN")
                try:
                    run = lookup(db, key)
                    frames, events = timeline(db, key)
                    folder = f"episodes/{key}/"
                    entry(folder + "run.json", encode(run))
                    entry(folder + "frames.jsonl", "".join(encode(f) + "\n" for f in frames))
                    entry(folder + "events.jsonl", "".join(encode(e) + "\n" for e in events))
                    entry(folder + "ecot.json", encode(ecot(index, run, frames, events)))
                    yield buffer.take()
                    for i, jpeg in db.execute(
                        "SELECT i,jpeg FROM samples WHERE run=? AND jpeg IS NOT NULL ORDER BY i", (key,)
                    ):
                        entry(folder + f"camera/{i:06d}.jpg", jpeg, compress_type=ZIP_STORED)
                        if len(buffer.data) >= 256 * 1024:
                            yield buffer.take()
                except HTTPException:
                    continue
                finally:
                    db.rollback()
    yield buffer.take()


def router(current):
    api = APIRouter(prefix="/api/runs")
    sync = Sync()

    @contextlib.contextmanager
    def database():
        if not current().ready:
            raise HTTPException(503, "Run storage unavailable")
        try:
            with contextlib.closing(connect(current().path)) as db, db:
                yield db
        except sqlite3.Error:
            raise HTTPException(503, "Run storage unavailable") from None

    @api.get("")
    async def runs(offset: int = Query(0, ge=0), duck: str = "", outcome: str = ""):
        data = current()

        def load():
            with database() as db:
                return {
                    **listing(db, offset, duck, outcome),
                    "bytes": data.path.stat().st_size,
                    "free": shutil.disk_usage(data.path.parent).free,
                    "ducks": [r[0] for r in db.execute("SELECT DISTINCT duck FROM runs ORDER BY duck")],
                }

        return {
            **(await asyncio.to_thread(load) if data.ready else {"runs": [], "ducks": []}),
            "can_sync": not data.fleet.cfg.preview,
            "enabled": data.enabled,
            "camera": data.camera,
            "text": data.text,
            "error": data.error,
            "active": [c.cfg.slug for c in data.fleet.controls if c.capture.key],
        }

    @api.post("/settings")
    async def change(form: Options):
        current().configure(**form.model_dump())
        return {"ok": True}

    def selection(id, duck, outcome):
        with database() as db:
            if id:
                ids = [lookup(db, id)["id"]]
            else:
                ids = [
                    r[0]
                    for r in db.execute(
                        "SELECT id FROM runs WHERE status!='active' AND (?='' OR duck=?) AND (?='' OR outcome=?) ORDER BY ts",
                        (duck, duck, outcome, outcome),
                    )
                ]
        if not ids:
            raise HTTPException(404, "No runs to export")
        return ids

    @api.get("/hub")
    async def status():
        return sync.progress.view()

    @api.post("/hub")
    async def upload(form: Destination):
        if current().fleet.cfg.preview:
            raise HTTPException(403, "Sync is unavailable in preview")
        ids = await asyncio.to_thread(selection, form.id, form.duck, form.outcome)
        return sync.start(current().path, ids, form)

    @api.get("/export")
    def export(id: str = "", duck: str = "", outcome: str = ""):
        ids = selection(id, duck, outcome)
        name = "duck-" + (id or "runs") + ".zip"
        return StreamingResponse(
            archive(current().path, ids),
            media_type="application/zip",
            headers={"Content-Disposition": f'attachment; filename="{name}"'},
        )

    @api.get("/{key}")
    def read(key: str):
        with database() as db:
            run = lookup(db, key)
            frames, events = timeline(db, key)
            return {"run": run, "frames": frames, "events": events}

    @api.get("/{key}/camera/{i}")
    def image(key: str, i: int = Path(ge=0, le=100000)):
        with database() as db:
            lookup(db, key)
            row = db.execute("SELECT jpeg FROM samples WHERE run=? AND i=?", (key, i)).fetchone()
            if not row or not row[0]:
                raise HTTPException(404, "Frame unavailable")
            return Response(row[0], media_type="image/jpeg")

    @api.post("/{key}")
    def review(key: str, form: Review):
        if not form.task.strip():
            raise HTTPException(422, "Enter a task")
        with database() as db:
            lookup(db, key)
            db.execute(
                "UPDATE runs SET task=?,outcome=?,note=? WHERE id=?",
                (form.task.strip(), form.outcome, form.note.strip(), key),
            )
            return lookup(db, key)

    @api.delete("/{key}")
    def remove(key: str):
        with database() as db:
            lookup(db, key)
            db.execute("DELETE FROM runs WHERE id=?", (key,))
            return {"ok": True}

    return api
