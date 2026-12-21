import asyncio
import contextlib
import logging
from typing import Literal

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, ConfigDict, Field

from . import astra, providers
from .device_voice import Devices
from .protocol import Refused
from .telegram import Telegram
from .thinker import Thinker
from .voice import Voice, VoiceChoice

FIRST_RETRY, LAST_RETRY = 5, 300


class Service:
    def __init__(self, name, run, store, subject=None):
        self.subject = subject
        self.prefix = subject.prefix if subject else name
        self.name, self.run, self.store = name, run, store
        self.state = "off"
        self.error = ""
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
        self.changed.set()

    def ready(self, error=""):
        self.state = "on"
        self.retry = FIRST_RETRY
        self.fail(error)

    def fail(self, error):
        if error and error != self.error:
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


class ThinkerSettings(Body):
    on: bool
    minutes: Literal[0, 5, 15, 60, 240]
    gestures: bool
    telegram: bool
    photos: bool
    senses: bool = False


class Note(Body):
    text: str = Field(min_length=1)


class Agents:
    def __init__(self, fleet, brain):
        self.cfg, self.store = fleet.cfg, fleet.store
        self.fleet, self.brain = fleet, brain
        self.telegram = Telegram(fleet, brain)
        self.voice = Voice(fleet, brain)
        self.devices = Devices(fleet, brain)
        brain.devices = self.devices
        fleet.dataset.devices = self.devices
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
        return [] if self.cfg.preview else [self.bot.supervise()]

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
            "listening": thinker.listening,
            "next": thinker.next,
            "last": thinker.last,
            "last_at": thinker.last_at,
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
                "people": self.telegram.people(),
            },
            "thinkers": thinkers,
            "thinker": {**thinkers[self.fleet.first.cfg.slug], "thoughts": self.store.thoughts(5)},
            "notes": self.store.notes(),
            "max_notes": self.store.max_notes,
        }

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
        self.store.put(thinker.prefix + ".interval", str(body.minutes))
        for name in ("gestures", "telegram", "photos", "senses"):
            self.store.put(thinker.prefix + "." + name, "on" if getattr(body, name) else "off")
        service.switch(body.on)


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

    @api.post("/notes")
    async def add_note(body: Note):
        text = " ".join(body.text.split())
        if not text:
            raise HTTPException(400, "Write a note first")
        if agents().store.add_note(text) is None:
            raise Refused("Memory is full. Delete a note first.")
        return agents().describe()

    @api.delete("/notes/{key}")
    async def forget(key: int):
        if not agents().store.remove_note(key):
            raise HTTPException(404, "That note is already gone")
        return agents().describe()

    return api
