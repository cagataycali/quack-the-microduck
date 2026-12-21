# Agents

::scene look-turn | Every tool call shows in chat, from Running to Done, beside the reply.

Chat, voice, Telegram and the Thinker share one memory, the same tools and one timeline. Each entry shows where it came from, and recent activity from every channel goes to the agents as context, so connect only people and providers you trust with it.

## Chat

Press **Enter** to send and **Shift+Enter** for a new line. Replies render as Markdown while they arrive. Expand a tool card for its input and full result, and tap a picture to enlarge it. Picture previews expire after 15 minutes, or sooner when space runs out or the server restarts. Scroll up for earlier messages and choose **Latest** to come back.

Say “remember that…” on any channel to save a note. Delete notes under **Agents**.

## Choose a model

Under **Settings → Agent**, pick a model and its reasoning effort. The default is the highest effort the dashboard can identify; higher effort can take longer and cost more. Each model remembers your choices.

| Setting | What it does |
| --- | --- |
| Reply detail | How long replies are, on supported OpenAI models. |
| **Processing speed** | The project default, Standard or [Fast](https://developers.openai.com/api/docs/guides/fast-mode), on supported OpenAI models. Fast costs twice the standard GPT-6.3 Astra token price, and OpenAI can still serve a request at Standard speed. It is separate from reasoning effort. |

With agent camera access on and an OpenAI key saved, an agent can also film a short clip through a physical duck, with sound once its [audio bridge](microduck-setup.md#speech-to-speech-on-the-duck) is connected. GPT-6.3 Astra watches it to answer questions about movement and sound, such as “did anyone walk past?”. Recording runs in the background, so the duck can dance while it films. Each recording makes billable OpenAI requests.

## The agents

On a deployed dashboard, open **Agents** in the header. They know every duck by name.

| Agent | What it does | What it needs |
| --- | --- | --- |
| Voice | Talk in the browser or through a paired [duck microphone and speaker](duck-audio.md). | An OpenAI or Gemini API key, or AWS credentials on the host for Nova Sonic |
| Telegram | Chat, send photos, ask for a camera frame or stop the ducks from a phone. | A bot from [@BotFather](https://t.me/BotFather). Add each person with a one-time link. |
| Thinker | Reacts to live video and sound, or checks status, recent conversation and notes in the background. | A model provider in **Settings** |

Every agent, the Thinker included, has the same tools, movement among them, under the usual controls. Each can get a fallen duck back up while its controls are kept on. Agents see the duck's own map with coordinates, name places on it, send the duck somewhere and explore, and remember the people, animals and things a physical duck's camera recognised, where and when. See [Going somewhere](robot.md#going-somewhere) and [Remembering what it saw](robot.md#remembering-what-it-saw).

Open **Agents → Voice** to pair a physical duck and call through its own microphone and speaker. Browser calls and duck calls can run together.

## Choosing audio and video inputs

Use **Agents → Voice** for the browser microphone and **Agents → Thinker** for live inputs. Stop the session before switching inputs. When both sessions use the browser, they share one microphone. Auto prefers built-in devices once the browser reveals their names; on the first permission prompt macOS may still briefly wake a Continuity Camera. Choose a microphone and camera to pin them in this browser.

## Live interaction

::scene express | Each Thinker turn plays one expression and shows a short reply.

1. Choose **OpenAI → GPT-6.3 Astra** in **Settings**.
2. Open **Agents → Thinker**, select a duck and turn on **May gesture**. Scheduled check-ins can stay off.
3. Press **Start live interaction**, then wave or say hello.

In simulation the browser supplies video and sound. On hardware, allow agent camera access in **Settings** and enable controls for that duck: it uses its own camera, and its own microphone once its [audio bridge](microduck-setup.md#speech-to-speech-on-the-duck) is connected. Without a bridge the browser microphone fills in.

**Continuous** analyzes the latest four seconds, up to 15 turns a minute, and each turn can make several billable OpenAI requests. Choose a longer interval to spend less.

- Select another duck to start an independent session, with its own schedule, permissions and replies. Simulations in one browser can share a camera and microphone. Switch ducks in the chat toolbar to end just one.
- **Open shared chat** shows gestures, replies and messages together, and **Talk** there starts a voice call alongside.
- Closing Agents keeps the session running. **End session** stops Thinker capture, **End voice** closes the call, and hiding the tab ends both. **Stop duck** halts the duck and keeps controls only if you kept them on.
- Live interaction never enables controls or walks the duck.

## Background checks

Select a duck in **Agents → Thinker** and turn on **Think in the background**. The duck then lives as a small, curious character. Every check-in it does one thing: gets up after a fall, rests on a low battery, walks over to greet someone its camera saw, approaches an animal, looks at something new, explores an unknown part of its map and names landmarks there, or just looks around.

- Movement needs **May gesture** and the duck's controls kept on. Each duck checks its own status and permitted camera frames, reads the flock's shared timeline (what a person said near each duck, and how it replied), and its tools reach only that duck.
- Each schedule runs on the server, even with the browser closed. **Continuous** starts up to one check every four seconds: up to 21,600 billable turns a day **per duck**. Slower schedules are available.
- A browser interaction pauses that duck's scheduled checks while the others go on. Enabling one duck leaves the others unchanged, and new ducks start with checks off. Existing settings belong to the original duck.

For a physical duck, [install and pair the audio bridge](microduck-setup.md#speech-to-speech-on-the-duck), select GPT-6.3 Astra, allow agent camera access and choose **Continuous**. **Use duck camera and microphone** then runs continuous audio and video checks without a browser, sending four-second clips to OpenAI, and can share the microphone with a voice call. When no owner holds controls it can still post observations. It cannot arm itself.
