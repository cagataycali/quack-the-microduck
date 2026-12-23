import asyncio
import io
import json
import random
import socket
from dataclasses import replace

from PIL import Image
from websockets.asyncio.client import connect

from app import astra, providers
from app.__main__ import dashboard_server
from app.server import create_app
from tests.conftest import run_async_live
from tests.test_live_thinker import CHOICE


@run_async_live
async def test_compressed_camera_and_audio(config, monkeypatch, store):
    providers.save(store, CHOICE)
    store.put("thinker:duck.gestures", "on")
    clips = []

    async def react(choice, clip, expressions, previous, duck, **_):
        clips.append(clip)
        return astra.Reaction(expression="curious", message="Hello!"), len(clip.frames)

    monkeypatch.setattr(astra, "react", react)
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
        cfg = replace(config, origin=f"http://127.0.0.1:{port}")
        server = dashboard_server(create_app(cfg), port)
        task = asyncio.create_task(server.serve(sockets=[sock]))
        try:
            async with asyncio.timeout(15):
                while not server.started:
                    if task.done():
                        await task
                        raise RuntimeError("Dashboard failed to start")
                    await asyncio.sleep(0.01)
                await stream(cfg, clips)
        finally:
            server.should_exit = True
            await task


async def stream(cfg, clips):
    def open_socket(path):
        return connect(
            f"ws://{cfg.authority}{path}",
            origin=cfg.origin,
            additional_headers={"Authorization": "Bearer " + cfg.owner},
            proxy=None,
            max_queue=None,
        )

    rng = random.Random(73)
    jpeg = io.BytesIO()
    Image.frombytes("RGB", (640, 480), rng.randbytes(640 * 480 * 3)).save(jpeg, "JPEG", quality=80)
    audio = rng.randbytes(astra.PCM_BYTES * astra.SAMPLES)
    async with open_socket("/ws") as panel, open_socket("/ws/thinker") as live:
        assert "permessage-deflate" in live.response.headers["Sec-WebSocket-Extensions"]
        while (state := json.loads(await panel.recv()))["type"] != "state":
            continue
        epoch = state["ducks"]["duck"]["control"]["epoch"]
        await live.send(json.dumps({"peer": state["peer"], "epoch": epoch, "duck": "duck", "seconds": 4}))
        ready = json.loads(await live.recv())
        assert ready["type"] == "ready"
        assert ready["chunk_bytes"] < jpeg.tell() <= ready["jpeg_bytes"]
        for i in range(astra.SAMPLES):
            if i:
                await asyncio.sleep(1 / astra.FPS)
            pcm = audio[i * astra.PCM_BYTES : (i + 1) * astra.PCM_BYTES]
            payload = pcm + jpeg.getvalue()
            frame = len(payload).to_bytes(4, "big") + payload
            size = ready["chunk_bytes"] if i else 4 * 1024
            for offset in range(0, len(frame), size):
                await live.send(frame[offset : offset + size])
        assert json.loads(await live.recv())["type"] == "thinking"
        challenge = json.loads(await live.recv())
        assert challenge["type"] == "confirm"
        assert clips == [astra.Clip([jpeg.getvalue()] * astra.SAMPLES, audio)]
        await live.send(challenge["id"])
        assert json.loads(await live.recv())["type"] == "reaction"
