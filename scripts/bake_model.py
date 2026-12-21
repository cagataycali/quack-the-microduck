import json
import struct
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

import numpy as np
from scipy.spatial.transform import Rotation

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from app.protocol import STAND

ORDER = (
    "left_hip_yaw left_hip_roll left_hip_pitch left_knee left_ankle "
    "neck_pitch head_pitch head_yaw head_roll mouth "
    "right_hip_yaw right_hip_roll right_hip_pitch right_knee right_ankle"
).split()
HIDDEN = {
    "pcb__raspberry_pi_zero_2_w",
    "elec_rpi_robot_hat_pcb",
    "power_support",
    "banana_pcb_locker",
    "motor_support",
}
STL = np.dtype([("normal", "<f4", 3), ("points", "<f4", (3, 3)), ("attr", "u2")])


def unit(x):
    return x / np.maximum(1e-10, np.linalg.norm(x, axis=-1, keepdims=True))


def load(path):
    triangles = np.fromfile(path, dtype=STL, offset=84)["points"]

    verts, inv = np.unique(np.rint(triangles.reshape(-1, 3) * 1e5), axis=0, return_inverse=True)
    verts = verts.astype(np.float32) / 1e5
    indices = inv.reshape(-1, 3)
    a, b, c = verts[indices].transpose(1, 0, 2)
    normals = unit(np.cross(b - a, c - a))
    valid = np.sum(normals**2, axis=1) > 0.1
    indices, normals = indices[valid], normals[valid]
    ids = indices.ravel()
    corners = np.repeat(normals, 3, axis=0)

    e1 = unit(verts[np.roll(indices, 1, axis=1)] - verts[indices])
    e2 = unit(verts[np.roll(indices, -1, axis=1)] - verts[indices])
    weight = np.arccos((e1 * e2).sum(axis=2).clip(-1, 1)).reshape(-1, 1)
    smooth = np.zeros_like(corners)
    order = ids.argsort()
    counts = np.bincount(ids)
    starts = np.cumsum(counts) - counts
    for offset in range(int(counts.max())):
        at = np.flatnonzero(counts[ids] > offset)
        adjacent = order[starts[ids[at]] + offset]
        similar = (corners[at] * corners[adjacent]).sum(axis=1) > 0.78
        smooth[at[similar]] += (corners[adjacent] * weight[adjacent])[similar]
    packed = np.column_stack((ids, np.rint(127 * unit(smooth)).astype(int)))
    unique, faces = np.unique(packed, axis=0, return_inverse=True)
    assert len(unique) < 65536, path
    return verts[unique[:, 0]], unique[:, 1:].astype("i1"), faces.reshape(-1, 3).astype("<u2")


def transform(item):
    xyz = np.array(item["p"])
    rot = Rotation.from_quat(item["q"]).as_matrix()
    return np.vstack((np.column_stack((rot, xyz)), [0, 0, 0, 1]))


def pose(node):
    return dict(
        p=list(map(float, node.attrib["pos"].split())),
        q=np.roll(np.fromstring(node.attrib["quat"], sep=" "), -1).tolist(),
    )


def occlusion(bodies, parts, meshes):
    world = []
    for body in bodies:
        base = np.eye(4) if body["parent"] < 0 else world[body["parent"]]
        spin = np.eye(4)
        if body["joint"] >= 0:
            spin[:3, :3] = Rotation.from_rotvec([0, 0, STAND[body["joint"]]]).as_matrix()
        world.append(base @ transform(body) @ spin)
    points, normals, samples = [], [], []
    rng = np.random.default_rng(42)
    for part in parts:
        matrix = world[part["body"]] @ transform(part)
        pos, n, faces = meshes[part["mesh"]]
        p = (pos @ matrix[:3, :3].T + matrix[:3, 3]) * 1000
        points.append(p)
        normals.append(n @ matrix[:3, :3].T / 127)
        a, b, c = p[faces].transpose(1, 0, 2)
        area = np.linalg.norm(np.cross(b - a, c - a), axis=1) / 2
        idx = rng.choice(len(a), int(area.sum() * 3), p=area / area.sum())
        w = rng.dirichlet(np.ones(3), size=len(idx))
        samples.append((p[faces[idx]] * w[..., None]).sum(axis=1))
    p, n = np.vstack(points).astype("f"), np.vstack(normals).astype("f")
    cloud = np.vstack([p, *samples]).astype("f")
    total = np.zeros(len(n))
    lit = np.zeros_like(total)
    size = 640
    for i in range(48):
        z = 1 - 2 * (i + 0.5) / 48
        radius = np.sqrt(1 - z * z)
        d = np.array([radius * np.cos(i * 2.4), radius * np.sin(i * 2.4), z], dtype="f")
        right = unit(np.cross(d, [0, 0, 1]))
        m = np.array([right, np.cross(right, d), d], dtype="f")
        u, v, depth = m @ (cloud - np.array([0, 0, 120], dtype="f")).T
        slot = (np.rint(u * 1.4).astype(int) + size // 2) * size + np.rint(v * 1.4).astype(int) + size // 2
        surface = np.full(size * size, -np.inf, dtype="f")
        np.maximum.at(surface, slot, depth)
        shadow = surface[slot[: len(p)]] - depth[: len(p)]
        weight = np.maximum(n @ d, 0)
        lit += weight * np.clip(1.4 - shadow, 0, 1)
        total += weight
    light = np.clip(lit / np.maximum(total, 0.001), 0, 1)
    print("Bounds (mm)", p.min(0), p.max(0))
    result = {}
    offset = 0
    for part, vertices in zip(parts, points):
        factor = light[offset : offset + len(vertices)]
        key = part["mesh"]
        result[key] = np.maximum(result.get(key, 0), factor)
        offset += len(vertices)
    return result


def main(folder):
    root = ET.parse(folder / "robot_walk.xml")
    bodies, parts, meshes = [], [], {}

    def walk(body, parent):
        index = len(bodies)
        joint = body.find("joint")
        item = dict(
            parent=parent, joint=ORDER.index(joint.get("name")) if joint is not None else -1, **pose(body)
        )
        bodies.append(item)
        for geom in body.findall("geom"):
            key = geom.get("mesh")
            if geom.get("class") != "visual" or not key or key in HIDDEN:
                continue
            if key not in meshes:
                meshes[key] = load(folder / "assets" / f"{key}.stl")
            parts.append(dict(body=index, mesh=key, **pose(geom)))
        for child in body.findall("body"):
            walk(child, index)

    walk(root.find("worldbody/body"), -1)
    ao = occlusion(bodies, parts, meshes)
    chunks = bytearray()
    catalog = {}
    for name, (v, n, f) in meshes.items():
        lo = v.min(axis=0)
        span = np.maximum(v.max(axis=0) - lo, 1e-8)
        catalog[name] = dict(
            offset=len(chunks), vertices=len(v), triangles=len(f), lo=lo.tolist(), span=span.tolist()
        )
        chunks += np.rint((v - lo) / span * 65535).astype("<u2").tobytes()
        chunks += n.tobytes()
        chunks += np.rint(ao[name] * 255).astype("u1").tobytes()
        chunks += f.tobytes()
    data = dict(bodies=bodies, parts=parts, meshes=catalog, joints=ORDER, stand=STAND)
    meta = json.dumps(data, separators=(",", ":")).encode()
    meta += b" " * (-len(meta) % 4)
    dest = ROOT / "frontend/public/duck.bin"
    raw = struct.pack("<4sI", b"MDK1", len(meta)) + meta + chunks
    optimized = subprocess.run(
        ["node", ROOT / "frontend" / "tools" / "optimize-model.mjs"],
        input=raw,
        stdout=subprocess.PIPE,
        check=True,
    )
    dest.write_bytes(optimized.stdout)
    print(len(meshes), "meshes,", len(parts), "parts,", dest.stat().st_size, "bytes")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
