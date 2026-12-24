"""Finds anything in a picture, over a Unix socket. No network, no pictures kept.

GET  /health  {"ready": bool, "model": str, "revision": str, "scores": false}
POST /locate  {"image": "<JPEG in base64>", "words": ["sock", "white basket"]}
     200      {"boxes": [{"label": "sock", "box": [0.31, 0.14, 0.69, 0.9], "score": null}], "took_ms": 640, "cut": false}
     422      the picture or the words are no good
     503      the model is loading, or looks at another picture

A label is the word exactly as it was sent. Corners go from 0 to 1: left, top, right, bottom. A word without a box was
not found. `cut` says that an answer was ended early, so there may be more. The model gives no scores.

Up to 80 words at once. Of two words for the same thing only the surer one keeps its box."""

import base64
import binascii
import io
import json
import os
import socket
import threading
import time
from http.server import BaseHTTPRequestHandler
from pathlib import Path
from socketserver import ThreadingMixIn, UnixStreamServer

from PIL import Image

import answer

SOCKET, WEIGHTS = Path("/run/locate/finder.sock"), "/weights"
# The longest side the model sees. Smaller is quicker and loses small things.
SIDE = 960
MODEL = "nvidia/LocateAnything-3B"
REVISION = "c32291ca5e996f5a7a485845b4f57a233936bba0"
BYTES, PIXELS = 12_000_000, 4096


class Refused(Exception):
    def __init__(self, status, why):
        super().__init__(why)
        self.status = status


def picture(data):
    try:
        found = Image.open(io.BytesIO(base64.b64decode(data, validate=True)), formats=["JPEG"])
        if max(found.size) > PIXELS or min(found.size) < 28:
            raise Refused(422, f"Send a picture with sides from 28 to {PIXELS} pixels")
        found = found.convert("RGB")
    except (TypeError, ValueError, OSError, binascii.Error) as exc:
        raise Refused(422, "Send a JPEG in base64") from exc
    if max(found.size) > SIDE:
        found.thumbnail((SIDE, SIDE), Image.Resampling.BICUBIC)
    return found


class Desk:
    """One picture at a time. Nobody waits in line, because a picture that had to wait would be out of date."""

    def __init__(self):
        self.taken = threading.Lock()
        self.given, self.done = threading.Event(), threading.Event()
        self.job = self.result = None
        self.ready = False
        self.error = ""

    def ask(self, image, words):
        if not self.ready:
            raise Refused(503, self.error or "The model is still loading")
        if not self.taken.acquire(blocking=False):
            raise Refused(503, "The model looks at another picture")
        try:
            self.job, self.result = (image, words), None
            self.done.clear()
            self.given.set()
            # Without a time limit: the next picture may only come when this one is through.
            self.done.wait()
            if self.result is None:
                raise Refused(503, "The model could not look at this picture")
            return self.result
        finally:
            self.taken.release()

    def work(self, look):
        """Runs on the main thread, which also loaded the model."""
        while True:
            self.given.wait()
            self.given.clear()
            image, words = self.job
            began = time.monotonic()
            try:
                found, cut = [], False
                for word, (text, sure) in zip(
                    words, look(image, [answer.clean(word) for word in words]), strict=True
                ):
                    boxes, short = answer.read(text)
                    found += [(sure, word, box) for box in boxes]
                    cut = cut or short
                boxes = [{"label": word, "box": box, "score": None} for _, word, box in answer.tidy(found)]
                took = round((time.monotonic() - began) * 1000)
                self.result = {"boxes": boxes, "took_ms": took, "cut": cut}
            except Exception as exc:  # One bad picture must not end the service.
                print(f"Could not look: {type(exc).__name__}", flush=True)
            finally:
                self.job = None
                self.done.set()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    timeout = 70

    def reply(self, status, data):
        body = json.dumps(data).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        desk = self.server.desk
        if self.path != "/health":
            return self.reply(404, {"error": "Not here"})
        self.reply(200, {"ready": desk.ready, "model": MODEL, "revision": REVISION, "scores": False})

    def do_POST(self):
        try:
            size = int(self.headers.get("Content-Length") or 0)
            if not 0 < size <= BYTES:
                # What was sent is not read, so nothing more can follow on this connection.
                self.close_connection = True
                raise Refused(422, "Send a picture to /locate")
            sent = self.rfile.read(size)
            if self.path != "/locate":
                raise Refused(404, "Send a picture to /locate")
            try:
                asked = json.loads(sent)
                words = answer.check(asked["words"])
                image = picture(asked["image"])
            except (ValueError, KeyError, TypeError) as exc:
                raise Refused(
                    422, str(exc) if type(exc) is ValueError else "Send an image and words"
                ) from exc
            self.reply(200, self.server.desk.ask(image, words))
        except Refused as exc:
            self.reply(exc.status, {"error": str(exc)})

    def address_string(self):
        return "socket"

    def log_message(self, *_):
        """What people look for and when is nobody else's business."""


class Server(ThreadingMixIn, UnixStreamServer):
    daemon_threads = True

    def __init__(self, path, desk):
        self.desk = desk
        path.parent.mkdir(parents=True, exist_ok=True)
        if path.is_socket():
            path.unlink()
        before = os.umask(0o177)
        try:
            super().__init__(str(path), Handler)
        finally:
            os.umask(before)

    def get_request(self):
        found, _ = self.socket.accept()
        found.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 1 << 16)
        return found, ("socket", 0)


def main():
    desk = Desk()
    server = Server(SOCKET, desk)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        from engine import Engine

        engine = Engine(WEIGHTS)
        # The first look is slow, so it is made on an empty picture before anybody waits.
        for words in (["sock"], list(answer.USUAL)):
            engine.ask(Image.new("RGB", (SIDE, SIDE * 9 // 16)), words)
    except Exception as exc:
        desk.error = f"The model could not be loaded: {type(exc).__name__}"
        print(desk.error, exc, flush=True)
        threading.Event().wait()
    desk.ready = True
    print(f"Ready after {engine.loaded:.1f} s", flush=True)

    desk.work(lambda image, words: engine.ask(image, words, answer.limits(words)))


if __name__ == "__main__":
    main()
