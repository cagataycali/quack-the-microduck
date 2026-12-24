"""The saved Wi-Fi networks of the ducks, through the program `duck_wifi.py` that runs on each of them."""

import asyncio
import contextlib
import hashlib
import json
import secrets

from fastapi import APIRouter, WebSocket, WebSocketDisconnect

from .protocol import Gone, Refused

APART = "Its Wi-Fi list is not connected. The duck still joins its saved networks by itself."


def fingerprint(control, token):
    """What is kept of a duck's pairing key. Its voice and its list of networks use the same key."""
    return hashlib.sha256(f"{control.cfg.robot_id}:{token}".encode()).hexdigest()


class Link:
    def __init__(self, ws, control, saved):
        self.ws, self.control, self.saved = ws, control, saved
        self.waiting = {}
        self.count = 0

    def lost(self):
        for answer in self.waiting.values():
            if not answer.done():
                answer.set_exception(Gone("The duck has not confirmed it"))


class Networks:
    """One connection per duck, which the duck opens. So the list can be changed wherever the duck is."""

    def __init__(self, fleet):
        self.fleet = fleet
        self.links = {}

    def valid(self, link):
        """Whether the key it came with still opens this duck."""
        slug = link.control.cfg.slug
        return (
            self.links.get(slug) is link
            and link.control in self.fleet.controls
            and link.control.cfg.mode == "robot"
            and self.fleet.store.get("audio." + slug) == link.saved
        )

    def connected(self, control):
        link = self.links.get(control.cfg.slug)
        return bool(link and link.control is control and self.valid(link))

    async def ask(self, control, what, params, wait):
        if not self.connected(control):
            raise Refused(APART)
        link = self.links[control.cfg.slug]
        link.count += 1
        key, answer = link.count, asyncio.get_running_loop().create_future()
        link.waiting[key] = answer
        try:
            async with asyncio.timeout(wait):
                await link.ws.send_json({"id": key, "do": what, **params})
                said = await answer
        except (TimeoutError, WebSocketDisconnect, RuntimeError, OSError):
            raise Gone("The duck has not confirmed it") from None
        finally:
            del link.waiting[key]
        if error := said.get("error"):
            raise Refused(str(error)[:200])
        return {k: v for k, v in said.items() if k in ("networks", "started")}

    async def connect(self, ws, slug, token):
        try:
            control = self.fleet.get(slug)
        except Refused:
            return await ws.close()
        slug = control.cfg.slug
        saved = self.fleet.store.get("audio." + slug)
        if (
            self.fleet.cfg.preview
            or not self.fleet.cfg.secure
            or control.cfg.mode != "robot"
            or not secrets.compare_digest(saved, fingerprint(control, token))
        ):
            return await ws.close()
        # A duck that has just changed its network comes back before the old connection is known to be dead.
        old, link = self.links.get(slug), Link(ws, control, saved)
        self.links[slug] = link
        if old:
            old.lost()
            with contextlib.suppress(RuntimeError, WebSocketDisconnect, OSError):
                await old.ws.close()
        try:
            await ws.accept()
            while self.valid(link):
                try:
                    async with asyncio.timeout(2):
                        text = await ws.receive_text()
                except TimeoutError:
                    continue
                said = json.loads(text)
                answer = link.waiting.get(said.get("id"))
                if answer and not answer.done():
                    answer.set_result(said)
        except (WebSocketDisconnect, RuntimeError, OSError, ValueError, AttributeError, KeyError):
            pass
        finally:
            link.lost()
            if self.links.get(slug) is link:
                del self.links[slug]
            with contextlib.suppress(RuntimeError, WebSocketDisconnect, OSError):
                await ws.close()


def router(networks, gate):
    api = APIRouter()

    @api.websocket("/ws/duck-wifi/{slug}")
    async def wifi(ws: WebSocket, slug: str):
        auth = ws.headers.get("authorization", "")
        if not gate.host_ok(ws) or "origin" in ws.headers or not auth.startswith("Bearer "):
            return await ws.close()
        await networks().connect(ws, slug, auth[7:])

    return api
