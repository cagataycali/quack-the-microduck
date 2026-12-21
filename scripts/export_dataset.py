import argparse
import base64
import io
import json
import subprocess
import sys
from contextlib import contextmanager, nullcontext
from pathlib import Path
from zipfile import ZipFile

ODOMETRY = ["x_m", "y_m", "yaw_rad"]
IMU = ["gyro_x_rad_s", "gyro_y_rad_s", "gyro_z_rad_s", "quat_w", "quat_x", "quat_y", "quat_z"]


def feature(names):
    return {"dtype": "float32", "shape": (len(names),), "names": names}


def odometry(frame):
    odom = frame.get("odom") or {}
    position, yaw = odom.get("position"), odom.get("yaw")
    return None if not position or yaw is None else [*position[:2], yaw]


def inertia(frame):
    imu = frame.get("imu") or {}
    values = [*(imu.get("gyro") or []), *(imu.get("quat") or [])]
    return values if len(values) == len(IMU) and None not in values else None


def create(args, schema):
    from lerobot.datasets.lerobot_dataset import LeRobotDataset

    joints, twist = schema["joints"], schema["twist"]
    features = {
        "observation.state": feature(joints),
        "action": feature(joints if args.action == "targets" else twist),
        "requested": feature(twist),
        "applied": feature(twist),
        "timing": feature(["elapsed_s", "state_age_s"]),
        "quality": feature(["limited", "fallen", "simulated"]),
    }
    if args.sensors:
        features["observation.odometry"] = feature(ODOMETRY)
        features["observation.imu"] = feature(IMU)
    if args.camera or args.render_sim:
        features["observation.images.head"] = {
            "dtype": "image",
            "shape": (3, 240, 320),
            "names": ["channels", "height", "width"],
        }
    return LeRobotDataset.create(
        repo_id="local/microduck",
        root=args.output,
        robot_type="microduck",
        fps=schema["fps"],
        features=features,
        use_videos=False,
    )


def exclude(args, run, frames, fps):
    if args.render_sim and run["mode"] != "sim":
        return "only simulated runs can be rendered"
    if args.mode and args.mode != run["mode"]:
        return "mode"
    if args.outcome and args.outcome != run["outcome"]:
        return "outcome"
    if run["status"] in ("interrupted", "offline", "shutdown", "changed", "paused"):
        return run["status"]
    if len(frames) < 2 or any(
        not i <= round(f["t"] * fps, 6) < i + 1 or f["state_age"] > 0.25 for i, f in enumerate(frames)
    ):
        return "missing or stale telemetry"
    if any(f[args.action] is None for f in frames):
        return "missing action"
    if args.camera and any(f["image"] is None for f in frames):
        return "incomplete camera"
    if getattr(args, "sensors", False) and any(odometry(f) is None or inertia(f) is None for f in frames):
        return "missing odometry or IMU"
    return ""


@contextmanager
def simulator():
    tool = Path(__file__).resolve().parents[1] / "frontend/tools/render-camera.mjs"
    with subprocess.Popen(["node", str(tool)], stdin=subprocess.PIPE, stdout=subprocess.PIPE) as browser:

        def render(frame):
            state = {key: frame[key] for key in ("joints", "pose", "body", "room", "games")}
            browser.stdin.write(json.dumps(state).encode() + b"\n")
            browser.stdin.flush()
            line = browser.stdout.readline()
            if not line:
                raise RuntimeError("Camera renderer stopped")
            return base64.b64decode(line)

        try:
            yield render
        finally:
            browser.stdin.close()


def convert(args, render):
    import numpy as np
    from PIL import Image

    ds = None
    seen = set()
    total = 0
    schema = None
    try:
        for path in args.archives:
            with ZipFile(path) as archive:
                current = json.loads(archive.read("schema.json"))
                same = ("format", "fps", "joints", "twist")
                if current["format"] != "microduck-runs/v1" or (
                    schema and any(current[k] != schema[k] for k in same)
                ):
                    raise ValueError("Incompatible dataset schema")
                schema = current
                for name in archive.namelist():
                    if not name.endswith("/run.json"):
                        continue
                    folder = name.removesuffix("run.json")
                    run = json.loads(archive.read(name))
                    if run["id"] in seen:
                        continue
                    frames = [
                        json.loads(line) for line in archive.read(folder + "frames.jsonl").splitlines()
                    ]
                    if reason := exclude(args, run, frames, schema["fps"]):
                        print(f"Skipping {run['id']} ({reason})", file=sys.stderr)
                        continue
                    if ds is None:
                        ds = create(args, schema)
                        (args.output / "reasoning").mkdir()
                    for f in frames:
                        frame = {
                            "task": run["task"],
                            "observation.state": np.asarray(f["joints"], dtype=np.float32),
                            "action": np.asarray(f[args.action], dtype=np.float32),
                            "applied": np.asarray(f["applied"], dtype=np.float32),
                            "requested": np.asarray(f["requested"], dtype=np.float32),
                            "timing": np.asarray([f["t"], f["state_age"]], dtype=np.float32),
                            "quality": np.asarray(
                                [bool(f["limited_by"]), bool(f["safety"]["fallen"]), run["mode"] == "sim"],
                                dtype=np.float32,
                            ),
                        }
                        if args.sensors:
                            frame["observation.odometry"] = np.asarray(odometry(f), dtype=np.float32)
                            frame["observation.imu"] = np.asarray(inertia(f), dtype=np.float32)
                        if args.camera or render:
                            pixels = (
                                render(f)
                                if render
                                else archive.read(folder + f"camera/{f['image']:06d}.jpg")
                            )
                            with Image.open(io.BytesIO(pixels)) as image:
                                frame["observation.images.head"] = np.asarray(
                                    image.convert("RGB").resize((320, 240))
                                )
                        ds.add_frame(frame)
                    ds.save_episode()
                    stem = args.output / "reasoning" / f"episode_{total:06d}"
                    trace = json.loads(archive.read(folder + "ecot.json"))
                    trace.update(
                        episode_index=total,
                        action=args.action,
                        run=run,
                        camera="synthetic" if render else "robot" if args.camera else None,
                    )
                    for chunk in trace["action_chunks"]:
                        lo, hi = chunk["frames"]
                        chunk["actions"] = [f[args.action] for f in frames[lo : hi + 1]]
                    stem.with_suffix(".ecot.json").write_text(json.dumps(trace, ensure_ascii=False))
                    for key in ("events", "frames"):
                        stem.with_suffix(f".{key}.jsonl").write_bytes(archive.read(folder + key + ".jsonl"))
                    seen.add(run["id"])
                    total += 1
    finally:
        if ds is not None:
            ds.finalize()
    if not total:
        raise SystemExit("No matching complete episodes")
    print(f"Saved {total} episodes to {args.output}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(
        description="Build a local LeRobot v3 dataset from Duck run ZIP files."
    )
    parser.add_argument("archives", type=Path, nargs="+")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--mode", choices=("sim", "robot"))
    parser.add_argument("--outcome", choices=("success", "partial", "failure", "unrated"))
    parser.add_argument("--action", choices=("applied", "targets"), default="applied")
    parser.add_argument("--sensors", action="store_true", help="add odometry and IMU, and require them")
    cameras = parser.add_mutually_exclusive_group()
    cameras.add_argument("--camera", action="store_true")
    cameras.add_argument("--render-sim", action="store_true")
    options = parser.parse_args()
    with simulator() if options.render_sim else nullcontext() as render:
        convert(options, render)
