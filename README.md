<div align="center">

<img src="docs/media/quack.svg" width="344" height="122" alt="">

# Quack the MicroDuck

**A friendly home for your MicroDucks: walk them, talk to them, teach them new tricks.**

[![MIT license](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![GitHub stars](https://img.shields.io/github/stars/cagataycali/quack-the-microduck?logo=github)](https://github.com/cagataycali/quack-the-microduck/stargazers)
[![Last commit](https://img.shields.io/github/last-commit/cagataycali/quack-the-microduck)](https://github.com/cagataycali/quack-the-microduck/commits/main)
[![Open issues](https://img.shields.io/github/issues/cagataycali/quack-the-microduck)](https://github.com/cagataycali/quack-the-microduck/issues)
[![Pull requests welcome](https://img.shields.io/badge/PRs-welcome-brightgreen.svg)](CONTRIBUTING.md)

[![Python 3.12](https://img.shields.io/badge/python-3.12-3776AB?logo=python&logoColor=white)](https://www.python.org)
[![Node.js 24](https://img.shields.io/badge/node.js-24-5FA04E?logo=nodedotjs&logoColor=white)](https://nodejs.org)
[![Strands Agents](https://img.shields.io/badge/agents-Strands-0f7a3e)](https://strandsagents.com)
[![MuJoCo](https://img.shields.io/badge/physics-MuJoCo-1d2b22)](https://mujoco.org)
[![Moves on Hugging Face](https://img.shields.io/badge/moves-Hugging%20Face-FFD21E?logo=huggingface&logoColor=black)](https://huggingface.co/models?search=microduck)
[![Pollen Robotics MicroDuck](https://img.shields.io/badge/robot-MicroDuck-ffa817)](https://github.com/pollen-robotics/microduck)

[Try it](#try-it-now) · [Moves to try](#moves-to-try) · [Real ducks](#bring-your-real-ducks) · [Docs](#learn-more) · [Join the flock](#join-the-flock)

</div>

Quack the MicroDuck is a dashboard and a set of [Strands](https://strandsagents.com) agents for [Pollen Robotics MicroDucks](https://github.com/pollen-robotics/microduck), the small walking robots. Walk your duck with **W A S D**, ask it in plain words to look left and chirp, send it to the kitchen on its own map, and let it roam the house when you are busy. Look after one duck or the whole flock, teach them moves that other people trained, and talk to them in chat, by voice or on Telegram.

No robot yet? `make demo` runs simulated ducks on your computer, with built-in local commands in chat, so you can start today. Model providers, voice, Telegram, the Thinker, invites and dataset sync need a [deployed dashboard](#what-runs-where).

![A real MicroDuck's live camera beside a simulated duck's 3D twin in the dashboard, each with its battery and Stop button](docs/screens/flock.png)

<sub>Quack the MicroDuck is an independent project. It is not made, endorsed or supported by Pollen Robotics.</sub>

## Try it now

You need macOS or Linux with Git, Make, Node.js 24 and either [uv](https://docs.astral.sh/uv/) or Python 3.12.

```sh
git clone https://github.com/cagataycali/quack-the-microduck.git
cd quack-the-microduck
make demo
```

The first run installs everything and builds the dashboard, which takes a few minutes. Then open [127.0.0.1:8098](http://127.0.0.1:8098), meet your first duck and try these:

- Open **Controls**. **W**/**S** walk, **A**/**D** step sideways, **Q**/**E** turn and **Space** stops. A gamepad works too.
- Type `Look left, then turn right 45 degrees and chirp` in chat.
- Under **Moves**, open **Find moves → Official** and press **Simulate** on any move.
- Choose **Add a duck** twice, tick all three under **All ducks** and drive them at once.
- Start **Games → Play ball** and watch the **Map** fill in.

The [dashboard guide](docs/dashboard.md) has every button and shortcut.

### What runs where

| | `make demo` | [Deployed dashboard](#bring-your-real-ducks) |
| --- | :-: | :-: |
| Simulated ducks: walking, moves, combos, games and the map | ✓ | ✓ |
| Chat | Local commands | Your model provider or local commands |
| Voice, Telegram and the Thinker | – | ✓ |
| Passkey sign-in and friend invites | – | ✓ |
| Dataset sync to Hugging Face | – | ✓ |
| Real ducks, with their camera, microphone and speaker | – | ✓ |

## Talk to it

![From a sentence to a step: you ask, the agent calls duck_perform, and the duck turns a quarter turn and chirps](docs/media/sentence.svg)

Ask in plain words. The agent turns your sentence into the same steps the combo builder uses, waits for each one and tells you how it went. A turn ends when the duck's own heading says it has turned far enough.

On a deployed dashboard, agents work with Anthropic, OpenAI, Google Gemini, Amazon Bedrock, Ollama or any OpenAI-compatible server. When you allow it, they can see through the duck's camera, hear through its microphone, remember what you tell them and message you on Telegram. The Thinker turns each duck into a small, curious character that checks in on its own. See [Agents](docs/agents.md).

Cloud model calls are billed to your account. A Thinker on **Continuous** can take up to 21,600 turns a day per duck, and slower schedules cost less. Bedrock has not been tested with a live account yet.

![Shared chat over a real duck's camera: the agent checks the battery, then looks left, turns 45 degrees and chirps](docs/screens/talk.png)

## Teach it new moves

![Teach a duck a new move: find it on Hugging Face, rehearse it in MuJoCo, let the duck learn it, then use it by name](docs/media/moves.svg)

People train MicroDuck moves and share them on Hugging Face. Pick one in **Find moves**, watch it rehearsed in a MuJoCo copy of your duck, and add it. Your duck then knows it by name, in chat and in combos.

![Find moves rehearsing one of Pollen's official policies: "It stayed up in the rehearsal"](docs/screens/moves.png)

## Moves to try

This project's author, [cagataydev](https://huggingface.co/cagataydev) on Hugging Face, trained more than a hundred MicroDuck moves in simulation and shared them. These nine move on their own when you press **Simulate**. Select a clip to watch its full replay. 🔊 marks the three with sound.

| Silly walks | Showtime | Game day |
| :-: | :-: | :-: |
| [<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/policies/drunk-duck-still.webp"><img src="docs/media/policies/drunk-duck.webp" width="240" alt="Watch Drunk Duck's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-002-drunk-duck/resolve/main/replay.mp4)<br>**[Drunk Duck](https://huggingface.co/cagataydev/microduck-002-drunk-duck)**<br>A dramatically wobbly duck that always tries to catch itself. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/policies/ballet-solo-still.webp"><img src="docs/media/policies/ballet-solo.webp" width="240" alt="Watch Ballet Solo's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-033-ballet-solo/resolve/main/replay.mp4)<br>**[Ballet Solo](https://huggingface.co/cagataydev/microduck-033-ballet-solo)**<br>A stepping pirouette around a small patch of floor. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/policies/stadium-wave-still.webp"><img src="docs/media/policies/stadium-wave.webp" width="240" alt="Watch Stadium Wave's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-096-stadium-wave/resolve/main/replay.mp4)<br>**[Stadium Wave](https://huggingface.co/cagataydev/microduck-096-stadium-wave)**<br>A crouch travels along a row of four ducks and back. |
| [<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/policies/crab-walk-still.webp"><img src="docs/media/policies/crab-walk.webp" width="240" alt="Watch Crab Walk's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-026-crab-walk/resolve/main/replay.mp4)<br>**[Crab Walk](https://huggingface.co/cagataydev/microduck-026-crab-walk)**<br>Slides sideways along a shelf of toys and keeps them in view. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/policies/marching-band-still.webp"><img src="docs/media/policies/marching-band.webp" width="240" alt="Watch Marching Band's full replay with sound (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-031-marching-band/resolve/main/replay.mp4)<br>**[Marching Band](https://huggingface.co/cagataydev/microduck-031-marching-band)** 🔊<br>Its head keeps time through a sweeping turn. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/policies/floor-is-lava-still.webp"><img src="docs/media/policies/floor-is-lava.webp" width="240" alt="Watch Floor Is Lava's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-047-floor-is-lava/resolve/main/replay.mp4)<br>**[Floor Is Lava](https://huggingface.co/cagataydev/microduck-047-floor-is-lava)**<br>Forward, sideways, a pause, then across. |
| [<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/policies/slow-motion-still.webp"><img src="docs/media/policies/slow-motion.webp" width="240" alt="Watch Slow Motion's full replay with sound (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-025-slow-motion/resolve/main/replay.mp4)<br>**[Slow Motion](https://huggingface.co/cagataydev/microduck-025-slow-motion)** 🔊<br>Stretches every stride, shown in real time. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/policies/beatbox-battle-still.webp"><img src="docs/media/policies/beatbox-battle.webp" width="240" alt="Watch Beatbox Battle's full replay with sound (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-030-beatbox-battle/resolve/main/replay.mp4)<br>**[Beatbox Battle](https://huggingface.co/cagataydev/microduck-030-beatbox-battle)** 🔊<br>A triple accent, a deliberate pause, then a faster reply. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/policies/duck-tag-still.webp"><img src="docs/media/policies/duck-tag.webp" width="240" alt="Watch Duck Tag's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-020-duck-tag/resolve/main/replay.mp4)<br>**[Duck Tag](https://huggingface.co/cagataydev/microduck-020-duck-tag)**<br>Closes in, tips its head to tag, and escapes backward. |

To find them, open **Find moves → Hub search** and type `cagataydev`, or paste a repository id such as `cagataydev/microduck-026-crab-walk` to open that move directly. [The collection](https://huggingface.co/collections/cagataydev/microduck) has the rest, along with [Team Crossing](https://huggingface.co/cagataydev/microduck-team-crossing), the MAPPO policy that steers four ducks in the team arena.

All nine have only been tested in simulation. Ballet Solo crossed a modeled joint limit in all 48 of its fresh simulations, so never run it on a real duck. Slow Motion's page also says to keep it in simulation. **Simulate** any other move before you run it on a real duck, and turn on [`policy.allow_community`](docs/flock.md#on-a-real-duck) so the duck can learn moves from outside Pollen's account.

## Play, explore and watch the flock

<table>
  <tr>
    <td width="50%"><img src="docs/screens/map.png" alt="The real duck's own floor map, with the things its camera recognised and the refrigerator it was just sent to"></td>
    <td width="50%"><img src="docs/screens/arena.png" alt="Four ducks trading corners in the team arena, with their paths drawn on the floor"></td>
  </tr>
  <tr>
    <td>Watch the floor map grow, and click it or ask in chat to send the duck somewhere. It can chase a ball or a laser dot too.</td>
    <td>Four simulated ducks trade corners without touching in the <a href="docs/arena.md">team arena</a>, after a two-file download.</td>
  </tr>
  <tr>
    <td><img src="docs/screens/dark.png" alt="The dashboard in its dark theme, with a real duck's 3D twin and its live camera"></td>
    <td align="center"><img src="docs/screens/phone.png" alt="The dashboard on a phone" width="190"></td>
  </tr>
  <tr>
    <td>Light and dark themes.</td>
    <td>The same dashboard on your phone.</td>
  </tr>
</table>

There is more:

- A physical duck can [walk to places on its own map](docs/robot.md#going-somewhere), roam on its own, and remember the people, pets and things its camera recognised, and where.
- Telemetry for every joint, and recordings to replay in the 3D twin.
- A [dataset of every run](docs/dataset.md), with full-rate video and sound, to share on Hugging Face.
- Passkey sign-in for you, and time-limited invite links for friends who may drive or only watch.

## How it fits together

![How Quack the MicroDuck fits together: people reach one Linux machine through a Cloudflare Tunnel, and it talks to the ducks, model providers and Hugging Face](docs/media/stack.svg)

One small Linux machine looks after every duck in your home. You and your friends reach it through a Cloudflare Tunnel, so no port opens on your router. It talks to each duck over WebRTC on your network. Each duck's own software, robotd, runs the walking policy and has the final say on every command. [How it works](docs/architecture.md) goes deeper.

## Bring your real ducks

When your MicroDucks arrive, give them a home on any small Linux machine that stays on. It needs Docker Engine with Compose v2, Make, Python 3.9 or later and a domain on Cloudflare, but no GPU. You always sign in through the Cloudflare Tunnel, at home or anywhere else.

```sh
python3 scripts/duck.py init duck --domain example.com
make up       # start the dashboard on loopback, ready for the tunnel
make tunnel   # paste the tunnel token from Cloudflare (or: make provision)
make deploy   # start the Cloudflare Tunnel and check it over HTTPS
make token    # your first sign-in, in a private terminal
```

The [deployment guide](docs/deployment.md) explains each step. Sign in at `https://duck.example.com` with that token, save a passkey, then choose **Add a duck** with each robot's address and the setup code from its card. Every duck shares the same dashboard, memory and agents. To learn moves from any Hugging Face account, draw the map and talk through the duck, [prepare each MicroDuck](docs/microduck-setup.md) once.

**Tested firmware.** The dashboard advertises robot API 79. Automated tests cover [daemon 0.25.0](https://github.com/pollen-robotics/microduck/tree/daemon-v0.25.0), and API 78 at microduck [7cc3999](https://github.com/pollen-robotics/microduck/tree/7cc399920d6ac7b4d7daa6f3f00a0afbb51d0f01). Walking, turning, head control, the camera, the map and the audio bridge were checked on one physical MicroDuck running daemon 0.24.2. [Firmware compatibility](docs/research.md) has the details.

## Stay safe

A MicroDuck is a walking robot, and agents can move it once someone enables its controls.

- Run it on the floor with space around it, never on a table.
- Keep **Stop** in reach: Space, or **B** on a gamepad. It stops every duck and ends their games and combos. It does not cut servo power.
- **Simulate** a move from someone else's account before you run it. On a real duck, agents only run moves that passed a rehearsal.
- Speeds, head travel and body lean follow [the robot's own limits](docs/robot.md#how-far-it-moves). A walk or turn has no time limit, so stop one that goes wrong.
- Charge the duck before long sessions.

## Learn more

| Guide | What is inside |
| --- | --- |
| [Use the dashboard](docs/dashboard.md) | Keys, views, telemetry, recordings and Stop |
| [Agents](docs/agents.md) | Chat, voice, Telegram, the Thinker and live interaction |
| [Several ducks, friends and moves](docs/flock.md) | Adding ducks, inviting friends and learning moves |
| [Everything the robot can do](docs/robot.md) | Each robot feature and how far it moves |
| [Prepare a MicroDuck](docs/microduck-setup.md) | Robot settings and the voice bridge |
| [Talk through a MicroDuck](docs/duck-audio.md) | Voice calls and audio settings |
| [Deployment and commissioning](docs/deployment.md) | The host, Cloudflare, sign-in, the first robot and Bluetooth |
| [Run dataset](docs/dataset.md) | Recorded runs and Hugging Face datasets |
| [Team arena](docs/arena.md) | Four simulated ducks and their model files |
| [Firmware compatibility](docs/research.md) | What the robot's API offers and what the dashboard uses |
| [How it works](docs/architecture.md) | The architecture and the tests |
| [Troubleshooting](docs/troubleshooting.md) | Common problems and what to do |

The same guides are also on the [documentation website](https://cagataycali.github.io/quack-the-microduck/).

## Join the flock

- **Try it.** `make demo` needs no robot and no account.
- **Share a move.** Publish a public Hugging Face model with `microduck` in its name, a `manifest.json` and an ONNX file at its root, and it appears in **Find moves → Hub search**. Crab Walk's [`manifest.json`](https://huggingface.co/cagataydev/microduck-026-crab-walk/blob/main/manifest.json) is a working example, with `obs_len`, `action_len` and the `command` the move runs with. Add a `replay.mp4` so people can watch it first.
- **Help out.** Bug reports, docs, moves and new robot features are all welcome, and none of the tests needs a robot. [Contributing](CONTRIBUTING.md) shows how to set up and check a change. Please report vulnerabilities privately, as [Security](SECURITY.md) describes.
- **Star the repo.** If Quack the MicroDuck made you smile, a star helps other duck owners find it. Quack!

## Thanks

Quack the MicroDuck builds on [Pollen Robotics](https://www.pollen-robotics.com)' open MicroDuck firmware, walking policies and robot model. It also uses [Strands Agents](https://strandsagents.com), [MuJoCo](https://mujoco.org), [aiortc](https://github.com/aiortc/aiortc), [FastAPI](https://fastapi.tiangolo.com), [Preact](https://preactjs.com), [three.js](https://threejs.org) and [YOLOX](https://github.com/Megvii-BaseDetection/YOLOX) by Megvii. Servo measurements come from [BAM](https://github.com/Rhoban/bam) by Rhoban.

## License

The dashboard code is MIT licensed. [Third-party credits and license texts](licenses/README.md) cover everything else bundled, such as Pollen's assets, the servo measurements and the fonts. The duck's 3D shapes, the 8-bit logo drawn from them and the move previews above are shared under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/), so they may only be used non-commercially.

## Star history

<a href="https://www.star-history.com/#cagataycali/quack-the-microduck&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=cagataycali/quack-the-microduck&type=Date&theme=dark">
    <img alt="Star history of Quack the MicroDuck" src="https://api.star-history.com/svg?repos=cagataycali/quack-the-microduck&type=Date">
  </picture>
</a>
