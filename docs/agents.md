# Talk to your duck

Just say it. An agent turns your words into steps, and the duck does them. Type in the dashboard, call, or write from your phone.

::scene look-turn | Every tool call shows in chat, from Running to Done, beside the reply.

[The demo](quickstart.md) understands short commands such as `Battery?` or `Look left, then chirp`. Everything else on this page needs a [deployed dashboard](deployment.md) and a [model](#choose-a-model).

## What you can say

Name one duck, several, or “all”. Without a name, the agent uses the ducks ticked on your dashboard.

- “Sky, crouch, lean left, red light, then chirp”
- “Everyone, play ball”, “end the game”
- “Sky, curious, hop twice, turn around and sit”
- “Sky, explore the room”, “call this spot the kitchen door”, “go to the kitchen door”, “walk to x 1.2, y −0.4”
- “Where did you last see the cat?”, “Did anyone come by?”, “Go to the dog”
- “How far has Sky walked?”, “Does Sun need an update?”, “Is the map ready?”
- “Sun, take a photo”, “Set the volume to 40”
- “Get up”, “Sun, wake up” (when a duck has fallen over or has not started)

A plain “stop” on any channel is handled before the model sees it.

## Ways to talk

| | What it does | What it needs |
| --- | --- | --- |
| **Chat** | Type in the dashboard or the app. | Nothing for short commands, a model provider for conversation |
| **Voice** | Talk in the browser, through the app, or through a real duck's [own microphone and speaker](duck-audio.md). | An OpenAI or Gemini API key, or AWS credentials on the host for Nova Sonic |
| **Telegram** | Chat, send photos, ask for a camera frame or stop the ducks from anywhere. | A bot from [@BotFather](https://t.me/BotFather). Add each person with a one-time link. |
| **Thinker** | The agent that lets a duck act by itself. It reacts to live video and sound, or [checks in on its own](roam.md#a-life-of-its-own). | A model provider in **Settings** |

You set up voice, Telegram and the Thinker under **Agents**. Browser calls and duck calls can run together.

They all share one memory, the same tools and one timeline. Each entry shows where it came from, and recent activity from every channel goes to the agents as context, so connect only people and providers you trust with it.

In chat, expand a tool card for its input and full result, and tap a picture to enlarge it. Picture previews expire after 15 minutes, or sooner when space runs out or the server restarts. Scroll up for earlier messages and choose **Latest** to come back.

## What agents may do

- **Two switches in Settings** cover real ducks: one for gestures, one for walking, sitting, moves, games and photos. Both start on.
- **They act only while a person has the controls enabled.** A fall pauses controls, so an agent can get a duck up only while its controls are kept on.
- **The camera is off** until you allow it in **Settings**.
- **Out of reach:** apart from getting up, agents cannot use the power, network, account or update pages.
- The Thinker has the same tools as the others, for its own duck.

## Choose a model

Under **Settings → Agent**, choose a provider, add its key, press **Load models** and pick one. Anthropic, OpenAI, Google Gemini, Amazon Bedrock, Ollama and any OpenAI-compatible server work. **Cloud models are billed to your account.** Bedrock has not been tested with a live account yet.

Pick a reasoning effort too. The default is the highest effort the dashboard can identify; higher effort can take longer and cost more. Each model remembers your choices.

??? note "Reply detail, speed and video"
    - **Reply detail** sets how long replies are, on supported OpenAI models.
    - **Processing speed** is the project default, Standard or [Fast](https://developers.openai.com/api/docs/guides/fast-mode), on supported OpenAI models. Fast costs twice the standard GPT-6.3 Astra token price, and OpenAI can still serve a request at Standard speed. It is separate from reasoning effort.
    - **Video:** with agent camera access on and an OpenAI key saved, an agent can film a short clip through a real duck, with sound once its [audio bridge](microduck-setup.md#speech-to-speech-on-the-duck) is connected. GPT-6.3 Astra watches it to answer questions about movement and sound, such as “did anyone walk past?”. Recording runs in the background, so the duck can dance while it films. Each recording makes billable OpenAI requests.

## Memory

Every agent learns by itself, on every channel: what people are called and what they like, corrections, where things belong, plans, what worked on which floor, and what a duck found out while exploring. It saves such a fact as a note while it answers, without asking. You can also say “remember that…”. Before it answers about a person, a place, a thing or the past, it looks in its notes, in everything that was ever said and done, and in what the cameras saw.

- **Notes stay true.** Tell a duck when something changed and the new fact takes the place of the old one. Each note knows when it was learned and last confirmed, on which channel and by which duck.
- **Any words will do.** “Where are the keys?” finds “the key hangs by the door”, and “kapıda” finds “kapının”. Spelling with or without ı, ş and other accents makes no difference.
- **There is no limit.** With many notes, each answer gets the important ones and those that fit the moment. The agents search for the others.
- **Telegram stays private.** What someone writes there is found only there, by that person. A note from such a talk is theirs alone, unless they want everyone to know it. The first person you connected counts as the owner and can also look up what was said at home. Friends cannot.
- **A note is never an order.** It tells a duck something and starts nothing.

The agents are told never to save passwords, codes or keys, or guesses about whose face they see. Better not to tell them any: chat history keeps what you write.

Under **Agents → Memory** you search, correct and delete notes, mark the important ones and open a private one to everyone. Two more ways to learn are there, both with the model you chose for chat:

- **Learn after each conversation** is off at first, because it costs. When nobody has talked for 10 minutes, the model reads what is new and saves what the agents missed. That usually takes one request, and one more for each person who wrote on Telegram. A conversation here is one in chat, in a call or on Telegram. What the Thinker did and heard on its own is read along with it.
- **Learn from what happened so far** reads the history from before, once. The page says about how many requests that takes. You can stop it at any time, and it goes on from there the next time.

## Live interaction

Show the duck something, and it reacts. The Thinker watches and listens through a camera and a microphone while you play with it.

::scene express | Each Thinker turn plays one expression and shows a short reply.

1. Choose **OpenAI → GPT-6.3 Astra** in **Settings**.
2. Open **Agents → Thinker**, select a duck and turn on **May gesture**. Scheduled check-ins can stay off.
3. Press **Start live interaction**, then wave or say hello.

A simulated duck looks and listens through your browser. A real duck needs agent camera access in **Settings** and its controls enabled. It uses its own camera, and its own microphone once its [audio bridge](microduck-setup.md#speech-to-speech-on-the-duck) is connected; without one, the browser's microphone fills in. Live interaction never enables controls or walks the duck.

**Continuous** analyzes the latest four seconds, up to 15 turns a minute, and each turn can make several billable OpenAI requests. Choose a longer interval to spend less.

??? note "Several ducks, one browser, and how to end it"
    - Select another duck to start an independent session, with its own schedule, permissions and replies. Simulations in one browser can share a camera and microphone. Switch ducks in the chat toolbar to end just one.
    - **Open shared chat** shows gestures, replies and messages together, and **Talk** there starts a voice call alongside.
    - Closing Agents keeps the session running. **End session** stops Thinker capture, **End voice** closes the call, and hiding the tab ends both. **Stop duck** halts the duck and keeps controls only if you kept them on.

??? note "Choosing the microphone and camera"
    Use **Agents → Voice** for the browser microphone and **Agents → Thinker** for live inputs. Stop the session before switching inputs. When both sessions use the browser, they share one microphone. Auto prefers built-in devices once the browser reveals their names; on the first permission prompt macOS may still briefly wake a Continuity Camera. Choose a microphone and camera to pin them in this browser.

## Background checks

The Thinker can also keep a duck company all day, without a browser. [A life of its own](roam.md#a-life-of-its-own) has how, and what it costs.
