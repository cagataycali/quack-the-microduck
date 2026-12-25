import json
import stat
import uuid
from dataclasses import replace
from types import SimpleNamespace

import pytest
import yaml

from app.__main__ import at_home
from app.config import ROOT, Config
from deploy import cloudflare, profiles
from scripts import duck


@pytest.fixture(autouse=True)
def isolated_profiles(tmp_path, monkeypatch):
    monkeypatch.setattr(profiles, "BASE", tmp_path / "instances")


@pytest.mark.parametrize(
    "changes",
    [
        {"origin": "http://duck.example.com"},
        {"origin": "https://duck.example.com/"},
        {"origin": "https://user@duck.example.com"},
        {"origin": "https://*.example.com"},
        {"owner": "short"},
        {"owner": " " * 50},
        {"slug": "../../hosts"},
        {"color": "red"},
        {"mode": "robot"},
        {"mode": "live"},
        {"name": "Duck\nTUNNEL_TOKEN=leak"},
    ],
)
def test_invalid_configs_fail_at_startup(config, changes):
    with pytest.raises(ValueError):
        replace(config, **changes)


def test_create_four_isolated_instances_and_reject_reuse(capsys):
    duck.main(["init", "duck"])
    first = profiles.read("duck")
    assert first["DUCK_OWNER_TOKEN"] not in capsys.readouterr().out
    assert first["DUCK_ORIGIN"] == "https://duck.example.com"
    assert first["DUCK_MODE"] == "sim" and first["DUCK_ALLOW_MOTION"] == "0"
    assert stat.S_IMODE((profiles.folder("duck") / ".env").stat().st_mode) == 0o600
    assert stat.S_IMODE(profiles.folder("duck").stat().st_mode) == 0o700
    for slug in ["sage", "sky", "sun"]:
        profiles.init(slug, color="lavender", name="Mini " + slug.capitalize())
    found = profiles.profiles()
    assert len(found) == 4
    assert {int(e["DUCK_PORT"]) for e in found.values()} == set(range(8098, 8102))
    assert len({e["DUCK_OWNER_TOKEN"] for e in found.values()}) == 4
    for values in found.values():
        cfg = Config.env(values)
        assert cfg.slug == cfg.folder.name and cfg.slug == cfg.rp.split(".")[0]
        assert cfg.owner not in repr(cfg)
    with pytest.raises(ValueError, match="preserved"):
        profiles.init("duck")
    assert profiles.read("duck") == first
    for key in ("DUCK_PORT", "DUCK_ORIGIN", "DUCK_OWNER_TOKEN"):
        with pytest.raises(ValueError, match=key):
            profiles.save({**found["sage"], key: first[key]})
        assert profiles.read("sage") == found["sage"]
    profiles.set_token(first, "C" * 64)
    with pytest.raises(ValueError, match="tunnel"):
        profiles.set_token(found["sage"], "C" * 64)
    duck.main(["list"])
    listing = capsys.readouterr().out
    assert first["DUCK_OWNER_TOKEN"] not in listing and "C" * 64 not in listing


def test_attach_requires_the_right_factory_identity_and_explicit_enablement():
    first = profiles.init("duck")
    second = profiles.init("blue")
    secret = "ab" * 32
    with pytest.raises(ValueError, match="match"):
        profiles.attach(first, "duck.local", "duck-19", "md1:duck-17:" + secret)
    attached = profiles.attach(first, "duck.local", "duck-17", "202004743264300098:md1:duck-17:" + secret)
    assert attached["DUCK_SETUP_CODE"] == "md1:duck-17:" + secret
    assert not Config.env(attached).allow_motion
    with pytest.raises(ValueError, match="factory ID"):
        profiles.motion(attached, "duck-18", True)
    enabled = profiles.motion(attached, "duck-17", True)
    assert Config.env(enabled).allow_motion and profiles.read("duck") == enabled
    assert not Config.env(profiles.motion(enabled, "duck-17", False)).allow_motion
    for host, identity, code in [
        ("other.local", "duck-17", "cc" * 32),
        ("duck.local", "duck-18", "cd" * 32),
        ("other.local", "duck-18", secret),
    ]:
        with pytest.raises(ValueError, match="assigned"):
            profiles.attach(second, host, identity, "md1:" + identity + ":" + code)
    assert profiles.read("blue")["DUCK_MODE"] == "sim"


def test_env_is_not_shell_code_or_ambient_config(monkeypatch):
    monkeypatch.setenv("DUCK_UNHEARD_OF", "1")
    monkeypatch.setenv("STRANDS_MODEL_ID", "never-copy-this")
    monkeypatch.setenv("AWS_SECRET_ACCESS_KEY", "never-copy-this")
    env = profiles.init("duck", name="Duck $(pwd)")
    assert env["DUCK_NAME"] == profiles.read("duck")["DUCK_NAME"]
    assert not env["STRANDS_MODEL_ID"] and not env["AWS_SECRET_ACCESS_KEY"]
    path = profiles.folder("duck") / ".env"
    path.chmod(0o644)
    with pytest.raises(ValueError, match="chmod"):
        profiles.read("duck")
    path.chmod(0o600)
    with path.open("a") as f:
        f.write("DUCK_UNHEARD_OF=1\n")
    with pytest.raises(ValueError, match="unknown"):
        profiles.read("duck")


@pytest.mark.parametrize("slug", ["../", "-bad", "bad-", "Test", "foo.bar", "one_two", "a" * 33])
def test_invalid_names_cannot_escape_instance_root(slug):
    with pytest.raises(ValueError):
        profiles.init(slug)


def test_time_zone_is_optional_and_checked():
    env = profiles.init("duck")
    path = profiles.folder("duck") / ".env"
    path.write_text("".join(f"{k}={v}\n" for k, v in env.items() if k != "TZ"))
    assert profiles.read("duck")["TZ"] == ""
    profiles.validate("duck", {**env, "TZ": "Europe/Berlin"})
    with pytest.raises(ValueError, match="time zone"):
        profiles.validate("duck", {**env, "TZ": "Berlin"})


def test_container_boundaries_and_cli(monkeypatch):
    cfg = yaml.safe_load((ROOT / "compose.yaml").read_text())
    dashboard = cfg["services"]["dashboard"]
    assert set(dashboard["environment"]) == set(profiles.FIELDS)
    assert "ports" not in dashboard and dashboard["network_mode"] == "host"
    assert dashboard["volumes"] == ["memory:/data"] and dashboard["read_only"]
    assert cfg["services"]["tunnel"]["environment"] == ["TUNNEL_TOKEN"]
    near = yaml.safe_load((ROOT / "compose.bluetooth.yaml").read_text())["services"]
    assert near["dashboard"]["volumes"] == ["bus:/run/duck"] and "security_opt" not in near["dashboard"]
    assert near["bluetooth"]["network_mode"] == "none" and near["bluetooth"]["cap_drop"] == ["ALL"]
    assert "--filter --talk=org.bluez" in (ROOT / "Dockerfile").read_text()
    env = profiles.init("duck")
    profiles.set_token(env, "Token_" * 24)
    monkeypatch.setenv("DUCK_ID", "another")
    monkeypatch.setenv("CF_API_TOKEN", "kept-on-host")
    monkeypatch.setenv("AWS_SECRET_ACCESS_KEY", "kept-on-host")
    monkeypatch.setattr(duck.shutil, "which", lambda command: "/bin/docker")
    calls = []
    monkeypatch.setattr(duck.subprocess, "run", lambda *a, **kw: calls.append((a[0], kw["env"])))
    monkeypatch.setattr(duck, "verify_public", lambda profile, timeout: None)
    duck.main(["deploy", "duck"])
    assert len(calls) == 2
    for cmd, child in calls:
        assert "microduck-duck" in cmd and child["DUCK_ID"] == "duck"
        assert "CF_API_TOKEN" not in child and "kept-on-host" not in child.values()
        assert env["DUCK_OWNER_TOKEN"] not in repr(cmd) and "Token_" not in repr(cmd)
    assert "TUNNEL_TOKEN" not in calls[0][1] and calls[1][1]["TUNNEL_TOKEN"] == "Token_" * 24
    duck.main(["down", "duck"])
    assert calls[-1][0][-2:] == ["down", "--remove-orphans"] and "-v" not in calls[-1][0]


def test_yolox_unless_somebody_chooses_locate_anything(monkeypatch, tmp_path, capsys):
    far = yaml.safe_load((ROOT / "compose.locate.yaml").read_text())["services"]
    assert far["dashboard"] == {"volumes": ["locate:/run/locate:ro"]}
    assert far["locate"]["network_mode"] == "none" and far["locate"]["cap_drop"] == ["ALL"]
    assert "./locate/weights:/weights:ro" in far["locate"]["volumes"]
    assert "locate" in (ROOT / ".dockerignore").read_text().split(), "7.7 GB would go into every build"
    calls = []
    monkeypatch.setattr(duck.shutil, "which", lambda command: "/bin/docker")
    monkeypatch.setattr(duck.subprocess, "run", lambda *a, **kw: calls.append(a[0]))
    monkeypatch.setattr(duck, "MODEL", tmp_path)
    env = profiles.init("duck")
    assert env["DUCK_VISION"] == "yolox" == Config.env(env).vision
    duck.main(["up", "duck"])
    assert calls[-1][-1] == "dashboard" and not any("locate" in part for part in calls[-1])
    file = profiles.folder("duck") / ".env"
    file.write_text(file.read_text().replace("DUCK_VISION=yolox\n", ""))
    assert profiles.read("duck") == env, "A profile from before this choice"
    capsys.readouterr()
    duck.main(["vision", "duck", "locate-anything"])
    assert "locate/fetch.sh" in capsys.readouterr().out
    with pytest.raises(ValueError, match="research"):
        duck.main(["up", "duck"])
    assert len(calls) == 1, "Without the model nothing starts"
    for n in (1, 2):
        (tmp_path / f"model-0000{n}-of-00002.safetensors").touch()
    duck.main(["up", "duck"])
    assert calls[-1][-2:] == ["dashboard", "locate"] and str(ROOT / "compose.locate.yaml") in calls[-1]
    duck.main(["vision", "duck", "yolox"])
    assert "make down" in capsys.readouterr().out and profiles.read("duck") == env
    with pytest.raises(ValueError, match="DUCK_VISION"):
        profiles.vision(env, "other")
    assert profiles.init("wren", vision="locate-anything")["DUCK_VISION"] == "locate-anything"


class Cloud:
    def __init__(self):
        self.records = []
        self.calls = []
        self.identity = str(uuid.uuid4())
        self.token = "run-token-" * 20
        self.fail_config = False
        self.fail_dns = False

    def __call__(self, method, path, body=None):
        self.calls.append((method, path, body))
        if method == "GET" and path.endswith("/token"):
            return self.token
        if method == "GET" and "dns_records?" in path:
            return self.records
        if method == "POST" and path.endswith("/cfd_tunnel"):
            return {"id": self.identity, "token": self.token}
        if method == "PUT" and path.endswith("/configurations"):
            if self.fail_config:
                raise ConnectionError("interrupted")
            return {}
        if method == "POST" and path.endswith("/dns_records"):
            if self.fail_dns:
                raise ConnectionError("DNS interrupted")
            self.records.append(body)
            return {}
        raise AssertionError(path)


def provision(env, cloud):
    return cloudflare.provision(env, "a" * 32, "b" * 32, cloud)


def test_remote_tunnel_idempotency_and_recovery():
    env, cloud = profiles.init("duck"), Cloud()
    cloud.fail_config = True
    with pytest.raises(ConnectionError):
        provision(env, cloud)
    assert profiles.tunnel_token("duck") == cloud.token and not cloud.records
    assert not cloudflare.ready(env)
    profiles.token_path("duck").unlink()
    cloud.fail_config = False
    assert provision(env, cloud) == cloud.identity
    assert cloudflare.ready(env)
    assert profiles.tunnel_token("duck") == cloud.token
    assert cloud.records == [
        {
            "type": "CNAME",
            "name": "duck.example.com",
            "proxied": True,
            "content": cloud.identity + ".cfargotunnel.com",
        }
    ]
    ingress = next(body["config"]["ingress"] for method, _, body in cloud.calls if method == "PUT")
    assert ingress[0]["hostname"] == "duck.example.com"
    assert ingress[0]["service"] == "http://127.0.0.1:8098"
    assert ingress[-1] == {"service": "http_status:404"}
    provision(env, cloud)
    assert [c[0] for c in cloud.calls].count("POST") == 2
    assert cloud.token not in (profiles.folder("duck") / "cloudflare.json").read_text()
    assert env["DUCK_OWNER_TOKEN"] not in repr(cloud.calls)
    with pytest.raises(ValueError, match="another port"):
        provision({**env, "DUCK_PORT": "8111"}, cloud)


def test_deploy_resumes_partial_dns_and_rejects_route_drift(monkeypatch):
    env, cloud = profiles.init("duck"), Cloud()
    cloud.fail_dns = True
    with pytest.raises(ConnectionError, match="DNS interrupted"):
        provision(env, cloud)
    assert not cloudflare.ready(env) and profiles.tunnel_token("duck")
    monkeypatch.delenv("CF_API_TOKEN", raising=False)
    with pytest.raises(ValueError, match="finish this tunnel"):
        duck.main(["deploy", "duck"])
    cloud.fail_dns = False
    monkeypatch.setenv("CF_API_TOKEN", "test-only")
    monkeypatch.setenv("CF_ACCOUNT_ID", "a" * 32)
    monkeypatch.setenv("CF_ZONE_ID", "b" * 32)
    monkeypatch.setattr(cloudflare, "api_client", lambda token: cloud)
    calls = []
    monkeypatch.setattr(duck, "compose", lambda *a, **kw: calls.append(kw.get("tunnel", False)))
    monkeypatch.setattr(duck, "verify_public", lambda *a, **kw: calls.append("verified"))
    duck.main(["deploy", "duck"])
    assert cloudflare.ready(env) and len(cloud.records) == 1
    assert calls == [False, True, "verified"]
    assert sum(m == "PUT" for m, _, _ in cloud.calls) == 1
    assert sum(m == "POST" and p.endswith("/cfd_tunnel") for m, p, _ in cloud.calls) == 1
    with pytest.raises(ValueError, match="another port"):
        cloudflare.ready({**env, "DUCK_PORT": "8109"})


def test_never_overwrite_an_existing_host():
    env, cloud = profiles.init("duck"), Cloud()
    cloud.records = [{"type": "A", "name": "duck.example.com", "content": "192.0.2.4"}]
    with pytest.raises(ValueError, match="unchanged"):
        provision(env, cloud)
    assert [c[0] for c in cloud.calls] == ["GET"]
    assert not profiles.tunnel_token("duck")


def test_public_probe_never_transmits_credentials(monkeypatch):
    env = profiles.init("duck")
    calls = []

    class Public:
        def request(self, method, path, headers):
            calls.append(headers)
            self.path = path

        def getresponse(self):
            payloads = {
                "/api/health": {"ok": True},
                "/api/auth/status": {"name": "Duck", "authenticated": False},
            }
            body = json.dumps(payloads.get(self.path, {})).encode()
            return SimpleNamespace(status=200 if self.path in payloads else 401, read=lambda size: body)

        def close(self):
            pass

    monkeypatch.setattr(duck.http.client, "HTTPSConnection", lambda *args, **kwargs: Public())
    duck.verify_public(env)
    assert calls == [{"Host": "duck.example.com"}] * 4


def test_a_start_without_settings_makes_a_dashboard_for_this_computer(tmp_path, monkeypatch):
    for name in ("DUCK_ORIGIN", "DUCK_OWNER_TOKEN", "DUCK_ID", "DUCK_MODE"):
        monkeypatch.delenv(name, raising=False)
    monkeypatch.setenv("DUCK_DATA", str(tmp_path))
    first = at_home("http://127.0.0.1:8098")
    assert first.local and first.mode == "sim" and first.folder == tmp_path / "local"
    assert at_home("http://127.0.0.1:8098").owner == first.owner, "The next start knows the same browsers"
    assert stat.S_IMODE((tmp_path / "local" / "owner-token").stat().st_mode) == 0o600
