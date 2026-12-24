"""Keeps the duck's Wi-Fi networks in the order its owner chose, and the way to its dashboard open from each of them.
Runs on the duck, as root.

The networks and their order are kept by the duck's own network service, which joins the first one in reach. So the
duck finds its way without this program and without a dashboard. This one lets the dashboard change the list, and it
brings the duck back to a network further up once that is in reach again, which the network service does not do.

On another network than its own, the dashboard cannot reach the duck. The duck can still reach the dashboard. So when
the dashboard asks, this program opens connections to it and passes on what they carry to the robot's own gateway, on
this duck and nowhere else. The gateway lets nobody in without the duck's setup code, which this program does not know.

It also reads the motion sensor in the duck's head for the dashboard, which the gateway cannot do on every board, and
tells it when somebody holds an NFC tag to the duck, which the robot only writes into its log."""

import argparse
import asyncio
import contextlib
import getpass
import ipaddress
import json
import os
import re
import socket
import stat
import sys
from collections import deque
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
# What the dashboard may reach on this duck: the two ports of the robot's gateway, and its picture and commands, which
# travel as packets to ports the robot picks anew each time.
PORTS = {"picture": 9443, "care": 9444}
PACKETS = "packets"
# The motion sensor in the head. On newer boards the robot's main program reads it, but the gateway asks another one. The
# main program does whatever it is told on its socket. So the dashboard never gets that socket, only these readings.
HEAD, ROBOT = "head", "/run/robotd.sock"
WANTED = b'{"jsonrpc":"2.0","id":1,"method":"head_imu.stream"}\n'
# A reading at most this often, in seconds. The sensor has 60 to 100 a second, and nobody reads numbers that fast.
READING = 0.07
# How many connections it opens at most. The gateway takes eight.
ROADS = 12
# A packet of the picture stays behind while others have been on their way for this many seconds longer than the quickest
# one. How many packets may be on their way at all, and how soon the other side hears which have arrived.
LATE, MANY, TELL = 0.2, 3000, 0.02


# The robot's program for NFC tags. Every line of its log that names a tag goes to the dashboard, and no others.
READER, NAMES_A_TAG, LONGEST = "nfcd", " tag=", 4000
# The robot writes its log in colour.
COLOUR = re.compile(r"\x1b\[[0-9;]*m")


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


def of_the_picture(data):
    """Whether a packet carries a piece of the picture. Commands, telemetry and the talk about the connection do not."""
    return len(data) > 1 and 127 < data[0] < 192 and not 191 < data[1] < 224


class Packets:
    """Carries packets over a connection that delivers all of them in order, however late that is.

    On a slow network the picture would fall further and further behind, and the commands with it. So its packets stay
    behind while earlier ones are still on their way. Everything else is little, and all of it goes. Both ends use this,
    the one on the duck and the one in the dashboard."""

    def __init__(self, send):
        self.send = send
        self.clock = asyncio.get_running_loop()
        self.queue, self.going = deque(), deque()
        self.wake = asyncio.Event()
        self.got = self.arrived = 0
        # The shortest time until the other side said that a packet had arrived.
        self.quickest = 1
        self.telling = None

    def put(self, flow, data):
        now = self.clock.time()
        late = bool(self.going) and now - self.going[0] > self.quickest + LATE
        if late and of_the_picture(data) or len(self.going) >= MANY:
            return
        self.going.append(now)
        self.say(bytes([flow]) + data)

    def say(self, frame, first=False):
        (self.queue.appendleft if first else self.queue.append)(frame)
        self.wake.set()

    def tell(self):
        self.telling = None
        self.say(b"\0" + self.got.to_bytes(8, "big"), first=True)

    def take(self, frame):
        """The flow and the packet of what arrived. Nothing when it only says what has arrived on the other side."""
        if frame[0]:
            self.got += 1
            if self.telling is None:
                self.telling = self.clock.call_later(TELL, self.tell)
            return frame[0], frame[1:]
        count = int.from_bytes(frame[1:], "big")
        sent = None
        while self.going and self.arrived < count:
            sent = self.going.popleft()
            self.arrived += 1
        if sent is not None:
            self.quickest = min(self.quickest, self.clock.time() - sent)
        return None

    async def run(self):
        try:
            while True:
                await self.wake.wait()
                self.wake.clear()
                while self.queue:
                    await self.send(self.queue.popleft())
        finally:
            if self.telling:
                self.telling.cancel()


class Door(asyncio.DatagramProtocol):
    """One of the robot's ports, as the dashboard sees it."""

    def __init__(self, packets, flow):
        self.packets, self.flow = packets, flow

    def datagram_received(self, data, addr):
        self.packets.put(self.flow, data)


async def open_door(packets, flow, host, port):
    address = ipaddress.ip_address(host)
    if address.is_loopback or address.is_unspecified or address.is_multicast or not 1024 <= port <= 65535:
        raise ValueError("Not a port of the robot's picture")
    # Only an address of this duck can be the sender's. So nothing else on its network can be reached this way.
    transport, _ = await asyncio.get_running_loop().create_datagram_endpoint(
        lambda: Door(packets, flow), local_addr=(host, 0), remote_addr=(host, port)
    )
    return transport


async def carry_packets(ws):
    packets, doors = Packets(ws.send), {}
    sending = asyncio.create_task(packets.run())
    try:
        async for frame in ws:
            if isinstance(frame, str):
                asked = json.loads(frame)
                flow, (host, port) = asked["flow"], asked["to"]
                if flow in doors or not 0 < flow < 256:
                    raise ValueError("Not a new way")
                try:
                    doors[flow] = await open_door(packets, flow, host, port)
                except (OSError, ValueError):
                    # The robot names every address it has. One may be gone meanwhile, or lead nowhere.
                    doors[flow] = None
            elif came := packets.take(frame):
                if door := doors.get(came[0]):
                    door.sendto(came[1])
    finally:
        sending.cancel()
        await asyncio.gather(sending, return_exceptions=True)
        for door in filter(None, doors.values()):
            door.close()


async def carry_stream(ws, port):
    reader, writer = await asyncio.open_connection("127.0.0.1", port)

    async def back():
        while data := await reader.read(16384):
            await ws.send(data)
        await ws.close()

    going = asyncio.create_task(back())
    try:
        async for data in ws:
            writer.write(data)
            await writer.drain()
    finally:
        going.cancel()
        writer.close()
        await asyncio.gather(going, writer.wait_closed(), return_exceptions=True)


async def carry_head(ws):
    reader, writer = await asyncio.open_unix_connection(ROBOT)
    clock = asyncio.get_running_loop().time

    async def back():
        # The first line says which sensor it is, or why there is none.
        await ws.send(await reader.readline())
        after = 0
        while line := await reader.readline():
            if clock() >= after:
                after = clock() + READING
                await ws.send(line)
        await ws.close()

    writer.write(WANTED)
    going = asyncio.create_task(back())
    try:
        await ws.wait_closed()
    finally:
        going.cancel()
        writer.close()
        await asyncio.gather(going, writer.wait_closed(), return_exceptions=True)


def dial(url, key, **more):
    return connect(
        url,
        additional_headers={"Authorization": "Bearer " + key, **more},
        proxy=None,
        compression=None,
        max_size=65536,
        ping_interval=8,
        ping_timeout=15,
    )


class Roads:
    """The connections that stand in for the local network while the duck is away from it."""

    def __init__(self, url, key):
        self.url, self.key = url.replace("/ws/duck-wifi/", "/ws/duck-road/"), key
        self.open = set()

    def start(self, to, ticket):
        if to not in (PACKETS, HEAD, *PORTS):
            raise Refused("This duck’s Wi-Fi program is older than the dashboard. Update it.")
        if len(self.open) >= ROADS:
            raise Refused("The duck has too many connections open.")
        task = asyncio.create_task(self.carry(to, ticket))
        self.open.add(task)
        task.add_done_callback(self.open.discard)

    async def carry(self, to, ticket):
        try:
            async with dial(self.url, self.key, **{"X-Duck-Road": ticket}) as ws:
                if to == PACKETS:
                    await carry_packets(ws)
                elif to == HEAD:
                    await carry_head(ws)
                else:
                    await carry_stream(ws, PORTS[to])
        except (
            OSError,
            TimeoutError,
            ConnectionClosed,
            InvalidStatus,
            ValueError,
            KeyError,
            TypeError,
        ) as exc:
            print("A connection for the dashboard ended.", type(exc).__name__, file=sys.stderr, flush=True)

    async def close(self):
        for task in self.open:
            task.cancel()
        await asyncio.gather(*self.open, return_exceptions=True)


def own_address():
    """This duck's address on the network it is on. Nothing is sent for it: only the way out is looked up."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as way:
        way.connect(("192.0.2.1", 9))
        return way.getsockname()[0]


async def tell_tags(ws):
    """Pass on what the robot's log says about NFC tags, from now on."""
    while True:
        process = await asyncio.create_subprocess_exec(
            *("journalctl", "--unit", READER, "--follow", "--lines", "0", "--output", "cat"),
            stdin=asyncio.subprocess.DEVNULL,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.DEVNULL,
        )
        try:
            while line := await process.stdout.readline():
                text = COLOUR.sub("", line.decode(errors="replace")).strip()
                if NAMES_A_TAG in text:
                    await ws.send(json.dumps({"tag": text[:LONGEST]}))
        finally:
            with contextlib.suppress(ProcessLookupError):
                process.kill()
            await process.wait()
        # It ends when the log itself starts anew.
        await asyncio.sleep(5)


async def serve(ws, networks, roads=None):
    async for packet in ws:
        asked = json.loads(packet)
        try:
            if roads and asked.get("do") == "road":
                roads.start(asked["to"], asked["ticket"])
                answer = {"started": True}
            else:
                answer = await networks.answer(asked)
        except Refused as exc:
            answer = {"error": str(exc)}
        except (OSError, ValueError, KeyError, TypeError, AttributeError) as exc:
            # Its text could hold what was asked, and with that a password.
            print("Could not do it.", type(exc).__name__, file=sys.stderr, flush=True)
            answer = {"error": "The duck could not change its networks."}
        await ws.send(json.dumps({"id": asked.get("id"), **answer}))


async def run(url, key):
    networks, roads = Networks(), Roads(url, key)
    watching = asyncio.create_task(networks.watch())
    delay = 1
    try:
        while True:
            try:
                async with dial(url, key) as ws:
                    print("Connected to the dashboard.", flush=True)
                    delay = 1
                    # At home the dashboard then finds the duck directly, also when it has got another address there.
                    await ws.send(json.dumps({"address": own_address()}))
                    telling = asyncio.create_task(tell_tags(ws))
                    try:
                        await serve(ws, networks, roads)
                    finally:
                        telling.cancel()
                        await asyncio.gather(telling, return_exceptions=True)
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
        await asyncio.gather(watching, roads.close(), return_exceptions=True)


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
