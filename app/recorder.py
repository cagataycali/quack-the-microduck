import asyncio
import gzip
import json
import re
import time

from fastapi import APIRouter, HTTPException, Response

from . import navigate
from .control import rounded
from .episodes import finite
from .protocol import Refused

LONGEST = 600
NAME = re.compile(r"([0-9]{10,13})-([0-9]{1,4})\.json\.gz")


class Recorder:
    def __init__(self, controller):
        self.controller, self.store = controller, controller.store
        self.folder = controller.cfg.folder / "recordings"
        self.task = None
        self.ending = asyncio.Event()

    def takes(self):
        found = (NAME.fullmatch(p.name) for p in self.folder.glob("*.json.gz"))
        items = [
            {"id": m[0].removesuffix(".json.gz"), "ts": int(m[1]), "seconds": int(m[2])} for m in found if m
        ]
        return sorted(items, key=lambda item: -item["ts"])

    def path(self, key):
        path = self.folder / (key + ".json.gz")
        if not NAME.fullmatch(path.name) or not path.is_file():
            raise HTTPException(404, "That recording is gone")
        return path

    def start(self):
        if self.task and not self.task.done():
            raise Refused("Already recording")
        if not self.controller.device.online():
            raise Refused("Nothing to record while the duck is offline")
        self.ending.clear()
        self.controller.recording = time.monotonic()
        self.task = asyncio.create_task(self.capture())

    async def stop(self):
        if not self.task or self.task.done():
            raise Refused("Not recording")
        self.ending.set()
        await asyncio.shield(self.task)

    async def close(self):
        if self.task and not self.task.done():
            await self.stop()

    def frame(self, at, where):
        state = self.controller.device.state
        self.controller.device.watch("map")
        pose = where.now()
        battery = (self.controller.device.health or {}).get("battery") or {}
        effect = self.controller.effect if self.controller.effect_until > time.monotonic() else None
        return {
            "t": round(at, 2),
            "joints": rounded(state.get("joints")),
            "pose": rounded(state.get("sim_pose")),
            "body": rounded(state.get("sim_body")),
            "policy": state.get("policy"),
            "effect": effect,
            "move": rounded((state.get("move") or {}).get("applied")),
            "battery": battery.get("percent"),
            "odom": state.get("odom"),
            "imu": state.get("imu"),
            "map_pose": [round(v, 4) for v in pose] if pose else None,
        }

    async def capture(self):
        started, began = int(time.time()), time.monotonic()
        frames = []
        where = navigate.Where(self.controller.device)
        self.controller.note("operator", "record", "Started a recording")
        try:
            while not self.ending.is_set() and (at := time.monotonic() - began) < LONGEST:
                self.controller.request_link()
                if self.controller.device.online():
                    frames.append(finite(self.frame(at, where)))
                await asyncio.sleep(1 / 15)
        finally:
            self.controller.recording = None
        if frames:
            name = f"{started}-{max(1, round(frames[-1]['t']))}.json.gz"
            await asyncio.to_thread(
                self.write, name, {"name": self.controller.cfg.name, "ts": started, "frames": frames}
            )
            self.controller.note(
                "operator", "record", f"Saved a recording of {max(1, round(frames[-1]['t']))} seconds"
            )

    def write(self, name, data):
        self.folder.mkdir(mode=0o700, parents=True, exist_ok=True)
        part = self.folder / (name + ".part")
        part.write_bytes(gzip.compress(json.dumps(data, separators=(",", ":")).encode()))
        part.rename(self.folder / name)


def router(recorder):
    api = APIRouter(prefix="/api/recordings")

    @api.get("")
    async def takes(duck: str = ""):
        return {"takes": recorder(duck).takes()}

    @api.post("")
    async def start(duck: str = ""):
        recorder(duck).start()
        return {"takes": recorder(duck).takes()}

    @api.post("/stop")
    async def stop(duck: str = ""):
        await recorder(duck).stop()
        return {"takes": recorder(duck).takes()}

    @api.get("/{key}")
    async def read(key: str, duck: str = ""):
        data = await asyncio.to_thread(recorder(duck).path(key).read_bytes)
        return Response(data, media_type="application/json", headers={"Content-Encoding": "gzip"})

    @api.delete("/{key}")
    async def remove(key: str, duck: str = ""):
        recorder(duck).path(key).unlink()
        return {"takes": recorder(duck).takes()}

    return api
