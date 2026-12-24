"""The duck's beak: a motion made of points in time, and where its tip goes in a move.

A learned move brings the beak down in its own time and to its own place. Whoever wants to take hold of something needs
both, so they are read from what the robot tells about itself while the move plays."""

import math
import time
import xml.etree.ElementTree as ET
from itertools import pairwise
from pathlib import Path

from .navigate import levelling
from .protocol import Refused, part, rotate, vector

# The beak among the joints, and how far it travels: robotd's MOUTH_CLOSED and MOUTH_OPEN. Shut, it presses a little.
JOINT, SHUT, WIDE = 9, math.radians(-5), math.radians(30)
# How often a motion tells the robot where the beak is to be, in seconds.
PACE = 0.05
# Told to shut, an empty beak always stops at nearly the same small angle before its goal, within SETTLED seconds (2.2 to
# 3 degrees on a real duck). With something between its halves it stops HOLDING earlier (radians).
SETTLED, HOLDING = 0.4, math.radians(1.5)
# How far ahead of the middle of the body the toes are, in metres.
TOES = 0.035
# The beak came down in a move when its tip got below this share of the height it began at. It was down for as long as it
# stayed within so many metres of its lowest point.
DOWN, NEAR = 0.5, 0.01
# Lower than this, the beak takes things from the floor itself.
REACHES = 0.01


def course(points):
    """A motion as (seconds, opening), checked. The robot would take an opening outside 0 to 1 for the nearest it has."""
    try:
        way = [(float(at), float(level)) for at, level in points]
    except (TypeError, ValueError):
        way = []
    if (
        not way
        or not all(math.isfinite(at) and 0 <= level <= 1 for at, level in way)
        or way[0][0] < 0
        or any(b[0] < a[0] for a, b in pairwise(way))
    ):
        raise Refused(
            "A beak motion is made of points: seconds from its start, never going back, and how far open the beak is "
            "then, from 0 (shut) to 1 (wide open). For example 0:1 1.5:1 1.7:0."
        )
    return tuple(way)


def opening(way, at):
    """How far open the beak is to be at this time. Between two points it moves evenly."""
    for (a, before), (b, after) in pairwise(way):
        if at < b:
            return before + (after - before) * max(0, at - a) / (b - a)
    return way[-1][1]


def reading(state):
    """How far open the beak really is, from 0 to 1."""
    joints = (state or {}).get("joints")
    if not vector(joints, 15):
        return None
    return min(1, max(0, (joints[JOINT] - SHUT) / (WIDE - SHUT)))


class Grip:
    """Tells from the angle of the shut beak whether something is between its halves."""

    def __init__(self):
        self.seen, self.since, self.empty, self.gap = None, None, None, None

    def see(self, state):
        if state is self.seen:
            return
        self.seen, self.gap = state, None
        joints, targets = (state or {}).get("joints"), (state or {}).get("targets")
        if not vector(joints, 15) or not vector(targets, 15) or targets[JOINT] > SHUT + 0.01:
            self.since = None
            return
        self.since = self.since or time.monotonic()
        if time.monotonic() - self.since >= SETTLED:
            self.gap = joints[JOINT] - targets[JOINT]
            self.empty = self.gap if self.empty is None else min(self.gap, self.empty)

    @property
    def holds(self):
        """None while the beak is not shut, or on its way there."""
        return None if self.gap is None else self.gap > self.empty + HOLDING


def _tip():
    """The tip of the beak from the camera in the head, in the camera's own directions: right, down and ahead."""
    model = ET.parse(Path(__file__).parent / "physics" / "duck.xml")
    at = {}
    for site in model.iter("site"):
        if site.get("name") in ("head_camera", "mouth_tip"):
            at[site.get("name")] = [[float(v) for v in site.get(key).split()] for key in ("pos", "quat")]
    (camera, (w, x, y, z)), (tip, _) = at["head_camera"], at["mouth_tip"]
    ahead, left, up = rotate([w, -x, -y, -z], [b - a for a, b in zip(camera, tip)])
    return [-left, -up, ahead]


TIP = _tip()


class Dip:
    """Follows the tip of the beak through a move. The place is told from where the duck stood when it began."""

    def __init__(self):
        self.began, self.seen, self.start, self.path = time.monotonic(), None, None, []

    def see(self, state, model=None):
        if state is self.seen:
            return
        self.seen = state
        camera, odom = part(part(state, "frames") or {}, "camera") or {}, part(state, "odom") or {}
        at, yaw, pos, quat = odom.get("position"), odom.get("yaw"), camera.get("pos"), camera.get("quat")
        if (
            not vector(at, 3)
            or not vector([yaw], 1)
            or not vector(pos, 3)
            or not vector(quat, 4)
            or not any(quat)
        ):
            return
        height = at[2] if at[2] > 0.02 else (model or {}).get("trunk_height_m")
        if not height:
            return
        level = levelling((part(state, "safety") or {}).get("gravity") or [0, 0, -1])
        ahead, left, up = rotate(level, [p + t for p, t in zip(pos, rotate(quat, TIP))])
        self.start = self.start or (*at[:2], yaw)
        x0, y0, yaw0 = self.start
        turned = yaw - yaw0
        dx, dy = at[0] - x0, at[1] - y0
        self.path.append(
            (
                time.monotonic() - self.began,
                math.cos(yaw0) * dx
                + math.sin(yaw0) * dy
                + math.cos(turned) * ahead
                - math.sin(turned) * left
                - TOES,
                math.cos(yaw0) * dy
                - math.sin(yaw0) * dx
                + math.sin(turned) * ahead
                + math.cos(turned) * left,
                up + height,
                reading(state),
            )
        )

    def told(self):
        """What to know for the next try, or nothing when the beak stayed up."""
        if not self.path:
            return ""
        _, ahead, left, up, wide = min(self.path, key=lambda p: p[3])
        if up > DOWN * self.path[0][3]:
            return ""
        near = [p[0] for p in self.path if p[3] <= up + NEAR]
        aside = (
            ""
            if abs(left) < 0.005
            else f" and {abs(left) * 100:.0f} cm to its {'left' if left > 0 else 'right'}"
        )
        said = (
            f"Its beak was down from {near[0]:.1f} to {near[-1]:.1f} s after the start. At its lowest the tip was "
            f"{round(max(0, up) * 100)} cm above the floor, {round(ahead * 100)} cm ahead of its toes{aside}"
        )
        if wide is not None:
            said += f", with the beak {wide:.0%} open"
        # Another time or another try does not change this. A model that is not told tries again and again.
        return said + (". It passes over what lies flatter than that" if up > REACHES else "")
