# What is MicroDuck?

A small robot duck that walks on two legs, made by Pollen Robotics. Quack is the open-source home you give it.

**25 cm tall, and it walks.** MicroDuck weighs 825 g and moves with 15 motors. It has a camera, a distance sensor, a microphone and a speaker. It walks, sits, kicks a ball, picks things up with its beak and gets back up when it falls. How it does each of these was trained in a simulator, and you can train more.

| | |
| --- | --- |
| **Made by** | [Pollen Robotics](https://pollen-robotics.com/microduck/), who also write it “Microduck” |
| **Price** | $399 before taxes and shipping, as a pre-order on [Pollen's page](https://pollen-robotics.com/microduck/) in December 2026. A battery and a game controller come with it. |
| **Colors** | Cream, graphite, lavender and sky |
| **Its software** | [Open source](https://github.com/pollen-robotics/microduck), under the Apache 2.0 license |

## What does Quack add?

Pollen's own software makes the duck walk and has the last word on every command. Quack is what you use it with: a [dashboard](https://cagataycali.github.io/quack-the-microduck/dashboard/) in your browser, apps for [iPhone](https://cagataycali.github.io/quack-the-microduck/ios-app/) and [Android](https://cagataycali.github.io/quack-the-microduck/android-app/), and [agents](https://cagataycali.github.io/quack-the-microduck/agents/) that understand plain words.

- **[Drive](https://cagataycali.github.io/quack-the-microduck/dashboard/)** it and see what it sees.
- **[Talk](https://cagataycali.github.io/quack-the-microduck/agents/)** to it, and it does what you say.
- **[Teach](https://cagataycali.github.io/quack-the-microduck/moves/)** it a move that somebody trained.
- **[Let it roam](https://cagataycali.github.io/quack-the-microduck/roam/)**: it maps your home and remembers where it saw the cat.

## Is Quack made by Pollen Robotics?

No. Quack is an independent project by [Cagatay Cali](https://github.com/cagataycali) and [everyone who helps](https://cagataycali.github.io/quack-the-microduck/project/contributing/). Pollen Robotics does not make, endorse or support it. If something in Quack does not work, [ask here](https://github.com/cagataycali/quack-the-microduck/issues/new/choose), not at Pollen.

## Do I need a robot?

No. [Three commands](https://cagataycali.github.io/quack-the-microduck/quickstart/) start your dashboard with a simulated duck on your computer. It walks, learns moves, plays and understands short commands, and with a model anything you say. The [iPhone](https://cagataycali.github.io/quack-the-microduck/ios-app/) and [Android](https://cagataycali.github.io/quack-the-microduck/android-app/) apps have a demo flock inside, so you can look around on your phone first.

## Where can I get a MicroDuck?

From [Pollen Robotics](https://pollen-robotics.com/microduck/). Quack sells nothing.

## What does Quack cost?

Nothing. The dashboard and both apps are free and [open source](https://github.com/cagataycali/quack-the-microduck), under the MIT license. There is no subscription, and there are no ads.

If you choose an AI model from a company such as OpenAI or Anthropic, that company bills you for it. Short commands need no model, and a model on your own computer costs nothing per message.

## What do I need to run it?

| To | You need |
| --- | --- |
| [Start with a simulated duck](https://cagataycali.github.io/quack-the-microduck/quickstart/) | A Mac or Linux computer with Git, Make, Node.js 24 and either uv or Python 3.12 |
| [Give your duck a home](https://cagataycali.github.io/quack-the-microduck/deployment/) | A small Linux computer that stays on, with Docker, and a domain of your own on Cloudflare |
| Use the [iPhone app](https://cagataycali.github.io/quack-the-microduck/ios-app/) | iOS 26 or iPadOS 26, and watchOS 26 for the watch app |
| Use the [Android app](https://cagataycali.github.io/quack-the-microduck/android-app/) | Android 9 or later, and Wear OS 3 or later for the watch app |

None of it needs a GPU.

## Which AI models can it use?

You choose. Chat works with Anthropic, OpenAI, Google Gemini, Amazon Bedrock, Ollama and any server that speaks OpenAI's protocol. Voice calls need OpenAI, Gemini or Amazon Nova Sonic. [Choose a model](https://cagataycali.github.io/quack-the-microduck/agents/#choose-a-model) shows how.

## What leaves my home?

There is no Quack cloud. Your dashboard runs on your own computer and keeps what your ducks learn there. Something leaves it only when you set that up or ask for it:

- **An AI model from a company** gets your messages, the sound of a voice call, the agents' notes and the state of your ducks. It gets camera pictures only after you allow agent camera access in **Settings**.
- **Telegram** carries what you write to your duck there.
- **Cloudflare** carries your connection when you open the dashboard through its tunnel.
- **Hugging Face** is where moves come from, so it sees your internet address when you look through them.
- **Runs** stay at home until you [export or sync them](https://cagataycali.github.io/quack-the-microduck/dataset/#what-leaves-the-dashboard).

The robot's own software is Pollen's. It sends anonymous usage data to Pollen, never pictures or sound, and [you can turn that off](https://github.com/pollen-robotics/microduck/blob/main/docs/robot/telemetry.md).

## Can I teach it something of my own?

Yes. People train moves in Pollen's open simulator setup, [microduck_rl](https://github.com/pollen-robotics/microduck_rl), and share them on Hugging Face. [Teach your duck a trick](https://cagataycali.github.io/quack-the-microduck/moves/) shows how to find one, watch it rehearsed and [share yours](https://cagataycali.github.io/quack-the-microduck/moves/#share-a-move).

Ready? The [Quickstart](https://cagataycali.github.io/quack-the-microduck/quickstart/) has a duck walking on your screen in a few minutes.
