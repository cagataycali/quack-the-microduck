import asyncio
import json
import os
import shutil
import subprocess
import time
from dataclasses import replace
from pathlib import Path

from app.bluetooth import Link
from app.control import Command, Controller
from app.firmware import CALLS, RECOVERY
from app.hardware import Hardware
from app.library import Library, Policy
from app.moves import Moves
from app.protocol import API_VERSION, SOUNDS, TRACKS, Device, Rpc
from app.sim import Simulator
from tests.conftest import run_async_live
from tests.robot_answers import ANSWERS
from tests.test_firmware import ANY_PARAMS

SERDE = 'serde = { version = "1", features = ["derive"] }\nserde_json = "1"\n'
MANIFEST = f"""
[package]
name = "duck-contract"
version = "0.1.0"
edition = "2024"
default-run = "packets"

[lib]
name = "duck_ipc_proto"

[[bin]]
name = "packets"
path = "src/main.rs"

[[bin]]
name = "robot"
path = "src/robot.rs"

[dependencies]
{SERDE}semver = {{ version = "1", features = ["serde"] }}
libc = "0.2"
duck-auth = {{ path = "auth" }}
duck-ble = {{ path = "ble" }}

[features]
test-support = []
"""
AUTH = f"""
[package]
name = "duck-auth"
version = "0.1.0"
edition = "2024"

[dependencies]
snow = "0.10"
base64 = "0.22"
tokio = {{ version = "1", features = ["io-util", "macros"] }}
{SERDE}"""
BLE = """
[package]
name = "duck-ble"
version = "0.1.0"
edition = "2024"

[dependencies]
uuid = { version = "1", features = ["macro-diagnostics"] }
"""

RUST = """
#[allow(dead_code)]
mod nearby;
#[allow(dead_code)]
mod network;

use duck_ipc_proto::*;
use std::io::{self, BufRead};

fn answer(method: &str, text: &str) -> serde_json::Value {
    macro_rules! through {
        ($kind:ty) => { serde_json::to_value(serde_json::from_str::<$kind>(text).unwrap()).unwrap() };
    }
    match method {
        "robot.vetbook" => through!(vetbook::Vetbook),
        "robot.health" => through!(HealthResult),
        "robot.policies" => through!(PoliciesResult),
        "system.info" => through!(SystemInfoResult),
        "system.setName" => through!(SetNameResult),
        "system.setLooks" => through!(Looks),
        "system.services" => through!(Vec<ServiceUnit>),
        "system.logs" => through!(LogsResult),
        "net.status" => through!(NetStatusResult),
        "net.scan" => through!(NetScanResult),
        "net.forget" => through!(ForgetResult),
        "telemetry.status" | "telemetry.set" => through!(TelemetryResult),
        "account.status" => through!(AccountStatusResult),
        "account.login" => through!(AccountLoginResult),
        "account.logout" => through!(AccountLogoutResult),
        "pad.status" => through!(PadStatusResult),
        "pad.bindings" => through!(PadBindingsResult),
        "pad.bind" => through!(IntentResult),
        "robot.skills" => through!(SkillsResult),
        "policy.search" => through!(PolicySearchResult),
        "update.apply" | "update.rollback" | "update.select" => through!(ApplyResult),
        "pad.forget" => through!(PadForgetResult),
        "pad.pair" => through!(PadPairResult),
        "policy.check" | "detector.check" => through!(PolicyCheckResult),
        "policy.install" | "detector.install" => through!(PolicyInstallResult),
        "update.status" => through!(Vec<ComponentStatus>),
        "update.check" => through!(CheckResult),
        "update.listInstalled" => through!(Vec<InstalledRelease>),
        "update.log" => through!(Vec<LogEntry>),
        "update.show" => through!(RunTranscript),
        "os.status" | "os.check" => through!(OsStatus),
        "map.status" => through!(MapStatusResult),
        "map.wipe" => through!(MapWipeResult),
        "nfc.write" => through!(NfcWriteResult),
        "nfc.read" => through!(NfcReadResult),
        "photo.list" => through!(PhotoListResult),
        "photo.delete" => through!(PhotoDeleteResult),
        "vetbook.share" => through!(VetbookShareResult),
        _ => panic!("no type for {method}"),
    }
}

fn main() {
    let mut lines = io::stdin().lock().lines();
    let state: RobotState = serde_json::from_str(&lines.next().unwrap().unwrap()).unwrap();
    let msg = Request::notify_state(&state);
    println!("{}", API_VERSION);
    println!("{}", serde_json::to_string(&msg).unwrap());
    for line in lines {
        let line = line.unwrap();
        let (link, packet) = line.split_once(' ').unwrap();
        if link.contains('.') {
            println!("{}", answer(link, packet));
            continue;
        }
        let req: Request = serde_json::from_str(packet).unwrap();
        if req.method == "media.video" || req.method == "media.stream" {
            assert_eq!(req.params, Some(serde_json::json!({})));
        } else {
            let call = req.as_call().unwrap();
            assert_eq!(call.method(), req.method);
            let allowed = match link {
                "near" => matches!(nearby::route_for(&call), nearby::Route::To(..)),
                _ => matches!(network::route_for(&call), network::Route::To(..)),
            };
            assert!(allowed, "{} is refused on this link: {link}", req.method);
        }
        println!("{}", req.method);
    }
}
"""

ROBOT = """
#[allow(dead_code)]
mod nearby;

use duck_auth::wire::{Frame, MAX_CLIENT_LINE, MAX_ROBOT_LINE};
use duck_auth::{RobotConfirm, Session};
use duck_ble::framing::{self, Reassembler};
use duck_ipc_proto::Request;
use std::io::{self, BufRead, Write};

enum State { Start, Confirm(RobotConfirm), Ready(Session) }

fn say(frame: Frame) {
    for chunk in framing::chunks(&frame.encode(MAX_ROBOT_LINE).unwrap(), 20) {
        println!("{}", chunk.iter().map(|b| format!("{b:02x}")).collect::<String>());
    }
    io::stdout().flush().unwrap();
}

fn main() {
    let mut key = [0u8; 32];
    let secret = std::env::args().nth(1).unwrap();
    for (i, byte) in key.iter_mut().enumerate() {
        *byte = u8::from_str_radix(&secret[i * 2..i * 2 + 2], 16).unwrap();
    }
    let name = std::env::args().nth(2).unwrap();
    let (mut inbound, mut state) = (Reassembler::new(), State::Start);
    for chunk in io::stdin().lock().lines() {
        let chunk = chunk.unwrap();
        let bytes: Vec<u8> = (0..chunk.len() / 2)
            .map(|i| u8::from_str_radix(&chunk[i * 2..i * 2 + 2], 16).unwrap()).collect();
        for line in inbound.push(&bytes).unwrap() {
            state = match (state, Frame::decode(&line, MAX_CLIENT_LINE).unwrap()) {
                (State::Start, Frame::Start(first)) => {
                    let (next, challenge) = RobotConfirm::respond(&key, &name, &first).unwrap();
                    say(Frame::Challenge(challenge));
                    State::Confirm(next)
                }
                (State::Confirm(next), Frame::Confirm(proof)) => {
                    let (ready, reply) = next.receive(&proof).unwrap();
                    say(Frame::Ready(reply));
                    State::Ready(ready)
                }
                (State::Ready(mut secure), Frame::Data(sealed)) => {
                    let req: Request = serde_json::from_slice(&secure.open(&sealed).unwrap()).unwrap();
                    let call = req.as_call().unwrap();
                    assert!(matches!(nearby::route_for(&call), nearby::Route::To(..)));
                    let reply = serde_json::json!({"jsonrpc": "2.0", "id": req.id, "result": {
                        "method": call.method(), "filler": "quack ".repeat(900)}});
                    say(Frame::Data(secure.seal(reply.to_string().as_bytes()).unwrap()));
                    State::Ready(secure)
                }
                _ => panic!("unexpected frame"),
            };
        }
    }
}
"""


def differs(ours, theirs, path=""):
    if isinstance(ours, dict) and isinstance(theirs, dict):
        return [
            line
            for key in sorted({*ours, *theirs})
            for line in (
                differs(ours[key], theirs[key], f"{path}.{key}")
                if key in ours and key in theirs
                else [f"{path}.{key} {'is left out' if key in ours else 'is missing'}"]
            )
        ]
    if isinstance(ours, list) and isinstance(theirs, list) and len(ours) == len(theirs):
        return [line for i, pair in enumerate(zip(ours, theirs)) for line in differs(*pair, f"{path}[{i}]")]
    same = abs(ours - theirs) < 1e-3 if isinstance(ours, float) and theirs is not None else ours == theirs
    return [] if same else [f"{path} {ours!r} {theirs!r}"]


def contract(folder):
    upstream = Path(os.getenv("MICRODUCK", "../microduck"))
    assert (upstream / "duck-ipc-proto" / "src").is_dir(), (
        "Provide a MicroDuck checkout with make protocol MICRODUCK=/path/to/microduck"
    )
    shutil.copytree(upstream / "duck-ipc-proto" / "src", folder / "src")
    shutil.copy(upstream / "mediad" / "src" / "route.rs", folder / "src" / "network.rs")
    shutil.copy(upstream / "btd" / "src" / "route.rs", folder / "src" / "nearby.rs")
    for name, manifest in (("auth", AUTH), ("ble", BLE)):
        shutil.copytree(upstream / f"duck-{name}" / "src", folder / name / "src")
        (folder / name / "Cargo.toml").write_text(manifest)
    (folder / "Cargo.toml").write_text(MANIFEST)
    (folder / "src" / "main.rs").write_text(RUST)
    (folder / "src" / "robot.rs").write_text(ROBOT)


class Recorder:
    readyState = "open"
    bufferedAmount = 0

    def __init__(self, device, sample):
        self.device, self.state = device, sample.state
        self.rpc = Rpc(device, self)
        self.packets = []
        self.responses = {
            "hello": sample.version,
            "robot.subscribe": sample.capabilities,
            "robot.policies": sample.policies,
            "robot.health": sample.health,
            "media.video": {"rotate": 0},
            "robot.skills": {"skills": []},
        }

    def send(self, data):
        self.packets.append(data)
        packet = json.loads(data)
        if "id" in packet:
            params, skills = packet.get("params") or {}, self.responses["robot.skills"]["skills"]
            if packet["method"] == "policy.fetch":
                self.responses["policy.fetch"] = {
                    "commit": params["revision"],
                    "path": "/var/lib/robot/policies/{repo}/{revision}/{file}".format(**params),
                }
            elif packet["method"] == "robot.setSkill":
                skills.append({**params, "overridden": True})
            elif packet["method"] == "robot.removeSkill":
                skills[:] = [row for row in skills if row["name"] != params["name"]]
            self.responses["robot.policies"] = {
                **self.responses["robot.policies"],
                "homed": True,
                "skills": [row["name"] for row in skills],
            }
            result = self.responses.get(packet["method"], {"accepted": True})
            self.rpc.receive(json.dumps({"jsonrpc": "2.0", "id": packet["id"], "result": result}))
        # A duck never stops telling its state, and on a slow machine this test outlasts a single one.
        self.device.update(self.state)


@run_async_live
async def test_dashboard_matches_upstream(tmp_path, hardware_config, store):
    contract(tmp_path)

    sample = Simulator()
    ahead = {"pos": [0.05, 0, 0.2], "quat": [0.5, -0.5, 0.5, -0.5]}
    sample.state["frames"] = {"camera": ahead, "tof": ahead}
    device = Hardware(hardware_config)
    channel = Recorder(device, sample)
    device.rpc = channel.rpc
    device.update(sample.state)
    poll = asyncio.create_task(device._poll(device.rpc))
    try:
        async with asyncio.timeout(2):
            while not device.health:
                if poll.done():
                    poll.result()
                await asyncio.sleep(0.001)
    finally:
        poll.cancel()
        await asyncio.gather(poll, return_exceptions=True)

    supervisor = Controller(hardware_config, device, store)
    peer = supervisor.join("test")
    for action, params in [
        ("arm", {}),
        ("drive", {"x": 1}),
        ("release", {}),
        ("head", {"yaw": 25, "pitch": -10}),
        ("sound", {"name": "chirp"}),
        ("head", {"yaw": 5}),
        ("pose", {"height": -10, "roll": 5}),
        ("mouth", {"level": 0.5}),
        ("light", {"name": "cyan", "on": True, "level": 0.5}),
        ("volume", {"level": 0.4}),
        ("sound", {"name": "wheee", "on": True}),
        ("aim", {"x": 0.3, "y": -0.2}),
        ("play", {"name": "ball", "on": True, "alone": True}),
        ("play", {"name": "laser", "on": True}),
        ("play", {"name": "solo", "on": True}),
        ("play", {"name": "theremin", "on": True}),
        ("stop", {}),
        ("arm", {}),
        ("photo", {}),
        ("stop", {}),
        ("arm", {}),
        ("seat", {"name": "sit"}),
        ("stop", {}),
    ]:
        peer.last_write.clear()
        cmd = Command(action=action, epoch=supervisor.epoch, stamp=time.monotonic(), **params)
        await supervisor.perform(peer, cmd)
        if action in ("photo", "seat"):
            supervisor.effect_until = 0
    for name in SOUNDS:
        await device.command("robot.sound", {"tag": name})
    for name in TRACKS:
        await device.command("robot.do", {"skill": name})

    moves = Moves(Library(tmp_path / "library"), store)
    await supervisor.stop("test")
    for policy, command in [
        (
            Policy(
                "someone/bow",
                "policy.onnx",
                "a" * 40,
                "bow",
                seconds=2.0,
                unwind=0.5,
                idle=(0.0, 0.1, 0.0),
                scale=0.5,
                seated=True,
            ),
            (0.3, 0.0, 0.1),
        ),
        (Policy("someone/hop", "policy.onnx", "b" * 40, "hop", seconds=1.0), (0, 0, 0)),
    ]:
        await moves.install(supervisor, policy.name, policy, policy.seconds, command)
        device.known[policy.name] = moves.describe(
            policy, policy.seconds, {"ok": True, "travel": 0, "height": 0, "frames": []}
        )
    await moves.forget(supervisor, "hop")
    sent = {json.loads(p)["method"] for p in channel.packets}
    assert {"policy.fetch", "robot.setSkill", "robot.removeSkill", "robot.skills"} <= sent

    care = []
    for name, spec in CALLS.items():
        if spec.listed:
            continue
        params = spec.takes.model_validate(ANY_PARAMS.get(name, {})).wire()
        care.append(
            (
                "near" if spec.radio else "far",
                json.dumps({"jsonrpc": "2.0", "id": 1, "method": name, "params": params}),
            )
        )
        if name in RECOVERY:
            care.append(("near", care[-1][1]))
    packets = [*(("far", p) for p in channel.packets), *care]
    for method in ("head_imu.stream", "update.subscribe"):
        packets.append(("far", json.dumps({"jsonrpc": "2.0", "id": 3, "method": method, "params": {}})))
    examples = json.loads(json.dumps(ANSWERS))
    if "pub const API_VERSION: u32 = 78;" in (tmp_path / "src/lib.rs").read_text():
        examples["robot.skills"]["skills"][-1].pop("error")
    answers = [f"{name} {json.dumps(example)}" for name, example in examples.items()]
    transcript = "\n".join([json.dumps(sample.state), *(f"{link} {p}" for link, p in packets), *answers])
    proc = subprocess.run(
        ["cargo", "run", "--quiet"],
        cwd=tmp_path,
        check=True,
        input=transcript,
        text=True,
        stdout=subprocess.PIPE,
    )
    version, notification, *parsed = proc.stdout.splitlines()
    assert int(version) in (78, 79) and API_VERSION == 79
    assert parsed[: len(packets)] == [json.loads(p)["method"] for _, p in packets]

    wrong = [
        line
        for name, kept in zip(examples, parsed[len(packets) :], strict=True)
        for line in differs(examples[name], json.loads(kept), name)
    ]
    assert not wrong, "\n".join(wrong)
    assert "limited_by" not in json.loads(notification)["params"]["move"]
    receiver = Device()
    Rpc(receiver, channel).receive(notification)
    assert receiver.online() and receiver.state["move"]["limited_by"] == []
    assert receiver.state["joints"] == sample.state["joints"]

    secret = hardware_config.setup.split(":")[2]

    class Pipe:
        size = 20

        def __init__(self, heard, gone):
            self.heard, self.gone = heard, gone

        async def open(self, robot_id, host):
            self.robot = await asyncio.create_subprocess_exec(
                str(tmp_path / "target" / "debug" / "robot"),
                secret,
                robot_id,
                stdin=asyncio.subprocess.PIPE,
                stdout=asyncio.subprocess.PIPE,
            )

            async def listen():
                async for line in self.robot.stdout:
                    self.heard(bytes.fromhex(line.decode()))
                self.gone()

            self.reader = asyncio.create_task(listen())

        async def write(self, chunk):
            self.robot.stdin.write(chunk.hex().encode() + b"\n")
            await self.robot.stdin.drain()

        async def close(self):
            self.robot.stdin.close()
            await self.robot.wait()
            await self.reader

    subprocess.run(["cargo", "build", "--quiet", "--bin", "robot"], cwd=tmp_path, check=True)
    link = Link(replace(hardware_config, bluetooth=True), asyncio.Lock(), Pipe)
    for method in ("photo.list", "net.forget"):
        params = CALLS[method].takes.model_validate(ANY_PARAMS.get(method, {})).wire()
        assert (await link.call(method, params, 10))["method"] == method
    await link.close()
