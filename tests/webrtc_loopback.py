import asyncio
import io
import itertools
import json
import time

from aioice import ice
from aiortc import RTCConfiguration, RTCPeerConnection, RTCRtpSender, RTCSessionDescription
from aiortc.mediastreams import VideoStreamTrack
from PIL import Image
from websockets.protocol import State

from app import hardware, steps
from app.control import Command, Controller
from app.protocol import API_VERSION
from app.sim import Simulator
from tests.conftest import brain_of, run_async_live
from tests.test_gateway import GatewayPeer


def memory_datagrams(monkeypatch):
    loop = asyncio.get_running_loop()
    ports = itertools.count(31000)
    peers = {}

    class Transport(asyncio.DatagramTransport):
        def __init__(self, address):
            super().__init__({"sockname": address})
            self.address = address

        def sendto(self, data, addr=None):
            target = peers.get(addr)
            if target:
                loop.call_soon(target.datagram_received, bytes(data), self.address)

        def close(self):
            local = peers.pop(self.address, None)
            if local:
                loop.call_soon(local.connection_lost, None)

    async def connect(factory, *, local_addr):
        host, port = local_addr
        assert host == "127.0.0.1" and not port
        transport = Transport((host, next(ports)))
        protocol = peers[transport.address] = factory()
        protocol.connection_made(transport)
        return transport, protocol

    monkeypatch.setattr(loop, "create_datagram_endpoint", connect)


@run_async_live
async def test_in_memory(hardware_config, monkeypatch, store):
    memory_datagrams(monkeypatch)
    await exchange(hardware_config, monkeypatch, store)


@run_async_live
async def test_udp(hardware_config, monkeypatch, store):
    await exchange(hardware_config, monkeypatch, store)


async def exchange(hardware_config, monkeypatch, store):
    monkeypatch.setattr(ice, "get_host_addresses", lambda *a, **kw: ["127.0.0.1"])
    sender = RTCPeerConnection(configuration=RTCConfiguration(iceServers=[]))
    channel = sender.createDataChannel("control", ordered=True)
    sender.addTrack(VideoStreamTrack())
    codecs = [c for c in RTCRtpSender.getCapabilities("video").codecs if c.mimeType.lower() == "video/h264"]
    assert codecs
    sender.getTransceivers()[0].setCodecPreferences(codecs)
    source = Simulator()
    seen = []
    linked = asyncio.Event()
    requests = asyncio.Queue()
    moves = []

    @channel.on("message")
    def receive(raw):
        req = json.loads(raw)
        method = req["method"]
        seen.append(method)
        if method == "robot.move":
            moves.append(req["params"])
        if method == "robot.subscribe":
            linked.set()
        result = {
            "hello": {"api_version": API_VERSION},
            "robot.subscribe": source.capabilities,
            "media.video": {"rotate": 90},
            "robot.health": source.health,
            "robot.policies": source.policies,
        }.get(method, {"accepted": True})
        if "id" in req:
            channel.send(json.dumps({"jsonrpc": "2.0", "id": req["id"], "result": result}))

    async def publish():
        await linked.wait()
        while channel.readyState == "open":
            source.tick(time.monotonic(), 0.05)
            state = source.state
            del state["move"]["limited_by"]
            channel.send(json.dumps({"jsonrpc": "2.0", "method": "robot.state", "params": state}))
            await asyncio.sleep(0.05)

    class Board(GatewayPeer):
        welcomed = False
        closed = False

        def send(self, message):
            self.ws.send_text(json.dumps(message).encode())
            self.flush()

        def write(self, data):
            super().write(data)
            if self.ws.state == State.OPEN and not self.welcomed:
                self.welcomed = True
                self.send({"type": "welcome"})
            while self.events:
                requests.put_nowait(json.loads(self.events.pop(0).data))

        def close(self):
            self.closed = True
            self.reader.feed_eof()

        async def wait_closed(self):
            assert self.closed

    board = Board(hardware_config)

    async def connect(host, port):
        assert host == hardware_config.host and port == 9443
        return board.reader, board

    async def respond():
        assert await requests.get() == {"type": "list"}
        board.send({"type": "list", "producers": [{"id": "board"}]})
        assert await requests.get() == {"type": "startSession", "peerId": "board"}
        board.send({"type": "sessionStarted", "sessionId": "local"})
        board.send(
            {
                "type": "peer",
                "sessionId": "local",
                "sdp": {"type": "offer", "sdp": sender.localDescription.sdp},
            }
        )
        response = await requests.get()
        assert response["sessionId"] == "local"
        await sender.setRemoteDescription(RTCSessionDescription(**response["sdp"]))

    monkeypatch.setattr(asyncio, "open_connection", connect)
    jobs = []
    try:
        await sender.setLocalDescription(await sender.createOffer())
        device = hardware.Hardware(hardware_config)
        receiver = asyncio.create_task(device.connect())
        service = asyncio.create_task(respond())
        jobs = [receiver, service, asyncio.create_task(publish())]
        async with asyncio.timeout(20):
            while True:
                if service.done():
                    service.result()
                if receiver.done():
                    receiver.result()
                if device.health and device.snapshot():
                    image = Image.open(io.BytesIO(device.snapshot()))
                    if image.height > image.width:
                        break
                await asyncio.sleep(0.05)
            assert image.format == "JPEG" and image.size == (480, 640)
            assert device.online() and device.rotation == 90
            ctl = Controller(hardware_config, device, store)
            peer = ctl.join("browser")

            async def perform(action, **kwargs):
                cmd = Command(action=action, epoch=ctl.epoch, stamp=time.monotonic(), **kwargs)
                return await ctl.perform(peer, cmd)

            await perform("arm")
            store.put("agent_gestures", "on")
            events = [event async for event in brain_of(ctl).turn(peer, "Look left")]
            assert any(e["type"] == "tool" and e["ok"] and e["name"] == "perform" for e in events)
            assert "robot.head" in seen
            await perform("drive", x=1, speed=0.05, camera=True)
            await perform("stop")
            # A slow walk from a standstill starts with the sideways step the walking policy needs.
            assert moves == [{"vx": 0.05, "vy": steps.KICK_SIDE, "vyaw": 0}, {"vx": 0, "vy": 0, "vyaw": 0}]
            assert "robot.stop" in seen and "robot.health" in seen and not ctl.driver
            assert board.welcomed and all(b"startSession" not in raw for raw in board.received)
    finally:
        for job in jobs:
            job.cancel()
        await asyncio.gather(*jobs, return_exceptions=True)
        await sender.close()
    assert not device.online() and device.snapshot() is None and device.rpc is None
    assert board.closed
