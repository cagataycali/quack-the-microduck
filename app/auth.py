import hashlib
import hmac
import secrets
import sqlite3
import time
from collections import deque
from typing import Literal

from fastapi import APIRouter, HTTPException, Request, Response
from fido2.server import Fido2Server, reject_cross_origin
from fido2.utils import websafe_encode
from fido2.webauthn import (
    AttestedCredentialData,
    AuthenticationResponse,
    PublicKeyCredentialRpEntity,
    PublicKeyCredentialUserEntity,
    UserVerificationRequirement,
)
from pydantic import BaseModel, ConfigDict, Field

from . import keys, phones
from .config import Config
from .guests import feature_of
from .store import Store


class SignIn(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    token: str = Field(max_length=512)


class Start(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    code: str = Field(min_length=1, max_length=100)


class Join(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    code: str = Field(min_length=1, max_length=100)


class Finish(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    ticket: str = Field(max_length=100)
    credential: dict
    label: str = Field(default="My device", min_length=1, max_length=50)


class Gate:
    max_age = 12 * 3600

    def __init__(self, cfg: Config, store: Store):
        self.cfg = cfg
        self.store = store
        self.guests = self.fleet = None
        self.phones = phones.Phones(self)
        self.keys = keys.Keys(self)
        self.cookie = ("__Host-" if cfg.secure else "") + f"duck-{cfg.slug}"
        if cfg.local:
            # A browser sends the cookies of one port to every other, and two of these can run beside each other.
            self.cookie += "-" + cfg.authority.rpartition(":")[2]
        self.guest_cookie = self.cookie + "-guest"
        # What the link says that opens a dashboard on the computer it runs on. See `start_link`.
        self.start = ""
        self.pending = {}
        self.attempts = deque()
        self.server = Fido2Server(
            PublicKeyCredentialRpEntity(id=cfg.rp, name=f"{cfg.name} · MicroDuck"),
            verify_origin=lambda origin: origin == cfg.origin,
            verify_top_origin=reject_cross_origin,
        )

    def host_ok(self, req):
        return req.headers.get("host") == self.cfg.authority

    def start_link(self):
        """Signs in whoever sees it, as long as this program runs. Only for its own computer, and for nobody to pass on."""
        assert self.cfg.local
        self.start = self.start or secrets.token_urlsafe(24)
        return f"{self.cfg.origin}/#start={self.start}"

    def mark(self, session):
        """What the database keeps of a session, so that an update signs nobody out. A new owner token ends them all."""
        return hmac.new(self.cfg.owner.encode(), session.encode(), hashlib.sha256).hexdigest()

    def check_token(self, value: str):
        return bool(self.cfg.owner and value.isascii() and secrets.compare_digest(value, self.cfg.owner))

    def identity(self, req):
        header = req.headers.get("authorization", "")
        if header.startswith("Bearer "):
            if self.check_token(header[7:]):
                return "service"
            if phone := self.phones.who(header[7:]):
                return phone
        token = req.cookies.get(self.cookie)
        if token and self.store.session(self.mark(token)):
            return token
        return None

    def visitor(self, req):
        token = req.cookies.get(self.guest_cookie)
        return self.guests.find("session", token) if token and self.guests else None

    def who(self, req):
        """The owner's identity or the friend, to compare with the `who` of a page."""
        return self.identity(req) or self.visitor(req)

    def admit(self, req):
        if not self.host_ok(req):
            return 403
        if req.headers.get("origin") not in (None, self.cfg.origin):
            return 403
        path = req.url.path
        # AI apps come in with a key of their own. It opens nothing else, and nothing else opens this.
        if path in keys.PATHS:
            return self.keys.admit(req)
        if not path.startswith("/api/"):
            return
        who = self.identity(req)
        # A key in the Authorization header is never sent by a browser on its own, so requests that
        # carry one need no Origin. Neither does claiming a pairing code, which carries no cookie.
        keyed = who == "service" or phones.is_phone(who)
        if req.method not in ("GET", "HEAD") and not keyed and path != "/api/phones/claim":
            if req.headers.get("origin") != self.cfg.origin:
                return 403
        if phones.is_phone(who) and path.startswith(phones.OWNER_ONLY):
            return 403
        if path in {
            "/api/phones/claim",
            "/api/health",
            "/api/auth/status",
            "/api/auth/token",
            "/api/auth/start",
            "/api/auth/join",
            "/api/auth/login/begin",
            "/api/auth/login/finish",
        }:
            return
        if not who:
            guest = self.visitor(req)
            if not guest:
                return 401
            if feature_of(req.method, path, guest) is None:
                return 403
            # A recording belongs to a duck, and without a name it is the first one's.
            duck = req.query_params.get("duck", "")
            if path.startswith("/api/recordings") and duck not in guest.ducks:
                return 403

    def limit(self):
        now = time.monotonic()
        while self.attempts and now - self.attempts[0] > 60:
            self.attempts.popleft()
        if len(self.attempts) >= 60:
            raise HTTPException(429, "Too many login attempts. Try again in a minute.")
        self.attempts.append(now)

    def remember(self, response, name, value, seconds):
        response.set_cookie(
            name, value, max_age=seconds, path="/", httponly=True, secure=self.cfg.secure, samesite="strict"
        )

    def session(self, response: Response):
        token = secrets.token_urlsafe(32)
        self.store.add_session(self.mark(token), time.time() + self.max_age)
        self.remember(response, self.cookie, token, self.max_age)
        return {"ok": True}

    def router(self):
        router = APIRouter(prefix="/api/auth")

        @router.get("/status")
        async def status(req: Request):
            owner = bool(self.identity(req))
            guest = None if owner else self.visitor(req)
            return {
                "authenticated": owner or guest is not None,
                # Phones with an older app read it.
                "preview": False,
                "guest": guest.about() if guest else None,
                "has_keys": bool(self.store.keys()),
                "name": self.cfg.name,
                "color": self.fleet.first.cfg.color,
            }

        @router.post("/join")
        async def join(body: Join, response: Response):
            self.limit()
            guest, token = self.guests.redeem(body.code)
            if guest is None:
                raise HTTPException(
                    404, "This invitation was already used or has run out. Ask for a new one."
                )
            self.remember(response, self.guest_cookie, token, guest.hours * 3600)
            return {"ok": True}

        @router.post("/token")
        async def token(body: SignIn, response: Response):
            self.limit()
            if not self.check_token(body.token):
                raise HTTPException(401, "Invalid owner token")
            return self.session(response)

        @router.post("/start")
        async def start(body: Start, response: Response):
            self.limit()
            if not self.start or not secrets.compare_digest(body.code.encode(), self.start.encode()):
                raise HTTPException(401, "This link is from an earlier start. Use the one in the terminal.")
            return self.session(response)

        @router.post("/logout")
        async def logout(req: Request, response: Response):
            if self.identity(req):
                self.store.end_sessions(self.mark(req.cookies.get(self.cookie, "")))
                response.delete_cookie(
                    self.cookie, path="/", secure=self.cfg.secure, httponly=True, samesite="strict"
                )
            elif guest := self.visitor(req):
                self.fleet.dismiss(guest)
                self.guests.remove(guest.id, "Left")
                response.delete_cookie(
                    self.guest_cookie, path="/", secure=self.cfg.secure, httponly=True, samesite="strict"
                )
            return {"ok": True}

        @router.get("/credentials")
        async def passkeys():
            return [
                {"id": k["id"], "label": k["label"], "created": k["created"]} for k in self.store.keys()
            ]

        @router.delete("/credentials/{key}")
        async def remove(key: str):
            if not self.store.remove_key(key):
                raise HTTPException(404, "Passkey not found")
            self.store.end_sessions()
            self.pending.clear()
            self.store.add("owner", "access", "Removed a passkey and signed out all browsers")
            return {"ok": True}

        @router.post("/{operation}/begin")
        async def begin(operation: Literal["register", "login"], req: Request):
            self.limit()
            credentials = [AttestedCredentialData(k["data"]) for k in self.store.keys()]
            opts = {"credentials": credentials, "user_verification": UserVerificationRequirement.REQUIRED}
            account = None
            if operation == "register":
                account = self.identity(req)
                if not account:
                    raise HTTPException(401, "Sign in first")
                uid = hashlib.sha256(f"{self.cfg.slug}@{self.cfg.rp}".encode()).digest()
                user = PublicKeyCredentialUserEntity(
                    id=uid, name=f"owner@{self.cfg.rp}", display_name=self.cfg.name
                )
                options, state = self.server.register_begin(user, **opts)
            else:
                if not credentials:
                    raise HTTPException(409, "Use the owner token to enroll a device first")
                options, state = self.server.authenticate_begin(**opts)
            now = time.monotonic()
            self.pending = {k: v for k, v in self.pending.items() if v[0] > now}
            ticket = secrets.token_urlsafe(32)
            self.pending[ticket] = (now + 90, operation, account, state)
            return {"ticket": ticket, "options": dict(options)["publicKey"]}

        @router.post("/{operation}/finish")
        async def finish(
            operation: Literal["register", "login"], body: Finish, req: Request, response: Response
        ):
            self.limit()
            pending = self.pending.pop(body.ticket, None)
            if not pending or pending[0] < time.monotonic() or pending[1] != operation:
                raise HTTPException(400, "Challenge expired. Try again.")
            _, _, account, state = pending
            try:
                if operation == "register":
                    if not account or account != self.identity(req):
                        raise ValueError("session changed")
                    data = self.server.register_complete(state, body.credential)
                    cred = data.credential_data
                    if not cred or len(self.store.keys()) >= 20:
                        raise ValueError("cannot store passkey")
                    key_id = websafe_encode(cred.credential_id)
                    self.store.add_key(key_id, body.label, bytes(cred), data.counter)
                    self.store.add("owner", "access", "Added a passkey")
                    return {"ok": True}
                rows = self.store.keys()
                login = AuthenticationResponse.from_dict(body.credential)
                cred = self.server.authenticate_complete(
                    state, [AttestedCredentialData(k["data"]) for k in rows], login
                )
                key = websafe_encode(cred.credential_id)
                previous = next(k["counter"] for k in rows if k["id"] == key)
                count = login.response.authenticator_data.counter
                if previous and count <= previous:
                    raise ValueError("unexpected signature counter")
                self.store.change_count(key, count)
            except (ValueError, KeyError, TypeError, AttributeError, IndexError, sqlite3.IntegrityError):
                raise HTTPException(400, "Passkey verification failed") from None
            return self.session(response)

        return router
