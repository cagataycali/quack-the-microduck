import asyncio
import json
import logging
import re
import secrets
import time

import httpx

from .agent import status_text
from .protocol import Refused

API = "https://api.telegram.org"
logging.getLogger("httpx").setLevel(logging.WARNING)
TOKEN = re.compile(r"[0-9]{5,20}:[A-Za-z0-9_-]{30,80}")
MAX_PEOPLE = 8
MAX_PHOTO = 5_000_000
LINK_SECONDS = 600
STALE_SECONDS = 120
# How many people who wrote without being allowed the owner gets to see.
STRANGERS = 5
COMMANDS = {
    "status": "Battery, temperatures and connection",
    "photo": "Send a picture from every camera",
    "stop": "Stop your ducks",
    "clear": "Start a fresh conversation",
    "help": "What I can do",
}


class BotError(Refused):
    def __init__(self, text, wait=0):
        super().__init__(text)
        self.wait = wait


def called(sender):
    return " ".join(str(sender.get("first_name") or sender.get("username") or "Someone").split())[:32]


class Telegram:
    def __init__(self, fleet, brain):
        self.fleet, self.brain = fleet, brain
        self.store = fleet.store
        self.username = ""
        self.link = ("", 0.0)
        self.http = None
        self.jobs = set()
        # Who wrote lately without being allowed, the newest last: Telegram ID -> name. They get no answer.
        self.strangers = {}

    def people(self):
        return self.store.telegram_people()

    def keep(self, people):
        self.store.put("telegram.people", json.dumps(people))

    def change_token(self, token):
        token = token.strip()
        if token and not TOKEN.fullmatch(token):
            raise Refused("Paste the whole token from BotFather. It looks like 123456:ABC…")
        if token != self.store.get("telegram.token"):
            for key in ("telegram.offset", "telegram.people", "telegram.owner"):
                self.store.put(key, "")
            self.link = ("", 0.0)
            self.strangers.clear()
        self.store.put("telegram.token", token)

    def invite(self):
        if not self.username:
            raise Refused("Turn the bot on first")
        code = secrets.token_urlsafe(24)
        self.link = (code, time.monotonic() + LINK_SECONDS)
        return {"url": f"https://t.me/{self.username}?start={code}", "seconds": LINK_SECONDS}

    def redeem(self, code):
        expected, until = self.link
        if (
            not expected
            or time.monotonic() > until
            or not secrets.compare_digest(code.encode(), expected.encode())
        ):
            return False
        self.link = ("", 0.0)
        return True

    def owner(self):
        """The owner, while they are connected."""
        return next((p for p in self.people() if str(p["id"]) == self.store.telegram_owner()), None)

    def allow(self, key, name="", owner=False):
        """Let somebody write to the ducks, by their Telegram ID. `owner` says that the ID is the owner's own."""
        if not self.store.get("telegram.token"):
            raise Refused("Paste a bot token first")
        people, before = self.people(), self.store.telegram_owner()
        person = next((p for p in people if p["id"] == key), None)
        if person is None:
            if len(people) >= MAX_PEOPLE:
                raise Refused("Too many people are connected. Remove someone first.")
            # The number stands for the name until they write. See receive.
            people.append(person := {"id": key, "name": str(key)})
        person["name"] = " ".join(name.split()) or person["name"]
        # Written down in any case: the first in the list is not the owner just because nobody else is.
        self.store.put("telegram.owner", str(key) if owner else before)
        self.keep(people)
        self.strangers.pop(key, None)
        said = f"Allowed {person['name']} to write on Telegram" + (" as the owner" if owner else "")
        self.store.add("operator", "access", said, "telegram")

    def remove(self, key):
        people, owner = self.people(), self.store.telegram_owner()
        left = [p for p in people if p["id"] != key]
        if len(left) == len(people):
            return False
        # Written down before the list is shorter, so that the next in it does not become the owner.
        self.store.put("telegram.owner", owner)
        self.keep(left)
        said = "Removed a person from Telegram"
        if str(key) == owner:
            said = "Removed the owner from Telegram. No friend there takes their place."
        self.store.add("operator", "access", said, "telegram")
        return True

    async def call(self, method, *, wait=15, files=None, **params):
        url = f"{API}/bot{self.store.get('telegram.token')}/{method}"
        try:
            body = {"data": params, "files": files} if files else {"json": params}
            answer = (await self.http.post(url, timeout=wait, **body)).json()
        except (httpx.HTTPError, ValueError):
            raise BotError("Could not reach Telegram. Trying again.") from None
        if isinstance(answer, dict) and answer.get("ok"):
            return answer["result"]
        code = answer.get("error_code") if isinstance(answer, dict) else 0
        if code in (401, 404):
            raise BotError("Telegram rejected the bot token. Paste a new one from BotFather.", 300)
        if code == 409:
            raise BotError("Another program is using this bot. Give this duck its own bot.", 30)
        if code == 429:
            raise BotError(
                "Telegram is limiting messages.", (answer.get("parameters") or {}).get("retry_after", 30)
            )
        if code == 403:
            raise BotError("That person has blocked the bot.")
        raise BotError("Telegram refused the request.")

    async def say(self, chat, text):
        text = text or "…"
        for start in range(0, len(text), 4000):
            await self.call(
                "sendMessage",
                chat_id=chat,
                text=text[start : start + 4000],
                link_preview_options={"is_disabled": True},
            )

    async def tell(self, text, frame=None):
        owner = self.owner()
        if not owner or not self.http:
            raise Refused("The owner is not connected on Telegram")
        if frame:
            await self.send_frame(owner["id"], frame, text)
        else:
            await self.say(owner["id"], text)
        self.store.add("agent", "reply", text, "telegram", person=str(owner["id"]))
        return owner["name"]

    async def send_frame(self, chat, frame, caption=""):
        await self.call(
            "sendPhoto",
            wait=30,
            files={"photo": ("duck.jpg", frame, "image/jpeg")},
            chat_id=str(chat),
            caption=caption[:1000],
        )
        if caption[1000:]:
            await self.say(chat, caption[1000:])

    async def run(self, ready):
        async with httpx.AsyncClient(follow_redirects=False) as self.http:
            try:
                self.username = (await self.call("getMe"))["username"]
                await self.call(
                    "setMyCommands",
                    commands=[{"command": name, "description": text} for name, text in COMMANDS.items()],
                )
                ready()
                while True:
                    updates = await self.call(
                        "getUpdates",
                        wait=40,
                        timeout=25,
                        allowed_updates=["message"],
                        offset=int(self.store.get("telegram.offset") or 0),
                    )
                    ready()
                    for update in updates:
                        self.store.put("telegram.offset", str(update["update_id"] + 1))
                        if message := update.get("message"):
                            await self.receive(message)
            finally:
                for job in self.jobs:
                    job.cancel()
                await asyncio.gather(*self.jobs, return_exceptions=True)
                self.username, self.http = "", None

    async def receive(self, msg):
        sender, chat = msg.get("from") or {}, msg.get("chat") or {}
        if chat.get("type") != "private" or sender.get("is_bot") or not isinstance(sender.get("id"), int):
            return
        person = next((p for p in self.people() if p["id"] == sender["id"]), None)
        text = (msg.get("text") or msg.get("caption") or "").strip()
        try:
            if person is None:
                if not await self.join(sender, text):
                    self.strangers.pop(sender["id"], None)
                    self.strangers[sender["id"]] = called(sender)
                    for old in list(self.strangers)[:-STRANGERS]:
                        del self.strangers[old]
                return
            if person["name"] == str(person["id"]):
                person["name"] = called(sender)
                self.keep([person if p["id"] == person["id"] else p for p in self.people()])
            command = text.split()[0][1:].split("@")[0].lower() if text.startswith("/") else ""
            if command == "stop":
                text = "stop " + text.partition(" ")[2]
            if reply := await self.brain.halt(text, "telegram", person["name"], str(person["id"])):
                await self.say(chat["id"], reply)
            elif time.time() - msg.get("date", 0) > STALE_SECONDS:
                await self.say(chat["id"], "I was offline when you sent that. Please send it again.")
            elif command:
                self.begin(self.command, chat["id"], command, person["name"])
            elif text or msg.get("photo"):
                self.begin(self.answer, chat["id"], person["name"], text, msg.get("photo"))
            else:
                await self.say(chat["id"], "I can read text and photos here.")
        except BotError as exc:
            self.store.add("system", "warning", str(exc), "telegram")
            if exc.wait:
                raise
        except Refused as exc:
            await self.say(chat["id"], str(exc))

    def begin(self, work, *args):
        """What may take a while goes on beside the messages, so that a Stop never waits in line behind it."""

        async def run():
            try:
                await work(*args)
            except BotError as exc:
                self.store.add("system", "warning", str(exc), "telegram")

        job = asyncio.create_task(run())
        self.jobs.add(job)
        job.add_done_callback(self.jobs.discard)

    async def join(self, sender, text):
        parts = text.split()
        if len(parts) != 2 or parts[0] != "/start" or not self.redeem(parts[1]):
            return False
        people = self.people()
        if len(people) >= MAX_PEOPLE:
            raise BotError("Too many people are connected. Remove someone first.")
        name = called(sender)
        self.strangers.pop(sender["id"], None)
        if not people:
            self.store.put("telegram.owner", str(sender["id"]))
        self.keep([*people, {"id": sender["id"], "name": name}])
        owner = str(sender["id"]) == self.store.telegram_owner()
        said = f"{name} joined on Telegram" + (" as the owner" if owner else "")
        self.store.add("system", "access", said, "telegram")
        await self.say(sender["id"], f"Hi {name}! {self.greeting()} Ask me something, or try /status.")
        return True

    def greeting(self):
        ducks = self.fleet.names
        return f"I'm {ducks[0]}." if len(ducks) == 1 else f"We are {', '.join(ducks[:-1])} and {ducks[-1]}."

    async def command(self, chat, name, speaker):
        if name in COMMANDS and name != "clear":
            self.store.add(speaker, "user", "/" + name, "telegram", person=str(chat))
        try:
            reply = await self.handle_command(chat, name)
        except BotError:
            raise
        except Refused as exc:
            reply = str(exc)
            await self.say(chat, reply)
        if name in COMMANDS and name != "clear":
            self.store.add("agent", "reply", reply, "telegram", person=str(chat))

    async def handle_command(self, chat, name):
        if name == "status":
            await self.wake()
            lines = [
                status_text(c) if len(self.fleet.ducks) == 1 else f"{c.cfg.name}: {status_text(c)}"
                for c in self.fleet.controls
            ]
            reply = "\n".join(lines)
            await self.say(chat, reply)
            return reply
        elif name == "photo":
            await self.call("sendChatAction", chat_id=chat, action="upload_photo")
            for duck, frame in await self.photos():
                await self.send_frame(chat, frame, duck)
            return "Sent the latest camera photo on Telegram."
        elif name == "clear":
            self.store.put(f"since.telegram:{chat}", str(self.store.last_chat))
            await self.say(chat, "Fresh start. I'll leave out what we said before.")
        else:
            lines = "\n".join(f"/{key}  {text}" for key, text in COMMANDS.items())
            reply = f"Ask me anything, or use a command.\n\n{lines}"
            await self.say(chat, reply)
            return reply

    async def wake(self, camera=False, *, control=None):
        await self.fleet.wake([control] if control else self.fleet.controls, camera)

    async def photos(self):
        real = [c for c in self.fleet.controls if not c.sim]
        if not real:
            raise Refused("The simulator has no camera. Photos work with the real robot.")
        await self.wake(camera=True)
        found = [
            (c.cfg.name if len(self.fleet.ducks) > 1 else "", frame)
            for c in real
            if (frame := c.device.snapshot())
        ]
        if not found:
            raise Refused("No fresh camera frame right now.")
        return found

    async def download(self, sizes):
        usable = [s for s in sizes if s.get("file_size", 0) <= MAX_PHOTO]
        if not usable:
            raise Refused("That photo is too large.")
        path = (await self.call("getFile", file_id=usable[-1]["file_id"])).get("file_path", "")
        if not re.fullmatch(r"[A-Za-z0-9_./-]+", path) or ".." in path:
            raise Refused("Could not open that photo.")
        try:
            response = await self.http.get(
                f"{API}/file/bot{self.store.get('telegram.token')}/{path}", timeout=20
            )
        except httpx.HTTPError:
            raise Refused("Could not open that photo.") from None
        if response.status_code != 200 or not response.content.startswith(b"\xff\xd8"):
            raise Refused("Could not open that photo.")
        return response.content

    async def typing(self, chat):
        while True:
            await self.call("sendChatAction", chat_id=chat, action="typing")
            await asyncio.sleep(4.5)

    async def answer(self, chat, name, text, photo):
        typing = asyncio.create_task(self.typing(chat))
        try:
            images = [await self.download(photo)] if photo else []
            await self.wake()
            turn = self.brain.turn(
                None,
                text or "What do you see in this photo?",
                channel="telegram",
                speaker=name,
                images=images,
                # A private chat has the number of the person.
                person=str(chat),
            )
            reply = "".join([e["text"] async for e in turn if e["type"] == "text"])
        except Refused as exc:
            reply = str(exc)
        finally:
            typing.cancel()
            await asyncio.gather(typing, return_exceptions=True)
        await self.say(chat, reply)
