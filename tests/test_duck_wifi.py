"""The list of Wi-Fi networks: the program on the duck, and the way from the dashboard to it."""

import asyncio
import json
import threading
import uuid
from types import SimpleNamespace

import pytest
from starlette.websockets import WebSocketDisconnect

from app import duck_wifi, networks
from app.duck_wifi import Networks, Refused, fields, with_key
from tests.conftest import run_async
from tests.test_server import browser, sign_in

HOME, PHONE = "Pond", "Phone: a\\b"


class Service:
    """The duck's network service, as far as nmcli shows it."""

    def __init__(self, folder):
        self.folder, self.rows, self.near = folder, {}, {}
        self.said, self.broken = [], set()

    def add(self, ssid, order=0, active=False, secret="quack quack"):
        key = str(uuid.uuid4())
        path = self.folder / f"{key}.nmconnection"
        path.write_text(f"[connection]\nid={ssid}\n\n[wifi]\nssid={ssid}\n")
        path.write_text(with_key(path.read_text(), secret))
        self.rows[key] = {"ssid": ssid, "order": order, "active": active, "path": path, "auto": True}
        return key

    def names(self):
        return [r["ssid"] for r in sorted(self.rows.values(), key=lambda r: -r["order"])]

    def searches(self):
        return sum(args[-2:] == ("--rescan", "yes") for args in self.said)

    def on(self):
        return next((r["ssid"] for r in self.rows.values() if r["active"]), None)

    async def __call__(self, *args, wait=20):
        self.said.append(args)
        escape = lambda text: str(text).replace("\\", "\\\\").replace(":", "\\:")  # noqa: E731
        match args:
            case ("-f", _, "connection", "show"):
                lines = [
                    (k, "802-11-wireless", r["order"], "yes" if r["active"] else "no", r["path"])
                    for k, r in self.rows.items()
                ]
                lines.append((uuid.uuid4(), "loopback", 0, "yes", "/run/lo"))
                return "".join(":".join(map(escape, line)) + "\n" for line in lines)
            case ("-e", "no", "-g", _, "connection", "show", "uuid", key):
                return self.rows[key]["ssid"] + "\n"
            case ("-f", _, "device", "wifi", "list", "--rescan", _):
                return "".join(f"{escape(name)}:{signal}\n" for name, signal in self.near.items()) + ":30\n"
            case ("connection", "add", *rest):
                name = rest[rest.index("ssid") + 1]
                key = self.add(name)
                self.rows[key]["path"].write_text(f"[wifi]\nssid={name}\n")
                self.rows[key]["auto"] = False
                return f"Connection '{name}' ({key}) successfully added.\n"
            case ("connection", "modify", "uuid", key, "connection.autoconnect-priority", place):
                self.rows[key]["order"] = int(place)
            case ("connection", "modify", "uuid", key, "connection.autoconnect", "yes"):
                self.rows[key]["auto"] = True
            case ("connection", "load", path):
                if "load" in self.broken:
                    raise Refused("Could not load it")
                assert any(str(r["path"]) == path for r in self.rows.values())
            case ("connection", "delete", "uuid", key):
                self.rows.pop(key)["path"].unlink()
            case ("--wait", _, "connection", "up", "uuid", key):
                if self.rows[key]["ssid"] in self.broken:
                    raise Refused("Activation failed")
                for k, row in self.rows.items():
                    row["active"] = k == key
            case _:
                raise AssertionError(args)
        return ""


@pytest.fixture
def service(tmp_path, monkeypatch):
    fake = Service(tmp_path)
    monkeypatch.setattr(duck_wifi, "nmcli", fake)
    fake.add(HOME, 20, active=True)
    fake.add(PHONE, 10)
    fake.near = {HOME: 90}
    return fake


async def minutes(duck, count):
    for _ in range(count):
        await duck.look()
        await asyncio.sleep(duck_wifi.LOOK)


def names(answer):
    return [n["ssid"] for n in answer["networks"]]


def test_reads_what_nmcli_prints():
    assert fields(r"a\:b:c\\d::12")[:4] == ["a:b", "c\\d", "", "12"]


def test_a_password_replaces_only_the_password():
    text = "[connection]\nid=Pond\n\n[wifi-security]\nkey-mgmt=wpa-psk\npsk=old\n\n[ipv4]\nmethod=manual\n"
    new = with_key(text, " a\\b ")
    assert "psk=\\sa\\\\b\\s\n" in new and "old" not in new
    assert "method=manual" in new and new.count("[wifi-security]") == 1
    assert "[wifi-security]\npsk=12345678\nkey-mgmt=wpa-psk" in with_key("[wifi]\nssid=Pond", "12345678")


@run_async
async def test_a_network_out_of_reach_is_kept_for_later(service):
    duck = Networks()
    answer = await duck.answer({"do": "save", "ssid": "Café", "psk": "with a space"})
    assert answer["networks"] == [
        {"ssid": HOME, "connected": True, "signal": 90},
        {"ssid": PHONE, "connected": False, "signal": None},
        {"ssid": "Café", "connected": False, "signal": None},
    ]
    row = next(r for r in service.rows.values() if r["ssid"] == "Café")
    assert row["auto"] and row["order"] == 10 and "psk=with\\sa\\sspace" in row["path"].read_text()
    assert row["path"].stat().st_mode & 0o777 == 0o600
    # The password is in no command, and the duck stays where it is.
    assert not any("with a space" in part for args in service.said for part in args)
    assert service.on() == HOME

    answer = await duck.answer({"do": "save", "ssid": PHONE, "psk": "another one"})
    assert names(answer) == [HOME, PHONE, "Café"]
    assert sum("psk=another\\sone" in r["path"].read_text() for r in service.rows.values()) == 1
    answer = await duck.answer({"do": "save", "ssid": "Garden"})
    assert names(answer)[-1] == "Garden"
    assert "psk" not in next(r for r in service.rows.values() if r["ssid"] == "Garden")["path"].read_text()


@run_async
async def test_a_network_that_cannot_be_kept_leaves_nothing_behind(service):
    service.broken.add("load")
    with pytest.raises(Refused):
        await Networks().answer({"do": "save", "ssid": "Garden", "psk": "quack quack"})
    assert service.names() == [HOME, PHONE] and len(list(service.folder.iterdir())) == 2


@run_async
async def test_the_order_is_the_one_on_the_screen(service):
    duck = Networks()
    assert names(await duck.answer({"do": "order", "order": [PHONE, HOME]})) == [PHONE, HOME]
    assert service.names() == [PHONE, HOME] and service.on() == HOME
    service.add("Garden", 5)
    with pytest.raises(Refused, match="has changed"):
        await duck.answer({"do": "order", "order": [HOME, PHONE]})


@run_async
async def test_changing_and_forgetting_answer_before_the_network_goes(service):
    duck = Networks()
    with pytest.raises(Refused, match="does not see"):
        await duck.answer({"do": "use", "ssid": PHONE})
    with pytest.raises(Refused, match="does not know"):
        await duck.answer({"do": "use", "ssid": "Garden"})
    service.near[PHONE] = 60
    service.said.clear()
    assert (await duck.answer({"do": "use", "ssid": PHONE}))["started"] and service.on() == HOME
    assert not service.searches()
    await asyncio.sleep(1)
    assert service.on() == PHONE
    # Chosen by hand, so it stays although a better one is there.
    await minutes(duck, 10)
    assert service.on() == PHONE
    assert names(await duck.answer({"do": "forget", "ssid": HOME})) == [PHONE]
    assert (await duck.answer({"do": "forget", "ssid": PHONE}))["started"]
    await asyncio.sleep(1)
    assert not service.rows
    with pytest.raises(Refused, match="older than the dashboard"):
        await duck.answer({"do": "dance"})


@run_async
async def test_it_comes_back_to_a_better_network(service):
    duck = Networks()
    for row in service.rows.values():
        row["active"] = row["ssid"] == PHONE
    service.near = {PHONE: 90, HOME: 20}
    await minutes(duck, 9)
    assert service.on() == PHONE, "Too weak"
    # Each search stops the connection for a moment.
    assert service.searches() == 3
    service.near[HOME] = 70
    await minutes(duck, 1)
    assert service.on() == PHONE, "Seen only once"
    await minutes(duck, 1)
    assert service.on() == HOME
    # At the first one it searches for nothing.
    service.said.clear()
    await minutes(duck, 9)
    assert not service.searches()


@run_async
async def test_a_better_network_that_fails_gets_a_rest(service):
    duck = Networks()
    for row in service.rows.values():
        row["active"] = row["ssid"] == PHONE
    service.near = {PHONE: 90, HOME: 70}
    service.broken.add(HOME)
    await minutes(duck, 20)
    assert sum("up" in args for args in service.said) == 1
    await minutes(duck, 20)
    assert sum("up" in args for args in service.said) == 2


@run_async
async def test_a_network_joined_by_hand_becomes_the_first(service):
    duck = Networks()
    for row in service.rows.values():
        row["active"] = False
    service.add("Friends", active=True)
    await duck.look()
    # The robot may still be joining it, and takes it away again if that fails.
    assert not any("modify" in args for args in service.said) and service.on() == "Friends"
    await asyncio.sleep(duck_wifi.SETTLE + 1)
    await duck.look()
    assert service.names() == ["Friends", HOME, PHONE] and service.on() == "Friends"


def test_a_dashboard_keeps_the_list_of_a_real_duck(hardware_config, robot):
    cfg = hardware_config
    host = cfg.origin.replace("http", "ws", 1)
    path = "/api/firmware/duck"
    with browser(cfg, robot) as client:

        def duck(key):
            del client.headers["Origin"]
            try:
                return client.websocket_connect(
                    host + "/ws/duck-wifi/duck", headers={"Authorization": "Bearer " + key}
                )
            finally:
                client.headers["Origin"] = cfg.origin

        def ask(call, **params):
            return client.post(path, json={"call": call, "params": params})

        with pytest.raises(WebSocketDisconnect), duck("x" * 43):
            pytest.fail("a duck without a key was let in")
        sign_in(client, cfg)
        assert client.get(path).json()["networks"] is False
        assert "not connected" in ask("wifi.list").json()["detail"]
        key = client.post("/api/agents/device/duck/pair").json()["key"]
        with pytest.raises(WebSocketDisconnect), duck("wrong"):
            pytest.fail("wrong key accepted")
        with duck(key) as device:
            heard = []

            def reply(**answer):
                def run():
                    heard.append(device.receive_json())
                    device.send_json({"id": heard[-1]["id"], **answer})

                thread = threading.Thread(target=run)
                thread.start()
                return thread

            assert client.get(path).json()["networks"] is True
            row = {"ssid": HOME, "connected": True, "signal": 90}
            reply(networks=[row], extra=1)
            assert ask("wifi.list").json()["result"] == {"networks": [row]}
            assert heard[-1]["do"] == "list"
            reply(networks=[row])
            assert ask("wifi.save", ssid=PHONE, psk="quack quack").is_success
            assert heard[-1] == {"id": 2, "do": "save", "ssid": PHONE, "psk": "quack quack"}
            reply(error="The duck does not see this network now.")
            refused = ask("wifi.use", ssid=PHONE)
            assert refused.status_code == 409 and "does not see" in refused.json()["detail"]
            for bad in (
                {"ssid": "Pond", "psk": "short"},
                {"ssid": "é" * 17, "psk": "quack quack"},
                {"ssid": "a\nb"},
                {"ssid": "Pond", "psk": "quack quack\n"},
            ):
                refused = ask("wifi.save", **bad)
                assert refused.status_code == 422 and "quack" not in refused.text
            assert "quack quack" not in client.get("/api/log").text
            # The duck comes back on another network before anybody noticed that it was gone.
            with duck(key) as again:
                assert client.get(path).json()["networks"] is True
                device = again
                reply(networks=[])
                assert ask("wifi.list").json()["result"] == {"networks": []}
                client.delete("/api/agents/device/duck").raise_for_status()
                assert client.get(path).json()["networks"] is False
        with pytest.raises(WebSocketDisconnect), duck(key):
            pytest.fail("the old key still works")


@run_async
async def test_no_answer_is_no_success(ctl, store):
    fleet = SimpleNamespace(controls=[ctl], store=store)
    service = networks.Networks(fleet)
    store.put("audio.duck", "print")
    sent = []

    async def send_json(packet):
        sent.append(packet)

    link = networks.Link(SimpleNamespace(send_json=send_json), ctl, "print")
    service.links["duck"] = link
    with pytest.raises(networks.Gone, match="not confirmed"):
        await service.ask(ctl, "order", {"order": ["Pond"]}, 5)
    waiting = asyncio.create_task(service.ask(ctl, "list", {}, 5))
    await asyncio.sleep(0.1)
    link.lost()
    with pytest.raises(networks.Gone):
        await waiting
    assert not link.waiting and len(sent) == 2


@run_async
async def test_the_program_answers_every_question(service):
    class Socket:
        def __init__(self, *asked):
            self.asked, self.sent = [json.dumps(a) for a in asked], []

        async def __aiter__(self):
            for packet in self.asked:
                yield packet

        async def send(self, packet):
            self.sent.append(json.loads(packet))

    socket = Socket({"id": 1, "do": "list"}, {"id": 2, "do": "use", "ssid": "?"}, {"id": 3, "do": "order"})
    await duck_wifi.serve(socket, Networks())
    assert [s["id"] for s in socket.sent] == [1, 2, 3]
    assert names(socket.sent[0]) == [HOME, PHONE]
    assert "does not know" in socket.sent[1]["error"] and "could not change" in socket.sent[2]["error"]
