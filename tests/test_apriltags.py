import asyncio
import json
import threading
import time

import cv2
import numpy as np
import pytest

from app import apriltags, hardware
from app.apriltags import FACE, PATIENCE, detect, poses, project
from app.hardware import Hardware
from tests.conftest import run_async_live
from tests.tag_chart import CAMERA, chart
from tests.test_server import browser, sign_in
from tests.test_video import video


def test_floor_projection_and_camera_coordinates():
    r = detect(chart(), CAMERA)
    assert r["size"] == [480, 360]
    assert [tag["id"] for tag in r["tags"]] == [194, 195, 196, 197, 198]
    assert r["lens_corrected"] and r["issue"] is None
    bar = r["lane"]
    assert bar["camera_matrix"] == [[480, 0, 240], [0, 480, 180], [0, 0, 1]]
    assert bar["distortion"] == [0] * 5
    # The chart is drawn between whole pixels, so its middle is half a pixel before (240, 232).
    assert bar["center_px"] == pytest.approx([239.5, 231.5], abs=0.2)
    assert bar["bar_camera_mm"] == pytest.approx([0, 32.5, 300], abs=1)
    assert bar["fit_mm"] < 1 and bar["held_out_mm"] < 1
    xy = project(np.array([bar["center_px"]]), np.array(bar["image_to_lane"]))
    assert xy[0] == pytest.approx([65, 0], abs=0.01)
    assert detect(chart(sign=None), CAMERA)["lane"] == bar
    json.dumps(r, allow_nan=False)


@pytest.mark.parametrize(
    "camera", [{}, {**CAMERA, "rotate": 90}, {**CAMERA, "width": 480}, {**CAMERA, "intrinsics": None}]
)
def test_missing_or_incompatible_intrinsics_show_pixels_only(camera):
    r = detect(chart(), camera)
    assert r["lane"] and not r["lens_corrected"]
    assert r["lane"]["bar_camera_mm"] is None


@pytest.mark.parametrize(
    ("changes", "issue"),
    [
        ({"near_left": None}, "incomplete"),
        ({"sign": 194}, "duplicate"),
        ({"shift": 22}, "layout"),
        ({"near_left": 120}, "incomplete"),
    ],
)
def test_reject_bad_floor_without_hiding_other_tags(changes, issue):
    r = detect(chart(**changes), CAMERA)
    assert r["lane"] is None and r["issue"] == issue and len(r["tags"]) >= 4


def test_arrows_follow_the_tag_and_need_a_calibrated_lens():
    sign = next(tag for tag in detect(chart(), CAMERA)["tags"] if tag["id"] == 198)
    x, y, z = np.subtract(sign["axes_px"], sign["center_px"])
    assert x == pytest.approx([64, 0], abs=1.5) and y == pytest.approx([0, -64], abs=1.5)
    # The sign faces the camera from the left of the picture, so Z comes out of it and to the left.
    assert z[0] < -20 and abs(z[1]) < 12
    assert all(tag["axes_px"] is None for tag in detect(chart(), {})["tags"])


def test_a_tag_without_arrows_is_still_a_tag(monkeypatch):
    def fails(*_):
        raise cv2.error("No pose")

    monkeypatch.setattr(apriltags, "poses", fails)
    found = detect(chart(), CAMERA)
    assert found["lane"] and [tag["axes_px"] for tag in found["tags"]] == [None] * 5


def small(blur=0.0, side=22, at=(300, 200)):
    family = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_APRILTAG_36h11)
    image = np.full((540, 960), 200, np.uint8)
    tag = np.full((100, 100), 245, np.uint8)
    tag[10:90, 10:90] = cv2.aruco.generateImageMarker(family, 195, 80)
    size = side * 100 // 80
    image[at[1] : at[1] + size, at[0] : at[0] + size] = cv2.resize(
        tag, (size, size), interpolation=cv2.INTER_AREA
    )
    if blur:
        image = cv2.GaussianBlur(image, (0, 0), blur)
    return cv2.imencode(".jpg", image)[1].tobytes()


def test_a_tag_that_was_just_there_is_looked_for_more_closely():
    weak = small(1.3, at=(306, 203))
    assert detect(weak, CAMERA)["tags"] == []
    seen = {}
    assert [tag["id"] for tag in detect(small(), CAMERA, seen)["tags"]] == [195]
    assert [tag["id"] for tag in detect(weak, CAMERA, seen)["tags"]] == [195]
    gone = cv2.imencode(".jpg", np.full((540, 960), 200, np.uint8))[1].tobytes()
    for _ in range(PATIENCE):
        assert seen and detect(gone, CAMERA, seen)["tags"] == []
    assert not seen, "It is not looked for for ever"


def test_the_arrows_of_a_small_tag_do_not_tip_over():
    """From far away both tilts of a tag fit almost equally well. Noise must not swing the arrows about."""
    lens = np.array([[960, 0, 480], [0, 960, 270], [0, 0, 1]], float)
    tilt = cv2.Rodrigues(np.array([np.pi - 0.5, 0, 0]))[0]
    square, _ = cv2.projectPoints(FACE, tilt, np.array([4.0, 3, 80]), lens, None)
    noise, past, ways = np.random.default_rng(1), None, []
    for _ in range(200):
        quad = square.reshape(4, 2) + noise.normal(0, 0.25, (4, 2))
        past = poses(quad, (lens, np.zeros(5)), past)
        ways.append(past[0][0][:, 2])
    turns = [float(a @ b) for a, b in zip(ways[20:], ways[21:])]
    assert sum(turn < 0.6 for turn in turns) <= 1


def test_a_late_reading_does_not_send_the_picture_without_its_tags(config):
    """The camera's pictures come unevenly. One that is still being read is worth the short wait."""
    with browser(config) as client:
        sign_in(client, config)
        device = client.app.state.fleet.first.device
        with video(client, config) as channel:
            device.frame, device.frame_time = b"old", time.monotonic()
            channel.send_text("next")
            assert channel.receive_bytes() == b"old"

            def camera():
                time.sleep(0.2)
                device.frame, device.frame_time = b"new", time.monotonic()
                time.sleep(0.05)
                device.tagged = (device.frame_time, b"new", {"tags": []})

            shot = threading.Thread(target=camera)
            shot.start()
            channel.send_text("tags")
            assert channel.receive_json()["apriltags"] == {"tags": []}
            assert channel.receive_bytes() == b"new"
            shot.join()


def test_tag_video_metadata_for_exact_frame_only(config):
    with browser(config) as client:
        sign_in(client, config)
        device = client.app.state.fleet.first.device
        image = chart()
        reading = detect(image, CAMERA)
        with video(client, config) as channel:
            now = time.monotonic()
            device.tagged = (now - 0.05, image, reading)
            device.frame, device.frame_time = b"newer", now
            channel.send_text("tags")
            metadata = channel.receive_json()
            assert device.watched("apriltags")
            assert metadata["apriltags"] == reading
            assert metadata["frame_time"] == now - 0.05 and not metadata["unavailable"]
            assert 50 <= metadata["frame_age_ms"] < 250
            assert channel.receive_bytes() == image
            channel.send_text("next")
            assert channel.receive_bytes() == b"newer"
            device.frame, device.frame_time = b"newest", time.monotonic()
            channel.send_text("tags")
            assert channel.receive_json()["apriltags"] is None
            assert channel.receive_bytes() == b"newest"
            device.tag_error = True
            device.frame, device.frame_time = b"fallback", time.monotonic()
            channel.send_text("tags")
            metadata = channel.receive_json()
            assert metadata["unavailable"] and metadata["apriltags"] is None
            assert channel.receive_bytes() == b"fallback"
        assert device.observation(now + 0.3)[2] is None
        device.forget_link()
        assert device.tagged is None


@run_async_live
async def test_detector_cannot_block_video_or_queue_old_frames(monkeypatch, hardware_config):
    device = Hardware(hardware_config)
    frames = asyncio.Queue()
    started, release = threading.Event(), threading.Event()
    analyzed = []

    class Track:
        async def recv(self):
            return await frames.get()

    def slow(image, camera, seen):
        analyzed.append(image)
        started.set()
        assert release.wait(2)
        return {"value": image[0]}

    monkeypatch.setattr(hardware, "jpeg", lambda frame, rotation: frame)
    monkeypatch.setattr(hardware, "read_tags", slow)
    worker = asyncio.create_task(device._video(Track()))
    try:
        async with asyncio.timeout(2):
            for index in range(4):
                if index == 1:
                    device.watch("apriltags")
                frames.put_nowait(bytes([index]))
                while device.frame != bytes([index]):
                    await asyncio.sleep(0.005)
                if index == 1:
                    while not started.is_set():
                        await asyncio.sleep(0.005)
            assert analyzed == [bytes([1])]
            release.set()
            while not device.tagged or device.tagged[1] != bytes([3]):
                await asyncio.sleep(0.005)
            assert analyzed == [bytes([1]), bytes([3])]
            assert device.tagged == (device.frame_time, device.frame, {"value": 3})
    finally:
        release.set()
        worker.cancel()
        await asyncio.gather(worker, return_exceptions=True)
