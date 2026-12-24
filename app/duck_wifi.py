"""Keeps the duck's Wi-Fi networks in the order its owner chose. Runs on the duck, as root.

The networks and their order are kept by the duck's own network service, which joins the first one in reach. So the
duck finds its way without this program and without a dashboard. This one lets the dashboard change the list, and it
brings the duck back to a network further up once that is in reach again, which the network service does not do."""

import argparse
import asyncio
import contextlib
import getpass
import json
import os
import re
import stat
import sys
from pathlib import Path
from urllib.parse import urlsplit

from websockets.asyncio.client import connect
from websockets.exceptions import ConnectionClosed, InvalidStatus

WIFI = "802-11-wireless"
# How often it looks at the list. How often it searches the air for a better network, which stops the connection for two
# seconds. How strong that network has to be, in percent, and how long it leaves one alone that did not work.
LOOK, SEARCH, GOOD, AGAIN = 60, 180, 40, 1800
# A network somebody joins right now is left alone for this long. The robot removes it again when that fails.
SETTLE = 120
# An answer goes out before the network under it changes.
AFTER = 0.5


class Refused(Exception):
    pass


async def nmcli(*args, wait=20):
    process = await asyncio.create_subprocess_exec(
        "nmcli",
        "--terse",
        *args,
        stdin=asyncio.subprocess.DEVNULL,
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.PIPE,
        env={**os.environ, "LC_ALL": "C.UTF-8"},
    )
    try:
        said, wrong = await asyncio.wait_for(process.communicate(), wait)
    except TimeoutError:
        with contextlib.suppress(ProcessLookupError):
            process.kill()
        await process.wait()
        raise Refused("The duck’s network service does not answer.") from None
    if process.returncode:
        raise Refused(wrong.decode(errors="replace").strip()[:160] or "The duck’s network service refused.")
    return said.decode(errors="replace")


def fields(line):
    """The columns of one line. nmcli separates them with colons and escapes those inside."""
    return [re.sub(r"\\(.)", r"\1", part) for part in re.findall(r"((?:\\.|[^:\\])*)(?::|$)", line)]


def with_key(text, psk):
    """A network's file with this password in it. Every space is written as \\s: at the ends it would be lost."""
    line = "psk=" + psk.replace("\\", "\\\\").replace(" ", "\\s")
    kept = [part for part in text.splitlines() if not re.match(r"psk\s*=", part)]
    if "[wifi-security]" not in kept:
        kept += ["", "[wifi-security]", "key-mgmt=wpa-psk"]
    at = kept.index("[wifi-security]") + 1
    return "\n".join([*kept[:at], line, *kept[at:], ""])


def write(path, text):
    """Replace a file that holds a password. Nobody else can read it at any moment."""
    new = path.with_name(f".{path.name}.new")
    new.unlink(missing_ok=True)
    try:
        with os.fdopen(os.open(new, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w") as file:
            file.write(text)
            file.flush()
            os.fsync(file.fileno())
        new.replace(path)
    finally:
        new.unlink(missing_ok=True)


class Networks:
    def __init__(self):
        self.lock = asyncio.Lock()
        self.clock = asyncio.get_running_loop().time
        # When each saved network was first seen, the one its owner switched to by hand, the better one seen the last
        # time it searched, when it searches next, and until when one is left alone.
        self.seen, self.chosen, self.better, self.next, self.rest = {}, None, None, 0, {}
        self.later = set()

    async def saved(self):
        """Every saved network from the first to the last, and which one the duck is on."""
        found = {}
        for line in (
            await nmcli("-f", "UUID,TYPE,AUTOCONNECT-PRIORITY,ACTIVE,FILENAME", "connection", "show")
        ).splitlines():
            key, kind, order, active, path = fields(line)[:5]
            if kind != WIFI:
                continue
            ssid = (
                await nmcli("-e", "no", "-g", WIFI + ".ssid", "connection", "show", "uuid", key)
            ).removesuffix("\n")
            row = found.setdefault(ssid, {"ssid": ssid, "order": 0, "connected": False, "files": {}})
            row["order"] = max(row["order"], int(order))
            row["connected"] |= active == "yes"
            row["files"][key] = Path(path)
        # One without a place in the order was joined by hand, so it is what somebody wants now.
        return sorted(found.values(), key=lambda row: (row["order"] != 0, -row["order"]))

    async def near(self, search=False):
        """How strong each network in reach is, in percent."""
        found = {}
        for line in (
            await nmcli(
                *("-f", "SSID,SIGNAL", "device", "wifi", "list", "--rescan", "yes" if search else "no"),
                wait=30,
            )
        ).splitlines():
            ssid, signal = fields(line)[:2]
            found[ssid] = max(found.get(ssid, 0), int(signal or 0))
        return found

    async def put_in_order(self, rows):
        for place, row in enumerate(reversed(rows), 1):
            if row["order"] != place * 10 or len(row["files"]) > 1:
                for key in row["files"]:
                    await nmcli(
                        *("connection", "modify", "uuid", key),
                        *("connection.autoconnect-priority", str(place * 10)),
                    )
                row["order"] = place * 10

    def one(self, rows, ssid):
        for row in rows:
            if row["ssid"] == ssid:
                return row
        raise Refused("The duck does not know this network.")

    async def answer(self, asked):
        """What the dashboard asks for. The answer is always the whole list as it is then."""
        async with self.lock:
            rows, near = await self.saved(), None
            what, ssid, started = asked.get("do"), asked.get("ssid"), False
            if what == "save":
                await self.save(rows, ssid, asked.get("psk"))
                rows = await self.saved()
            elif what == "order":
                order = asked.get("order")
                if sorted(order) != sorted(row["ssid"] for row in rows):
                    raise Refused("The list has changed meanwhile. Look at it again.")
                rows.sort(key=lambda row: order.index(row["ssid"]))
                await self.put_in_order(rows)
            elif what in ("use", "forget"):
                row = self.one(rows, ssid)
                near = await self.near()
                if what == "use" and not row["connected"]:
                    if ssid not in near:
                        near = await self.near(search=True)
                    if ssid not in near:
                        raise Refused("The duck does not see this network now.")
                    self.chosen, started = ssid, True
                    self.soon(self.join(row))
                elif what == "forget" and row["connected"]:
                    started = True
                    self.soon(self.forget(row))
                elif what == "forget":
                    await self.forget(row)
                    rows.remove(row)
            elif what != "list":
                raise Refused("This duck’s Wi-Fi program is older than the dashboard. Update it.")
            near = await self.near() if near is None else near
            return {
                "networks": [
                    {"ssid": r["ssid"], "connected": r["connected"], "signal": near.get(r["ssid"])}
                    for r in rows
                ],
                **({"started": True} if started else {}),
            }

    def soon(self, work):
        async def run():
            await asyncio.sleep(AFTER)
            async with self.lock:
                try:
                    await work
                except Refused as exc:
                    print(exc, file=sys.stderr, flush=True)

        task = asyncio.create_task(run())
        self.later.add(task)
        task.add_done_callback(self.later.discard)

    async def join(self, row):
        print("Joining another network.", flush=True)
        await nmcli("--wait", "45", "connection", "up", "uuid", next(iter(row["files"])), wait=50)

    async def forget(self, row):
        for key in row["files"]:
            await nmcli("connection", "delete", "uuid", key)

    async def save(self, rows, ssid, psk):
        """Add a network at the end, or give one that is there another password. It need not be in reach."""
        known = next((row for row in rows if row["ssid"] == ssid), None)
        if known is None:
            # The network service writes the file. Only the password is added here, because on a command line everyone
            # on the duck could read it.
            said = await nmcli(
                *("connection", "add", "type", "wifi", "ifname", "*", "con-name", ssid, "ssid", ssid),
                *("autoconnect", "no"),
                *(("wifi-sec.key-mgmt", "wpa-psk") if psk else ()),
            )
            key = re.search(r"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}(?=\)[^()]*$)", said).group()
            known = self.one(await self.saved(), ssid)
            try:
                if psk:
                    await self.keep_key(known["files"][key], psk)
                await self.put_in_order([*(row for row in rows if row["ssid"] != ssid), known])
                await nmcli("connection", "modify", "uuid", key, "connection.autoconnect", "yes")
            except (Refused, OSError):
                with contextlib.suppress(Refused):
                    await self.forget(known)
                raise
        elif psk:
            for path in known["files"].values():
                await self.keep_key(path, psk)
            self.rest.pop(ssid, None)

    async def keep_key(self, path, psk):
        write(path, with_key(path.read_text(), psk))
        await nmcli("connection", "load", str(path))

    async def look(self):
        """Give new networks their place, and go back to a better one that is in reach again."""
        async with self.lock:
            rows, now = await self.saved(), self.clock()
            for row in rows:
                self.seen.setdefault(row["ssid"], now)
            if all(row["order"] or now - self.seen[row["ssid"]] > SETTLE for row in rows):
                await self.put_in_order(rows)
            on = next((row for row in rows if row["connected"]), None)
            if on is None or on["ssid"] != self.chosen:
                self.chosen = None
            if on is None or on is rows[0] or on["ssid"] == self.chosen or not on["order"]:
                self.better = None
                return
            if self.better is None and now < self.next:
                return
            self.next = now + SEARCH
            near = await self.near(search=True)
            better = next(
                (
                    row
                    for row in rows[: rows.index(on)]
                    if near.get(row["ssid"], 0) >= GOOD and self.rest.get(row["ssid"], 0) <= now
                ),
                None,
            )
            before, self.better = self.better, better and better["ssid"]
            # Seen twice in a row, so that one at the edge of its reach does not pull the duck back and forth.
            if better and before == better["ssid"]:
                try:
                    await self.join(better)
                except Refused as exc:
                    self.rest[better["ssid"]] = self.clock() + AGAIN
                    print("Stays on this network.", exc, file=sys.stderr, flush=True)

    async def watch(self):
        while True:
            try:
                await self.look()
            except (Refused, OSError, ValueError) as exc:
                print("Could not look at the networks.", exc, file=sys.stderr, flush=True)
            await asyncio.sleep(LOOK)


async def serve(ws, networks):
    async for packet in ws:
        asked = json.loads(packet)
        try:
            answer = await networks.answer(asked)
        except Refused as exc:
            answer = {"error": str(exc)}
        except (OSError, ValueError, KeyError, TypeError, AttributeError) as exc:
            # Its text could hold what was asked, and with that a password.
            print("Could not do it.", type(exc).__name__, file=sys.stderr, flush=True)
            answer = {"error": "The duck could not change its networks."}
        await ws.send(json.dumps({"id": asked.get("id"), **answer}))


async def run(url, key):
    networks = Networks()
    watching = asyncio.create_task(networks.watch())
    delay = 1
    try:
        while True:
            try:
                async with connect(
                    url,
                    additional_headers={"Authorization": "Bearer " + key},
                    proxy=None,
                    compression=None,
                    max_size=32768,
                    ping_interval=8,
                    ping_timeout=15,
                ) as ws:
                    print("Connected to the dashboard.", flush=True)
                    delay = 1
                    await serve(ws, networks)
            except InvalidStatus as exc:
                # It goes on: the order of the networks is worth keeping without a dashboard too.
                if exc.response.status_code in (401, 403):
                    delay = 30
                    print(
                        "The dashboard refused. It may need an update, or another key.",
                        file=sys.stderr,
                        flush=True,
                    )
            except (OSError, TimeoutError, ConnectionClosed) as exc:
                print("No connection to the dashboard.", type(exc).__name__, file=sys.stderr, flush=True)
            await asyncio.sleep(delay)
            delay = min(30, delay * 2)
    finally:
        watching.cancel()
        await asyncio.gather(watching, return_exceptions=True)


def main():
    parser = argparse.ArgumentParser(
        description="Let a dashboard keep the Wi-Fi networks of one MicroDuck."
    )
    parser.add_argument("url")
    parser.add_argument("--key-file", type=Path)
    args = parser.parse_args()
    url = urlsplit(args.url)
    if (
        url.scheme != "wss"
        or not url.hostname
        or url.username
        or url.query
        or url.fragment
        or not re.fullmatch(r"/ws/duck-wifi/[a-z0-9_-]+", url.path)
    ):
        parser.error("Use an address like wss://duck.example.com/ws/duck-wifi/duck.")
    if args.key_file:
        info = args.key_file.stat()
        if info.st_uid != os.getuid() or not stat.S_ISREG(info.st_mode) or info.st_mode & 0o077:
            parser.error("Use an owner-only pairing key file (chmod 600).")
        key = args.key_file.read_text().strip()
    else:
        key = getpass.getpass("Duck pairing key: ").strip()
    if not re.fullmatch(r"[a-zA-Z0-9_-]{43}", key):
        parser.error("Invalid pairing key format.")
    with contextlib.suppress(KeyboardInterrupt):
        asyncio.run(run(args.url, key))


if __name__ == "__main__":
    main()
