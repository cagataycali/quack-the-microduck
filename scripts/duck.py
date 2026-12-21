#!/usr/bin/env python3


import argparse
import getpass
import http.client
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app.config import COLORS, ROOT, Config
from deploy import cloudflare, profiles


def compose(env, *args, tunnel=False):
    if not shutil.which("docker"):
        raise ValueError("This command needs Docker Engine and Docker Compose v2 on the Linux host")
    slug = env["DUCK_ID"]
    profiles.validate(slug, env)
    profiles.unique(env, profiles.profiles())

    host = {
        k: v
        for k, v in os.environ.items()
        if k in {"HOME", "PATH", "LANG", "TERM", "XDG_RUNTIME_DIR", "SSH_AUTH_SOCK"}
        or k.startswith("DOCKER_")
    }
    child = {**host, **env, "COMPOSE_DISABLE_ENV_FILE": "1"}
    files = ["compose.yaml", *(["compose.bluetooth.yaml"] if env["DUCK_BLUETOOTH"] == "1" else [])]
    cmd = [
        "docker",
        "compose",
        *(part for name in files for part in ("-f", str(ROOT / name))),
        "-p",
        "microduck-" + slug,
    ]
    if tunnel:
        child["TUNNEL_TOKEN"] = profiles.tunnel_token(slug)
        cmd.extend(["--profile", "tunnel"])
    subprocess.run([*cmd, *args], env=child, cwd=ROOT, check=True)


def probe(env, public=False):
    cfg = Config.env(env)
    conn = (
        http.client.HTTPSConnection(cfg.authority, timeout=5)
        if public
        else http.client.HTTPConnection("127.0.0.1", int(env["DUCK_PORT"]), timeout=5)
    )

    def get(path, expected=200, auth=False):
        headers = {"Host": cfg.authority}
        if auth:
            if public:
                raise ValueError("Refusing to send the owner token over the public route")
            headers["Authorization"] = "Bearer " + cfg.owner
        conn.request("GET", path, headers=headers)
        response = conn.getresponse()
        data = response.read(1024 * 1024)
        if response.status != expected:
            raise ValueError(f"{path} returned HTTP {response.status}, expected {expected}")
        return json.loads(data)

    try:
        if get("/api/health") != {"ok": True}:
            raise ValueError("Health check failed")
        status = get("/api/auth/status")
        if status.get("authenticated") is not False or status.get("preview") is not False:
            raise ValueError("Unexpected anonymous access. Check the host immediately.")
        if status.get("name") != cfg.name:
            raise ValueError("Unexpected dashboard name. Check the tunnel and port.")
        get("/api/telemetry", 401)
        get("/api/camera/snapshot", 401)
        if public:
            return "Public HTTPS and anonymous access checks passed"
        local = get("/api/config", auth=True)
        if any(
            local[k] != getattr(cfg, attr)
            for k, attr in (
                ("id", "slug"),
                ("name", "name"),
                ("origin", "origin"),
                ("mode", "mode"),
                ("allow_motion", "allow_motion"),
                ("robot_id", "robot_id"),
            )
        ):
            raise ValueError("The running dashboard differs from .env. Redeploy this instance.")
        if cfg.mode == "sim":
            expected = {p.stem for p in (ROOT / "app" / "emotions").glob("*.json")}
            loaded = get("/api/telemetry", auth=True).get("expressions", [])
            if not expected or set(loaded) != expected:
                raise ValueError(
                    "Simulator expressions did not load. Check the container asset permissions."
                )
            return f"Authenticated simulation ready with {len(loaded)} expressions"
        end = time.monotonic() + 24
        while True:
            state = get("/api/telemetry", auth=True)
            if state["online"]:
                info = state["version"]
                return (
                    f"Robot connected · API {info.get('api_version')} · "
                    f"camera {'ready' if state['camera'] else 'pending'} · "
                    f"{state['control']['blocked'] or 'waiting for operator'}"
                )
            if time.monotonic() > end:
                raise ValueError("Dashboard ready, robot offline. " + state["error"])
            time.sleep(0.6)
    finally:
        conn.close()


def verify_public(env, timeout=0):
    end = time.monotonic() + timeout
    while True:
        try:
            print(env["DUCK_ORIGIN"], probe(env, public=True))
            return
        except (OSError, http.client.HTTPException, json.JSONDecodeError, ValueError) as exc:
            if time.monotonic() >= end:
                raise ValueError(f"Could not verify {env['DUCK_ORIGIN']}. {exc}") from None
            time.sleep(2)


def provision(env):
    client = cloudflare.api_client(os.getenv("CF_API_TOKEN", ""))
    tunnel_id = cloudflare.provision(
        env, os.getenv("CF_ACCOUNT_ID", ""), os.getenv("CF_ZONE_ID", ""), client
    )
    print(f"Configured {env['DUCK_ORIGIN']} through {tunnel_id}")


def describe(env):
    cfg = Config.env(env)
    mode = "sim" if cfg.mode == "sim" else "robot / gated" if cfg.allow_motion else "robot / read-only"
    route = "configured" if cloudflare.ready(env) else "pending"
    print(f"{cfg.slug}  {cfg.origin}  127.0.0.1:{env['DUCK_PORT']}  {mode}  tunnel {route}")


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Provision, check and run independently named dashboards. Python 3.9+, standard library."
    )
    actions = parser.add_subparsers(dest="action", required=True)
    actions.add_parser("list", help="check all profiles for conflicts without exposing credentials")
    for verb, help_text in (
        ("init", "create an isolated simulation profile"),
        ("attach", "bind a factory ID and LAN host, starting in monitoring mode"),
        ("motion", "permit or disable operator arming on an attached robot"),
        ("token", "print the recovery token to your private terminal"),
        ("tunnel", "save a manually configured tunnel's run token"),
        ("provision", "create a dedicated Cloudflare tunnel and DNS record"),
        ("up", "build and start just the authenticated loopback service"),
        ("deploy", "build and start the service and tunnel, then check HTTPS"),
        ("probe", "check the local service and current telemetry without moving"),
        ("verify", "check public routing and the sign-in requirement"),
        ("logs", "show recent logs for this deployment"),
        ("down", "stop an instance and keep its database and DNS"),
    ):
        sub = actions.add_parser(verb, help=help_text)
        sub.add_argument("slug", nargs="?" if verb not in ("attach", "motion") else None, default="duck")
        if verb == "init":
            sub.add_argument("--name")
            sub.add_argument("--domain", default="example.com")
            sub.add_argument("--port", type=int)
            sub.add_argument("--color", choices=COLORS, default="cream")
        if verb in ("attach", "motion"):
            sub.add_argument("--robot-id", required=True)
        if verb == "attach":
            sub.add_argument("--host", required=True)
        if verb == "motion":
            sub.add_argument("mode", choices=["on", "off"])
    args = parser.parse_args(argv)
    verb = args.action
    if verb == "list":
        all_profiles = profiles.profiles()
        for env in all_profiles.values():
            profiles.unique(env, all_profiles)
            describe(env)
        return
    slug = args.slug
    if verb == "init":
        env = profiles.init(slug, name=args.name, port=args.port, domain=args.domain, color=args.color)
        describe(env)
        print(f"Saved secrets in instances/{slug}/.env. Use a private terminal for make token ID={slug}.")
        return
    env = profiles.read(slug)
    if verb == "token":
        print(env["DUCK_OWNER_TOKEN"])
    elif verb == "tunnel":
        token = getpass.getpass("Cloudflare run token for this tunnel (hidden) ")
        profiles.set_token(env, token.strip())
        describe(env)
    elif verb == "provision":
        provision(env)
    elif verb in ("attach", "motion"):
        if verb == "attach":
            code = getpass.getpass("Factory setup code (hidden) ")
            env = profiles.attach(env, args.host, args.robot_id, code.strip())
        else:
            env = profiles.motion(env, args.robot_id, args.mode == "on")
        describe(env)
        print(f"Saved. Rebuild this instance for changes to take effect with make deploy ID={slug}.")
    elif verb in ("up", "deploy"):
        publish = verb == "deploy"
        provision_needed = publish and not cloudflare.ready(env)
        if provision_needed and not os.getenv("CF_API_TOKEN"):
            if (profiles.folder(slug) / "cloudflare.json").exists():
                raise ValueError("Restore Cloudflare provisioning variables to finish this tunnel")
            raise ValueError(f"Set Cloudflare provisioning variables or run make tunnel ID={slug}")
        compose(env, "up", "--build", "--wait", "--wait-timeout", "120", "dashboard")
        if publish:
            if provision_needed:
                provision(env)
            compose(env, "up", "--wait", "--wait-timeout", "120", tunnel=True)
            verify_public(env, timeout=90)
        else:
            describe(env)
    elif verb == "verify":
        verify_public(env)
    elif verb == "probe":
        print(probe(env))
    elif verb == "logs":
        compose(env, "logs", "--tail=100", tunnel=True)
    elif verb == "down":
        compose(env, "down", tunnel=True)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError, http.client.HTTPException) as exc:
        sys.exit(f"quack-the-microduck · {exc}")
