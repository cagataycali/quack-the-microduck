import asyncio
import base64
import contextlib
import json
import logging
import re
import secrets
import time
from dataclasses import dataclass, field
from typing import Annotated

from fastapi import APIRouter, HTTPException, Response
from fastapi import Request as Asked
from pydantic import BaseModel, ConfigDict, Field, field_validator

from . import support
from .control import OFF
from .lane import Management
from .networks import Networks
from .protocol import API_VERSION, Gone, Refused

log = logging.getLogger(__name__)
WAIT = 20
ANY = (dict, list)
WORD = r"^[a-z0-9-]{1,32}$"
PHOTO = r"^[A-Za-z0-9_-]{1,80}$"
CHUNK = 16 * 1024
MAX_PHOTO = 12 * 1024 * 1024
TAGS = {
    "microduck_gamepad_pairing": "Pair a gamepad",
    "walk_mode": "Walk",
    "roller_skating_mode": "Roller skates",
    "laser_mode": "Laser chase",
    "soccer_mode": "Ball game",
    "autonomous_mode": "Wander",
    "take_photo": "Take a photo",
}


class Params(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, allow_inf_nan=False)

    def wire(self):
        return self.model_dump(exclude_none=True)


class Stream(Params):
    action: str = Field(default="status", pattern="^(status|start|stop)$")
    encoding: str = Field(default="h264", pattern="^(jpeg|h264)$")
    fps: float = Field(default=5, gt=0, le=30)
    quality: int = Field(default=70, ge=1, le=100)
    longest: int = Field(default=640, ge=64, le=1920)

    def wire(self):
        if self.action == "stop":
            return {"url": None}
        if self.action == "start":
            return self.model_dump(exclude={"action"})
        return {}


class Logs(Params):
    unit: str = Field(pattern=r"^[A-Za-z0-9_@.-]{1,64}$")
    lines: int = Field(default=200, ge=1, le=500)
    boot: int = Field(default=0, ge=-20, le=0)


class Name(Params):
    name: str = Field(min_length=1, max_length=64)


class Looks(Params):
    colour: str = Field(pattern=WORD)
    pattern: str = Field(pattern=WORD)


class Mac(Params):
    mac: str = Field(pattern=r"^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$")


class Button(Params):
    button: str = Field(pattern="^(a|b|x|y|lb|rb)$")
    skill: str | None = Field(default=None, max_length=64)


class Slot(Params):
    slot: str = Field(pattern=r"^[a-z_]{1,32}$")


class SlotChoice(Params):
    slot: str | None = Field(default=None, pattern=r"^[a-z_]{1,32}$")
    disable: bool = False
    reset_all: bool = False

    def wire(self):
        if self.reset_all:
            if self.slot or self.disable:
                raise ValueError
            return {}
        if not self.slot or self.disable and self.slot == "walk":
            raise ValueError
        return {"slot": self.slot, **({"path": "none"} if self.disable else {})}


class Greeting(Params):
    def wire(self):
        return {"api_version": API_VERSION, "client": "quack-the-microduck"}


class Search(Params):
    query: str = Field(min_length=1, max_length=80)


class Skill(Params):
    name: str = Field(min_length=1, max_length=64)


class Tuning(Skill):
    duration: float | None = Field(default=None, gt=0)
    gain_ratio: float | None = Field(default=None, gt=0, le=2)
    action_scale: float | None = Field(default=None, gt=0, le=2)
    chain: bool | None = None
    unwind_s: float | None = Field(default=None, ge=0)
    command: list[float] | None = Field(default=None, min_length=3, max_length=3)
    unwind: list[float] | None = Field(default=None, min_length=3, max_length=3)
    entry_pose: str | None = Field(default=None, pattern="^(seated|standing)$")

    def wire(self):
        data = super().wire()
        if len(data) == 1:
            raise ValueError
        return data


class Version(Params):
    version: str | None = Field(default=None, pattern=r"^[A-Za-z0-9._-]{1,64}$")


class Detector(Params):
    detector: str = Field(pattern=WORD)


class DetectorVersion(Version, Detector):
    pass


class Component(Params):
    component: str = Field(pattern=r"^[a-z0-9_.-]{1,64}$")


class Limit(Params):
    limit: int = Field(default=20, ge=1, le=100)


class Run(Params):
    run: int | None = Field(default=None, ge=0)


class Switch(Params):
    def wire(self):
        return {**super().wire(), "interrupt_sessions": False}


class Build(Switch):
    build: str | None = Field(default=None, pattern=r"^[0-9]{14}$")


class OsChoice(Params):
    auto_updates: bool | None = None
    ring: str | None = Field(default=None, pattern="^(none|beta-tester|alpha-tester)$")


class Enabled(Params):
    enabled: bool


class Force(Params):
    force: bool = False


class Motors(Params):
    ids: list[int] = Field(default=[], max_length=15)

    def wire(self):
        if any(not 1 <= motor <= 252 for motor in self.ids):
            raise ValueError
        return {"ids": sorted(set(self.ids))}


class Start(Params):
    on: bool = True
    toggle: bool = False


class Update(Component):
    version: str | None = Field(default=None, pattern=r"^[0-9A-Za-z.+-]{1,64}$")
    dry_run: bool = False

    def wire(self):
        return {
            "component": self.component,
            "target": {"exact": self.version} if self.version else "latest",
            "options": {"dry_run": self.dry_run, "interrupt_sessions": True, "from_dir": None},
        }


class Select(Component):
    version: str = Field(pattern=r"^[0-9A-Za-z.+-]{1,64}$")


class Join(Params):
    ssid: str = Field(min_length=1, max_length=32)
    psk: str | None = Field(default=None, max_length=64)


class Network(Params):
    ssid: str = Field(min_length=1, max_length=32)


SSID = Annotated[str, Field(min_length=1, max_length=32, pattern=r"^[^\x00-\x1f\x7f]+$")]


class Saved(Params):
    """A network for the list on the duck. No password means an open one, or the one it already has."""

    ssid: SSID
    psk: str | None = Field(default=None, pattern=r"^([\x20-\x7e]{8,63}|[0-9A-Fa-f]{64})$")

    @field_validator("ssid")
    @classmethod
    def fits(cls, ssid):
        if len(ssid.encode()) > 32:
            raise ValueError("A network's name has at most 32 bytes")
        return ssid


class Order(Params):
    order: list[SSID] = Field(min_length=1, max_length=64)


class Pairing(Params):
    mac: str | None = Field(default=None, pattern=r"^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$")

    def wire(self):
        return {**super().wire(), "timeout_seconds": 30}


class Wheels(Params):
    mode: str = Field(pattern="^(walk|roller)$")


class Text(Params):
    text: str = Field(min_length=1, max_length=400)


class Listed(Params):
    listed: bool = False


class Tag(Params):
    text: str = Field(min_length=1, max_length=300)

    def wire(self):
        return {"text": self.text, "timeout_s": 30}


class TagTouch(Params):
    def wire(self):
        return {"timeout_s": 30}


class Hold(Params):
    on: bool

    def wire(self):
        return {"on": self.on, "ttl_s": 60}


class Photo(Params):
    name: str = Field(pattern=PHOTO)


class PhotoGet(Photo):
    preview: bool = False


@dataclass(frozen=True)
class Call:
    takes: type[Params] = Params
    says: str = ""
    wait: float = 8
    radio: bool = False
    moves: bool = False
    homes: bool = False
    ends: bool = False
    # Answered by the program that keeps the duck's Wi-Fi networks, see networks.py. Not by the robot's own software.
    listed: bool = False


def radio(takes=Params, says="", wait=20, **more):
    return Call(takes, says, wait, radio=True, **more)


RECOVERY = {
    "hello",
    "robot.health",
    "robot.mode",
    "robot.policies",
    "robot.skills",
    "robot.vetbook",
    "system.info",
    "system.services",
    "system.logs",
    "net.status",
    "net.scan",
    "account.status",
    "pad.status",
    "pad.bindings",
    "update.status",
    "update.check",
    "update.log",
    "update.show",
    "update.listInstalled",
    "os.status",
    "os.check",
    "telemetry.status",
}
UPDATES = {"update.apply", "update.rollback", "update.select"}


CALLS = {
    "media.stream": Call(Stream),
    "hello": Call(Greeting),
    "robot.mode": Call(),
    "robot.skills": Call(),
    "robot.setSkill": Call(Tuning, "Changed a skill", wait=15, homes=True),
    "robot.removeSkill": Call(Skill, "Removed a skill override", wait=15, homes=True),
    "policy.search": Call(Search, wait=30),
    "robot.enable": Call(Start, "Changed policy control", moves=True),
    "robot.init": Call(says="Stand at home", moves=True),
    "robot.rest": Call(says="Rest", moves=True),
    "robot.relax": Call(says="Go limp", moves=True),
    "robot.rebootMotors": Call(Motors, "Restarted motors", moves=True),
    "robot.shutdown": Call(says="Shut down", moves=True),
    "system.reboot": Call(says="Restarted the computer", moves=True, ends=True),
    "robot.health": Call(),
    "robot.vetbook": Call(),
    "system.info": Call(),
    "system.setName": Call(Name, "Renamed the robot"),
    "system.setLooks": Call(Looks, "Changed its looks"),
    "system.services": Call(),
    "system.logs": Call(Logs, wait=15),
    "net.status": Call(),
    "net.scan": Call(wait=25),
    "telemetry.status": Call(),
    "telemetry.set": Call(Enabled, "Changed usage data"),
    "account.status": Call(),
    "account.login": Call(Force, "Started a Hugging Face sign-in", wait=25),
    "account.logout": Call(says="Signed out of Hugging Face"),
    "pad.status": Call(),
    "pad.bindings": Call(),
    "pad.bind": Call(Button, "Changed a gamepad button"),
    "pad.forget": Call(Mac, "Forgot a gamepad"),
    "robot.policies": Call(),
    "robot.loadPolicy": Call(SlotChoice, "Changed policy slots", wait=15, homes=True),
    "robot.reloadPolicies": Call(says="Reloaded its policies", wait=15, homes=True),
    "policy.check": Call(wait=30),
    "policy.install": Call(Version, "Installed the official policies", wait=240, homes=True),
    "detector.check": Call(Detector, wait=30),
    "detector.install": Call(DetectorVersion, "Installed a detector", wait=300, ends=True),
    "update.status": Call(),
    "update.check": Call(Component, wait=45),
    "update.listInstalled": Call(Component),
    "update.log": Call(Limit),
    "update.show": Call(Run, wait=15),
    "os.status": Call(),
    "os.check": Call(wait=45),
    "os.apply": Call(Build, "Started a system update", wait=60, ends=True),
    "os.switch": Call(Switch, "Started the other system", wait=60, ends=True),
    "os.set": Call(OsChoice, "Changed system updates", wait=15),
    "map.status": Call(),
    "map.wipe": Call(says="Forgot the map"),
    "update.apply": radio(Update, "Started a software update", 900, ends=True),
    "update.rollback": radio(Component, "Went back to the previous software", 300, ends=True),
    "update.select": radio(Select, "Changed the software version", 300, ends=True),
    "net.connect": radio(Join, "Joined a Wi-Fi network", 100, ends=True),
    "net.forget": radio(Network, "Forgot a Wi-Fi network", ends=True),
    "wifi.list": Call(wait=20, listed=True),
    "wifi.save": Call(Saved, "Saved a Wi-Fi network", wait=30, listed=True),
    "wifi.order": Call(Order, "Changed the order of its Wi-Fi networks", wait=30, listed=True),
    "wifi.use": Call(Network, "Asked it to change its Wi-Fi network", wait=45, ends=True, listed=True),
    "wifi.forget": Call(Network, "Forgot a Wi-Fi network", wait=30, ends=True, listed=True),
    "pad.pair": radio(Pairing, "Paired a gamepad", 45),
    "robot.setMode": radio(Wheels, "Changed between feet and skates", homes=True),
    "robot.vetbookNote": radio(Text, "Wrote a note into the lifetime record"),
    "vetbook.share": radio(Listed, "Published the lifetime record", 60),
    "nfc.write": radio(Tag, "Wrote a tag", 40),
    "nfc.read": radio(TagTouch, wait=40),
    "nfc.hold": radio(Hold, "Held back tags"),
    "photo.list": radio(),
    "photo.get": radio(PhotoGet, wait=300),
    "photo.delete": radio(Photo, "Deleted a photo"),
}

TOPICS = {
    "health": ("robot.health",),
    "lifetime": ("robot.vetbook",),
    "software": ("update.status", "os.status"),
    "gamepad": ("pad.status", "pad.bindings"),
    "policies": ("robot.policies", "policy.check"),
    "map": ("map.status",),
}


class Request(BaseModel):
    model_config = ConfigDict(extra="forbid")
    call: str = Field(max_length=40)
    params: dict = Field(default={}, max_length=8)
    peer: str = Field(default="", max_length=64)


class Someone(BaseModel):
    model_config = ConfigDict(extra="forbid")
    peer: str = Field(default="", max_length=64)


class SlotPolicy(Slot):
    sha: str = Field(pattern=r"^[0-9a-f]{40}$")
    id: str = Field(min_length=3, max_length=320)


@dataclass(eq=False)
class Job:
    task: asyncio.Task
    began: float = field(default_factory=time.monotonic)


class Firmware:
    def __init__(self, fleet, library):
        self.fleet, self.library = fleet, library
        self.jobs = {}
        self.radios, self.scanning = {}, asyncio.Lock()
        self.networks = Networks(fleet)

    def radio(self, control):
        device = control.device
        if device not in self.radios:
            self.radios[device] = Management(
                control.cfg, self.scanning, device.update_progress, self.networks
            )
        return self.radios[device]

    async def disconnect(self, control):
        link = self.radios.pop(control.device, None)
        if link:
            await link.close()

    async def call(self, control, name, params=None, *, actor="operator"):
        spec = CALLS.get(name)
        if spec is None:
            raise HTTPException(404, "Unknown call")
        try:
            wire = spec.takes.model_validate(params or {}).wire()
        except ValueError:
            raise HTTPException(422, "Invalid request") from None
        if name == "media.stream" and "encoding" in wire:
            if not control.cfg.receiver:
                raise Refused("No trusted frame receiver configured")
            wire["url"] = control.cfg.receiver
        if name == "photo.get":
            return await self.photo(control, **wire)
        if spec.moves:
            self.may_move(control)
            control.ending |= control.games.keys()
            control.games = {}
        elif control.sim and name not in ("robot.vetbook", "robot.health", "map.wipe"):
            raise Refused("Only a real duck has this")
        if name in UPDATES:
            control.device.progress.pop(wire["component"], None)
        try:
            if spec.homes:
                async with control.settled(homing=True, repair=True):
                    if name in ("robot.setSkill", "robot.removeSkill"):
                        rows = (await control.device.ask("robot.skills", {})).get("skills", [])
                        row = next((s for s in rows if s["name"] == wire["name"]), None)
                        if not row or name == "robot.removeSkill" and not row.get("overridden"):
                            raise Refused("Choose an existing skill or override")
                        control.device.unverified.add(wire["name"])
                        control.store.put(
                            f"tuned:{control.cfg.slug}", json.dumps(sorted(control.device.unverified))
                        )
                    result = await self.send(control, spec, name, wire)
                    refreshed = await self.home_again(control, wire.get("mode"))
                    if name == "robot.loadPolicy":
                        slots = control.device.policies.get("slots", [])
                        selected = [s for s in slots if wire.get("slot") in (None, s.get("slot"))]
                        if not selected:
                            raise Refused("The robot did not confirm the policy slots")
                        for slot in selected:
                            if slot.get("error"):
                                raise Refused(str(slot["error"])[:200])
                            if wire.get("path") == "none":
                                if slot.get("path") or not slot.get("overridden"):
                                    raise Refused("The slot is still active")
                            elif slot.get("overridden"):
                                raise Refused("The robot has not restored the default policy")
                    if name in ("robot.setSkill", "robot.removeSkill"):
                        current = control.device.skills.get(wire["name"], {})
                        if not refreshed:
                            raise Refused(
                                "Could not confirm the changed skills. Refresh before trying again."
                            )
                        if current.get("error"):
                            raise Refused(str(current["error"])[:180])
                        if name == "robot.setSkill" and (
                            not current.get("overridden")
                            or wire["name"] not in control.device.policies.get("skills", [])
                        ):
                            raise Refused("The robot did not load the changed skill")
                        if name == "robot.removeSkill" and current.get("overridden"):
                            raise Refused("The override is still active")
            else:
                result = await self.send(control, spec, name, wire)
                if name == "map.wipe":
                    control.store.forget_places(control.cfg.slug)
                    self.fleet.sightings.forget(control.cfg.slug)
                    control.explored.clear()
        except Refused as exc:
            if spec.says:
                control.note(actor, "warning", f"{spec.says} did not work. {exc}")
            raise
        if name == "media.stream":
            return {
                k: v
                for k, v in result.items()
                if k
                in {
                    "streaming",
                    "sent",
                    "dropped",
                    "replies",
                    "reconnects",
                    "connected",
                    "fps",
                    "quality",
                    "longest",
                }
            }
        if name == "photo.delete" and result.get("deleted") is not False:
            self.drop_photo(control, wire["name"])
        if spec.says:
            if isinstance(result, dict) and result.get("started") and not spec.listed:
                control.note(actor, "warning", f"{name} ended without confirmation")
            elif name in UPDATES:
                control.note(actor, "care", f"{name} · {result.get('outcome', 'unconfirmed')}")
            elif name == "pad.pair" and result.get("candidates"):
                return result
            else:
                control.note(actor, "care", spec.says)
        return result

    async def send(self, control, spec, name, wire):
        if spec.listed:
            return await self.networks.ask(control, name.removeprefix("wifi."), wire, spec.wait)
        control.request_link()
        try:
            if spec.radio or name in RECOVERY and not control.device.online() and not control.sim:
                result = await self.radio(control).call(name, wire, spec.wait)
            else:
                try:
                    result = await control.device.ask(name, wire, timeout=spec.wait, shape=ANY)
                except Refused:
                    if name not in RECOVERY or control.sim or control.device.online():
                        raise
                    result = await self.radio(control).call(name, wire, spec.wait)
        except Gone:
            if spec.ends:
                return {"started": True}
            raise
        outcome = result.get("outcome") if isinstance(result, dict) else None
        if outcome == "failed":
            if name == "pad.pair" and result.get("reason") == "ambiguous" and result.get("candidates"):
                return result
            raise Refused(explain(result))
        if outcome in ("rolled_back", "stuck"):
            reason = str(result.get("reason", ""))[:180]
            if outcome == "rolled_back":
                raise Refused(
                    f"Update rolled back to {result.get('reverted_to') or 'the previous release'}. {reason}"
                )
            raise Refused(f"Update stuck on {result.get('version')}. {reason}")
        if name in UPDATES and outcome not in ("applied", "already_current", "dry_run_passed"):
            raise Refused("Unconfirmed update result. Check installed versions and history.")
        return result

    async def get_up(self, control, actor="operator", name=""):
        if not control.sim:
            self.may_move(control)
        try:
            said = await control.get_up(actor)
        except Refused as exc:
            control.note(name or actor, "warning", f"Get up did not work. {exc}")
            raise
        control.note(name or actor, "care", said)
        return {"accepted": True, "reason": said}

    @staticmethod
    def may_move(control):
        if control.sim:
            raise Refused("Only a real duck has this")
        if problem := control.forbidden():
            raise Refused(problem)
        if control.driver or control.show:
            raise Refused("Stop the duck first")

    @staticmethod
    async def home_again(control, mode=None):
        for _ in range(40):
            await asyncio.sleep(0.5)
            policies = await control.device.ask("robot.policies", {})
            if problem := policies.get("change_error"):
                raise Refused(f"The robot could not load it: {str(problem)[:160]}")
            if policies.get("homed") is True and (mode is None or policies.get("mode") == mode):
                control.device.policies = policies
                return await control.device.read_skills()
        raise Refused("The robot did not confirm the change")

    async def use_policy(self, control, form):
        if control.sim:
            raise Refused("Only a real duck has this")
        policy = await self.library.find(form.id, form.sha)
        if policy.sha != form.sha or not policy.fits(form.slot, control.device.locomotion()):
            raise Refused("Choose a compatible policy for this slot and driving mode")
        async with control.settled(homing=True, repair=True):
            fetched = await control.device.ask(
                "policy.fetch",
                {"repo": policy.repo, "revision": policy.sha, "file": policy.file},
                timeout=120,
            )
            if fetched.get("commit") != policy.sha or not isinstance(fetched.get("path"), str):
                raise Refused("The robot fetched another version of that policy")
            await control.device.ask(
                "robot.loadPolicy", {"slot": form.slot, "path": fetched["path"]}, timeout=15
            )
            await self.home_again(control)
        broken = next(
            (
                s.get("error")
                for s in control.device.policies.get("slots") or []
                if isinstance(s, dict) and s.get("slot") == form.slot and s.get("error")
            ),
            None,
        )
        if broken:
            raise Refused(f"The robot kept its old policy: {str(broken)[:160]}")
        if not any(
            s.get("slot") == form.slot and s.get("path") == fetched["path"]
            for s in control.device.policies.get("slots", [])
        ):
            raise Refused("The robot has not confirmed the new policy file")
        control.note("operator", "care", f"Uses {policy.repo} for {form.slot}")
        return {"text": f"{control.cfg.name} now uses {policy.name} for {form.slot}"}

    def folder(self, control):
        return control.cfg.folder / "photos"

    async def photo(self, control, name, preview):
        if control.sim:
            raise Refused("Only a real duck has this")
        path = self.folder(control) / f"{name}{'.small' if preview else ''}.jpg"
        if not path.is_file():
            data = bytearray()
            link = self.radio(control)
            while True:
                part = await link.call(
                    "photo.get", {"name": name, "preview": preview, "offset": len(data), "len": CHUNK}, 30
                )
                if part.get("name", name) != name or part.get("offset", len(data)) != len(data):
                    raise Refused("Photo changed during download")
                try:
                    data += base64.b64decode(part.get("data", ""), validate=True)
                except (ValueError, TypeError):
                    raise Refused("Invalid photo data") from None
                total = part.get("total", 0)
                if not 0 < total <= MAX_PHOTO or not part.get("data"):
                    raise Refused("The robot did not send that photo")
                if len(data) > total:
                    raise Refused("Unexpected photo size")
                if len(data) == total:
                    break
            if not data.startswith(b"\xff\xd8"):
                raise Refused("That is not a photo")

            def save():
                path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
                path.write_bytes(data)

            await asyncio.to_thread(save)
        return {"name": name, "preview": preview}

    def drop_photo(self, control, name):
        for path in self.folder(control).glob(f"{name}.*"):
            path.unlink(missing_ok=True)

    async def wait(self, key):
        job = self.jobs.get(key)
        if job is None:
            raise HTTPException(404, "That job is gone")
        done, _ = await asyncio.wait({job.task}, timeout=WAIT)
        if not done:
            return {"job": key}
        del self.jobs[key]
        return {"result": job.task.result()}

    async def run(self, work):
        for key, job in list(self.jobs.items()):
            if job.task.done() and time.monotonic() - job.began > 900:
                with contextlib.suppress(Exception):
                    job.task.result()
                del self.jobs[key]
        if len(self.jobs) >= 24:
            work.close()
            raise Refused("Too many things at once. Wait a moment.")
        key = secrets.token_urlsafe(12)
        self.jobs[key] = Job(asyncio.create_task(work))
        return await self.wait(key)

    async def report(self, control, topic):
        calls = TOPICS.get(topic)
        if not calls:
            raise Refused(f"Choose one of {', '.join(TOPICS)}")
        said = {}
        for name in calls:
            try:
                said[name] = await self.call(control, name, actor="agent")
            except Refused as exc:
                said[name] = str(exc)
        return f"{control.cfg.name}: {json.dumps(said, ensure_ascii=False)}"

    async def close(self):
        for job in self.jobs.values():
            job.task.cancel()
        await asyncio.gather(*(job.task for job in self.jobs.values()), return_exceptions=True)
        await asyncio.gather(*(link.close() for link in self.radios.values()), return_exceptions=True)


def explain(result):
    reason, detail = str(result.get("reason") or "other"), result.get("detail")
    said = {
        "bad_key": "The password is wrong",
        "not_found": "Nothing was found",
        "timeout": "It took too long",
        "unsupported": "This robot cannot do that",
        "ambiguous": "More than one is ready. Switch the others off.",
        "no_adapter": "The robot's Bluetooth is not ready",
        "rejected": "The other side refused",
    }.get(reason, "The robot could not do it")
    return f"{said.rstrip('.')}." + (f" {str(detail)[:160]}" if detail else "")


def router(firmware, visitor):
    api = APIRouter(prefix="/api/firmware")

    def duck(key):
        return firmware().fleet.get(key)

    def someone(req, control, moves=True):
        """The name for the log. A friend moves a duck only with the right to drive it, and while its motion is on."""
        guest = visitor(req)
        if moves and guest:
            if not guest.control:
                raise Refused("You can watch this duck, but not control it")
            if control.off:
                raise Refused(OFF)
        return guest.name if guest else "operator"

    @api.get("/{key}")
    async def links(key: str):
        control = duck(key)
        link, why = ("", "") if control.sim else await firmware().radio(control).status()
        return {
            "sim": control.sim,
            "radio": bool(link),
            "link": link,
            "why": why,
            "tags": TAGS,
            "receiver": control.cfg.receiver,
            "host": control.cfg.host,
            "locked": firmware().fleet.locked(key),
            "networks": firmware().networks.connected(control),
        }

    @api.post("/{key}")
    async def call(key: str, body: Request, req: Asked):
        service, control = firmware(), duck(key)
        spec = CALLS.get(body.call)
        moves = bool(spec and (spec.moves or spec.homes or spec.ends))
        name = someone(req, control, moves)
        return await service.run(service.call(control, body.call, body.params, actor=name))

    @api.post("/{key}/get-up")
    async def get_up(key: str, body: Someone, req: Asked):
        service, control = firmware(), duck(key)
        name = someone(req, control)
        return await service.run(service.get_up(control, name=name))

    @api.post("/{key}/report")
    async def report(key: str):
        return await firmware().run(support.build(firmware(), duck(key)))

    @api.post("/{key}/slot")
    async def slot(key: str, body: SlotPolicy, req: Asked):
        control = duck(key)
        someone(req, control)
        return await firmware().run(firmware().use_policy(control, body))

    @api.get("/{key}/jobs/{job}")
    async def job(key: str, job: str):
        duck(key)
        return await firmware().wait(job)

    @api.get("/{key}/photos/{name}")
    async def photo(key: str, name: str, preview: bool = False):
        path = firmware().folder(duck(key)) / f"{name}{'.small' if preview else ''}.jpg"
        if not re.fullmatch(PHOTO, name) or not path.is_file():
            raise HTTPException(404, "Load the photo first")
        return Response(await asyncio.to_thread(path.read_bytes), media_type="image/jpeg")

    return api
