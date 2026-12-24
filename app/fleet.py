import asyncio
import contextlib
import itertools
import re
import shutil
import time
from dataclasses import dataclass, field, replace
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

from . import names
from .config import Config
from .control import REMOTE, Controller, Peer
from .episodes import Capture, Dataset
from .protocol import Refused
from .recorder import Recorder
from .sightings import Sightings
from .store import Store

SETUP = re.compile(r"md1:([A-Za-z0-9_-]{1,128}):([a-fA-F0-9]{64})(?![a-fA-F0-9])")
HOST = re.compile(r"[a-zA-Z0-9][a-zA-Z0-9.-]{0,252}")


class DuckForm(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    name: str = Field(min_length=1, max_length=32)
    color: Literal["cream", "sky", "lavender", "graphite"] = "cream"
    mode: Literal["sim", "robot"] = "sim"
    host: str = Field(default="", max_length=253)
    setup: str = Field(default="", max_length=600)
    allow_motion: bool = True


@dataclass(eq=False)
class Duck:
    control: Controller
    recorder: Recorder
    workers: list = field(default_factory=list)


def summary(results):
    if len(results) == 1:
        return results[0]["text"]
    said = {}
    for r in results:
        said.setdefault(r["text"], []).append(r["name"])
    return " ".join(f"{', '.join(who)}: {text.rstrip('.')}." for text, who in said.items())


class Fleet:
    def __init__(self, cfg: Config, store: Store, build, uninvite=None):
        self.cfg, self.store, self.build = cfg, store, build
        # Takes a duck away from the friends who were invited to it.
        self.uninvite = uninvite
        self.ducks: dict[str, Duck] = {}
        self.tabs: dict[str, Peer] = {}
        self.running = False
        self.dataset = Dataset(self)
        self.sightings = Sightings(self, cfg.folder)
        # Videos recording or watched in the background: number -> what the agent will be told. Numbers
        # never repeat, so an old number cannot fetch a newer video.
        self.videos: dict[int, dict] = {}
        self.filmed = itertools.count(1)
        self.disconnect = None
        # Finds what somebody types in the camera picture, when it is set up.
        self.finder = None
        self.prepare = None
        self.supervise = None
        self.changing = asyncio.Lock()
        rows = store.ducks()
        if not rows or (cfg.mode == "robot" and cfg.slug not in {row["id"] for row in rows}):
            store.save_duck(
                {
                    "id": cfg.slug,
                    "name": self.free_name(cfg.name, rows),
                    "color": store.get("color", cfg.color),
                    "mode": "sim",
                    "host": "",
                    "robot_id": "",
                    "setup": "",
                    "allow_motion": 0,
                    "created": 0,
                }
            )
            rows = store.ducks()
        if self.locked(cfg.slug):
            # The environment can name another robot than the last time.
            if store.get(f"robot:{cfg.slug}", cfg.robot_id) != cfg.robot_id:
                self.clear(cfg)
                self.forget(cfg.slug)
            store.put(f"robot:{cfg.slug}", cfg.robot_id)
        for row in rows:
            self.place(self.configure(row))

    @property
    def controls(self):
        return [duck.control for duck in self.ducks.values()]

    @property
    def first(self) -> Controller:
        return self.controls[0]

    @property
    def names(self):
        return [control.cfg.name for control in self.controls]

    def get(self, key, guest=None) -> Controller:
        seen = self.visible(guest)
        found = next((c for c in seen if not key or c.cfg.slug == key), None)
        if found is None:
            raise Refused("That duck is not on this dashboard")
        return found

    def visible(self, guest=None):
        return [c for c in self.controls if guest is None or c.cfg.slug in guest.ducks]

    def pick(self, text="", peer=None):
        if text.strip():
            wanted = names.resolve(text, self.names)
            return [c for c in self.controls if c.cfg.name in wanted]
        if peer and (chosen := [c for c in self.controls if c.cfg.slug in peer.selected]):
            return chosen
        if len(self.controls) == 1:
            return self.controls
        raise Refused(f"Say which duck: {', '.join(self.names)} or all")

    def locked(self, key):
        return self.cfg.mode == "robot" and key == self.cfg.slug

    async def each(self, controls, job):
        async def one(control):
            about = {"id": control.cfg.slug, "name": control.cfg.name}
            try:
                return {**about, "ok": True, "text": await job(control)}
            except Refused as exc:
                return {**about, "ok": False, "text": str(exc)}

        return await asyncio.gather(*(one(control) for control in controls))

    async def stop(self, controls, actor, **how):
        return await self.each(controls, lambda control: control.stop(actor, **how))

    def attended(self):
        return any(peer.guest is None and peer.identity not in REMOTE for peer in self.tabs.values())

    async def wake(self, controls, camera=False):
        """Wait a few seconds for the links of real ducks that sleep while nobody needs them."""
        for _ in range(24):
            waiting = [
                c
                for c in controls
                if not c.sim and not (c.device.snapshot() if camera else c.device.online())
            ]
            for control in waiting:
                control.request_link()
            if not waiting:
                return
            await asyncio.sleep(0.25)

    def join(self, identity, guest=None):
        peer = identity if isinstance(identity, Peer) else Peer(identity, guest=guest)
        self.tabs[peer.id] = peer
        for control in self.visible(guest):
            control.join(peer)
        return peer

    def leave(self, peer):
        self.tabs.pop(peer.id, None)
        for control in self.controls:
            control.leave(peer)

    def dismiss(self, guest):
        for peer in [p for p in self.tabs.values() if p.guest is guest]:
            self.leave(peer)

    def free_name(self, name, rows):
        taken = {names.clean(row["name"]) for row in rows}
        return next(
            n for n in (name, *(f"{name[:28]} {i}" for i in range(2, 100))) if names.clean(n) not in taken
        )

    def configure(self, row):
        own = dict(slug=row["id"], name=row["name"], color=row["color"])
        if not self.locked(row["id"]):
            own |= dict(
                mode=row["mode"],
                host=row["host"],
                robot_id=row["robot_id"],
                setup=row["setup"],
                allow_motion=bool(row["allow_motion"]),
            )
        if row["id"] != self.cfg.slug:
            own["folder"] = self.cfg.folder / "ducks" / row["id"]
        return replace(self.cfg, **own)

    def place(self, cfg, epoch=0):
        control = Controller(cfg, self.build(cfg), self.store)
        control.epoch = epoch
        control.attended = self.attended
        duck = self.ducks[cfg.slug] = Duck(control, Recorder(control))
        for peer in self.tabs.values():
            if peer.guest is None or cfg.slug in peer.guest.ducks:
                control.join(peer)
        if self.running:
            self.launch(duck)

    def launch(self, duck):
        control = duck.control
        control.capture = Capture(self.dataset, control)
        control.finder = self.finder
        duck.workers = [
            asyncio.create_task(job)
            for job in (
                control.device.run(),
                control.watchdog(),
                control.capture.run(),
                control.film_camera(),
                *([self.prepare(control)] if self.prepare else []),
                *([self.supervise(control)] if self.supervise else []),
            )
        ]

    async def retire(self, duck, why):
        if duck.control.capture:
            duck.control.capture.end("shutdown" if why == "Server shutting down" else "changed")
        duck.control.halt(why)
        if (duck.control.ending or duck.control.leaning) and duck.control.device.online():
            with contextlib.suppress(Refused, TimeoutError):
                await asyncio.wait_for(duck.control.wind_down(), 3)
        if self.disconnect:
            await self.disconnect(duck.control)
        await duck.recorder.close()
        for task in duck.workers:
            task.cancel()
        await asyncio.gather(*duck.workers, return_exceptions=True)
        if show := duck.control.show:
            # A trip notes at its end what it bumped into. That has to be on the old robot's map.
            await asyncio.wait({show.task}, timeout=1)

    @staticmethod
    def clear(cfg):
        """Delete the files that go with a robot. Its photos are copies, the robot has them too."""
        for part in ("recordings", "photos"):
            shutil.rmtree(cfg.folder / part, True)

    def forget(self, key):
        """Drop what belongs to a robot and not to the name it has here: whether its motion is on, games
        still to end, its agents' settings, its moves, the places and sightings on its map, and who was invited to
        it. Its runs, the notes and the log stay, because they tell what happened."""
        self.store.forget_robot(key)
        self.sightings.forget(key)
        if self.finder:
            self.finder.forget(key)
        if self.uninvite:
            self.uninvite(key)

    def start(self):
        self.running = True
        self.dataset.start()
        for duck in self.ducks.values():
            self.launch(duck)

    async def close(self):
        await asyncio.gather(*(self.retire(duck, "Server shutting down") for duck in self.ducks.values()))
        await self.dataset.close()

    def check(self, form, key=None):
        name = " ".join(form.name.split())
        spelled = names.clean(name)
        if not name.isprintable() or not spelled or "," in name:
            raise Refused("Use letters and numbers in the name")
        if spelled in names.EVERYONE or names.STOP & set(spelled.split()):
            raise Refused(f"“{name}” is a command. Choose another name.")
        others = {k: duck.control.cfg for k, duck in self.ducks.items() if k != key}
        if any(names.clean(c.name) == spelled for c in others.values()):
            raise Refused(f"Another duck is already called {name}")
        row = {
            "name": name,
            "color": form.color,
            "mode": form.mode,
            "host": "",
            "robot_id": "",
            "setup": "",
            "allow_motion": 0,
        }
        if form.mode == "sim" or key and self.locked(key):
            return row
        if self.cfg.preview:
            raise Refused("The local preview only runs simulated ducks")
        host = form.host.strip()
        if not (self.cfg.bluetooth and not host) and (not HOST.fullmatch(host) or ".." in host):
            raise Refused("Enter the duck's name or IP address on your network, such as duck-2.local")
        saved = self.ducks[key].control.cfg if key else None
        match = SETUP.search(form.setup)
        if not match and (form.setup.strip() or not saved or not saved.setup):
            raise Refused("Paste the whole setup code. It starts with md1: and is on the duck's card.")
        robot_id = match[1] if match else saved.robot_id
        if any(c.mode == "robot" and c.robot_id == robot_id for c in others.values()):
            raise Refused("That duck is already on this dashboard")
        return {
            **row,
            "host": host,
            "robot_id": robot_id,
            "setup": match[0] if match else saved.setup,
            "allow_motion": int(form.allow_motion),
        }

    async def add(self, form):
        async with self.changing:
            row = self.check(form)
            base = re.sub(r"[^a-z0-9]+", "-", names.clean(row["name"])).strip("-")[:24].strip("-")
            base = base if re.match(r"[a-z]", base) else f"duck-{base}".strip("-")
            key = next(
                k
                for k in (base, *(f"{base}-{i}" for i in range(2, 100)))
                if k not in self.ducks and k != self.cfg.slug
            )
            row |= {"id": key, "created": time.time()}
            cfg = self.configure(row)
            # Older versions left the photos of a removed duck behind.
            await asyncio.to_thread(self.clear, cfg)
            self.forget(key)
            self.place(cfg)
            self.store.save_duck(row)
            self.first.store.add("operator", "flock", "Added this duck", duck=row["name"])
            return key

    async def change(self, key, form):
        async with self.changing:
            control = self.get(key)
            row = {**self.check(form, key), "id": key}
            old, new = control.cfg, self.configure(row)

            def differs(*parts):
                return any(getattr(old, part) != getattr(new, part) for part in parts)

            if differs("mode", "host", "robot_id", "setup"):
                await self.retire(self.ducks[key], "Connection changed")
                if differs("mode", "robot_id"):
                    # Another robot. It starts as a duck that was just added, and nobody has switched its motion on.
                    await asyncio.to_thread(self.clear, old)
                    self.forget(key)
                self.store.save_duck(row)
                self.place(new, control.epoch + 1)
            else:
                self.store.save_duck(row)
                control.cfg = new
            self.ducks[key].control.note("operator", "flock", "Changed this duck's settings")

    async def remove(self, key):
        async with self.changing:
            self.get(key)
            if self.locked(key):
                raise Refused("This duck is set up in the server's environment. Remove it there.")
            if len(self.ducks) == 1:
                raise Refused("Add another duck before you remove this one")
            duck = self.ducks.pop(key)
            await self.retire(duck, "Removed from the dashboard")
            await asyncio.to_thread(self.clear, duck.control.cfg)
            self.forget(key)
            self.store.remove_duck(key)
            for peer in self.tabs.values():
                peer.selected = [k for k in peer.selected if k != key]
            duck.control.note("operator", "flock", "Removed this duck")

    def details(self):
        return {
            "bluetooth": self.cfg.bluetooth,
            "ducks": [
                {
                    "id": key,
                    "name": (cfg := duck.control.cfg).name,
                    "color": cfg.color,
                    "mode": cfg.mode,
                    "host": cfg.host,
                    "robot_id": cfg.robot_id if cfg.mode == "robot" else "",
                    "has_setup": bool(cfg.setup),
                    "allow_motion": cfg.allow_motion,
                    "locked": self.locked(key),
                }
                for key, duck in self.ducks.items()
            ],
        }
