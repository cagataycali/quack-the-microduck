"""What the robot is told about how its picture arrives, and what the dashboard asks it for on a slow network."""

import asyncio
import json
import struct
from types import SimpleNamespace

import pytest
from aiortc.jitterbuffer import JitterBuffer
from aiortc.rtp import RtpPacket

from app import pace, protocol
from app.protocol import Refused, Rpc
from tests.conftest import run_async


def packet(number, extra=b""):
    """The readable start of a packet, with its number in extension 3 after another one."""
    said = b"\x51\xaa\xbb" + b"\x31" + struct.pack(">H", number) + extra
    said += bytes(-len(said) % 4)
    head = struct.pack(">BBHII", 0x90, 96, number & 0xFFFF, 9000, 0xCAFE)
    return head + b"\xbe\xde" + struct.pack(">H", len(said) // 4) + said + b"secret"


def told(report):
    """What a robot reads in a report: the first number, and when each packet arrived."""
    first, count, base = struct.unpack(">HH", report[12:16]) + (int.from_bytes(report[16:19], "big"),)
    chunks = -(-count // 7)
    kinds = []
    for at in range(chunks):
        chunk = int.from_bytes(report[20 + 2 * at : 22 + 2 * at], "big")
        assert chunk >> 14 == 3
        kinds += [chunk >> 12 - 2 * i & 3 for i in range(7)]
    at, now, times = 20 + 2 * chunks, base * pace.BASE, []
    for kind in kinds[:count]:
        if kind:
            now += int.from_bytes(report[at : at + kind], "big", signed=kind == 2) * pace.STEP
            at += kind
        times.append(round(now, 3) if kind else None)
    padding = report[-1] if report[0] & 0x20 else 0
    assert at + padding == len(report) == 4 * (int.from_bytes(report[2:4], "big") + 1)
    return first, times


def test_a_robot_hears_when_its_packets_arrived():
    assert pace.number(packet(513), 3) == 513
    assert pace.number(packet(513), 4) is None
    for other in (b"", b"\x80\xc9" + bytes(30), b"\x17\xfe\xfd" + bytes(90), packet(5)[:17]):
        assert pace.number(other, 3) is None
    arrivals = pace.Arrivals(3)
    # Over the end of the numbers, with two that never come, one after a stall, and one that is told of already.
    for number, at in ((65534, 7.0), (65535, 7.01), (2, 7.02), (3, 8.5), (65533, 8.6)):
        arrivals.note(packet(number), at)
    reports = list(arrivals.reports())
    assert [told(r) for r in reports] == [(65534, [7.0, 7.01, None, None, 7.02, 8.5])]
    assert reports[0][:2] == b"\xaf\xcd" and reports[0][8:12] == struct.pack(">I", 0xCAFE)
    assert not list(arrivals.reports())
    # The next report goes on where that one ended. Its own number counts up.
    arrivals.note(packet(5), 8.7)
    report = next(arrivals.reports())
    assert told(report) == (4, [None, 8.7]) and report[19] == 1
    # However much is lost at once, no report grows without end.
    arrivals.note(packet(20005), 9.0)
    arrivals.note(packet(20006), 9.0)
    first, times = told(next(arrivals.reports()))
    assert len(times) <= pace.MOST and times[-2:] == [9.0, 9.0] and first + len(times) == 20007


def test_it_asks_for_reports_and_not_for_the_same_picture_twice():
    offer = f"v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96 97\r\na=extmap:3 {pace.EXTENSION}\r\n"
    rest = "m=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\na=mid:data1\r\n"
    answer = (
        "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96 97\r\na=mid:video0\r\na=rtpmap:96 H264/90000\r\n"
        "a=rtcp-fb:96 nack\r\na=rtcp-fb:96 nack pli\r\na=rtpmap:97 rtx/90000\r\na=fmtp:97 apt=96\r\n" + rest
    )
    text, extension = pace.agreed(offer, answer)
    assert extension == 3
    assert text == (
        "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=mid:video0\r\na=rtpmap:96 H264/90000\r\n"
        f"a=rtcp-fb:96 nack pli\r\na=extmap:3 {pace.EXTENSION}\r\na=rtcp-fb:96 transport-cc\r\n" + rest
    )
    # A robot that does not number its packets gets no reports.
    text, extension = pace.agreed("v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96 97\r\n", answer)
    assert extension is None and "transport" not in text and "rtx" not in text


def test_the_picture_does_not_wait_for_what_never_comes():
    def shown(buffer):
        frames = []
        # Three pictures of two packets. The second one's end is missing.
        for number, picture in ((1, 1), (2, 1), (3, 2), (5, 3), (6, 3)):
            part = RtpPacket(sequence_number=number, timestamp=3000 * picture, marker=number in (2, 6))
            part._data = b"%d" % number
            again, whole = buffer.add(part)
            frames += [(frame.data, again) for frame in whole]
        return frames

    waiting, quick = (JitterBuffer(capacity=512, is_video=True) for _ in range(2))
    pace.in_order(SimpleNamespace(_RTCRtpReceiver__jitter_buffer=quick))
    assert shown(waiting) == [(b"12", False)]
    assert [data for data, _ in shown(quick)] == [b"12", b"56"]


@run_async
async def test_an_answer_from_far_away_may_take_longer(monkeypatch):
    monkeypatch.setattr(protocol, "PATIENCE", 0.3)
    device = SimpleNamespace(away=False)
    rpc = Rpc(device, SimpleNamespace(readyState="open", bufferedAmount=0, send=lambda text: None))

    async def ask():
        answer = asyncio.create_task(rpc.call("robot.health", timeout=0.05))
        await asyncio.sleep(0.15)
        for key in list(rpc.pending):
            rpc.receive(json.dumps({"id": key, "result": {"ok": True}}))
        return await answer

    with pytest.raises(Refused, match="No acknowledgement"):
        await ask()
    device.away = True
    assert await ask() == {"ok": True}
