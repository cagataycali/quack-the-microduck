import asyncio
import base64
import contextlib
import io
import json
import secrets
import sys
import tempfile
import threading
import time
import traceback
from concurrent.futures import CancelledError
from dataclasses import replace
from pathlib import Path

import httpx
from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app import bluetooth, firmware, hub_sync, lane, server
from app.config import Config
from app.library import Library
from app.networks import Networks
from app.protocol import Device, Move, Refused
from app.sim import Simulator
from tests.hub import DatasetHub, FakeHub, rolls_over
from tests.offline import stay_here
from tests.robot_answers import answer, beside

output = threading.Lock()


def emit(**payload):
    with output:
        print(json.dumps(payload, separators=(",", ":")), flush=True)


def reply(client, req):
    try:
        response = client.request(
            req["method"],
            req["path"],
            headers=req["headers"],
            content=base64.b64decode(req["body"]),
            follow_redirects=False,
        )
        emit(
            id=req["id"],
            status=response.status_code,
            headers=dict(response.headers),
            body=base64.b64encode(response.content).decode(),
        )
    except Exception:
        traceback.print_exc(file=sys.stderr)
        emit(id=req["id"], error=req["path"] + " failed")


def locate(request):
    """Stands in for the finder's container: it knows the yellow marker in the test picture and nothing else. In the
    long list of everything it is a cup."""
    wanted = json.loads(request.content)["words"]
    if "broken" in wanted:
        return httpx.Response(500)
    name = next((word for word in ("marker", "cup") if word in wanted), None)
    box = {"label": name, "box": [213 / 480, 90 / 360, 267 / 480, 250 / 360], "score": None}
    return httpx.Response(200, json={"boxes": [box] if name else [], "took_ms": 5, "cut": False})


class LabDuck(Simulator):
    def __init__(self):
        self.lying = self.updating = False
        self.following = None
        super().__init__()
        self.wanted = asyncio.Event()
        self.camera_active = True
        from PIL import Image

        frame = Image.new("RGB", (480, 360), "#01465d")
        frame.paste("#208078", (0, 135, 480, 360))
        frame.paste("#efbf3c", (213, 90, 267, 250))
        output = io.BytesIO()
        frame.save(output, "JPEG")
        self.pattern = output.getvalue()
        from app.apriltags import detect
        from tests.tag_chart import CAMERA, chart

        self.chart = chart()
        self.readings = [detect(self.chart, CAMERA)] * 2 + [detect(chart(near_left=None), CAMERA)]
        self.pictures = 0
        self.asked = []
        self.learned = []
        self.bindings = answer("pad.bindings")
        self.slots = answer("robot.policies")["slots"]

    async def ask(self, method, params, timeout=5, shape=dict):
        self.asked.append([method, params])
        if method == "hello":
            return {"api_version": 79}
        if method == "media.stream":
            return {"streaming": False}
        if method == "pad.bind":
            entry = next(b for b in self.bindings["bindings"] if b["button"] == params["button"])
            entry.update(skill=params.get("skill", "roulade"), overridden="skill" in params)
        if method == "pad.bindings":
            return self.bindings
        if method == "robot.loadPolicy":
            for s in self.slots:
                if params.get("slot") in (s["slot"], None):
                    s["overridden"] = "path" in params
                    if s["overridden"]:
                        s["path"] = None if params["path"] == "none" else params["path"]
        if method == "robot.policies":
            own = answer(method)
            skills = own["skills"] + self.learned
            return {**own, "mode": self.policies["mode"], "slots": self.slots, "skills": skills}
        if method == "update.status" and self.updating:
            return [{**part, "phase": "installing"} for part in answer(method)]
        if method == "robot.enable" and params.get("on"):
            self.lying = False
        if method in ("map.wipe", "robot.setVolume"):
            return await super().ask(method, params, timeout, shape)
        return answer(method)

    async def aim(self, x, y, aspect):
        self.asked.append(["aim", [x, y, aspect]])
        return await super().aim(x, y, aspect)

    async def command(self, method, params):
        if method in ("robot.stop", "robot.follow"):
            self.asked.append([method, params])
        if method != "robot.follow":
            return await super().command(method, params)
        self.following = params if params["active"] else None
        return {"accepted": True}

    def tick(self, now, dt):
        super().tick(now, dt)
        if self.following:
            self.state["follow"] = {
                "camera": "looking at 8 Hz",
                "target": self.following.get("target") or "person",
                "target_m": [1.2, 0.1],
                "stop_m": 0.3,
                "seen": {"duck": 0, "person": 1},
                "head": True,
                "walk": bool(self.following.get("walk")),
            }
        else:
            self.state.pop("follow", None)
        self.state["frames"] = beside(self.state["frames"]["tof"])
        self.state["velocities"] = [0.1] * 15
        self.state["currents_ma"] = [35] * 15
        self.state["ducks"] = [
            {"id": 0x3D2A, "rssi": -55, "age_ms": 40, "singing": True},
            {"id": 0x1F, "rssi": -84, "age_ms": 900},
        ]
        if self.lying:
            self.state["safety"] = {**self.state["safety"], "fallen": True, "gravity": [-1, 0, 0]}
        self.sights["duck"] = (now, [{"label": "duck", "box": [0.1, 0.4, 0.3, 0.9], "score": 0.81}])
        self.pad = {
            "name": "Pad",
            "held": ["BTN_SOUTH", "BTN_TL"],
            "axes": {"ABS_X": 900},
            "last": "BTN_TL",
        }
        # With the tags on it is a slow camera, and every third picture misses one of them.
        tags = self.watched("apriltags")
        if getattr(self, "camera_active", False) and now - self.frame_time > (0.3 if tags else 0.1):
            self.frame = bytes(bytearray(self.chart if tags else self.pattern))
            self.frame_time = time.monotonic()
            self.pictures += 1
            reading = self.readings[self.pictures % 3]
            self.tagged = (self.frame_time, self.frame, reading) if tags else None


class NoDuck(Device):
    """A real duck that cannot be used: lost.local does not answer, stranger.local has another code."""

    hosts = ("lost.local", "stranger.local")

    def __init__(self):
        super().__init__()
        self.wanted = asyncio.Event()

    async def run(self):
        self.error = "Check the robot, LAN and setup code"
        await asyncio.Event().wait()


async def reach(self):
    if self.cfg.host == "stranger.local":
        raise Refused("Cannot authenticate the Wi-Fi link. Check the address and setup code.")
    return False


class LabLink(bluetooth.Link):
    device = None
    on = False

    def ready(self):
        return (True, "") if self.on else super().ready()

    async def call(self, method, params, timeout):
        if not self.on:
            return await super().call(method, params, timeout)
        self.device.asked.append([method, params])
        if method == "robot.setMode":
            self.device.policies.update(params)
        if method == "update.apply":
            self.device.update_progress({"component": "daemon", "phase": "checking", "percent": 10})
            if params["options"]["dry_run"]:
                return {"outcome": "dry_run_passed", "candidate": "1.5.0"}
            return answer("update.rollback")
        if method == "net.status":
            return answer(method)
        if method == "photo.get":
            return {
                "data": base64.b64encode(self.device.pattern).decode(),
                "total": len(self.device.pattern),
            }
        return answer(method)


class LabNetworks(Networks):
    """The program on the duck that keeps its Wi-Fi networks. What it was asked is among the robot's calls."""

    device = None
    on = False

    def __init__(self, fleet):
        super().__init__(fleet)
        self.rows = [
            {"ssid": "Pond", "connected": True, "signal": 71},
            {"ssid": "Ada’s phone", "connected": False, "signal": None},
        ]

    def connected(self, control):
        return self.on

    async def ask(self, control, what, params, wait):
        self.device.asked.append(["wifi." + what, params])
        names = [row["ssid"] for row in self.rows]
        if what == "save" and params["ssid"] not in names:
            self.rows.append({"ssid": params["ssid"], "connected": False, "signal": 40})
        elif what == "order":
            self.rows.sort(key=lambda row: params["order"].index(row["ssid"]))
        elif what == "forget":
            self.rows = [row for row in self.rows if row["ssid"] != params["ssid"]]
        return {"networks": self.rows, **({"started": True} if what == "use" else {})}


def forward(ws, key):
    try:
        while True:
            packet = ws.receive()
            if packet["type"] == "websocket.close":
                break
            if packet.get("bytes"):
                emit(socket=key, data=base64.b64encode(packet["bytes"]).decode())
            else:
                emit(socket=key, message=packet["text"])
    except Exception:
        pass
    finally:
        emit(socket=key, closed=True)


ROLLING = "other/microduck-chirp"
rehearse = Library.run


async def roll(self, job):
    """Physics as always, but the duck lies on its back halfway through one of the moves."""
    run = await rehearse(self, job)
    return rolls_over(run) if ROLLING.replace("/", "--") in job["policy"] else run


def serve(cfg, telegram=None, lab=False):
    sockets = {}
    device = LabDuck() if cfg.mode == "robot" else Simulator()
    server.Hardware = lambda own, roads: NoDuck() if own.host in NoDuck.hosts else LabDuck()
    lane.Lane.connect = reach
    hub = FakeHub()
    Library.run = roll
    app = server.create_app(cfg, device, hub, httpx.MockTransport(locate) if lab else None)
    if "--live" in sys.argv:
        from app import astra

        async def react(choice, clip, expressions, previous, duck, **_):
            assert astra.supported(choice) and choice.tier == "fast"
            assert clip.metadata()["width"] > 100 and len(clip.frames) == astra.SAMPLES
            assert len(clip.audio) == astra.RATE * astra.SECONDS * 2 and any(clip.audio)
            assert "curious" in expressions and "devastated" not in expressions
            await asyncio.sleep(0.3)
            turns = sum(r["kind"] == "thought" for r in previous)
            if not turns:
                store = app.state.fleet.store
                store.add("Ada", "user", "Can Duck say hello?", "telegram")
                store.add("agent", "reply", "I see a wave.", "voice")
            else:
                assert any(r["text"] == "Hi there!" for r in previous) or turns >= 3
            if turns == 1:
                # What a Thinker that lives on its own does: it watches, and then it goes and looks.
                thinker = app.state.agents.worker("duck").subject
                quiet = thinker.begin(picture=clip.frames[-1])
                quiet.turn.reason("**Looking around**\n\nNobody is at the table.")
                thinker.end(quiet, "Wait for their hand.")
                busy = thinker.begin(picture=clip.frames[-1])
                busy.turn.reason("**Finding the sock**\n\nSomething blue lies there.")
                busy.did("look", "Turned 20° to the left", '{"yaw": 20}')
                busy.did("voice_say", "Aha, a sock!")
                thinker.end(busy, "Go and get it.")
            reaction = astra.Reaction(
                expression="curious" if not turns else "yes",
                message=["Hi there!", "Hello again!", "A nod for you."][min(turns, 2)],
            )
            reaction._tier = "Fast"
            reaction._why = "**Watching the hand**\n\nSomebody waves at me, so I answer with my head."
            return reaction, len(clip.frames)

        astra.react = react
    if lab:
        LabLink.device, bluetooth.Link = device, LabLink
        LabNetworks.device, firmware.Networks = device, LabNetworks
        device.known["chirp"] = Move(
            "Chirp", 0.4, source=f"{ROLLING}#policy.onnx@{hub.sha(ROLLING)}", trusted=True, tipped=True
        )
        device.learned.append("chirp")
        from strands import models

        from app.agent import LocalCommands

        models.BedrockModel = lambda **kwargs: LocalCommands(app.state.fleet)
        if "--chat" in sys.argv:
            from app import agent

            class VisualAgent:
                async def stream_async(self, prompt):
                    if prompt[0]["text"].startswith("## Rehearsal"):
                        yield {"data": "🐥 **All four ducks learned Happy Hop"}
                        yield {"data": " and completed a synchronized jump in simulation!**\n\n"}
                        for heart, duck in zip("🤍🩵💜🩶", ("Cream", "Sky", "Lavender", "Graphite")):
                            yield {"data": f"- {heart} {duck} — ✅\n"}
                        yield {
                            "data": "\nEach duck reached 2 cm off the ground during rehearsal and landed upright.\n\nThey can now hop whenever you ask! 🎉"
                        }
                        return
                    image = {"format": "jpeg", "source": {"bytes": device.pattern}}
                    use = {
                        "toolUseId": "see",
                        "name": "duck_camera",
                        "input": {"name": "Duck", "frame": {"image": image}},
                    }
                    yield {"message": {"role": "assistant", "content": [{"toolUse": use}]}}
                    result = {
                        "toolUseId": "see",
                        "status": "success",
                        "content": [
                            {"text": "**One** fresh frame"},
                            {"text": "Duck · now"},
                            {"image": image},
                        ],
                    }
                    yield {"message": {"role": "user", "content": [{"toolResult": result}]}}
                    yield {
                        "data": "## Camera check\n\n**One** marker at `center`.\n\n| Zone | Color | Notes | Visible |\n|---|---|---|---|\n| Center | Gold | Clear &amp; bright<br>Stable | Yes |\n\n"
                    }
                    yield {
                        "data": "> In view\n\n```python\nprint('ok')\n```\n[Docs](https://example.com) [bad](javascript:alert(1)) <script>alert(2)</script> ![bad](https://example.com/x)"
                    }

            async def visual(*args, **kwargs):
                return VisualAgent()

            agent.build_agent = visual
    with TestClient(app, base_url=cfg.origin, client=("127.0.0.1", 40123)) as client:
        emit(origin=cfg.origin, owner=cfg.owner, start=app.state.sign_in() if cfg.local else "")
        for line in sys.stdin:
            req = json.loads(line)
            try:
                action = req["action"]
                key = req.get("key", "")
                client.cookies.clear()
                if action == "http":
                    if req["path"] == "/api/chat/stream":
                        # An answer lasts as long as the duck walks, and meanwhile people press other things.
                        threading.Thread(target=reply, args=(client, req), daemon=True).start()
                    else:
                        reply(client, req)
                elif action == "connect":
                    conn = client.websocket_connect(
                        cfg.origin.replace("http", "ws", 1) + req["path"],
                        headers={"origin": cfg.origin, "cookie": req["cookies"]},
                    )
                    ws = conn.__enter__()
                    sockets[key] = (conn, ws)
                    threading.Thread(target=forward, args=(ws, key), daemon=True).start()
                elif action == "send" and key in sockets:
                    if "data" in req:
                        sockets[key][1].send_bytes(base64.b64decode(req["data"]))
                    else:
                        sockets[key][1].send_text(req["message"])
                elif action == "close" and key in sockets:
                    with contextlib.suppress(CancelledError):
                        sockets.pop(key)[0].__exit__(None, None, None)
                elif action == "exit":
                    break
                elif action == "camera":
                    device.camera_active = req["active"]
                    if not req["active"]:
                        device.frame_time = 0
                    emit(id=req["id"])
                elif action == "fall":
                    device.lying = True
                    emit(id=req["id"])
                elif action == "real":
                    # Still the simulator behind it, with the rules of a real duck. Nobody has switched its motion on yet.
                    control = app.state.fleet.get(req["duck"])
                    control.device.wanted = asyncio.Event()
                    real = dict(
                        mode="robot",
                        host="duck.local",
                        robot_id="duck-ab12",
                        setup="md1:duck-ab12:" + "ab" * 32,
                        allow_motion=True,
                    )
                    simulated = dict(mode="sim", allow_motion=False)
                    control.cfg = replace(control.cfg, **(real if req["on"] else simulated))
                    control.sim, control.off = not req["on"], req["on"]
                    emit(id=req["id"])
                elif action == "tag":
                    scans, control = app.state.agents.scans, app.state.fleet.get(req["duck"])
                    client.portal.call(scans.heard, control, req["line"])
                    emit(id=req["id"])
                elif action == "updating":
                    device.updating = req["on"]
                    emit(id=req["id"])
                elif action == "suggest":
                    client.portal.call(app.state.fleet.store.put_chips, req["duck"], req["chips"])
                    emit(id=req["id"])
                elif action == "bluetooth":
                    LabLink.on = req["on"]
                    emit(id=req["id"])
                elif action == "networks":
                    LabNetworks.on = req["on"]
                    device.away = req["away"]
                    emit(id=req["id"])
                elif action == "asked":
                    emit(id=req["id"], calls=device.asked)
                    device.asked = []
                elif action == "telegram":
                    telegram.message(**req["message"])
                    emit(id=req["id"])
                elif action == "state":
                    emit(id=req["id"], state=app.state.fleet.get(req.get("duck", "")).state())
            except Exception:
                traceback.print_exc(file=sys.stderr)
                emit(id=req.get("id"), error=action + " failed")
        for conn, _ in sockets.values():
            with contextlib.suppress(CancelledError):
                conn.__exit__(None, None, None)


if __name__ == "__main__":
    stay_here()
    dataset = DatasetHub()
    hub_sync.client = lambda token: dataset
    lab = "--lab" in sys.argv
    # As `make start` runs it: on this computer alone, with a simulated duck and a link that signs in.
    local = not lab and "--owner" not in sys.argv
    telegram = None
    if "--owner" in sys.argv:
        from app import providers

        async def listed(choice):
            return ["claude-haiku-5-5", "claude-opus-5-5"]

        providers.fetch_models = listed
        import strands.bidi.models.openai.realtime as realtime

        from tests.standins import FakeSpeech, FakeTelegram, chirp_reply

        async def connect(url, additional_headers):
            return FakeSpeech(chirp_reply)

        realtime.websockets.connect = connect
        telegram = FakeTelegram()
    with tempfile.TemporaryDirectory(prefix="duck-browser-") as root:
        options = (
            dict(
                mode="robot",
                robot_id="test",
                setup="md1:test:" + secrets.token_hex(32),
                host="invalid.test",
                allow_motion=True,
                model="test-vision",
            )
            if lab
            else {}
        )
        serve(
            Config(
                "duck",
                "Test fixture" if lab else "Duck",
                "http://127.0.0.1:8098" if local else "https://duck.example.com",
                Path(root),
                owner=secrets.token_urlsafe(),
                vision="locate-anything" if lab else "yolox",
                **options,
            ),
            telegram,
            lab,
        )
