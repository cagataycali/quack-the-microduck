import http.client
import json
import re
import uuid
from urllib.parse import urlencode

from . import profiles


def api_client(api_token):
    if not api_token or not api_token.isascii() or not api_token.isprintable():
        raise ValueError("Set CF_API_TOKEN on the deployment host")

    def request(method, path, body=None):
        conn = http.client.HTTPSConnection("api.cloudflare.com", timeout=20)
        try:
            conn.request(
                method,
                "/client/v4" + path,
                json.dumps(body) if body is not None else None,
                {
                    "Authorization": "Bearer " + api_token,
                    "Content-Type": "application/json",
                    "User-Agent": "quack-the-microduck/1",
                },
            )
            result = conn.getresponse()
            if result.status not in (200, 201):
                raise ValueError(f"Cloudflare rejected {method} {path} (HTTP {result.status})")
            data = json.loads(result.read(1024 * 1024))
            if data.get("success") is not True or "result" not in data:
                raise ValueError(f"Unexpected Cloudflare response to {method} {path}")
            return data["result"]
        finally:
            conn.close()

    return request


def ready(env):
    slug = env["DUCK_ID"]
    path = profiles.folder(slug) / "cloudflare.json"
    has_token = bool(profiles.tunnel_token(slug))
    if not path.exists():
        return has_token
    meta = json.loads(profiles.read_secret(path))
    route = meta["context"]
    if (
        route["hostname"] != profiles.validate(slug, env).authority
        or route["service"] != "http://127.0.0.1:" + env["DUCK_PORT"]
    ):
        raise ValueError("Tunnel targets another port or domain. Check cloudflare.json")
    return has_token and meta.get("configured") is True and meta.get("dns") is True


def provision(env, account, zone, api):
    slug = env["DUCK_ID"]
    cfg = profiles.validate(slug, env)
    if not all(re.fullmatch("[a-fA-F0-9]{32}", value) for value in (account, zone)):
        raise ValueError("Set CF_ACCOUNT_ID and CF_ZONE_ID for this hostname")
    profiles.unique(env, profiles.profiles())
    host = cfg.authority
    service = "http://127.0.0.1:" + env["DUCK_PORT"]
    context = {"hostname": host, "service": service, "account": account, "zone": zone}
    path = profiles.folder(slug) / "cloudflare.json"
    records = f"/zones/{zone}/dns_records"
    tunnels = f"/accounts/{account}/cfd_tunnel"
    meta = json.loads(profiles.read_secret(path)) if path.exists() else {}
    if meta and meta.get("context") != context:
        raise ValueError("Tunnel targets another port, domain, account or zone. Check cloudflare.json")
    if not meta and profiles.tunnel_token(slug):
        raise ValueError("A manually managed tunnel is already configured")
    existing = api("GET", records + "?" + urlencode({"name": host}))
    if not isinstance(existing, list) or any(r.get("name") != host for r in existing):
        raise ValueError("Could not verify the DNS lookup")
    if existing and not meta:
        raise ValueError(f"{host} already has DNS records. Kept them unchanged.")

    def save():
        profiles.private_file(path, json.dumps(meta, indent=2) + "\n")

    if not meta:
        tunnel = api("POST", tunnels, {"name": "quack-the-microduck-" + slug, "config_src": "cloudflare"})
        meta = {"context": context, "id": str(uuid.UUID(tunnel["id"])), "configured": False, "dns": False}
        save()
        if tunnel.get("token"):
            profiles.set_token(env, tunnel["token"])
    tunnel_id = str(uuid.UUID(meta["id"]))
    target = tunnel_id + ".cfargotunnel.com"
    if existing and (
        len(existing) != 1
        or existing[0].get("type") != "CNAME"
        or existing[0].get("content") != target
        or existing[0].get("proxied") is not True
    ):
        raise ValueError(f"{host} has conflicting DNS records. Kept them unchanged.")
    tunnel = f"{tunnels}/{tunnel_id}"
    if not profiles.tunnel_token(slug):
        profiles.set_token(env, api("GET", tunnel + "/token"))
    if not meta["configured"]:
        ingress = [
            {"hostname": host, "service": service, "originRequest": {"httpHostHeader": host}},
            {"service": "http_status:404"},
        ]
        api("PUT", tunnel + "/configurations", {"config": {"ingress": ingress}})
        meta["configured"] = True
        save()
    if not existing:
        if meta.get("dns"):
            meta["dns"] = False
            save()
        api("POST", records, {"type": "CNAME", "name": host, "content": target, "proxied": True})
    if not meta.get("dns"):
        meta["dns"] = True
        save()
    return tunnel_id
