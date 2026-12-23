"""A private dashboard with pretend speech and a pretend Thinker, to test voice calls and live sessions without paying.

    scripts/fake_voice.sh <port> [--robot]      starts it (see there)

It runs the real server from the repository on loopback, with a temporary data folder. Three things are pretend: the speech
model, the Thinker's model, and with --robot the duck and its audio bridge. No real key is read, and nothing can connect to
anything but this computer. The key for the app is written to <data>/phone-key, readable by this user only.
"""

import argparse
import asyncio
import base64
import ipaddress
import json
import math
import os
import secrets
import socket
import struct
import sys
import time
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("--mini", type=Path, required=True)
parser.add_argument("--data", type=Path, required=True)
parser.add_argument("--port", type=int, required=True)
parser.add_argument("--robot", action="store_true", help="a pretend real duck with its own camera, microphone and speaker")
args = parser.parse_args()

# Keys of the person who runs this must not reach the server.
for name in list(os.environ):
    if any(word in name for word in ("KEY", "TOKEN", "SECRET", "AWS_", "OPENAI", "ANTHROPIC", "GEMINI", "DUCK_")):
        del os.environ[name]

real_connect, real_connect_ex = socket.socket.connect, socket.socket.connect_ex


def local(address):
    if not isinstance(address, tuple):
        return True
    try:
        return ipaddress.ip_address(address[0]).is_loopback
    except ValueError:
        return address[0] == "localhost"


def guarded(connect):
    def only_local(self, address):
        if not local(address):
            raise ConnectionRefusedError("The fake dashboard stays on this computer")
        return connect(self, address)

    return only_local


socket.socket.connect, socket.socket.connect_ex = guarded(real_connect), guarded(real_connect_ex)

sys.path.insert(0, str(args.mini))
sys.dont_write_bytecode = True

import strands.bidi.models.openai.realtime as realtime  # noqa: E402

from app import astra, lane, providers  # noqa: E402
from app.__main__ import dashboard_server  # noqa: E402
from app.agent import LocalCommands  # noqa: E402
from app.config import Config  # noqa: E402
from app.phones import digest  # noqa: E402
from app.server import create_app  # noqa: E402
from app.store import Store  # noqa: E402
from tests.standins import FakeSpeech  # noqa: E402

# What the person "said", what the duck answers, how long that takes to say, and the tool it uses.
SCRIPT = [
    ("Hello there. Can you hear me?", "Loud and clear. I was hoping you would call.", 3, None),
    ("Can you chirp for me?", "Sure, here it comes.", 2, ("duck_sound", {"sound": "chirp"})),
    ("Now look to your left.", "Looking left. There is a very interesting wall over here.", 4, ("duck_look", {"yaw": 40, "pitch": 0})),
    ("Tell me a long story.", "Once upon a time there was a small duck who wanted to see the whole kitchen. " * 3, 14, None),
    ("", "I heard something, but no words.", 2, None),
]


class Speech(FakeSpeech):
    """Answers the next line of the script whenever it heard about a second of sound since the last answer."""

    def __init__(self):
        super().__init__()
        self.turn, self.loud, self.quiet_until = 0, 0, 0.0

    async def send(self, raw):
        await super().send(raw)
        event = json.loads(raw)
        if event["type"] == "conversation.item.truncate":
            print(f"The model keeps {event['audio_end_ms']} ms of its reply", flush=True)
        if event["type"] != "input_audio_buffer.append" or time.monotonic() < self.quiet_until:
            return
        sound = base64.b64decode(event["audio"])
        self.loud += len(sound) if any(sound) else 0
        if self.loud > 48000:
            self.loud = 0
            self.answer()

    def answer(self):
        asked, said, seconds, tool = SCRIPT[self.turn % len(SCRIPT)]
        self.turn += 1
        n = self.turn
        self.quiet_until = time.monotonic() + seconds + 1.5
        # A soft voice-like hum. It plays through the Mac's speaker, so it stays quiet.
        hum = b"".join(
            struct.pack("<h", int(700 * math.sin(i / 20) * (0.6 - 0.4 * math.cos(i / 950)))) for i in range(int(24000 * seconds))
        )
        self.push(type="input_audio_buffer.speech_started", item_id=f"q{n}")
        self.push(type="conversation.item.input_audio_transcription.completed", item_id=f"q{n}", transcript=asked)
        self.push(type="response.created", response={"id": f"r{n}"})
        common = {"response_id": f"r{n}", "item_id": f"a{n}", "content_index": 0}
        for start in range(0, len(hum), 9600):
            self.push(type="response.output_audio.delta", delta=base64.b64encode(hum[start : start + 9600]).decode(), **common)
        for word in said.split(" "):
            self.push(type="response.output_audio_transcript.delta", delta=word + " ", **common)
        if tool:
            call = {"type": "function_call", "status": "completed", "call_id": f"c{n}", "name": tool[0], "arguments": json.dumps(tool[1])}
            self.push(type="response.output_item.done", item=call)
        spoken = {"type": "message", "role": "assistant", "content": [{"type": "output_audio", "transcript": said}]}
        self.push(type="response.done", response={"id": f"r{n}", "status": "completed", "output": [spoken]})


async def connect(url, additional_headers):
    return Speech()


realtime.websockets.connect = connect


async def react(choice, clip, expressions, previous, duck, **_):
    """The Thinker's answer. It checks that the clip is whole, as the real model would."""
    size = clip.metadata()
    assert size["width"] > 100 and len(clip.frames) == astra.SAMPLES and len(clip.audio) == astra.RATE * astra.SECONDS * 2
    await asyncio.sleep(1.2)
    react.turn += 1
    lines = ["Hello! I can see you.", "You moved. I like that.", "It is cosy here.", "What are you holding?"]
    loud = any(clip.audio)
    print(f"Turn {react.turn}: {size['width']}x{size['height']}, {'sound' if loud else 'silence'}", flush=True)
    wanted = [x for x in ("curious", "yes", "happy", "surprised") if x in expressions] or expressions
    reaction = astra.Reaction(expression=wanted[react.turn % len(wanted)], message=lines[react.turn % len(lines)])
    reaction._tier = "Standard"
    return reaction, len(clip.frames)


react.turn = 0
astra.react = react


class Local(Config):
    # A duck's own microphone needs an encrypted dashboard; on loopback nothing leaves the computer anyway.
    secure = True


args.data.mkdir(parents=True, exist_ok=True)
kind, device, more = Config, None, {}
if args.robot:
    from tests.browser_bridge import LabDuck

    async def offline(self):
        return False

    lane.Lane.connect = offline
    kind, device = Local, LabDuck()
    more = {"mode": "robot", "robot_id": "test", "setup": "md1:test:" + secrets.token_hex(32), "host": "invalid.test", "allow_motion": True}
cfg = kind("duck", "Duck", f"http://127.0.0.1:{args.port}", args.data / "duck", owner=secrets.token_urlsafe(40), **more)

store = Store(cfg.folder)
for name, value in {
    "provider": "openai",
    "model.openai": astra.MODEL,
    "key.openai": "fake-key-for-tests",
    "agent_camera": "on",
    "agent_gestures": "on",
    "thinker:duck.gestures": "on",
}.items():
    store.put(name, value)
key = secrets.token_urlsafe(32)
store.add_phone(secrets.token_hex(8), "Test phone", digest(key))
store.close()
file = args.data / "phone-key"
file.unlink(missing_ok=True)
with os.fdopen(os.open(file, os.O_WRONLY | os.O_CREAT, 0o600), "w") as out:
    out.write(key)

app = create_app(cfg, device)
# Chat answers with the dashboard's own local commands instead of a paid model.
providers.build = lambda choice: LocalCommands(app.state.fleet)


async def bridge():
    """The program on a real duck that lends its microphone and speaker to the dashboard."""
    from websockets.asyncio.client import connect as dial

    from app.device_voice import fingerprint

    fleet = app.state.fleet
    secret = secrets.token_urlsafe(32)
    fleet.store.put("audio.duck", fingerprint(fleet.get("duck"), secret))
    url = f"ws://127.0.0.1:{args.port}/ws/duck-audio/duck"
    async with dial(url, additional_headers={"Authorization": "Bearer " + secret}, proxy=None) as ws:
        rate, count = 0, 0

        async def listen():
            nonlocal count
            while True:
                if rate:
                    n = rate // 50
                    await ws.send(b"".join(struct.pack("<h", int(3000 * math.sin((count + i) / 9))) for i in range(n)))
                    count += n
                await asyncio.sleep(0.02)

        job = asyncio.create_task(listen())
        try:
            async for packet in ws:
                if isinstance(packet, str):
                    event = json.loads(packet)
                    rate = event["input"] if event["type"] == "ready" else 0 if event["type"] == "end" else rate
        finally:
            job.cancel()


async def main():
    server = dashboard_server(app, args.port)
    job = asyncio.create_task(server.serve())
    while not server.started and not job.done():
        await asyncio.sleep(0.05)
    helper = asyncio.create_task(bridge()) if args.robot and not job.done() else None
    await job
    if helper:
        helper.cancel()


asyncio.run(main())
