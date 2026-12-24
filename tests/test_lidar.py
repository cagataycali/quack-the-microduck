"""The distance sensor: where its zones are in the camera picture, and what an agent hears about them."""

import asyncio
import math

import pytest

from app import lidar
from app.agent import make_tools
from app.control import Controller
from app.hardware import ray, unray
from app.sim import Simulator
from tests.conftest import brain_of, run_async
from tests.robot_answers import beside


class Filming(Simulator):
    """Its camera sits at its distance sensor and looks the same way."""

    def update(self, state):
        super().update({**state, "frames": beside(state["frames"]["tof"])})


@pytest.mark.parametrize("rotation", (0, 90, 180, 270))
def test_a_ray_goes_back_to_its_place_in_the_picture(rotation):
    lens = {"width": 960, "height": 540, "intrinsics": {"fx": 800, "fy": 790, "cx": 470, "cy": 280}}
    for x, y in ((0, 0), (0.5, -0.3), (-0.9, 0.8)):
        right, down, _ = ray(lens, rotation, x, y)
        assert unray(lens, rotation, right, down) == pytest.approx((x, y))


@run_async
async def test_the_zones_lie_in_the_picture_as_the_duck_sees_them(config, store):
    device = Filming()
    ctl = Controller(config, device, store)
    worker = asyncio.create_task(device.run())
    try:
        peer = ctl.join("owner")
        grid = await lidar.measure(device)
        assert len(grid["mm"]) == grid["rows"] * grid["cols"]
        spots, peer.views = lidar.spots(device), ["depth"]
        assert ctl.live(peer)["depth"]["seen"]["at"] == spots
        assert len(spots) == len(grid["mm"])
        seen = [(i % grid["cols"], i // grid["cols"], *spot) for i, spot in enumerate(spots) if spot]
        assert len(seen) > 8 and all(0 <= x <= 1 and 0 <= y <= 1 for *_, x, y in seen)
        # From left to right and from top to bottom, in the order of the grid.
        for row in {row for _, row, *_ in seen}:
            across = [x for _, r, x, _ in sorted(seen) if r == row]
            assert across == sorted(across)
        for col in {col for col, *_ in seen}:
            down = [y for c, _, _, y in sorted(seen) if c == col]
            assert down == sorted(down)
        brain = brain_of(ctl)
        tools = {
            tool.tool_name: tool
            for tool in make_tools(brain.fleet, brain.moves, brain.firmware, peer, asyncio.Queue())
        }
        done = await tools["duck_lidar"]()
        assert done["status"] == "success" and "nearest thing is" in done["content"][0]["text"]
    finally:
        worker.cancel()
        await asyncio.gather(worker, return_exceptions=True)


def test_the_distances_in_words():
    mm = [None] * 64
    mm[8 * 7 + 0], mm[8 * 3 + 4], mm[7] = 230, 900, 1500
    said = lidar.words({"rows": 8, "cols": 8, "mm": mm})
    assert "nearest thing is 0.23 m away, left and low" in said
    assert "high: left –, middle –, right 1.50" in said and "middle 0.90" in said
    assert lidar.words({"rows": 1, "cols": 1, "mm": [None]}).endswith("nothing in reach.")
    assert "says nothing" in lidar.words(None) and math.isfinite(lidar.START)
