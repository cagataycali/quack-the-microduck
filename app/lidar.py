"""What the distance sensor in a duck's head measures: where each of its zones is in the camera picture, and in words."""

import asyncio
import time

from .hardware import unray
from .protocol import part, rotate, vector

# How long to wait for a first measurement. The robot starts the sensor only while somebody wants it.
START = 2.5
ROWS, COLUMNS = ("high", "at eye level", "low"), ("left", "middle", "right")


def spots(device):
    """For every zone, in the order of `Device.depths`, where what it hit is in the camera picture: shares of its width
    and height. None for a zone without a distance, or outside the picture."""
    grid, order = device.depths(), device.zones()
    frames = part(device.state or {}, "frames") or {}
    sensor, camera = part(frames, "tof") or {}, part(frames, "camera") or {}
    if (
        grid is None
        or len(device.beams) != len(order)
        or not all(vector(at.get("pos"), 3) and vector(at.get("quat"), 4) for at in (sensor, camera))
        or not any(camera["quat"])
    ):
        return None
    w, *axis = camera["quat"]
    found = []
    for i, mm in zip(order, grid["mm"]):
        spot = None
        if mm:
            way = rotate(sensor["quat"], device.beams[i])
            point = [p + way[k] * mm / 1000 - camera["pos"][k] for k, p in enumerate(sensor["pos"])]
            right, down, ahead = rotate([w, *(-v for v in axis)], point)
            if ahead > 0.01:
                x, y = unray(device.video, device.rotation, right / ahead, down / ahead)
                if max(abs(x), abs(y)) <= 1:
                    spot = [round((x + 1) / 2, 4), round((y + 1) / 2, 4)]
        found.append(spot)
    return found


def words(grid):
    """The nearest thing, and the nearest in each ninth of what the sensor sees."""
    if grid is None:
        return "The distance sensor in the head says nothing now."
    rows, cols, mm = grid["rows"], grid["cols"], grid["mm"]
    ninths = {}
    for i, away in enumerate(mm):
        if away:
            at = i // cols * 3 // rows, i % cols * 3 // cols
            ninths[at] = min(away, ninths.get(at, away))
    if not ninths:
        return "Distance sensor in the head: nothing in reach."
    row, column = min(ninths, key=ninths.get)
    said = [
        f"{name}: "
        + ", ".join(
            f"{c} {ninths[r, k] / 1000:.2f}" if (r, k) in ninths else f"{c} –"
            for k, c in enumerate(COLUMNS)
        )
        for r, name in enumerate(ROWS)
    ]
    return (
        f"Distance sensor in the head: the nearest thing is {ninths[row, column] / 1000:.2f} m away, "
        f"{COLUMNS[column]} and {ROWS[row]}. The nearest in metres, {'; '.join(said)}."
    )


async def measure(device, wait=START):
    """A measurement from now on, or None when the sensor stays silent. It starts the sensor when it rests."""
    began = time.monotonic()
    while time.monotonic() - began < wait:
        device.watch("depth")
        if device.samples.get("depth", 0) >= began:
            return device.depths()
        if device.trouble.get("depth") and time.monotonic() - began > 0.5:
            # This duck has no such sensor, or it is broken.
            return None
        await asyncio.sleep(0.05)
    return None
