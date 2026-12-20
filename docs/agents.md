# Agents

Press **Enter** to send or **Shift+Enter** for a new line. Chat renders Markdown while the reply arrives and preserves the original text in history. Scroll up to read earlier messages and choose **Latest** to return to the conversation. Expand a tool card to see its input and full result.

The shared chat orders dashboard messages, Telegram, Voice transcripts and Thinker updates by time. Each entry shows its source. Recent activity from every channel goes to the agents as context. Only connect people and providers you trust with that information.

Under **Settings → Agent**, choose a model and its reasoning effort. The default uses the highest supported effort the dashboard can identify. Higher effort can take longer and cost more. You can change reply detail on supported OpenAI models. Each model remembers your choices.

For supported OpenAI models, **Processing speed** selects the project default, Standard or [Fast](https://developers.openai.com/api/docs/guides/fast-mode). Fast costs twice the standard GPT-6.3 Astra token price. OpenAI can serve a request at Standard speed. Speed and reasoning effort are separate settings.

With agent camera access on and an OpenAI key saved, the agent can also record a short video through a physical duck, with sound from its microphone when its [audio bridge](microduck-setup.md#speech-to-speech-on-the-duck) is connected. GPT-6.3 Astra watches the clip to answer questions about movement and sound, such as “did anyone walk past?” Each recording makes billable OpenAI requests.

Chat shows the agent’s tool calls alongside its replies. Expand a call for its input and result. Tap a picture to enlarge it. Picture previews expire after 15 minutes or sooner when space runs out or the server restarts.

On a deployed dashboard, open **Agents** in the header. They share one memory with the chat and know every duck by name.

| Agent | What it does | What it needs |
| --- | --- | --- |
| Voice | Talk in the browser or through a paired [duck microphone and speaker](duck-audio.md). | An OpenAI or Gemini API key, or AWS credentials on the host for Nova Sonic |
| Telegram | Chat, send photos, ask for a camera frame or stop the ducks from a phone. | A bot from [@BotFather](https://t.me/BotFather). Add each person with a one-time link. |
| Thinker | Reacts to live video and sound, or checks status, recent conversation and notes in the background. | A model provider in **Settings** |

Say “remember that…” on any channel to save a note. Delete notes under **Agents**. Open **Agents → Voice** to pair a physical duck and start a call through its own microphone and speaker. Browser calls and duck calls can run together. Each has the same tools, including movement under the usual controls.

## Choosing audio and video inputs

Use **Agents → Voice** for the browser microphone or **Agents → Thinker** for live inputs. Stop the session before switching inputs. When both sessions use the browser, they share one microphone. Auto prefers built-in devices once the browser reveals their names. On the first permission prompt macOS may still briefly activate a Continuity Camera. Choose an explicit microphone and camera to pin them in this browser.

## Live interaction

Choose **OpenAI → GPT-6.3 Astra** in Settings. Open **Agents → Thinker**, select a duck, turn on **May gesture** and press **Start live interaction**. You can leave scheduled check-ins off. In simulation the browser supplies video and sound. On hardware, allow agent camera access in Settings and enable controls for that duck. It uses its own camera, and its own microphone once its [audio bridge](microduck-setup.md#speech-to-speech-on-the-duck) is connected. Without a connected bridge the browser microphone fills in.

Select another duck in the same panel to start an independent session. Each duck has its own schedule, permissions and responses. Simulations in the same browser can share the selected camera and microphone. Switch ducks in the chat toolbar to end just one session.

Wave or say hello. Each successful turn plays one available expression and shows a short reply. **Continuous** analyzes the latest four seconds, up to 15 turns a minute. Each turn can make several billable OpenAI requests. Choose a longer interval to reduce usage.

Choose **Open shared chat** to see gestures, replies and incoming messages together. Use **Talk** there for a simultaneous voice call. Closing Agents keeps the session running. **End session** stops Thinker capture and **End voice** closes the call. Hiding the tab ends both. **Stop duck** halts the duck and keeps controls only if you kept them on. Live interaction never enables controls or walks the duck.

## Background checks

Select a duck in **Agents → Thinker** and turn on **Think in the background**. Each duck checks its own status and permitted camera frames. It can read the flock’s shared timeline, including what a person said near each duck and how the duck replied. Its tools target only that duck. A browser interaction pauses that duck’s scheduled checks while the others continue.

Each schedule runs on the server even with the browser closed. **Continuous** starts up to one check every four seconds, up to 21,600 billable turns a day **per duck**. Slower schedules are available. Enabling one duck leaves the others unchanged. Existing settings belong to the original duck. Newly added ducks start with checks off.

For a physical duck, [install and pair the audio bridge](microduck-setup.md#speech-to-speech-on-the-duck), select GPT-6.3 Astra, allow agent camera access and choose **Continuous**. Turn on **Use duck camera and microphone** to run continuous audio and video checks without a browser. This starts that duck’s schedule and sends four-second clips to OpenAI. It can share the microphone with a voice call. When no owner holds controls, it can still post observations. It cannot arm itself.
