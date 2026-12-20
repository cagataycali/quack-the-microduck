import math
import wave

import pytest

from app.config import ROOT
from app.protocol import SOUNDS, TRACKS, ZERO, valid_state
from app.sim import Simulator, emotion
from tests.conftest import run_async


@pytest.mark.parametrize("name", TRACKS)
@run_async
async def test_track_interpolation_and_idle_recovery(name):
    duck = Simulator()
    frames = TRACKS[name]
    assert frames[0]["t"] == 0
    await duck.command("robot.do", {"skill": name})
    for a, b in zip(frames, frames[1:]):
        halfway = (a["t"] + b["t"]) / 2
        sample = emotion(name, halfway)
        assert 0 <= sample["mouth"] <= 1
        for channel, value in sample.items():
            assert value == pytest.approx((a.get(channel, 0) + b.get(channel, 0)) / 2)
        duck.tick(duck.began + halfway, 0.05)
        assert valid_state(duck.state)
        assert duck.state["policy"] == name
        assert duck.state["move"]["applied"] == [0, 0, 0]
        assert duck.state["targets"][9] == pytest.approx(math.radians(30) * sample["mouth"])
    duck.tick(duck.began + frames[-1]["t"] + 0.02, 0.02)
    assert duck.state["policy"] == ("sit" if name == "devastated" else "stand")
    assert not duck.playing
    with wave.open(str(ROOT / "app" / "emotions" / f"{name}.wav")) as sound:
        assert 0 < sound.getnframes() / sound.getframerate() <= frames[-1]["t"] + 0.1


@pytest.mark.parametrize("name", SOUNDS)
def test_each_voice_has_two_distinct_wavs(name):
    clips = set()
    for variant in range(2):
        with wave.open(str(ROOT / "app" / "sounds" / f"{name}-{variant}.wav")) as sound:
            assert (sound.getframerate(), sound.getsampwidth(), sound.getnchannels()) == (48000, 2, 1)
            clip = sound.readframes(sound.getnframes())
            assert any(clip)
            clips.add(clip)
    assert len(clips) == 2


@run_async
async def test_world_coordinates_boundaries_seating_and_lost_input():
    duck = Simulator()
    duck.pose = [0, 1.815, math.pi / 2]
    duck.drive({**ZERO, "vx": 0.2})
    duck.tick(duck.drive_at + 0.1, 0.1)
    assert duck.state["sim_pose"] == pytest.approx([0, 1.82, math.pi / 2])
    duck.drive({**ZERO, "vy": 0.1})
    duck.tick(duck.drive_at + 0.1, 0.1)
    position = duck.state["sim_pose"]
    assert position == pytest.approx([-0.01, 1.82, math.pi / 2])
    duck.tick(duck.drive_at + 0.36, 0.1)
    assert duck.state["move"]["requested"] == [0, 0, 0]
    await duck.command("robot.do", {"skill": "sit_toggle"})
    duck.drive({**ZERO, "vyaw": 0.1})
    duck.tick(duck.drive_at + 0.02, 0.02)
    assert duck.policies["sitting"] and duck.state["sim_pose"] == position
    await duck.command("robot.do", {"skill": "sit_toggle"})
    await duck.command("robot.stop", {})
    duck.tick(duck.drive_at + 0.02, 0.02)
    assert not duck.policies["sitting"] and duck.state["sim_pose"] == position
