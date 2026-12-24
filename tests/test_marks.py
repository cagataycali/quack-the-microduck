"""What agents are told about a picture, and what is drawn on it for them."""

import asyncio
import io
import time

import pytest
from PIL import Image

from app import marks
from app.agent import build_agent
from app.apriltags import FLOOR
from app.control import Controller
from app.tags import TAGS
from tests.conftest import brain_of, run_async
from tests.tag_chart import CAMERA, chart
from tests.test_agents import scripted  # noqa: F401

CAT = ("cat", 0.82, 0.4, 0.4, 0.6, 0.7)


def test_the_picture_comes_with_its_tags_and_things_in_words():
    picture = chart()
    view = marks.view("Duck, frame 1 of 1", picture, CAMERA, lambda _: [CAT])
    assert view.names == (
        *("Lane near left", "Lane near right", "Lane far left", "Lane far right"),
        *("Sock basket", "cat"),
    )
    assert "198 “Sock basket”, the sign on the basket for socks, on the left, about 0.4" in view.words
    assert "195 “Lane near right”" in view.words and "about 0.3" in view.words
    assert "cat (82%) in the middle" in view.words and "can be wrong, so trust a tag" in view.words
    assert view.picture != picture
    assert Image.open(io.BytesIO(view.picture)).size == (480, 360)


def test_nothing_found_is_not_the_same_as_nobody_looked():
    plain = io.BytesIO()
    Image.new("RGB", (320, 240), "white").save(plain, "JPEG")
    looked = marks.view("", plain.getvalue(), CAMERA, lambda _: [])
    assert looked.words == "No AprilTags. The detector recognised nothing."
    assert looked.picture == plain.getvalue() and looked.names == ()
    assert marks.view("", plain.getvalue(), CAMERA).words == "No AprilTags."
    assert marks.view("", b"\xff\xd8no picture", CAMERA) == ("", b"\xff\xd8no picture", "", ())


def test_a_detector_that_fails_leaves_the_tags():
    def fails(_):
        raise RuntimeError("No model")

    view = marks.view("", chart(), CAMERA, fails)
    assert "Sock basket" in view.names and "recognised" not in view.words


def test_a_tag_that_is_not_in_the_set_keeps_its_number():
    view = marks.view("", chart(sign=300), CAMERA)
    assert "tag 300" in view.names and "300, not one we know, on the left" in view.words
    assert "300, not one we know, on the left, about" not in view.words, "Its size is not known"


def test_the_names_fit_the_printed_lane():
    assert {TAGS[number].size_m for number in FLOOR} == {0.04}
    for number, (ahead, left) in FLOOR.items():
        assert ("near" if ahead < 100 else "far") in TAGS[number].name
        assert ("left" if left > 0 else "right") in TAGS[number].name
    assert len({tag.name for tag in TAGS.values()}) == len(TAGS)


@pytest.fixture
def seeing(hardware_config, robot, store):
    robot.frame, robot.frame_time, robot.video = chart(), time.monotonic(), CAMERA
    robot.sights = {
        "duck": (time.monotonic(), [{"label": "duck", "box": [0.7, 0.4, 0.9, 0.9], "score": 0.9}]),
        "yolox": (time.monotonic(), [{"label": "old", "box": [0.1, 0.4, 0.2, 0.9], "score": 0.9}]),
    }
    store.put("agent_camera", "on")
    return Controller(hardware_config, robot, store)


@run_async
async def test_an_agent_that_looks_learns_the_names(seeing, robot, store, scripted):  # noqa: F811
    brain, events = brain_of(seeing), asyncio.Queue()
    built = await build_agent(brain.fleet, brain.moves, brain.firmware, None, events, [])
    camera = next(t for t in built.kwargs["tools"] if t.tool_name == "duck_camera")
    seen = await camera()
    told = "\n".join(part["text"] for part in seen["content"] if "text" in part)
    assert "198 “Sock basket”" in told and "duck (90%) on the right" in told and marks.LEGEND in told
    assert "old" not in told, "Boxes of the live view belong to another picture"
    (picture,) = [part["image"]["source"]["bytes"] for part in seen["content"] if "image" in part]
    assert picture != robot.frame and picture.startswith(b"\xff\xd8")
    step = events.get_nowait()["text"]
    assert step.startswith("1 picture · Lane near left") and step.endswith("Sock basket, duck")
    assert any("Sock basket" in row["text"] for row in store.recent()), (
        "The other agents read it in the log"
    )


@run_async
async def test_a_glance_uses_what_the_live_view_has(seeing, robot):
    said = await marks.glance(seeing, robot.frame)
    assert "Sock basket" in said and "duck (90%)" in said and "old (90%)" in said
