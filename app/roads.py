"""The way to a duck that is on another network: connections it opens to this dashboard when asked, through the program
`duck_wifi.py`. What goes over them is what would go over the local network, and just as encrypted."""

import asyncio
import json

from fastapi import WebSocketDisconnect

from .duck_wifi import PACKETS, Packets

ENDED = (WebSocketDisconnect, RuntimeError, OSError)
# How many of the duck's addresses are tried, and how many ways through them there can be.
ADDRESSES, FLOWS = 8, 255


class Road:
    def __init__(self, ws):
        self.ws = ws
        self.over = asyncio.Event()

    def close(self):
        self.over.set()

    async def travel(self, trusted):
        """Carries until either side ends it, or the duck's key is no longer good."""
        jobs = [asyncio.create_task(job) for job in (self.arrive(), self.over.wait(), *self.more())]
        try:
            while trusted() and not any(job.done() for job in jobs):
                await asyncio.wait(jobs, timeout=2, return_when=asyncio.FIRST_COMPLETED)
        finally:
            self.over.set()
            for job in jobs:
                job.cancel()
            await asyncio.gather(*jobs, return_exceptions=True)
            self.ended()

    def more(self):
        return ()

    def ended(self):
        pass


class Stream(Road):
    """One of the ports of the robot's gateway, or the readings of its head's motion sensor. It is used like the two ends
    of a connection on the local network."""

    def __init__(self, ws):
        super().__init__(ws)
        self.reader = asyncio.StreamReader()
        self.waiting = bytearray()

    async def arrive(self):
        async for data in self.ws.iter_bytes():
            self.reader.feed_data(data)

    def ended(self):
        self.reader.feed_eof()

    def write(self, data):
        self.waiting += data

    async def drain(self):
        data, self.waiting = bytes(self.waiting), bytearray()
        if self.over.is_set():
            raise ConnectionResetError("The duck’s connection has ended")
        try:
            if data:
                await self.ws.send_bytes(data)
        except ENDED:
            raise ConnectionResetError("The duck’s connection has ended") from None

    def is_closing(self):
        return self.over.is_set()

    async def wait_closed(self):
        await self.over.wait()


class Near(asyncio.DatagramProtocol):
    """Stands on this computer for one address of the duck."""

    def __init__(self, road, to):
        self.road, self.to = road, to

    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data, addr):
        self.road.send(self, addr, data)


class PacketRoad(Road):
    """Picture and commands. Each way between an address here and one of the duck gets a number, as a router would do."""

    def __init__(self, ws):
        super().__init__(ws)
        self.packets = Packets(self.pass_on)
        # Notes how the picture arrives, once it is known what to look for.
        self.arrivals = None
        self.near, self.flows, self.back = [], {}, {}

    async def pass_on(self, frame):
        await (self.ws.send_text if isinstance(frame, str) else self.ws.send_bytes)(frame)

    def more(self):
        return (self.packets.run(),)

    async def arrive(self):
        async for frame in self.ws.iter_bytes():
            if frame and (came := self.packets.take(frame)) and came[0] in self.back:
                if self.arrivals:
                    self.arrivals.note(came[1], asyncio.get_running_loop().time())
                near, addr = self.back[came[0]]
                near.transport.sendto(came[1], addr)

    def send(self, near, addr, data):
        flow = self.flows.get((near, addr))
        if flow is None:
            if len(self.flows) >= FLOWS:
                return
            flow = self.flows[near, addr] = len(self.flows) + 1
            self.back[flow] = near, addr
            self.packets.say(json.dumps({"flow": flow, "to": near.to}))
        self.packets.put(flow, data)

    async def stand_in(self, host, port):
        """Where on this computer that address of the duck can be reached from now on."""
        if len(self.near) >= ADDRESSES or self.over.is_set():
            return None
        transport, near = await asyncio.get_running_loop().create_datagram_endpoint(
            lambda: Near(self, [host, port]), local_addr=("127.0.0.1", 0)
        )
        self.near.append(near)
        return transport.get_extra_info("sockname")[:2]

    def ended(self):
        for near in self.near:
            near.transport.close()


def road(to, ws):
    return (PacketRoad if to == PACKETS else Stream)(ws)
