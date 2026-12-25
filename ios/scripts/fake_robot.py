#!/usr/bin/env python3
"""A pretend real duck behind a real dashboard, for the screens of Care and Runs that a simulated duck cannot show.

    scripts/fake_robot.py <port> [--bluetooth] [--trouble] [--offline] [--empty] [--fast]
    scripts/fake_robot.py <port> stop

It runs the server of the repository (or $DUCK_THE_MINI) on 127.0.0.1 with its LabDuck, the robot stand-in of its
own browser tests, and answers of the robot's firmware that remember what was changed. Data goes to a temporary folder.
Then look at it with

    scripts/shot.sh care shots -- -demo NO -dashboard http://127.0.0.1:<port> -token fake-robot-key

--bluetooth  management goes over Bluetooth, --trouble  things need attention, --offline  the duck does not answer,
--empty  no recorded runs, --fast  updates and sign-in take seconds, for tests.

It cannot reach a real duck or a paid model: every connection that leaves this Mac's loopback is refused inside the
process, and it starts without the environment's keys and in a home folder of its own.
"""

import os
import signal
import subprocess
import sys
import tempfile
import time
import urllib.request
from pathlib import Path

MINI = Path(os.environ.get("DUCK_THE_MINI") or Path(__file__).resolve().parents[2])
TOKEN = "fake-robot-key"


def launch(port, flags):
    folder = Path(tempfile.gettempdir()) / f"quack-fake-{port}"
    folder.mkdir(exist_ok=True)
    pid, address = folder / "pid", f"http://127.0.0.1:{port}"
    if pid.exists():
        try:
            os.kill(int(pid.read_text()), signal.SIGTERM)
            time.sleep(1)
        except (OSError, ValueError):
            pass
        pid.unlink(missing_ok=True)
    if "stop" in flags:
        print("stopped")
        return 0
    home = Path(tempfile.mkdtemp(prefix="run-", dir=folder))
    with (folder / "log").open("w") as log:
        process = subprocess.Popen(
            [MINI / ".venv/bin/python", "-B", Path(__file__).resolve(), str(port), "--serve", *flags],
            cwd=home,
            env={"PATH": "/usr/bin:/bin", "HOME": str(home), "TMPDIR": str(home), "DUCK_THE_MINI": str(MINI)},
            stdout=log,
            stderr=log,
            start_new_session=True,
        )
    pid.write_text(str(process.pid))
    for _ in range(80):
        time.sleep(0.25)
        try:
            urllib.request.urlopen(address + "/api/health", timeout=1).read()
        except OSError:
            if process.poll() is not None:
                break
            continue
        if (home / "ready").exists():
            print(f"runs: {address}  token: {TOKEN}  log: {folder / 'log'}")
            return 0
    print((folder / "log").read_text()[-2000:])
    return 1


def fence():
    """Refuses every connection that would leave this Mac."""
    import socket

    def local(address):
        return not isinstance(address, tuple) or address[0] in ("127.0.0.1", "::1", "localhost", "", None)

    for name in ("connect", "connect_ex", "sendto"):
        real = getattr(socket.socket, name)

        def guarded(self, *args, _real=real):
            if not local(args[-1]):
                raise ConnectionRefusedError("The pretend robot stays on this Mac")
            return _real(self, *args)

        setattr(socket.socket, name, guarded)
    look = socket.getaddrinfo

    def lookup(host, *args, **kwargs):
        if not local((host,)):
            raise socket.gaierror("The pretend robot stays on this Mac")
        return look(host, *args, **kwargs)

    socket.getaddrinfo = lookup


def serve(port, flags):
    fence()
    sys.path.insert(0, str(MINI))
    import asyncio
    import base64
    import io
    import json
    import math
    import random
    import secrets
    import shutil
    import sqlite3
    from fractions import Fraction

    import httpx
    import uvicorn
    from PIL import Image, ImageDraw
    from strands import models
    from websockets.asyncio.client import connect

    from app import firmware, hub_sync, phones, server
    from app.agent import LocalCommands
    from app.config import Config
    from app.fleet import DuckForm
    from app.protocol import Refused
    from tests.browser_bridge import LabDuck
    from tests.hub import DatasetHub, FakeHub
    from tests.robot_answers import IDS, PAD, answer

    home, trouble = Path.cwd(), "--trouble" in flags
    link = "bluetooth" if "--bluetooth" in flags else "wifi"
    pace = 0.05 if "--fast" in flags else 1
    now = time.time()

    def scene(seed, size=(1280, 960)):
        """A room as a duck might photograph it."""
        dice, (w, h) = random.Random(seed), size
        wall, floor = dice.choice([("#cfe3dd", "#b58a5c"), ("#e9dcc6", "#7c8f86"), ("#b9cbe0", "#a9764f")])
        image = Image.new("RGB", size, wall)
        draw = ImageDraw.Draw(image)
        draw.rectangle((0, h * 0.58, w, h), fill=floor)
        for _ in range(3):
            x, tall = dice.random() * w, h * (0.15 + dice.random() * 0.3)
            draw.rounded_rectangle((x, h * 0.6 - tall, x + w * 0.2, h * 0.6), 18, fill=dice.choice(["#5b6f7d", "#8c5a48", "#4d7a63"]))
        x, r = w * (0.25 + dice.random() * 0.5), h * 0.07
        draw.ellipse((x - r, h * 0.78 - r, x + r, h * 0.78 + r), fill="#7a4fc0")
        out = io.BytesIO()
        image.save(out, "JPEG", quality=86)
        return out.getvalue()

    book = answer("robot.vetbook")
    book["opened"] = now - 86400 * 40
    book["life"] |= {"skills": {"kick": 33, "roulade": 12, "ground-pick": 6}, "in_hands_s": 4000.0}
    book["life"]["tallies"] |= {"beak_flaps": 2140.0, "flashlight_s": 1300.0, "surface_m2": 46.0, "video_s": 9200.0}
    book["life"]["highs"] |= {"peak_current_a": 2.4, "walk_streak_m": 212.0, "spin_dps": 71.0, "tilt_survived_deg": 24.0, "on_one_charge_s": 6100.0, "farthest_mm": 3900.0}
    book["life"]["lows"] = {"closest_mm": 31.0}
    book["motors"][3]["retired"] = [{"installed": now - 86400 * 40, "removed": now - 86400 * 9, "wear": {"torqued_s": 51000.0, "travel_rad": 9100.0, "hottest_c": 66.0, "trips": {"overheat": 3}}}]
    for motor in book["motors"]:
        motor["installed"] = now - 86400 * 40
        motor["wear"]["travel_rad"] = 1500 + 900 * ((motor["id"] * 7) % 9)
    book["events"] = [
        {"at": now - 86400 * 40, "kind": "opened", "text": "Book opened"},
        *({"at": now - 86400 * (36 - 2 * i), "kind": kind, "text": text} for i, (kind, text) in enumerate([
            ("update", "Now runs 1.3.2"), ("fall", "Fell to the left while walking"), ("charge", "Charged to 100%"),
            ("record", "Longest walk without a fall: 212 m"), ("fall", "Fell forward while turning"), ("motor", "Left knee cut out: overheat"),
            ("charge", "Charged to 98%"), ("motor", "Left knee was replaced"), ("update", "Now runs 1.4.0"), ("fall", "Fell backward"),
            ("record", "Top speed 0.31 m/s"), ("charge", "Charged to 100%"), ("pickup", "Carried for 4 minutes"),
        ])),
        {"at": now - 3600, "kind": "note", "text": "New left foot"},
    ]

    memory = {
        "hello": {"api_version": 79, "daemon_version": "1.4.0", "robot": "microduck", "hardware": "beta", "accepted": True},
        "robot.vetbook": book,
        "robot.health": answer("robot.health") | {"goal_pwm": 885, "imu": {"ready": True, "stale_blocks": 0, "consecutive_stale_blocks": 0}, "cpu_throttle": {"level": 0, "max_level": 4, "khz": 1_800_000, "max_khz": 1_800_000}},
        "system.services": [
            {"unit": f"{name}.service", "state": state, "identity": {"version": "1.4.0"}}
            for name, state in {"robotd": "active", "mediad": "active", "configd": "active", "updaterd": "active", "btd": "active", "padd": "active",
                                "tofd": "active", "nfcd": "active", "mapd": "failed" if trouble else "active", "autod": "inactive", "netpadd": "absent"}.items()
        ],
        "update.log": [row | {"at": now - 86400 * (4 + 9 * i)} for i, row in enumerate(answer("update.log"))],
        "photo.list": {"photos": [{"name": f"duck-{n}", "bytes": len(scene(n)), "taken_s": now - 86400 * 1.3 * n - 900} for n in range(1, 9)]},
        **{name: answer(name) for name in ("system.info", "net.status", "net.scan", "account.status", "telemetry.status", "pad.status", "policy.check",
                                           "update.status", "update.listInstalled", "os.status", "robot.skills")},
    }
    memory["net.scan"]["networks"] += [
        {"ssid": "Pond 5G", "signal": 62, "security": "wpa_psk", "saved": True},
        {"ssid": "Neighbours", "signal": 23, "security": "wpa_psk", "saved": False},
    ]
    memory["update.status"][0]["last_checked"] = now - 600
    detectors = {name: answer("detector.check") for name in ("duck", "person")}
    detectors["person"] |= {"installed": "v2"}
    if trouble:
        memory["robot.health"] |= {"healthy": False, "reason": "The left knee is too hot", "battery": {"volts": 7.0, "percent": 13},
                                   "motors": {"hottest": "left_knee", "max_c": 68.0, "mean_c": 44.0},
                                   "cpu_throttle": {"level": 2, "max_level": 4, "khz": 1_200_000, "max_khz": 1_800_000}}
    else:
        memory["os.status"]["available"] = None

    class Robot(LabDuck):
        """The LabDuck, with firmware that remembers, a moving camera picture and the sensors of a real one."""

        shown = 0.0

        def __init__(self):
            super().__init__()
            self.version = memory["hello"]
            self.health = memory["robot.health"]
            self.policies["skills"] = ["roulade", "kick", "hop"]
            self.slots[1]["error"] = "Expected 61 inputs, found 58" if trouble else None
            if trouble:
                self.lying = True

        def online(self):
            return "--offline" not in flags and super().online()

        async def ask(self, method, params, timeout=5, shape=dict):
            await asyncio.sleep(0.15)
            said = self.firmware(method, params)
            return said if said is not None else await super().ask(method, params, timeout, shape)

        def firmware(self, method, params):
            info, login = memory["system.info"], memory["account.status"]
            if method == "system.setName":
                info["name"] = params["name"]
            elif method == "system.setLooks":
                info["looks"] = dict(params)
            elif method == "account.login":
                login["login"] = answer(method)
                asyncio.get_running_loop().call_later(12 * pace, lambda: login.update(answer("account.status")))
                return login["login"]
            elif method == "account.logout":
                login["account"] = None
            elif method == "telemetry.set":
                memory["telemetry.status"] = {"enabled": params["enabled"], "active": params["enabled"]}
                return memory["telemetry.status"]
            elif method == "pad.forget":
                memory["pad.status"]["pads"] = []
            elif method == "policy.install":
                memory["policy.check"]["installed"] = params.get("version", "v4")
            elif method == "detector.check":
                return detectors[params["detector"]]
            elif method == "detector.install":
                detectors[params["detector"]]["installed"] = params.get("version", "v2")
            elif method == "robot.setSkill":
                row = next(s for s in memory["robot.skills"]["skills"] if s["name"] == params["name"])
                row.update(params, overridden=True)
            elif method == "robot.removeSkill":
                memory["robot.skills"]["skills"] = [s for s in memory["robot.skills"]["skills"] if s["name"] != params["name"]]
            elif method == "policy.search":
                return {"models": [{"id": "pollen-robotics/microduck-policies", "description": "The official set", "origin": "official", "likes": 41, "downloads": 5300}]}
            elif method == "policy.fetch":
                return {"commit": params["revision"], "path": f"/var/lib/robot/policies/{params['repo']}/{params['revision']}/{params['file']}"}
            elif method == "os.check":
                memory["os.status"]["available"] = answer("os.status")["available"]
                return memory["os.status"]
            elif method == "os.set":
                memory["os.status"].update(params)
                return memory["os.status"]
            elif method == "os.apply":
                asyncio.get_running_loop().create_task(self.system_update(params.get("build")))
            elif method == "system.logs":
                return self.logs(params)
            elif method == "robot.enable":
                self.policies |= {"enabled": params["on"], "homed": True}
            return memory.get(method)

        async def system_update(self, build):
            state = memory["os.status"]
            for percent in range(0, 101, 4):
                state.update(phase="downloading", progress=percent)
                await asyncio.sleep(0.8 * pace)
            state.update(phase="writing", progress=100)
            await asyncio.sleep(5 * pace)
            state.update(phase="idle", progress=0, installed_build=build, slot="B", last_result="installed " + str(build))

        def logs(self, params):
            unit = params["unit"].removesuffix(".service")
            stamp = time.strftime("%b %d %H:%M", time.localtime(now - 86400 * -params["boot"]))
            words = ["loop 50.0 Hz, 0 late", "policy walk loaded", "client connected", "imu ready", "battery 7.9 V"]
            if unit == "mapd":
                words = ["waiting for depth frames", "tofd did not answer in 5 s", "exited with status 1"]
            return {"unit": params["unit"], "truncated": True, "lines": [f"{stamp}:{i % 60:02} {unit}[412]: {words[i % len(words)]}" for i in range(params["lines"])]}

        def tick(self, moment, dt):
            super().tick(moment, dt)
            t = moment - self.start
            sway = 0.04 * math.sin(t * 5) if any(self.twist.values()) else 0.004 * math.sin(t)
            self.state |= {
                "imu": {"gyro": [sway, 0.02, 0.0], "quat": [1.0, sway / 2, 0.0, 0.0]},
                "odom": {"position": [*self.pose[:2], 0.12], "yaw": self.pose[2]},
                "hearing": {"noises": int(t / 9), "voices": int(t / 21)},
                "impact_guard": [0] * 15,
                "frames": {"camera": {"pos": [0.05, 0.0, 0.21], "quat": [1.0, 0.0, 0.0, 0.0]}, "tof": {"pos": [0.06, 0.0, 0.2], "quat": [1.0, 0.0, 0.0, 0.0]}},
                "currents_ma": [round(60 + 40 * abs(math.sin(t * 4 + i))) for i in range(15)],
            }
            self.imu = {"accel": [0.0, 0.1, 9.8], "gyro": [round(sway, 4), 0.0, 0.0]}
            self.samples["imu"] = self.samples["pad"] = moment
            if moment - self.shown > 1 / 12:
                self.shown = moment
                self.film(moment, t)

        def film(self, moment, t):
            """The camera's picture, and the same for a run's video."""
            import av

            image = Image.new("RGB", (480, 360), "#cfe3dd")
            draw = ImageDraw.Draw(image)
            shift = -self.head["head_yaw"] * 200 + 30 * math.sin(t / 3)
            draw.rectangle((0, 215, 480, 360), fill="#b58a5c")
            draw.rounded_rectangle((90 + shift, 90, 190 + shift, 222), 10, fill="#5b6f7d")
            draw.rounded_rectangle((330 + shift, 120, 420 + shift, 222), 10, fill="#4d7a63")
            draw.ellipse((225 + shift, 250, 265 + shift, 290), fill="#7a4fc0")
            out = io.BytesIO()
            image.save(out, "JPEG", quality=80)
            self.pattern = out.getvalue()
            for record in tuple(self.recorders):
                frame = av.VideoFrame.from_image(image)
                frame.pts, frame.time_base = round(t * 1000), Fraction(1, 1000)
                record(moment, frame)

    class Manager:
        """The robot's management link. The real one opens Wi-Fi or Bluetooth; this one stays in memory."""

        def __init__(self, cfg, scanning, notify, roads):
            self.notify = notify
            self.lock = asyncio.Lock()

        async def status(self):
            return link, ""

        async def close(self):
            pass

        async def call(self, method, params, timeout):
            async with self.lock:
                await asyncio.sleep((0.4 if link == "wifi" else 1.2) * pace)
                return await self.answer(method, params)

        async def answer(self, method, params):
            photos = memory["photo.list"]["photos"]
            if method == "update.apply":
                return await self.update(params)
            if method == "update.select":
                self.runs(params["version"])
                return {"outcome": "applied", "from": "1.4.0", "to": params["version"]}
            if method == "photo.get":
                data = scene(int(params["name"].split("-")[1]), (320, 240) if params["preview"] else (1280, 960))
                return {"name": params["name"], "offset": 0, "total": len(data), "data": base64.b64encode(data).decode()}
            if method == "photo.delete":
                memory["photo.list"]["photos"] = [p for p in photos if p["name"] != params["name"]]
            if method == "net.connect":
                if params.get("psk") == "wrong":
                    return {"outcome": "failed", "reason": "bad_key"}
                memory["net.status"]["ssid"] = params["ssid"]
            if method == "net.forget":
                for row in memory["net.scan"]["networks"]:
                    row["saved"] = row["saved"] and row["ssid"] != params["ssid"]
            if method == "pad.pair":
                memory["pad.status"]["pads"] = [PAD]
            if method == "robot.vetbookNote":
                book["events"].append({"at": time.time(), "kind": "note", "text": params["text"]})
            if method == "robot.setMode":
                robot.policies["mode"] = params["mode"]
            if method.startswith("nfc."):
                await asyncio.sleep(2 * pace)
            return memory.get(method) or (robot.firmware(method, params) or answer(method))

        def runs(self, version):
            memory["update.status"][0]["installed"] = version
            rows = memory["update.listInstalled"]
            if all(row["version"] != version for row in rows):
                rows.insert(0, {"version": version, "active": True, "golden": False})
            for row in rows:
                row["active"] = row["version"] == version

        async def update(self, params):
            version, dry = params["target"]["exact"] if isinstance(params["target"], dict) else "1.5.0", params["options"]["dry_run"]
            steps = [("checking", 0, 4), ("downloading", 0, 100), ("verifying", 100, 100)] + ([] if dry else [("installing", 0, 100), ("restarting", 100, 100)])
            for phase, start, end in steps:
                for percent in range(start, end + 1, 5):
                    self.notify({"component": params["component"], "phase": phase, "percent": percent, "detail": f"daemon {version}"})
                    await asyncio.sleep(0.6 * pace)
            if dry:
                return {"outcome": "dry_run_passed", "candidate": version}
            before = memory["update.status"][0]["installed"]
            self.runs(version)
            memory["update.log"].insert(0, {"at": time.time(), "component": "daemon", "from": before, "to": version, "outcome": {"kind": "success"}, "run": 7})
            return {"outcome": "applied", "from": before, "to": version}

    class Microphone:
        """The duck's audio bridge while a run records: a soft tune."""

        def __init__(self):
            self.jobs = {}

        async def hear(self, tap):
            async def play():
                at = 0
                while True:
                    note = [523, 587, 659, 784][at // 8000 % 4]
                    tone = (round(6000 * math.sin(2 * math.pi * note * (at + i) / 16000)) for i in range(1600))
                    tap(16000, b"".join(v.to_bytes(2, "little", signed=True) for v in tone))
                    at += 1600
                    await asyncio.sleep(0.1)

            self.jobs[tap] = asyncio.create_task(play())

        async def unhear(self, tap):
            if job := self.jobs.pop(tap, None):
                job.cancel()

    robot = Robot()
    firmware.Management = Manager
    dataset = DatasetHub()
    hub_sync.client = lambda token: dataset
    server.Hardware = lambda own, roads: robot
    models.BedrockModel = lambda **kwargs: LocalCommands(app.state.fleet)
    origin = f"http://127.0.0.1:{port}"
    cfg = Config("duck", "Duck", origin, home / "data", mode="robot", robot_id="test", setup="md1:test:" + secrets.token_hex(32),
                 host="invalid.test", owner=secrets.token_urlsafe(32), allow_motion=True, model="test-vision", receiver="wss://frames.invalid.test/video")
    app = server.create_app(cfg, robot, FakeHub())

    async def seed():
        """Records a few runs through the front door, then spreads copies of them over the last days."""
        headers = {"Authorization": "Bearer " + TOKEN}
        async with connect(f"ws://127.0.0.1:{port}/ws", additional_headers=headers) as ws, httpx.AsyncClient(headers=headers, timeout=60) as http:
            state = {}

            async def listen():
                async for raw in ws:
                    packet = json.loads(raw)
                    if packet["type"] == "state":
                        state.update(packet)

            ear = asyncio.create_task(listen())

            async def say(action, wait=3.0, **params):
                await asyncio.sleep(0.4)
                control = state["ducks"]["duck"]["control"]
                await ws.send(json.dumps({"action": action, "id": action, "to": {"duck": [control["epoch"], control["stamp"]]}, **params}))
                await asyncio.sleep(wait)

            await asyncio.sleep(1)
            await say("arm", 1.0, keep=True)
            await say("combo", 9.5, steps=["walk forward 1.5", "turn left 60 degrees", "walk forward 1", "chirp", "look left"])
            await http.post(origin + "/api/chat", json={"message": "Duck, walk forward 1, then look right, then chirp", "peer": state["peer"]})
            await asyncio.sleep(6)
            await say("play", 6.0, name="ball", on=True)
            await say("play", 2.5, on=False)
            await http.post(origin + "/api/control/stop", json={"ducks": [], "source": "button", "release": True})
            ear.cancel()
        await asyncio.sleep(1)
        with sqlite3.connect(cfg.folder / "runs.db") as db:
            db.row_factory = sqlite3.Row
            real = db.execute("SELECT * FROM runs ORDER BY ts").fetchall()
            for row in real:
                if row["source"] != "manual" and (event := db.execute("SELECT rowid, data FROM events WHERE run=?", (row["id"],)).fetchone()):
                    said = {"thought": "The way ahead is clear for more than a metre, so I walk first and then look around.",
                            "reasoning": "The depth grid shows nothing closer than 1.4 m. Looking right after the walk shows the shelf."}
                    db.execute("UPDATE events SET data=? WHERE rowid=?", (json.dumps(json.loads(event["data"]) | said), event["rowid"]))
            if not real:
                # A duck in trouble refuses to move, so it recorded nothing to copy.
                print("no runs were recorded", flush=True)
                return
            dice = random.Random(4)
            notes = {"success": "Clean walk, landed the turn.", "partial": "Stopped a little early.", "failure": "Bumped into the shelf."}
            for n in range(27):
                row = dict(real[n % len(real)])
                old, new, outcome = row["id"], secrets.token_hex(12), dice.choice(["success", "success", "partial", "failure", "unrated"])
                row |= {"id": new, "ts": now - 3600 * (5 + n * 4.7), "outcome": outcome, "note": notes.get(outcome, ""), "duck": "sky" if n % 4 == 3 else "duck"}
                if row["duck"] == "sky":
                    row |= {"mode": "sim", "footage": "{}", "images": 0}
                if row["source"] == "manual" and n % 5 == 0:
                    row |= {"source": dice.choice(["guest", "thinker", "voice"])}
                db.execute(f"INSERT INTO runs ({','.join(row)}) VALUES ({','.join('?' * len(row))})", tuple(row.values()))
                keep = "NULL" if row["duck"] == "sky" else "jpeg"
                db.execute(f"INSERT INTO samples SELECT ?, i, data, {keep} FROM samples WHERE run=?", (new, old))
                db.execute("INSERT INTO events SELECT ?, data FROM events WHERE run=? ORDER BY rowid", (new, old))
                for suffix in (".mp4", ".wav"):
                    source = cfg.folder / "footage" / (old + suffix)
                    if row["duck"] == "duck" and source.exists():
                        shutil.copy(source, source.with_name(new + suffix))
        db.close()

    async def run():
        web = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=port, loop="asyncio", access_log=False, proxy_headers=False, timeout_graceful_shutdown=2))
        job = asyncio.create_task(web.serve())
        while not web.started:
            if job.done():
                return await job
            await asyncio.sleep(0.05)
        app.state.gate.store.add_phone("fake", "Test phone", phones.digest(TOKEN))
        app.state.fleet.dataset.microphone = {"duck": Microphone()}.get
        await app.state.fleet.add(DuckForm(name="Sky", color="sky"))
        if "--empty" not in flags and "--offline" not in flags:
            lying, robot.lying = robot.lying, False
            (home / "ready").touch()
            await seed()
            robot.lying = lying
        (home / "ready").touch()
        print("ready", flush=True)
        await job

    asyncio.run(run())


if __name__ == "__main__":
    if len(sys.argv) < 2 or not sys.argv[1].isdigit() or not 1024 <= int(sys.argv[1]) <= 65535:
        sys.exit(__doc__)
    if "--serve" in sys.argv:
        serve(int(sys.argv[1]), sys.argv[3:])
    else:
        sys.exit(launch(int(sys.argv[1]), sys.argv[2:]))
