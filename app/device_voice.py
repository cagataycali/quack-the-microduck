import asyncio
import contextlib
import hashlib
import json
import secrets
import time
from pathlib import Path

from fastapi import APIRouter, Request, WebSocket, WebSocketDisconnect
from fastapi.responses import FileResponse
from pydantic import BaseModel

from .protocol import Refused
from .voice import FRAME_BYTES, Hangup, Voice

# After the voice provider refused a call that only speaks, seconds before a Thinker tries again.
RETRY = 60
# How long a call and the Thinker wait for a bridge that lost its connection, in seconds. The same time is
# allowed for the microphone to restart.
GRACE = 20


class StartCall(BaseModel):
    peer: str


class Monitor(asyncio.Queue):
    """What one listener beside the call hears, as (rate, pcm)."""

    def __init__(self, link):
        super().__init__(maxsize=30)
        self.link = link

    async def get(self):
        # A call that begins or ends restarts the microphone, and so does a bridge that reconnects. That takes
        # the duck a few seconds, in which silence is no fault.
        while True:
            try:
                return await asyncio.wait_for(super().get(), 3)
            except TimeoutError:
                if time.monotonic() - self.link.changed > GRACE:
                    raise Refused("Waiting for audio from this duck’s microphone.") from None


class Link:
    """A duck's microphone and speaker, shared by a call, the Thinker and recordings.

    It outlives a short loss of the bridge's connection: everyone keeps it, and the bridge that comes back
    carries on with what is wanted then."""

    def __init__(self, ws, control, fingerprint):
        self.ws = ws
        self.control = control
        self.fingerprint = fingerprint
        self.task = None
        self.mic = None
        # Everyone who listens beside the call: the Thinker, and videos being recorded.
        self.monitors = set()
        # What the bridge was last told to open, and what the call wants open.
        self.opened = None
        self.voice = None
        self.lock = asyncio.Lock()
        self.error = ""
        # Whether the bridge is connected, and when that or what it has open last changed.
        self.up = asyncio.Event()
        if ws is not None:
            self.up.set()
        self.changed = time.monotonic()
        # Whether the call only speaks for the duck's Thinker, and when one may be tried again after a failure.
        self.aside = False
        self.retry = 0.0
        # Recording runs, called with (rate, pcm) for everything the microphone hears.
        self.taps = set()

    @property
    def active(self):
        return self.task is not None and not self.task.done()

    @property
    def wanted(self):
        return bool(self.active or self.monitors or self.taps)

    @property
    def rate(self):
        """The rate the microphone runs at, or 0 while it is closed."""
        return self.opened["input"] if self.opened else 0

    async def send(self, event):
        try:
            async with asyncio.timeout(4):
                if isinstance(event, bytes):
                    await self.ws.send_bytes(event)
                else:
                    await self.ws.send_json(event)
        except (WebSocketDisconnect, RuntimeError, TimeoutError, OSError):
            raise Hangup from None

    def lost(self, ws):
        """The bridge's connection is gone. Another one may take over."""
        if self.ws is ws:
            self.ws = self.opened = None
            self.up.clear()
            self.changed = time.monotonic()

    async def configure(self):
        """Have the bridge open what is wanted now. One that is away hears of it when it comes back."""
        request = self.voice
        if request is None and (self.monitors or self.taps):
            request = {"type": "ready", "input": 16000, "output": 24000, "capture_only": True}
        if request == self.opened or not self.up.is_set():
            return
        self.changed = time.monotonic()
        try:
            if self.opened:
                self.opened = None
                await self.send({"type": "end"})
            if request:
                await self.send(request)
                self.opened = request
        except Hangup:
            self.lost(self.ws)

    async def say(self, event):
        """Pass on what the call has for the duck. While the bridge is away its words wait for it."""
        if not isinstance(event, bytes) and event["type"] != "flush":
            if event["type"] in ("ready", "end"):
                async with self.lock:
                    self.voice = event if event["type"] == "ready" else None
                    await self.configure()
            return
        try:
            async with asyncio.timeout(GRACE):
                while True:
                    await self.up.wait()
                    async with self.lock:
                        if not self.up.is_set():
                            continue
                        try:
                            return await self.send(event)
                        except Hangup:
                            self.lost(self.ws)
        except TimeoutError:
            raise Hangup from None

    @contextlib.asynccontextmanager
    async def listen_for_thinker(self):
        monitor = Monitor(self)
        async with self.lock:
            self.monitors.add(monitor)
            await self.configure()
        try:
            yield monitor
        finally:
            async with self.lock:
                self.monitors.discard(monitor)
                await self.configure()

    async def hear(self, tap):
        """Give a recording run everything the microphone hears, opening it when nothing else has."""
        async with self.lock:
            self.taps.add(tap)
            await self.configure()

    async def unhear(self, tap):
        async with self.lock:
            self.taps.discard(tap)
            await self.configure()

    async def call(self, voice, peer, alive, *, hears=True):
        self.mic = asyncio.Queue(maxsize=64) if hears else None
        try:
            await voice.converse(peer, self.mic.get if hears else None, self.say, alive)
        except Refused as exc:
            # A call that only speaks also ends this way once the duck may no longer speak.
            if hears or alive():
                self.error = str(exc)
                self.retry = time.monotonic() + RETRY
        except Hangup:
            self.error = "Lost the audio connection."
        finally:
            self.mic = None
            await self.say({"type": "end"})

    async def stop(self):
        if self.active:
            self.task.cancel()
            await asyncio.gather(self.task, return_exceptions=True)

    async def listen(self, ws, valid):
        self.ws = ws
        await ws.accept()
        async with self.lock:
            self.up.set()
            self.changed = time.monotonic()
            await self.configure()
        while valid() and self.ws is ws:
            try:
                async with asyncio.timeout(2):
                    message = await ws.receive()
            except TimeoutError:
                continue
            if message.get("text") is not None:
                if (event := barge(message["text"])) is None:
                    return
                if self.mic is not None and self.voice and not self.mic.full():
                    self.mic.put_nowait(event)
                continue
            audio = message.get("bytes")
            if not audio or len(audio) % 2 or len(audio) > FRAME_BYTES:
                return
            if self.rate:
                for tap in tuple(self.taps):
                    tap(self.rate, audio)
                for monitor in self.monitors:
                    if monitor.full():
                        monitor.get_nowait()
                    monitor.put_nowait((self.rate, audio))
            if self.mic is not None and self.voice:
                if self.mic.full():
                    self.mic.get_nowait()
                self.mic.put_nowait(audio)


def barge(text):
    """A bridge's report that someone talked over the duck, or None for anything else."""
    try:
        event = json.loads(text)
    except ValueError:
        return None
    if not isinstance(event, dict) or event.get("type") != "barge":
        return None
    dropped = event.get("dropped_ms")
    ok = type(dropped) is int and 0 <= dropped <= 3_600_000
    return {"type": "barge", "dropped_ms": dropped if ok else None}


def fingerprint(control, token):
    return hashlib.sha256(f"{control.cfg.robot_id}:{token}".encode()).hexdigest()


class Devices:
    def __init__(self, fleet, brain):
        self.fleet, self.brain = fleet, brain
        self.links = {}
        # Bridges that lost their connection and may come back.
        self.waiting = set()

    def control(self, slug):
        c = self.fleet.get(slug)
        if self.fleet.cfg.preview or not self.fleet.cfg.secure or c.cfg.mode != "robot":
            raise Refused("Duck audio requires a physical duck and HTTPS.")
        return c

    def saved(self, slug):
        return self.fleet.store.get("audio." + slug)

    def valid(self, slug, link):
        return (
            self.links.get(slug) is link
            and link.control in self.fleet.controls
            and link.control.cfg.mode == "robot"
            and self.saved(slug) == link.fingerprint
        )

    def describe(self):
        devices = []
        for c in self.fleet.controls:
            if c.cfg.mode != "robot":
                continue
            slug = c.cfg.slug
            link = self.links.get(slug)
            devices.append(
                {
                    "slug": slug,
                    "name": c.cfg.name,
                    "paired": bool(self.saved(slug)),
                    "connected": bool(link and self.valid(slug, link) and link.up.is_set()),
                    "active": bool(link and link.active and not link.aside),
                    "listening": bool(link and link.monitors),
                    "recording": bool(link and link.taps),
                    "error": link.error if link else "",
                }
            )
        return devices

    def can_speak(self, slug):
        """Whether a duck's Thinker can speak through the audio bridge without a call."""
        link = self.links.get(slug)
        return bool(
            link
            and self.valid(slug, link)
            and link.up.is_set()
            and (link.active or time.monotonic() >= link.retry)
            and Voice(self.fleet, self.brain).describe()["ready"]
        )

    def speak(self, slug, allowed):
        """Open a call that only says the lines waiting for this duck. It hears nothing and has no tools."""
        link = self.links[slug]
        if link.active:
            return
        voice = Voice(self.fleet, self.brain, link.control.cfg.name)

        def alive():
            return self.valid(slug, link) and voice.duck == link.control.cfg.name and allowed()

        link.aside, link.error = True, ""
        link.task = asyncio.create_task(link.call(voice, None, alive, hears=False))

    async def connect(self, ws, slug, token):
        try:
            control = self.control(slug)
        except Refused:
            return await ws.close()
        saved = self.saved(slug)
        link = self.links.get(slug)
        if link and self.valid(slug, link) and link.ws is not None:
            return await ws.close()
        if not secrets.compare_digest(saved, fingerprint(control, token)):
            return await ws.close()
        if link is None or not self.valid(slug, link):
            old, link = link, Link(None, control, saved)
            self.links[slug] = link
            if old:
                await old.stop()
        try:
            await link.listen(ws, lambda: self.valid(slug, link))
        except (WebSocketDisconnect, RuntimeError, OSError):
            pass
        finally:
            link.lost(ws)
            with contextlib.suppress(WebSocketDisconnect, RuntimeError, OSError):
                await ws.close()
            if self.valid(slug, link) and link.wanted:
                task = asyncio.create_task(self.wait(slug, link))
                self.waiting.add(task)
                task.add_done_callback(self.waiting.discard)
            else:
                await self.drop(slug, link)

    async def wait(self, slug, link):
        """Keep what runs through a bridge for a moment, in case it comes back."""
        try:
            await asyncio.wait_for(link.up.wait(), GRACE)
        except TimeoutError:
            await self.drop(slug, link)

    async def drop(self, slug, link):
        if link.ws is None:
            if self.links.get(slug) is link:
                del self.links[slug]
            await link.stop()

    async def close(self):
        for task in self.waiting:
            task.cancel()
        stops = [link.stop() for link in self.links.values()]
        await asyncio.gather(*self.waiting, *stops, return_exceptions=True)


def router(agents, gate):
    api = APIRouter()

    @api.get("/api/agents/device/bridge")
    async def bridge():
        agents().unlocked()
        return FileResponse(
            Path(__file__).with_name("duck_audio.py"), filename="duck_audio.py", media_type="text/plain"
        )

    @api.post("/api/agents/device/{slug}/pair")
    async def pair(slug: str):
        devices = agents().devices
        control = devices.control(slug)
        if devices.saved(slug):
            raise Refused("Unpair the previous bridge first.")
        token = secrets.token_urlsafe(32)
        devices.fleet.store.put("audio." + slug, fingerprint(control, token))
        return {"key": token}

    @api.delete("/api/agents/device/{slug}")
    async def unpair(slug: str):
        devices = agents().devices
        devices.control(slug)
        service = agents().worker(slug)
        if service.subject.allowed("senses"):
            service.store.put(service.prefix + ".senses", "off")
            service.switch(False)
        devices.fleet.store.put("audio." + slug, "")
        link = devices.links.get(slug)
        if link:
            await link.stop()
            if link.ws is not None:
                with contextlib.suppress(RuntimeError, WebSocketDisconnect, OSError):
                    await link.ws.close()
        return agents().describe()

    @api.post("/api/agents/device/{slug}/start")
    async def start(slug: str, body: StartCall, req: Request):
        devices = agents().devices
        control = devices.control(slug)
        link = devices.links.get(slug)
        if not link or not devices.valid(slug, link) or not link.up.is_set():
            raise Refused("Connect the duck’s audio bridge first.")
        peer = devices.fleet.tabs.get(body.peer)
        if not peer or peer.who != gate.who(req):
            raise Refused("Dashboard reconnected. Start voice again.")
        if link.active and link.aside:
            await link.stop()
        if link.active:
            raise Refused("This duck is already talking.")
        if not agents().voice.describe()["ready"]:
            raise Refused("Set up a voice provider first.")

        def alive():
            return (
                devices.valid(slug, link)
                and voice.duck == control.cfg.name
                and devices.fleet.tabs.get(peer.id) is peer
                and gate.who(req) == peer.who
                and not (peer.guest and peer.guest.supervised and not devices.fleet.attended())
            )

        link.aside, link.error = False, ""
        voice = Voice(devices.fleet, devices.brain, control.cfg.name)
        link.task = asyncio.create_task(link.call(voice, peer, alive))
        return agents().describe()

    @api.post("/api/agents/device/{slug}/stop")
    async def stop(slug: str):
        devices = agents().devices
        link = devices.links.get(slug)
        if link:
            await link.stop()
        return agents().describe()

    @api.websocket("/ws/duck-audio/{slug}")
    async def audio(ws: WebSocket, slug: str):
        auth = ws.headers.get("authorization", "")
        if not gate.host_ok(ws) or "origin" in ws.headers or not auth.startswith("Bearer "):
            return await ws.close()
        await agents().devices.connect(ws, slug, auth[7:])

    return api
