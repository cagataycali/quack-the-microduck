import argparse
import asyncio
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


class Audio:
    def __init__(self, ws, source, sink):
        self.ws, self.source, self.sink = ws, source, sink
        self.mic = self.speaker = None
        self.until = 0
        self.playback = asyncio.Queue(maxsize=512)

    async def capture(self, rate):
        gate = EchoGate()
        size = 2 * (rate // 50)
        while True:
            sound = await self.mic.stdout.readexactly(size)
            if self.speaker and self.speaker.returncode is not None:
                raise OSError("Speaker closed")
            speaking = asyncio.get_running_loop().time() < self.until + 0.25
            await self.ws.send(gate.filter(sound, speaking))

    async def play(self, rate):
        try:
            self.speaker = await pcm("aplay", self.sink, rate)
            while True:
                sound = await self.playback.get()
                self.until = max(self.until, asyncio.get_running_loop().time()) + len(sound) / (2 * rate)
                self.speaker.stdin.write(sound)
                await self.speaker.stdin.drain()
        finally:
            speaker, self.speaker = self.speaker, None
            await terminate(speaker)
            self.until = 0

    async def receive(self, rate):
        player = asyncio.create_task(self.play(rate))
        try:
            while True:
                packet = await self.ws.recv()
                if player.done():
                    player.result()
                if isinstance(packet, bytes):
                    if len(packet) % 2 or not packet or self.playback.full():
                        raise ValueError("Invalid or delayed audio")
                    self.playback.put_nowait(packet)
                elif json.loads(packet)["type"] == "flush":
                    player.cancel()
                    await asyncio.gather(player, return_exceptions=True)
                    self.playback = asyncio.Queue(maxsize=512)
                    player = asyncio.create_task(self.play(rate))
                else:
                    return
        finally:
            player.cancel()
            await asyncio.gather(player, return_exceptions=True)

    async def call(self, rates):
        print("Call started. Microphone on.", flush=True)
        self.mic = await pcm("arecord", self.source, rates["input"])
        tasks = [
            asyncio.create_task(self.capture(rates["input"])),
            asyncio.create_task(
                self.ws.recv() if rates.get("capture_only") else self.receive(rates["output"])
            ),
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
