"""Authenticated, bounded simulations. All weights and XML are local to the server."""

import asyncio
from pathlib import Path
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field

Coord = Annotated[float, Field(ge=-0.62, le=0.62, allow_inf_nan=False)]


class Trial(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    mode: Literal["exchange", "orbit", "wedge"]
    policy: Literal["team", "direct"]
    seed: int = Field(ge=1, le=999999)
    targets: list[Annotated[list[Coord], Field(min_length=2, max_length=2)]] | None = Field(
        default=None, min_length=4, max_length=4
    )


def evaluate(folder: Path, trial: Trial):
    import numpy as np

    from .arena import HORIZON, RADIUS, Episode, predict, separation

    if trial.targets is not None and separation(np.array(trial.targets)) < 0.21:
        raise HTTPException(422, "Keep targets at least 21 cm apart.")
    weights = None
    if trial.policy == "team":
        with np.load(folder / "actor.npz", allow_pickle=False) as model:
            weights = {}
            for i, shape in enumerate(((48, 17), (48, 48), (2, 48))):
                for key, size in ((f"w{i}", shape), (f"b{i}", shape[:1])):
                    a = model[key]
                    if a.dtype != np.float32 or a.shape != size or not np.isfinite(a).all():
                        raise ValueError("Invalid actor")
                    weights[key] = a
    sim = Episode(folder, trial.mode, trial.seed)
    if trial.targets is not None:
        sim.goal = np.array(trial.targets)
    contact_frame = None
    for _ in range(HORIZON):
        action = predict(weights, sim.state()[0]) if weights is not None else np.zeros((4, 2))
        sim.advance(action, record=True)
        if contact_frame is None and sim.world.touch:
            contact_frame = len(sim.frames) - 1
    return {
        "frames": sim.frames,
        "fps": 25,
        "targets": sim.goal.tolist(),
        "radius": RADIUS,
        "score": sim.score(),
        "contact_by_frame": contact_frame,
    }


def router(folder: Path):
    routes = APIRouter()
    slots = asyncio.Semaphore(2)

    def render(trial):
        # Keep both physics and serialization off the control event loop.
        return JSONResponse(evaluate(folder / "arena", trial))

    @routes.post("/api/arena")
    async def run(trial: Trial):
        if slots.locked():
            raise HTTPException(429, "The arena is busy. Try again in a moment.")
        async with slots:
            try:
                return await asyncio.to_thread(render, trial)
            except FileNotFoundError:
                raise HTTPException(
                    503, "Arena weights are missing. Install the team model on the dashboard host."
                )
            except (ValueError, KeyError):
                raise HTTPException(503, "Check the local arena weights and physics model.")

    return routes
