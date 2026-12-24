import asyncio
import base64
import json
import math
import time
from types import SimpleNamespace

import httpx
import pytest

from app import finder, protocol
from app.protocol import Refused
from app.sim import Simulator
from tests.conftest import run_async


class Service:
    """Stands in for the container with the model."""

    def __init__(self):
        self.asked, self.status, self.answer = [], 200, None

    def __call__(self, request):
        assert request.url.path == "/locate"
        self.asked.append(json.loads(request.content))
        if self.status == "away":
            raise httpx.ConnectError("no such file")
        found = [
            {"label": word, "box": [0.1, 0.2, 0.3, 0.4], "score": None} for word in self.asked[-1]["words"]
        ]
        return httpx.Response(
            self.status, json=self.answer or {"boxes": found, "took_ms": 900, "cut": False}
        )


class Camera:
    """A real duck's camera, as far as the finder looks at it."""

    def __init__(self):
        self.frame, self.frame_time, self.open = b"\xff\xd8one", time.monotonic(), True
        self.state = {"head": [0.0, 0.0, 0.0, 0.0], "odom": {"position": [0, 0, 0.15], "yaw": 0.0}}
        self.video, self.rotation = {}, 0

    def watched(self, view):
        return view == "camera" and self.open

    def snapshot(self):
        return self.frame

    def film(self, picture):
        self.frame, self.frame_time = picture, time.monotonic()


@pytest.fixture
def service():
    return Service()


@pytest.fixture
def control():
    return SimpleNamespace(cfg=SimpleNamespace(slug="duck"), sim=False, device=Camera())


@pytest.fixture
def find(store, service, control):
    fleet = SimpleNamespace(store=store, controls=[control])
    return finder.Finder(fleet, httpx.MockTransport(service))


@run_async
async def test_it_finds_what_somebody_typed_in_the_newest_picture(find, control, service, store):
    await find.look(control)
    assert service.asked.pop()["words"] == finder.THINGS and len(finder.THINGS) > 60, (
        "Nothing typed is everything"
    )
    assert find.packet(control)["words"] == [] and find.packet(control)["boxes"][0]["label"] == "person"
    find.look_for("duck", [" sock ", "White  basket", "SOCK", "<box>"])
    assert find.packet(control)["words"] == ["sock", "White basket", "box"]
    assert find.packet(control)["state"] == "looking" and find.due(control)
    control.device.film(b"\xff\xd8two")
    await find.look(control)
    assert [base64.b64decode(ask["image"]) for ask in service.asked] == [b"\xff\xd8two"]
    said = find.packet(control)
    assert said["state"] == "ok" and not said["moved"]
    assert said["boxes"][0] == {"label": "sock", "box": [0.1, 0.2, 0.3, 0.4]}, (
        "It has no score, so none is told"
    )
    assert not find.due(control), "It looks at each picture once"
    assert finder.Finder(find.fleet, httpx.MockTransport(service)).packet(control)["words"] == said["words"]
    find.look_for("duck", [])
    assert find.packet(control)["boxes"] == [] and find.due(control)


@run_async
async def test_it_asks_only_while_somebody_looks_at_a_real_duck(find, control):
    find.look_for("duck", ["sock"])
    control.device.open = False
    assert not find.due(control)
    control.device.open, control.sim = True, True
    assert not find.due(control)
    control.sim, control.device.frame = False, None
    assert not find.due(control)


def facing(yaw):
    """The camera's pose on the body, when it looks ahead and the head turns to the left by `yaw`."""
    ahead, (c, s) = [0.5, -0.5, 0.5, -0.5], (math.cos(yaw / 2), math.sin(yaw / 2))
    w, i, j, k = ahead
    return {"camera": {"quat": [c * w - s * k, c * i - s * j, c * j + s * i, c * k + s * w]}}


@run_async
async def test_boxes_stay_on_their_things_while_the_duck_looks_around(find, control):
    find.look_for("duck", ["sock"])
    duck = control.device
    start = {**duck.state, "frames": facing(0)}
    duck.state = start
    await find.look(control)
    duck.state = {**start, "head": [0.0, 0.0, 0.1, 0.0], "frames": facing(0.1)}
    said = find.packet(control)
    x0, y0, x1, y1 = said["boxes"][0]["box"]
    assert not said["moved"] and x1 - x0 == pytest.approx(0.2) and y0 == pytest.approx(0.2, abs=0.02)
    assert 0.15 < x0 < 0.25, "It looks further left, so the thing is further right in the picture"
    duck.state = {**start, "odom": {"position": [0, 0, 0.15], "yaw": 0.1}}
    assert find.packet(control)["boxes"][0]["box"][0] == pytest.approx(x0, abs=0.01), (
        "The body turned instead"
    )
    duck.state = {**start, "frames": facing(-1.0)}
    assert find.packet(control)["boxes"] == [], "It is outside the picture now"
    duck.state = {**start, "odom": {"position": [0.2, 0, 0.15], "yaw": 0.0}}
    assert find.packet(control)["moved"], "It walked"


@run_async
async def test_boxes_leave_when_nobody_knows_where_they_are_now(find, control, monkeypatch):
    find.look_for("duck", ["sock"])
    await find.look(control)
    control.device.state = {**control.device.state, "head": [0.05, 0.0, 0.0, 0.0]}
    assert not find.packet(control)["moved"], "It breathes and glances a little all the time"
    control.device.state = {**control.device.state, "head": [0.3, 0.0, 0.0, 0.0]}
    assert find.packet(control)["moved"]
    now = time.monotonic()
    monkeypatch.setattr(finder.time, "monotonic", lambda: now + finder.OLD + 1)
    assert find.packet(control)["boxes"] == [] and find.packet(control)["state"] == "looking"


@run_async
async def test_a_finder_that_is_away_says_so_and_comes_back(find, control, service):
    find.look_for("duck", ["sock"])
    service.status = "away"
    await find.look(control)
    assert find.packet(control)["state"] == "unavailable" and not find.due(control), "It rests first"
    service.status = 503
    await find.look(control)
    assert find.packet(control)["state"] == "looking", "It is there again, and loads"
    service.status = 200
    await find.look(control)
    assert find.packet(control)["state"] == "ok"
    for broken in ({"nothing": 1}, {"boxes": [{"label": "sock"}]}, {"boxes": 3}):
        service.answer = broken
        await find.look(control)
        assert find.packet(control)["state"] == "unavailable", broken
    corners = [[0.5, 0.5, 0.2, 0.2], [0.1, 0.1, "a", 0.2], [0.8, 0.8, 1.7, 0.9]]
    service.answer = {
        "boxes": [{"label": "sock", "box": c} for c in corners] + [{"label": "cat", "box": corners[2]}]
    }
    await find.look(control)
    assert find.packet(control)["boxes"] == [{"label": "sock", "box": [0.8, 0.8, 1.0, 0.9]}]


@run_async
async def test_an_answer_about_other_words_goes_nowhere(find, control):
    find.look_for("duck", ["sock"])
    going = asyncio.create_task(find.look(control))
    await asyncio.sleep(0)
    find.look_for("duck", ["basket"])
    await going
    assert find.packet(control)["state"] == "looking" and find.packet(control)["boxes"] == []


def test_too_much_is_refused(find):
    with pytest.raises(Refused, match="at most 6"):
        find.look_for("duck", list("abcdefg"))
    with pytest.raises(Refused, match="at most 60"):
        find.look_for("duck", ["x" * 61])


def test_a_short_silence_stops_driving_but_keeps_the_link(monkeypatch):
    duck, now = Simulator(), time.monotonic()
    monkeypatch.setattr(protocol.time, "monotonic", lambda: now)
    for silence, online, given_up in ((0.5, True, False), (2.5, False, False), (6, False, True)):
        duck.last_state = now - silence
        assert (duck.online(), duck.silent()) == (online, given_up), silence
    # Over the internet, coming back takes longer than waiting.
    duck.away = True
    for silence, given_up in ((9, False), (16, True)):
        duck.last_state = now - silence
        assert (duck.online(), duck.silent()) == (False, given_up), silence
