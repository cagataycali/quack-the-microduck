import copy

NOW = 1_797_500_000
MAC = "78:86:2E:BB:13:28"
PAD = {
    "mac": MAC,
    "name": "Xbox Wireless Controller",
    "paired": True,
    "trusted": True,
    "connected": True,
    "battery": {"level": "medium", "charging": False},
}
JOINTS = (
    "left_hip_yaw",
    "left_hip_roll",
    "left_hip_pitch",
    "left_knee",
    "left_ankle",
    "neck_pitch",
    "head_pitch",
    "head_yaw",
    "head_roll",
    "mouth_motor",
    "right_hip_yaw",
    "right_hip_roll",
    "right_hip_pitch",
    "right_knee",
    "right_ankle",
)
IDS = (20, 21, 22, 23, 24, 30, 31, 32, 33, 34, 10, 11, 12, 13, 14)
BUILD = {"version": "1.2", "build": "20261201120000", "size": 400_000_000}
SYSTEM = {
    "machine": "microduck-cm4",
    "channel": "stable",
    "slot": "A",
    "installed_build": "20261101090000",
    "available": BUILD,
    "other": {"slot": "B", "build": "20261001080000", "good": True, "installed": None},
    "builds": [
        {"channel": "stable", "build": "20261001080000", "version": "1.1"},
        {"channel": "stable", "build": BUILD["build"], "version": BUILD["version"]},
    ],
    "phase": "idle",
    "progress": 0,
    "message": None,
    "last_result": None,
    "auto_updates": True,
    "ring": "none",
}


def slot(name, path=None, origin=None, overridden=False):
    return {
        "slot": name,
        "path": path and "/data/policies/" + path,
        "origin": origin,
        "overridden": overridden,
        "error": None,
    }


ANSWERS = {
    "robot.vetbook": {
        "schema": 1,
        "opened": NOW - 86400 * 40,
        "last_version": "1.4.0",
        "last_boot_id": "",
        "last_volts": 7.9,
        "life": {
            "powered_s": 190_000.0,
            "torqued_s": 90_000.0,
            "walking_s": 21_000.0,
            "standing_s": 50_000.0,
            "sitting_s": 30_000.0,
            "theremin_s": 600.0,
            "distance_m": 1830.5,
            "turned_rad": 900.0,
            "boots": 61,
            "falls": 14,
            "pickups": 120,
            "pets": 45,
            "songs": 3,
            "sit_downs": 80,
            "stand_ups": 82,
            "in_hands_s": 4000.0,
            "fallen_s": 90.0,
            "singing_s": 0.0,
            "starts": 70,
            "updates": 5,
            "soft_landings": 9,
            "ground_picks": 6,
            "wake_ups": 50,
            "motor_reboots": 2,
            "power_offs": 40,
            "charges": 28,
            "bus_drops": 1,
            "missed_ticks": 320,
            "skills": {"kick": 33},
            "hottest_motor_c": 58.0,
            "hottest_cpu_c": 71.0,
            "lowest_volts": 6.9,
            "highest_volts": 8.4,
            "tallies": {"photos": 12.0, "sounds": 840.0},
            "highs": {"top_speed_mps": 0.31},
            "lows": {},
        },
        "motors": [
            {
                "id": i,
                "joint": joint,
                "installed": NOW - 86400 * 40,
                "identity": None,
                "retired": [],
                "wear": {
                    "torqued_s": 90_000.0,
                    "travel_rad": 4000.0 + i,
                    "hottest_c": 40.0 + i % 9,
                    "charge_as": 900.0,
                    "hot_s": 0.0,
                    "trips": {"overheat": int(i == 23), "encoder": 0, "shock": 0, "overload": 0},
                },
            }
            for i, joint in zip(IDS, JOINTS)
        ],
        "events": [
            {"at": NOW - 86400 * 40, "kind": "opened", "text": "Book opened"},
            {"at": NOW - 3600, "kind": "note", "text": "New left foot"},
        ],
    },
    "robot.health": {
        "healthy": True,
        "battery": {"volts": 7.9, "percent": 78},
        "motors": {"hottest": "left_knee", "max_c": 41.0, "mean_c": 33.0},
        "cpu_temp_c": 52.0,
        "control_loop": {
            "target_hz": 50.0,
            "achieved_hz": 49.9,
            "ticks": 9000,
            "missed": 2,
            "last_tick_age_ms": 6,
        },
        "bus": {"consecutive_errors": 0, "startup_failures": 0},
    },
    "system.info": {
        "name": "duck-ab12",
        "serial": "0123456789abcdef",
        "uptime_seconds": 5400,
        "looks": {"colour": "graphite", "pattern": "wave"},
    },
    "system.setName": {"name": "Sky"},
    "system.setLooks": {"colour": "sky", "pattern": "none"},
    "system.services": [
        {"unit": "robotd.service", "state": "active"},
        {"unit": "mapd.service", "state": "failed"},
    ],
    "system.logs": {
        "unit": "robotd.service",
        "lines": ["robotd started", "<b>policy loaded</b>"],
        "truncated": True,
    },
    "net.status": {
        "state": "connected",
        "ssid": "Pond",
        "signal": 71,
        "ip4": "192.168.10.148",
        "ip6": None,
        "mac": "2c:cf:67:00:11:22",
        "iface": "wlan0",
    },
    "net.scan": {
        "networks": [
            {"ssid": "Pond", "signal": 71, "security": "wpa_psk", "saved": True},
            {"ssid": "Garden", "signal": 40, "security": "open", "saved": False},
        ]
    },
    "telemetry.status": {"enabled": True, "active": True},
    "telemetry.set": {"enabled": False, "active": False},
    "account.status": {
        "account": {"username": "duckowner", "token_expires_in": 86000, "refreshable": True},
        "login": None,
        "last_error": None,
    },
    "account.login": {
        "user_code": "ABCD-1234",
        "verification_uri": "https://huggingface.co/device",
        "verification_uri_complete": "https://huggingface.co/device?user_code=ABCD-1234",
        "expires_in": 900,
        "interval": 5,
    },
    "account.logout": {"was": "duckowner"},
    "pad.status": {"pads": [PAD], "driver": "active"},
    "pad.bindings": {
        "bindings": [
            {"button": "a", "skill": "roulade", "overridden": False},
            {"button": "b", "skill": "", "overridden": True},
            {"button": "x", "skill": "gone", "overridden": True, "error": "no such skill"},
        ]
    },
    "pad.bind": {"accepted": True},
    "robot.skills": {
        "skills": [
            {"name": "hop", "duration": 1.2, "overridden": True},
            {"name": "missing", "error": "Missing policy file", "overridden": True},
        ],
        "built_in": ["sit_toggle"],
    },
    "policy.search": {"models": []},
    "update.apply": {"outcome": "applied", "from": "1.4.0", "to": "1.5.0"},
    "update.select": {"outcome": "already_current", "version": "1.4.0", "stale": ["robotd"]},
    "update.rollback": {
        "outcome": "rolled_back",
        "attempted": "1.3.2",
        "reverted_to": "1.4.0",
        "reason": "restart failed",
    },
    "pad.forget": {"removed": True},
    "policy.check": {
        "repo": "pollen-robotics/microduck-policies",
        "installed": "v3",
        "available": "v4",
        "versions": ["v4", "v3"],
        "unreachable": None,
    },
    "policy.install": {"installed": "v4", "previous": "v3", "reloaded": True},
    "detector.check": {
        "repo": "pollen-robotics/microduck-duck-detector",
        "installed": "v1",
        "available": "v2",
        "versions": ["v2", "v1"],
        "unreachable": None,
    },
    "detector.install": {"installed": "v2", "previous": "v1", "reloaded": True},
    "update.status": [
        {
            "component": "daemon",
            "installed": "1.4.0",
            "phase": "idle",
            "healthy": True,
            "pinned": None,
            "last_attempt": None,
            "last_checked": NOW - 600,
        }
    ],
    "update.check": {
        "state": "available",
        "installed": "1.4.0",
        "candidate": "1.5.0",
        "mandatory": False,
        "changelog": "Better walking",
    },
    "update.listInstalled": [
        {"version": "1.4.0", "active": True, "golden": False, "source_revision": None},
        {"version": "1.3.2", "active": False, "golden": True, "source_revision": None},
    ],
    "update.log": [
        {
            "at": NOW - 7200,
            "component": "daemon",
            "from": "1.3.2",
            "to": "1.4.0",
            "outcome": {"kind": "success"},
            "run": 7,
        },
        {
            "at": NOW - 9200,
            "component": "daemon",
            "from": "1.3.1",
            "to": "1.3.2",
            "outcome": {"kind": "rolled_back", "reason": "robotd did not start"},
        },
    ],
    "os.status": SYSTEM,
    "os.check": SYSTEM,
    "robot.policies": {
        "mode": "walk",
        "enabled": True,
        "homed": True,
        "sitting": False,
        "skills": ["roulade", "kick", "hop"],
        "slots": [
            slot("walk", "walk.onnx", "official"),
            slot("stand", "library/calm.onnx", "community", True),
            slot("sitstand", "sitstand.onnx", "official"),
            slot("ground_pick"),
        ],
    },
    "update.show": {
        "run": 7,
        "component": "daemon",
        "available": [7, 6],
        "events": [
            {
                "at": NOW - 7300,
                "event": "began",
                "component": "daemon",
                "target": "latest",
                "installed": "1.3.2",
                "source": "channel",
                "requested_by": None,
            },
            {
                "at": NOW - 7200,
                "event": "ended",
                "outcome": {"kind": "success"},
                "summary": "Now runs 1.4.0",
            },
        ],
    },
    "map.status": {
        "state": {"t_ns": 5_400_000_000_000, "collecting": False, "keyframes": 12},
        "loops": 2,
        "relocalizations": 0,
        "island_keyframes": 0,
        "path": "/data/map",
    },
    "map.wipe": {"keyframes": 12},
    "net.forget": {"removed": True},
    "pad.pair": {"outcome": "paired", "pad": PAD},
    "nfc.write": {"written": True, "uid": "04:a1:22"},
    "nfc.read": {"read": True, "uid": "04:a1:22", "records": [{"type": "text", "value": "walk_mode"}]},
    "photo.list": {"photos": [{"name": "duck-20261216-101500", "bytes": 120_000, "taken_s": NOW - 86400}]},
    "photo.delete": {"deleted": True},
    "vetbook.share": {
        "url": "https://huggingface.co/spaces/x/y?duck=sky",
        "image": "https://huggingface.co/i.png",
        "dataset": "duckowner/sky-vetbook",
        "card": "walker",
        "listed": False,
        "pending": False,
    },
}


def answer(method):
    return copy.deepcopy(ANSWERS.get(method, {"accepted": True}))


def beside(sensor):
    """Where the robot says its sensors are, for a camera that sits at the distance sensor and looks the same way."""
    w, x, y, z = sensor["quat"]
    # From the camera's right, down and ahead to the sensor's ahead, left and up.
    a, b, c, d = 0.5, -0.5, 0.5, -0.5
    camera = [
        w * a - x * b - y * c - z * d,
        w * b + x * a + y * d - z * c,
        w * c - x * d + y * a + z * b,
        w * d + x * c - y * b + z * a,
    ]
    return {"tof": sensor, "camera": {"pos": sensor["pos"], "quat": camera}}
