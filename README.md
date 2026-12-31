<div align="center">

<img src="docs/media/quack.svg" width="250" alt="Quack the MicroDuck">

# Bring your MicroDuck to life.

MicroDuck is a small walking robot from [Pollen Robotics](https://github.com/pollen-robotics/microduck). Quack gives it a home:<br>a dashboard, an app for your phone, and agents that understand plain words.

**[Try it now](#try-it-now)** · **[Get the app](#on-your-phone)** · [Website](https://cagataycali.github.io/quack-the-microduck/) · [Docs](#learn-more)

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/live/hero-still.webp"><img src="docs/media/live/hero.webp" width="100%" alt="The dashboard while a real duck stands up, walks forward and back, looks around and sits down again. You see its camera picture with names and distances, and the duck in 3D. An iPhone and an Apple Watch in front show the same duck."></picture>

<sub>A real duck at home, filmed from its dashboard. The camera picture is its own.</sub>

</div>

Quack is free, open source and runs on your own computer. It is an independent project, not made by Pollen Robotics. **No robot yet?** Start with a simulated one.

## Try it now

You need macOS or Linux with Git, Make, Node.js 24 and either [uv](https://docs.astral.sh/uv/) or Python 3.12.

```sh
git clone https://github.com/cagataycali/quack-the-microduck.git
cd quack-the-microduck
make start
```

The first run installs everything, which takes a few minutes. Then your dashboard opens in the browser, with a simulated duck in it. Hold **W** and it walks. Type `Look left, then turn right 45 degrees and chirp` and it does.

The duck is simulated, the dashboard is the real one. **Settings → Agent** connects a model, and then you can talk freely, call your duck and switch on its Thinker. **Add a duck** adds more, simulated or real. It answers only the computer it runs on: for your phone, for friends and around the clock, [give your duck a home](#give-your-duck-a-home).

Rather start on your phone? [The app](#on-your-phone) has a demo flock inside.

## Drive

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/story/drive-still.webp"><img src="docs/media/story/drive.webp" align="right" width="42%" alt="A MicroDuck walks, steps aside and turns"></picture>

**Take it for a walk.** Hold **W** **A** **S** **D** to walk and **Q** **E** to turn, push two sticks on your phone, or pick up a gamepad. You see what your duck sees while it goes. Drive one, or tick the whole flock and drive them all at once.

[Drive your duck](docs/dashboard.md) · [Ducks and friends](docs/flock.md)

<br clear="right">

## Talk

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/story/talk-still.webp"><img src="docs/media/story/talk.webp" align="right" width="42%" alt="A MicroDuck looks to its left, then turns to its right"></picture>

**Just say it.** An agent, an AI model that can move your duck, turns your words into steps and tells you how it went. Type, call it, or write to it on Telegram. Use Anthropic, OpenAI, Gemini, Bedrock, Ollama or any OpenAI-compatible server, with your own key.

[Talk to your duck](docs/agents.md) · [Give it a voice](docs/duck-audio.md)

<br clear="right">

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/live/talk-still.webp"><img src="docs/media/live/talk.webp" width="100%" alt="Somebody types: How would you get the right sock into your basket? The duck's reasoning opens in the chat, then its plan in eight steps. After that the Thinker is switched on, and the duck writes down what it sees and thinks by itself."></picture>

**See what it thinks.** The chat shows each step your duck takes, the pictures it looked at and, when the model shares it, its reasoning. Switch on the **Thinker** at the top and it acts by itself. Its thoughts appear in the same chat. <sub>The film is shortened.</sub>

## Teach

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/story/teach-still.webp"><img src="docs/media/story/teach.webp" align="right" width="42%" alt="A MicroDuck kicks with its right foot, then with its left"></picture>

**Show it a trick.** People train moves and share them on Hugging Face. Find one and watch it tried out in a physics simulator. Then teach it to your duck, and from now on just say its name.

[Teach your duck](docs/moves.md) · [Nine moves to try](docs/moves.md#moves-to-try) · [Before a real duck tries one](docs/moves.md#on-a-real-duck) · [Share a move](docs/moves.md#share-a-move)

<br clear="right">

## Roam

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/media/story/roam-still.webp"><img src="docs/media/story/roam.webp" align="right" width="42%" alt="A MicroDuck walks, looks around, turns and walks on"></picture>

**Let it find its own way.** A real duck can map your home and remember where it saw the cat. Send it there, or turn on its Thinker, an agent that lives in the duck: it greets people, explores, and rests when its battery is low.

[Let your duck roam](docs/roam.md) · [What it remembers](docs/roam.md#remembering-what-it-saw)

<br clear="right">

<a id="on-your-iphone"></a>

## On your phone

See, drive, talk and stop, from the sofa or from the train. The apps are free, need no account, and come with a demo flock, so they work before you own a duck.

<a href="docs/ios-app.md"><img src="docs/media/ios-header.webp" width="100%" alt="Three robot ducks around an iPhone held sideways. The phone shows a duck's camera with two sticks, a small map and the Stop button."></a>

<table>
  <tr>
    <td width="50%" align="center"><a href="docs/ios-app.md"><img src="docs/media/ios-screens.webp" alt="Quack on four iPhones and an Apple Watch: a duck, driving, the map and a chat"></a></td>
    <td width="50%" align="center"><a href="docs/android-app.md"><img src="docs/media/android-screens.webp" alt="Quack on four Android phones and a round watch: a duck, driving, the map and a chat"></a></td>
  </tr>
  <tr>
    <td align="center"><b>iPhone, iPad and Apple Watch</b><br><a href="https://apps.apple.com/us/app/quack-microduck-control/id6850831330"><b>Download on the App Store</b></a> · <a href="docs/ios-app.md">Guide</a><br><sub>iOS 26, iPadOS 26 and watchOS 26 or later.</sub></td>
    <td align="center"><b>Android and Wear OS</b><br><a href="https://github.com/cagataycali/quack-the-microduck/releases/latest/download/Quack.apk"><b>Download Quack.apk</b></a> · <a href="docs/android-app.md">Guide</a><br><sub>Android 9 or later, no Google services needed.</sub></td>
  </tr>
</table>

To see your own ducks, choose **Settings → Phones → Pair a phone** on your [deployed dashboard](#give-your-duck-a-home) and scan the code with the app.

## In your AI app

Claude, Codex and other AI apps can use your ducks too: look around, walk, learn a move or find the cat. In your dashboard, choose **Settings → Connect an AI app** and make a key. The set-up for your app appears beside it. For Claude Code it is one command:

```sh
claude mcp add --transport http quack https://duck.example.com/mcp --header "Authorization: Bearer quack_your_key"
```

Apps that start a program on your computer, such as Claude Desktop, use [a small one from PyPI](https://pypi.org/project/quack-the-microduck/):

```json
{
  "mcpServers": {
    "quack": {
      "command": "uvx",
      "args": ["quack-the-microduck"],
      "env": { "QUACK_URL": "https://duck.example.com", "QUACK_API_KEY": "quack_your_key" }
    }
  }
}
```

A dashboard on the same computer has the address `http://127.0.0.1:8098`. A real duck still moves only while you have its **Motion** switched on. [Connect an AI app](docs/mcp.md) has the set-up for each app.

<a id="bring-your-real-ducks"></a>

## Give your duck a home

One small Linux computer at home looks after every duck and keeps what they learn. There is no Quack cloud. You come in through a Cloudflare Tunnel, so no port opens on your router. Each duck's own software runs the walk and has the last word on every command.

The computer needs Docker Engine with Compose v2, Make, Python 3.9 or later and a domain on Cloudflare, but no GPU.

```sh
python3 scripts/duck.py init duck --domain example.com
make up       # start the dashboard on this computer, ready for the tunnel
make tunnel   # paste the tunnel token from Cloudflare (or: make provision)
make deploy   # start the tunnel and check it over HTTPS
make token    # your first sign-in, in a private terminal
```

Sign in, save a passkey, then choose **Add a duck** with the robot's address and the code from its card. The [guide](docs/deployment.md) explains each step, and [Prepare a MicroDuck](docs/microduck-setup.md) shows what to do once on the robot. [Firmware](docs/research.md) lists the versions we tested.

This is your deployed dashboard: the same one, but always on, and you reach it from your phone and from anywhere. Friends can join, and your ducks get a voice of their own. An update signs nobody out. Cloud model calls are billed to your own account. A Thinker on **Continuous** can take up to 21,600 turns a day per duck, and slower schedules cost less.

## Stay safe

A MicroDuck is a walking robot, and agents can move it once you switch its motion on.

- **Give it the floor**, with space around it. Never a table.
- **Keep Stop close:** Space, **B** on a gamepad, the locked phone or your watch. It stops every duck and ends trips, games and combos. A single move that has begun plays to its end, and the motors stay on.
- **Rehearse a new move first.** On a real duck, agents only run moves that passed a rehearsal.

[Before a real duck walks](docs/quickstart.md#stay-safe) has the whole list.

## Learn more

| | |
| --- | --- |
| **Start** | [What is MicroDuck?](docs/what-is-microduck.md) · [Quickstart](docs/quickstart.md) · [Give your duck a home](docs/deployment.md) · [Prepare a MicroDuck](docs/microduck-setup.md) · [Pair a phone](docs/phones.md) |
| **Use** | [Drive](docs/dashboard.md) · [Talk](docs/agents.md) · [Teach](docs/moves.md) · [Roam](docs/roam.md) · [Ducks and friends](docs/flock.md) · [Connect an AI app](docs/mcp.md) · [Runs](docs/dataset.md) · [Team arena](docs/arena.md) |
| **Real ducks** | [Everything it can do](docs/robot.md) · [Its voice](docs/duck-audio.md) · [Firmware](docs/research.md) · [Troubleshooting](docs/troubleshooting.md) |
| **Under the hood** | [How it works](docs/architecture.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) |

## Thanks

Quack builds on [Pollen Robotics](https://www.pollen-robotics.com)' open MicroDuck firmware, walking policies and robot model. It also uses [Strands Agents](https://strandsagents.com), [MuJoCo](https://mujoco.org), [aiortc](https://github.com/aiortc/aiortc), [FastAPI](https://fastapi.tiangolo.com), [Preact](https://preactjs.com), [three.js](https://threejs.org) and [YOLOX](https://github.com/Megvii-BaseDetection/YOLOX) by Megvii. Servo measurements come from [BAM](https://github.com/Rhoban/bam) by Rhoban.

## License

The code of the dashboard and of both apps is MIT licensed. [Third-party credits and license texts](licenses/README.md) cover everything else bundled, such as Pollen's assets, the servo measurements and the fonts. The duck's 3D shapes, the 8-bit logo drawn from them, the pictures and films of them and of the apps, and the move previews are shared under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/), so they may only be used non-commercially.

<sub>Quack the MicroDuck is an independent project. It is not made, endorsed or supported by Pollen Robotics.</sub>

## Join the flock

**If Quack made you smile, [give it a star](https://github.com/cagataycali/quack-the-microduck).** The button is at the top of this page, and every star helps another duck find a home.

Have a MicroDuck? [Bring it home](#give-your-duck-a-home). No duck yet? [Meet a simulated one](#try-it-now). Then share what yours can do: bug reports, docs, [moves](docs/moves.md#share-a-move) and new features are all welcome, and none of the tests needs a robot. [Contributing](CONTRIBUTING.md) shows how to begin.

<div align="center">

<a href="https://www.star-history.com/#cagataycali/quack-the-microduck&Date"><picture><source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=cagataycali/quack-the-microduck&type=Date&theme=dark"><img src="https://api.star-history.com/svg?repos=cagataycali/quack-the-microduck&type=Date" width="600" alt="How the number of stars on GitHub grew over time"></picture></a>

</div>
