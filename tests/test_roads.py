"""The way to a duck on another network: the real program of the duck, the real server, and a robot that answers only on
the duck itself."""

import asyncio
import contextlib
import json
import socket
import tempfile
import time
from dataclasses import replace
from types import SimpleNamespace

import pytest
import uvicorn
from aioice import ice
from aiortc import RTCConfiguration, RTCPeerConnection, RTCRtpSender, RTCSessionDescription
from aiortc.mediastreams import VideoStreamTrack
from cryptography.exceptions import InvalidTag
from noise.connection import NoiseConnection
from websockets.asyncio.client import connect
from websockets.server import ServerProtocol

from app import duck_wifi, gateway, hardware, lane, networks
from app.agent import status_text
from app.duck_wifi import LATE, Packets, open_door
from app.gateway import CLIENT_PROOF, PATTERN, ROBOT_PROOF, read_record, write_record
from app.hardware import Hardware, apart
from app.networks import fingerprint
from app.protocol import API_VERSION, Gone, Refused
from app.server import create_app
from app.sim import Simulator
from tests.conftest import run_async, run_async_live

PICTURE, RTCP, COMMAND = b"\x80\x60" + bytes(900), b"\x80\xc9" + bytes(30), b"\x17\xfe\xfd" + bytes(90)


@run_async
async def test_a_slow_network_costs_picture_and_never_commands():
    sent = []

    async def send(frame):
        sent.append(frame)

    here, there = Packets(send), Packets(send)
    job = asyncio.create_task(here.run())
    for data in (PICTURE, RTCP, COMMAND):
        here.put(1, data)
    await asyncio.sleep(1 + LATE + 0.1)
    for data in (PICTURE, RTCP, COMMAND):
        here.put(1, data)
    await asyncio.sleep(0)
    assert [frame[1:] for frame in sent] == [PICTURE, RTCP, COMMAND, RTCP, COMMAND]
    # Once the other side says what has arrived, the picture goes on.
    assert [there.take(frame) for frame in sent] == [(1, frame[1:]) for frame in sent]
    there.telling.cancel()
    there.tell()
    assert here.take(there.queue.pop()) is None and not here.going
    here.put(1, PICTURE)
    await asyncio.sleep(0)
    assert sent[-1][1:] == PICTURE
    # From then on it knows how quick this network is, and is late sooner.
    await asyncio.sleep(0.1)
    here.take(b"\0" + (6).to_bytes(8, "big"))
    here.put(1, COMMAND)
    await asyncio.sleep(0.1 + LATE + 0.1)
    here.put(1, PICTURE)
    await asyncio.sleep(0)
    assert sent[-1][1:] == COMMAND
    # A made-up count does no harm.
    here.take(b"\0" + b"\xff" * 8)
    here.put(1, PICTURE)
    assert len(here.going) == 1
    job.cancel()


def own_address():
    return next(a for a in ice.get_host_addresses(True, False) if not a.startswith("169.254"))


@run_async_live
async def test_it_passes_packets_to_this_duck_and_nothing_else():
    packets = SimpleNamespace(put=lambda *a: None)
    door = await open_door(packets, 1, own_address(), 40123)
    assert door.get_extra_info("peername") == (own_address(), 40123)
    door.close()
    for host, port in (
        ("127.0.0.1", 40123),
        ("0.0.0.0", 40123),
        ("224.0.0.1", 40123),
        (own_address(), 53),
        ("192.0.2.7", 40123),
        ("duck.local", 40123),
    ):
        with pytest.raises((OSError, ValueError)):
            await open_door(packets, 1, host, port)


@run_async_live
async def test_it_opens_only_the_robots_own_ports():
    roads = duck_wifi.Roads("wss://duck.example.com/ws/duck-wifi/duck", "key")
    assert roads.url == "wss://duck.example.com/ws/duck-road/duck"
    with pytest.raises(duck_wifi.Refused, match="older than the dashboard"):
        roads.start("ssh", "ticket")
    assert not roads.open


def test_addresses_are_taken_out_of_a_description():
    lines = [
        "v=0",
        "m=video 9 UDP/TLS/RTP/SAVPF 96",
        "a=candidate:1 1 udp 1 172.20.10.2 5000 typ host",
        "a=end-of-candidates",
        "a=mid:video0",
        "m=application 9 UDP/DTLS/SCTP webrtc-datachannel",
        "a=mid:data1",
        "a=candidate:1 1 udp 1 172.20.10.2 5001 typ host",
    ]
    text, found = apart("\r\n".join(lines) + "\r\n")
    assert text.split("\r\n") == [*(line for line in lines if "candidate" not in line), ""]
    assert [(ice.get("sdpMLineIndex"), ice.get("sdpMid")) for ice in found] == [
        (0, "video0"),
        (None, None),
        (1, "data1"),
    ]
    assert found[2]["candidate"].endswith("5001 typ host")


class Robot:
    """The robot's gateway and what is behind it, on the duck itself."""

    def __init__(self, cfg):
        self.cfg, self.source = cfg, Simulator()
        self.moves, self.sessions, self.peers = [], [], []
        self.answers = []

    async def __aenter__(self):
        self.servers = [
            await asyncio.start_server(self.serve(end), "127.0.0.1", 0) for end in (self.picture, self.care)
        ]
        self.ports = [server.sockets[0].getsockname()[1] for server in self.servers]
        return self

    async def __aexit__(self, *_):
        for job in self.sessions:
            job.cancel()
        await asyncio.gather(*self.sessions, return_exceptions=True)
        for server in self.servers:
            server.close()

    def serve(self, end):
        async def session(reader, writer):
            self.sessions.append(asyncio.current_task())
            noise = NoiseConnection.from_name(PATTERN)
            noise.set_as_responder()
            noise.set_psks(psk=bytes.fromhex(self.cfg.setup.split(":")[2]))
            noise.set_prologue(f"microduck-ble-auth-v1:{self.cfg.robot_id}".encode())
            noise.start_handshake()

            async def say(data):
                for at in range(0, len(data), 8000):
                    await write_record(writer, noise.encrypt(data[at : at + 8000]))

            async def hear():
                return noise.decrypt(await read_record(reader))

            try:
                noise.read_message(await read_record(reader))
                await write_record(writer, noise.write_message())
                assert await hear() == CLIENT_PROOF
                await say(ROBOT_PROOF)
                await end(hear, say)
            except (ConnectionError, asyncio.IncompleteReadError, InvalidTag):
                pass
            finally:
                writer.close()

        return session

    async def care(self, hear, say):
        while True:
            asked = json.loads(await hear())
            result = {"state": "connected", "ssid": "neon"} if asked["method"] == "net.status" else {}
            await say(json.dumps({"id": asked["id"], "result": result}).encode() + b"\n")

    async def picture(self, hear, say):
        ws, texts = ServerProtocol(), asyncio.Queue()

        async def flush():
            for block in ws.data_to_send():
                await say(block)

        async def tell(message):
            ws.send_text(json.dumps(message).encode())
            await flush()

        async def listen():
            while True:
                ws.receive_data(await hear())
                for event in ws.events_received():
                    if hasattr(event, "path"):
                        ws.send_response(ws.accept(event))
                        await flush()
                        await tell({"type": "welcome"})
                    elif event.opcode == 1:
                        texts.put_nowait(json.loads(event.data))
                await flush()

        peer = RTCPeerConnection(configuration=RTCConfiguration(iceServers=[]))
        self.peers.append(peer)
        channel = peer.createDataChannel("control", ordered=True)
        peer.addTrack(VideoStreamTrack())
        codecs = [
            c for c in RTCRtpSender.getCapabilities("video").codecs if c.mimeType.lower() == "video/h264"
        ]
        peer.getTransceivers()[0].setCodecPreferences(codecs)
        jobs = [asyncio.create_task(listen())]

        @channel.on("message")
        def receive(raw):
            asked = json.loads(raw)
            method = asked["method"]
            if method == "robot.move":
                self.moves.append((time.monotonic(), asked["params"]))
            if method == "robot.subscribe":
                jobs.append(asyncio.create_task(publish()))
            result = {
                "hello": {"api_version": API_VERSION},
                "robot.subscribe": self.source.capabilities,
                "robot.health": self.source.health,
                "robot.policies": self.source.policies,
                "media.video": {"rotate": 0},
            }.get(method, {"accepted": True})
            if "id" in asked:
                channel.send(json.dumps({"jsonrpc": "2.0", "id": asked["id"], "result": result}))

        async def publish():
            while channel.readyState == "open":
                self.source.tick(time.monotonic(), 0.066)
                packet = {"jsonrpc": "2.0", "method": "robot.state", "params": self.source.state}
                channel.send(json.dumps(packet))
                await asyncio.sleep(0.066)

        try:
            await peer.setLocalDescription(await peer.createOffer())
            assert (await texts.get())["type"] == "list"
            await tell({"type": "list", "producers": [{"id": "board"}]})
            assert (await texts.get())["type"] == "startSession"
            await tell({"type": "sessionStarted", "sessionId": "s"})
            offer = {"type": "offer", "sdp": peer.localDescription.sdp}
            await tell({"type": "peer", "sessionId": "s", "sdp": offer})
            answer = (await texts.get())["sdp"]
            self.answers.append(answer["sdp"])
            # Nothing in the answer says where the dashboard is, so the robot learns that from the first packet.
            await asyncio.sleep(0.4)
            await peer.setRemoteDescription(RTCSessionDescription(**answer))
            await jobs[0]
        finally:
            for job in jobs:
                job.cancel()
            await asyncio.gather(*jobs, return_exceptions=True)
            await peer.close()


@contextlib.asynccontextmanager
async def away(cfg, monkeypatch, through=lambda port: port):
    """A duck that has joined another network, and its dashboard."""
    app = create_app(cfg)
    listener = socket.create_server(("127.0.0.1", 0))
    server = uvicorn.Server(
        uvicorn.Config(app, log_level="warning", ws_max_size=1 << 20, timeout_graceful_shutdown=1)
    )
    serving = asyncio.create_task(server.serve([listener]))
    async with Robot(cfg) as robot:
        while not server.started:
            await asyncio.sleep(0.02)
        port = through(listener.getsockname()[1])
        host = cfg.origin.removeprefix("https://")
        monkeypatch.setattr(duck_wifi, "PORTS", dict(zip(("picture", "care"), robot.ports)))
        monkeypatch.setattr(
            duck_wifi, "connect", lambda url, **more: connect(url, host="127.0.0.1", port=port, **more)
        )
        monkeypatch.setattr(duck_wifi.Networks, "watch", lambda self: asyncio.sleep(3600))
        fleet = app.state.fleet
        control = fleet.first
        fleet.store.put("audio.duck", fingerprint(control, "k" * 43))
        duck = asyncio.create_task(duck_wifi.run(f"ws://{host}/ws/duck-wifi/duck", "k" * 43))
        try:
            yield SimpleNamespace(app=app, fleet=fleet, control=control, robot=robot, duck=duck)
        finally:
            duck.cancel()
            await asyncio.gather(duck, return_exceptions=True)
            server.should_exit = True
            await serving


async def until(what, seconds=15):
    async with asyncio.timeout(seconds):
        while not what():
            await asyncio.sleep(0.02)


def nobody_home():
    """An address on this computer where nothing listens."""
    with socket.create_server(("127.0.0.1", 0)) as server:
        return server.getsockname()[1]


@run_async_live
async def test_a_duck_on_another_network_is_driven_and_seen(hardware_config, monkeypatch):
    cfg = replace(hardware_config, host="127.0.0.1")
    monkeypatch.setattr(lane, "PORT", nobody_home())
    real = asyncio.open_connection
    closed = nobody_home()

    async def open_connection(host, port, **more):
        return await real(host, closed if port == 9443 else port, **more)

    monkeypatch.setattr(asyncio, "open_connection", open_connection)
    async with away(cfg, monkeypatch) as at:
        control, device = at.control, at.control.device
        roads = device.roads()
        await until(lambda: roads.reaches("duck") and roads.address("duck")[0])
        assert roads.address("duck") == (duck_wifi.own_address(), True) and not device.away
        # This computer is on every network it has, so the duck has to say it is elsewhere.
        monkeypatch.setattr(networks, "beside", lambda address: False)
        peer = at.fleet.join("browser")
        await until(lambda: device.online() and device.snapshot() and device.health)
        assert device.away and control.live(peer)["away"] and "over the internet" in status_text(control)
        # The robot is told no address of the dashboard's own network.
        assert at.robot.answers and "candidate" not in at.robot.answers[0]
        device.drive({"vx": 0.05, "vy": 0, "vyaw": 0})
        await until(lambda: at.robot.moves)
        assert at.robot.moves[0][1]["vx"] == 0.05
        # Care works the same way, on a connection of its own.
        firmware = lane.Management(cfg, asyncio.Lock(), lambda p: None, device.roads())
        assert await firmware.status() == ("wifi", "")
        assert (await firmware.call("net.status", {}, 3))["ssid"] == "neon" and firmware.lane.away
        await firmware.close()
        # Without its key, everything the duck opened ends.
        at.fleet.store.put("audio.duck", "")
        await until(lambda: not device.online(), 8)
        assert not device.away
        at.fleet.leave(peer)


@contextlib.asynccontextmanager
async def robotd(monkeypatch, said):
    """The robot's main program, which reads the head's motion sensor on newer boards."""
    heard = []

    async def client(reader, writer):
        heard.append(json.loads(await reader.readline()))
        writer.write(json.dumps({"jsonrpc": "2.0", "id": 1, "result": said}).encode() + b"\n")
        with contextlib.suppress(OSError):
            for seq in range(10_000):
                frame = {"seq": seq, "gyro": [0.1, 0, 0], "quat": [1, 0, 0, 0]}
                writer.write(json.dumps({"method": "head_imu.frame", "params": frame}).encode() + b"\n")
                await writer.drain()
                await asyncio.sleep(0.01)
        heard.append("gone")

    # The name of a socket may only be about a hundred letters long, and pytest's folders are longer.
    with tempfile.TemporaryDirectory(dir="/tmp") as folder:
        monkeypatch.setattr(duck_wifi, "ROBOT", folder + "/robotd.sock")
        async with await asyncio.start_unix_server(client, duck_wifi.ROBOT):
            yield heard


@run_async_live
async def test_the_heads_sensor_is_read_all_the_time_by_the_program_on_the_duck(
    hardware_config, monkeypatch
):
    cfg = replace(hardware_config, host="127.0.0.1")
    asked = []

    async def through_the_gateway(self, imu=False):
        asked.append(imu)
        await asyncio.sleep(3600)

    monkeypatch.setattr(Hardware, "connect", through_the_gateway)
    monkeypatch.setattr(hardware, "AGAIN", 0.5)
    async with away(cfg, monkeypatch) as at:
        device = at.control.device
        await until(lambda: device.roads().reaches("duck"))
        async with robotd(monkeypatch, {"accepted": True, "sensor": "LSM6DSV16X", "hz": 60}) as heard:
            reading = asyncio.create_task(device._head_sensor())
            await until(lambda: device.imu)
            before, began = device.imu["seq"], time.monotonic()
            await until(lambda: device.imu["seq"] > before + 20)
            # Not every reading comes, and each that does is a new one.
            assert time.monotonic() - began > 0.2 and device.imu["gyro"] == [0.1, 0, 0]
            assert (
                device.sensor("imu")["info"]["sensor"] == "LSM6DSV16X"
                and not device.sensor("imu")["trouble"]
            )
            assert [ask["method"] for ask in heard] == ["head_imu.stream"]
            reading.cancel()
            await asyncio.gather(reading, return_exceptions=True)
            await until(lambda: heard[-1] == "gone")
            assert device.imu is None and not asked
        # A robot without that socket, or a board that says its sensor is read elsewhere, is asked through the gateway,
        # and only while somebody looks, because that carries a second picture.
        reading = asyncio.create_task(device._head_sensor())
        await asyncio.sleep(0.4)
        assert not asked
        device.watch("imu")
        await until(lambda: asked == [True])
        async with robotd(
            monkeypatch, {"accepted": True, "hz": 100, "unavailable": "read by tofd"}
        ) as heard:
            await until(lambda: heard and not device.watched("imu"))
            device.watch("imu")
            await until(lambda: asked == [True, True])
        # Once the program can read it, nobody has to look.
        async with robotd(monkeypatch, {"accepted": True, "sensor": "LSM6DSV16X", "hz": 60}):
            await until(lambda: device.imu)
            reading.cancel()
            await asyncio.gather(reading, return_exceptions=True)


@run_async_live
async def test_the_local_network_comes_first(hardware_config, monkeypatch):
    cfg = replace(hardware_config, host="127.0.0.1")

    class Roads:
        asked = 0
        told = "", False

        def reaches(self, slug):
            return True

        def address(self, slug):
            return self.told

        async def road(self, slug, to):
            self.asked += 1
            raise Gone("The duck did not open a connection")

    roads = Roads()
    async with Robot(cfg) as robot:
        reader, writer, _, far = await gateway.reach(cfg, robot.ports[1], "care", 3, roads)
        assert not far and not roads.asked
        writer.close()
        # Another device has the duck's old address: it cannot prove the setup code, so the duck itself is asked.
        other = replace(cfg, setup="md1:duck-ab12:" + "ab" * 32)
        with pytest.raises(Gone):
            await gateway.reach(other, robot.ports[1], "care", 3, roads)
        assert roads.asked == 1
        with pytest.raises(gateway.Unproven):
            await gateway.reach(other, robot.ports[1], "care", 3)
        # The router gave it another address. The duck says which, and no way over the internet is needed.
        moved = replace(cfg, host="127.0.0.2")
        roads.told = "127.0.0.1", True
        began = time.monotonic()
        _, writer, _, far = await gateway.reach(moved, robot.ports[1], "care", 3, roads)
        assert not far and roads.asked == 1 and time.monotonic() - began < 0.5
        writer.close()
        with pytest.raises(OSError):
            await gateway.at_home(replace(cfg, host="", bluetooth=True), robot.ports[1], 3)


def test_it_knows_its_own_network(monkeypatch):
    assert networks.beside(duck_wifi.own_address()) and not networks.beside("192.0.2.7")
    import ifaddr

    # Docker on this computer has the addresses that a phone gives to a duck on its hotspot.
    ips = [
        SimpleNamespace(ip="192.168.1.5", network_prefix=24),
        SimpleNamespace(ip="172.20.0.1", network_prefix=16),
    ]
    monkeypatch.setattr(ifaddr, "get_adapters", lambda: [SimpleNamespace(ips=[ip]) for ip in ips])
    monkeypatch.setattr(networks, "own_address", lambda: "192.168.1.5")
    assert networks.beside("192.168.1.224") and not networks.beside("172.20.10.2")


@run_async
async def test_only_the_duck_that_was_asked_can_bring_a_connection(ctl, store, monkeypatch):
    monkeypatch.setattr(ctl, "cfg", replace(ctl.cfg, mode="robot"))
    key = "k" * 43
    store.put("audio.duck", fingerprint(ctl, key))
    service = networks.Networks(SimpleNamespace(controls=[ctl], store=store))

    class Socket:
        def __init__(self):
            self.closed = self.accepted = False
            self.sent = []

        async def send_json(self, packet):
            self.sent.append(packet)

        async def accept(self):
            self.accepted = True

        async def close(self):
            self.closed = True

        async def iter_bytes(self):
            await asyncio.sleep(3600)
            yield b""

    with pytest.raises(Refused):
        await service.road("duck", "care")
    asked = Socket()
    link = service.links["duck"] = networks.Link(asked, ctl, store.get("audio.duck"))
    waiting = asyncio.create_task(service.road("duck", "care"))
    await asyncio.sleep(0)
    await asyncio.sleep(0)
    packet = asked.sent[0]
    assert packet["do"] == "road" and packet["to"] == "care"
    link.waiting[packet["id"]].set_result({"started": True})
    for slug, token, ticket in (
        ("duck", key, "guess"),
        ("duck", "x" * 43, packet["ticket"]),
        ("other", key, packet["ticket"]),
    ):
        wrong = Socket()
        await service.carry(wrong, slug, token, ticket)
        assert wrong.closed and not wrong.accepted
    right = Socket()
    carrying = asyncio.create_task(service.carry(right, "duck", key, packet["ticket"]))
    stream = await waiting
    assert right.accepted and not service.coming and service.address("duck") == ("", False)
    again = Socket()
    await service.carry(again, "duck", key, packet["ticket"])
    assert again.closed and not again.accepted
    stream.close()
    await carrying
    assert right.closed and await stream.reader.read() == b""
    with pytest.raises(ConnectionError):
        stream.write(b"late")
        await stream.drain()
    # A duck that never comes is given up.
    waiting = asyncio.create_task(service.road("duck", "care"))
    with pytest.raises(Gone):
        await waiting
    assert not service.coming
