"""Keys for AI apps that use the ducks over MCP. Each opens /mcp and nothing else, and the owner can remove it."""

import secrets
import time
from collections import deque
from dataclasses import dataclass
from typing import Literal

from fastapi import APIRouter, HTTPException
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field

from .phones import SEEN_EVERY, digest

# Both spellings, so that a slash too many leads to no redirect, which could carry a key over plain HTTP.
PATHS = ("/mcp", "/mcp/")
PREFIX = "quack_"
MOST = 50
# How many wrong keys the dashboard looks up in a minute. A right one always gets in.
WRONG_A_MINUTE = 60


@dataclass(frozen=True)
class Key:
    id: str
    name: str
    access: str


# The demo answers this computer alone, and without a key.
LOCAL_APP = Key("local", "an app on this computer", "act")


class NewKey(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    name: str = Field(min_length=1, max_length=50)
    access: Literal["look", "act"]


def refusal(code):
    """The answer to an app that may not come in."""
    if code == 429:
        text, more = "Too many wrong keys. Try again in a minute.", {"Retry-After": "60"}
    else:
        text = "This needs a key that works. Make one in the dashboard's Settings, under Connect an AI app."
        more = {"WWW-Authenticate": "Bearer"}
    return JSONResponse({"detail": text}, code, headers={"Cache-Control": "no-store", **more})


class Keys:
    def __init__(self, gate):
        self.gate = gate
        self.wrong = deque()
        # Ends what an app does when its key goes. The MCP server puts it here.
        self.cut = None

    def who(self, token):
        """The key that this is, or None. It is found by its digest, so timing tells nothing about it."""
        if not token.startswith(PREFIX) or not token.isascii() or not self.gate.store:
            return None
        row = self.gate.store.api_key_for(digest(token))
        if not row:
            return None
        now = time.time()
        if now - row["seen"] > SEEN_EVERY:
            self.gate.store.api_key_seen(row["id"], now)
        return Key(row["id"], row["name"], row["access"])

    def admit(self, req):
        """Let a request in to /mcp and remember whose it is, or return the status that refuses it."""
        if self.gate.cfg.preview:
            req.state.key = LOCAL_APP
            return None
        scheme, _, token = req.headers.get("authorization", "").partition(" ")
        if scheme.lower() == "bearer" and (key := self.who(token.strip())):
            req.state.key = key
            return None
        now = time.monotonic()
        while self.wrong and now - self.wrong[0] > 60:
            self.wrong.popleft()
        if len(self.wrong) >= WRONG_A_MINUTE:
            return 429
        if token:
            self.wrong.append(now)
        return 401

    def router(self):
        router = APIRouter(prefix="/api/keys")
        gate = self.gate

        @router.get("")
        async def keys():
            return [dict(row) for row in gate.store.api_keys()]

        @router.post("")
        async def make(body: NewKey):
            if gate.cfg.preview:
                raise HTTPException(403, "The demo needs no key. It answers every app on this computer.")
            if len(gate.store.api_keys()) >= MOST:
                raise HTTPException(409, "Remove a key first. There is room for 50.")
            name = " ".join(body.name.split()) or "AI app"
            key, token = secrets.token_hex(8), PREFIX + secrets.token_urlsafe(32)
            gate.store.add_api_key(key, name, digest(token), body.access)
            may = "look and act" if body.access == "act" else "look"
            gate.store.add("owner", "access", f"Made a key for an AI app: {name}, may {may}")
            return {"id": key, "name": name, "access": body.access, "key": token}

        @router.delete("/{key}")
        async def remove(key: str):
            name = gate.store.remove_api_key(key)
            if name is None:
                raise HTTPException(404, "That key is already gone")
            gate.store.add("owner", "access", f"Removed the key of an AI app: {name}")
            if self.cut:
                await self.cut(key)
            return {"ok": True}

        return router
