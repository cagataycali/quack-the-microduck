"""Four Microducks sharing one MuJoCo contact solver. No connection to a robot."""

import copy
import functools
import hashlib
import xml.etree.ElementTree as ET
from pathlib import Path

import mujoco as mj
import numpy as np

from . import rehearse as sim

WALK_SHA = "ce894d30b3343036d499bfac1102bdaa58d59a21c1b58401ecb70fb6a2f63e0a"


@functools.lru_cache(maxsize=1)
def template():
    root = ET.parse(sim.MODEL)
    body = root.find("worldbody/body")
    elements = {"worldbody": [body], **{g: list(root.find(g)) for g in ("actuator", "contact")}}
    for prefix in ("B_", "C_", "D_"):
        for group, source in elements.items():
            for item in source:
                clone = copy.deepcopy(item)
                for node in clone.iter():
                    for attr in ("name", "joint", "body1", "body2"):
                        if attr in node.attrib:
                            node.set(attr, prefix + node.get(attr))
                root.find(group).append(clone)
    for key in root.findall("keyframe/key"):
        for attr in ("qpos", "ctrl"):
            key.set(attr, " ".join([key.get(attr)] * 4))
    model = mj.MjModel.from_xml_string(ET.tostring(root.getroot(), encoding="unicode"))
    if (model.nq, model.nv, model.nu) != (148, 144, 60):
        raise ValueError("Unexpected arena layout")
    model.opt.timestep = 1 / sim.HZ / sim.SUBSTEPS
    return model


class World:
    def __init__(self, folder: Path, xy, yaw, seed, grip=1.0, volts=7.4):
        gait = folder / "velstand.onnx"
        if hashlib.sha256(gait.read_bytes()).hexdigest() != WALK_SHA:
            raise ValueError("Unexpected gait")
        self.walk = sim.Network(gait)
        if self.walk.memory or self.walk.mouth:
            raise ValueError("Expected feed-forward VelStand")
        self.model = m = copy.copy(template())
        m.geom("floor").friction[0] = grip
        self.data = d = mj.MjData(m)
        self.q = d.qpos.reshape(4, 37)
        self.v = d.qvel.reshape(4, 36)
        self.home = np.array(sim.HOME)
        self.action = np.zeros((4, 15))
        self.prev = None
        self.mix = np.full(15, 0.7)
        self.mix[5:9], self.mix[9] = 0.5, 1.0
        # Reuse the dashboard's backlash, load friction and delayed servo model.
        servo = self.servo = sim.Servos(m)
        servo.volts = volts
        servo.random = np.random.default_rng(seed)
        ids = servo.dofs
        servo.dofs = (ids[None, :] + 36 * np.arange(4)[:, None]).ravel()
        for field in ("dof_armature", "dof_damping", "dof_solref", "dof_solimp"):
            a = getattr(m, field)
            a[servo.dofs] = a[np.tile(ids, 4)]
        for key, value in vars(servo).items():
            if isinstance(value, np.ndarray) and value.shape == (15,):
                setattr(servo, key, np.tile(value, 4))
        mj.mj_setConst(m, d)
        mj.mj_resetDataKeyframe(m, d, 0)
        self.q[:, :2] = xy
        self.q[:, 2] = 0.12
        self.q[:, 3], self.q[:, 6] = np.cos(yaw / 2), np.sin(yaw / 2)
        self.q[:, 7::2] = self.home
        servo.queue = [self.joints().ravel()] * 7
        mj.mj_forward(m, d)
        roots = m.body_rootid[m.geom_bodyid]
        self.owner = np.where(roots, 1 + m.jnt_qposadr[m.body_jntadr[roots]] // 37, 0)
        self.touch = False
        self.tilt = 1.0

    def joints(self):
        return self.q[:, 7:].reshape(4, 15, 2).sum(-1)

    def speeds(self):
        return self.v[:, 6:].reshape(4, 15, 2).sum(-1)

    def pose(self):
        w, x, y, z = self.q[:, 3:7].T
        return self.q[:, :2].copy(), np.arctan2(2 * (w * z + x * y), 1 - 2 * (y * y + z * z))

    def step(self, cmd):
        w, x, y, z = self.q[:, 3:7].T
        gravity = np.stack([2 * (w * y - x * z), -2 * (y * z + w * x), 2 * (x * x + y * y) - 1], axis=1)
        self.tilt = min(self.tilt, -gravity[:, 2].max())
        obs = np.concatenate(
            [
                self.v[:, 3:6],
                gravity,
                self.joints() - self.home,
                self.speeds(),
                self.action,
                cmd,
                np.zeros((4, 10)),
                np.full((4, 1), sim.CLOSED),
            ],
            axis=1,
        )
        self.action = np.insert(
            np.stack([self.walk(x) for x in np.delete(obs, [15, 30, 45, 64], axis=1)]),
            9,
            sim.CLOSED,
            axis=1,
        )
        self.action[:, sim.MOUTH] = sim.CLOSED
        targets = self.home + self.action
        if self.prev is not None:
            targets = self.mix * targets + (1 - self.mix) * self.prev
        self.prev = targets
        for _ in range(sim.SUBSTEPS):
            self.servo.apply(self.data, targets.ravel(), self.joints().ravel(), self.speeds().ravel(), 1.0)
            mj.mj_step(self.model, self.data)
            if not self.touch and self.data.ncon:
                a, b = self.owner[self.data.contact.geom].T
                self.touch = bool(((a * b > 0) & (a != b)).any())
        if not np.isfinite(self.q).all():
            raise ValueError("Unstable arena")


MODES = ("exchange", "orbit", "wedge")
INTERVAL, HORIZON = 20, 21  # 2.5 Hz team, 50 Hz gait, 200 Hz motors
RADIUS = 0.085


def layout(mode, seed):
    rng = np.random.default_rng(seed)
    r = rng.uniform(0.37, 0.45)
    angle = np.arange(4) * np.pi / 2 + np.pi / 4
    start = r * np.stack([np.cos(angle), np.sin(angle)], axis=1)
    if mode == "exchange":
        goal = -start
    elif mode == "orbit":
        goal = np.roll(start, -1, axis=0)
    elif mode == "wedge":
        start = np.array([[-0.4, -0.54], [-0.4, -0.18], [-0.4, 0.18], [-0.4, 0.54]])
        goal = np.array([[0.12, -0.43], [0.39, -0.145], [0.39, 0.145], [0.12, 0.43]])
    else:
        raise ValueError("Unknown formation")
    start += rng.uniform(-0.033, 0.033, (4, 2))
    goal = goal + rng.uniform(-0.022, 0.022, (4, 2))
    heading = np.arctan2(*(goal - start).T[::-1]) + rng.uniform(-0.18, 0.18, 4)
    return start, heading, goal


def lengths(v):
    return np.sqrt((v * v).sum(axis=-1))


def separation(xy):
    return float(lengths(xy[None, :, :] - xy[:, None, :])[np.triu_indices(4, 1)].min())


def observe(xy, yaw, goal, velocity):
    # Ego's route frame. No agent IDs or teammate destinations in the actor.
    delta = goal - xy
    dist = lengths(delta)
    forward = delta / np.maximum(dist[:, None], 0.001)
    left = forward[:, ::-1] * [-1, 1]
    axes = np.stack([forward, left], axis=-1)
    own = np.column_stack([dist, np.cos(yaw), np.sin(yaw)])
    heading = (own[:, None, 1:] @ axes)[:, 0, :]
    vel = (velocity[:, None, :] @ axes)[:, 0, :]
    offset = xy[None, :, :] - xy[:, None, :]
    peers = np.argsort(lengths(offset) + np.eye(4) * 10, axis=1)[:, :3]
    local = np.concatenate([offset @ axes, (velocity[None, :, :] - velocity[:, None, :]) @ axes], axis=-1)
    near = local[np.arange(4)[:, None], peers]
    return np.column_stack([dist, heading, vel, near.reshape(4, -1)]).astype("f")


def predict(weights, obs):
    for i in range(3):
        obs = obs @ weights[f"w{i}"].T + weights[f"b{i}"]
        if i != 2:
            obs = np.tanh(obs)
    return obs


class Episode:
    def __init__(self, folder, mode, seed, grip=1.0, volts=7.4):
        start, yaw, self.goal = layout(mode, seed)
        self.world = World(folder, start, yaw, seed, grip, volts)
        for _ in range(45):
            self.world.step(np.zeros((4, 3)))
        self.velocity = np.zeros((4, 2))
        self.height = self.world.q[:, 2].copy()
        self.closest = separation(start)
        self.frames = []
        self.record()

    def record(self):
        q = self.world.q[:, :7].copy()
        q[:, 2] -= self.height
        self.frames.append(np.column_stack([q, self.world.joints()]).round(5).tolist())

    def state(self):
        xy, yaw = self.world.pose()
        return observe(xy, yaw, self.goal, self.velocity), np.column_stack(
            [xy, np.cos(yaw), np.sin(yaw), self.velocity, self.goal]
        ).ravel().astype("f")

    def advance(self, action, record=False):
        before, _ = self.world.pose()
        # Steer away from the straight route and regulate pace. Recompute the
        # inner heading error every 80 ms to reject small stance disturbances.
        turn, pace = np.tanh(action).T
        for t in range(INTERVAL):
            if t % 4 == 0:
                xy, yaw = self.world.pose()
                delta = self.goal - xy
                dist = lengths(delta)
                offset = turn * 1.13 * np.clip((dist - 0.17) / 0.24, 0, 1)
                bearing = np.arctan2(delta[:, 1], delta[:, 0]) + offset - yaw
                error = np.arctan2(np.sin(bearing), np.cos(bearing))
                speed = (0.398 + 0.066 * pace) * np.clip((dist - 0.04) / 0.135, 0.0, 1.0)
                speed *= np.clip(1 - 0.32 * np.abs(error), 0.0, 1.0)
                cmd = np.column_stack([speed, np.zeros(4), np.clip(3.6 * error + 0.04, -1.52, 1.52)])
                cmd[dist < 0.057] = 0
            self.world.step(cmd)
            self.closest = min(self.closest, separation(self.world.q[:, :2]))
            if record and t % 2 == 1:
                self.record()
        self.velocity = (self.world.q[:, :2] - before) / (INTERVAL / sim.HZ)

    def score(self):
        dist = lengths(self.goal - self.world.q[:, :2])
        return dict(
            arrived=int((dist <= RADIUS).sum()),
            worst_m=float(dist.max()),
            mean_m=float(dist.mean()),
            closest_m=self.closest,
            contact=self.world.touch,
            upright=bool(self.world.tilt > 0.75),
            success=bool(dist.max() <= RADIUS and self.world.tilt > 0.75 and not self.world.touch),
        )
