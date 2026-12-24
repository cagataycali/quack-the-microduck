"""What a duck has seen, and where: things its camera recognises, placed on its own map with the time.

About once a second, the newest frame from each physical duck goes through the detector. The bottom middle
of a box is where the thing meets the floor. Its ray from the camera, levelled by gravity, meets the floor
at a point that the map pose puts in map coordinates. The same kind of thing seen again close by, soon
after, is the same sighting seen once more.

It runs only while agents may use the camera (Settings). Frames never leave the dashboard for this."""

import asyncio
import contextlib
import io
import logging
import math
import time
from pathlib import Path

from PIL import Image

from . import navigate
from .detector import ANIMALS, Detector
from .protocol import rotate

log = logging.getLogger(__name__)

# One frame a second per duck is plenty for things that stay put, and for people walking past.
PERIOD = 1.0
# While somebody looks at the camera with the tags on, the boxes keep up with them better.
QUICK = 0.4
# Seen again within this distance and time, it is the same sighting.
SAME_PLACE, SAME_TIME = 0.7, 15 * 60
# Without a floor point: seen from within this distance, within this angle of the same direction.
SAME_SPOT, SAME_WAY = 0.4, math.radians(25)
# Floor points further than this from the camera are too uncertain to place.
FARTHEST = 6.0
# A box reaching the bottom of the picture has its foot out of view: its floor point would be wrong.
CUT_OFF = 0.98
# Pictures kept, newest first. Older sightings keep their place and time without one.
PICTURES = 500


def floor(state, video, rotation, box, model=None):
    """Where a box's bottom middle meets the floor, in metres ahead and to the left of the duck, levelled.
    None when the camera's pose is unknown, the foot is out of view, or the ray never reaches the floor."""
    from .hardware import ray

    camera = (state.get("frames") or {}).get("camera") or {}
    pos, quat = camera.get("pos"), camera.get("quat")
    if not pos or not quat or not any(quat):
        return None
    _, _, x0, _, x1, y1 = box
    if y1 >= CUT_OFF:
        return None
    way = rotate(quat, ray(video, rotation, x0 + x1 - 1, y1 * 2 - 1))
    level = navigate.levelling((state.get("safety") or {}).get("gravity") or [0, 0, -1])
    eye, way = rotate(level, pos), rotate(level, way)
    height = ((state.get("odom") or {}).get("position") or [0, 0, 0])[2]
    height = height if height > 0.02 else (model or {}).get("trunk_height_m")
    if not height or way[2] >= -0.02:
        return None
    reach = -(eye[2] + height) / way[2]
    ahead, left = eye[0] + reach * way[0], eye[1] + reach * way[1]
    if math.hypot(ahead, left) > FARTHEST:
        return None
    return ahead, left


def placed(pose, ahead, left):
    c, s = math.cos(pose[2]), math.sin(pose[2])
    return pose[0] + c * ahead - s * left, pose[1] + s * ahead + c * left


def ago(seconds):
    if seconds < 90:
        return f"{seconds:.0f} s ago"
    if seconds < 5400:
        return f"{seconds / 60:.0f} min ago"
    if seconds < 172800:
        return f"{seconds / 3600:.0f} h ago"
    return f"{seconds / 86400:.0f} days ago"


def matches(row, what):
    """Whether a sighting is of what someone asked about: a label, "animal" or "people"."""
    wanted = " ".join(what.lower().split()).removesuffix("s")
    if not wanted:
        return True
    label = row["label"]
    if wanted in ("animal", "pet"):
        return label in ANIMALS
    if wanted in ("people", "human", "someone", "person"):
        return label == "person"
    return wanted in label or label in wanted


def describe(row, now=None):
    now = now or time.time()
    where = (
        f"at ({row['x']:.2f}, {row['y']:.2f})"
        if row["x"] is not None
        else f"from ({row['from_x']:.2f}, {row['from_y']:.2f}) looking {math.degrees(row['bearing']):.0f}°"
        if row["from_x"] is not None
        else "before it knew where it was"
    )
    times = f", {row['seen']} times since {ago(now - row['first'])}" if row["seen"] > 1 else ""
    return f"{row['label']} {where}, {ago(now - row['last'])}{times}"


def cut(picture, corners):
    """The part of a frame that shows one thing, with a little around it, as a small JPEG."""
    with contextlib.suppress(OSError, ValueError):
        image = Image.open(io.BytesIO(picture))
        w, h = image.size
        x0, y0, x1, y1 = corners
        pad = 0.15 * max(x1 - x0, y1 - y0)
        crop = image.crop(
            (
                max(0, (x0 - pad) * w),
                max(0, (y0 - pad) * h),
                min(w, (x1 + pad) * w),
                min(h, (y1 + pad) * h),
            )
        )
        crop.thumbnail((320, 320))
        out = io.BytesIO()
        crop.convert("RGB").save(out, "JPEG", quality=80)
        return out.getvalue()


class Sightings:
    def __init__(self, fleet, folder, detector=None):
        self.fleet, self.store = fleet, fleet.store
        self.folder = Path(folder) / "sightings"
        self.detector = detector or Detector()
        self.last, self.noted = {}, {}

    def allowed(self):
        return self.store.get("agent_camera", "off") == "on" and self.detector.ready()

    async def supervise(self):
        while True:
            began = time.monotonic()
            quick = [c for c in self.fleet.controls if c.device.watched("overlay")]
            if self.allowed():
                for control in self.fleet.controls:
                    if (
                        control not in quick
                        and began - self.noted.get(control.cfg.slug, -PERIOD) < PERIOD * 0.8
                    ):
                        continue
                    try:
                        await self.look(control)
                    except Exception:
                        log.exception("Looking for things through %s failed", control.cfg.name)
            await asyncio.sleep(max(0.1, began + (QUICK if quick else PERIOD) - time.monotonic()))

    async def look(self, control):
        device = control.device
        if control.sim or not device.online() or device.frame is None:
            return
        taken = device.frame_time
        if taken == self.last.get(control.cfg.slug) or time.monotonic() - taken > PERIOD * 2:
            return
        self.last[control.cfg.slug] = taken
        picture, state, video, rotation = (
            device.frame,
            dict(device.state),
            dict(device.video),
            device.rotation,
        )
        where = navigate.Where(device)
        if where.lost() == "waiting":
            device.watch("map")
        pose = where.now()
        boxes, crops = await asyncio.to_thread(self.recognise, picture)
        if control not in self.fleet.controls:
            # The duck was removed meanwhile, or its name belongs to another robot with another map.
            return
        device.sights["yolox"] = (
            time.monotonic(),
            [
                {"label": label, "box": corners, "score": round(score, 2)}
                for label, score, *corners in boxes
            ],
        )
        if taken - self.noted.get(control.cfg.slug, -math.inf) < PERIOD * 0.8:
            return
        self.noted[control.cfg.slug] = taken
        for box, crop in zip(boxes, crops):
            self.record(control.cfg.slug, box, pose, floor(state, video, rotation, box, device.model), crop)

    def recognise(self, picture):
        """What a frame shows, and a picture of each thing. It runs in a thread, as every duck's watchdog waits for
        what runs on the event loop."""
        boxes = self.detector(picture)
        return boxes, [cut(picture, corners) for _, _, *corners in boxes]

    def record(self, duck, box, pose, foot, crop, now=None):
        """Add a sighting, or count it again when the same kind of thing was seen close by not long ago."""
        now = now or time.time()
        label, score, *_ = box
        spot = placed(pose, *foot) if pose and foot else None
        bearing = None
        if pose:
            bearing = pose[2] + (math.atan2(foot[1], foot[0]) if foot else 0.0)

        def same(row):
            if spot:
                return row["x"] is not None and math.dist(spot, (row["x"], row["y"])) <= SAME_PLACE
            if not pose:
                return row["from_x"] is None
            return (
                row["from_x"] is not None
                and math.dist(pose[:2], (row["from_x"], row["from_y"])) <= SAME_SPOT
                and abs(math.remainder(bearing - row["bearing"], math.tau)) <= SAME_WAY
            )

        earlier = next(filter(same, self.store.sightings(duck, after=now - SAME_TIME, label=label)), None)
        row = {
            "label": label,
            "x": spot[0] if spot else None,
            "y": spot[1] if spot else None,
            "from_x": pose[0] if pose else None,
            "from_y": pose[1] if pose else None,
            "bearing": bearing,
            "score": score,
        }
        if earlier:
            if spot:
                # Drift toward the newer reading, so one odd frame does not move it far.
                row["x"] = earlier["x"] + (spot[0] - earlier["x"]) / 3
                row["y"] = earlier["y"] + (spot[1] - earlier["y"]) / 3
            elif earlier["x"] is not None:
                row["x"], row["y"] = earlier["x"], earlier["y"]
            key = self.store.see_again(earlier["id"], row, now)
        else:
            key = self.store.add_sighting(duck, row, now)
        if crop:
            self.keep_picture(key, crop)
        return key

    def keep_picture(self, key, crop):
        with contextlib.suppress(OSError):
            self.folder.mkdir(mode=0o700, parents=True, exist_ok=True)
            (self.folder / f"{key}.jpg").write_bytes(crop)
            # Only a few files are left to delete, and after months there are many thousand sightings.
            newest = self.store.newest_sightings(PICTURES)
            for path in self.folder.glob("*.jpg"):
                if path.stem not in newest:
                    path.unlink(missing_ok=True)

    def picture(self, key):
        path = self.folder / f"{key}.jpg"
        return path.read_bytes() if path.is_file() else None

    def forget(self, duck):
        for key in self.store.forget_sightings(duck):
            (self.folder / f"{key}.jpg").unlink(missing_ok=True)
