import asyncio
import time

from strands import tool

from . import providers
from .agent import can_look
from .protocol import Refused


class Thinker:
    def __init__(self, fleet, brain, telegram, control, devices):
        self.control, self.devices = control, devices
        self.prefix = "thinker:" + control.cfg.slug
        self.listening = False
        self.fleet, self.brain, self.telegram = fleet, brain, telegram
        self.store = fleet.store
        self.now = asyncio.Event()
        self.next = 0.0
        self.last = ""
        self.last_at = 0.0
        self.thinking = False
        self.live = ""
        self.live_peer = None
        self.analyzing = 0

    @property
    def minutes(self):
        if saved := self.store.get(self.prefix + ".interval"):
            return int(saved)
        if self.store.get(self.prefix + ".on") == "on":
            return int(self.store.get(self.prefix + ".minutes", "15"))
        return 0

    @property
    def period(self):
        return self.minutes * 60 or 4

    def allowed(self, name):
        return self.store.get(self.prefix + "." + name, "off") == "on"

    async def run(self, ready):
        providers.usable(providers.saved(self.fleet.cfg, self.store))
        if not providers.saved(self.fleet.cfg, self.store).cloud:
            raise Refused("Choose a model provider in Settings first.")
        if self.allowed("senses"):
            from .robot_thinker import observe

            await observe(self, ready)
            return
        ready()

        self.next = max(time.time() + min(20, self.period), self.last_at + self.period)
        while True:
            self.now.clear()
            try:
                await asyncio.wait_for(self.now.wait(), max(0, self.next - time.time()))
            except TimeoutError:
                pass
            self.next = time.time() + self.period
            if self.live:
                continue
            self.thinking = True
            try:
                await self.cycle()
                ready()
            except Refused as exc:
                if not self.minutes:
                    self.next = time.time() + max(30, getattr(exc, "wait", 0))
                ready(str(exc))
            finally:
                self.thinking, self.last_at = False, time.time()
                self.next = max(self.next, self.last_at)

    def bridge(self):
        slug = self.control.cfg.slug
        link = self.devices.links.get(slug)
        if self.control.sim or not link or not self.devices.valid(slug, link):
            raise Refused("Connect this duck’s audio bridge in Voice.")
        if self.store.get("agent_camera") != "on":
            raise Refused("Allow agent camera access in Settings.")
        return link

    def frames(self):
        return self.control.frames()[-1:]

    def message_tool(self):
        @tool
        async def duck_message(text: str) -> dict:
            """Send your owner a Telegram message, when it is worth interrupting them for."""
            try:
                frames = self.frames() if self.allowed("photos") else []
                label = self.control.cfg.name + " · " if len(self.fleet.controls) > 1 else ""
                name = await self.telegram.tell(label + text.strip(), frames[0] if frames else None)
            except Refused as exc:
                return {"status": "error", "content": [{"text": str(exc)}]}
            self.store.add("thinker", "tool", f"message · Sent to {name}", "thinker", self.control.cfg.name)
            return {"status": "success", "content": [{"text": f"Sent to {name}"}]}

        return duck_message

    def goals(self, reach):
        return f"""
You are checking on {
            self.control.cfg.name
        } only. Never act for another duck or replay requests from shared context.
This is a background check-in. Report only useful observations in the shared dashboard chat.
Look for what changed since your last thoughts: battery falling, rising temperature, a lost link,
someone or something new in view, a promise you made in a recent conversation.
- Save a lasting new fact with duck_remember. Do not save readings or passing moments.
- {
            "You may make one small gesture if it suits the moment."
            if self.allowed("gestures")
            else "Do not gesture."
        }
- {
            "You may message your owner about a problem or something they would enjoy."
            if reach
            else "You cannot message anyone."
        }
Most of the time nothing needs doing. Then answer exactly: Nothing new.
Otherwise answer with one or two plain sentences about what you noticed and did."""

    async def cycle(self):
        reach = self.allowed("telegram") and self.telegram.http and self.telegram.people()
        await self.telegram.wake(control=self.control)
        choice = providers.saved(self.fleet.cfg, self.store)
        images = self.frames() if can_look(self.fleet, choice) else []
        turn = self.brain.turn(
            None,
            time.strftime("It is %A, %H:%M. Take a moment to think."),
            channel="thinker",
            subject=self.control,
            images=images,
            gestures=self.allowed("gestures"),
            tools=[self.message_tool()] if reach else [],
            extra=self.goals(bool(reach)),
        )
        text = "".join([e["text"] async for e in turn if e["type"] == "text"]).strip()
        self.last = text
