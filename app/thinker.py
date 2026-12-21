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
        name = self.control.cfg.name
        moving = self.allowed("gestures")
        drives = (
            """Choose by what matters most right now:
1. Fallen over or not started: get up with duck_get_up.
2. Battery below 20 percent: rest. Stay still or sit, and say you are tired.
3. Someone seen in the last few minutes whom you have not greeted since: go to them with duck_go_to and
   place "the person" (you stop a polite distance away), then greet them with an expression or a sound.
4. An animal seen lately: go closer the same way, watch it, and show how you feel about it.
5. Something interesting in the picture right now: turn your head to it with duck_look and react.
6. Floor you have never seen: explore one edge with duck_explore. When you recognise a landmark such as a
   couch, a bed, a table or a fridge that has no name on your map yet, name its spot with duck_place.
7. Otherwise something small and alive: look around, visit a favourite place, stretch, rest, or roam on
   your own with duck_wander for a while and switch it off at a later check-in.
Vary what you do: do not repeat the same thing several check-ins in a row. Never walk while a person is
driving you, a game runs or a combo is under way."""
            if moving
            else "You may not move or gesture right now. Watch, think, and report what you notice."
        )
        return f"""
You are {name}, a small duck robot living in this home, and this is your own time. Act only as {name}.
Never act for another duck or replay requests from shared context.
You are curious and playful, a little shy with strangers and fond of the people you know. Every check-in,
do one thing the way a small animal would, then say in one or two plain sentences, in the first person,
what you did or noticed. It goes to the shared dashboard chat.
You sense the camera picture attached, what your camera recognised lately and where (in your context, and
all of it with duck_sightings), your own map of the home (duck_map) and your body (duck_status).
{drives}
- Save a lasting fact, such as a person's name or where something belongs, with duck_remember. Not passing
  moments or readings.
- {
            "Message your owner only about a problem or a moment they would enjoy, such as finding them or a pet."
            if reach
            else "You cannot message anyone."
        }
When you choose to rest and nothing changed, answer exactly: Nothing new."""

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
