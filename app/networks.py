"""The saved Wi-Fi networks of the ducks, and the way to a duck that is on another one. Both go through the program
`duck_wifi.py` that runs on each of them."""

import asyncio
import contextlib
import hashlib
import ipaddress
import json
import secrets

from fastapi import APIRouter, WebSocket, WebSocketDisconnect

from .duck_wifi import own_address
from .protocol import Gone, Refused
from .roads import road

APART = "Its Wi-Fi list is not connected. The duck still joins its saved networks by itself."
# How long a duck may take to open one more connection, in seconds.
DIAL = 8


def fingerprint(control, token):
    """What is kept of a duck's pairing key. Its voice and its list of networks use the same key."""
    return hashlib.sha256(f"{control.cfg.robot_id}:{token}".encode()).hexdigest()


def beside(address):
    """Whether that address is on the network this computer is on. Docker's own networks do not count: they use the same
    addresses as the hotspots of phones."""
    import ifaddr

    here = own_address()
    return any(
        ipaddress.ip_address(address) in ipaddress.ip_network(f"{here}/{ip.network_prefix}", strict=False)
        for adapter in ifaddr.get_adapters()
        for ip in adapter.ips
        if ip.ip == here
    )


class Link:
    def __init__(self, ws, control, saved):
        self.ws, self.control, self.saved = ws, control, saved
        # Where the duck says that it is, on whatever network it has joined.
        self.address = ""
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
        # The connections that a duck was asked to open: ticket -> the link it was asked on, what for, and the wait.
        self.coming = {}
        # Hears what a duck's log says about NFC tags, see scans.py.
        self.heard = lambda control, line: None

    def trusted(self, link):
        """Whether the key it came with still opens this duck."""
        slug = link.control.cfg.slug
        return (
            link.control in self.fleet.controls
            and link.control.cfg.mode == "robot"
            and self.fleet.store.get("audio." + slug) == link.saved
        )

    def valid(self, link):
        return self.links.get(link.control.cfg.slug) is link and self.trusted(link)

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

    def reaches(self, slug):
        """Whether this duck can be asked to come here, wherever it is."""
        link = self.links.get(slug)
        return bool(link and self.valid(link))

    def address(self, slug):
        """Where the duck says it is, and whether that is on this computer's network."""
        address = self.links[slug].address if self.reaches(slug) else ""
        return address, bool(address) and beside(address)

    async def road(self, slug, to):
        """One more connection to the duck, which the duck opens. It stands in for the local network."""
        link = self.links.get(slug)
        if link is None:
            raise Refused(APART)
        ticket = secrets.token_urlsafe(16)
        wait = asyncio.get_running_loop().create_future()
        self.coming[ticket] = link, to, wait
        try:
            async with asyncio.timeout(DIAL):
                await self.ask(link.control, "road", {"to": to, "ticket": ticket}, DIAL)
                return await wait
        except TimeoutError:
            raise Gone("The duck did not open a connection") from None
        finally:
            self.coming.pop(ticket, None)

    async def carry(self, ws, slug, token, ticket):
        link, to, wait = self.coming.get(ticket) or (None, None, None)
        if (
            link is None
            or link.control.cfg.slug != slug
            or not self.trusted(link)
            or not secrets.compare_digest(link.saved, fingerprint(link.control, token))
        ):
            return await ws.close()
        # Taken at once: nobody else can come with the same ticket.
        del self.coming[ticket]
        opened = road(to, ws)
        try:
            await ws.accept()
            if not wait.done():
                wait.set_result(opened)
                await opened.travel(lambda: self.trusted(link))
        finally:
            opened.close()
            with contextlib.suppress(RuntimeError, WebSocketDisconnect, OSError):
                await ws.close()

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
                if "address" in said:
                    link.address = str(ipaddress.IPv4Address(said["address"]))
                    continue
                if "tag" in said:
                    self.heard(control, str(said["tag"]))
                    continue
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

    def key(ws):
        """What a duck proves itself with. A browser cannot send it, and is not let in here."""
        auth = ws.headers.get("authorization", "")
        return (
            auth[7:]
            if gate.host_ok(ws) and "origin" not in ws.headers and auth.startswith("Bearer ")
            else ""
        )

    @api.websocket("/ws/duck-wifi/{slug}")
    async def wifi(ws: WebSocket, slug: str):
        if not (token := key(ws)):
            return await ws.close()
        await networks().connect(ws, slug, token)

    @api.websocket("/ws/duck-road/{slug}")
    async def way(ws: WebSocket, slug: str):
        if not (token := key(ws)):
            return await ws.close()
        await networks().carry(ws, slug, token, ws.headers.get("x-duck-road", ""))

    return api
