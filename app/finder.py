"""Finds in the camera picture what somebody typed: LocateAnything, which runs beside the dashboard on its GPU.

While nobody typed anything it is asked about THINGS, so everything it knows there gets a box with its name. It answers
after a second or so, without scores, and only while somebody looks at the picture, always about the newest one. The
camera watch in sightings.py goes on as it is, because the map, the agents and the phone apps need its fixed names.
docs/deployment.md says how to set it up."""

import asyncio
import base64
import json
import logging
import math
import time
from dataclasses import dataclass, field

import httpx

from .hardware import ray
from .protocol import Refused, rotate, vector

log = logging.getLogger(__name__)

SOCKET = "/run/locate/finder.sock"
WORDS, LENGTH = 6, 60
# The model has no word for "everything": it finds what it is asked for by name.
THINGS = """person, cat, dog, chair, table, desk, sofa, bed, shelf, cabinet, drawer, door, window, curtain, rug, lamp, tv,
monitor, laptop, keyboard, computer mouse, phone, remote control, book, paper, pen, cup, bottle, plate, bowl, bag,
backpack, suitcase, cardboard box, basket, sock, shoe, slipper, clothes, towel, blanket, pillow, toy, ball, plant, vase,
trash can, cable, power strip, charger, speaker, headphones, camera, tool, 3D printer, filament spool, printed sign,
duck robot, picture frame, mirror, clock, fan, vacuum cleaner, broom, stairs"""
THINGS = [" ".join(name.split()) for name in THINGS.split(",")]
# An answer can take seconds. After a failure it rests, so that a container that is away costs nothing.
ANSWER, REST, BUSY = 20, 10, 0.5
# Older boxes tell nothing about the live picture.
OLD = 8
# From how far the duck has walked (metres) its boxes are somewhere else. When nobody knows where the camera points, that
# is so as soon as the head turns (radians).
GONE, TURNED = 0.12, 0.09


def clean(words):
    """The words as they are kept, shown and sent, without anything that the model reads as a mark of its own."""
    kept = {}
    for word in words:
        word = " ".join("".join(c if c.isprintable() and c not in "<>|" else " " for c in word).split())
        if len(word) > LENGTH:
            raise Refused(f"Use at most {LENGTH} characters for one thing")
        if word:
            kept.setdefault(word.lower(), word)
    if len(kept) > WORDS:
        raise Refused(f"Look for at most {WORDS} things at once")
    return list(kept.values())


def boxes(answer, words):
    """The boxes of an answer that make sense."""
    found = []
    for item in answer["boxes"]:
        label, box = item["label"], item["box"]
        if label not in words or not vector(box, 4):
            continue
        x0, y0, x1, y1 = (min(1.0, max(0.0, float(v))) for v in box)
        if x0 < x1 and y0 < y1:
            found.append({"label": label, "box": [round(v, 4) for v in (x0, y0, x1, y1)]})
    return found


def aim(device):
    """Where the camera points: its pose on the body, the head, and where the duck stands."""
    state = device.state
    head, odom = state.get("head"), state.get("odom") or {}
    quat = ((state.get("frames") or {}).get("camera") or {}).get("quat")
    spot = odom.get("position")
    return {
        "camera": list(quat) if vector(quat, 4) and any(quat) else None,
        "head": list(head) if vector(head, 4) else [],
        "spot": list(spot[:2]) if vector(spot, 3) else None,
        "yaw": odom.get("yaw") or 0.0,
    }


def moved(then, now):
    if then["spot"] and now["spot"] and math.dist(then["spot"], now["spot"]) > GONE:
        return True
    if then["camera"] and now["camera"]:
        return False
    turned = abs(math.remainder(then["yaw"] - now["yaw"], math.tau)) > TURNED
    return turned or any(abs(a - b) > TURNED for a, b in zip(then["head"], now["head"]))


def shifted(box, then, now, video, rotation):
    """The box where its thing is after the head or the body has turned, or None when that is outside the picture. The
    answer is about a picture from a second ago, and an idle duck looks around all the time."""
    if not then["camera"] or not now["camera"]:
        return box
    x0, y0, x1, y1 = box
    way = rotate(then["camera"], ray(video, rotation, x0 + x1 - 1, y0 + y1 - 1))
    turn = then["yaw"] - now["yaw"]
    c, s = math.cos(turn), math.sin(turn)
    w, i, j, k = now["camera"]
    right, down, ahead = rotate([w, -i, -j, -k], [c * way[0] - s * way[1], s * way[0] + c * way[1], way[2]])
    if ahead < 0.1:
        return None
    # `ray` is linear in both directions, so three of its answers are enough to go back from a ray to the picture.
    (a, b, _), (ax, bx, _), (ay, by, _) = (ray(video, rotation, *at) for at in ((0, 0), (1, 0), (0, 1)))
    ax, bx, ay, by = ax - a, bx - b, ay - a, by - b
    p, q, size = right / ahead - a, down / ahead - b, ax * by - ay * bx
    dx = ((p * by - q * ay) / size - (x0 + x1 - 1)) / 2
    dy = ((q * ax - p * bx) / size - (y0 + y1 - 1)) / 2
    x0, x1 = (min(1.0, max(0.0, v + dx)) for v in (x0, x1))
    y0, y1 = (min(1.0, max(0.0, v + dy)) for v in (y0, y1))
    return [round(v, 4) for v in (x0, y0, x1, y1)] if min(x1 - x0, y1 - y0) > 0.01 else None


@dataclass
class Look:
    words: list = field(default_factory=list)
    state: str = "looking"
    boxes: list = field(default_factory=list)
    taken: float = -math.inf
    aim: dict = field(default_factory=dict)
    rest: float = -math.inf


class Finder:
    def __init__(self, fleet, transport=None):
        self.fleet, self.store = fleet, fleet.store
        self.looks = {}
        self.client = httpx.AsyncClient(
            transport=transport or httpx.AsyncHTTPTransport(uds=SOCKET),
            base_url="http://finder",
            timeout=httpx.Timeout(ANSWER, connect=2),
        )

    def at(self, key):
        if key not in self.looks:
            self.looks[key] = Look(json.loads(self.store.get(f"look:{key}", "[]")))
        return self.looks[key]

    def look_for(self, key, words):
        words = clean(words)
        self.store.put(f"look:{key}", json.dumps(words))
        self.looks[key] = Look(words)

    def forget(self, key):
        self.looks.pop(key, None)

    def packet(self, control):
        look, now = self.at(control.cfg.slug), time.monotonic()
        fresh = look.state == "ok" and now - look.taken < OLD
        found, device, gone = [], control.device, False
        if fresh:
            where = aim(device)
            gone = moved(look.aim, where)
            for item in look.boxes:
                if box := shifted(item["box"], look.aim, where, device.video, device.rotation):
                    found.append({**item, "box": box})
        return {
            "words": look.words,
            "state": "looking" if look.state == "ok" and not fresh else look.state,
            "boxes": found,
            "age_ms": round((now - look.taken) * 1000) if fresh else None,
            "moved": gone,
        }

    def due(self, control):
        look, device, now = self.at(control.cfg.slug), control.device, time.monotonic()
        return bool(
            not control.sim
            and device.watched("camera")
            and now >= look.rest
            and device.snapshot()
            and device.frame_time > look.taken
        )

    async def supervise(self):
        try:
            while True:
                for control in self.fleet.controls:
                    if self.due(control):
                        await self.look(control)
                await asyncio.sleep(0.1)
        finally:
            await self.client.aclose()

    async def look(self, control):
        key, device = control.cfg.slug, control.device
        look, taken, picture, where = self.at(key), device.frame_time, device.frame, aim(device)
        wanted = look.words or THINGS
        found = None
        try:
            answer = await self.client.post(
                "/locate", json={"image": base64.b64encode(picture).decode(), "words": wanted}
            )
            if answer.status_code == 503:
                # It is still loading, or busy.
                look.rest = time.monotonic() + BUSY
                if look.state == "unavailable":
                    look.state = "looking"
                return
            answer.raise_for_status()
            found = boxes(answer.json(), wanted)
        except (httpx.HTTPError, ValueError, KeyError, TypeError) as exc:
            if look.state != "unavailable":
                log.warning("The finder did not answer (%s)", type(exc).__name__)
            look.state, look.boxes, look.rest = "unavailable", [], time.monotonic() + REST
            return
        # Other words meanwhile have a Look of their own, and this answer goes nowhere.
        look.state, look.boxes, look.taken, look.aim = "ok", found, taken, where
