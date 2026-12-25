import asyncio
import contextlib
import secrets
import time
from collections import deque
from typing import Literal

import numpy as np
from anyio import CancelScope
from fastapi import WebSocketDisconnect
from openai import APIConnectionError
from pydantic import BaseModel, ConfigDict, Field

from . import astra, episodes, providers
from .control import Command, seats
from .protocol import TRACKS, Refused

CHUNK_BYTES = 32 << 10
JPEG_BYTES = 256 << 10
MAX_PACKET = astra.PCM_BYTES + JPEG_BYTES


def convert(rate, sound):
    if rate == astra.RATE:
        return sound
    samples = np.frombuffer(sound, dtype="<i2")
    count = round(len(samples) * astra.RATE / rate)
    positions = np.arange(count) * rate / astra.RATE
    return np.interp(positions, np.arange(len(samples)), samples).astype("<i2").tobytes()


class Start(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    peer: str = Field(min_length=1, max_length=64)
    duck: str = Field(min_length=1, max_length=64)
    epoch: int
    seconds: Literal[4, 6, 15, 30, 60]


def reasoning(text):
    """The part of an entry that says how the model came to it. Talk folds it up."""
    return [{"type": "reasoning", "text": text.strip()}] if text.strip() else []


async def express(control, peer, epoch, choice, reaction, seen, *, before=()):
    """Make a face. Returns the part that tells of it, and the row in the log when there are words to it."""
    turn = episodes.Turn("", choice.model)
    turn.think(reaction.message)
    command = Command(action="express", name=reaction.expression, stamp=time.monotonic(), epoch=epoch)
    with episodes.action_source("thinker", "duck_expression", turn) as call:
        result = await control.perform(peer, command, actor="agent")
        if control.capture:
            control.capture.tool_result(call, True, result)
    control.note("thinker", "tool", f"Expression · {reaction.expression}", "thinker")

    media = f"{seen} frames + audio"
    if reaction._tier:
        media += f" · {reaction._tier}"
    face = {
        "type": "tool",
        "name": "expression",
        "input": media,
        "ok": True,
        "text": f"{reaction.expression} · {'Simulated' if control.sim else 'Command accepted'}",
    }
    if not reaction.message.strip():
        return face, 0
    return face, control.store.add(
        "thinker",
        "thought",
        reaction.message,
        "thinker",
        control.cfg.name,
        parts=[
            *before,
            face,
            {"type": "text", "text": reaction.message},
        ],
    )


class LiveThinker:
    def __init__(self, agents, body, identity):
        self.agents = agents
        self.thinker = agents.worker(body.duck).subject
        self.fleet = self.thinker.fleet
        self.choice = providers.saved(self.fleet.cfg, self.fleet.store)
        self.identity = identity
        self.peer = self.fleet.tabs.get(body.peer)
        self.control = self.fleet.get(body.duck)
        self.start = body
        self.frames = deque(maxlen=astra.SAMPLES)
        self.fresh = asyncio.Event()
        self.confirmed = asyncio.Event()
        self.challenge = None
        self.jobs = {}
        # Sound from the duck's own microphone, through its audio bridge. None uses the browser's.
        self.heard = None

    def check(self):
        control, store = self.control, self.fleet.store
        if (
            not self.peer
            or self.peer.who != self.identity()
            or self.fleet.tabs.get(self.start.peer) is not self.peer
        ):
            raise Refused("Dashboard reconnected. Start live interaction again.")
        if not astra.supported(self.choice) or providers.saved(self.fleet.cfg, store) != self.choice:
            raise Refused("Select GPT-6.3 Astra in Settings and start again.")
        if not self.thinker.allowed("gestures") or (not control.sim and not store.allows("agent_gestures")):
            raise Refused("Allow gestures before starting live interaction.")
        if (
            self.fleet.get(self.start.duck) is not control
            or control.epoch != self.start.epoch
            or control.off
        ):
            raise Refused("Controls changed or expired. Start again when ready.")
        if control.driver or control.games or control.stopping:
            raise Refused("End other actions before starting live interaction.")
        if problem := control.blocked():
            raise Refused(problem)
        if not control.sim and (store.get("agent_camera") != "on" or not control.device.snapshot()):
            raise Refused("Allow camera access and wait for a fresh duck camera feed.")

    def expressions(self):
        return [x for x in self.control.device.expressions() if x in TRACKS and not seats(x)]

    async def receive(self, ws):
        while True:
            async with asyncio.timeout(3 if self.frames else 10):
                data = bytearray()
                while True:
                    message = await ws.receive()
                    if message["type"] == "websocket.disconnect":
                        raise WebSocketDisconnect()
                    if self.challenge and message.get("text") == self.challenge:
                        self.confirmed.set()
                        continue
                    chunk = message.get("bytes")
                    if not chunk:
                        raise Refused("Unexpected live media packet.")
                    data.extend(chunk)
                    if len(data) < 4:
                        continue
                    size = int.from_bytes(data[:4], "big")
                    if size > MAX_PACKET or size < astra.PCM_BYTES or len(data) > size + 4:
                        raise Refused("Invalid live media size.")
                    if len(data) == size + 4:
                        break
            self.check()
            now = time.monotonic()
            pcm = bytes(data[4 : 4 + astra.PCM_BYTES])
            if self.heard is not None:
                if len(self.heard) < astra.PCM_BYTES:
                    continue
                pcm = bytes(self.heard[: astra.PCM_BYTES])
                del self.heard[: astra.PCM_BYTES]
            if self.control.sim:
                image = bytes(data[4 + astra.PCM_BYTES :])
                if not image.startswith(b"\xff\xd8") or not image.endswith(b"\xff\xd9"):
                    raise Refused("No panel camera picture.")
            else:
                image = self.control.device.snapshot()
                if size != astra.PCM_BYTES or not image:
                    raise Refused("The duck camera is unavailable.")
            if self.frames and now - self.frames[-1][0] > 1:
                self.frames.clear()
                self.fresh.clear()
            self.frames.append((now, image, pcm))
            if len(self.frames) == astra.SAMPLES:
                self.fresh.set()

    async def hear(self, stream):
        rate = 0
        while True:
            source, sound = await stream.get()
            if source != rate:
                rate = source
                self.heard.clear()
            self.heard.extend(convert(rate, sound))
            # Keep only the latest second, so the sound stays in step with the camera.
            del self.heard[: max(0, len(self.heard) - astra.FPS * astra.PCM_BYTES)]

    def duck_microphone(self):
        if self.control.sim:
            return None
        try:
            return self.thinker.bridge()
        except Refused:
            return None

    async def perform(self, reaction, seen):
        self.check()
        control = self.control
        if reaction.expression not in self.expressions():
            raise Refused("This duck cannot play that expression.")
        moment, row = self.thinker.begin(picture=self.frames[-1][1] if self.frames else None), 0
        moment.turn.reason(reaction._why)
        try:
            if spoken := self.thinker.voice(reaction):
                moment.did("voice_say", spoken)
            self.thinker.put_chips(reaction)
            before = list(moment.turn.parts)
            face, row = await express(
                control, self.peer, self.start.epoch, self.choice, reaction, seen, before=before
            )
            moment.turn.parts.append(face)
            if reaction.message.strip():
                moment.turn.parts.append({"type": "text", "text": reaction.message.strip()})
        finally:
            self.thinker.end(moment, "", reaction._why, row)

    def submit(self, number, now):
        expressions = self.expressions()
        if not expressions:
            raise Refused("No suitable expressions are available for this duck.")
        if not self.control.sim and all(image is self.frames[0][1] for _, image, _ in self.frames):
            raise Refused("The camera feed stopped updating.")
        clip = astra.Clip([x[1] for x in self.frames], b"".join(x[2] for x in self.frames))
        store = self.fleet.store
        job = asyncio.create_task(
            astra.react(
                self.choice,
                clip,
                expressions,
                store.shared(),
                self.control.cfg.name,
                aloud=self.thinker.outlet(),
                notes=self.thinker.known(),
                offered=self.thinker.offered(),
                search=self.thinker.search(self.choice),
            )
        )
        self.jobs[job] = (number, now)
        job.add_done_callback(lambda _: self.fresh.set())

    async def deliver(self, ws, number, reaction, seen):
        self.challenge = secrets.token_urlsafe(16)
        self.confirmed.clear()
        await ws.send_json({"type": "confirm", "id": self.challenge})
        try:
            await asyncio.wait_for(self.confirmed.wait(), 2)
        except TimeoutError:
            raise Refused("The tab could not confirm the gesture. No movement sent.") from None
        self.challenge = None
        if not self.frames or time.monotonic() - self.frames[-1][0] > 1:
            raise Refused("Live media stopped. No gesture sent.")
        await self.perform(reaction, seen)
        await ws.send_json(
            {
                "type": "reaction",
                "expression": reaction.expression,
                "message": reaction.message,
                "frames": seen,
                "turn": number,
                **({"tier": reaction._tier} if reaction._tier else {}),
                **({"analyzing": True} if self.jobs else {}),
            }
        )

    async def interact(self, ws):
        count = latest = failures = 0
        earliest = 0
        pending = None
        while True:
            await self.fresh.wait()
            self.fresh.clear()
            self.check()
            now = time.monotonic()
            for job in list(self.jobs):
                if not job.done():
                    continue
                number, sampled = self.jobs.pop(job)
                try:
                    reaction, seen = job.result()
                except Refused:
                    raise
                except Exception as exc:
                    status = providers.status_of(exc)
                    if (
                        (status == 429 and "insufficient_quota" not in providers.codes_of(exc))
                        or (status and status >= 500)
                        or isinstance(exc, (TimeoutError, ConnectionError, APIConnectionError))
                    ):
                        failures += 1
                        delay = min(120, (30 if status == 429 else 4) * 2 ** min(5, failures - 1))
                        earliest = max(earliest, now + delay)
                        await ws.send_json({"type": "retry", "seconds": delay})
                        continue
                    raise Refused(
                        providers.explain("OpenAI", exc, "Check access to video understanding.")
                    ) from None
                failures = 0
                if reaction.expression == "stop":
                    self.thinker.halted(reaction.heard)
                    await self.control.stop("Thinker")
                    self.thinker.hear(reaction.heard)
                    self.thinker.learn(reaction)
                    await ws.send_json({"type": "end", "text": "Interaction stopped."})
                    return
                self.thinker.learn(reaction)
                self.thinker.hear(reaction.heard)
                if number > latest:
                    latest = number
                    pending = (sampled, reaction, seen)
            if (
                now >= earliest
                and len(self.jobs) < 2
                and len(self.frames) == astra.SAMPLES
                and astra.SECONDS - 1 <= now - self.frames[0][0] <= astra.SECONDS + 1
            ):
                count += 1
                earliest = now + self.start.seconds
                self.submit(count, now)
                await ws.send_json({"type": "thinking", "turn": count})
            self.thinker.analyzing = len(self.jobs)
            if (
                pending
                and now >= self.control.effect_until
                and not self.control.busy
                and not self.control.show
            ):
                sampled, reaction, seen = pending
                pending = None
                if now - sampled > 30:
                    await ws.send_json({"type": "stale"})
                    continue
                await self.deliver(ws, latest, reaction, seen)

    @staticmethod
    async def watch(jobs):
        done, _ = await asyncio.wait(jobs, return_when=asyncio.FIRST_COMPLETED)
        for job in done:
            job.result()

    async def run(self, ws):
        self.agents.unlocked()
        if self.thinker.live or self.thinker.thinking or self.thinker.allowed("senses"):
            raise Refused("The thinker is already in use.")
        providers.usable(self.choice)
        await self.control.stop_roaming()
        self.check()
        if not self.expressions():
            raise Refused("No suitable expressions are available for this duck.")
        if self.control.show:
            raise Refused("Wait for the current action to finish.")
        link = self.duck_microphone()
        self.thinker.live = self.start.duck
        self.thinker.live_peer = self.peer
        jobs = []
        try:
            async with link.listen_for_thinker() if link else contextlib.nullcontext() as stream:
                if stream is not None:
                    self.heard = bytearray()
                    self.thinker.listening = True
                await ws.send_json(
                    {
                        "type": "ready",
                        "fps": astra.FPS,
                        "rate": astra.RATE,
                        "seconds": astra.SECONDS,
                        "chunk_bytes": CHUNK_BYTES,
                        "jpeg_bytes": JPEG_BYTES,
                        "microphone": "duck" if stream is not None else "browser",
                    }
                )
                jobs = [asyncio.create_task(self.receive(ws)), asyncio.create_task(self.interact(ws))]
                if stream is not None:
                    jobs.append(asyncio.create_task(self.hear(stream)))
                try:
                    await self.watch(jobs)
                finally:
                    for job in jobs:
                        job.cancel()
        finally:
            jobs.extend(self.jobs)
            for job in jobs:
                job.cancel()
            self.frames.clear()
            self.thinker.live = ""
            self.thinker.live_peer = None
            self.thinker.listening = False
            self.heard = None
            self.thinker.analyzing = 0
            with CancelScope(shield=True):
                await asyncio.gather(*jobs, return_exceptions=True)
