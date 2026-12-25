# Quack the MicroDuck: for coding agents

MicroDuck is a small walking robot from Pollen Robotics. Quack is its home: a dashboard that people run on their own computer, apps for iPhone and Android, and agents that understand plain words. **What you change here moves real motors in somebody's living room, and people have installed apps that you cannot update.** Most mistakes in this code raise no error. This file says where they hide.

Read this file first. Then read the one of the area you work in, before you change anything there:

| File | Area |
| --- | --- |
| [app/AGENTS.md](app/AGENTS.md) | The server: control and safety, agents and voice, memory, moves, storage |
| [frontend/AGENTS.md](frontend/AGENTS.md) | The dashboard in the browser, its tests, and the documentation site |
| [ios/AGENTS.md](ios/AGENTS.md) | The iPhone, iPad and Apple Watch app, and what both apps share |
| [android/AGENTS.md](android/AGENTS.md) | The Android and Wear OS app |

[CONTRIBUTING.md](CONTRIBUTING.md) has the words we use and is binding for every text people see. [docs/architecture.md](docs/architecture.md) explains how the parts fit, [docs/mcp-spec.md](docs/mcp-spec.md) the MCP server.

## The rules

**Safety**

1. **Stop always works.** On every screen, with every dialog open, for every person, without a model, before every other check. Whatever you add has to end when somebody presses it.
2. **Only the owner switches a real duck's motion on.** A duck that is new here starts with it off. No agent and no guest can do it. From then on everybody who may drive can, until the owner switches **Motion** off.
3. **Unknown is unsafe.** Check `x is False`, not `not x`. A reading that is old or missing is `None`, never the last value.
4. **Driving is never queued, repeated or retried.** A late packet is worse than none.
5. **Never claim more than we know.** Say "unconfirmed" when no answer came. Do not say that Stop ends a trained move on a real duck: that plays to its end.
6. **Take limits from the robot or its model**, not from your head. `steps.REACH` is read from `app/physics/duck.xml`.

**What this project does not do**

7. **No motion in the source.** No move names, durations, joint angles or drawn poses, in no language, prompt or app. Moves are trained policies that people publish. The code finds, rehearses and plays them with general tools.
8. **No code that second-guesses the voice model.** No condition decides whether its tool call was meant. Manners belong in the prompt. An empty transcript is not silence.
9. **No limits for their own sake.** A limit needs a reason that a person would accept: safety, money, or a robot that cannot.
10. **No server of ours.** No relay, account, analytics or tracking. A dashboard is reached at home or through its owner's own tunnel.

**Secrets and other people**

11. Never commit, print, log or attach: setup codes, pairing keys, tokens, `.env*`, anything under `instances/` or `.data/`, `memory.db`, `runs.db`, recordings. `memory.db` holds API keys in plain text.
12. Tests and trials never touch a deployed dashboard, a real duck or a paid model. A deployed duck has real keys: each chat turn, call and Thinker check-in costs its owner money.
13. Public texts use `duck.example.com`, `<duck-ip>` and `192.0.2.x`. A test looks for real addresses and e-mails.
14. Ask before anything that walks a real duck, restarts a dashboard somebody uses, or publishes.

## The map

| Path | What is there |
| --- | --- |
| `app/` | FastAPI server, Python 3.12. One process holds everything: ducks, controls, agents, simulator |
| `frontend/` | Dashboard: Preact, TypeScript, Vite, three.js. Also the 3D player of the docs site and the tools that record its films |
| `ios/`, `android/` | One product written twice, SwiftUI and Compose, with the same layers and names |
| `client/` | `quack-the-microduck` on PyPI: a small program that passes MCP on to a dashboard. It has no list of tools |
| `docs/` | Guides and site (MkDocs Material). `docs/hooks/` runs at build and writes the reference pages from the code |
| `deploy/`, `scripts/duck.py`, `compose*.yaml` | Profiles, Cloudflare tunnel, containers: `make init`, `make up`, `make tunnel` |
| `locate/` | Locate Anything, the other choice beside YOLOX: a container with a GPU that finds things by name. Its files import nothing from `app/` |
| `scripts/` | Tools that bake the 3D model, physics, sounds, films and pictures |
| `tests/` | Python tests, stand-ins for clouds and robots, and the server of the browser tests |
| `licenses/` | Credits. Our code is MIT. What shows Pollen's 3D duck is CC BY-NC-SA 4.0: not for commercial use |

Large files on purpose: `app/control.py`, `app/agent.py`, `frontend/tests/browser.mjs`. Do not split them on the way.

## Set up, run, check

```sh
make install                                      # once: server, test packages, dashboard
(cd frontend && npx playwright install chromium)  # once: for the browser tests
make start                                        # the dashboard with a simulated duck on http://127.0.0.1:8098
make dev-api                                      # with `npm run dev` in frontend/: reloads as you edit
make help                                         # everything else
```

One of your own, beside others on the same computer: `DUCK_DATA=<folder> .venv/bin/python -m app --port 8123`. It prints a link that signs you in, and keeps its owner token in `<folder>/local/owner-token`. Without `DUCK_DATA` it uses `.data/local`, which may hold somebody's real keys.

| You changed | Run |
| --- | --- |
| Python | `.venv/bin/python -m pytest -q tests/test_<area>.py`, at the end `make test` |
| The dashboard | `cd frontend && npm test`, `npm run build`, and one browser suite: `DUCK_SUITE=places npm run e2e` |
| Anything, before you finish | `make check` (all offline tests) and `make lint`. `make check` does not lint |
| A route, message or answer of the server | also `ios/scripts/kit.sh` and `android/scripts/kit.sh`. They start this server and compare |
| A guide, a docstring of a tool, a route, a setting | `make docs`: any warning fails |
| Video, robot link, live Thinker | `make media`, `make webrtc` |
| Packets to the robot | `make protocol`, with Rust and Pollen's sources in `../microduck` |
| `client/` | its tests in `client/tests`, see CONTRIBUTING.md |

GitHub runs `tests.yml` on every push, `android.yml` when `android/` or `app/` changed, and `docs.yml`. **Nothing builds the iPhone app there.** If you have no Mac, say so in the pull request.

Tests need no robot, key or network. But **nothing blocks the network for the Python tests**: one that saves a cloud provider and forgets the stand-in really calls out. Use `tests/standins.py` and the helpers around them.

A test that fails under load usually measures time. Wait for a state, not for a number of seconds, and never loosen a safety limit to make a test pass.

`@run_async` runs an async test on the clock in `tests/clock.py`: it stands still while code runs and jumps ahead when everything waits. `clock.stand_still(0.5)` is a slow moment of the whole app. A test with a process, a socket or a thread that waits for the test needs `@run_async_live`, which is real time.

## Life of a command

```text
finger, key, agent, Siri, MCP
   → Command {action, …, epoch, stamp}
   → Fleet.each            each duck by itself, one refusal holds up nobody
   → Controller.perform    every safety check, the same for everybody
   → Device                Hardware (WebRTC to the robot) or Simulator
```

Four words carry the control code:

- **peer**: a browser tab, a phone, a visitor that Telegram, the Thinker or an MCP app joins as, or the house itself, for agents while no dashboard is open.
- **newest**: nobody holds the controls. The dashboard has them, and the newest press of a person counts, whoever it is. It ends what runs. Agents wait in line, or take over when somebody asked for it.
- **epoch**: a number per duck that grows with every Stop. A command made under an older one is refused. This is what kills packets still on their way after Stop.
- **stamp**: the age of the picture a person or agent acted on. Driving accepts 0.45 s, everything else 1.5 s.

Driving ends 0.32 s after the last packet. A watchdog looks at every duck each 40 ms, on the same event loop as everything else: **code that blocks the loop switches off the watchdog of all ducks.**

Everyone goes through `Controller.perform` in `app/control.py`. Do not send to a device around it.

## Released apps

Phones out there run versions that nobody can change. "The server is right" when the two disagree, but it also has to keep old apps working:

- **Requests refuse unknown fields** (`extra="forbid"`). The server must know a new field, and be deployed, before an app sends it. A new field in a request needs a default that means "leave it as it is". Otherwise every released app gets a 422, or resets the setting without knowing.
- **Answers may grow, not shrink.** A renamed, removed or retyped field makes old apps show a default without an error, and some of their models then reject the whole answer.
- **Some English sentences are part of the contract.** Both apps compare them word for word: log lines such as "Released drive", "Driving by hand", "Walking in a combo", the beginning "Stopped at", and "reconnected" in voice errors. Search `ios/` and `android/` before you reword a log line or an error.
- **401 and close code 4401 mean "removed by the owner"**, and the app stops trying. Never use them for anything that passes.
- Refusals are shown to people as they are. Write them as sentences for people.

`ios/docs/API.md` is the contract of both apps. Change it together with the server.

## If you add something

The full recipes are in the files of the areas. These are the places that are easy to forget, because nothing fails when you do:

| New | Do not forget |
| --- | --- |
| **Agent tool** | The two tests with the exact set of tools (`tests/test_agent.py`, `tests/test_bedrock.py`), its name in `docs/architecture.md`, `READ_ONLY` in `app/agent.py` if it only reads |
| **API route** | Who may call it: guests need a place in `FEATURES`, or in `OWNERS` of `tests/test_fleet.py` when it lets somebody in, phones are kept out by `OWNER_ONLY`. The hand-kept lists in `tests/test_server.py` and `tests/test_fleet.py` |
| **Setting** | A default for old apps, `Store.forget_robot` if it belongs to one duck |
| **Command for the robot** | The sets at the top of `app/control.py`, `episodes.FIELDS`, the simulator, both apps and their demo flock |
| **Setting of the deployment** | `FIELDS` in `deploy/profiles.py`, `compose.yaml`, `app/config.py`, `docs/deployment.md` |
| **Page of the docs** | `nav` in `mkdocs.yml` and an entry in `docs/hooks/pages.yml` |
| **Feature in one app** | The other app, and the demo flock of both |
| **Anything that stores or sends something about people** | Both privacy policies, each of which exists twice |

## Texts

The README, landing page, docs, dashboard and apps tell one story with the same words. The table "One word per thing" in CONTRIBUTING.md decides. In short:

- The four words **Drive, Talk, Teach, Roam**, always in this order. **Stop** always with a capital.
- "your duck" or its name, not robot or device. "move", not skill or policy. "real" and "simulated", not physical and virtual.
- Short plain sentences. First what people can do, then how it works. No hype, no exclamation marks.
- An error says what is wrong and what to do: "Keep the duck near the dashboard computer".
- In the look, green is only for what you can press or have chosen, amber for warnings, red for Stop and for what cannot be undone.

## Code

- Small and plain. No helper that is used once, no abstraction for later, no change beside the task.
- Comments say **why**, or where a number comes from. Never what the next line does.
- Python: ruff, 108 columns, few type hints. Data from outside goes through a strict Pydantic model. What a person can put right is `raise Refused("Sentence with what to do.")`.
- TypeScript: Prettier without semicolons, function components, no new dependency without a strong reason.
- A test's name is a sentence that states the rule: `test_a_friend_controls_only_the_ducks_they_were_given`. Every change of behaviour comes with one.

## Git and releases

- One change for each pull request. Say what you tested, on a real duck, on simulated ones, or not at all. Pictures for anything visible.
- Plain commit messages about what changed for people. **No lines about the tool that wrote it**: no co-author, session link or "generated with".
- Do not commit `.venv`, `node_modules`, `site/`, `docs/assets/motion/`, bundle ids, teams or signing files.
- Films and pictures stay in Git for ever. Record once, when the screen is final.
- **GitHub's "latest" release must stay the Android app.** The download links use `releases/latest/download/Quack.apk`. Any other release needs `--latest=false`.
- A tag `v*` publishes `client/` to PyPI through `publish.yml`. The tag must match the version in `client/pyproject.toml`, and a published version can never be replaced. Android's tags are `android-v*`.
- The site publishes itself from `main`.

## Traps

- `agent.py` and `agents.py` are different files. So are `robot_thinker.py` (the real duck's camera and microphone) and `live_thinker.py` (the browser's). `generation.py` is about language models, `lane.py` and `gateway.py` about the link to the robot.
- `docs/agents.md` is a guide for people, not a file like this one, although a Mac makes no difference between the two spellings. Do not rename it: the apps link to it. That is why the rules for the docs are in `frontend/AGENTS.md`.
- An empty `?duck=` means the first duck, not an error.
- "walk forward 2" is two seconds. "turn right 90" is degrees, "turn right 5" is seconds.
- +x is forward, +y is **left**, +turn is left, +pitch is **down**. Commands use degrees and millimetres, the wire radians and metres.
- `duck.bin` is in `frontend/public/` and in `ios/Quack/`, and Android builds with the second. The demo flock's `demo.json` is in both apps. Change both copies.
- A dashboard on a loopback address hides phones, friends and passkeys, and a duck's own microphone needs HTTPS. For those see `tests/browser_bridge.py` and `ios/scripts/fake_robot.py`.

Found something here that is no longer true? Correct it in the same change. `tests/test_docs.py` checks that every file named in these pages exists.
