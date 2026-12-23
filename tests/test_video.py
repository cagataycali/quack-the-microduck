import asyncio
import threading
import time

import pytest
from starlette.websockets import WebSocketDisconnect

from app import hardware
from app.hardware import Hardware
from tests.conftest import run_async_live
from tests.test_server import browser, sign_in


def video(client, cfg, origin=None):
    return client.websocket_connect(
        cfg.origin.replace("http", "ws", 1) + "/ws/video", headers={"Origin": origin or cfg.origin}
    )


def test_camera_requires_current_host_origin_and_session(config):
    with browser(config) as client:
        with pytest.raises(WebSocketDisconnect), video(client, config):
            pass
        sign_in(client, config)
        with pytest.raises(WebSocketDisconnect), video(client, config, "https://other.example.com"):
            pass
        with video(client, config) as channel:
            channel.send_text("move")
            with pytest.raises(WebSocketDisconnect) as gone:
                channel.receive_bytes()
            assert gone.value.code == 1008


def test_video_sends_only_the_newest_frame_and_honors_logout(config):
    with browser(config) as client:
        sign_in(client, config)
        device = client.app.state.fleet.first.device
        with video(client, config) as channel:
            device.frame, device.frame_time = b"first", time.monotonic()
            channel.send_text("next")
            assert channel.receive_bytes() == b"first"
            device.frame = b"skipped"
            device.frame = b"latest"
            channel.send_text("next")
            assert channel.receive_bytes() == b"latest"
            channel.send_text("next")
            client.post("/api/auth/logout", json={})
            with pytest.raises(WebSocketDisconnect) as gone:
                channel.receive_bytes()
            assert gone.value.code == 4401


@run_async_live
async def test_slow_jpeg_work_cannot_grow_a_frame_backlog(monkeypatch, hardware_config):
    device = Hardware(hardware_config)
    frames = asyncio.Queue()
    started, release = threading.Event(), threading.Event()
    encoded = []

    def slow(frame, angle):
        encoded.append(frame)
        if frame == 1:
            started.set()
            assert release.wait(1)
        return bytes([frame])

    class Track:
        async def recv(self):
            return await frames.get()

    monkeypatch.setattr(hardware, "jpeg", slow)
    worker = asyncio.create_task(device._video(Track()))
    try:
        async with asyncio.timeout(2):
            frames.put_nowait(1)
            while not started.is_set():
                await asyncio.sleep(0.005)
            for i in range(2, 31):
                frames.put_nowait(i)
            while not frames.empty():
                await asyncio.sleep(0.005)
            release.set()
            while device.frame != bytes([30]):
                await asyncio.sleep(0.005)
            assert encoded == [1, 30]
    finally:
        release.set()
        worker.cancel()
        await asyncio.gather(worker, return_exceptions=True)
