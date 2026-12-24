import asyncio
import time
from collections import deque

from . import astra, marks, providers
from .control import seats
from .live_thinker import convert, express
from .protocol import TRACKS, Refused

__all__ = ["convert", "observe", "react"]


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
            await c.stop("Thinker")
            thinker.learn(result)
            thinker.plan = ""
            return
        thinker.voice(result)
        thinker.put_chips(result)
        parts = hands.turn.parts if acted else []
        if acted:
            epoch = hands.epoch
        if (
            epoch == c.epoch
            and result.expression in available(thinker)
            and result.expression in expressions
            and c.device.snapshot()
        ):
            await express(c, c.house, epoch, choice, result, seen, before=parts)
        elif result.message.strip():
            thinker.store.add(
                "thinker",
                "thought",
                result.message,
                "thinker",
                name,
                parts=[*parts, {"type": "text", "text": result.message}],
            )
        if hands:
            thinker.plan = result.plan
        thinker.last = result.message.strip() or result.plan or thinker.last
        thinker.last_at = time.time()
    finally:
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
    frames = deque(maxlen=astra.SAMPLES)
    audio = bytearray()
    next_turn = 0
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
                image = c.device.snapshot()
                if not image:
                    raise Refused("Lost the duck camera. Waiting for fresh pictures.")
                now = time.monotonic()
                if frames and now - frames[-1][0] > 1:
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
                if not astra.SECONDS - 1 <= now - frames[0][0] <= astra.SECONDS + 1:
                    continue
                if all(frame is image for _, frame, _ in frames):
                    raise Refused("The duck camera stopped updating.")
                clip = astra.Clip(
                    [frame for _, frame, _ in frames], b"".join(chunk for _, _, chunk in frames)
                )
                next_turn = now + astra.SECONDS
                thinker.next = time.time() + astra.SECONDS
                hands = None if busy else thinker.hands(choice)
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
