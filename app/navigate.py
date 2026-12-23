"""Going somewhere on purpose, on the duck's own map.

The duck maps its home itself. `mapd` builds the map from the head ToF and odometry wherever the duck
stops and looks, matches each stop against the others, closes loops, and says where the duck is in it
about four times a second. It plans nothing, and the firmware's own wandering walks only straight lines.

This module plans a path on mapd's occupancy grid and walks it with the same drive commands a person
sends. It keeps clear of what the ToF sees on the way, with the firmware's own reprojection (autod's
obstacle.rs). When the duck loses its place, it stands and looks until mapd recognises the room again.
Exploring walks to the edge of what the map knows and looks around there, which is what grows the map.
"""

import asyncio
import heapq
import math
import time
from collections import deque
from dataclasses import dataclass

from .protocol import Refused, rotate

# mapd's own grid resolution. A larger home falls back to a coarser grid to keep planning quick.
RES, COARSE, MOST_CELLS = 0.05, 0.1, 250_000
# Half the duck's width plus a margin, autod's HALF_WIDTH_M. A path keeps this far from a wall when it can.
CLEARANCE = 0.12
# How much more a step costs on floor the map has not seen, and right beside a wall. The map holds only
# where the duck stopped and looked, so unseen floor is often fine: costlier, not forbidden.
UNSEEN_COST, TIGHT_COST = 3.0, 12.0
# Pointed at a wall or furniture, the duck stops on the nearest open floor within this distance.
STAND_IN = 0.6
# Close enough to the goal, and to a waypoint on the way.
ARRIVED, PASSED = 0.08, 0.15
# A waypoint further off the nose than this is turned to on the spot before walking.
TURN_FIRST = 0.6
# Turn per radian off course while walking, and the distance from the goal where walking slows down.
STEER, SLOW = 1.6, 0.4
# The slowest walk worth asking for: below this the walking policy shuffles rather than steps.
SLOWEST = 0.12
# Without getting this much closer to the next waypoint for STUCK seconds, the duck plans again.
PROGRESS, STUCK = 0.05, 6.0
# How long a pose stays good without a new one from mapd.
POSE_STALE = 2.0

# The ToF gate. These are autod's numbers (obstacle.rs), so the dashboard stops where the firmware would.
BEAK, STOP, REACT = 0.18, 0.15, 0.45
TALLEST, FARTHEST, CONFIRM = 0.35, 1.5, 0.08
TRUSTED = {4, 5, 6, 9, 10, 12, 13}
NO_TARGET = 255
FLOOR_SAFETY, CLOSEST = 0.85, 0.10
# A ToF frame older than this says nothing about the path ahead: the duck turns but does not advance.
FRESH = 0.9
# An obstacle the ToF saw on the way is kept as a wall this wide. When such walls leave no way at all, the duck
# forgets all but the latest and tries again, this many times: people walk on, and the ToF sometimes errs.
SEEN_OBSTACLE, FORGETS = 0.06, 3

MOVES = [(dx, dy, math.hypot(dx, dy)) for dx in (-1, 0, 1) for dy in (-1, 0, 1) if dx or dy]


def wrap(angle):
    return math.remainder(angle, math.tau)


class NoWay(Refused):
    """The planner found none. Not a Stop, which is a plain refusal and ends the trip."""


class Grid:
    """mapd's occupancy grid. `cells` holds one character per cell, row by row from the lowest y:
    `#` occupied, `.` seen clear, `?` unknown."""

    def __init__(self, answer):
        try:
            self.res = float(answer["res_m"])
            self.x0, self.y0 = (float(v) for v in answer["origin"])
            self.width, self.height = int(answer["width"]), int(answer["height"])
            self.cells = str(answer["cells"])
        except (KeyError, TypeError, ValueError) as exc:
            raise Refused("The map came back incomplete") from exc
        if (
            self.res <= 0
            or self.width < 0
            or self.height < 0
            or len(self.cells) != self.width * self.height
        ):
            raise Refused("The map came back incomplete")
        self.keyframes = [k for k in answer.get("keyframes") or [] if isinstance(k, dict)]

    def cell(self, x, y):
        return math.floor((x - self.x0) / self.res), math.floor((y - self.y0) / self.res)

    def centre(self, col, row):
        return self.x0 + (col + 0.5) * self.res, self.y0 + (row + 0.5) * self.res

    def at(self, col, row):
        if 0 <= col < self.width and 0 <= row < self.height:
            return self.cells[row * self.width + col]
        return "?"

    def known(self):
        return any(c != "?" for c in self.cells)


class Planner:
    """A* over the grid, with walls grown by the duck's clearance."""

    def __init__(self, grid, seen=()):
        self.grid = grid
        reach = math.ceil(CLEARANCE / grid.res)
        disc = [(dc, dr) for dc in range(-reach, reach + 1) for dr in range(-reach, reach + 1)]
        disc = [(dc, dr) for dc, dr in disc if math.hypot(dc, dr) * grid.res <= CLEARANCE]
        self.walls, self.tight = set(), set()
        for at, kind in enumerate(grid.cells):
            if kind == "#":
                self.walls.add((at % grid.width, at // grid.width))
        for x, y in seen:
            col, row = grid.cell(x, y)
            grow = math.ceil(SEEN_OBSTACLE / grid.res)
            self.walls |= {
                (col + dc, row + dr) for dc in range(-grow, grow + 1) for dr in range(-grow, grow + 1)
            }
        for col, row in self.walls:
            self.tight |= {(col + dc, row + dr) for dc, dr in disc}
        self.tight -= self.walls

    def cost(self, cell):
        if cell in self.walls:
            return None
        if cell in self.tight:
            return TIGHT_COST
        return 1.0 if self.grid.at(*cell) == "." else UNSEEN_COST

    def bounds(self, *points):
        """The area to search: the grid, and a metre around the start and the goal."""
        cells = [self.grid.cell(x, y) for x, y in points]
        margin = math.ceil(1 / self.grid.res)
        low = (min([0, *(c for c, _ in cells)]) - margin, min([0, *(r for _, r in cells)]) - margin)
        high = (
            max([self.grid.width, *(c for c, _ in cells)]) + margin,
            max([self.grid.height, *(r for _, r in cells)]) + margin,
        )
        return low, high

    def costs_from(self, start, bounds, goal=None):
        """Dijkstra, or A* toward `goal`: the cost of reaching each cell, and where it came from."""
        (left, low), (right, high) = bounds
        best, came = {start: 0.0}, {start: None}
        heads = [(0.0, 0.0, start)]
        while heads:
            _, spent, cell = heapq.heappop(heads)
            if cell == goal:
                break
            if spent > best[cell]:
                continue
            for dc, dr, step in MOVES:
                nxt = (cell[0] + dc, cell[1] + dr)
                if not (left <= nxt[0] < right and low <= nxt[1] < high):
                    continue
                price = self.cost(nxt)
                if price is None:
                    continue
                if (
                    dc
                    and dr
                    and (
                        self.cost((cell[0] + dc, cell[1])) is None
                        or self.cost((cell[0], cell[1] + dr)) is None
                    )
                ):
                    continue
                total = spent + step * price
                if total < best.get(nxt, math.inf):
                    best[nxt], came[nxt] = total, cell
                    guess = math.dist(nxt, goal) if goal else 0.0
                    heapq.heappush(heads, (total + guess, total, nxt))
        return best, came

    def stand_in(self, goal, bounds):
        """The open cell nearest a goal that is a wall, or right beside one."""
        col, row = goal
        reach = math.ceil(STAND_IN / self.grid.res)
        near = [
            (math.hypot(dc, dr), (col + dc, row + dr))
            for dc in range(-reach, reach + 1)
            for dr in range(-reach, reach + 1)
            if math.hypot(dc, dr) <= reach
        ]
        (left, low), (right, high) = bounds
        for _, cell in sorted(near):
            if left <= cell[0] < right and low <= cell[1] < high and self.cost(cell) in (1.0, UNSEEN_COST):
                return cell
        return None

    def route(self, start_xy, goal_xy):
        """Waypoints in metres from the start to the goal, and where the duck will actually stop."""
        grid = self.grid
        bounds = self.bounds(start_xy, goal_xy)
        start, goal = grid.cell(*start_xy), grid.cell(*goal_xy)
        exact = self.cost(goal) in (1.0, UNSEEN_COST)
        if not exact:
            goal = self.stand_in(goal, bounds)
            if goal is None:
                raise NoWay(
                    "That spot is inside a wall or furniture on the map, with no open floor near it"
                )
        self.walls.discard(start)
        best, came = self.costs_from(start, bounds, goal)
        if goal not in came:
            raise NoWay("The map shows no way there")
        cells = [goal]
        while came[cells[-1]] is not None:
            cells.append(came[cells[-1]])
        cells.reverse()
        kept = self.shortcut(cells, best)
        points = [grid.centre(*cell) for cell in kept[1:]]
        end = goal_xy if exact else grid.centre(*goal)
        if points:
            points[-1] = end
        else:
            points = [end]
        return points, end, exact

    def line_cost(self, a, b):
        steps = max(1, math.ceil(math.dist(a, b) * 2))
        total, length = 0.0, math.dist(a, b) / steps
        for i in range(1, steps + 1):
            t = i / steps
            price = self.cost((round(a[0] + (b[0] - a[0]) * t), round(a[1] + (b[1] - a[1]) * t)))
            if price is None:
                return math.inf
            total += price * length
        return total

    def shortcut(self, cells, best):
        """Drop the waypoints a straight line can skip without costing more than the path it replaces."""
        kept, at = [cells[0]], 0
        while at < len(cells) - 1:
            nxt = at + 1
            for far in range(len(cells) - 1, at + 1, -1):
                if self.line_cost(cells[at], cells[far]) <= best[cells[far]] - best[cells[at]] + 1e-6:
                    nxt = far
                    break
            kept.append(cells[nxt])
            at = nxt
        return kept

    def frontiers(self, start_xy, avoid=()):
        """Open floor at the edge of the unknown, as (score, x, y, size), best first. The score is the
        frontier's size over the cost of getting there, so a big edge close by wins."""
        grid = self.grid
        edge = set()
        for at, kind in enumerate(grid.cells):
            if kind != ".":
                continue
            col, row = at % grid.width, at // grid.width
            if (col, row) in self.tight:
                continue
            if any(grid.at(col + dc, row + dr) == "?" for dc, dr in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                edge.add((col, row))
        start = grid.cell(*start_xy)
        self.walls.discard(start)
        best, _ = self.costs_from(start, self.bounds(start_xy))
        found = []
        while edge:
            seed = edge.pop()
            group, todo = [seed], [seed]
            while todo:
                col, row = todo.pop()
                for dc, dr, _ in MOVES:
                    if (nxt := (col + dc, row + dr)) in edge:
                        edge.discard(nxt)
                        group.append(nxt)
                        todo.append(nxt)
            if len(group) * grid.res < 0.15:
                continue
            mx = sum(c for c, _ in group) / len(group)
            my = sum(r for _, r in group) / len(group)
            target = min(group, key=lambda c: math.hypot(c[0] - mx, c[1] - my))
            if target not in best:
                continue
            x, y = grid.centre(*target)
            if any(math.dist((x, y), spot) < 0.4 for spot in avoid):
                continue
            metres = best[target] * grid.res
            found.append((len(group) * grid.res / (1 + metres), x, y, len(group)))
        return sorted(found, reverse=True)


def levelling(gravity):
    """The rotation taking the trunk's measured gravity to straight down (kinematics::tof)."""
    n = math.sqrt(sum(g * g for g in gravity))
    if n < 0.5:
        return [1.0, 0.0, 0.0, 0.0]
    g = [v / n for v in gravity]
    axis = [-g[1], g[0], 0.0]
    s, c = math.hypot(axis[0], axis[1]), -g[2]
    if s < 1e-9:
        return [1.0, 0.0, 0.0, 0.0] if c > 0 else [0.0, 1.0, 0.0, 0.0]
    half = math.atan2(s, c) / 2
    return [math.cos(half), *(a / s * math.sin(half) for a in axis)]


def hits(frame, beams, state, model=None):
    """What a ToF frame says stands in the duck's way: points in the trunk frame for every zone that is
    neither floor nor too tall to bump into. None without the geometry to tell."""
    sensor = ((state.get("frames") or {}).get("tof")) or {}
    pos, quat = sensor.get("pos"), sensor.get("quat")
    gravity = (state.get("safety") or {}).get("gravity") or [0, 0, -1]
    height = ((state.get("odom") or {}).get("position") or [0, 0, 0])[2]
    ranges, status = frame.get("distance_mm") or [], frame.get("status") or []
    if not (pos and quat and beams and len(beams) == len(ranges)):
        return None
    # Odometry's trunk height, or the model's while odometry has no estimate (zero, not a buried trunk).
    height = height if height > 0.02 else (model or {}).get("trunk_height_m")
    if not height:
        return None
    level = levelling(gravity)
    above = rotate(level, pos)[2] + height
    found = []
    for i, mm in enumerate(ranges):
        kind = status[i] if i < len(status) else 5
        if kind == NO_TARGET or kind not in TRUSTED or mm <= 0:
            continue
        r = mm / 1000
        way = rotate(quat, beams[i])
        flat = rotate(level, way)
        if above > 0 and -flat[2] > 0 and r * -flat[2] >= above * FLOOR_SAFETY:
            continue
        if r * math.hypot(flat[0], flat[1]) < CLOSEST:
            continue
        point = [pos[k] + r * way[k] for k in range(3)]
        tall = rotate(level, point)[2] + height
        if tall <= TALLEST and math.hypot(point[0], point[1]) <= FARTHEST + BEAK:
            found.append(point)
    return found


def confirmed(points):
    """The hits with another within CONFIRM of them: a single zone alone is noise."""
    return [p for p in points if any(q is not p and math.dist(p[:2], q[:2]) <= CONFIRM for q in points)]


def ahead(points):
    """The gap from the beak to the nearest obstacle in the walking corridor, and which way is clearer:
    +1 left, -1 right. A hit counts only with another within CONFIRM of it, like the firmware's."""
    sure = confirmed(points)
    path = [p for p in sure if p[0] > 0 and abs(p[1]) <= CLEARANCE]
    gap = min((p[0] - BEAK for p in path), default=math.inf)
    left = sum(1 for p in sure if p[1] > 0 and p[0] < REACT + BEAK)
    right = sum(1 for p in sure if p[1] <= 0 and p[0] < REACT + BEAK)
    return gap, 1 if left <= right else -1


class Where:
    """Where the duck is on its map: mapd's latest pose, carried forward by odometry between poses."""

    def __init__(self, device):
        self.device = device
        self.odom = deque(maxlen=200)
        self.anchor = None

    def sample(self):
        state = self.device.state
        odom = state.get("odom") or {}
        position, yaw, t = odom.get("position"), odom.get("yaw"), state.get("t_ns")
        if position and yaw is not None and t and (not self.odom or self.odom[-1][0] != t):
            self.odom.append((t, position[0], position[1], yaw))

    def lost(self):
        """Why the duck does not know where it is, or "" while it does."""
        seen = self.device.map
        age = time.monotonic() - self.device.samples.get("map", -math.inf)
        if not seen or age > POSE_STALE:
            return "waiting"
        if not seen.get("pose"):
            return seen.get("lost") or "lost"
        return ""

    def now(self):
        self.sample()
        if self.lost():
            return None
        seen = self.device.map
        pose = seen["pose"]
        mx, my, myaw = pose["x"], pose["y"], pose["yaw"]
        if not self.odom:
            return mx, my, myaw
        t = seen.get("t_ns") or 0
        if self.anchor is None or self.anchor[0] != t:
            nearest = min(self.odom, key=lambda o: abs(o[0] - t)) if t else self.odom[-1]
            self.anchor = (t, (mx, my, myaw), nearest)
        _, (mx, my, myaw), (_, ox, oy, oyaw) = self.anchor
        _, nx, ny, nyaw = self.odom[-1]
        turn = myaw - oyaw
        dx, dy = nx - ox, ny - oy
        c, s = math.cos(turn), math.sin(turn)
        return mx + c * dx - s * dy, my + s * dx + c * dy, wrap(myaw + nyaw - oyaw)


@dataclass
class Trip:
    """One walk on the map. `drive(x, turn, pace)` sends a drive command at a share of the walking speed,
    `rest(seconds)` waits and `release()` stops driving. Drive and rest raise Refused when the controls
    change, which is how Stop ends a trip."""

    device: object
    drive: object
    rest: object
    release: object
    said: list

    def __post_init__(self):
        self.where = Where(self.device)
        # What the ToF saw in the way, where the latest of it begins, and how often the rest was forgotten.
        self.seen, self.latest, self.forgot = [], 0, 0
        # Where something blocked the way that the map does not show, a spot for each.
        self.met = []
        self.began = time.monotonic()
        # The planned waypoints, and the one being walked to.
        self.points, self.at = [], 0

    def watch(self):
        self.device.watch("map")
        self.device.watch("depth")

    async def grid(self):
        answer = await self.device.ask("map.grid", {"res_m": RES}, timeout=8)
        if answer.get("width", 0) * answer.get("height", 0) > MOST_CELLS:
            answer = await self.device.ask("map.grid", {"res_m": COARSE}, timeout=8)
        return Grid(answer)

    async def work_out(self, plan):
        """Planning takes seconds on a big map. In a thread it holds up no duck's watchdog, and Stop ends the trip
        without waiting for it. `plan` may use only what nobody changes meanwhile."""
        planning = asyncio.get_running_loop().run_in_executor(None, plan)
        # After a Stop nobody asks for the answer, which may be a refusal.
        planning.add_done_callback(lambda done: done.cancelled() or done.exception())
        while not planning.done():
            await self.rest(0.02)
        return planning.result()

    async def pose(self):
        """Where the duck is, standing and looking until mapd recognises the room if it has to."""
        for _ in range(12):
            self.watch()
            if (here := self.where.now()) is not None:
                return here
            await self.release()
            await self.rest(0.25)
        why = self.where.lost()
        if why == "waiting":
            raise Refused("The map is not answering. Check mapd on the duck's Care page.")
        for _ in range(6):
            if await self.look():
                return self.where.now()
            await self.turn(math.pi / 3)
        raise Refused(f"It does not know where it is on the map ({why}), even after looking around")

    async def look(self):
        """Stand still while mapd collects a stop here. True once the duck knows where it is."""
        await self.release()
        began, collecting = time.monotonic(), False
        while (spent := time.monotonic() - began) < 6:
            self.watch()
            if (self.device.map or {}).get("collecting"):
                collecting = True
            elif collecting or spent > 2:
                break
            await self.rest(0.1)
        return self.where.now() is not None

    def heading(self):
        here = self.where.now()
        return here[2] if here else (self.device.state.get("odom") or {}).get("yaw")

    async def turn(self, angle):
        """Turn on the spot by an angle: by the map's heading, odometry's while the map has none, or for
        the time it should take when neither is there."""
        last = self.heading()
        turned, began = 0.0, time.monotonic()
        while abs(turned) < abs(angle) - 0.05 and time.monotonic() - began < abs(angle) * 3 + 2:
            self.watch()
            if last is None:
                turned = math.copysign(time.monotonic() - began, angle)
            elif (now := self.heading()) is not None:
                turned += wrap(now - last)
                last = now
            left = abs(angle) - abs(turned)
            await self.drive(0, math.copysign(max(0.3, min(1.0, left / 0.4)), angle), 0)
            await self.rest(0.08)
        await self.release()

    async def go(self, x, y, label="", short=0.0):
        """Walk to (x, y) on the map, or to `short` metres from it. Returns what to tell whoever asked."""
        name = label or f"({x:.2f}, {y:.2f})"
        here = await self.pose()
        end = exact = None

        async def plan(start):
            nonlocal end, exact
            grid = await self.grid()
            while True:
                seen = list(self.seen)
                try:
                    points, end, exact = await self.work_out(
                        lambda seen=seen: Planner(grid, seen).route(start[:2], (x, y))
                    )
                    break
                except NoWay as exc:
                    if self.forget():
                        continue
                    raise Refused("Something stands in every way there") if seen else exc from None
            self.points, self.at = points, 0
            return math.inf, time.monotonic()

        best, since = await plan(here)
        travelled, last_xy, replans, swerved = 0.0, here[:2], 0, False
        try:
            while True:
                self.watch()
                here = self.where.now()
                if here is None:
                    here = await self.pose()
                    best, since = await plan(here)
                travelled += math.dist(here[:2], last_xy)
                last_xy = here[:2]
                left = math.dist(here[:2], end)
                if left <= ARRIVED or short and math.dist(here[:2], (x, y)) <= short:
                    break
                while (
                    self.at < len(self.points) - 1 and math.dist(here[:2], self.points[self.at]) <= PASSED
                ):
                    self.at, best, since = self.at + 1, math.inf, time.monotonic()
                target = self.points[self.at]
                if (gap_to := math.dist(here[:2], target)) < best - PROGRESS:
                    best, since = gap_to, time.monotonic()
                elif time.monotonic() - since > STUCK:
                    replans += 1
                    if replans > 3:
                        raise Refused(f"It stopped getting closer, {left:.2f} m from {name}")
                    await self.release()
                    best, since = await plan(here)
                    continue
                bearing = wrap(math.atan2(target[1] - here[1], target[0] - here[0]) - here[2])
                gap, away = self.obstacle()
                blocked = gap is not None and gap < STOP
                if blocked and not swerved:
                    await self.release()
                    self.remember_obstacle(here)
                    if "went around something the map did not show" not in self.said:
                        self.said.append("went around something the map did not show")
                    best, since = await plan(here)
                    swerved = True
                    continue
                swerved = swerved and blocked
                if blocked or abs(bearing) > TURN_FIRST:
                    way = bearing if abs(bearing) > 0.2 or not blocked else away
                    await self.drive(0, math.copysign(max(0.3, min(1.0, abs(way) / 0.4)), way), 0)
                else:
                    pace = 1.0 if left > SLOW else max(SLOWEST / 0.4, left / SLOW)
                    if gap is None:
                        pace = 0.0
                    elif gap < REACT:
                        pace = min(pace, max(SLOWEST / 0.4, (gap - STOP) / (REACT - STOP)))
                    await self.drive(1 if pace else 0, max(-1.0, min(1.0, STEER * bearing)), pace)
                await self.rest(0.08)
        finally:
            self.points = []
            await self.release()
        here = self.where.now() or here
        missed = math.dist(here[:2], (x, y))
        if short and missed <= short + ARRIVED:
            return f"Came within {missed:.2f} m of {name}, after {travelled:.1f} m"
        if exact or missed <= ARRIVED + 0.02:
            return f"Arrived at {name}, {missed * 100:.0f} cm from it, after {travelled:.1f} m"
        return (
            f"Stopped {missed:.2f} m from {name}, as something stands there or right beside it. "
            f"Walked {travelled:.1f} m"
        )

    def obstacle(self):
        """The gap from the beak to what the ToF sees in the walking corridor, and the clearer way to turn.
        The gap is inf when the way is clear, and None when a duck that has the sensor cannot say."""
        tof = (self.device.state.get("frames") or {}).get("tof")
        if not self.device.beams or tof is None:
            # The beams come with the robot's model a moment after the depth view opens. A duck too old
            # to send them walks on the map alone.
            if time.monotonic() - self.began < 2:
                return None, 1
            if "walked without its distance sensor" not in self.said:
                self.said.append("walked without its distance sensor")
            return math.inf, 1
        if time.monotonic() - self.device.samples.get("depth", -math.inf) > FRESH or not self.device.depth:
            return None, 1
        points = hits(self.device.depth, self.device.beams, self.device.state, self.device.model)
        return (None, 1) if points is None else ahead(points)

    def remember_obstacle(self, here):
        """Put what blocked the way on the trip's map: the confirmed hits close ahead."""
        points = (
            hits(self.device.depth or {}, self.device.beams, self.device.state, self.device.model) or []
        )
        c, s = math.cos(here[2]), math.sin(here[2])
        found = [
            (here[0] + c * p[0] - s * p[1], here[1] + s * p[0] + c * p[1])
            for p in confirmed(points)
            if 0 < p[0] - BEAK < REACT and abs(p[1]) <= CLEARANCE * 2
        ]
        if found:
            self.latest = len(self.seen)
            self.seen += found
            self.met.append(tuple(sum(axis) / len(found) for axis in zip(*found)))

    def forget(self):
        """Give up all obstacles but the latest, which may leave a way again. False when that changes nothing."""
        if not self.latest or self.forgot >= FORGETS:
            return False
        del self.seen[: self.latest]
        self.latest, self.forgot = 0, self.forgot + 1
        return True

    async def survey(self):
        """Look all the way around: four stops a quarter turn apart, each one collected into the map."""
        for _ in range(10):
            self.watch()
            if self.device.map is not None:
                break
            await self.rest(0.1)
        before = (self.device.map or {}).get("keyframes")
        for quarter in range(4):
            await self.look()
            if quarter < 3:
                await self.turn(math.pi / 2)
        after = (self.device.map or {}).get("keyframes")
        if before is not None and after is not None:
            return f"Looked all around. The map has {after} stops, {after - before} of them new"
        return "Looked all around"

    async def explore(self, tried):
        """Walk to the most promising edge of the known map and look around there."""
        here = await self.pose()
        grid = await self.grid()
        if not grid.known():
            tried.append(here[:2])
            return await self.survey()
        seen, avoid = list(self.seen), list(tried)
        found = await self.work_out(lambda: Planner(grid, seen).frontiers(here[:2], avoid))
        if not found:
            return "Nothing left to explore that it can reach: the map has no open edges"
        _, x, y, _ = found[0]
        tried.append((x, y))
        went = await self.go(x, y, f"the edge of the map at ({x:.2f}, {y:.2f})")
        return f"{went}. {await self.survey()}"
