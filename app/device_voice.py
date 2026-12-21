import asyncio
import contextlib
import hashlib
import json
import secrets
from pathlib import Path

from fastapi import APIRouter, Request, WebSocket, WebSocketDisconnect
from fastapi.responses import FileResponse
from pydantic import BaseModel

from .protocol import Refused
from .voice import FRAME_BYTES, Hangup, Voice


class StartCall(BaseModel):
    peer: str


class Link:
    def __init__(self, ws, control, fingerprint):
        self.ws = ws
        self.control = control
        self.fingerprint = fingerprint
        self.task = None
        self.mic = None
        self.monitor = None
        self.rate = 0
        self.voice = None
        self.lock = asyncio.Lock()
        self.error = ""
        # Recording runs, called with (rate, pcm) for everything the microphone hears.
        self.taps = set()

    @property
    def active(self):
        return self.task is not None and not self.task.done()

    async def send(self, event):
        try:
            async with asyncio.timeout(4):
                if isinstance(event, bytes):
                    await self.ws.send_bytes(event)
                elif event["type"] in ("ready", "flush", "end"):
                    await self.ws.send_json(event)
        except (WebSocketDisconnect, RuntimeError, TimeoutError, OSError):
            raise Hangup from None

    async def configure(self):
        if self.rate:
            await self.send({"type": "end"})
            self.rate = 0
        request = self.voice
        if request is None and (self.monitor is not None or self.taps):
            request = {"type": "ready", "input": 16000, "output": 24000, "capture_only": True}
        if request:
            await self.send(request)
            self.rate = request["input"]

    async def say(self, event):
        async with self.lock:
            if isinstance(event, bytes) or event["type"] == "flush":
                await self.send(event)
            elif event["type"] in ("ready", "end"):
                self.voice = event if event["type"] == "ready" else None
                await self.configure()

    @contextlib.asynccontextmanager
    async def listen_for_thinker(self):
        if self.monitor is not None:
            raise Refused("The microphone already has a Thinker.")
        self.monitor = asyncio.Queue(maxsize=30)
        try:
            async with self.lock:
                if not self.voice and not self.rate:
                    await self.configure()
            yield self.monitor
        except Hangup:
            raise Refused("The audio bridge disconnected.") from None
        finally:
            async with self.lock:
                self.monitor = None
                if not self.voice and not self.taps:
                    with contextlib.suppress(Hangup):
                        await self.configure()

    async def hear(self, tap):
        """Give a recording run everything the microphone hears, opening it when nothing else has."""
        async with self.lock:
            self.taps.add(tap)
            if not self.voice and not self.rate:
                with contextlib.suppress(Hangup):
                    await self.configure()

    async def unhear(self, tap):
        async with self.lock:
            self.taps.discard(tap)
            if not self.voice and self.monitor is None and not self.taps and self.rate:
                with contextlib.suppress(Hangup):
                    await self.configure()

    async def call(self, voice, peer, alive):
        self.mic = asyncio.Queue(maxsize=64)
        try:
            await voice.converse(peer, self.mic.get, self.say, alive)
        except Refused as exc:
            self.error = str(exc)
        except Hangup:
            self.error = "Lost the audio connection."
        finally:
            self.mic = None
            with contextlib.suppress(Hangup):
                await self.say({"type": "end"})

    async def stop(self):
        if self.active:
            self.task.cancel()
            await asyncio.gather(self.task, return_exceptions=True)

    async def listen(self, valid):
        await self.ws.accept()
        while valid():
            try:
                async with asyncio.timeout(2):
                    message = await self.ws.receive()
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
            if self.monitor is not None and self.rate:
                if self.monitor.full():
                    self.monitor.get_nowait()
                self.monitor.put_nowait((self.rate, audio))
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
                    "connected": bool(link and self.valid(slug, link)),
                    "active": bool(link and link.active),
                    "listening": bool(link and link.monitor is not None),
                    "recording": bool(link and link.taps),
                    "error": link.error if link else "",
                }
            )
        return devices

    async def connect(self, ws, slug, token):
        try:
            control = self.control(slug)
        except Refused:
            return await ws.close()
        saved = self.saved(slug)
        if slug in self.links or not secrets.compare_digest(saved, fingerprint(control, token)):
            return await ws.close()
        link = self.links[slug] = Link(ws, control, saved)
        try:
            await link.listen(lambda: self.valid(slug, link))
        except (WebSocketDisconnect, RuntimeError, OSError):
            pass
        finally:
            self.links.pop(slug, None)
            await link.stop()
            with contextlib.suppress(WebSocketDisconnect, RuntimeError, OSError):
                await ws.close()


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
            with contextlib.suppress(RuntimeError, WebSocketDisconnect, OSError):
                await link.ws.close()
        return agents().describe()

    @api.post("/api/agents/device/{slug}/start")
    async def start(slug: str, body: StartCall, req: Request):
        devices = agents().devices
        control = devices.control(slug)
        link = devices.links.get(slug)
        if not link or not devices.valid(slug, link):
            raise Refused("Connect the duck’s audio bridge first.")
        peer = devices.fleet.tabs.get(body.peer)
        if not peer or peer.guest or peer.identity != gate.identity(req):
            raise Refused("Dashboard reconnected. Start voice again.")
        if link.active:
            raise Refused("This duck is already talking.")
        if not agents().voice.describe()["ready"]:
            raise Refused("Set up a voice provider first.")

        def alive():
            return (
                devices.valid(slug, link)
                and voice.duck == control.cfg.name
                and devices.fleet.tabs.get(peer.id) is peer
                and gate.identity(req) == peer.identity
            )

        link.error = ""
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
