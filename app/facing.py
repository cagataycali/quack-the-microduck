"""Turns a duck's head, or the whole duck, to an AprilTag that its camera sees.

It looks, aims at the tag's place in that picture and looks again, because the head and the legs never arrive exactly
where they were sent. While the tag is in no picture, the head goes from side to side. The body never searches: where to
walk is for whoever asked."""

import math
import time

from .hardware import ray
from .protocol import Refused, part, rotate, vector
from .steps import TURN_RATE, Step
from .tags import called

# How long a picture may take that shows the head where it was sent. It moves for the first part of that.
PICTURE, ARRIVE = 3.0, 0.5
# A tag that is this close to the middle is looked at, as a share of half the picture. How often it is aimed at.
MIDDLE, AIMS = 0.12, 4
# So many pictures without the tag mean that it is not there: one alone often misses it.
MISSED = 3
# Where the head looks for it, in degrees to the left.
SWEEP = (0, 45, -45, 90, -90)
# The head sees well enough to the side. The body only turns for more than this, in radians, and at most so often.
ASIDE, TURNS = 0.15, 3


class Facing:
    def __init__(self, control, show, step, actor):
        self.control, self.device, self.show, self.actor = control, control.device, show, actor
        self.number, self.body = int(step.name), step.on
        self.away = None

    async def head(self, action, **where):
        done = await self.control.turn_head(self.show, self.actor, action, **where)
        await self.control.rest(self.show, ARRIVE)
        return done

    async def spot(self):
        """Where the tag is in the next pictures: -1 to 1 from left to right and from top to bottom, and their shape."""
        since, last, missed = time.monotonic(), None, 0
        while time.monotonic() - since < PICTURE:
            self.device.watch("camera")
            self.device.watch("apriltags")
            stamp, _, reading = self.device.observation(time.monotonic(), since)
            if reading and stamp != last:
                last, (wide, tall) = stamp, reading["size"]
                for tag in reading["tags"]:
                    if tag["id"] == self.number:
                        self.away = tag.get("distance_m")
                        x, y = tag["center_px"]
                        return (2 * x + 1) / wide - 1, (2 * y + 1) / tall - 1, wide / tall
                missed += 1
                if missed >= MISSED:
                    return None
            await self.control.rest(self.show, 0.04)
        if last is None:
            raise Refused(f"{self.control.cfg.name} has no camera picture in which it could look for tags.")
        return None

    async def find(self):
        if at := await self.spot():
            return at
        for yaw in SWEEP:
            await self.head("head", yaw=yaw)
            if at := await self.spot():
                return at
        raise Refused(
            f"{self.control.cfg.name} does not see {called(self.number)} from here, also not to its sides. "
            "Turn it or walk somewhere else, then try again."
        )

    def side(self, x, y, aspect):
        """How far to the left of the way the body points, in radians, something at this place of the picture is."""
        state = self.device.state
        camera = (part(part(state, "frames") or {}, "camera") or {}).get("quat")
        if vector(camera, 4) and any(camera):
            ahead, left, _ = rotate(camera, ray(self.device.video, self.device.rotation, x, y))
            return math.atan2(left, ahead)
        return state["head"][2]

    async def look(self):
        """Aim until the tag is in the middle, or the head goes no further. Says how far to the left the tag is."""
        at = await self.find()
        for _ in range(AIMS):
            if math.hypot(*at[:2]) < MIDDLE:
                break
            x, y, aspect = at
            said = await self.head("aim", x=max(-1, min(1, x)), y=max(-1, min(1, y)), aspect=aspect)
            at = await self.spot() or await self.find()
            if "as far" in said:
                break
        return self.side(*at)

    async def run(self):
        side = await self.look()
        for _ in range(TURNS):
            if not self.body or abs(side) < ASIDE:
                break
            way = "left" if side > 0 else "right"
            turn = Step(
                *("drive", f"turn {way} {math.degrees(abs(side)):.0f}°"),
                seconds=max(0.2, abs(side) / TURN_RATE),
                turn=math.copysign(1, side),
                angle=abs(side),
            )
            await self.control.step(self.show, turn, self.actor)
            await self.head("head", yaw=0)
            side = await self.look()
        said = f"It {'faces' if self.body else 'looks at'} {called(self.number)}"
        if self.away:
            said += f", {self.away:.2f} m from its camera"
        if not self.body and abs(side) >= ASIDE:
            said += f", {math.degrees(abs(side)):.0f}° to the {'left' if side > 0 else 'right'} of the way its body points"
        self.show.said.append(said)
