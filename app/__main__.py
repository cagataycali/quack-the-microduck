import argparse
import os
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


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--preview", action="store_true", help="Run a local simulator with Strands")
    parser.add_argument("--port", type=int, default=int(os.getenv("DUCK_PORT", "8098")))
    parser.add_argument("--vite", action="store_true", help="Accept the loopback Vite development origin")
    args = parser.parse_args()
    if args.vite and not args.preview:
        parser.error("--vite is restricted to local preview")
    if not 1024 <= args.port <= 65535:
        parser.error("Use an unprivileged dashboard port")
    if args.preview:
        origin = f"http://127.0.0.1:{5173 if args.vite else args.port}"
        # DUCK_DATA moves the preview's data too, so a script can start from nothing (frontend/tools/scenes.mjs).
        data = Path(os.getenv("DUCK_DATA") or ROOT / ".data")
        cfg = Config("duck", "Duck", origin, data / "preview", preview=True)
    else:
        cfg = Config.env()
    if cfg.mode == "robot":
        for dependency in ("aiortc", "noise.connection", "PIL.Image"):
            import_module(dependency)
    print(f"{cfg.name} · {cfg.mode} · {cfg.origin}", flush=True)
    dashboard_server(create_app(cfg), args.port).run()


if __name__ == "__main__":
    main()
