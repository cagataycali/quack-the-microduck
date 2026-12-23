import asyncio
import functools
import secrets
import time
from dataclasses import replace

import pytest

from app.agent import Brain
from app.config import Config
from app.control import Controller
from app.firmware import Firmware
from app.fleet import Fleet
from app.library import Library
from app.moves import Moves
from app.protocol import Refused
from app.sim import Simulator
from app.store import Store
from tests.clock import Clock, Loop
from tests.hub import FakeHub
from tests.offline import stay_here

stay_here()


def run_async(test):
    """Run an async test on the clock in clock.py. A slow computer then changes nothing for it."""

    @functools.wraps(test)
    def wrapper(*args, **kwargs):
        with asyncio.Runner(loop_factory=lambda: Loop(wrapper.clock)) as runner:
            return runner.run(test(*args, **kwargs))

    wrapper.clock = None
    return wrapper


def run_async_live(test):
    """Run an async test in real time, because it talks to a process, a socket or a thread that does not know our clock."""

    @functools.wraps(test)
    def wrapper(*args, **kwargs):
        return asyncio.run(test(*args, **kwargs))

    return wrapper


@pytest.fixture(autouse=True)
def clock(request, monkeypatch):
    """The clock of an async test. It starts before every other fixture, so that none of them ages meanwhile."""
    if not hasattr(request.function, "clock"):
        return None
    request.function.clock = Clock()
    request.function.clock.install(monkeypatch)
    return request.function.clock


@pytest.fixture
def config(tmp_path):
    return Config(
        "duck", "Duck", "https://duck.example.com", tmp_path / "duck", owner=secrets.token_urlsafe(40)
    )


@pytest.fixture
def hardware_config(config):
    return replace(
        config,
        mode="robot",
        host="duck.local",
        robot_id="duck-ab12",
        setup="md1:duck-ab12:" + secrets.token_hex(32),
        allow_motion=True,
    )


class Telling:
    """When the pretend robot last spoke: just now, or as long ago as the test says. It has no loop of its own that would
    tell the time, so on a slow computer it would fall silent while a test still prepares."""

    def __set_name__(self, owner, name):
        self.age = "_age_of_" + name

    def __get__(self, robot, owner=None):
        return time.monotonic() - getattr(robot, self.age, 0.0)

    def __set__(self, robot, when):
        setattr(robot, self.age, max(0.0, time.monotonic() - when))


class RecordingDuck(Simulator):
    last_state = Telling()
    last_health = Telling()

    def __init__(self):
        super().__init__()
        self.wanted = asyncio.Event()
        self.sent = []
        self.refuse = False
        self.pending = None
        self.answers = {}

    def drive(self, params):
        self.sent.append(("robot.move", params.copy()))
        if self.refuse:
            raise Refused("No control channel")

    async def command(self, method, params):
        self.sent.append((method, params.copy()))
        if self.pending is not None:
            await self.pending.wait()
        if self.refuse:
            raise Refused("No control channel")
        return {"accepted": True}

    def tell(self, method, params):
        self.sent.append((method, params.copy()))
        if self.refuse:
            raise Refused("No control channel")

    async def ask(self, method, params, timeout=5, shape=dict):
        await self.command(method, params)
        answer = self.answers.get(method, {"accepted": True})
        if isinstance(answer, Exception):
            raise answer
        return answer


@pytest.fixture
def robot():
    return RecordingDuck()


@pytest.fixture
def store(config):
    db = Store(config.folder)
    try:
        yield db
    finally:
        db.close()


@pytest.fixture
def ctl(hardware_config, robot, store):
    return Controller(hardware_config, robot, store)


@pytest.fixture(autouse=True)
def hub(monkeypatch):
    fake = FakeHub()
    start = Library.__init__
    monkeypatch.setattr(Library, "__init__", lambda self, folder, transport=None: start(self, folder, fake))
    return fake


def brain_of(control):
    fleet = Fleet(control.cfg, control.store, lambda cfg: control.device)
    fleet.ducks[control.cfg.slug].control = control
    control.attended = fleet.attended
    library = Library(control.cfg.folder)
    return Brain(fleet, Moves(library, control.store), Firmware(fleet, library))
