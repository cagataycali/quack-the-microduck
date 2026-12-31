# Talk to your duck

Say what you want in plain words, by text or by voice, and your MicroDuck does it.

**Say it the way you would to a friend.** An agent turns your words into steps, and the chat tells each one in a few words, such as “Took a photo”. Short commands work [right away](https://cagataycali.github.io/quack-the-microduck/quickstart/). For conversation, connect a [model](https://cagataycali.github.io/quack-the-microduck/agents/#choose-a-model).

## What you can say

Name one duck, several, or “all”. Without a name, the agent uses the ducks ticked on your dashboard.

- “Sky, crouch, lean left, red light, then chirp”
- “Everyone, play ball”, “end the game”
- “Sky, explore the room”, “call this spot the kitchen door”, “go to the kitchen door”
- “Where did you last see the cat?”, “Did anyone come by?”, “Go to the dog”
- “How far has Sky walked?”, “Does Sun need an update?”, “Is the map ready?”
- “Sun, take a photo”, “Set the volume to 40”
- “What do you see?” It names the [AprilTags](https://cagataycali.github.io/quack-the-microduck/dashboard/#see-apriltags-during-a-move) and things in view, once agents may use the camera. In a call with OpenAI a real duck sees its picture from the start, if chat uses OpenAI too
- “Look at the sock basket”, “Turn to tag 110, then to the sock basket”. The head follows a tag with motion off too. Turning the body needs motion on. You can also [pick tags in the camera picture](https://cagataycali.github.io/quack-the-microduck/dashboard/#see-apriltags-during-a-move)
- “Get up”, “Sun, wake up”, when a duck has fallen over or has not started

A plain “stop” on any channel is handled before the model sees it.

The suggestions above the text field change to what fits now. A tap sends the words as if you had typed them, and the cross takes them away.

### On a real duck

(Film: “Say hello, look left and right, do a happy hop and sit down.” It tips over in the hop, and its answer says so. The film is shortened.)

(Film: “Look left and right. What is around you, and what is closest?” It turns its head, looks, measures and answers. The film is shortened.)

## Ways to talk

| | What it does | What it needs |
| --- | --- | --- |
| **Chat** | Type in the dashboard or the app. | Nothing for short commands, a model provider for conversation |
| **Voice** | Talk in the browser, through the app, or through a real duck's [own microphone and speaker](https://cagataycali.github.io/quack-the-microduck/duck-audio/). | An OpenAI or Gemini API key, or AWS credentials on the host for Nova Sonic |
| **Telegram** | Chat, send photos, ask for a camera frame or stop the ducks from anywhere. | A bot from [@BotFather](https://t.me/BotFather). Add each person with a one-time link or by their Telegram user ID. |
| **Thinker** | The agent that lets a duck act by itself. It reacts to live video and sound, or [checks in on its own](https://cagataycali.github.io/quack-the-microduck/roam/#a-life-of-its-own). | A model provider in **Settings** |

You set up voice, Telegram and the Thinker under **Agents**, in Talk or in the menu. After that, **Thinker** and **Voice** in the header switch them on and off from every place. **Voice** uses the duck's own microphone when its audio bridge is connected, and the microphone of your device otherwise. It is red while a microphone is open. Browser calls and duck calls can run together.

They all share one memory, the same tools and one timeline. Words from Telegram, from a call and from a duck that acts by itself say so. Recent activity from every channel goes to the agents as context, so connect only people and providers you trust with it.

### See what it thinks

(Film: A question to a real duck, its reasoning and its plan. Then the **Thinker** is switched on. The film is shortened.)

**Pictures, steps and earlier messages**

In chat, press a step for what was asked and what came back, and **Its reasoning** for how the agent came to it. OpenAI shares that only with some accounts, and short commands have none. Tap a picture to enlarge it. Picture previews expire after 15 minutes, or sooner when space runs out or the server restarts. Scroll up for earlier messages and choose **Latest** to come back.

## A character of its own

Your duck is somebody. In chat, in a call and with the Thinker it is one character: curious, warm and a little cheeky.

- **It speaks with its body.** Most answers come with a look, its light, a sound, its beak or a few steps, without being asked.
- **It keeps learning.** When it knows no move that fits, it looks for one in the [public library](https://cagataycali.github.io/quack-the-microduck/moves/) and performs it. Each is rehearsed in physics first, and a real duck gets none that fell over there.
- **It talks to people and things.** It asks, jokes and remembers what you told it.
- **“Stop”, “stay” and “quiet”** end all of that until you want it back.

Want it calmer? Write so under **Settings → Agent → Personality**, such as “calm, few gestures”. What the duck may do is up to the switches [below](https://cagataycali.github.io/quack-the-microduck/agents/#what-agents-may-do). On Telegram it only does what you ask, because nobody may be near it.

## NFC tags

Hold an NFC tag to the duck's head and its agent answers, also when nobody has the dashboard open. A sticker on the sock basket can say “put the sock in here”, one by the door “who is home?”.

- **Give a tag a meaning.** Write a text on it under **Care → Tags**, or ask in the chat: “write *dance for me* on this tag”. You can also hold an empty tag to the head and tell the duck what it stands for. It remembers the tag by its number.
- **What the duck does.** The agent hears what the tag says and does what fits, as far as it may move. It speaks through the duck when it has a voice, and the chat shows the whole answer. “Stop” on a tag stops the duck at once.
- **In the beak.** A tag on a thing that the duck holds in its beak does not wake the agent. It tells an agent that is picking something up what the duck has caught.
- **Whose words they are.** Anybody can write a tag, so the agent treats it like the wish of a guest.
- **Tags of the robot itself**, such as the one that changes between feet and skates, work without an agent, as before.

Each scanned tag is one paid answer from your model. Switch it off with **Answer NFC tags** in **Settings → What agents may do**. A real duck needs [the program that keeps its Wi-Fi networks](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#several-wi-fi-networks), because only the robot's own log says that a tag was there.

## What agents may do

- **Two switches in Settings → What agents may do** cover real ducks: one for gestures, one for walking, sitting, moves, games and photos. Both start on.
- **They act only while a duck's motion is on.** The owner switches it in **Drive**. They need no open dashboard for it.
- **You can change your mind.** Write or say something new while the duck is still busy. The agent can replace what it does, or line up what comes next. What you press yourself always comes first.
- **The camera is off** until you allow it on the same page.
- **Out of reach:** apart from getting up, agents cannot use the power, network, account or update pages.
- The Thinker has the same tools as the others, for its own duck.

## Choose a model

1. Open **Settings → Agent** and choose a provider: Anthropic, OpenAI, Google Gemini, Amazon Bedrock, Ollama or any OpenAI-compatible server.
2. Add its key, press **Load models** and pick one.
3. Pick a reasoning effort. The default is the highest effort the dashboard can identify; higher effort can take longer and cost more. Each model remembers your choices.

**Cloud models are billed to your account.** Bedrock has not been tested with a live account yet.

**Reply detail, speed and video**

- **Reply detail** sets how long replies are, on supported OpenAI models.
- **Processing speed** is the project default, Standard or [Fast](https://developers.openai.com/api/docs/guides/fast-mode), on supported OpenAI models. Fast costs twice the standard GPT-6.3 Astra token price, and OpenAI can still serve a request at Standard speed. It is separate from reasoning effort.
- **Video:** with agent camera access on and an OpenAI key saved, an agent can film a short clip through a real duck, with sound once its [audio bridge](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#speech-to-speech-on-the-duck) is connected. GPT-6.3 Astra watches it to answer questions about movement and sound, such as “did anyone walk past?”. Recording runs in the background, so the duck can dance while it films. Each recording makes billable OpenAI requests.

## Memory

Every agent learns by itself, on every channel: what people are called and what they like, corrections, where things belong, plans, what worked on which floor, and what a duck found out while exploring. It saves such a fact as a note while it answers. You can also say “remember that…”.

Before it answers about a person, a place, a thing or the past, it looks in its notes, in everything that was ever said and done, and in what the cameras saw.

- **Notes stay true.** Tell a duck when something changed and the new fact takes the place of the old one. Each note knows when it was learned and last confirmed, on which channel and by which duck.
- **Telegram stays private.** What someone writes there is found only there, by that person, and nobody else who writes to the duck on Telegram gets it. The agents at home see the latest messages, as from every channel, and are told not to pass them on. A note from such a talk is theirs alone, unless they want everyone to know it. You are the owner if you join first, or if you add your own user ID with **This is me**. The owner can also look up what was said at home and gets the Thinker's messages. Friends cannot, also not after you remove the owner: add the owner again, or the new one, with **This is me**.
- **A note is never an order.** It tells a duck something and starts nothing.

A note is kept until you delete it. Under **Agents → Memory** you search, correct and delete notes, mark the important ones and open a private one to everyone.

The agents are told never to save passwords, codes or keys, or guesses about whose face they see. Better not to tell them any: chat history keeps what you write.

**How a note is found**

- **Any words will do.** “Where are the keys?” finds “the key hangs by the door”, and “kapıda” finds “kapının”. Spelling with or without ı, ş and other accents makes no difference.
- **There is no limit.** With many notes, each answer gets the important ones and those that fit the moment. The agents search for the others.

**Two more ways to learn, with the model you chose for chat**

- **Learn after each conversation** is off at first, because it costs. When nobody has talked for 10 minutes, the model reads what is new and saves what the agents missed. That usually takes one request, and one more for each person who wrote on Telegram. A conversation here is one in chat, in a call, on Telegram or out loud with a Thinker. What the Thinker did and heard on its own is read along with it.
- **Learn from what happened so far** reads the history from before, once. The page says about how many requests that takes. You can stop it at any time, and it goes on from there the next time.

## Live interaction

Show the duck something, and it reacts. The Thinker watches and listens through a camera and a microphone while you play with it.

(Film: Each Thinker turn plays one expression and shows a short reply.)

1. Choose **OpenAI → GPT-6.3 Astra** in **Settings → Agent**.
2. Open **Agents → Thinker → Live interaction**, select a duck and turn on **May gesture**. **Think in the background** can stay off.
3. Press **Start live interaction**, then wave or say hello.

A simulated duck looks and listens through your browser. A real duck uses its own camera, once you allow it in **Settings → What agents may do** and its **Motion** is on, and its own microphone, once its [audio bridge](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#speech-to-speech-on-the-duck) is connected. Without a bridge, the browser's microphone fills in. Live interaction never enables controls or walks the duck.

**It costs money while it runs.** **Continuous** analyzes the latest four seconds, up to 15 turns a minute, and each turn can make several billable OpenAI requests. Choose a longer interval to spend less.

**Several ducks, one browser, and how to end it**

- Select another duck to start an independent session, with its own schedule, permissions and replies. Simulations in one browser can share a camera and microphone. Switch ducks in the chat toolbar to end just one.
- **Open Talk** shows gestures, replies and messages together, and **Speak** there starts a voice call alongside.
- Closing Agents keeps the session running. **End session** stops Thinker capture, **End** on the call closes it, and hiding the tab ends both. **Stop duck** halts the duck.

**Choosing the microphone and camera**

Use **Agents → Voice** for the browser microphone and **Agents → Thinker** for live inputs. Stop the session before switching inputs. When both sessions use the browser, they share one microphone. Auto prefers built-in devices once the browser reveals their names; on the first permission prompt macOS may still briefly wake a Continuity Camera. Choose a microphone and camera to pin them in this browser.

## Background checks

The Thinker can also keep a duck company all day, without a browser. [A life of its own](https://cagataycali.github.io/quack-the-microduck/roam/#a-life-of-its-own) has how, and what it costs.
