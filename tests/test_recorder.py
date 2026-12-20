import asyncio
import json

import pytest

from app.control import Controller
from app.protocol import Refused
from app.recorder import Recorder
from app.sim import Simulator
from tests.conftest import run_async
from tests.test_server import browser, sign_in


@run_async
async def test_recording_keeps_gaps_and_limits(config, store, monkeypatch):
    sim = Simulator()
    ctl = Controller(config, sim, store)
    recorder = Recorder(ctl)
    recorder.start()
    with pytest.raises(Refused, match="Already"):
        recorder.start()
    await asyncio.sleep(0.2)
    monkeypatch.setattr(sim, "online", lambda: False)
    await asyncio.sleep(0.2)
    assert ctl.state()["recording"] == 0
    await recorder.stop()
    assert ctl.state()["recording"] is None and len(recorder.takes()) == 1
    with pytest.raises(Refused, match="Not recording"):
        await recorder.stop()
    with pytest.raises(Refused, match="offline"):
        recorder.start()
    monkeypatch.undo()
    for number in range(40):
        (recorder.folder / f"{1700000000 + number}-5.json.gz").write_bytes(b"")
    (recorder.folder / "notes.json.gz").write_bytes(b"")
    assert len(recorder.takes()) == 41, "Every take is kept, and other files are not takes"


def test_recording_routes(config):
    with browser(config) as client:
        for method, path in (
            ("get", ""),
            ("post", ""),
            ("post", "/stop"),
            ("get", "/1-1"),
            ("delete", "/1-1"),
        ):
            assert getattr(client, method)("/api/recordings" + path).status_code == 401
        sign_in(client, config)
        assert client.post("/api/recordings").json() == {"takes": []}
        client.get("/api/health")
        take = client.post("/api/recordings/stop").json()["takes"][0]
        data = client.get("/api/recordings/" + take["id"]).json()
        assert data["name"] == "Duck" and len(data["frames"][0]["joints"]) == 15
        assert config.owner not in json.dumps(data)
        for bad in ("memory", "..%2Fmemory", "1700000000-5"):
            assert client.get("/api/recordings/" + bad).status_code == 404
        assert client.delete("/api/recordings/" + take["id"]).json() == {"takes": []}
