<div align="center">

<img src="docs/media/logo.svg" width="112" alt="">

# Duck the Mini

**A friendly home for your MicroDucks.**

[![Dashboard checks](https://github.com/cagataycali/duck-the-mini/actions/workflows/tests.yml/badge.svg)](https://github.com/cagataycali/duck-the-mini/actions/workflows/tests.yml)
[![MIT license](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![GitHub stars](https://img.shields.io/github/stars/cagataycali/duck-the-mini?logo=github)](https://github.com/cagataycali/duck-the-mini/stargazers)
[![Last commit](https://img.shields.io/github/last-commit/cagataycali/duck-the-mini)](https://github.com/cagataycali/duck-the-mini/commits/main)
[![Open issues](https://img.shields.io/github/issues/cagataycali/duck-the-mini)](https://github.com/cagataycali/duck-the-mini/issues)
[![Pull requests welcome](https://img.shields.io/badge/PRs-welcome-brightgreen.svg)](CONTRIBUTING.md)

[![Python 3.12](https://img.shields.io/badge/python-3.12-3776AB?logo=python&logoColor=white)](https://www.python.org)
[![Node.js 24](https://img.shields.io/badge/node.js-24-5FA04E?logo=nodedotjs&logoColor=white)](https://nodejs.org)
[![Strands Agents](https://img.shields.io/badge/agents-Strands-0f7a3e)](https://strandsagents.com)
[![MuJoCo](https://img.shields.io/badge/physics-MuJoCo-1d2b22)](https://mujoco.org)
[![Moves on Hugging Face](https://img.shields.io/badge/moves-Hugging%20Face-FFD21E?logo=huggingface&logoColor=black)](https://huggingface.co/models?search=microduck)
[![Pollen Robotics MicroDuck](https://img.shields.io/badge/robot-MicroDuck-ffa817)](https://github.com/pollen-robotics/microduck)

[Try it](#try-it-now) · [How it fits together](#how-it-fits-together) · [Docs](#learn-more) · [Contribute](CONTRIBUTING.md)

</div>

Drive one duck or the whole flock, teach them moves that other people trained, and talk to them in chat, by voice or on Telegram. Duck the Mini is a dashboard and a set of [Strands](https://strandsagents.com) agents for [Pollen Robotics MicroDucks](https://github.com/pollen-robotics/microduck), the small walking robots.

No robot yet? Every feature runs on simulated ducks on your laptop, so you can start today.

![Three ducks side by side in the dashboard, each with its own 3D twin, battery and Stop button](docs/screens/flock.png)

<sub>Duck the Mini is an independent project. It is not made, endorsed or supported by Pollen Robotics.</sub>

## Try it now

You need macOS or Linux with Git, Make, Node.js 24 and either [uv](https://docs.astral.sh/uv/) or Python 3.12.

```sh
git clone https://github.com/cagataycali/duck-the-mini.git
cd duck-the-mini
make demo
```

Open [127.0.0.1:8098](http://127.0.0.1:8098) and meet your first duck. Then try these:

- Open **Controls** and walk with **W**, **A**, **S**, **D**. **Q** and **E** turn, and **Space** stops. A gamepad works too.
- Type `Look left, then turn right 45 degrees and chirp` in chat.
- Under **Moves**, open **Find moves → Official** and press **Simulate** on any move.
- Choose **Add a duck** twice, then drive all three at once.
- Start **Games → Play ball** and watch the **Map** fill in.

The [dashboard guide](docs/dashboard.md) has every button and shortcut.

## How it fits together

![How Duck the Mini fits together: people reach one Linux machine through a Cloudflare Tunnel, and it talks to the ducks, model providers and Hugging Face](docs/media/stack.svg)

One small Linux machine looks after every duck in your home. You and your friends reach it through a Cloudflare Tunnel, so no port opens on your router. It talks to each duck over WebRTC on your network. Each duck's own software, robotd, runs the walking policy and has the final say on every command. [How it works](docs/architecture.md) goes deeper.

## Talk to it

![From a sentence to a step: you ask, the agent calls duck_perform, and the duck turns a quarter turn and chirps](docs/media/sentence.svg)

Ask in plain words. The agent turns your sentence into the same steps the combo builder uses, waits for each one and tells you how it went. A turn ends when the duck's own heading says it has turned far enough.

When you allow it, agents can see through the duck's camera, hear through its microphone, remember what you tell them and message you on Telegram. They work with Anthropic, OpenAI, Google Gemini, Amazon Bedrock, Ollama or any OpenAI-compatible server. With no provider set up, chat still runs commands like the one above. See [Agents](docs/agents.md).

![Shared chat over the duck's camera view, beside the controls panel](docs/screens/talk.png)

## Teach it new moves

![Teach a duck a new move: find it on Hugging Face, rehearse it in MuJoCo, let the duck learn it, then use it by name](docs/media/moves.svg)

People train MicroDuck moves and share them on Hugging Face. Pick one in **Find moves**, watch it rehearsed in a MuJoCo copy of your duck, and add it. Your duck then knows it by name, in chat and in combos.

![Find moves rehearsing one of Pollen's official policies: "It stayed up in the rehearsal"](docs/screens/moves.png)

## Play, explore and watch the flock

<table>
  <tr>
    <td width="50%"><img src="docs/screens/map.png" alt="The floor map growing while the duck plays ball, with its 3D twin in a corner"></td>
    <td width="50%"><img src="docs/screens/arena.png" alt="Four ducks trading corners in the team arena, with their paths drawn on the floor"></td>
  </tr>
  <tr>
    <td>Chase a ball or a laser dot, and watch the floor map grow.</td>
    <td>Four simulated ducks trade corners without touching in the <a href="docs/arena.md">team arena</a>.</td>
  </tr>
  <tr>
    <td><img src="docs/screens/dark.png" alt="The dashboard in its dark theme"></td>
    <td align="center"><img src="docs/screens/phone.png" alt="The dashboard on a phone" width="190"></td>
  </tr>
  <tr>
    <td>Light and dark themes.</td>
    <td>The same dashboard on your phone.</td>
  </tr>
</table>

There is also telemetry for every joint, recordings to replay in the 3D twin, a [dataset of every run](docs/dataset.md) to share on Hugging Face, passkey sign-in for you, and time-limited invite links for friends who may drive or only watch.

## Bring your real ducks

When your MicroDucks arrive, give them a home on any small Linux machine that stays on. It needs Docker Engine with Compose v2, Make and Python 3.9 or later, and no GPU. A domain on Cloudflare lets you reach it from anywhere.

```sh
python3 scripts/duck.py init duck --domain example.com
make up                    # the dashboard on 127.0.0.1:8098, with sign-in
make deploy                # the Cloudflare Tunnel, checked over HTTPS
make token                 # your first sign-in, in a private terminal
```

`make deploy` needs a tunnel token first, and the [deployment guide](docs/deployment.md) walks through it. Sign in, save a passkey, then choose **Add a duck** with each robot's address and the setup code from its card. Every duck shares the same dashboard, memory and agents.

Walking, turning, head control, the camera, the floor map and voice through the duck have all been checked on a physical MicroDuck. To learn moves from any Hugging Face account, draw the map and talk through the duck, [prepare each MicroDuck](docs/microduck-setup.md) once.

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

## Join in

Bug reports, docs, moves and new robot features are all welcome, and none of the tests needs a robot. [Contributing](CONTRIBUTING.md) shows how to set up and check a change. Please report vulnerabilities privately, as [Security](SECURITY.md) describes.

## Thanks

Duck the Mini builds on [Pollen Robotics](https://www.pollen-robotics.com)' open MicroDuck firmware, walking policies and robot model. It also uses [Strands Agents](https://strandsagents.com), [MuJoCo](https://mujoco.org), [aiortc](https://github.com/aiortc/aiortc), [FastAPI](https://fastapi.tiangolo.com), [Preact](https://preactjs.com) and [three.js](https://threejs.org). Servo measurements come from [BAM](https://github.com/Rhoban/bam) by Rhoban.

## License

The dashboard code is MIT licensed. [Third-party credits and license texts](licenses/README.md) cover the pixel lettering, Pollen assets, servo measurements and bundled fonts. The 3D shapes of the duck may only be used non-commercially.

## Star history

If Duck the Mini made you smile, a star helps other duck owners find it.

<a href="https://www.star-history.com/#cagataycali/duck-the-mini&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=cagataycali/duck-the-mini&type=Date&theme=dark">
    <img alt="Star history of Duck the Mini" src="https://api.star-history.com/svg?repos=cagataycali/duck-the-mini&type=Date">
  </picture>
</a>
