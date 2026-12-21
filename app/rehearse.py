import json
import math
import sys
from pathlib import Path

MODEL = Path(__file__).parent / "physics" / "duck.xml"
JOINTS = (
    "left_hip_yaw",
    "left_hip_roll",
    "left_hip_pitch",
    "left_knee",
    "left_ankle",
    "neck_pitch",
    "head_pitch",
    "head_yaw",
    "head_roll",
    "mouth",
    "right_hip_yaw",
    "right_hip_roll",
    "right_hip_pitch",
    "right_knee",
    "right_ankle",
)
HOME = (
    0.0,
    -0.0873,
    -0.4579,
    -0.0049,
    0.4530,
    0.3491,
    0.3491,
    0.0,
    0.0,
    0.0,
    0.0,
    0.0873,
    0.4579,
    0.0049,
    -0.4530,
)
MOUTH, CLOSED = 9, -math.radians(5)
SHAPES = {(61, 14): "legacy", (65, 15): "mouth"}
HZ, SUBSTEPS = 50, 4
MEMORY = 3 << 30


def limits():
    import resource

    for kind, amount in (
        (resource.RLIMIT_CPU, 60),
        (resource.RLIMIT_AS, MEMORY),
        (resource.RLIMIT_FSIZE, 0),
    ):
        try:
            resource.setrlimit(kind, (amount, amount))
        except (ValueError, OSError):
            pass


class Network:
    def __init__(self, path):
        import numpy as np
        import onnxruntime

        options = onnxruntime.SessionOptions()
        options.intra_op_num_threads = options.inter_op_num_threads = 1
        options.log_severity_level = 4

        self.session = onnxruntime.InferenceSession(
            Path(path).read_bytes(), options, providers=["CPUExecutionProvider"]
        )
        self.np = np
        inputs, outputs = self.session.get_inputs(), self.session.get_outputs()
        sizes = (inputs[0].shape[-1], outputs[0].shape[-1])
        if sizes not in SHAPES:
            raise ValueError(f"this network is for another robot ({sizes[0]} inputs, {sizes[1]} outputs)")
        self.mouth = SHAPES[sizes] == "mouth"
        self.owns_mouth = (
            self.mouth and self.session.get_modelmeta().custom_metadata_map.get("mouth") == "policy"
        )
        self.first, self.names = inputs[0].name, [o.name for o in outputs]
        self.memory = {
            i.name: np.zeros([d if isinstance(d, int) else 1 for d in i.shape], np.float32)
            for i in inputs[1:]
        }

    def __call__(self, observation):
        answer = self.session.run(
            None, {self.first: observation[None].astype(self.np.float32), **self.memory}
        )

        self.memory = dict(zip(self.memory, answer[1:], strict=False))
        if not self.np.isfinite(answer[0]).all():
            raise ValueError("the network returned numbers that are not finite")
        return answer[0].reshape(-1)


class Servos:
    kp, volts = 200, 7.4
    error_gain = 4096 / math.tau / (256 * 885)

    def __init__(self, model):
        import mujoco
        import numpy as np

        self.np, self.model = np, model
        kinds = json.loads((MODEL.parent / "servos.json").read_text())
        metal = [name.endswith(("hip_pitch", "knee")) or name == "neck_pitch" for name in JOINTS]
        for key in kinds["plastic"]:
            setattr(self, key, np.array([kinds["metal" if m else "plastic"][key] for m in metal]))
        self.current = np.where(metal, kinds["metal"]["current_limit"], 1e6)

        model.actuator_gainprm[:, 0], model.actuator_biasprm[:] = 1, 0
        model.actuator_ctrllimited[:], model.actuator_forcerange[:] = 0, [-1.2, 1.2]
        self.dofs = np.array([model.jnt_dofadr[model.joint(name).id] for name in JOINTS])
        model.dof_armature[self.dofs], model.dof_damping[self.dofs] = self.armature, self.friction_viscous
        model.dof_solref[self.dofs], model.dof_solimp[self.dofs] = (
            [-5e4, -2e2],
            [0.99, 0.9999, 0.001, 0.5, 2],
        )
        self.friction_type = mujoco.mjtConstraint.mjCNSTR_FRICTION_DOF.value

        self.random, self.queue = np.random.default_rng(7), []

    def apply(self, data, target, position, speed, stiffness):
        np = self.np
        self.queue = [*self.queue[1:], target]
        goal = self.queue[-1 - int(self.random.integers(3, 7))]
        drive = self.kt * speed
        span = np.sqrt(drive**2 + 4 * self.volts * self.R * self.current)
        duty = (goal - position) * self.kp * stiffness * self.error_gain
        duty = np.clip(
            np.clip(duty, (drive - span) / (2 * self.volts), (drive + span) / (2 * self.volts)), -1, 1
        )
        data.ctrl[:] = self.kt * (self.volts * duty - drive) / self.R

        rubbing = data.efc_type == self.friction_type
        friction = np.zeros(self.model.nv)
        friction[data.efc_id[rubbing]] = data.efc_force[rubbing]
        motor = data.qfrc_actuator[self.dofs]
        load = (data.qfrc_constraint - data.qfrc_bias - friction)[self.dofs]
        slow = np.exp(-(np.abs(speed / self.dtheta_stribeck) ** self.alpha))
        opposed = np.sign(load) != np.sign(motor)
        squared = np.where(
            np.abs(load) < np.abs(motor),
            self.load_friction_external_quad * load**2,
            self.load_friction_motor_quad * motor**2,
        )
        self.model.dof_frictionloss[self.dofs] = (
            self.friction_base
            + np.abs(load * self.load_friction_external - motor * self.load_friction_motor)
            + slow
            * (
                self.friction_stribeck
                + squared * opposed
                + np.abs(
                    load * self.load_friction_external_stribeck - motor * self.load_friction_motor_stribeck
                )
            )
        )


class Duck:
    def __init__(self, seated):
        import mujoco
        import numpy as np

        self.mj, self.np = mujoco, np
        self.model = mujoco.MjModel.from_xml_path(str(MODEL))
        self.model.opt.timestep = 1 / HZ / SUBSTEPS
        self.data = mujoco.MjData(self.model)

        self.at = np.array(
            [
                [self.model.jnt_qposadr[self.model.joint(n).id] for n in (name, f"passive_{name}_backlash")]
                for name in JOINTS
            ]
        )
        self.home = np.array(HOME)
        self.action = np.zeros(15)
        self.previous = None
        self.servos = Servos(self.model)
        mujoco.mj_setConst(self.model, self.data)
        mujoco.mj_resetDataKeyframe(self.model, self.data, 1 if seated else 0)
        if not seated:
            self.data.qpos[2] = 0.12
            self.data.qpos[self.at[:, 0]] = self.home
        self.servos.queue = [self.joints()] * 7
        mujoco.mj_forward(self.model, self.data)

    def joints(self):
        return self.data.qpos[self.at].sum(1)

    def speeds(self):
        return self.data.qvel[self.at - 1].sum(1)

    def gravity(self):
        turn = self.np.zeros(9)
        self.mj.mju_quat2Mat(turn, self.data.qpos[3:7])
        return -turn.reshape(3, 3).T[:, 2]

    def step(self, network, twist, scale, stiffness):
        np, data = self.np, self.data
        keep = np.arange(15) if network.mouth else np.delete(np.arange(15), MOUTH)
        command = np.zeros(13)
        command[:3] = twist
        observation = np.concatenate(
            [
                data.qvel[3:6],
                self.gravity(),
                (self.joints() - self.home)[keep],
                self.speeds()[keep],
                self.action[keep],
                command,
                [CLOSED] if network.mouth else [],
            ]
        )
        raw = network(observation)
        action = np.zeros(15)
        action[keep] = raw
        if not network.owns_mouth:
            action[MOUTH] = CLOSED / scale
        self.action = action
        targets = self.home + scale * action
        if self.previous is not None:
            mix = np.full(15, 0.7)
            mix[5:9], mix[MOUTH] = 0.5, 1
            targets = mix * targets + (1 - mix) * self.previous
        self.previous = targets
        for _ in range(SUBSTEPS):
            self.servos.apply(data, targets, self.joints(), self.speeds(), stiffness)
            self.mj.mj_step(self.model, data)
        if not np.isfinite(data.qpos).all():
            raise ValueError("the physics became unstable")

    def lowest(self):
        data = self.data
        low = math.inf
        for geom in range(self.model.ngeom):
            mesh = self.model.geom_dataid[geom]
            if mesh < 0 or self.model.geom_bodyid[geom] == 0:
                continue
            at, count = self.model.mesh_vertadr[mesh], self.model.mesh_vertnum[mesh]
            up = data.geom_xmat[geom].reshape(3, 3)[2]
            low = min(
                low, float((self.model.mesh_vert[at : at + count] @ up).min() + data.geom_xpos[geom][2])
            )
        return low


def rehearse(job):
    import numpy as np

    seated = job.get("seated", False)
    policy, stand = Network(job["policy"]), Network(job["stand"])
    seat = Network(job["seat"]) if seated else None
    duck = Duck(seated)
    phase, twist, idle = job.get("phase"), job.get("twist") or [0, 0, 0], job.get("idle") or [0, 0, 0]

    def rest(seconds):
        for _ in range(round(seconds * HZ)):
            duck.step(seat or stand, [1, 0, 0] if seated else [0, 0, 0], 1.0, 1.0 if seated else 0.8)

    rest(1.5)
    start = duck.data.qpos[:7].copy()
    heading = 2 * math.atan2(start[6], start[3])
    cos, sin = math.cos(heading), math.sin(heading)
    frames, gap = [], 0.0
    floor = duck.lowest()

    def record():
        nonlocal gap
        q = duck.data.qpos
        x, y = q[0] - start[0], q[1] - start[1]

        w, i, j, k = q[3:7]
        half, turn = math.cos(-heading / 2), math.sin(-heading / 2)
        quat = [half * w - turn * k, half * i - turn * j, half * j + turn * i, half * k + turn * w]
        frames.append(
            [
                round(float(v), 4)
                for v in (cos * x + sin * y, -sin * x + cos * y, q[2] - start[2], *quat, *duck.joints())
            ]
        )
        gap = max(gap, duck.lowest() - floor)

    record()
    seconds, unwind = job["seconds"], job.get("unwind_s") or 0
    for tick in range(round((seconds + unwind) * HZ)):
        now = tick / HZ
        if phase:
            angle = math.tau * now / phase
            command = [math.cos(angle), math.sin(angle), 0]
        else:
            command = twist if now < seconds else idle

        still = not phase and math.hypot(*command) < 0.05
        scale = job.get("scale") or (1.0 if still or seated or phase else 0.9)
        duck.step(policy, command, scale, 0.8 if still and not seated else 1.0)
        record()
    rest_from = len(frames)
    for _ in range(round(2 * HZ)):
        rest(1 / HZ)
        record()
    upright = -float(duck.gravity()[2])
    spoke = np.array(frames)
    return {
        "frames": frames,
        "handover": rest_from,
        "ok": bool(upright > 0.8 and duck.data.qpos[2] > start[2] - 0.03),
        "travel": round(float(math.hypot(*spoke[-1][:2])), 3),
        "height": round(float(gap), 3),
    }


def main():
    limits()
    try:
        answer = rehearse(json.load(sys.stdin))
    except Exception as exc:
        answer = {"error": str(exc)[:300] or type(exc).__name__}
    json.dump(answer, sys.stdout)


if __name__ == "__main__":
    main()
