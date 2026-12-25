import asyncio
import contextlib
import json
import time
from collections import deque
from contextlib import asynccontextmanager
from typing import Literal

from anyio import CancelScope
from fastapi import FastAPI, HTTPException, Query, Request, Response, WebSocket, WebSocketDisconnect
from fastapi.exceptions import RequestValidationError
from fastapi.responses import FileResponse, JSONResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, ConfigDict, Field, ValidationError

from . import keys, mcp_server, names, phones, providers, steps, suggest
from .agent import Brain
from .agents import Agents
from .agents import router as agent_routes
from .arena_api import router as arena_routes
from .auth import Gate
from .config import ROOT, Config
from .control import Command
from .dataset import router as dataset_routes
from .device_voice import barge
from .device_voice import router as device_routes
from .episodes import action_source
from .finder import Finder
from .firmware import Firmware
from .firmware import router as firmware_routes
from .fleet import DuckForm, Fleet, summary
from .guests import CHANGES, Guests, Invitation, Rights, feature_of
from .hardware import Hardware
from .library import Library
from .live_thinker import LiveThinker, Start
from .moves import Lesson, Moves, tipped, verdict
from .networks import router as network_routes
from .protocol import LIGHTS, PAUSE, SOUNDS, TRACKS, Refused, Unsent
from .recorder import router as recorder_routes
from .sim import Simulator
from .store import Store
from .voice import Hangup

# The longest text that a socket acts on, in bytes.
SHORT = 4 << 10
# The longest message of a friend, in characters. The owner pays for reading it.
LONGEST = 4000
# What a page may watch besides the duck and its camera goes with the map. The other views belong to Care.
MAP_VIEWS = ("map", "depth")


def body_limit(path):
    if path in {"/api/chat", "/api/chat/stream"} or path.startswith("/api/runs/"):
        return 16 << 20
    return 64 << 10


class LimitBody:
    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            return await self.app(scope, receive, send)
        remaining = body_limit(scope["path"])

        async def limited():
            nonlocal remaining
            msg = await receive()
            remaining -= len(msg.get("body", b""))
            if remaining < 0:
                raise HTTPException(413, "Request body too large")
            return msg

        return await self.app(scope, limited, send)


class Preferences(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    personality: str
    agent_gestures: bool
    # None leaves a switch as it is.
    agent_moves: bool | None = None
    agent_camera: bool | None = None
    agent_tags: bool | None = None
    agent: providers.ModelChoice | None = None


class Ask(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    message: str = Field(min_length=1)
    peer: str = Field(default="", max_length=64)
    picture: bool = False


class Watch(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    watch: list[Literal["map", "depth", "pad", "updates", "diagnostics", "imu"]] = Field(max_length=6)


class Halt(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    ducks: list[str] = Field(default=[], max_length=16)
    # Which control sent it, for the activity log. release also switches motion off.
    source: Literal["", "button", "space key", "gamepad", "feed", "live", "bar", "take over"] = ""
    release: bool = False


class Idle(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    glances: bool


class LookFor(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    words: list[str] = Field(max_length=20)


def create_app(config: Config | None = None, device=None, hub=None, finder=None):
    cfg = config or Config.env()
    dist = ROOT / "frontend" / "dist"
    public = dist if (dist / "duck.bin").is_file() else ROOT / "frontend" / "public"

    def build(own):
        if device is not None and own.slug == cfg.slug:
            return device
        return Simulator() if own.mode == "sim" else Hardware(own, lambda: firmware.networks)

    @asynccontextmanager
    async def lifespan(app):
        nonlocal store, fleet, moves, guests, brain, agents, firmware
        store = Store(cfg.folder)
        guests = Guests(cfg, store)
        fleet = Fleet(cfg, store, build, uninvite=guests.forget_duck)
        library = Library(cfg.folder, hub)
        moves = Moves(library, store)
        fleet.prepare = moves.prepare
        gate.store, gate.guests, gate.fleet = store, guests, fleet
        firmware = Firmware(fleet, library)
        fleet.disconnect = firmware.disconnect
        fleet.finder = Finder(fleet, finder) if cfg.vision == "locate-anything" else None
        brain = Brain(fleet, moves, firmware)
        agents = Agents(fleet, brain)
        firmware.networks.heard = agents.scans.heard
        app.state.fleet, app.state.gate, app.state.agents, app.state.moves = fleet, gate, agents, moves
        fleet.start()
        jobs = [*agents.jobs(), fleet.sightings.supervise()]
        if fleet.finder:
            jobs.append(fleet.finder.supervise())
        workers = [asyncio.create_task(job) for job in jobs]
        try:
            async with apps.open(agents):
                yield
        finally:
            for task in workers:
                task.cancel()
            await asyncio.gather(*workers, return_exceptions=True)
            await agents.scans.close()
            await agents.devices.close()
            await firmware.close()
            await fleet.close()
            await library.close()
            store.close()

    store = fleet = moves = guests = brain = agents = firmware = None
    app = FastAPI(lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)

    gate = Gate(cfg, None)
    app.include_router(gate.router())
    app.state.sign_in = gate.start_link
    app.include_router(gate.phones.router())
    app.include_router(gate.keys.router())
    apps = mcp_server.Apps(gate)
    mcp_server.routes(app, apps)
    app.include_router(arena_routes(cfg.folder))
    app.include_router(dataset_routes(lambda: fleet.dataset))
    app.include_router(agent_routes(lambda: agents))
    app.include_router(device_routes(lambda: agents, gate))
    app.include_router(firmware_routes(lambda: firmware, lambda req: visitor(req)))
    app.include_router(network_routes(lambda: firmware.networks, gate))
    app.include_router(recorder_routes(lambda key: fleet.ducks[fleet.get(key).cfg.slug].recorder))
    app.add_middleware(LimitBody)

    @app.middleware("http")
    async def protection(req: Request, call_next):
        code = gate.admit(req)
        over_mcp = req.url.path in keys.PATHS
        if over_mcp and code in (401, 429):
            return keys.refusal(code)
        if code:
            return JSONResponse(
                {"detail": "Sign in required" if code == 401 else "Request refused"},
                status_code=code,
                headers={"Cache-Control": "no-store"},
            )
        size = req.headers.get("content-length", "0")
        if not size.isascii() or not size.isdecimal():
            return Response(status_code=400)
        if len(size) > 10 or int(size) > body_limit(req.url.path):
            return Response(status_code=413)
        guest = visitor(req)
        change = guest and req.method not in ("GET", "HEAD")
        part = change and CHANGES.get(feature_of(req.method, req.url.path, guest))
        # Their messages may still say stop, see begin_turn.
        always = ("/api/control/stop", "/api/auth/logout", "/api/chat/stream")
        if change and away(guest) and req.url.path not in always:
            return JSONResponse(
                {"detail": "Wait for the owner to open the dashboard"},
                status_code=409,
                headers={"Cache-Control": "no-store"},
            )
        response = await call_next(req)
        if part and response.status_code < 400 and not req.url.path.startswith("/api/models"):
            store.add(guest.name, "settings", f"Changed something in {part}")
        private = over_mcp or req.url.path.startswith("/api/")
        # A proxy that compresses a stream would hold it back.
        response.headers["Cache-Control"] = ("no-store" if private else "no-cache") + (
            ", no-transform" if over_mcp else ""
        )
        response.headers["X-Content-Type-Options"] = "nosniff"
        response.headers["Referrer-Policy"] = "no-referrer"
        response.headers["X-Frame-Options"] = "DENY"
        response.headers["Permissions-Policy"] = "microphone=(self),camera=(self),geolocation=()"
        response.headers["Content-Security-Policy"] = (
            "default-src 'self'; base-uri 'none'; frame-ancestors 'none'; object-src 'none'; "
            "style-src 'self' 'unsafe-inline'; connect-src 'self' "
            f"{'wss' if cfg.secure else 'ws'}://{cfg.authority}; "
            "img-src 'self' blob: data: https://huggingface.co/datasets/pollen-robotics/robot-previews/ https://*.cdn.hf.co; "
            "media-src 'self' blob: https://huggingface.co https://*.cdn.hf.co; form-action 'self'"
        )
        return response

    @app.exception_handler(RequestValidationError)
    async def invalid(req, exc):
        return JSONResponse({"detail": "Invalid request"}, status_code=422)

    @app.exception_handler(Refused)
    async def refused(req, exc):
        return JSONResponse({"detail": str(exc)}, status_code=409)

    @app.get("/manifest.webmanifest")
    async def manifest():
        return JSONResponse(
            {
                "id": "/",
                "start_url": "/",
                "scope": "/",
                "display": "standalone",
                "name": cfg.name + " · MicroDuck",
                "short_name": cfg.name,
                "background_color": "#f3f6f3",
                "theme_color": "#007642",
                "icons": [
                    {
                        "src": f"/app-icon-{size}.png",
                        "sizes": f"{size}x{size}",
                        "type": "image/png",
                        "purpose": "any maskable",
                    }
                    for size in (192, 512)
                ],
            },
            media_type="application/manifest+json",
        )

    @app.get("/app-icon-{size}.png")
    async def launcher_icon(size: int):
        if size not in (192, 512):
            raise HTTPException(404)
        return FileResponse(public / f"app-icon-{size}.png", media_type="image/png")

    @app.get("/api/health")
    async def health():
        return {"ok": True}

    def away(guest):
        """Whether this friend waits, because the owner lets them in only while they are here."""
        return guest.supervised and not fleet.attended()

    def visitor(req):
        return None if gate.identity(req) else gate.visitor(req)

    @app.get("/api/state")
    @app.get("/api/telemetry")
    async def telemetry(duck: str = ""):
        control = fleet.get(duck)
        control.request_link()
        return control.state()

    @app.get("/api/config")
    async def configuration(req: Request):
        guest = visitor(req)
        shared = {
            "name": cfg.name,
            "id": cfg.slug,
            "origin": cfg.origin,
            "mode": fleet.first.cfg.mode,
            "sounds": SOUNDS,
            "lights": LIGHTS,
            # Phones with an older app read it.
            "preview": False,
            "with_posture": [name for name, keys in TRACKS.items() if any(k.get("skill") for k in keys)],
            "reach": {"head": steps.REACH, "body": steps.POSE, "speed": steps.TOP_SPEED},
        }
        choice = providers.saved(cfg, store)
        if guest:
            # Which service answers is said where a picture goes to it.
            shared["guest"] = {**guest.about(), "model": choice.cloud, "provider": choice.info.label}
            # The pages of the agents show what is set for them.
            if not (guest.may("settings") or guest.may("agents")):
                return shared
        return {
            "guest": None,
            **shared,
            "robot_id": cfg.robot_id if cfg.mode == "robot" else "",
            "allow_motion": cfg.allow_motion,
            "color": fleet.first.cfg.color,
            "model": choice.model if choice.cloud else "local-commands",
            "agent": providers.describe(cfg, store),
            "personality": store.get("personality"),
            "agent_gestures": store.allows("agent_gestures"),
            "agent_moves": store.allows("agent_moves"),
            "agent_tags": store.allows("agent_tags"),
            "agent_camera": store.get("agent_camera", "off") == "on",
        }

    @app.put("/api/config")
    async def change_config(settings: Preferences, req: Request):
        if settings.agent:
            choice = providers.usable(providers.propose(cfg, store, settings.agent))
            providers.save(store, choice)
            store.add(
                "operator", "settings", " · ".join(filter(None, ("Agent", choice.info.label, choice.model)))
            )
            agents.provider_changed()
        store.put("personality", settings.personality.strip())
        store.put("agent_gestures", "on" if settings.agent_gestures else "off")
        for key in ("agent_moves", "agent_camera", "agent_tags"):
            if (on := getattr(settings, key)) is not None:
                store.put(key, "on" if on else "off")
        store.add("operator", "settings", "Updated cockpit preferences")
        return await configuration(req)

    @app.get("/api/ducks")
    async def ducks():
        return fleet.details()

    @app.post("/api/ducks")
    async def add_duck(form: DuckForm, req: Request):
        key = await fleet.add(form)
        if guest := visitor(req):
            guests.lend(guest, key)
        return {**fleet.details(), "id": key}

    @app.put("/api/ducks/{key}")
    async def change_duck(key: str, form: DuckForm):
        await fleet.change(key, form)
        return fleet.details()

    @app.delete("/api/ducks/{key}")
    async def remove_duck(key: str):
        await fleet.remove(key)
        return fleet.details()

    def friends():
        online = {peer.guest.id for peer in fleet.tabs.values() if peer.guest}
        return {"friends": guests.listing(online)}

    @app.get("/api/guests")
    async def list_guests():
        return friends()

    @app.post("/api/guests")
    async def invite(form: Invitation):
        return {"url": guests.invite(form, list(fleet.ducks)), **friends()}

    @app.delete("/api/guests/{key}")
    async def end_visit(key: int):
        guest = guests.remove(key)
        if guest is None:
            raise HTTPException(404, "That invitation is already gone")
        fleet.dismiss(guest)
        return friends()

    @app.put("/api/guests/{key}")
    async def change_guest(key: int, body: Rights):
        # Their page connects again and reads what it may do now.
        fleet.dismiss(guests.change(key, body))
        return friends()

    @app.get("/api/moves/previews")
    async def previews():
        return await moves.library.previews()

    @app.get("/api/moves/gallery")
    async def gallery():
        return await moves.library.gallery()

    @app.get("/api/moves")
    async def search_moves(
        q: str = "", slot: str = "", mode: Literal["walk", "roller"] = "walk", skip: int = Query(0, ge=0)
    ):
        found, more = await moves.library.page(q[:193], 24, slot=slot, mode=mode, skip=skip)
        return {
            "moves": [{**policy.public(), "video": moves.library.video(policy)} for policy in found],
            "more": more,
        }

    @app.post("/api/moves/rehearse")
    async def rehearse(lesson: Lesson, frames: bool = False):
        policy, seconds, _, run = await moves.rehearse(lesson)
        return {
            "name": policy.name,
            "seconds": seconds,
            "ok": run["ok"],
            "travel": run["travel"],
            "height": run["height"],
            "tipped": tipped(run),
            "text": verdict(run),
            **({"frames": run["frames"], "hz": 50} if frames else {}),
        }

    @app.post("/api/moves")
    async def learn(req: Request, lesson: Lesson):
        learned = {}

        async def teach(control):
            learned[control.cfg.slug], text = await moves.learn(control, lesson)
            return text

        if not lesson.ducks:
            raise Refused("Choose a duck first")
        results = await fleet.each(
            [fleet.get(key, visitor(req)) for key in dict.fromkeys(lesson.ducks)], teach
        )
        return {"results": results, "names": learned, "message": summary(results)}

    @app.delete("/api/moves/{duck}/{name}")
    async def forget(req: Request, duck: str, name: str):
        return {"message": await moves.forget(fleet.get(duck, visitor(req)), name)}

    @app.post("/api/models/options")
    async def model_options(body: providers.ModelChoice):
        return providers.generation_options(providers.propose(cfg, store, body))

    @app.post("/api/models")
    async def models(body: providers.ModelChoice):
        return {"models": await providers.catalog(providers.propose(cfg, store, body))}

    @app.get("/api/log")
    async def log(after: int = 0):
        return {"rows": store.recent(after=after)}

    @app.get("/api/chat/history")
    async def history(req: Request, before: int = 0, after: int = 0):
        # What people write to the duck on Telegram is between them and the owner.
        return {
            "rows": store.conversation(
                before, after, private=not (guest := visitor(req)) or guest.may("log")
            )
        }

    @app.delete("/api/chips")
    async def clear_chips(duck: str = ""):
        """Take away what a screen with this duck shows, or without one the screen with the whole flock."""
        for key in {"", fleet.get(duck).cfg.slug} if duck else {""}:
            store.put_chips(key, [])
        return suggest.packet(store)

    @app.get("/api/chat/images/{key}")
    async def chat_image(key: str):
        frame = store.frames.get(key) or store.glimpses.get(key)
        if not frame:
            raise HTTPException(404, "Frame expired")
        _, mime, data = frame
        return Response(data, media_type=mime, headers={"Cache-Control": "private, no-store"})

    def begin_turn(body, req):
        message = body.message
        if not message.strip():
            raise HTTPException(400, "Write a message first")
        peer = fleet.tabs.get(body.peer)
        if guest := visitor(req):
            if peer is None or peer.guest is not guest:
                raise Refused("Dashboard reconnected. Try again.")
            if len(message) > LONGEST:
                raise Refused("That is too long. Split it into shorter messages.")
            if (
                away(guest)
                and names.stop_target(message, [c.cfg.name for c in fleet.visible(guest)]) is None
            ):
                raise Refused("Wait for the owner to open the dashboard")
            return brain.turn(peer, message, picture=body.picture, speaker=guest.name)
        if body.peer and (peer is None or peer.identity != gate.identity(req)):
            raise Refused("Dashboard reconnected. Try again.")
        return brain.turn(peer, message, picture=body.picture)

    @app.post("/api/chat")
    async def chat(body: Ask, req: Request):
        events = [e async for e in begin_turn(body, req)]
        return {
            "reply": "".join(e["text"] for e in events if e["type"] == "text"),
            "tools": [e for e in events if e["type"] == "tool"],
            "images": [image for e in events if e["type"] == "frames" for image in e["images"]],
        }

    @app.post("/api/chat/stream")
    async def stream(body: Ask, req: Request):
        turn, guest = begin_turn(body, req), visitor(req)

        async def lines():
            queue = asyncio.Queue()

            async def work():
                try:
                    async for event in turn:
                        queue.put_nowait(event)
                except Refused as exc:
                    unsent = {"unsent": True} if isinstance(exc, Unsent) else {}
                    queue.put_nowait({"type": "error", "text": str(exc), **unsent})
                finally:
                    queue.put_nowait(None)

            job = asyncio.create_task(work())
            try:
                while True:
                    try:
                        event = await asyncio.wait_for(queue.get(), 10)
                    except TimeoutError:
                        event = {"type": "busy"}
                    if event is None or guest and visitor(req) is not guest:
                        return
                    yield json.dumps(event) + "\n"
            finally:
                job.cancel()
                await asyncio.gather(job, return_exceptions=True)

        return StreamingResponse(
            lines(), media_type="application/x-ndjson", headers={"X-Accel-Buffering": "no"}
        )

    @app.post("/api/control/stop")
    async def stop(req: Request, body: Halt | None = None):
        guest = visitor(req)
        wanted = body.ducks if body else []
        controls = [fleet.get(key, guest) for key in wanted] if wanted else fleet.visible(guest)
        # Only the owner switches motion off for everybody.
        how = {"source": body.source, "release": body.release and not guest} if body else {}
        results = await fleet.stop(controls, guest.name if guest else "operator", **how)
        return JSONResponse(
            {
                "ok": all(r["ok"] for r in results),
                "message": summary(results),
                "detail": summary(results),
                "results": results,
            },
            status_code=200 if all(r["ok"] for r in results) else 409,
        )

    @app.get("/api/camera/snapshot")
    async def snapshot(req: Request, duck: str = ""):
        control = fleet.get(duck, visitor(req))
        control.request_link()
        if not (frame := control.device.snapshot()):
            raise HTTPException(503, "No fresh camera frame")
        return Response(frame, media_type="image/jpeg")

    @app.put("/api/idle/{duck}")
    async def idle(req: Request, duck: str, body: Idle):
        """Whether the duck glances around by itself while it is idle."""
        guest = visitor(req)
        return {
            "message": fleet.get(duck, guest).look_around(body.glances, guest.name if guest else "operator")
        }

    @app.put("/api/look/{duck}")
    async def look_for(req: Request, duck: str, body: LookFor):
        """What to look for in this duck's picture. An empty list means everything."""
        control = fleet.get(duck, visitor(req))
        if not fleet.finder or control.sim:
            raise Refused("Looking for things by name is not set up for this duck")
        fleet.finder.look_for(control.cfg.slug, body.words)
        return fleet.finder.packet(control)

    @app.get("/api/camera/stream")
    async def video(req: Request, duck: str = ""):
        control = fleet.get(duck)
        device = control.device
        control.request_link()
        if not device.snapshot():
            raise HTTPException(503, "No fresh camera frame")

        async def frames():
            last = None
            while gate.identity(req) and (current := device.snapshot()):
                control.request_link()
                if current is not last:
                    yield (
                        b"--duckframe\r\nContent-Type: image/jpeg\r\nContent-Length: "
                        + str(len(current)).encode()
                        + b"\r\n\r\n"
                        + current
                        + b"\r\n"
                    )
                    last = current
                await asyncio.sleep(0.045)

        return StreamingResponse(
            frames(),
            media_type="multipart/x-mixed-replace; boundary=duckframe",
            headers={"X-Accel-Buffering": "no"},
        )

    @app.get("/api/sounds/{name}/{variant}")
    async def voice_sound(name: str, variant: int):
        if name not in SOUNDS or variant not in (0, 1):
            raise HTTPException(404, "Sound unavailable")
        return FileResponse(ROOT / "app" / "sounds" / f"{name}-{variant}.wav", media_type="audio/wav")

    @app.get("/api/emotions/{name}/audio")
    async def emotion_sound(name: str):
        if name not in TRACKS:
            raise HTTPException(404, "Sound unavailable")
        return FileResponse(ROOT / "app" / "emotions" / f"{name}.wav", media_type="audio/wav")

    welcome = gate.who

    async def accept(ws):
        if (
            not gate.host_ok(ws)
            or ws.headers.get("origin") not in (cfg.origin, None)
            or (ws.headers.get("origin") is None and not phones.is_phone(gate.identity(ws)))
            or not welcome(ws)
        ):
            await ws.close(code=4401)
            return False
        await ws.accept()
        return True

    async def read_text(ws, most=SHORT):
        msg = await ws.receive()
        if msg["type"] == "websocket.disconnect":
            raise WebSocketDisconnect(msg["code"])
        if not isinstance(msg.get("text"), str):
            await ws.close(code=1003)
            raise WebSocketDisconnect(1003)
        if len(msg["text"].encode()) > most:
            await ws.close(code=1009)
            raise WebSocketDisconnect(1009)
        return msg["text"]

    @app.websocket("/ws/video")
    async def camera_socket(ws: WebSocket):
        if not await accept(ws):
            return
        previous = previous_time = None
        try:
            control = fleet.get(ws.query_params.get("duck", ""), visitor(ws))
            while True:
                request = await asyncio.wait_for(read_text(ws), 5)
                start = time.monotonic()
                if request not in ("next", "tags"):
                    await ws.close(code=1008)
                    return
                control = fleet.get(control.cfg.slug, visitor(ws))
                control.request_link()
                device = control.device
                device.watch("camera")
                if request == "tags":
                    device.watch("apriltags")
                    device.watch("overlay")
                async with asyncio.timeout(PAUSE):
                    while True:
                        if not welcome(ws):
                            await ws.close(code=4401)
                            return
                        now = time.monotonic()
                        stamp, current, tags = device.frame_time, device.snapshot(), None
                        if request == "tags" and not device.tag_error and now - start < 0.4:
                            reading = device.observation(now, previous_time)
                            if reading[2] is not None:
                                stamp, current, tags = reading
                            elif now - stamp < 0.15:
                                # Its reading is on the way. A picture that goes out without one makes the
                                # overlay blink, so only a stuck detector lets plain video through.
                                current = None
                        if current and current is not previous:
                            break
                        await asyncio.sleep(0.025)
                    if request == "tags":
                        await ws.send_json(
                            {
                                "frame_time": stamp,
                                "frame_age_ms": round((now - stamp) * 1000, 2),
                                "unavailable": device.tag_error,
                                "wait_ms": round((now - start) * 1000, 2),
                                "apriltags": tags,
                            }
                        )
                    await ws.send_bytes(current)
                    previous, previous_time = current, stamp
        except (TimeoutError, Refused):
            await ws.close(code=1013)
        except (WebSocketDisconnect, OSError, RuntimeError):
            pass

    @app.websocket("/ws/thinker")
    async def thinker_socket(ws: WebSocket):
        if not await accept(ws):
            return
        reason = ""
        try:
            body = Start.model_validate_json(await asyncio.wait_for(read_text(ws), 5))
            guest = visitor(ws)
            if guest and not guest.may("agents"):
                raise Refused("The owner did not switch on the agents for you")
            await LiveThinker(agents, body, lambda: gate.who(ws)).run(ws)
        except ValidationError:
            reason = "Check the selected duck and timing."
        except Refused as exc:
            reason = str(exc)
        except TimeoutError:
            reason = "The panel stopped sending media. Check the selected devices and connection."
        except (WebSocketDisconnect, RuntimeError, OSError):
            pass
        with contextlib.suppress(WebSocketDisconnect, RuntimeError, OSError):
            if reason:
                await ws.send_json({"type": "end", "text": reason})
            await ws.close()

    @app.websocket("/ws/voice")
    async def voice_socket(ws: WebSocket):
        if not await accept(ws):
            return
        guest = visitor(ws)
        lock = asyncio.Lock()

        async def say(packet):
            try:
                async with lock, asyncio.timeout(5):
                    if isinstance(packet, bytes):
                        await ws.send_bytes(packet)
                    else:
                        await ws.send_json(packet)
            except (WebSocketDisconnect, RuntimeError, TimeoutError, OSError):
                raise Hangup from None

        async def hear():
            try:
                message = await ws.receive()
            except (WebSocketDisconnect, RuntimeError, OSError):
                raise Hangup from None
            if message.get("bytes") is not None:
                return message["bytes"]
            if (event := barge(message.get("text") or "")) is None:
                raise Hangup
            return event

        try:
            key = await asyncio.wait_for(read_text(ws), 5)
            peer = fleet.tabs.get(key)
            if not peer or peer.who != gate.who(ws):
                raise Refused("Dashboard reconnected. Start voice again.")
            if guest and not guest.may("voice"):
                raise Refused("The owner did not switch on voice calls for you")
            if guest and away(guest):
                raise Refused("Wait for the owner to open the dashboard")

            def there():
                if guest:
                    return visitor(ws) is guest and not away(guest) and peer.id in fleet.tabs
                return gate.identity(ws) and peer.id in fleet.tabs

            await agents.voice.converse(peer, hear, say, there)
        except Refused as exc:
            with contextlib.suppress(Hangup):
                await say({"type": "end", "text": str(exc)})
        except (Hangup, WebSocketDisconnect, TimeoutError):
            pass
        with contextlib.suppress(WebSocketDisconnect, RuntimeError, OSError):
            await ws.close()

    @app.websocket("/ws")
    async def socket(ws: WebSocket):
        if not await accept(ws):
            return
        guest = visitor(ws)
        peer = fleet.join(gate.identity(ws) or "guest", guest)
        if guest:
            guests.seen(guest)
        write_lock = asyncio.Lock()
        running = set()

        def mine():
            return fleet.visible(guest)

        async def send(packet):
            async with write_lock:
                await asyncio.wait_for(ws.send_json(packet), timeout=1)

        async def pump():
            shown = drawn = offered = None
            while True:
                if peer.id not in fleet.tabs or not (
                    gate.visitor(ws) is guest if guest else gate.identity(ws)
                ):
                    await ws.close(code=4401)
                    return

                flock = [control.about() for control in mine()]
                if flock != shown:
                    shown = flock
                    await send({"type": "flock", "ducks": flock})
                talks = guest is None or guest.may("talk")
                if talks and (chips := suggest.packet(store)) != offered:
                    offered = chips
                    await send(chips)
                detailed = len(peer.selected) == 1
                if (
                    detailed
                    and peer.views
                    and (seen := next((c for c in mine() if c.cfg.slug in peer.selected), None))
                ):
                    for view in peer.views:
                        seen.device.watch(view)
                    if "map" in peer.views and (grid := seen.device.grid) is not drawn and grid:
                        drawn = grid
                        await send({"type": "grid", "duck": seen.cfg.slug, "grid": grid})

                await send(
                    {
                        "type": "state",
                        "peer": peer.id,
                        "chat": store.last_chat if talks else 0,
                        # Grows with each turn of a Thinker, so that Talk asks for what it told itself.
                        "mind": sum(
                            s.subject.turns
                            for s in agents.workers.values()
                            if hasattr(s.subject, "turns") and s.subject.control in mine()
                        ),
                        "calls": ", ".join(
                            link.control.cfg.name
                            for link in agents.devices.links.values()
                            if link.wanted and link.control in mine()
                        ),
                        "working": ""
                        if not talks
                        else " · ".join(
                            filter(
                                None,
                                (
                                    *(
                                        f"{s.subject.control.cfg.name} · Thinker"
                                        for s in agents.workers.values()
                                        if (s.subject.thinking or s.subject.analyzing)
                                        and s.subject.control in mine()
                                    ),
                                    "Telegram" if "telegram" in brain.busy else "",
                                    "Chat" if "chat" in brain.busy else "",
                                ),
                            )
                        ),
                        "ducks": {
                            c.cfg.slug: c.live(peer, detailed and c.cfg.slug in peer.selected)
                            for c in mine()
                        },
                    }
                )
                await asyncio.sleep(1 / 15)

        async def handle(cmd, targets, key):
            async def act(control):
                epoch, stamp = targets[control.cfg.slug]
                return await control.perform(peer, cmd.model_copy(update={"epoch": epoch, "stamp": stamp}))

            controls = [c for c in mine() if c.cfg.slug in targets]
            with action_source("manual"):
                results = await fleet.each(controls, act)
            if not results:
                await send({"type": "error", "id": key, "message": "That duck is not on this dashboard"})
            elif not all(r["ok"] for r in results):
                await send({"type": "error", "id": key, "message": summary(results), "results": results})
            elif key:
                await send({"type": "ack", "id": key, "message": summary(results), "results": results})

        async def receive():
            too_long = deque(maxlen=5)
            while True:
                # Closing the socket ends what the page holds, and a person can build a combo longer
                # than SHORT. So it is read, up to what the server takes, and refused with a reason.
                raw = await read_text(ws, most=64 << 10)
                if not welcome(ws):
                    await ws.close(code=4401)
                    return
                if long := len(raw.encode()) > SHORT:
                    now = time.monotonic()
                    if len(too_long) == 5 and now - too_long[0] < 10:
                        await ws.close(code=1009)
                        return
                    too_long.append(now)
                try:
                    packet = json.loads(raw)
                    if not isinstance(packet, dict):
                        raise ValueError
                    if long and packet.get("action") != "stop":
                        key = packet.get("id")
                        key = key if isinstance(key, str) and len(key) <= 80 else ""
                        why = "That is too long to send at once. Split a long combo into shorter ones."
                        await send({"type": "error", "id": key, "message": why})
                        continue
                    if "select" in packet:
                        wanted = Halt(ducks=packet["select"]).ducks
                        peer.selected = [c.cfg.slug for c in mine() if c.cfg.slug in wanted]
                        continue
                    if "watch" in packet:
                        views = Watch.model_validate(packet).watch
                        peer.views = (
                            views
                            if not guest
                            else [v for v in views if guest.may("map" if v in MAP_VIEWS else "care")]
                        )
                        continue
                    key, to = packet.pop("id", ""), packet.pop("to", {})
                    if (
                        not isinstance(key, str)
                        or len(key) > 80
                        or not isinstance(to, dict)
                        or len(to) > 16
                    ):
                        raise ValueError
                    if {"epoch", "stamp"} & packet.keys():
                        raise ValueError
                    cmd = Command.model_validate(packet)
                    if cmd.action in ("stop", "release"):
                        to = {duck: (0, 0) for duck in to}
                    targets = {
                        duck: (Command(action="stop", epoch=epoch, stamp=stamp).epoch, stamp)
                        for duck, (epoch, stamp) in to.items()
                    }
                except (ValidationError, ValueError, TypeError, RecursionError):
                    await send({"type": "error", "message": "Invalid command"})
                    continue

                if cmd.action in ("drive", "release"):
                    await handle(cmd, targets, key)
                elif len(running) < 5 or (cmd.action == "stop" and len(running) < 16):
                    job = asyncio.create_task(handle(cmd, targets, key))
                    running.add(job)
                    job.add_done_callback(running.discard)
                else:
                    await send({"type": "error", "id": key, "message": "Control channel busy"})

        tasks = {asyncio.create_task(pump()), asyncio.create_task(receive())}
        try:
            done, _ = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
            for task in done:
                task.result()
        except (WebSocketDisconnect, RuntimeError, TimeoutError, OSError):
            pass
        finally:
            fleet.leave(peer)
            for task in tasks | running:
                task.cancel()
            with CancelScope(shield=True):
                await asyncio.gather(*tasks, *running, return_exceptions=True)

    app.mount("/assets", StaticFiles(directory=dist / "assets", check_dir=False), name="assets")

    @app.get("/favicon.svg")
    async def icon():
        return FileResponse(public / "favicon.svg")

    @app.get("/duck.bin")
    async def model(req: Request):
        response = FileResponse(
            public / "duck.bin",
            media_type="application/octet-stream",
            stat_result=(public / "duck.bin").stat(),
        )
        if req.headers.get("if-none-match") == response.headers["etag"]:
            return Response(status_code=304, headers={"ETag": response.headers["etag"]})
        return response

    @app.get("/")
    async def index():
        if not (dist / "index.html").is_file():
            return Response("Build the frontend with make web.", status_code=503)
        return FileResponse(dist / "index.html")

    return app
