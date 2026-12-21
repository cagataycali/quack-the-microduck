"""A run's camera at the camera's own frame rate, and the duck's microphone, written while the run records.

Both files keep the run's clock: a video frame's timestamp and a sound sample's position are seconds from
the run's start, the same `t` the run's samples use."""

import logging
import queue
import shutil
import threading
import time
import wave
from fractions import Fraction

import numpy as np

RATE = 16000
# Decoded frames waiting for the encoder before newer ones are dropped: about a second and a half.
LATE = 45
# A pause in the sound longer than this is filled with silence, so later sound stays in place.
GAP = RATE // 5
MS = Fraction(1, 1000)
# How often the writer checks that the disk still has room, in seconds.
ROOM = 5


class Video:
    """H.264 in an MP4 with millisecond timestamps, so a camera's varying frame rate is kept as it was."""

    def __init__(self, path, began):
        self.path, self.began = path, began
        self.container = self.stream = None
        self.frames, self.first, self.last = 0, None, -1

    def add(self, at, frame):
        import av

        if self.container is None:
            self.container = av.open(str(self.path), "w", format="mp4")
            stream = self.container.add_stream("libx264", rate=30)
            codec = stream.codec_context
            codec.width, codec.height = frame.width - frame.width % 2, frame.height - frame.height % 2
            codec.pix_fmt = "yuv420p"
            codec.time_base = MS
            codec.options = {"preset": "veryfast", "crf": "23"}
            self.stream, self.size = stream, (codec.width, codec.height)
        pts = round((at - self.began) * 1000)
        if pts <= self.last:
            return
        image = frame.reformat(width=self.size[0], height=self.size[1], format="yuv420p")
        image.pts, image.time_base = pts, MS
        for packet in self.stream.encode(image):
            self.container.mux(packet)
        self.frames += 1
        self.last = pts
        if self.first is None:
            self.first = pts

    def close(self):
        if self.container is not None:
            try:
                for packet in self.stream.encode(None):
                    self.container.mux(packet)
            finally:
                self.container.close()

    def describe(self, dropped):
        if not self.frames:
            return None
        span = (self.last - self.first) / 1000
        return {
            "file": "camera.mp4",
            "codec": "h264",
            "width": self.size[0],
            "height": self.size[1],
            "frames": self.frames,
            "dropped": dropped,
            "start_t": self.first / 1000,
            "end_t": self.last / 1000,
            "fps": round((self.frames - 1) / span, 2) if span > 0 else None,
        }


class Sound:
    """16-bit mono WAV at RATE whose first sample is the run's start, with silence where nothing was heard."""

    def __init__(self, path, began):
        self.path, self.began = path, began
        self.file = None
        self.written = self.heard = 0

    def add(self, at, rate, pcm):
        samples = np.frombuffer(pcm, dtype="<i2")
        if rate != RATE:
            count = round(len(samples) * RATE / rate)
            samples = np.interp(np.arange(count) * rate / RATE, np.arange(len(samples)), samples)
            samples = samples.astype("<i2")
        if self.file is None:
            self.file = wave.open(str(self.path), "wb")  # noqa: SIM115
            self.file.setnchannels(1)
            self.file.setsampwidth(2)
            self.file.setframerate(RATE)
        start = round((at - self.began) * RATE) - len(samples)
        if start - self.written > (GAP if self.written else 0):
            self.silence(start - self.written)
        self.file.writeframes(samples.tobytes())
        self.written += len(samples)
        self.heard += len(samples)

    def silence(self, count):
        while count > 0:
            part = min(count, RATE)
            self.file.writeframes(bytes(2 * part))
            self.written += part
            count -= part

    def close(self):
        if self.file is not None:
            self.file.close()

    def describe(self):
        if not self.heard:
            return None
        return {
            "file": "microphone.wav",
            "rate": RATE,
            "seconds": round(self.written / RATE, 3),
            "heard_s": round(self.heard / RATE, 3),
        }


class Footage:
    """Takes frames and sound from the event loop without waiting, and writes them on its own thread."""

    def __init__(self, folder, key, began, reserve):
        folder.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.folder, self.reserve = folder, reserve
        self.video = Video(folder / f"{key}.mp4", began)
        self.sound_file = Sound(folder / f"{key}.wav", began)
        self.items = queue.Queue()
        self.waiting = self.dropped = 0
        self.problems = {}
        self.thread = threading.Thread(target=self.work, name="footage", daemon=True)
        self.thread.start()

    def frame(self, at, frame):
        if self.waiting >= LATE:
            self.dropped += 1
            return
        self.waiting += 1
        self.items.put(("video", at, (frame,)))

    def sound(self, rate, pcm):
        self.items.put(("audio", time.monotonic(), (rate, pcm)))

    def work(self):
        checked = -ROOM
        while (item := self.items.get()) is not None:
            kind, at, data = item
            if kind == "video":
                self.waiting -= 1
            if kind in self.problems:
                continue
            try:
                if time.monotonic() - checked >= ROOM:
                    checked = time.monotonic()
                    if shutil.disk_usage(self.folder).free < self.reserve:
                        raise OSError("Low disk space")
                (self.video if kind == "video" else self.sound_file).add(at, *data)
            except OSError as exc:
                self.problems = {"video": str(exc), "audio": str(exc)}
            except Exception as exc:  # noqa: BLE001
                logging.getLogger(__name__).warning("Run %s stopped: %s", kind, exc)
                self.problems[kind] = "Could not write the " + ("video" if kind == "video" else "sound")
        for part in (self.video, self.sound_file):
            try:
                part.close()
            except Exception as exc:  # noqa: BLE001
                logging.getLogger(__name__).warning("Run footage did not close: %s", exc)

    def close(self):
        """Finish both files, from a worker thread: it waits for everything queued to be written."""
        self.items.put(None)
        self.thread.join()
        return {
            "video": self.video.describe(self.dropped),
            "audio": self.sound_file.describe(),
            "problems": self.problems,
        }
