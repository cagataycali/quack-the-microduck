import asyncio
import json
import logging
import re

from pydantic import BaseModel, ConfigDict, Field

from .library import HOLD, TAKEN, Library, label
from .protocol import Move, Refused
from .store import Store

log = logging.getLogger(__name__)


class Lesson(BaseModel):
    model_config = ConfigDict(extra="forbid", allow_inf_nan=False)
    id: str = Field(min_length=3, max_length=320)
    sha: str = Field(default="", max_length=40)
    seconds: float | None = Field(default=None, ge=0.5)
    command: list[float] = Field(default=[], max_length=3)
    ducks: list[str] = Field(default=[], max_length=16)
    anyway: bool = False


def tipped(run):
    """Whether the duck lay on the floor on the way. A rehearsal is "ok" when it stands in the end, also after that.
    One that starts on the floor and gets up has not tipped over: it must have stood first."""
    stood = False
    for frame in run["frames"]:
        x, y = frame[4:6]
        up = 1 - 2 * (x * x + y * y)
        if stood and up < 0.3:
            return True
        stood = stood or up > 0.8
    return False


def verdict(run):
    if not run["ok"]:
        return "It fell over in the rehearsal."
    if tipped(run):
        return "It tipped over in the rehearsal, and got up again."
    parts = [f"moved {run['travel']:.2f} m"] if run["travel"] >= 0.05 else []
    parts += [f"left the floor by {run['height'] * 100:.0f} cm"] if run["height"] >= 0.01 else []
    return "It stayed up in the rehearsal" + (f" and {' and '.join(parts)}" if parts else "") + "."


class Moves:
    def __init__(self, library: Library, store: Store):
        self.library, self.store = library, store

    async def rehearse(self, lesson):
        policy = await self.library.find(lesson.id, lesson.sha or None)
        if policy.problem:
            raise Refused(f"{label(policy.name)} cannot run as a move. {policy.problem}.")
        command = tuple(lesson.command) if len(lesson.command) == 3 else policy.command
        if not policy.seconds and not lesson.seconds:
            lesson = lesson.model_copy(update={"seconds": HOLD})
        run = await self.library.rehearse(policy, lesson.seconds, command)
        return policy, (policy.seconds or lesson.seconds), command, run

    @staticmethod
    def describe(policy, seconds, run):
        return Move(
            label(policy.name),
            seconds + policy.unwind,
            policy.seated,
            policy.about,
            f"{policy.id}@{policy.sha}",
            policy.official or run["ok"],
            run["travel"],
            run["height"],
            tipped(run),
        )

    def name_for(self, control, policy):
        mine = control.device.known.get(policy.name)
        free = policy.name not in TAKEN and (
            policy.name not in control.device.moves() or mine and mine.source.startswith(policy.id + "@")
        )
        author = re.sub(r"[^a-z0-9]+", "-", policy.repo.split("/")[0].lower()).strip("-")
        return policy.name if free else f"{policy.name[:24]}-{author[:15]}".strip("-")

    async def learn(self, control, lesson, actor="operator"):
        policy, seconds, command, run = await self.rehearse(lesson)
        name, move = self.name_for(control, policy), self.describe(policy, seconds, run)
        if control.sim:
            if not control.device.idle():
                raise Refused("Wait for the current action to finish")
            control.device.learn(name, move, run)
        else:
            if not move.trusted and not (lesson.anyway and actor == "operator"):
                raise Refused(
                    f"{move.label} fell over in the rehearsal, so it is not on {control.cfg.name}"
                )
            await self.install(control, name, policy, seconds, command)
            control.device.known[name] = move
            control.device.unverified.discard(name)
            self.store.put(f"tuned:{control.cfg.slug}", json.dumps(sorted(control.device.unverified)))
        self.remember(control, name, policy, move, run)
        control.note(actor, "learn", f"Learned {move.label} from {policy.repo}")
        return name, f"{control.cfg.name} learned {name}. {verdict(run)}"

    def remember(self, control, name, policy, move, run):
        self.store.save_move(
            {
                "duck": control.cfg.slug,
                "name": name,
                "source": move.source,
                "about": move.about,
                "seconds": move.seconds,
                "seated": int(move.seated),
                "trusted": int(move.trusted),
                "travel": move.travel,
                "height": move.height,
                "run": run["key"],
                "tipped": int(move.tipped),
            }
        )

    async def install(self, control, name, policy, seconds, command):
        device = control.device
        if policy.phase:
            raise Refused(
                f"{label(policy.name)} is built into the robot. Update the robot's policies instead."
            )
        async with control.settled(homing=True):
            fetched = await device.ask(
                "policy.fetch",
                {"repo": policy.repo, "revision": policy.sha, "file": policy.file},
                timeout=120,
            )
            if fetched.get("commit") not in (None, policy.sha) or not isinstance(fetched.get("path"), str):
                raise Refused("The robot fetched another version of that policy")
            skill = {"name": name, "path": fetched["path"], "duration": seconds, "chain": False}
            if any(command):
                skill["command"] = list(command)
            if policy.unwind:
                skill |= {"unwind": list(policy.idle), "unwind_s": policy.unwind}
            if policy.scale:
                skill["action_scale"] = policy.scale
            if policy.seated:
                skill["entry_pose"] = "seated"
            await device.ask("robot.setSkill", skill, timeout=10)
            await self.reloaded(device, name, present=True)

    @staticmethod
    async def reloaded(device, name, present):
        for _ in range(25):
            await asyncio.sleep(0.4)
            policies = await device.ask("robot.policies", {})
            if problem := policies.get("change_error"):
                raise Refused(f"The robot could not load it: {str(problem)[:160]}")
            if (name in (policies.get("skills") or [])) is present and policies.get("homed") is True:
                device.policies = policies
                device.skills = {}
                await device.read_skills()
                if reason := (device.skills.get(name) or {}).get("error"):
                    raise Refused(f"Could not load the move: {str(reason)[:160]}")
                return
        raise Refused("The robot did not confirm the change")

    async def forget(self, control, name, actor="operator"):
        moves = control.device.moves()
        if name not in moves:
            raise Refused(f"{control.cfg.name} does not know {name[:40]}")
        if control.sim:
            if not control.device.idle():
                raise Refused("Wait for the current action to finish")
            control.device.forget(name)
        else:
            path = (control.device.skills.get(name) or {}).get("path") or ""
            if "/library/" not in path:
                raise Refused(f"{moves[name].label} is part of the robot's own set")
            async with control.settled(homing=True):
                await control.device.ask("robot.removeSkill", {"name": name}, timeout=10)
                await self.reloaded(control.device, name, present=False)
            control.device.known.pop(name, None)
        self.store.remove_move(control.cfg.slug, name)
        control.note(actor, "learn", f"Forgot {moves[name].label}")
        return f"{control.cfg.name} forgot {name}"

    async def prepare(self, control):
        for row in self.store.moves(control.cfg.slug):
            unknown = row["tipped"] is None
            run = self.library.saved(row["run"]) if control.sim or unknown else None
            if unknown and run:
                # Learned before anybody looked. Its rehearsal is still here.
                row["tipped"] = int(tipped(run))
                self.store.save_move(row)
            move = Move(
                label(row["name"]),
                row["seconds"],
                bool(row["seated"]),
                row["about"],
                row["source"],
                bool(row["trusted"]),
                row["travel"],
                row["height"],
                bool(row["tipped"]),
            )
            if not control.sim:
                control.device.known[row["name"]] = move
            elif run:
                control.device.learn(row["name"], move, run)
        marker, wait = f"starter:{control.cfg.slug}", 5
        while control.sim and self.store.get(marker) != "done" or not control.sim:
            try:
                for policy in await self.library.official():
                    if policy.problem or not policy.seconds:
                        continue
                    if not control.sim:
                        control.device.known.setdefault(
                            policy.name,
                            Move(
                                label(policy.name),
                                policy.seconds + policy.unwind,
                                policy.seated,
                                policy.about,
                                f"{policy.id}@{policy.sha}",
                                True,
                            ),
                        )
                    elif policy.name not in control.device.known:
                        run = await self.library.rehearse(policy)
                        move = self.describe(policy, policy.seconds, run)
                        control.device.learn(policy.name, move, run)
                        self.remember(control, policy.name, policy, move, run)
                self.store.put(marker, "done")
                return
            except Refused as exc:
                log.warning("The official moves are not here yet (%s)", exc)
                await asyncio.sleep(wait)
                wait = min(600, wait * 3)
