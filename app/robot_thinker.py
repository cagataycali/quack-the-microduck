import asyncio
import time
from collections import deque

from . import astra, marks, providers
from .control import seats
from .live_thinker import convert, express, reasoning
from .protocol import TRACKS, Refused

__all__ = ["convert", "observe", "react"]

# The most that one turn takes in, in seconds. A turn takes longer than the shortest clip, and what people say meanwhile
# is in the next one.
LONGEST = 20
# How long the camera may stand still before the Thinker waits for it. A duck's Wi-Fi pauses for a few seconds now and
# then, and it can listen on.
PATIENCE = 10


def available(thinker):
    c = thinker.control
    if (
        c.off
        or not thinker.allowed("gestures")
        or not thinker.store.allows("agent_gestures")
        or c.driver
        or c.games
        or c.show
        or c.line
        or c.stopping
        or c.busy
        or c.blocked()
        or time.monotonic() < c.effect_until
    ):
        return []
    return [name for name in c.device.expressions() if name in TRACKS and not seats(name)]


async def react(thinker, choice, clip, sampled, link, hands=None, doing=""):
    """One turn: watch the clip, do what it calls for with the tools in `hands`, and say or show something.

    A turn that runs beside one still busy with its tools gets no hands. `doing` says what the busy one does."""
    c = thinker.control
    epoch, name = c.epoch, c.cfg.name
    expressions = [] if doing else available(thinker)
    if hands:
        # The film shows tags too small to read. The names come from its last picture.
        seen = await marks.glance(c, clip.frames[-1])
        hands.moment += f"\nIn the last picture: {seen}" if seen else ""
    if hands or not expressions:
        expressions = [*expressions, "observe"]
    moment = thinker.begin(hands.turn if hands else None, clip.frames[-1])
    plan = why = ""
    row = 0
    try:
        try:
            result, seen = await astra.react(
                choice,
                clip,
                expressions,
                thinker.store.shared(),
                name,
                aloud=thinker.outlet(),
                hands=hands,
                doing=doing,
                notes=thinker.known(),
                offered=thinker.offered(),
            )
        except Refused:
            raise
        except Exception as exc:
            raise Refused(providers.explain("OpenAI", exc)) from None
        # A fact stays true when the moment for an answer has passed.
        if result.expression != "stop" and thinker.allowed("senses") and name == c.cfg.name:
            thinker.learn(result)
            thinker.hear(result.heard, hands.told if hands else None)
        acted = hands is not None and hands.used
        # What it did stays worth telling, even when the bridge or the model changed in the meantime.
        if not acted and (
            thinker.bridge() is not link
            or providers.saved(thinker.fleet.cfg, thinker.store) != choice
            or time.monotonic() - sampled > 30
        ):
            return
        if not thinker.allowed("senses") or name != c.cfg.name:
            return
        if result.expression == "stop":
            moment.did("stop", "Everything ends at once")
            thinker.halted(result.heard)
            await c.stop("Thinker")
            thinker.learn(result)
            thinker.hear(result.heard, hands.told if hands else None)
            return
        if spoken := thinker.voice(result):
            moment.did("voice_say", spoken)
        thinker.put_chips(result)
        if hands:
            plan, why = result.plan, result._why
        else:
            moment.turn.reason(result._why if spoken or result.message.strip() else "")
        # Whoever reads the log later sees how it came to that, also without a summary from the model.
        parts = [*([] if result._why else reasoning(result.plan)), *moment.turn.parts]
        if acted:
            epoch = hands.epoch
        if (
            epoch == c.epoch
            and result.expression in available(thinker)
            and result.expression in expressions
            and c.device.snapshot()
        ):
            face, row = await express(c, c.house, epoch, choice, result, seen, before=parts)
            moment.turn.parts.append(face)
        elif result.message.strip():
            row = thinker.store.add(
                "thinker",
                "thought",
                result.message,
                "thinker",
                name,
                parts=[*parts, {"type": "text", "text": result.message}],
            )
        if result.message.strip():
            moment.turn.parts.append({"type": "text", "text": result.message.strip()})
        if hands:
            thinker.think(result.plan)
        thinker.last = result.message.strip() or result.plan or thinker.last
        thinker.last_at = time.time()
    finally:
        thinker.end(moment, plan, why, row)
        if hands:
            hands.close()


async def observe(thinker, ready):
    choice = providers.saved(thinker.fleet.cfg, thinker.store)
    if not astra.supported(choice):
        raise Refused("Select GPT-6.3 Astra for device audio and video.")
    c = thinker.control
    link = thinker.bridge()
    c.request_link()
    await thinker.telegram.wake(camera=True, control=c)
    if not c.device.snapshot():
        raise Refused("Waiting for this duck’s camera.")
    # Everything since the last clip, so that no word falls between two turns.
    frames = deque(maxlen=astra.FPS * LONGEST)
    audio = bytearray()
    next_turn = 0
    # The newest picture, and when the camera last had a fresh one.
    last, seen = None, time.monotonic()
    rate = 0
    # The turns under way with their tools: one that thinks, and beside it one that is busy with its tools.
    jobs = {}
    async with link.listen_for_thinker() as stream:
        thinker.listening = True
        try:
            ready()
            while True:
                source, sound = await stream.get()
                if source != rate:
                    rate = source
                    frames.clear()
                    audio.clear()
                audio.extend(convert(rate, sound))
                if len(audio) < astra.PCM_BYTES:
                    continue
                if thinker.bridge() is not link or not thinker.allowed("senses"):
                    return
                c.request_link()
                now = time.monotonic()
                if image := c.device.snapshot():
                    last, seen = image, now
                elif not (image := last) or now - seen > PATIENCE:
                    raise Refused("Lost the duck camera. Waiting for fresh pictures.")
                if frames and now - frames[-1][0] > PATIENCE:
                    frames.clear()
                frames.append((now, image, bytes(audio[: astra.PCM_BYTES])))
                del audio[: astra.PCM_BYTES]
                done = [job for job in jobs if job.done()]
                for job in done:
                    del jobs[job]
                busy = next((hands for hands in jobs.values() if hands and hands.used), None)
                for job in done:
                    try:
                        job.result()
                    except Refused as exc:
                        if not busy:
                            raise
                        # The duck is in the middle of something. Keep watching over it.
                        thinker.store.add("system", "warning", str(exc), "thinker", c.cfg.name)
                thinker.thinking = bool(jobs)
                if len(frames) < astra.SAMPLES or now < next_turn or len(jobs) > bool(busy):
                    continue
                still = seen == now and now - frames[0][0] >= astra.SECONDS - 1
                if still and all(frame is image for _, frame, _ in frames):
                    raise Refused("The duck camera stopped updating.")
                clip = astra.Clip(
                    [frame for _, frame, _ in frames],
                    b"".join(chunk for _, _, chunk in frames),
                    len(frames) / astra.FPS,
                )
                frames.clear()
                next_turn = now + astra.SECONDS
                thinker.next = time.time() + astra.SECONDS
                hands = None if busy else thinker.hands(choice)
                if hands and now - seen > 1:
                    hands.moment += (
                        f"\nYour camera has had no new picture for {now - seen:.0f} s. You hear what goes on, but the last "
                        "pictures of this clip are old: do not walk by them."
                    )
                doing = (busy.doing or "finishing what you began") if busy else ""
                jobs[asyncio.create_task(react(thinker, choice, clip, now, link, hands, doing))] = hands
                thinker.thinking = True
        except Refused:
            # Lost pictures or sound must not cut off what the duck is in the middle of doing.
            acting = [job for job, hands in jobs.items() if hands and hands.used]
            await asyncio.gather(*acting, return_exceptions=True)
            raise
        finally:
            thinker.listening = False
            for job in jobs:
                job.cancel()
            await asyncio.gather(*jobs, return_exceptions=True)
            thinker.thinking = False
