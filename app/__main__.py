import argparse
import os
import secrets
import socket
import threading
import time
import webbrowser
from dataclasses import replace
from importlib import import_module
from pathlib import Path

import uvicorn

from .config import ROOT, Config
from .live_thinker import CHUNK_BYTES
from .server import create_app


def dashboard_server(app, port):
    return uvicorn.Server(
        uvicorn.Config(
            app,
            host="127.0.0.1",
            port=port,
            workers=1,
            access_log=False,
            proxy_headers=False,
            ws_max_size=2 * CHUNK_BYTES,
            timeout_graceful_shutdown=5,
        )
    )


def at_home(origin):
    """The dashboard that `make start` runs on somebody's own computer: a simulated duck, and nothing to set up.

    Its owner token stays in its data folder, so that a browser is still signed in after the next start.
    """
    folder = Path(os.getenv("DUCK_DATA") or ROOT / ".data") / "local"
    folder.mkdir(mode=0o700, parents=True, exist_ok=True)
    token = folder / "owner-token"
    if not token.exists():
        with open(os.open(token, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w") as file:
            file.write(secrets.token_urlsafe(32))
    values = {**os.environ, "DUCK_ORIGIN": origin, "DUCK_OWNER_TOKEN": token.read_text().strip()}
    return replace(Config.env(values), folder=folder)


def answers(port):
    with socket.socket() as probe:
        return probe.connect_ex(("127.0.0.1", port)) == 0


def show(link, port):
    """Open the dashboard in the browser as soon as it answers."""

    def wait():
        for _ in range(240):
            if answers(port):
                return webbrowser.open(link)
            time.sleep(0.25)

    threading.Thread(target=wait, daemon=True).start()


def main():
    parser = argparse.ArgumentParser(
        description="Run the dashboard. Without settings it starts on this computer."
    )
    parser.add_argument("--port", type=int, default=int(os.getenv("DUCK_PORT", "8098")))
    parser.add_argument("--open", action="store_true", help="Open it in the browser, signed in")
    parser.add_argument("--vite", action="store_true", help="Accept the loopback Vite development origin")
    args = parser.parse_args()
    if not 1024 <= args.port <= 65535:
        parser.error("Use an unprivileged dashboard port")
    if answers(args.port):
        parser.exit(
            1,
            f"Something already runs on port {args.port}, perhaps your dashboard. Stop it, or choose another port.\n",
        )
    origin = os.getenv("DUCK_ORIGIN")
    if args.vite and origin:
        parser.error("--vite is only for a dashboard on this computer")
    origin = origin or f"http://127.0.0.1:{5173 if args.vite else args.port}"
    if os.getenv("DUCK_ORIGIN") or os.getenv("DUCK_OWNER_TOKEN"):
        cfg = Config.env({**os.environ, "DUCK_ORIGIN": origin})
    else:
        cfg = at_home(origin)
    if cfg.mode == "robot":
        for dependency in ("aiortc", "noise.connection", "PIL.Image"):
            import_module(dependency)
    app = create_app(cfg)
    print(f"{cfg.name} · {cfg.mode} · {cfg.origin}", flush=True)
    if cfg.local:
        link = app.state.sign_in()
        print(f"\nOpen your dashboard with this link, which signs you in:\n\n  {link}\n", flush=True)
        if args.open:
            show(link, args.port)
    dashboard_server(app, args.port).run()


if __name__ == "__main__":
    main()
