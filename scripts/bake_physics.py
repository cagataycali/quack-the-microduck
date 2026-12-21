#!/usr/bin/env python3


import sys
import xml.etree.ElementTree as ET
from pathlib import Path

import mujoco
import numpy as np

TARGET = Path(__file__).resolve().parents[1] / "app" / "physics" / "duck.xml"


def hull(model, name):
    mesh = model.mesh(name).id
    graph = model.mesh_graph[model.mesh_graphadr[mesh] :]
    corners = model.mesh_vert[model.mesh_vertadr[mesh] + graph[2 + graph[0] : 2 + 2 * graph[0]]]
    turn = np.zeros(9)
    mujoco.mju_quat2Mat(turn, model.mesh_quat[mesh])
    return corners @ turn.reshape(3, 3).T + model.mesh_pos[mesh]


def strip(node, used):
    for child in list(node):
        if child.tag in ("camera", "light") or child.tag == "geom" and child.get("class") == "visual":
            node.remove(child)
            continue
        if child.tag == "geom":
            child.attrib.pop("material", None)
            used.add(child.get("mesh"))
        strip(child, used)


def line(values, digits):
    return " ".join(f"{v:.{digits}g}" for v in np.ravel(values))


def main(folder):
    model = mujoco.MjModel.from_xml_path(str(folder / "scene_allcollisions_backlash.xml"))
    root = ET.parse(folder / "robot_allcollisions_backlash.xml").getroot()
    world, asset, used = root.find("worldbody"), root.find("asset"), set()
    strip(world, used)
    asset.clear()
    for name in sorted(used - {None}):
        ET.SubElement(asset, "mesh", name=name, vertex=line(hull(model, name), 5))
    root.find("compiler").attrib.pop("meshdir")
    ET.SubElement(world, "geom", name="floor", type="plane", size="0 0 0.05")
    poses = ET.SubElement(root, "keyframe")
    for name in ("STAND", "SIT"):
        key = model.key(name)
        ET.SubElement(poses, "key", name=name, qpos=line(key.qpos, 6), ctrl=line(key.ctrl, 6))
    ET.indent(root, " ")
    TARGET.write_text(ET.tostring(root, encoding="unicode"))
    small = mujoco.MjModel.from_xml_path(str(TARGET))
    if not np.allclose(model.body_mass.sum(), small.body_mass.sum()) or not np.allclose(
        model.body_inertia, small.body_inertia, atol=1e-7
    ):
        raise SystemExit("The small model weighs something else than the original")
    print(f"{TARGET.name}: {TARGET.stat().st_size >> 10} KB, {small.body_mass.sum():.3f} kg")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
