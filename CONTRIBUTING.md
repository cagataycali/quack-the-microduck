# Contributing

Thank you for helping. Bug reports, fixes, docs and new robot features are all welcome.

## Before you start

Open an issue for anything larger than a small fix, so we can agree on the approach first. Say whether you tested on a physical MicroDuck, in the simulator, or both.

## Set up

Install Git, Make, Node.js 24 with npm and either [uv](https://docs.astral.sh/uv/) or Python 3.12 with venv. Then run

```sh
make install
(cd frontend && npx playwright install chromium)
make demo                  # the simulator on 127.0.0.1:8098
```

`make dev-api` with `npm run dev` in `frontend` reloads the dashboard as you edit.

## Find your way around

| Path | What is there |
| --- | --- |
| `app/` | The FastAPI server: the robot link (`hardware.py`, `protocol.py`), control and safety (`control.py`), step parsing and movement limits (`steps.py`), the simulator (`sim.py`), the agents (`agent.py`, `voice.py`, `thinker.py`, `live_thinker.py`), moves and rehearsal (`library.py`, `moves.py`, `rehearse.py`), going places on the duck's map (`navigate.py`, `mapview.py`), what the camera recognised (`sightings.py`, `detector.py`), the run dataset (`episodes.py`, `dataset.py`, `footage.py`), and the duck's audio bridge (`duck_audio.py`) |
| `frontend/` | The Preact and TypeScript dashboard, built with Vite, and its browser tests |
| `deploy/`, `scripts/` | Instance profiles, Cloudflare provisioning, and tools that bake the 3D model, physics and sounds |
| `docs/` | Guides for the dashboard, agents, ducks and moves, preparing a duck, the robot, deployment, voice, the dataset, the arena, troubleshooting and the architecture. The README's screenshots are in `docs/screens/` and its animations in `docs/media/`. The site's 3D scenes (`docs/media/scenes/`) and dashboard clips (`docs/media/clips/`) are recorded from the simulator by `frontend/tools/scenes.mjs` and `clips.mjs`; `make docs` needs Node for their player. |
| `tests/` | Python tests. None of them needs a robot. |
| `licenses/` | Third-party credits and license texts |

## Check your change

```sh
make check                 # Python tests, frontend tests and Chromium end-to-end tests
make lint                  # ruff and Prettier, as the checks on GitHub run them
```

To fix what `make lint` finds:

```sh
.venv/bin/python -m ruff format app tests scripts
(cd frontend && npx prettier --write src tests)
```

Changes to video, the robot link or the live Thinker have three more checks:

```sh
make media                 # encrypted H.264 and control peers with in-memory datagrams
make webrtc                # WebRTC and live Thinker loopback with local sockets
make protocol              # with Cargo and ../microduck checked out
```

`make help` lists the commands. The [test guide](docs/architecture.md#validation) separates the hardware-free tests from the physical commissioning checks. The client advertises API 79. Tests cover [daemon 0.25.0](https://github.com/pollen-robotics/microduck/tree/daemon-v0.25.0) and API 78 at [7cc3999](https://github.com/pollen-robotics/microduck/tree/7cc399920d6ac7b4d7daa6f3f00a0afbb51d0f01). Walking, turning, head control, the camera, the map and the audio bridge have been checked on one physical MicroDuck running daemon 0.24.2. A live Bedrock account still needs validation.

Add or update a test for each behaviour you change. Tests never need a robot. `tests/robot_answers.py` holds sample robot answers to extend when you add a robot call, and `make protocol` checks the packets against Pollen's own code. [Architecture and tests](docs/architecture.md) explains how the pieces fit.

## Working with real robots

- Take limits from the robot or its model, not from new constants. [How far it moves](docs/robot.md#how-far-it-moves) lists where each one comes from.
- Keep **Stop** working everywhere. Every new action has to end when someone presses it.
- Recorded runs under **Run dataset** show what the duck was asked to do and what its joints did. Attach one to an issue about movement if you can. Check it, its video and its sound for private information first.
- Never commit setup codes, pairing keys, tokens, `.env` files or anything under `instances/` or `.data/`.

## Pull requests

Keep each pull request to one change, describe what you tested, and add screenshots for anything visible. Docs use plain, short sentences and placeholders such as `duck.example.com` and `<duck-ip>`, never real addresses. `make check` also follows every link between the docs.

By contributing, you agree that your contribution is licensed under the [MIT license](LICENSE).
