import argparse
import asyncio
import collections
import contextlib
import getpass
import json
import os
import re
import stat
import sys
from array import array
from pathlib import Path
from urllib.parse import urlsplit

from websockets.asyncio.client import connect
from websockets.exceptions import ConnectionClosed, InvalidStatus

try:
    import numpy as np
    from pywebrtc_audio import EchoCanceller
except ImportError:  # Without them the bridge still talks, but nobody can interrupt it.
    np = EchoCanceller = None

# Rates WebRTC's echo canceller runs at. Other rates are recorded at the first and resampled.
AEC_RATES = (16000, 32000, 48000)
FRAME = 0.02
# Without echo cancellation the microphone still hears the duck this long after its audio has played.
TAIL = 0.25


async def terminate(process):
    if process is not None:
        if process.returncode is None:
            with contextlib.suppress(ProcessLookupError):
                process.kill()
        await process.wait()


async def pcm(program, device, rate):
    if type(rate) is not int or not 8000 <= rate <= 48000:
        raise ValueError("Invalid sample rate")
    pipe = asyncio.subprocess.PIPE
    return await asyncio.create_subprocess_exec(
        program,
        "-q",
        "-D",
        device,
        "-t",
        "raw",
        "-c",
        "1",
        "-f",
        "S16_LE",
        "-r",
        str(rate),
        "--buffer-time=80000",
        stdin=pipe if program == "aplay" else asyncio.subprocess.DEVNULL,
        stdout=pipe if program == "arecord" else asyncio.subprocess.DEVNULL,
    )


class EchoGate:
    def __init__(self):
        self.level = self.elapsed = self.loud = 0

    def filter(self, frame, speaking):
        if not speaking:
            self.level = self.elapsed = self.loud = 0
            return frame
        if self.loud >= 10:
            return frame
        samples = array("h", frame)
        power = sum(v * v for v in samples) / len(samples)
        self.elapsed += 1
        if self.elapsed > 25 and power > max(655**2, self.level * 4):
            self.loud += 1
        else:
            self.loud = max(0, self.loud - 1)
            self.level = max(power, self.level * 0.98)
        return frame if self.loud >= 10 else bytes(len(frame))


def resample(samples, rate, to):
    if rate == to or not len(samples):
        return samples
    count = round(len(samples) * to / rate)
    return np.interp(np.arange(count) * rate / to, np.arange(len(samples)), samples)


class Resampler:
    """Linear resampling for a stream of frames, continuous across their edges."""

    def __init__(self, rate, to):
        self.step, self.next, self.last = rate / to, 0.0, 0.0

    def __call__(self, samples):
        if self.step == 1:
            return samples
        known = np.concatenate([[self.last], samples])
        at = np.arange(self.next, len(samples) - 1 + 1e-9, self.step)
        out = np.interp(at + 1, np.arange(len(known)), known)
        self.next = (at[-1] if len(at) else self.next - self.step) + self.step - len(samples)
        self.last = float(samples[-1]) if len(samples) else self.last
        return out


class Echo:
    """Cancels the duck's own voice in its microphone with WebRTC's echo canceller.

    The speaker's audio is laid out on the clock it was scheduled to play at. A microphone frame
    read at some moment is given the audio scheduled for that same moment as its reference, which
    is always a little early (by the playback and capture buffers), the side WebRTC's echo
    canceller copes with. Everything else is passed on: the speech model decides when someone is
    talking over the duck, and the dashboard then stops it.
    """

    def __init__(self, rate):
        self.rate = rate
        self.canceller = EchoCanceller(sample_rate=rate)
        self.parts = collections.deque()

    def played(self, start, sound, rate):
        samples = np.frombuffer(sound, dtype="<i2").astype(np.float32)
        self.parts.append((start, resample(samples, rate, self.rate)))

    def clear(self):
        self.parts.clear()

    def far(self, end, count):
        out = np.zeros(count, dtype=np.float32)
        begin = end - count / self.rate
        while self.parts and self.parts[0][0] + len(self.parts[0][1]) / self.rate <= begin:
            self.parts.popleft()
        for start, samples in self.parts:
            if start >= end:
                break
            at = round((start - begin) * self.rate)
            low, high = max(0, -at), min(len(samples), count - at)
            if high > low:
                out[at + low : at + high] = samples[low:high]
        return np.clip(out, -32768, 32767).astype(np.int16)

    def clean(self, frame, end):
        """The frame, read at `end`, with the duck's own voice taken out."""
        near = np.frombuffer(frame, dtype="<i2")
        return np.asarray(self.canceller.process(near, self.far(end, len(near))), dtype=np.int16)


class Audio:
    def __init__(self, ws, source, sink):
        self.ws, self.source, self.sink = ws, source, sink
        self.mic = self.speaker = self.player = self.echo = None
        self.until = 0
        self.rate = 24000
        self.queued = 0
        self.playback = asyncio.Queue(maxsize=512)

    async def capture(self, rate, send):
        loop = asyncio.get_running_loop()
        gate = EchoGate()
        convert = Resampler(rate, send) if self.echo else None
        size = 2 * (rate // 50)
        start, count = None, 0
        while True:
            sound = await self.mic.stdout.readexactly(size)
            if self.speaker and self.speaker.returncode is not None:
                raise OSError("Speaker closed")
            now = loop.time()
            count += 1
            # Each frame's moment comes from the sample count, so a late read does not move it.
            if start is None or abs(start + count * FRAME - now) > 0.1:
                start, count = now - FRAME, 1
            if not self.echo:
                await self.ws.send(gate.filter(sound, now < self.until + TAIL))
                continue
            clean = self.echo.clean(sound, start + count * FRAME)
            out = np.clip(np.round(convert(clean.astype(np.float32))), -32768, 32767)
            await self.ws.send(out.astype("<i2").tobytes())

    async def play(self, rate):
        loop = asyncio.get_running_loop()
        speaker = None
        try:
            speaker = self.speaker = await pcm("aplay", self.sink, rate)
            while True:
                sound = await self.playback.get()
                self.queued -= len(sound)
                begin = max(self.until, loop.time())
                self.until = begin + len(sound) / (2 * rate)
                if self.echo:
                    self.echo.played(begin, sound, rate)
                speaker.stdin.write(sound)
                await speaker.stdin.drain()
        finally:
            if self.speaker is speaker:
                self.speaker = None
            await terminate(speaker)

    async def hush(self):
        """Stop the speaker now and forget what was queued for it."""
        old = self.player
        self.playback = asyncio.Queue(maxsize=512)
        self.queued, self.until = 0, 0
        if self.echo:
            self.echo.clear()
        self.player = asyncio.create_task(self.play(self.rate))
        if old:
            old.cancel()
            await asyncio.gather(old, return_exceptions=True)

    async def receive(self, rate):
        self.rate = rate
        self.player = asyncio.create_task(self.play(rate))
        try:
            while True:
                packet = await self.ws.recv()
                if self.player.done():
                    self.player.result()
                if isinstance(packet, bytes):
                    if len(packet) % 2 or not packet:
                        raise ValueError("Invalid audio")
                    if self.playback.full():
                        raise ValueError("Delayed audio")
                    self.playback.put_nowait(packet)
                    self.queued += len(packet)
                elif json.loads(packet)["type"] == "flush":
                    await self.hush()
                else:
                    return
        finally:
            self.player.cancel()
            await asyncio.gather(self.player, return_exceptions=True)

    async def call(self, rates):
        listening = rates.get("capture_only")
        rate = rates["input"]
        if EchoCanceller and not listening:
            rate = rate if rate in AEC_RATES else AEC_RATES[0]
            self.echo = Echo(rate)
        print(
            "Call started. Microphone on."
            + ("" if listening or self.echo else " Install pywebrtc-audio to interrupt the duck."),
            flush=True,
        )
        self.mic = await pcm("arecord", self.source, rate)
        tasks = [
            asyncio.create_task(self.capture(rate, rates["input"])),
            asyncio.create_task(self.ws.recv() if listening else self.receive(rates["output"])),
        ]
        try:
            done, _ = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
            for task in done:
                task.result()
        finally:
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)
            await terminate(self.mic)
            print("Call ended. Microphone off.", flush=True)


async def run(args, key):
    delay = 1
    while True:
        try:
            async with connect(
                args.url,
                additional_headers={"Authorization": "Bearer " + key},
                proxy=None,
                compression=None,
                max_size=32768,
                ping_interval=8,
                ping_timeout=8,
            ) as ws:
                print("Paired. Waiting for a call.", flush=True)
                delay = 1
                async for packet in ws:
                    if isinstance(packet, str):
                        event = json.loads(packet)
                        if event["type"] == "ready":
                            await Audio(ws, args.input, args.output).call(event)
        except InvalidStatus as exc:
            if exc.response.status_code in (401, 403):
                raise SystemExit("Pairing refused. Check the key and stop any other bridge.") from None
        except FileNotFoundError:
            raise SystemExit("Install alsa-utils on the duck.") from None
        except (OSError, TimeoutError, ConnectionClosed, asyncio.IncompleteReadError) as exc:
            print("Audio connection ended.", type(exc).__name__, file=sys.stderr)
        await asyncio.sleep(delay)
        delay = min(30, delay * 2)


def main():
    parser = argparse.ArgumentParser(description="Connect one MicroDuck to its dashboard for voice calls.")
    parser.add_argument("url")
    parser.add_argument("--key-file", type=Path)
    parser.add_argument("--input", default="default")
    parser.add_argument("--output", default="default")
    args = parser.parse_args()
    url = urlsplit(args.url)
    if (
        url.scheme != "wss"
        or not url.hostname
        or url.username
        or url.query
        or url.fragment
        or not re.fullmatch(r"/ws/duck-audio/[a-z0-9_-]+", url.path)
    ):
        parser.error("Use the wss:// address from the Voice panel.")
    if args.key_file:
        info = args.key_file.stat()
        if info.st_uid != os.getuid() or not stat.S_ISREG(info.st_mode) or info.st_mode & 0o077:
            parser.error("Use an owner-only pairing key file (chmod 600).")
        key = args.key_file.read_text().strip()
    else:
        key = getpass.getpass("Duck pairing key: ").strip()
    if not re.fullmatch(r"[a-zA-Z0-9_-]{43}", key):
        parser.error("Invalid pairing key format.")
    try:
        asyncio.run(run(args, key))
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
