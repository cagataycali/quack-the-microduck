import asyncio
import contextlib
import json
import shutil
import sqlite3
from bisect import bisect_left, bisect_right
from typing import Literal
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo

from fastapi import APIRouter, HTTPException, Path, Query, Response
from fastapi.responses import FileResponse, StreamingResponse
from pydantic import BaseModel, ConfigDict, Field

from .episodes import FPS, SHARED, connect, encode
from .hub_sync import Destination, Sync
from .rehearse import JOINTS

SCHEMA = {
    "format": "microduck-runs/v1",
    "fps": FPS,
    "joints": JOINTS,
    "joint_unit": "rad",
    "twist": ["vx_m_s", "vy_m_s", "vyaw_rad_s"],
    "clock": "ts is Unix time. t and image_t are seconds from run start. Frame spans are inclusive.",
    "image": "camera/{image:06d}.jpg relative to the episode, null when missing or not shared",
    "video": "camera.mp4: H.264 at the camera's own frame rate. Each frame's timestamp is seconds from run start, like t.",
    "audio": "microphone.wav: 16 kHz mono 16-bit from the duck's microphone. Sample 0 is the run's start, silence where nothing was heard.",
    "footage": "run.json footage: what camera.mp4 and microphone.wav hold, null when missing or not shared.",
    "shared": "run.json shared: what the owner chose to share. Without text, task falls back to the command's title, replies and tool results are blank and thoughts are left out.",
    "action": "Applied twist from device telemetry. Command events and servo targets are separate.",
    "commands": "Command arguments follow the dashboard protocol. Angles are degrees, height is mm and speed is m/s.",
    "messages": "Normalized controls and end-of-span observations. source_tool names the originating agent tool when present.",
    "nfc": "events.jsonl: an NFC tag held to the duck's head, or put into its beak, at t. uid is its number, kind says whether it could be read (text, empty, unreadable, robot), records is what is on it. No records when text is not shared, and never a password or a link.",
    "talking": "How far open the duck's voice has the beak, 0 to 1. The beak follows the loudness of what the duck says. stance.open is what somebody told the beak to do. Missing before 24 December 2026.",
    "thought": "An agent's command events carry thought and reasoning: what it said and reasoned since its previous command. In ecot.json they are the assistant message's content and reasoning_content.",
    "media": "ecot.json media: where camera.mp4 and microphone.wav are in the archive, null when missing or not shared. Each control's _meta.time_span is its start and end in seconds from run start, the clock both files use.",
    "odom": "The robot's own odometry: position [x, y, z] in metres and yaw in radians, from where it started.",
    "imu": "Body IMU: gyro in rad/s and orientation quaternion [w, x, y, z].",
    "head_imu": "IMU in the head: gyro in rad/s, accel in m/s2 and orientation quaternion [w, x, y, z] in a world of its own. t_ns is the robot's clock, as in robot.state. Null without a reading from the last half second. run.json setup.head_imu names the chip. LSM6DSV16X: x forward, y left, z up in the level head. BMI088: the chip's own tilted axes. sensor_frames.head_imu places them on the body.",
    "map_pose": "[x, y, yaw] on the SLAM map in metres and radians, null while map_lost says why it is unknown.",
    "route": "The planned navigation path ahead, [x, y] map metres from the duck, null with no trip.",
    "depth": "Time-of-flight grid: rows, cols and mm row by row, null for invalid zones. run.json setup.model.tof_beams holds each zone's direction.",
    "sensor_frames": "Camera, ToF and head IMU poses on the body: pos [x, y, z] in metres and quat [w, x, y, z].",
    "detections": "Boxes seen in the camera image from the robot's detectors and YOLOX: label, score and box [x0, y0, x1, y1] from 0 to 1.",
    "found": "Boxes from Locate Anything: label and box [x0, y0, x1, y1] from 0 to 1, no score. Each answer stands once, in the frame whose picture it is about. image_t says exactly which moment it saw, at most 0.1 s away. It came about a second later, sometimes after the end of the run. words is what somebody had asked for, empty for its list of things at home. Null without a new answer.",
    "apriltags": "36h11 IDs, corners_px and the arrow tips axes_px (X right, Y up, Z out of the tag), name and distance_m from the camera for tags of the printed set, in the JPEG at image_t, or null without a fresh reading. Lane bar_camera_mm is an estimate from the camera (right, down, forward). image_to_lane maps lens-corrected pixels, when calibrated, to mm towards the basket and left.",
    "setup": "run.json setup: camera size, rotation and calibrated intrinsics, robot model geometry and ToF sensor info.",
}
Outcome = Literal["unrated", "success", "partial", "failure"]


class Options(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    enabled: bool
    camera: bool
    audio: bool
    text: bool


class Review(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    task: str = Field(min_length=1)
    outcome: Outcome
    note: str


def chosen(duck, outcome, q):
    """The WHERE of a list of runs. `q` finds words in what was asked, its title and the review's note."""
    where = "status!='active' AND (?='' OR duck=?) AND (?='' OR outcome=?)"
    params = [duck, duck, outcome, outcome]
    for word in q.lower().split():
        where += " AND instr(lower(task||' '||title||' '||note||' '||duck), ?)"
        params.append(word)
    return where, tuple(params)


# One picture to know a run by: from its middle, or else the first there is.
PICTURE = """CASE WHEN images>0 THEN coalesce(
    (SELECT i FROM samples WHERE run=runs.id AND i>=runs.frames/2 AND jpeg IS NOT NULL ORDER BY i LIMIT 1),
    (SELECT i FROM samples WHERE run=runs.id AND jpeg IS NOT NULL ORDER BY i LIMIT 1)) END AS picture"""


def listing(db, offset, duck, outcome, q=""):
    where, params = chosen(duck, outcome, q)
    count, frames, images = db.execute(
        f"SELECT count(*),coalesce(sum(frames),0),coalesce(sum(images),0) FROM runs WHERE {where}", params
    ).fetchone()
    rows = db.execute(
        f"SELECT *,{PICTURE} FROM runs WHERE {where} ORDER BY ts DESC LIMIT 20 OFFSET ?", (*params, offset)
    )
    runs = [{k: v for k, v in dict(row).items() if k != "setup"} for row in rows]
    return {"count": count, "frames": frames, "images": images, "runs": runs}


def lookup(db, key):
    row = db.execute("SELECT * FROM runs WHERE id=? AND status!='active'", (key,)).fetchone()
    if not row:
        raise HTTPException(404, "Run unavailable")
    return {
        **dict(row),
        "setup": json.loads(row["setup"] or "{}"),
        "footage": json.loads(row["footage"] or "{}"),
    }


def shared(run, frames, events, share):
    """What leaves the dashboard: the camera, the sound and the request's text only when the owner shares them."""
    run, footage = dict(run), dict(run.get("footage") or {})
    if "camera" not in share:
        run["images"] = 0
        footage["video"] = None
        frames = [{**f, "image": None, "image_t": None, "apriltags": None, "found": None} for f in frames]
    if "audio" not in share:
        footage["audio"] = None
    if "text" not in share:
        if run["prompt"] and run["task"] == run["prompt"]:
            run["task"] = run["title"]
        run["prompt"] = run["reply"] = ""
        events = [
            {
                k: "" if k == "result" else [] if k == "records" else v
                for k, v in e.items()
                if k not in ("thought", "reasoning")
            }
            for e in events
        ]
    run["footage"], run["shared"] = footage, sorted(share)
    return run, frames, events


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


# What a conversation tells of a tag. All of it is in frames.jsonl.
SAID = ("id", "name", "distance_m", "center_px")


def newest(frames):
    return next((frame["found"] for frame in reversed(frames) if frame.get("found")), None)


def ecot(index, run, frames, events):
    messages = [{"role": "user", "content": run["task"], "_meta": {"frame_index": 0, "t": 0}}]
    chunks = []
    results = {e["call"]: e for e in events if e["action"] == "tool_result"}
    commands = [
        e
        for e in events
        if e.get("step") is None and e["action"] not in ("combo_failed", "tool_result", "nfc")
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
        meta["time_span"] = [event["t"], max(event["t"], frames[hi]["t"])]
        fn = {"name": event["action"], "arguments": encode(event.get("args", {}))}
        said = {"role": "assistant", "content": event.get("thought", "")}
        if "reasoning" in event:
            said["reasoning_content"] = event["reasoning"]
        messages.append(
            {**said, "tool_calls": [{"type": "function", "id": key, "function": fn}], "_meta": meta}
        )
        observed = frames[hi]
        tags, found = (observed.get("apriltags") or {}).get("tags"), newest(frames[lo : hi + 1])
        result = {
            "observation": {
                **{
                    k: observed[k]
                    for k in ("policy", "applied", "limited_by", "safety", "detections", "image")
                },
                **({"apriltags": [{k: tag.get(k) for k in SAID} for tag in tags]} if tags else {}),
                **({"found": found} if found else {}),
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
    footage, folder = run.get("footage") or {}, f"episodes/{run['id']}/"
    video, audio = footage.get("video"), footage.get("audio")
    media = {
        "video": video
        and {
            "path": folder + video["file"],
            **{k: video.get(k) for k in ("start_t", "end_t", "fps", "width", "height")},
        },
        "audio": audio
        and {"path": folder + audio["file"], "rate": audio.get("rate"), "seconds": audio.get("seconds")},
    }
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
        "media": media,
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


def archive(path, ids, share=()):
    """Runs as a ZIP, in parts as they are written. `share` names what may leave the dashboard."""
    buffer = Buffer()
    footage = path.parent / "footage"
    with contextlib.closing(sqlite3.connect(path, check_same_thread=False)) as db:
        db.row_factory = sqlite3.Row
        with ZipFile(buffer, "w", compression=ZIP_DEFLATED, allowZip64=True) as out:

            def entry(name, data, compress_type=ZIP_DEFLATED):
                out.writestr(ZipInfo(name), data, compress_type=compress_type)

            def copy(name, source):
                info = ZipInfo(name)
                info.compress_type = ZIP_STORED
                with source.open("rb") as src, out.open(info, "w", force_zip64=True) as dst:
                    while chunk := src.read(1 << 20):
                        dst.write(chunk)
                        if len(buffer.data) >= 256 * 1024:
                            yield buffer.take()

            entry("schema.json", encode(SCHEMA))
            for index, key in enumerate(ids):
                db.execute("BEGIN")
                try:
                    run, frames, events = shared(lookup(db, key), *timeline(db, key), share)
                    folder = f"episodes/{key}/"
                    entry(folder + "run.json", encode(run))
                    entry(folder + "frames.jsonl", "".join(encode(f) + "\n" for f in frames))
                    entry(folder + "events.jsonl", "".join(encode(e) + "\n" for e in events))
                    entry(folder + "ecot.json", encode(ecot(index, run, frames, events)))
                    yield buffer.take()
                    if "camera" in share:
                        for i, jpeg in db.execute(
                            "SELECT i,jpeg FROM samples WHERE run=? AND jpeg IS NOT NULL ORDER BY i", (key,)
                        ):
                            entry(folder + f"camera/{i:06d}.jpg", jpeg, compress_type=ZIP_STORED)
                            if len(buffer.data) >= 256 * 1024:
                                yield buffer.take()
                    for kind, suffix in (("video", ".mp4"), ("audio", ".wav")):
                        source = footage / (key + suffix)
                        if (made := run["footage"].get(kind)) and source.is_file():
                            yield from copy(folder + made["file"], source)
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
    async def runs(
        offset: int = Query(0, ge=0), duck: str = "", outcome: str = "", q: str = Query("", max_length=200)
    ):
        data = current()

        def load():
            with database() as db:
                return {
                    **listing(db, offset, duck, outcome, q),
                    "bytes": data.path.stat().st_size,
                    "free": shutil.disk_usage(data.path.parent).free,
                    "ducks": [r[0] for r in db.execute("SELECT DISTINCT duck FROM runs ORDER BY duck")],
                }

        return {
            **(await asyncio.to_thread(load) if data.ready else {"runs": [], "ducks": []}),
            "can_sync": not data.fleet.cfg.preview,
            "enabled": data.enabled,
            **{kind: kind in data.share for kind in SHARED},
            "error": data.error,
            "active": [c.cfg.slug for c in data.fleet.controls if c.capture.key],
        }

    @api.post("/settings")
    async def change(form: Options):
        current().configure(**form.model_dump())
        return {"ok": True}

    def selection(id, duck, outcome, q):
        with database() as db:
            if id:
                ids = [lookup(db, id)["id"]]
            else:
                where, params = chosen(duck, outcome, q)
                ids = [r[0] for r in db.execute(f"SELECT id FROM runs WHERE {where} ORDER BY ts", params)]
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
        ids = await asyncio.to_thread(selection, form.id, form.duck, form.outcome, form.q)
        return sync.start(current().path, ids, form, frozenset(current().share))

    @api.get("/export")
    def export(id: str = "", duck: str = "", outcome: str = "", q: str = Query("", max_length=200)):
        ids = selection(id, duck, outcome, q)
        name = "duck-" + (id or "runs") + ".zip"
        return StreamingResponse(
            archive(current().path, ids, frozenset(current().share)),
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

    def footage(key, kind, suffix):
        with database() as db:
            run = lookup(db, key)
        path = current().footage / (key + suffix)
        if not run["footage"].get(kind) or not path.is_file():
            raise HTTPException(404, "Nothing recorded")
        return path

    @api.get("/{key}/video")
    def video(key: str):
        return FileResponse(footage(key, "video", ".mp4"), media_type="video/mp4")

    @api.get("/{key}/sound")
    def sound(key: str):
        return FileResponse(footage(key, "audio", ".wav"), media_type="audio/wav")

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
        for suffix in (".mp4", ".wav"):
            (current().footage / (key + suffix)).unlink(missing_ok=True)
        return {"ok": True}

    return api
