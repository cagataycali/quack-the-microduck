"""The beak goes along with the duck's voice, and gives way to everything else that uses it."""

import asyncio
import math
import time

import numpy as np

from app.lips import SPEAKING, Lips
from app.voice import Voice
from tests.conftest import run_async
from tests.test_agents import agents_of
from tests.test_agents import speech as speech
from tests.test_control import arm, command
from tests.test_voice_bridge import call, connected, spoken, typed, until

RATE = 24000


def voice(*loudness, each=0.2):
    """A tone that is as loud as this, one part after the other."""
    at = np.arange(int(RATE * each)) / RATE
    tone = np.sin(2 * math.pi * 220 * at) * math.sqrt(2)
    return b"".join((tone * loud).astype("<i2").tobytes() for loud in loudness)


def told(robot, start=0):
    return [params["open"] for method, params in robot.sent[start:] if method == "robot.mouth"]


async def say(ctl, *loudness, after=0.0):
    """One reply. It arrives at once, and is heard for as long as it takes to say it."""
    lips = Lips(lambda: [ctl])
    task = asyncio.create_task(lips.run())
    sound = voice(*loudness)
    lips.begin()
    lips.hear(sound, RATE, time.monotonic())
    await asyncio.sleep(after or len(sound) / 2 / RATE + 0.3)
    return lips, task


@run_async
async def test_the_beak_opens_with_the_loud_parts_and_shuts_in_the_pauses(ctl, robot):
    await arm(ctl)
    robot.sent.clear()
    lips = Lips(lambda: [ctl])
    # In pieces of any length, as they come from the voice model.
    sound, began = voice(6000, 0, 6000, 1500, 6000, 0), time.monotonic()
    for at in range(0, len(sound), 7000):
        lips.hear(sound[at : at + 7000], RATE, began + at / 2 / RATE)
    task = asyncio.create_task(lips.run())
    seen = []
    for _ in range(6):
        await asyncio.sleep(0.19)
        seen.append(ctl.talking)
        await asyncio.sleep(0.01)
    loud, pause, again, quiet, last, end = seen
    assert min(loud, again, last) > 0.25 and max(loud, again, last) <= SPEAKING
    assert pause == end == 0 and quiet < again / 2
    assert len(told(robot)) < 24, "What stays the same is not told again"
    assert ctl.stance["open"] == 0 and not ctl.occupied(), "To everything else the duck is at rest"
    task.cancel()


@run_async
async def test_a_whisper_moves_the_beak_as_much_as_a_shout(ctl, robot):
    await arm(ctl)
    widest = []
    for loud in (500, 15000):
        start = len(robot.sent)
        _, task = await say(ctl, loud, loud, 0)
        widest.append(max(told(robot, start)))
        task.cancel()
    assert widest[0] == widest[1] > 0.25


@run_async
async def test_the_voice_leaves_a_beak_in_use_alone(ctl, robot):
    peer = await arm(ctl)
    # Somebody holds it open.
    await ctl.perform(peer, command(ctl, "mouth", level=1))
    start = len(robot.sent)
    _, task = await say(ctl, 6000, 0, 6000)
    task.cancel()
    assert told(robot, start) == [] and ctl.stance["open"] == 1
    # Just shut, perhaps on something.
    await ctl.perform(peer, command(ctl, "mouth", level=0))
    start = len(robot.sent)
    _, task = await say(ctl, 6000, 0, 6000)
    task.cancel()
    assert told(robot, start) == []
    await asyncio.sleep(1)
    # It holds something.
    ctl.grip.gap, ctl.grip.empty = 0.2, 0.03
    _, task = await say(ctl, 6000, 0, 6000)
    task.cancel()
    assert told(robot, start) == []
    ctl.grip.gap = None
    # An expression has a motion of its own for it.
    ctl.effect_until = time.monotonic() + 5
    _, task = await say(ctl, 6000, 0, 6000)
    task.cancel()
    assert told(robot, start) == []
    ctl.effect_until = 0
    _, task = await say(ctl, 6000, 0, 6000)
    task.cancel()
    assert max(told(robot, start)) > 0.25 and told(robot, start)[-1] == 0


@run_async
async def test_what_begins_while_it_speaks_takes_the_beak(ctl, robot):
    peer = await arm(ctl)
    _, task = await say(ctl, *[6000] * 10, after=0.3)
    assert ctl.talking > 0
    start = len(robot.sent)
    await ctl.perform(peer, command(ctl, "mouth", points=[[0, 0.5], [0.4, 0.5], [0.6, 0]]))
    await asyncio.sleep(0.3)
    assert told(robot, start) == [0.5], "The word to the beak counts, not the voice"
    await asyncio.sleep(2)
    task.cancel()
    _, task = await say(ctl, *[6000] * 10, after=0.3)
    assert ctl.talking > 0
    start = len(robot.sent)
    ctl.effect_until = time.monotonic() + 5
    await asyncio.sleep(0.3)
    task.cancel()
    assert told(robot, start) == [0], "A move does not begin with the beak left open for a word"


@run_async
async def test_stop_motion_off_and_an_interruption_shut_it(ctl, robot, store):
    await arm(ctl)
    lips, task = await say(ctl, *[6000] * 10, after=0.3)
    assert ctl.talking > 0
    lips.hush()
    await asyncio.sleep(0.15)
    assert ctl.talking == 0 and told(robot)[-1] == 0
    lips.hear(voice(*[6000] * 10), RATE, time.monotonic())
    await asyncio.sleep(0.3)
    assert ctl.talking > 0
    await ctl.stop("owner")
    assert ctl.talking == 0 and told(robot)[-1] == 0
    start = len(robot.sent)
    await asyncio.sleep(0.5)
    assert not any(told(robot, start)), "After a Stop it stays shut for the rest of what it says"
    task.cancel()
    for off in ("motion", "gestures"):
        await arm(ctl)
        ctl.off = off == "motion"
        store.put("agent_gestures", "off" if off == "gestures" else "on")
        start = len(robot.sent)
        _, task = await say(ctl, 6000, 6000)
        task.cancel()
        assert not any(told(robot, start)), off


@run_async
async def test_a_call_moves_the_beak_and_the_duck_makes_no_sound_for_it(ctl, robot, speech):
    """Whether the voice plays in the browser or on the duck, the beak only moves. The voice is there already."""
    agents = agents_of(ctl)
    owner = await arm(ctl)
    robot.sent.clear()
    async with call(Voice(agents.fleet, agents.brain, "Duck"), owner) as line:
        spoken(speech, "Quack!", audio=voice(6000, 0, 6000, 0))
        await until(lambda: ctl.talking > 0)
        await until(lambda: not ctl.talking and len(told(robot)) > 4)
        assert any(isinstance(packet, bytes) for packet in line.packets), "The browser plays it"
    assert {method for method, _ in robot.sent} == {"robot.mouth"}
    # The Thinker speaks through the duck's own speaker, without a call.
    link = connected(agents)
    ctl.beak_used = -10
    start = len(robot.sent)
    agents.thinker.speak("Hello!")
    await until(lambda: typed(speech))
    spoken(speech, "Hello!", key="r2", audio=voice(6000, 0, 6000, 0))
    await until(lambda: max(told(robot, start), default=0) > 0.25)
    assert link.ws.sound == voice(6000, 0, 6000, 0), "The voice itself is unchanged"
    await until(lambda: not ctl.talking)
