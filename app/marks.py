"""What a camera picture shows, in words and drawn on it, for everyone who looks through a duck without the
dashboard's overlay: the chat, voice, Telegram, AI apps and the Thinker.

Tags and things are looked for in exactly the picture that is passed on. What the live view found belongs to
another picture, and may be a second old."""

import asyncio
import io
import logging
import time
from typing import NamedTuple

from PIL import Image, ImageDraw, ImageFont

from . import lidar, sightings
from .beak import TOES
from .hardware import read_tags
from .tags import TAGS

log = logging.getLogger(__name__)

# The colours of the live overlay, see frontend/src/apriltags.css and viewer.css.
INK, SHELL, YELLOW = "#222322", "#fff5d8", "#ffd23e"
AXES = {"X": "#ff5a4e", "Y": "#45e08a", "Z": "#5cb0ff"}
SIDES = ("on the left", "in the middle", "on the right")
# Nearer than this (metres) it is told where on the floor a thing is.
BEFORE = 1.0
# For whoever looks at a picture with something drawn on it.
LEGEND = (
    "The dashboard drew on the picture: outlines with number and name around AprilTags, their arrows X, Y and Z, "
    "and yellow boxes around what its detector recognised."
)


class View(NamedTuple):
    caption: str
    picture: bytes
    # What is in it, in a sentence or two, and the bare names. Empty when nothing could look.
    words: str = ""
    names: tuple = ()


def side(share):
    return SIDES[min(2, max(0, int(share * 3)))]


def standing(control):
    """Tells where on the floor a box of the newest picture is, by where the camera points now."""
    device = control.device
    state, camera, turned, model = device.state, dict(device.video), device.rotation, device.model

    def place(box):
        at = sightings.floor(state, camera, turned, (box["label"], box["score"], *box["box"]), model)
        if at is None or at[0] - TOES > BEFORE:
            return ""
        ahead, left = at[0] - TOES, at[1]
        aside = (
            ""
            if abs(left) < 0.005
            else f", {abs(left) * 100:.0f} cm to its {'left' if left > 0 else 'right'}"
        )
        return f", if it is on the floor {ahead * 100:.0f} cm ahead of the duck's toes{aside}"

    return place


def words(reading, boxes, place=None):
    """`reading` and `boxes` are None when nothing could look for them. That is not the same as finding nothing."""
    said, tags = [], (reading or {}).get("tags")
    if tags:
        rows = []
        for tag in tags:
            known, away = TAGS.get(tag["id"]), tag.get("distance_m")
            row = f"{tag['id']} “{known.name}”, {known.about}" if known else f"{tag['id']}, not one we know"
            row += f", {side(tag['center_px'][0] / reading['size'][0])}"
            rows.append(row + (f", about {away:.2f} m from the camera" if away else ""))
        said.append(f"AprilTags: {'; '.join(rows)}.")
    elif reading:
        said.append("No AprilTags.")
    if boxes:
        rows = [
            f"{b['label']} ({b['score']:.0%}) {side((b['box'][0] + b['box'][2]) / 2)}{place(b) if place else ''}"
            for b in boxes
        ]
        # It takes the sign on a basket for a television. A tag is read, not guessed.
        doubt = "that can be wrong, so trust a tag at the same place" if tags else "that can be wrong"
        said.append(f"Recognised by a detector {doubt}: {', '.join(rows)}.")
    elif boxes is not None:
        said.append("The detector recognised nothing.")
    return " ".join(said)


def names(reading, boxes):
    tags = [
        TAGS[t["id"]].name if t["id"] in TAGS else f"tag {t['id']}" for t in (reading or {}).get("tags", [])
    ]
    return tuple(dict.fromkeys([*tags, *(box["label"] for box in boxes or [])]))


def drawn(picture, reading, boxes):
    image = Image.open(io.BytesIO(picture)).convert("RGB")
    draw, (width, height) = ImageDraw.Draw(image), image.size
    size = max(12, min(width, height) / 32)
    font, taken = ImageFont.load_default(size=size), []

    def label(text, x, y, color, anchor="ma"):
        """Two labels never cover each other: the later one moves down."""
        half = draw.textlength(text, font=font) / 2
        middle = min(width - half - 2, max(half + 2, x + (half if anchor == "la" else 0)))
        y = max(1, y if y + size * 1.2 < height else height - size * 1.4)
        while any(abs(y - v) < size * 1.1 and abs(middle - u) < half + other for u, v, other in taken):
            y += size * 1.1
        taken.append((middle, y, half))
        draw.text((middle, y), text, color, font, anchor="ma", stroke_width=2, stroke_fill=INK)

    def line(points, color):
        points = [tuple(p) for p in points]
        draw.line(points, INK, 5, joint="curve")
        draw.line(points, color, 2, joint="curve")

    for tag in (reading or {}).get("tags", []):
        corners, middle = tag["corners_px"], tag["center_px"]
        line([*corners, corners[0]], SHELL)
        for (letter, color), tip in zip(AXES.items(), tag.get("axes_px") or []):
            line([middle, tip], color)
            draw.circle(tip, 3, color, INK)
            draw.text(tip, letter, color, font, anchor="lb", stroke_width=2, stroke_fill=INK)
        known = TAGS.get(tag["id"])
        text = f"{tag['id']} {known.name}" if known else str(tag["id"])
        label(text, middle[0], max(y for _, y in corners) + 3, SHELL)
    for box in boxes or []:
        x0, y0, x1, y1 = (v * side for v, side in zip(box["box"], (width, height) * 2))
        draw.rectangle((x0, y0, max(x0, x1), max(y0, y1)), outline=YELLOW, width=2)
        label(box["label"], x0 + 4, y0 + 3, YELLOW, "la")
    out = io.BytesIO()
    image.save(out, "JPEG", quality=85)
    return out.getvalue()


def view(caption, picture, camera, detector=None, others=(), place=None):
    """Look at one picture. It runs in a thread. A picture that cannot be read is passed on as it is."""
    reading, boxes = read_tags(picture, camera, {}, True), None
    if detector:
        try:
            boxes = [{"label": label, "box": at, "score": score} for label, score, *at in detector(picture)]
        except Exception:
            log.exception("Looking for things in a picture for an agent failed")
    if others:
        boxes = [*(boxes or []), *others]
    if (reading and reading["tags"]) or boxes:
        try:
            picture = drawn(picture, reading, boxes)
        except (OSError, ValueError):
            log.warning("Could not draw on a picture for an agent")
    return View(caption, picture, words(reading, boxes, place), names(reading, boxes))


async def look(watch, control, seconds=0):
    """The newest picture of a real duck, and up to four from the last seconds before it, oldest first. `watch`
    is the fleet's Sightings, which knows whether its detector may look."""
    frames, device = control.frames(max(0, seconds)), control.device
    camera, now = dict(device.video), time.monotonic()
    detector = watch.detector if watch.allowed() else None
    # The robot's own detectors only tell about now.
    own = [
        box
        for key, (at, found) in device.sights.items()
        if key != "yolox" and now - at < 1.5
        for box in found
    ]
    views = []
    for i, frame in enumerate(frames, 1):
        caption = f"{control.cfg.name}, frame {i} of {len(frames)}"
        # Where the camera pointed is known for the newest one.
        others, place = (own, standing(control)) if i == len(frames) else ((), None)
        views.append(await asyncio.to_thread(view, caption, frame, camera, detector, others, place))
    if views and (grid := await lidar.measure(device, 0.8)):
        views[-1] = views[-1]._replace(words=f"{views[-1].words} {lidar.words(grid)}".strip())
    return views


async def glance(control, picture):
    """In words what a picture of right now shows, with the boxes that the live view has already."""
    device = control.device
    reading = await asyncio.to_thread(read_tags, picture, dict(device.video), {}, True)
    return words(reading, device.boxes() or None, standing(control))
