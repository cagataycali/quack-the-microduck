import base64
import binascii
import json
import re
import secrets
import time
from collections import OrderedDict

SECRET = re.compile(r"password|secret|token|api[_-]?key|authorization|credential|cookie", re.I)
IMAGE_TYPES = {"jpeg", "png", "webp", "gif"}
MAX_FRAME = 4 << 20


class Frames:
    def __init__(self):
        self.items = OrderedDict()
        self.size = 0

    def prune(self):
        while self.items and (
            self.size > 24 << 20 or next(iter(self.items.values()))[0] <= time.monotonic()
        ):
            _, (_, _, data) = self.items.popitem(last=False)
            self.size -= len(data)

    def get(self, key):
        self.prune()
        return self.items.get(key)

    def keep(self, image, label):
        fmt = image.get("format")
        source = image.get("source")
        data = source.get("bytes") if isinstance(source, dict) else None
        if not isinstance(fmt, str) or fmt not in IMAGE_TYPES:
            return
        if isinstance(data, str) and len(data) < MAX_FRAME * 2:
            try:
                data = base64.b64decode(data, validate=True)
            except (ValueError, binascii.Error):
                return
        if not isinstance(data, bytes) or not 0 < len(data) <= MAX_FRAME:
            return
        key = secrets.token_urlsafe(24)
        self.items[key] = (time.monotonic() + 900, "image/" + fmt, data)
        self.size += len(data)
        self.prune()
        return {"key": key, "label": label[:100] or "Camera frame"}


class Turn:
    def __init__(self, frames):
        self.frames = frames
        self._parts = []
        self.chunks = []
        self.running = {}
        self.structured = False
        self.streamed = False
        self.thoughts = []
        self.explained = False

    def display(self, value, images, label="", depth=0):
        if depth > 8:
            return "…"
        if isinstance(value, dict):
            if "source" in value and "format" in value:
                if self.frames and len(images) < 24 and (image := self.frames.keep(value, label)):
                    images.append(image)
                return "[image]"
            return {
                k: "[private]" if SECRET.search(k) else self.display(v, images, k, depth + 1)
                for k, v in value.items()
                if k not in {"reasoningContent", "redactedContent"}
            }
        if isinstance(value, list):
            return [self.display(v, images, label, depth + 1) for v in value]
        if isinstance(value, str):
            if value.startswith("data:image/"):
                media, _, data = value.partition(",")
                return self.display(
                    {"format": media[11:].partition(";")[0], "source": {"bytes": data}}, images, label
                )
            return value
        return value if isinstance(value, (bool, int, float)) else None

    def content(self, blocks, images):
        lines = []
        for block in blocks:
            if "text" in block:
                lines.append(block["text"])
            elif "image" in block:
                label = lines[-1] if lines and len(lines[-1]) <= 100 else ""
                self.display(block["image"], images, label)
                if label and (", frame " in label or len(lines) > 1):
                    lines.pop()
            elif "json" in block:
                lines.append(json.dumps(self.display(block["json"], images), indent=2, ensure_ascii=False))
        return "\n".join(lines)

    @property
    def parts(self):
        if self.chunks:
            text = "".join(self.chunks)
            if self._parts and self._parts[-1]["type"] == "text":
                self._parts[-1]["text"] += text
            else:
                self._parts.append({"type": "text", "text": text})
            self.chunks.clear()
        return self._parts

    def text(self, chunk):
        self.chunks.append(chunk)
        return {"type": "text", "text": chunk}

    def reason(self, text):
        """How the model came to what follows."""
        if not text.strip():
            return None
        part = {"type": "reasoning", "text": text.strip()}
        self.parts.append(part)
        return part

    def reasoned(self, blocks=()):
        """What the model shared of its reasoning, before the words or the tools it led to."""
        text = "".join(self.thoughts)
        if not text and not self.explained:
            shared = [(b.get("reasoningContent") or {}).get("reasoningText") or {} for b in blocks]
            text = "\n\n".join(t["text"] for t in shared if t.get("text"))
        self.thoughts.clear()
        if part := self.reason(text):
            self.explained = True
            yield part

    def events(self, event):
        if thought := event.get("reasoningText"):
            self.thoughts.append(thought)
        if chunk := event.get("data"):
            yield from self.reasoned()
            self.streamed = True
            yield self.text(chunk)
        message = event.get("message") or {}
        if message.get("role") == "assistant":
            yield from self.reasoned(message["content"])
            for block in message["content"]:
                if not self.streamed and block.get("text"):
                    yield self.text(block["text"])
                if not (use := block.get("toolUse")):
                    continue
                self.structured = True
                key = use["toolUseId"]
                name = use["name"].removeprefix("duck_")
                images = []
                args = self.display(use.get("input", {}), images)
                for i, image in enumerate(images, 1):
                    image["label"] = f"Tool input {i}"
                formatted = json.dumps(args, indent=2, ensure_ascii=False) if args else ""
                part = {"type": "tool_start", "id": key, "name": name, "input": formatted, "images": images}
                self.running[key] = (time.monotonic(), len(self.parts))
                self.parts.append(part)
                yield part
            self.streamed = self.explained = False
        elif message.get("role") == "user":
            for block in message["content"]:
                result = block.get("toolResult")
                if not result or not (pending := self.running.pop(result["toolUseId"], None)):
                    continue
                start, index = pending
                part = self.parts[index]
                images = list(part["images"])
                text = self.content(result.get("content", []), images)
                if part["name"] == "recall":
                    text = "Checked saved notes"
                self.parts[index] = {
                    **part,
                    "type": "tool",
                    "images": images,
                    "ok": result.get("status", "success") == "success",
                    "text": text,
                    "ms": round((time.monotonic() - start) * 1000),
                }
                yield self.parts[index]

    def interrupted(self):
        return [
            {
                **part,
                "type": "tool",
                "ok": False,
                "text": "No result received. Check the duck before retrying.",
            }
            if part["type"] == "tool_start"
            else part
            for part in self.parts
        ]

    def summaries(self, queue):
        while not queue.empty():
            summary = queue.get_nowait()
            if not self.structured:
                self.parts.append(summary)
                yield summary
