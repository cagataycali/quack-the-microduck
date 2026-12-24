"""The finder in locate/: its service, with a stand-in for the model."""

import base64
import http.client
import io
import json
import socket
import tempfile
import threading
import time
from pathlib import Path

import pytest
from PIL import Image

import server


class Line(http.client.HTTPConnection):
    def __init__(self, path):
        super().__init__("localhost", timeout=10)
        self.path = path

    def connect(self):
        self.sock = socket.socket(socket.AF_UNIX)
        self.sock.connect(self.path)


def jpeg(size=(96, 54)):
    data = io.BytesIO()
    Image.new("RGB", size).save(data, "JPEG")
    return base64.b64encode(data.getvalue()).decode()


@pytest.fixture
def service():
    looked = []
    gate = threading.Event()
    gate.set()

    def look(image, words):
        looked.append((image.size, words))
        gate.wait(5)
        if words == ["trouble"]:
            raise RuntimeError("out of memory")
        there = "<box><100><200><300><400></box><|im_end|>"
        return [("<box>none</box><|im_end|>" if word == "elephant" else there, len(word)) for word in words]

    # A socket's path may only have about 100 characters.
    with tempfile.TemporaryDirectory(dir="/tmp") as folder:
        desk = server.Desk()
        desk.ready = True
        path = Path(folder) / "s"
        running = server.Server(path, desk)
        threading.Thread(target=running.serve_forever, daemon=True).start()
        threading.Thread(target=desk.work, args=(look,), daemon=True).start()

        def call(method, where, body=None):
            line = Line(str(path))
            line.request(method, where, None if body is None else json.dumps(body))
            got = line.getresponse()
            return got.status, json.loads(got.read())

        call.desk, call.looked, call.gate, call.path = desk, looked, gate, path
        yield call
        running.shutdown()
        running.server_close()


def test_boxes_for_each_word_and_none(service):
    status, said = service("POST", "/locate", {"image": jpeg(), "words": ["sock", "elephant"]})
    assert status == 200 and said["cut"] is False and said["took_ms"] >= 0
    assert said["boxes"] == [{"label": "sock", "box": [0.1, 0.2, 0.3, 0.4], "score": None}]


def test_a_label_is_the_word_as_it_was_sent(service):
    said = service("POST", "/locate", {"image": jpeg(), "words": [" The  Red T. "]})[1]
    assert said["boxes"][0]["label"] == " The  Red T. " and service.looked[0][1] == ["The Red T"]


def test_two_words_for_one_thing_give_one_box(service):
    said = service("POST", "/locate", {"image": jpeg(), "words": ["chair", "office chair", "seat"]})[1]
    assert [box["label"] for box in said["boxes"]] == ["office chair"]


def test_a_long_list(service):
    words = [f"thing {n}" for n in range(80)]
    assert service("POST", "/locate", {"image": jpeg(), "words": words})[0] == 200
    assert service("POST", "/locate", {"image": jpeg(), "words": [*words, "one more"]})[0] == 422


def test_health(service):
    assert service("GET", "/health")[1] == {
        "ready": True,
        "model": "nvidia/LocateAnything-3B",
        "revision": server.REVISION,
        "scores": False,
    }


def test_nothing_before_the_model_is_there(service):
    service.desk.ready = False
    assert service("POST", "/locate", {"image": jpeg(), "words": ["sock"]})[0] == 503


@pytest.mark.parametrize(
    "body",
    [
        {},
        {"words": ["sock"]},
        {"image": jpeg(), "words": []},
        {"image": "!", "words": ["sock"]},
        [],
        {"image": base64.b64encode(b"GIF89a").decode(), "words": ["sock"]},
        {"image": jpeg((10, 10)), "words": ["sock"]},
    ],
)
def test_what_is_no_question(service, body):
    assert service("POST", "/locate", body)[0] == 422 and not service.looked


def test_other_addresses(service):
    assert service("GET", "/")[0] == 404 and service("POST", "/", {})[0] == 404


def test_a_large_picture_is_made_smaller(service):
    service("POST", "/locate", {"image": jpeg((1280, 720)), "words": ["sock"]})
    assert max(service.looked[0][0]) == server.SIDE


def test_nobody_waits_in_line(service):
    service.gate.clear()
    said = []
    first = threading.Thread(
        target=lambda: said.append(service("POST", "/locate", {"image": jpeg(), "words": ["one"]})[0])
    )
    first.start()
    while not service.looked:
        time.sleep(0.01)
    assert service("POST", "/locate", {"image": jpeg(), "words": ["two"]})[0] == 503
    assert service("GET", "/health")[0] == 200
    service.gate.set()
    first.join(5)
    assert said == [200] and len(service.looked) == 1
    assert service("POST", "/locate", {"image": jpeg(), "words": ["three"]})[0] == 200


def test_a_socket_that_was_left_behind_is_replaced(service):
    server.Server(service.path, service.desk).server_close()
    assert service.path.is_socket()


def test_one_bad_picture_does_not_end_it(service):
    assert service("POST", "/locate", {"image": jpeg(), "words": ["trouble"]})[0] == 503
    assert service("POST", "/locate", {"image": jpeg(), "words": ["sock"]})[0] == 200


def test_only_its_own_user_may_use_the_socket(service):
    assert service.path.stat().st_mode & 0o077 == 0
