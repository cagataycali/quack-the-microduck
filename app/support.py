import json
import re
from datetime import datetime, timezone

from .protocol import Refused

FIELDS = {
    "greeting": "hello",
    "system_info": "system.info",
    "health": "robot.health",
    "services": "system.services",
    "os_status": "os.status",
    "net_status": "net.status",
    "account": "account.status",
    "vetbook": "robot.vetbook",
    "policies": "robot.policies",
    "mode": "robot.mode",
    "pads": "pad.status",
}
PRIVATE = {
    "username",
    "mac",
    "ip4",
    "ip6",
    "ssid",
    "psk",
    "name",
    "robot_id",
    "hostname",
    "text",
    "token",
    "password",
    "setup",
    "setup_code",
    "serial",
    "last_boot_id",
    "verification_uri",
    "user_code",
}
SENSITIVE = re.compile(
    r"(?i)md1:|bearer\s|hf_[a-z0-9]+|token|secret|password|passwd|authorization|psk|ssid|private.key|setup.code|cookie|https?://"
)
ADDRESS = re.compile(
    r"(?i)(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}|(?:\d{1,3}\.){3}\d{1,3}|[a-f0-9:]*::[a-f0-9:]+|(?:[a-f0-9]{1,4}:){5,}[a-f0-9:]+"
)


def redact(value):
    if isinstance(value, list):
        return [redact(x) for x in value]
    if isinstance(value, dict):
        return {
            k: redact(v) for k, v in value.items() if k.lower() not in PRIVATE and not SENSITIVE.search(k)
        }
    if isinstance(value, str):
        return "[redacted]" if SENSITIVE.search(value) else ADDRESS.sub("[address]", value)
    return value


async def build(service, control):
    if control.sim:
        raise Refused("Choose a real duck")
    report = {
        "kind": "microduck-report",
        "version": 1,
        "source": "quack-the-microduck",
        "created_at": datetime.now(timezone.utc).isoformat(),
        "robot": {},
        "logs": {},
        "logs_previous_boot": {},
        "errors": {},
    }

    def size():
        return len(json.dumps(report, ensure_ascii=False).encode())

    async def collect(group, key, method, params=None):
        try:
            data = await service.call(control, method, params)
            if key == "account":
                data = {"signed_in": bool(data.get("account"))}
            report[group][key] = redact(data)
            if size() > 975_000:
                del report[group][key]
                report["errors"][key] = "Omitted for size"
        except (Refused, ValueError, TimeoutError):
            report["errors"][group + "." + key] = "Unavailable"

    for key, method in FIELDS.items():
        await collect("robot", key, method)
    await collect(
        "logs_previous_boot",
        "robotd.service",
        "system.logs",
        {"unit": "robotd.service", "lines": 200, "boot": -1},
    )
    units = {"robotd.service": 200}
    for item in report["robot"].get("services", []):
        unit = item.get("unit", "")
        if item.get("state") != "absent" and re.fullmatch(r"[A-Za-z0-9_@.-]{1,64}", unit):
            units.setdefault(unit, 100 if item.get("state") == "active" else 200)
    for unit, lines in list(units.items())[:64]:
        await collect("logs", unit, "system.logs", {"unit": unit, "lines": lines})
    if size() >= 1_000_000:
        raise Refused("Report too large")
    return report
