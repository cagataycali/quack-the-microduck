import asyncio
import contextlib
import io
import json
import logging
import math
import time

from .duck_wifi import HEAD
from .gateway import at_home, gateway
from .pace import Arrivals, agreed, in_order, keep_pace
from .protocol import API_VERSION, Device, Refused, Rpc, beacon_id, part, rotate, vector

log = logging.getLogger(__name__)
LENS = math.radians(62)
STREAMS = {"map": "map.stream", "depth": "tof.stream", "pad": "pad.input"}
MAX_CELLS = 160_000
# Said when the gateway asks the wrong part of the robot, and the program on the duck is missing or too old.
HELPER = "On this duck only its Wi-Fi program can read the sensor. Set it up or update it: Several Wi-Fi networks, in the setup guide."
# How often a duck that is reached over the internet is looked for on the local network, and how soon the program on the
# duck is asked for the head's sensor again after it had none, in seconds.
HOME, AGAIN = 30, 15


def jpeg(frame, rotation):
    image = frame.to_image()
    if rotation in (90, 180, 270):
        image = image.rotate(-rotation, expand=True)
    image.thumbnail((960, 720))
    output = io.BytesIO()
    image.save(output, "JPEG", quality=81)
    return output.getvalue()


def read_tags(image, camera, seen, thorough=False):
    # OpenCV is only installed by the robot extra. Never take the camera down with it.
    try:
        from .apriltags import detect

        return detect(image, camera, seen, thorough)
    except Exception:
        return None


def ray(video, rotation, x, y):
    w, h = (video.get(side) or size for side, size in (("width", 1280), ("height", 720)))
    lens = video.get("intrinsics") or {}
    focal = w / 2 / math.tan(LENS / 2)
    fx, fy, cx, cy = (
        lens.get(key) or value
        for key, value in (("fx", focal), ("fy", focal), ("cx", w / 2), ("cy", h / 2))
    )
    wide, tall = (h, w) if rotation in (90, 270) else (w, h)
    u, v = (x + 1) / 2 * wide, (y + 1) / 2 * tall
    px, py = {0: (u, v), 90: (v, h - u), 180: (w - u, h - v), 270: (w - v, u)}[rotation]
    a, b = (px - cx) / fx, (py - cy) / fy
    right, down = {0: (a, b), 90: (-b, a), 180: (-a, -b), 270: (b, -a)}[rotation]
    return [right, down, 1.0]


def unray(video, rotation, right, down):
    """The way back: where in the picture (-1 to 1) something is that lies so far to the right and down, 1 ahead."""
    # `ray` is linear in both directions, so three of its answers are enough.
    (a, b, _), (ax, bx, _), (ay, by, _) = (ray(video, rotation, *at) for at in ((0, 0), (1, 0), (0, 1)))
    ax, bx, ay, by = ax - a, bx - b, ay - a, by - b
    p, q, size = right - a, down - b, ax * by - ay * bx
    return (p * by - q * ay) / size, (q * ax - p * bx) / size


def apart(sdp):
    """A description without the addresses in it, and those addresses the way they come one by one."""
    kept, found, line, mid = [], [], -1, None
    parts = sdp.splitlines()
    for at, text in enumerate(parts):
        if text.startswith("m="):
            line += 1
            until = next((i for i in range(at + 1, len(parts)) if parts[i].startswith("m=")), len(parts))
            mid = next((t[6:] for t in parts[at:until] if t.startswith("a=mid:")), None)
        if text.startswith("a=candidate:"):
            found.append({"candidate": text[2:], "sdpMLineIndex": line, "sdpMid": mid})
        elif text == "a=end-of-candidates":
            found.append({})
        else:
            kept.append(text)
    return "\r\n".join([*kept, ""]), found


async def negotiate(signal, pc, description, candidate_from_sdp, run):
    requested = False
    session = None
    early_ice = []

    async def add_ice(ice):
        if not ice.get("candidate"):
            await pc.addIceCandidate(None)
            return
        candidate = candidate_from_sdp(ice["candidate"].removeprefix("candidate:"))
        if signal.packets:
            # An address of a duck on another network means nothing here. Something on this computer stands in for it.
            if candidate.type != "host" or candidate.protocol.lower() != "udp":
                return
            here = await signal.packets.stand_in(candidate.ip, candidate.port)
            if here is None:
                return
            candidate.ip, candidate.port = here
        candidate.sdpMLineIndex = ice["sdpMLineIndex"]
        candidate.sdpMid = ice.get("sdpMid")
        await pc.addIceCandidate(candidate)

    while True:
        msg = await signal.message()
        kind = msg["type"]
        if kind == "welcome":
            await signal.send({"type": "list"})
        elif kind == "list" and not requested:
            producers = msg.get("producers", [])
            if len(producers) != 1:
                raise Refused("Expected one camera producer on this duck")
            requested = True
            await signal.send({"type": "startSession", "peerId": producers[0]["id"]})
        elif kind == "sessionStarted" and requested and session is None:
            session = msg["sessionId"]
        elif kind == "peer" and session and msg.get("sessionId") == session:
            if "sdp" in msg:
                offer = msg["sdp"]
                if offer["type"] != "offer":
                    raise Refused("Unexpected WebRTC description")
                if signal.packets:
                    text, named = apart(offer["sdp"])
                    offer, early_ice = {**offer, "sdp": text}, [*named, *early_ice]
                await pc.setRemoteDescription(description(**offer))
                for ice in early_ice:
                    await add_ice(ice)
                early_ice.clear()
                await pc.setLocalDescription(await pc.createAnswer())
                answer = pc.localDescription.sdp
                if signal.packets:
                    answer, _ = apart(answer)
                    answer, extension = agreed(offer["sdp"], answer)
                    for receiver in pc.getReceivers():
                        if receiver.track.kind == "video":
                            in_order(receiver)
                            if extension:
                                signal.packets.arrivals = Arrivals(extension)
                                run(keep_pace(signal.packets.arrivals, receiver))
                await signal.send(
                    {"type": "peer", "sessionId": session, "sdp": {"type": "answer", "sdp": answer}}
                )
            if "ice" in msg:
                if pc.remoteDescription is None:
                    if len(early_ice) >= 64:
                        raise Refused("Too many early ICE candidates")
                    early_ice.append(msg["ice"])
                else:
                    await add_ice(msg["ice"])
        elif kind == "error" or (kind == "endSession" and msg.get("sessionId") == session):
            raise Refused("Robot ended the media session")


class Hardware(Device):
    def __init__(self, config, roads=lambda: None):
        super().__init__()
        self.config = config
        # Gives the way to a duck that is on another network.
        self.roads = roads
        self.rpc: Rpc | None = None
        self.rotation = 0
        self.wanted = asyncio.Event()

    def drive(self, params):
        if not self.rpc:
            raise Refused("No control channel")
        self.rpc.send("robot.move", params)

    async def command(self, method, params):
        if not self.rpc:
            raise Refused("No control channel")
        result = await self.rpc.call(method, params)
        if result.get("accepted") is not True:
            raise Refused("Missing robot acknowledgement")
        return result

    async def ask(self, method, params, timeout=5, shape=dict):
        if not self.rpc:
            raise Refused(self.error if not self.state else "No control channel")
        return await self.rpc.call(method, params, timeout, shape)

    def tell(self, method, params):
        if not self.rpc:
            raise Refused("No control channel")
        self.rpc.send(method, params)

    async def aim(self, x, y, aspect):
        camera = part(part(self.state, "frames") or {}, "camera") or {}
        if not vector(camera.get("pos"), 3) or not vector(camera.get("quat"), 4) or not any(camera["quat"]):
            raise Refused("This robot does not say where its camera points")
        way = rotate(camera["quat"], ray(self.video, self.rotation, x, y))
        reach = 1.5 / math.hypot(*way)
        point = {axis: round(at + reach * step, 4) for axis, at, step in zip("xyz", camera["pos"], way)}
        done = await self.ask("robot.look", {**point, "neck_pitch": self.state["head"][0]})
        return "Looking as far that way as the head turns" if done.get("clamped") else "Looking there"

    @staticmethod
    async def _discard(track):
        while True:
            await track.recv()

    async def _video(self, track):
        latest = asyncio.Queue(maxsize=1)

        async def receive():
            while True:
                frame = await track.recv()
                received = time.monotonic()
                for record in tuple(self.recorders):
                    record(received, frame)
                if latest.full():
                    latest.get_nowait()
                latest.put_nowait((received, frame))

        pending = asyncio.Event()

        async def analyze():
            seen = {}
            while True:
                await pending.wait()
                pending.clear()
                image, stamp = self.frame, self.frame_time
                result = await asyncio.to_thread(read_tags, image, dict(self.video), seen)
                self.tag_error = result is None
                if result is None or time.monotonic() - stamp >= 0.25:
                    self.tagged = None
                else:
                    self.tagged = (stamp, image, result)

        async def encode():
            while True:
                received, frame = await latest.get()
                self.frame = await asyncio.to_thread(jpeg, frame, self.rotation)
                self.frame_time = received
                if self.watched("apriltags"):
                    pending.set()
                else:
                    self.tagged = None
                await asyncio.sleep(max(0, received + 1 / 12 - time.monotonic()))

        async with asyncio.TaskGroup() as group:
            group.create_task(receive())
            group.create_task(encode())
            group.create_task(analyze())

    async def _poll(self, rpc):
        self.version = await rpc.call(
            "hello", {"api_version": API_VERSION, "client": "quack-the-microduck"}
        )
        self.capabilities = await rpc.call("robot.subscribe", {"hz": 15})
        if self.capabilities.get("accepted") is not True:
            raise Refused("Robot did not confirm telemetry")
        self.rotation = 0
        with contextlib.suppress(Refused):
            self.video = await rpc.call("media.video")
            self.rotation = int(self.video.get("rotate", 0)) % 360
        with contextlib.suppress(Refused):
            serial = (await rpc.call("system.info")).get("serial")
            self.beacon = beacon_id(serial) if isinstance(serial, str) and serial else None
        listed, rounds = None, 0
        while True:
            self.policies = await rpc.call("robot.policies")
            signature = tuple(self.policies.get(k) for k in ("skills", "mode", "change_error"))
            if signature != listed or rounds % 20 == 0:
                if listed != signature:
                    self.skills = {}
                listed = signature
                await self.read_skills()
            self.health = await rpc.call("robot.health")
            self.last_health = time.monotonic()
            with contextlib.suppress(Refused):
                self.switches = await rpc.call("robot.mode")
                if rounds % 6 == 0:
                    self.loudness = (await rpc.call("robot.volume")).get("volume")
            rounds += 1
            await asyncio.sleep(1.5)
            if self.silent():
                raise Refused("Robot state stream paused")

    async def _senses(self, rpc):
        started, drawn, order = {}, 0, None
        while True:
            now = time.monotonic()
            for view, method in STREAMS.items():
                if not self.watched(view) or now < started.get(view, 0):
                    continue
                try:
                    answer = await rpc.call(method, timeout=5)
                    self.sensors[view] = dict(answer)
                    started[view] = math.inf
                    self.trouble[view] = answer.get("unavailable")
                except Refused as exc:
                    started[view] = now + 10
                    self.trouble[view] = str(exc)
            if self.watched("updates"):
                with contextlib.suppress(Refused):
                    rpc.subscribe_updates()
            if (self.watched("depth") or self.watched("diagnostics")) and order is None:
                order = {}
                with contextlib.suppress(Refused):
                    order = await rpc.call("robot.model", timeout=5)
                self.model = order
                self.beams = order.get("tof_beams") or []
            if self.watched("map") and now - drawn > 1.5:
                drawn = now
                with contextlib.suppress(Refused):
                    status = await rpc.call("map.status")
                    self.sensors["map"] = status
                    self.trouble["map"] = status.get("unavailable")
                    grid = await rpc.call("map.grid", timeout=5)
                    if grid.get("width", 0) * grid.get("height", 0) > MAX_CELLS:
                        grid = await rpc.call("map.grid", {"res_m": 0.2}, 5)
                    self.grid = grid
            await asyncio.sleep(0.2)

    async def _head_sensor(self):
        """The motion sensor in the head. The program on the duck reads it all the time. Through the gateway it takes a
        second connection with a picture of its own, and works only on older boards. So that is for when somebody looks."""
        ask = 0
        while True:
            roads = self.roads()
            if roads and roads.reaches(self.config.slug) and time.monotonic() >= ask:
                await self._head_readings(roads)
                ask = time.monotonic() + AGAIN
            elif self.watched("imu"):
                await self._head_session()
            else:
                await asyncio.sleep(0.25)

    async def _head_readings(self, roads):
        """Reads until the connection ends, or not at all when the program is old or this board has its sensor elsewhere."""
        way = None
        try:
            way = await roads.road(self.config.slug, HEAD)
            async with asyncio.timeout(5):
                said = json.loads(await way.reader.readline() or "{}").get("result") or {}
            if not said.get("sensor"):
                return
            self.sensors["imu"] = said
            self.trouble.pop("imu", None)
            while line := await way.reader.readline():
                self.samples["imu"], self.imu = time.monotonic(), json.loads(line)["params"]
        except (Refused, OSError, TimeoutError, ValueError, KeyError):
            pass
        finally:
            if way:
                way.close()
            self.imu = None
            self.samples.pop("imu", None)

    async def _head_session(self):
        self.trouble.pop("imu", None)
        try:
            async with asyncio.TaskGroup() as group:
                session = group.create_task(self.connect(imu=True))
                while self.watched("imu"):
                    await asyncio.sleep(0.25)
                session.cancel()
        except ExceptionGroup as errors:
            exc = errors.exceptions[0]
            self.trouble["imu"] = str(exc) if isinstance(exc, Refused) else "Head sensor unavailable"
            await asyncio.sleep(5)
        finally:
            self.imu = None
            self.samples.pop("imu", None)

    async def _return(self):
        """Back to the local network, which is quicker, once the duck answers there and nothing is lost by it."""
        while True:
            await asyncio.sleep(HOME)
            moving = any((part(self.state, "move") or {}).get("requested") or [])
            if not self.idle() or moving or self.games() or self.recorders:
                continue
            with contextlib.suppress(Exception):
                _, writer, _ = await at_home(self.config, 9443, 3, self.roads())
                writer.close()
                return

    async def connect(self, imu=False):
        from aiortc import RTCConfiguration, RTCPeerConnection, RTCSessionDescription
        from aiortc.sdp import candidate_from_sdp

        rpc = None
        if not imu:
            self.error = "Connecting to the robot"
        async with gateway(self.config, self.roads()) as signal:
            ready, ended = asyncio.Event(), asyncio.Event()
            pc = RTCPeerConnection(configuration=RTCConfiguration(iceServers=[]))
            tasks = set()

            def run(coro):
                task = asyncio.create_task(coro)
                tasks.add(task)
                task.add_done_callback(lambda _: ended.set())

            @pc.on("datachannel")
            def on_channel(channel):
                nonlocal rpc
                if channel.label != "control" or rpc is not None or ended.is_set():
                    return
                rpc = Rpc(self, channel, imu_only=imu)
                if not imu:
                    self.rpc = rpc
                channel.on("message", rpc.receive)
                channel.on("close", ended.set)
                channel.on("open", ready.set)
                if channel.readyState == "open":
                    ready.set()

            @pc.on("track")
            def on_track(track):
                if track.kind == "video":
                    run(self._discard(track) if imu else self._video(track))

            @pc.on("connectionstatechange")
            def on_state():
                if pc.connectionState in ("failed", "disconnected", "closed"):
                    ended.set()

            try:
                run(negotiate(signal, pc, RTCSessionDescription, candidate_from_sdp, run))
                async with asyncio.timeout(16):
                    while not ready.is_set() and not ended.is_set():
                        await asyncio.sleep(0.05)
                if ready.is_set() and not ended.is_set():
                    if imu:
                        status = await rpc.call("head_imu.stream", timeout=5)
                        self.sensors["imu"] = status
                        why = status.get("unavailable")
                        self.trouble["imu"] = HELPER if why and "robotd" in why else why
                    else:
                        self.away = signal.packets is not None
                        self.error = "Waiting for robot telemetry"
                        run(self._poll(rpc))
                        run(self._senses(rpc))
                        run(self._head_sensor())
                        if self.away:
                            run(self._return())
                    await ended.wait()
                for task in tasks:
                    if task.done() and not task.cancelled():
                        task.result()
                raise Refused("Robot channel closed")
            finally:
                ended.set()
                if rpc:
                    rpc.close()
                if not imu:
                    self.rpc = None
                    self.clear()
                for task in tasks:
                    task.cancel()
                await asyncio.gather(*tasks, return_exceptions=True)
                await pc.close()

    async def run(self):
        delay = 1
        while True:
            await self.wanted.wait()
            roads = self.roads()
            if not self.config.host and not (roads and roads.reaches(self.config.slug)):
                self.error = "Set up Wi-Fi in Care, then save the network address."
                await asyncio.sleep(1)
                continue
            started = time.monotonic()
            task = asyncio.create_task(self.connect())
            try:
                while self.wanted.is_set() and not task.done():
                    await asyncio.sleep(0.25)
                if task.done():
                    task.result()
            except Exception as exc:
                log.warning(
                    "Robot link interrupted (%s)", exc if isinstance(exc, Refused) else type(exc).__name__
                )
                self.error = str(exc) if isinstance(exc, Refused) else "Check the robot, LAN and setup code"
            finally:
                task.cancel()
                await asyncio.gather(task, return_exceptions=True)
                self.clear()
            if self.wanted.is_set():
                delay = 1 if time.monotonic() - started > 20 else min(12, delay * 2)
                await asyncio.sleep(delay)
            else:
                delay = 1
                self.error = "Awaiting a dashboard session"
