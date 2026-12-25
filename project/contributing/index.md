# Contributing

Thank you for helping. Bug reports, fixes, docs and new robot features are all welcome.

## Before you start

Open an issue for anything larger than a small fix, so we can agree on the approach first. Say whether you tested on a real MicroDuck, on simulated ducks, or both.

## Set up

Install Git, Make, Node.js 24 with npm and either [uv](https://docs.astral.sh/uv/) or Python 3.12 with venv. Then run

```sh
make install
(cd frontend && npx playwright install chromium)
make start                 # your dashboard with a simulated duck, on 127.0.0.1:8098
```

`make dev-api` with `npm run dev` in `frontend` reloads the dashboard as you edit.

## Find your way around

| Path | What is there |
| --- | --- |
| `app/` | The FastAPI server: the robot link (`hardware.py`, `protocol.py`), control and safety (`control.py`), step parsing and movement limits (`steps.py`), the simulator (`sim.py`), the agents (`agent.py`, `voice.py`, `thinker.py`, `live_thinker.py`) and their memory (`memory.py`, `recall.py`, `reflection.py`), moves and rehearsal (`library.py`, `moves.py`, `rehearse.py`), going places on the duck's map (`navigate.py`, `mapview.py`), what the camera recognised (`sightings.py`, `detector.py`), the runs (`episodes.py`, `dataset.py`, `footage.py`), and the duck's audio bridge (`duck_audio.py`) |
| `frontend/` | The Preact and TypeScript dashboard, built with Vite, and its browser tests |
| `ios/` | The iPhone, iPad and Apple Watch app in SwiftUI. See [The iPhone app](https://cagataycali.github.io/quack-the-microduck/project/contributing/#the-iphone-app) |
| `android/` | The app for Android phones, tablets and Wear OS watches in Kotlin and Compose. See [The Android app](https://cagataycali.github.io/quack-the-microduck/project/contributing/#the-android-app) |
| `client/` | [quack-the-microduck](https://pypi.org/project/quack-the-microduck/), the program that connects an AI app to a dashboard, with its own tests. See [The program for AI apps](https://cagataycali.github.io/quack-the-microduck/project/contributing/#the-program-for-ai-apps) |
| `deploy/`, `scripts/` | Instance profiles, Cloudflare provisioning, and tools that bake the 3D model, physics and sounds |
| `locate/` | The optional container that finds things by name in the camera picture, with NVIDIA's Locate Anything. See [its README](https://github.com/cagataycali/quack-the-microduck/blob/main/locate/README.md) |
| `docs/` | The guides and the documentation site. [How we talk about Quack](https://cagataycali.github.io/quack-the-microduck/project/contributing/#how-we-talk-about-quack) has their words. The README's screenshots are in `docs/screens/` and its animations in `docs/media/`. The two films in `docs/media/live/` are cut from a recording of a real duck's dashboard. The site's 3D scenes (`docs/media/scenes/`) and dashboard clips (`docs/media/clips/`) are recorded from the simulator by `frontend/tools/scenes.mjs` and `clips.mjs`; `make docs` needs Node for their player. A new page needs a line in `docs/hooks/pages.yml`, for its opening, and in `docs/hooks/seo.yml`, for its title and description in search results. `frontend/tools/cards.mjs` draws the picture that a link to it shows. A page that opens in 3D has its camera flight in `frontend/src/docs/opening.ts` and its still pictures in `docs/media/open/`, drawn by `node tools/portraits.mjs open/<name>`. |
| `tests/` | Python tests. None of them needs a robot. |
| `licenses/` | Third-party credits and license texts |

[AGENTS.md](https://github.com/cagataycali/quack-the-microduck/blob/main/AGENTS.md) goes deeper: the rules that no error message tells you, and what to touch when you add a tool, a route, a setting or a page. It is written for coding agents, and it is just as useful for people.

## Check your change

```sh
make check                 # Python tests, frontend tests and Chromium end-to-end tests
make lint                  # ruff and Prettier, as the checks on GitHub run them
```

To fix what `make lint` finds:

```sh
.venv/bin/python -m ruff format app tests scripts client
(cd frontend && npx prettier --write src tests)
```

Changes to video, the robot link or the live Thinker have three more checks:

```sh
make media                 # encrypted H.264 and control peers with in-memory datagrams
make webrtc                # WebRTC and live Thinker loopback with local sockets
make protocol              # with Cargo and ../microduck checked out
```

`make help` lists the commands. The [test guide](https://cagataycali.github.io/quack-the-microduck/architecture/#validation) separates the hardware-free tests from the physical commissioning checks. The client advertises API 79. Tests cover [daemon 0.25.0](https://github.com/pollen-robotics/microduck/tree/daemon-v0.25.0) and API 78 at [7cc3999](https://github.com/pollen-robotics/microduck/tree/7cc399920d6ac7b4d7daa6f3f00a0afbb51d0f01). Walking, turning, head control, the camera, the map and the audio bridge have been checked on one physical MicroDuck running daemon 0.24.2. A live Bedrock account still needs validation.

Add or update a test for each behaviour you change. Tests never need a robot. `tests/robot_answers.py` holds sample robot answers to extend when you add a robot call, and `make protocol` checks the packets against Pollen's own code. [Architecture and tests](https://cagataycali.github.io/quack-the-microduck/architecture/) explains how the pieces fit.

## The iPhone app

The app in `ios/` needs a Mac with Xcode 27, and no packages. It follows the dashboard: when the two disagree, the server is right. `ios/README.md` has the folders and `ios/docs/` the design and the API it uses.

```sh
make install               # once: the app's tests start a dashboard with a simulated duck
ios/scripts/kit.sh         # the package tests, on the Mac
ios/scripts/build.sh       # the app, its widgets and the watch app
ios/scripts/shot.sh duck   # a picture of a screen, in a simulator
```

If you change a route, a message or an answer of the server, run `ios/scripts/kit.sh` too. To run the app on your own phone, see [Build it yourself](https://cagataycali.github.io/quack-the-microduck/ios-app/#build-it-yourself). Please do not commit your team or bundle id.

## The Android app

The app in `android/` needs JDK 21 and the Android SDK, on a Mac or Linux. It is the same app as the one for iPhone, with the same words, and it follows the dashboard: when they disagree, the server is right. [`android/README.md`](https://github.com/cagataycali/quack-the-microduck/blob/main/android/README.md) has the parts and the scripts, and `ios/docs/API.md` the API that both apps use.

```sh
make install                   # once: the app's tests start a dashboard with a simulated duck
android/scripts/kit.sh         # the tests of everything without a screen
android/scripts/build.sh       # the app and the watch app
android/scripts/shot.sh duck   # a picture of a screen, in an emulator (on a Mac)
```

If you change a route, a message or an answer of the server, run `android/scripts/kit.sh` too. GitHub runs it for every change in `app/` and `android/`. A feature that one of the two apps gets belongs into the other as well. If you cannot build both, say so in the pull request. Please add no library that needs Google Play services in the phone app, counts or tracks people, or talks to a server of its own.

## The program for AI apps

`client/` is a package of its own and needs nothing from the dashboard. Its tests use a small stand-in for one:

```sh
uv run --no-project --with-editable ./client --with pytest pytest client
```

With `make start` running they use the real one too, when `QUACK_TEST_URL=http://127.0.0.1:8098` and `QUACK_TEST_KEY` are set. The key is one that you made there, which may look and act.

It has no list of tools. A tool you add to the agent reaches AI apps through the dashboard, without a new version of the program.

**To publish a version,** raise `version` in `client/pyproject.toml`, merge it, and push the tag with the same number, such as `v0.1.1`. `.github/workflows/publish.yml` builds it, tests it and sends it to PyPI. It makes no GitHub release, because the latest one has to stay the Android app.

## How we talk about Quack

The README, the landing page, the docs and the dashboard tell one story, in the same order and with the same words. Please keep it when you write a label, a page or a message.

**Bring your MicroDuck to life.** MicroDuck is a small walking robot from Pollen Robotics. Quack is its home: a dashboard, an app for your phone, and agents that understand plain words. It is open source and runs on your own computer. No robot yet? Start with a simulated one.

Four words carry the story, always in this order. Each gives the duck a little more of a will of its own.

| Word | What it says |
| --- | --- |
| **Drive** | You hold the controls and see what it sees. |
| **Talk** | An agent turns your words into steps, and the duck does them. |
| **Teach** | People train moves and share them. Watch one rehearsed first, then your duck knows it by name. |
| **Roam** | It maps your home, remembers what it saw, goes where you ask, and wanders when you don't. |

One word per thing:

| We say | For | Not |
| --- | --- | --- |
| **Quack** | the whole project. “Quack the MicroDuck” is the title. | |
| **MicroDuck**, then *your duck* | Pollen's robot. **Flock** for several. | unit, device |
| **dashboard** | the web page you run yourself | cockpit, console |
| **deployed dashboard** | the same page, always on, for phones and friends too. `make start` opens one that only its own computer can reach | production, instance, demo |
| **demo flock** | the pretend ducks inside the apps | |
| **real duck**, **simulated duck** | the two kinds | physical, virtual |
| **move** | something trained. “Policy” only for the robot's own files and API. | skill, trick (but you *teach* a trick) |
| **combo** | a list of steps | sequence, program |
| **agent**, **Thinker** | what understands words, and the agent that lets a duck act by itself | bot, AI |
| **Runs** | what was recorded. “Dataset” only for what you export or share. | sessions, episodes |
| **3D** | the 3D duck. “3D twin” is fine in a sentence. | digital twin |
| **Stop** | always with a capital | halt, kill |

Write short, plain sentences. Say what people can do before how it works. Say when something needs a real duck or a deployed dashboard. Leave out hype and exclamation marks.

## Working with real robots

- Take limits from the robot or its model, not from new constants. [How far it moves](https://cagataycali.github.io/quack-the-microduck/robot/#how-far-it-moves) lists where each one comes from.
- Keep **Stop** working everywhere. Every new action has to end when someone presses it.
- The **Runs** of a duck show what the duck was asked to do and what its joints did. Attach one to an issue about movement if you can. Check it, its video and its sound for private information first.
- Never commit setup codes, pairing keys, tokens, `.env` files or anything under `instances/` or `.data/`.

## Pull requests

Keep each pull request to one change, describe what you tested, and add screenshots for anything visible. [How we talk about Quack](https://cagataycali.github.io/quack-the-microduck/project/contributing/#how-we-talk-about-quack) helps with docs and labels. Docs use placeholders such as `duck.example.com` and `<duck-ip>`, never real addresses. `make check` also follows every link between the docs.

By contributing, you agree that your contribution is licensed under the [MIT license](https://github.com/cagataycali/quack-the-microduck/blob/main/LICENSE).
