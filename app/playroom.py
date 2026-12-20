import math
import random

WALL, REACH = 2.0, 1.82
CONES = (
    (0.55, 0.31),
    (0.55, -0.31),
    (1.05, -0.45),
    (1.05, 0.09),
    (1.57, 0.03),
    (1.57, 0.57),
    (-0.85, -0.82),
    (-0.34, 1.45),
    (-1.25, 1.23),
)
CONE, CONE_TOP = 0.055, 0.194
BALL, FOOT = 0.03, 0.075
LENS, VIEW = 0.2, math.radians(45)
ZONES, FAR = 8, 3.5
CELL, SIDE = 0.05, 84


def bend(angle):
    return math.atan2(math.sin(angle), math.cos(angle))


def toward(pose, x, y):
    dx, dy, c, s = x - pose[0], y - pose[1], math.cos(pose[2]), math.sin(pose[2])
    return c * dx + s * dy, c * dy - s * dx


def walk_to(ahead, left, stop, pace=0.16):
    distance, bearing = math.hypot(ahead, left), math.atan2(left, ahead)
    turn = max(-0.9, min(0.9, 2.2 * bearing))
    go = max(0.0, min(pace, 1.2 * (distance - stop))) * max(0.0, math.cos(bearing)) ** 3
    return {"vx": go, "vy": 0.0, "vyaw": turn if abs(bearing) > 0.04 else 0.0}


def hit(x, y, z, way):
    far, floor = FAR, False
    for at, step in ((x, way[0]), (y, way[1])):
        if abs(step) > 1e-6:
            far = min(far, (math.copysign(WALL, step) - at) / step)
    if way[2] < -1e-6 and -z / way[2] < far:
        far, floor = -z / way[2], True
    flat = way[0] ** 2 + way[1] ** 2
    for cx, cy in CONES:
        dx, dy = cx - x, cy - y
        along = (dx * way[0] + dy * way[1]) / flat
        beside = (dx * dx + dy * dy) - along * along * flat
        if along > 0 and beside < CONE**2:
            near = along - math.sqrt((CONE**2 - beside) / flat)
            if 0 < near < far and 0 <= z + near * way[2] <= CONE_TOP:
                far, floor = near, False
    return far, floor


class Playroom:
    def __init__(self, seed=7):
        self.random = random.Random(seed)
        self.ball, self.speed = [0.3, -0.85], [0.0, 0.0]
        self.dot, self.goal = [0.4, 0.8], [0.4, 0.8]
        self.kicks, self.kick_at, self.phase = 0, -math.inf, ""
        self.target, self.rest_until = None, 0.0
        self.wipe()

    def step(self, now, dt, pose, pushing):
        x, y = self.ball
        dx, dy = x - pose[0], y - pose[1]
        gap = math.hypot(dx, dy) or 1e-6
        if gap < BALL + FOOT:
            x, y = pose[0] + dx / gap * (BALL + FOOT), pose[1] + dy / gap * (BALL + FOOT)
            push = max(0.12, 1.4 * pushing)
            self.speed = [dx / gap * push, dy / gap * push]
        drag = math.exp(-0.9 * dt)
        self.speed = [v * drag if abs(v) > 0.004 else 0.0 for v in self.speed]
        x, y = x + self.speed[0] * dt, y + self.speed[1] * dt
        for cx, cy in CONES:
            ox, oy = x - cx, y - cy
            off = math.hypot(ox, oy) or 1e-6
            if off < CONE + BALL:
                nx, ny = ox / off, oy / off
                x, y = cx + nx * (CONE + BALL), cy + ny * (CONE + BALL)
                into = self.speed[0] * nx + self.speed[1] * ny
                if into < 0:
                    self.speed = [self.speed[0] - 1.6 * into * nx, self.speed[1] - 1.6 * into * ny]
        edge = REACH - 0.1
        for i, at in enumerate((x, y)):
            if abs(at) > edge:
                self.speed[i] = -0.6 * math.copysign(abs(self.speed[i]), at)
        self.ball = [max(-edge, min(edge, x)), max(-edge, min(edge, y))]
        away = math.hypot(self.goal[0] - self.dot[0], self.goal[1] - self.dot[1])
        if away < 0.03:
            self.goal = self.somewhere()
        else:
            self.dot = [at + (to - at) / away * min(away, 0.11 * dt) for at, to in zip(self.dot, self.goal)]

    def somewhere(self):
        while True:
            x, y = (self.random.uniform(-1.4, 1.4) for _ in range(2))
            if all(math.hypot(x - cx, y - cy) > 0.3 for cx, cy in CONES):
                return [x, y]

    def kick(self, now, pose):
        ahead, left = toward(pose, *self.ball)
        self.kick_at, self.kicks = now, self.kicks + 1
        if 0 < ahead < 0.24 and abs(left) < 0.12:
            aim = pose[2] + self.random.uniform(-0.2, 0.2)
            self.speed = [0.95 * math.cos(aim), 0.95 * math.sin(aim)]

    def play_ball(self, now, pose):
        ahead, left = toward(pose, *self.ball)
        near = math.hypot(ahead, left)
        if now - self.kick_at < 1.0:
            self.phase = "kicking"
            return {"vx": 0.0, "vy": 0.0, "vyaw": 0.0}, near
        if near < 0.17 and abs(math.atan2(left, ahead)) < 0.2:
            self.kick(now, pose)
            return {"vx": 0.0, "vy": 0.0, "vyaw": 0.0}, near
        self.phase = "approaching" if near > 0.35 else "lining up"
        return walk_to(ahead, left, 0.12), near

    def stroll(self, now, pose):
        if now < self.rest_until:
            return {"vx": 0.0, "vy": 0.0, "vyaw": 0.0}
        if self.target is None:
            self.target = self.somewhere()
        ahead, left = toward(pose, *self.target)
        if math.hypot(ahead, left) < 0.12:
            self.target, self.rest_until = None, now + self.random.uniform(2, 5)
        return walk_to(ahead, left, 0.0, 0.12)

    def depth(self, pose, yaw, pitch):
        values = []
        for row in range(ZONES):
            down = pitch + ((row + 0.5) / ZONES - 0.5) * VIEW
            for col in range(ZONES):
                side = pose[2] + yaw - ((col + 0.5) / ZONES - 0.5) * VIEW
                way = (math.cos(down) * math.cos(side), math.cos(down) * math.sin(side), -math.sin(down))
                far, _ = hit(pose[0], pose[1], LENS, way)
                values.append(
                    0 if far >= FAR else round(far * 1000 * (1 + self.random.uniform(-0.01, 0.01)))
                )
        return values

    def wipe(self):
        self.cells, self.stops, self.still, self.seen = {}, [], 0.0, 0
        self.looked = None

    def survey(self, dt, pose, yaw, moving):
        self.still = 0.0 if moving else self.still + dt
        gaze = pose[2] + yaw
        known = any(
            math.hypot(x - pose[0], y - pose[1]) < 0.25 and abs(bend(gaze - a)) < 0.4
            for x, y, a in self.stops
        )
        if known or self.still < 0.15:
            return False
        if self.still < 0.9:
            return True
        self.stops.append((pose[0], pose[1], gaze))
        for i in range(90):
            side = gaze + (i / 89 - 0.5) * VIEW
            far, _ = hit(pose[0], pose[1], 0.12, (math.cos(side), math.sin(side), 0.0))
            for k in range(int(min(far, FAR) / CELL * 2)):
                self.mark(
                    pose[0] + k * CELL / 2 * math.cos(side), pose[1] + k * CELL / 2 * math.sin(side), "."
                )
            if far < FAR:
                self.mark(pose[0] + far * math.cos(side), pose[1] + far * math.sin(side), "#")
        self.seen += 1
        return False

    def mark(self, x, y, what):
        key = int((x + SIDE * CELL / 2) / CELL), int((y + SIDE * CELL / 2) / CELL)
        if self.cells.get(key) != "#":
            self.cells[key] = what

    def grid(self, pose):
        rows = ["".join(self.cells.get((col, row), "?") for col in range(SIDE)) for row in range(SIDE)]
        return {
            "res_m": CELL,
            "origin": [-SIDE * CELL / 2] * 2,
            "width": SIDE,
            "height": SIDE,
            "cells": "".join(rows),
            "keyframes": [dict(zip(("x", "y", "yaw"), stop)) for stop in self.stops],
            "pose": dict(zip(("x", "y", "yaw"), pose)),
        }
