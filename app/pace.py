"""Tells the robot how the packets of its picture arrive, so that it sends as much as the way to here can carry.

The robot numbers these packets and leaves the number readable (transport-wide congestion control, an IETF draft that
browsers use too). With the reports it lowers and raises the rate of its camera. Without them it sends its full rate into
a slow network, and commands and readings wait behind the picture."""

import asyncio
import contextlib
import re
import secrets
import struct

EXTENSION = "http://www.ietf.org/id/draft-holmer-rmcat-transport-wide-cc-extensions-01"
# Seconds between two reports, and how many packets one is about at most.
EVERY, MOST = 0.1, 700
# The clocks of a report: one step of a packet's time, and of the time all of them count from.
STEP, BASE = 0.00025, 0.064


def number(packet, extension):
    """The number of a picture's packet, which is outside of what is encrypted."""
    if len(packet) < 16 or packet[0] >> 6 != 2 or not packet[0] & 16 or 191 < packet[1] < 224:
        return None
    at = 12 + 4 * (packet[0] & 15)
    if packet[at : at + 2] != b"\xbe\xde":
        return None
    end = at + 4 + 4 * int.from_bytes(packet[at + 2 : at + 4], "big")
    at += 4
    while at < min(end, len(packet)):
        kind, size = packet[at] >> 4, (packet[at] & 15) + 1
        if packet[at] == 0:
            at += 1
        elif kind == 15:
            return None
        elif kind == extension and size == 2 and at + 3 <= len(packet):
            return int.from_bytes(packet[at + 1 : at + 3], "big")
        else:
            at += 1 + size
    return None


def report(sender, media, count, first, times):
    """One report: when each packet from number `first` on arrived, in seconds, or None for one that did not."""
    known = [t for t in times if t is not None]
    base = int(known[0] / BASE)
    before, kinds, steps = base * BASE, [], b""
    for t in times:
        if t is None:
            kinds.append(0)
            continue
        step = max(-32768, min(32767, round((t - before) / STEP)))
        before += step * STEP
        kinds.append(1 if 0 <= step < 256 else 2)
        steps += bytes([step]) if 0 <= step < 256 else struct.pack(">h", step)
    body = struct.pack(">IIHH", sender, media, first, len(times))
    body += (base & 0xFFFFFF).to_bytes(3, "big") + bytes([count & 255])
    for at in range(0, len(kinds), 7):
        seven = (kinds[at : at + 7] + [0] * 6)[:7]
        body += struct.pack(">H", 0xC000 | sum(kind << 12 - 2 * i for i, kind in enumerate(seven)))
    body += steps
    padding = -len(body) % 4
    if padding:
        body += bytes(padding - 1) + bytes([padding])
    return struct.pack(">BBH", 0x80 | (0x20 if padding else 0) | 15, 205, len(body) // 4) + body


class Arrivals:
    """Notes when the packets arrive, and makes the reports about them."""

    def __init__(self, extension):
        self.extension = extension
        self.sender, self.media = secrets.randbits(32), 0
        self.next, self.count, self.seen = None, 0, {}

    def note(self, packet, now):
        found = number(packet, self.extension)
        if found is None:
            return
        self.media = int.from_bytes(packet[8:12], "big")
        if self.next is None:
            self.next = found
        # They arrive in the order they were sent in, so one that is behind was told of already.
        ahead = (found - self.next) & 0xFFFF
        if ahead < 0x8000:
            self.seen[self.next + ahead] = now

    def reports(self):
        while self.seen:
            # One report cannot tell of a very long gap. The robot learns of that from the numbers after it.
            first = max(self.next, min(self.seen) - MOST // 2)
            self.next = min(max(self.seen) + 1, first + MOST)
            times = [self.seen.pop(n, None) for n in range(first, self.next)]
            yield report(self.sender, self.media, self.count, first & 0xFFFF, times)
            self.count += 1


def agreed(offer, answer):
    """The answer for a robot on another network, and the number of the readable extension. It asks for the reports'
    numbers, and not for lost packets again: they were left out because the network is slow, and the same picture twice
    makes it slower."""
    found = re.search(rf"^a=extmap:(\d+)(?:/\w+)? {re.escape(EXTENSION)}\r?$", offer, re.M)
    parts = re.split(r"(?m)^(?=m=)", answer)
    for at, part in enumerate(parts):
        if not part.startswith("m=video"):
            continue
        again = re.findall(r"(?m)^a=rtpmap:(\d+) rtx/", part)
        kept = []
        for line in part.splitlines():
            about = re.match(r"a=(?:rtpmap|fmtp|rtcp-fb):(\d+)", line)
            if about and about[1] in again or re.fullmatch(r"a=rtcp-fb:\S+ nack", line):
                continue
            if line.startswith("m="):
                head, formats = line.split()[:3], line.split()[3:]
                formats = [f for f in formats if f not in again]
                line = " ".join([*head, *formats])
            kept.append(line)
        if found:
            kept.append(f"a=extmap:{found[1]} {EXTENSION}")
            kept += [f"a=rtcp-fb:{f} transport-cc" for f in formats]
        parts[at] = "\r\n".join([*kept, ""])
    return "".join(parts), int(found[1]) if found else None


def in_order(receiver):
    """On the way over the internet nothing overtakes. So a packet that is missing never comes, and the picture goes on
    without waiting for it."""
    buffer = receiver._RTCRtpReceiver__jitter_buffer

    def overdue(packet):
        if buffer._packets[packet.sequence_number % buffer.capacity] is not packet:
            return False
        held = (buffer._packets[(buffer._origin + i) % buffer.capacity] for i in range(buffer.capacity))
        oldest = next((p for p in held if p is not None), packet)
        return 0 < (packet.timestamp - oldest.timestamp) & 0xFFFFFFFF < 1 << 31

    buffer._is_overdue = overdue


async def keep_pace(arrivals, receiver):
    """Sends the reports, for as long as the picture comes."""
    while True:
        await asyncio.sleep(EVERY)
        for told in arrivals.reports():
            with contextlib.suppress(ConnectionError):
                await receiver.transport._send_rtp(told)
