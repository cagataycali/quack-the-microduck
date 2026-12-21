import asyncio
import base64
import json
import math
import struct
import time

import httpx

import app.telegram as telegram_module

TOKEN = "123456789:" + "AbCdEfGh_-" * 4


class FakeTelegram:
    def __init__(self, patch=setattr):
        self.updates, self.sent, self.fail = [], [], {}
        self.number = 0
        client = httpx.AsyncClient
        patch(
            telegram_module.httpx,
            "AsyncClient",
            lambda **kw: client(**{"transport": httpx.MockTransport(self.answer), **kw}),
        )

    def message(self, user, text="", *, chat="private", age=0, **extra):
        self.number += 1
        self.updates.append(
            {
                "update_id": self.number,
                "message": {
                    "message_id": self.number,
                    "date": int(time.time()) - age,
                    "text": text,
                    "from": {"id": user, "first_name": f"Person{user}"},
                    "chat": {"id": user, "type": chat},
                    **extra,
                },
            }
        )

    async def answer(self, request):
        assert request.url.host == "api.telegram.org"
        if request.url.path.startswith("/file/"):
            return httpx.Response(200, content=b"\xff\xd8photo")
        assert request.url.path.startswith(f"/bot{TOKEN}/")
        method = request.url.path.rsplit("/", 1)[1]
        if method in self.fail:
            code = self.fail[method]
            return httpx.Response(code, json={"ok": False, "error_code": code, "description": TOKEN})
        if method == "getUpdates":
            offset = json.loads(request.content)["offset"]
            ready = [u for u in self.updates if u["update_id"] >= offset]
            await asyncio.sleep(0 if ready else 0.01)
            return httpx.Response(200, json={"ok": True, "result": ready})
        self.sent.append((method, request.content))
        result = {"getMe": {"username": "test_duck_bot"}, "getFile": {"file_path": "photos/1.jpg"}}
        return httpx.Response(200, json={"ok": True, "result": result.get(method, True)})

    def texts(self, user=None):
        bodies = [json.loads(body) for method, body in self.sent if method == "sendMessage"]
        return [b["text"] for b in bodies if user in (None, b["chat_id"])]


class FakeSpeech:
    def __init__(self, script=None):
        self.script, self.heard = script, 0
        self.received, self.queue, self.closed = [], asyncio.Queue(), False

    async def send(self, raw):
        event = json.loads(raw)
        self.received.append(event)
        if event["type"] == "session.update":
            self.push(type="session.updated")

        if (
            event["type"] == "input_audio_buffer.append"
            and self.script
            and any(base64.b64decode(event["audio"]))
        ):
            self.heard += 1
            if self.heard == 5:
                self.script(self)

    def push(self, **event):
        self.queue.put_nowait(json.dumps(event))

    async def recv(self):
        return await self.queue.get()

    async def close(self):
        self.closed = True


def chirp_reply(socket):
    tone = b"".join(struct.pack("<h", int(6000 * math.sin(i / 8))) for i in range(7200))
    socket.push(type="input_audio_buffer.speech_started", item_id="q1")
    socket.push(
        type="conversation.item.input_audio_transcription.completed",
        item_id="q1",
        transcript="Can you chirp for me?",
    )
    socket.push(type="response.created", response={"id": "r1"})
    socket.push(
        type="response.output_audio.delta",
        response_id="r1",
        item_id="a1",
        content_index=0,
        delta=base64.b64encode(tone).decode(),
    )
    socket.push(
        type="response.output_audio_transcript.delta",
        response_id="r1",
        item_id="a1",
        content_index=0,
        delta="Sure, here it comes.",
    )
    socket.push(
        type="response.output_item.done",
        item={
            "type": "function_call",
            "status": "completed",
            "call_id": "c1",
            "name": "duck_sound",
            "arguments": '{"sound":"chirp"}',
        },
    )
    socket.push(
        type="response.done",
        response={
            "id": "r1",
            "status": "completed",
            "output": [
                {
                    "type": "message",
                    "role": "assistant",
                    "content": [{"type": "output_audio", "transcript": "Sure, here it comes."}],
                }
            ],
        },
    )
