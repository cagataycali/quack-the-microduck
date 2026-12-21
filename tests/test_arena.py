import hashlib
import os
from pathlib import Path

import mujoco as mj
import numpy as np
import pytest

from app.arena import MODES, WALK_SHA, layout, observe, separation, template
from app.arena_api import Trial, evaluate
from tests.test_server import browser, sign_in


def test_one_scene_with_real_inter_duck_contacts():
    model = template()
    data = mj.MjData(model)
    mj.mj_resetDataKeyframe(model, data, 0)
    assert (model.nq, model.nv, model.nu) == (148, 144, 60)
    q = data.qpos.reshape(4, 37)
    q[:, 0] = [0, 0.5, 1, 1.5]
    mj.mj_forward(model, data)

    def touches():
        roots = model.body_rootid[model.geom_bodyid[data.contact.geom]]
        return any(a and b and a != b for a, b in roots)

    assert not touches()
    q[1, 0] = 0.038
    mj.mj_forward(model, data)
    assert touches()


@pytest.mark.parametrize("mode", MODES)
def test_observation_is_invariant_to_global_frame_and_roster(mode):
    xy, yaw, target = layout(mode, 67)
    v = np.arange(8).reshape(4, 2) * 0.01
    assert min(separation(xy), separation(target)) > 0.21
    x = observe(xy, yaw, target, v)
    assert x.shape == (4, 17)
    turn = np.array([[0, 1], [-1, 0]])
    idx = [2, 3, 1, 0]
    y = observe(xy[idx] @ turn + 2, yaw[idx] + np.pi / 2, target[idx] @ turn + 2, v[idx] @ turn)
    np.testing.assert_allclose(x[idx], y, atol=1e-6)
    xy[0] += 0.07
    assert not np.allclose(x[1], observe(xy, yaw, target, v)[1])


def test_arena_auth_and_no_client_files(config):
    body = {"mode": "exchange", "seed": 1, "policy": "team"}
    with browser(config) as client:
        assert client.post("/api/arena", json=body).status_code == 401
        sign_in(client, config)
        for fields in [
            {"seed": -1},
            {"targets": [[0.4, 0.2]]},
            {"targets": [[0.7, 0]] * 4},
            {"mode": "drive"},
            {"folder": "/tmp"},
            {"policy": "walk"},
        ]:
            assert client.post("/api/arena", json=body | fields).status_code == 422
        assert client.post("/api/arena", json=body | {"targets": [[0, 0]] * 4}).status_code == 422
        assert client.post("/api/arena", json=body).status_code == 503
        assert client.post("/api/arena", json=body | {"policy": "direct"}).status_code == 503


@pytest.mark.skipif(
    not os.getenv("DUCK_ARENA_ASSETS"), reason="Needs the team actor and VelStand, see docs/arena.md"
)
def test_trained_policy_and_independent_control():
    folder = Path(os.environ["DUCK_ARENA_ASSETS"])
    assert hashlib.sha256((folder / "velstand.onnx").read_bytes()).hexdigest() == WALK_SHA
    for mode in MODES:
        team = evaluate(folder, Trial(mode=mode, seed=1, policy="team"))
        assert np.shape(team["frames"]) == (211, 4, 22)
        assert team["score"]["success"] and team["score"]["arrived"] == 4
        if mode == "exchange":
            direct = evaluate(folder, Trial(mode=mode, seed=1, policy="direct"))
            assert direct["frames"][0] == team["frames"][0]
            assert direct["score"]["contact"] and not direct["score"]["success"]
            repeat = evaluate(folder, Trial(mode=mode, seed=1, policy="team", targets=team["targets"]))
            assert repeat["frames"] == team["frames"]
