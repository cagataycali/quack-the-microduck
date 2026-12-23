"""Phones paired with the dashboard, such as a mobile app. Each holds its own key, which the owner
can revoke, so the owner token never has to leave the host."""

import hashlib
import secrets
import time
from urllib.parse import urlencode

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, ConfigDict, Field

# How long a pairing code, shown as a QR code in Settings, can be used.
PAIRING_SECONDS = 300
# How often a phone's "last used" time is written, at most, in seconds.
SEEN_EVERY = 60
# What every phone identity starts with.
PREFIX = "phone:"
# What a phone may not do with its key: pair or remove phones, or manage passkeys and the keys of AI apps.
OWNER_ONLY = ("/api/phones", "/api/keys", "/api/auth/credentials", "/api/auth/register")


class Pairing(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    name: str = Field(min_length=1, max_length=50)


class Claim(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    code: str = Field(min_length=1, max_length=100)


def digest(token):
    return hashlib.sha256(token.encode()).hexdigest()


def is_phone(identity):
    return isinstance(identity, str) and identity.startswith(PREFIX)


class Phones:
    def __init__(self, gate):
        self.gate = gate
        # Pairing codes waiting to be claimed: code -> (expires, the name the owner gave the phone).
        self.codes = {}

    def who(self, token):
        """The identity of the phone holding this key, or None."""
        if not token.isascii() or not self.gate.store:
            return None
        row = self.gate.store.phone_for(digest(token))
        if not row:
            return None
        now = time.time()
        if now - row["seen"] > SEEN_EVERY:
            self.gate.store.phone_seen(row["id"], now)
        return PREFIX + row["id"]

    def router(self):
        router = APIRouter(prefix="/api/phones")
        cfg = self.gate.cfg

        @router.get("")
        async def phones():
            return [dict(row) for row in self.gate.store.phones()]

        @router.post("/pairing")
        async def pair(body: Pairing):
            if cfg.preview:
                raise HTTPException(
                    403, "Pair a phone with a deployed dashboard. This preview only answers this computer."
                )
            now = time.monotonic()
            self.codes = {code: pending for code, pending in self.codes.items() if pending[0] > now}
            code = secrets.token_urlsafe(24)
            self.codes[code] = (now + PAIRING_SECONDS, body.name.strip() or "Phone")
            return {
                "link": "quack://pair?" + urlencode({"url": cfg.origin, "code": code}),
                "expires_in": PAIRING_SECONDS,
            }

        @router.post("/claim")
        async def claim(body: Claim):
            self.gate.limit()
            pending = self.codes.pop(body.code, None)
            if not pending or pending[0] < time.monotonic():
                raise HTTPException(
                    404, "This pairing code was already used or has run out. Show a new one in Settings."
                )
            name = pending[1]
            token, key = secrets.token_urlsafe(32), secrets.token_hex(8)
            self.gate.store.add_phone(key, name, digest(token))
            self.gate.store.add("owner", "access", f"Paired a phone: {name}")
            return {"token": token, "id": key, "name": name, "dashboard": cfg.name, "url": cfg.origin}

        @router.delete("/{key}")
        async def remove(key: str):
            if not self.gate.store.remove_phone(key):
                raise HTTPException(404, "Phone not found")
            self.gate.store.add("owner", "access", "Removed a phone")
            return {"ok": True}

        return router
