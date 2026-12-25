import asyncio
import contextlib
import logging
import math
import time
from typing import Literal

from fastapi import APIRouter, HTTPException, Query
from pydantic import BaseModel, ConfigDict, Field

from . import astra, memory, providers
from .device_voice import Devices
from .protocol import Refused
from .reflection import Reflection
from .scans import Scans
from .telegram import Telegram
from .thinker import Thinker
from .voice import Voice, VoiceChoice

FIRST_RETRY, LAST_RETRY = 5, 300
# The same trouble can come back with every new try. The log tells it again only after this many seconds.
REMIND = 6 * 3600


class Service:
    def __init__(self, name, run, store, subject=None):
        self.subject = subject
        self.prefix = subject.prefix if subject else name
        self.name, self.run, self.store = name, run, store
        self.state = "off"
        self.error = ""
        self.told, self.told_at = "", -math.inf
        self.changed = asyncio.Event()
        self.retry = FIRST_RETRY

    @property
    def on(self):
        return self.store.get(self.prefix + ".on", "off") == "on"

    def switch(self, on):
        if on != self.on:
            self.store.put(self.prefix + ".on", "on" if on else "off")
            self.store.add(
                "operator",
                "settings",
                f"Turned {self.name} {'on' if on else 'off'}",
                self.name,
                self.subject.control.cfg.name if self.subject else "",
            )
        self.restart()

    def restart(self):
        self.told = ""
        self.changed.set()
        self.show()

    def show(self):
        """The switch in the header follows a Thinker at once."""
        if self.subject:
            self.subject.bump()

    def ready(self, error=""):
        if self.state != "on" or error != self.error:
            self.show()
        self.state = "on"
        self.retry = FIRST_RETRY
        self.fail(error)

    def fail(self, error):
        now = time.monotonic()
        if error and (error != self.told or now - self.told_at > REMIND):
            self.told, self.told_at = error, now
            self.store.add(
                "system", "warning", error, self.name, self.subject.control.cfg.name if self.subject else ""
            )
        self.error = error

    async def supervise(self):
        while True:
            self.changed.clear()
            if not self.on:
                self.state, self.error, self.retry = "off", "", FIRST_RETRY
                await self.changed.wait()
                continue
            self.state = "starting"
            job = asyncio.create_task(self.run(self.ready))
            change = asyncio.create_task(self.changed.wait())
            try:
                await asyncio.wait({job, change}, return_when=asyncio.FIRST_COMPLETED)
            finally:
                job.cancel()
                change.cancel()
                await asyncio.gather(job, change, return_exceptions=True)
            if self.changed.is_set():
                self.retry = FIRST_RETRY
                continue
            exc = None if job.cancelled() else job.exception()
            if not isinstance(exc, Refused):
                logging.getLogger(__name__).warning("%s stopped (%s)", self.name, type(exc).__name__)
            self.state = "error"
            self.show()
            self.fail(str(exc) if isinstance(exc, Refused) else "Stopped unexpectedly. Trying again.")
            pause = max(self.retry, getattr(exc, "wait", 0))
            self.retry = min(self.retry * 2, LAST_RETRY)
            with contextlib.suppress(TimeoutError):
                await asyncio.wait_for(self.changed.wait(), pause)


class Body(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)


class TelegramSettings(Body):
    on: bool
    token: str | None = Field(default=None, max_length=200, repr=False)


class TelegramPerson(Body):
    # The number that Telegram gives a person. It has up to 52 bits.
    id: int = Field(gt=0, lt=1 << 52)
    name: str = Field(default="", max_length=32)
    owner: bool = False


class ThinkerSettings(Body):
    on: bool
    minutes: Literal[0, 5, 15, 60, 240]
    gestures: bool
    telegram: bool
    photos: bool
    senses: bool = False
    speak: bool = True


class On(Body):
    on: bool


class MemorySettings(Body):
    reflect: bool


class Note(Body):
    text: str = Field(min_length=1)
    about: str = Field(default="", max_length=200)
    important: bool = False


class NoteChange(Body):
    """What the owner corrects. What is left out stays as it is."""

    text: str | None = Field(default=None, min_length=1)
    about: str | None = Field(default=None, max_length=200)
    important: bool | None = None
    # A note from a private talk can be opened to everyone, and never the other way round.
    private: Literal[False] | None = None


class Agents:
    def __init__(self, fleet, brain):
        self.cfg, self.store = fleet.cfg, fleet.store
        self.fleet, self.brain = fleet, brain
        self.telegram = Telegram(fleet, brain)
        self.voice = Voice(fleet, brain)
        self.devices = Devices(fleet, brain)
        brain.devices = self.devices
        brain.thinker = lambda slug: self.worker(slug).subject
        fleet.dataset.devices = self.devices
        self.reflection = Reflection(fleet)
        self.scans = Scans(fleet, brain, lambda slug: self.worker(slug).subject)
        self.store.migrate_thinker(self.cfg.slug if self.cfg.slug in fleet.ducks else fleet.first.cfg.slug)
        self.bot = Service("telegram", self.telegram.run, self.store)
        self.workers = {}
        if not self.cfg.preview:
            fleet.supervise = self.supervise

    def worker(self, slug=""):
        control = self.fleet.get(slug)
        key = control.cfg.slug
        existing = self.workers.get(key)
        if not existing or existing.subject.control is not control:
            thinker = Thinker(self.fleet, self.brain, self.telegram, control, self.devices)
            self.workers[key] = Service("thinker", thinker.run, self.store, thinker)
        return self.workers[key]

    @property
    def thinker(self):
        return self.worker().subject

    @property
    def services(self):
        return {"telegram": self.bot, "thinker": self.worker()}

    def supervise(self, control):
        service = self.worker(control.cfg.slug)

        async def run():
            try:
                await service.supervise()
            finally:
                if self.workers.get(control.cfg.slug) is service:
                    self.workers.pop(control.cfg.slug)

        return run()

    def jobs(self):
        return [] if self.cfg.preview else [self.bot.supervise(), self.reflection.supervise()]

    def provider_changed(self):
        for service in self.workers.values():
            service.restart()

    def describe_thinker(self, control, video):
        service = self.worker(control.cfg.slug)
        thinker = service.subject
        return {
            "on": service.on,
            "state": service.state,
            "error": service.error,
            "minutes": thinker.minutes,
            "live": thinker.live,
            "video": video,
            "thinking": thinker.thinking,
            "gestures": thinker.allowed("gestures"),
            "telegram": thinker.allowed("telegram"),
            "photos": thinker.allowed("photos"),
            "senses": thinker.allowed("senses"),
            "speak": thinker.allowed("speak"),
            "listening": thinker.listening,
            "next": thinker.next,
            "last": thinker.last,
            "last_at": thinker.last_at,
            "mind": thinker.musings(),
            # Whether somebody has decided once how often it thinks, so that one press can switch it on.
            "set_up": thinker.set_up,
            "thoughts": self.store.thoughts(5, control.cfg.name),
        }

    def describe(self):
        video = astra.supported(providers.saved(self.cfg, self.store))
        thinkers = {c.cfg.slug: self.describe_thinker(c, video) for c in self.fleet.controls}
        return {
            "locked": self.cfg.preview,
            "model": providers.saved(self.cfg, self.store).cloud,
            "voice": {**self.voice.describe(), "devices": self.devices.describe()},
            "telegram": {
                "on": self.bot.on,
                "state": self.bot.state,
                "error": self.bot.error,
                "has_token": bool(self.store.get("telegram.token")),
                "username": self.telegram.username,
                "people": [
                    {**p, "owner": str(p["id"]) == self.store.telegram_owner()}
                    for p in self.telegram.people()
                ],
                "strangers": [
                    {"id": key, "name": name} for key, name in reversed(self.telegram.strangers.items())
                ],
            },
            "thinkers": thinkers,
            "thinker": {**thinkers[self.fleet.first.cfg.slug], "thoughts": self.store.thoughts(5)},
            "notes": [self.note(row) for row in self.store.notes()],
            "notes_total": (total := self.store.count_notes()[0]),
            "memory": self.reflection.describe(),
            # There is no limit. Apps that know one compare it with the number of notes, so it stays ahead of that.
            "max_notes": max(self.store.listed, (total // 100 + 1) * 100),
        }

    def note(self, row):
        """A note as the screens get it."""
        people = {str(p["id"]): p["name"] for p in self.telegram.people()}
        return {
            "id": row["id"],
            "ts": row["ts"],
            "text": row["text"],
            "about": row["about"],
            "confirmed": max(row["ts"], row["confirmed"]),
            "channel": row["channel"],
            "duck": row["duck"],
            "important": bool(row["important"]),
            # Who alone gets it back, on Telegram.
            "private": row["person"] and people.get(row["person"], "Someone on Telegram"),
        }

    def find_notes(self, query="", page=1, size=50):
        """One page of the notes: the newest first, or those that fit a search, best first."""
        start = (page - 1) * size
        total = self.store.count_notes()[0]
        if query.strip():
            rows = memory.search(self.store, query)
            found, rows = len(rows), rows[start : start + size]
        else:
            found, rows = total, self.store.notes_for(order="ts DESC, id DESC", limit=size, offset=start)
        return {
            "notes": [self.note(row) for row in rows],
            "found": found,
            "total": total,
            "page": page,
            "more": found > start + size,
        }

    def change_note(self, key, body):
        """The owner's correction of a note."""
        rows = self.store.notes_for(keys=[key])
        if not rows:
            raise HTTPException(404, "That note is already gone")
        new = {"confirmed": time.time()}
        if body.text is not None and (text := memory.plain(body.text)) != rows[0]["text"]:
            if not text:
                raise HTTPException(400, "Write a note first")
            new.update(text=text, ts=new["confirmed"])
        if body.about is not None:
            new["about"] = memory.plain(body.about)
        if body.important is not None:
            new["important"] = int(body.important)
        if body.private is False:
            new["person"] = ""
        return self.note(self.store.change_note(key, **new))

    def unlocked(self):
        if self.cfg.preview:
            raise Refused("The local preview runs only the chat agent")

    def change_telegram(self, body):
        self.unlocked()
        if body.token is not None:
            self.telegram.change_token(body.token)
        if body.on and not self.store.get("telegram.token"):
            raise Refused("Paste a bot token first")
        self.bot.switch(body.on)

    def change_thinker(self, body, slug=""):
        self.unlocked()
        service = self.worker(slug)
        thinker = service.subject
        choice = providers.saved(self.cfg, self.store)
        if body.on and not choice.cloud:
            raise Refused("Choose a model provider in Settings first")
        if body.senses:
            if body.minutes or not body.on or not astra.supported(choice):
                raise Refused("Choose continuous mode with GPT-6.3 Astra for device audio and video.")
            if thinker.live:
                raise Refused("End this duck’s live session first.")
            thinker.bridge()
        if body.on or thinker.allowed("senses"):
            # Switching off ends the senses. The next switching on brings them back.
            thinker.remember_senses(body.senses if body.on else True)
        self.store.put(thinker.prefix + ".interval", str(body.minutes))
        for name in ("gestures", "telegram", "photos", "senses", "speak"):
            self.store.put(thinker.prefix + "." + name, "on" if getattr(body, name) else "off")
        service.switch(body.on)

    def switch_thinker(self, on, slug=""):
        """The switch that is always in sight: on as it was the last time, and off."""
        self.unlocked()
        service = self.worker(slug)
        thinker = service.subject
        if on == service.on:
            return
        if on:
            choice = providers.saved(self.cfg, self.store)
            if not choice.cloud:
                raise Refused("Choose a model provider in Settings first")
            if not thinker.set_up:
                raise Refused("Choose first how often it thinks, under Agents → Thinker")
            if thinker.live:
                raise Refused("End this duck’s live session first.")
            senses = astra.supported(choice) and thinker.sensed()
        else:
            if thinker.allowed("senses"):
                thinker.remember_senses(True)
            senses = False
        self.store.put(thinker.prefix + ".senses", "on" if senses else "off")
        service.switch(on)


def router(agents):
    api = APIRouter(prefix="/api")

    @api.get("/agents")
    async def describe():
        return agents().describe()

    @api.put("/agents/telegram")
    async def telegram(body: TelegramSettings):
        agents().change_telegram(body)
        return agents().describe()

    @api.post("/agents/telegram/link")
    async def link():
        agents().unlocked()
        return agents().telegram.invite()

    @api.post("/agents/telegram/people")
    async def allow_person(body: TelegramPerson):
        agents().unlocked()
        agents().telegram.allow(body.id, body.name, body.owner)
        return agents().describe()

    @api.delete("/agents/telegram/people/{key}")
    async def remove_person(key: int):
        if not agents().telegram.remove(key):
            raise HTTPException(404, "That person is not connected")
        return agents().describe()

    @api.put("/agents/thinker")
    @api.put("/agents/thinker/{slug}")
    async def thinker(body: ThinkerSettings, slug: str = ""):
        agents().change_thinker(body, slug)
        return agents().describe()

    @api.put("/agents/thinker/{slug}/on")
    async def switch_thinker(body: On, slug: str):
        """Switch a duck's Thinker on as it was the last time, or off. PUT /api/agents/thinker/{slug} changes how it is."""
        agents().switch_thinker(body.on, slug)
        return agents().describe()

    @api.get("/agents/thinker/{slug}/turns")
    async def turns(slug: str, after: int = 0):
        """The last turns of a duck's Thinker, also the one that still goes on: what it saw, its reasoning, its tools with
        their answers, and what it told itself. `after` is the ID of the last turn that you have to its end."""
        return {"turns": agents().worker(slug).subject.turns_after(after)}

    @api.post("/agents/thinker/now")
    @api.post("/agents/thinker/{slug}/now")
    async def think(slug: str = ""):
        agents().unlocked()
        service = agents().worker(slug)
        worker = service.subject
        if not service.on or service.state != "on" or worker.thinking or worker.live or worker.listening:
            raise Refused("This thinker is busy or off")
        worker.now.set()
        return {"ok": True}

    @api.put("/agents/voice")
    async def voice(body: VoiceChoice):
        agents().unlocked()
        agents().voice.change(body)
        return agents().describe()

    @api.get("/memory")
    async def describe_memory():
        """What `memory` in /api/agents has, and how many model calls it takes to learn from what nobody read yet."""
        reflection = agents().reflection
        return {**reflection.describe(), "unread": await reflection.unread()}

    @api.put("/memory")
    async def memory_settings(body: MemorySettings):
        agents().unlocked()
        agents().reflection.switch(body.reflect)
        return agents().describe()

    @api.post("/memory/past")
    async def learn_past():
        agents().unlocked()
        agents().reflection.learn_past()
        return agents().describe()

    @api.delete("/memory/past")
    async def stop_learning():
        agents().reflection.stop()
        return agents().describe()

    @api.post("/notes")
    async def add_note(body: Note):
        if not memory.plain(body.text):
            raise HTTPException(400, "Write a note first")
        memory.learn(agents().store, body.text, about=body.about, important=body.important, channel="page")
        return agents().describe()

    @api.get("/notes")
    async def find_notes(
        q: str = Query("", max_length=500), page: int = Query(1, ge=1), size: int = Query(50, ge=1, le=200)
    ):
        return agents().find_notes(q, page, size)

    @api.put("/notes/{key}")
    async def change_note(key: int, body: NoteChange):
        return agents().change_note(key, body)

    @api.delete("/notes/{key}")
    async def forget(key: int):
        if not agents().store.remove_note(key):
            raise HTTPException(404, "That note is already gone")
        return agents().describe()

    return api
