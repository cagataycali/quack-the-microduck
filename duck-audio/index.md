# Its voice

Talk to your duck through its own microphone and speaker, and let it speak up by itself.

You need a real duck with the audio bridge, and a [voice provider](https://cagataycali.github.io/quack-the-microduck/agents/#ways-to-talk) on a [deployed dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/).

In a browser you need none of this: **Speak** beside the text field starts a call there, and the call says whether it listens, thinks or speaks.

## Pair each duck

A small [bridge](https://github.com/cagataycali/quack-the-microduck/blob/main/app/duck_audio.py) on the duck carries its microphone and speaker to the dashboard. The duck opens the connection, so it needs no inbound port. The firmware and the video stream stay as they are.

1. Choose and save the provider in **Agents → Voice**. Its key stays on the dashboard.
2. On a MicroDuck, follow [Speech to speech on the duck](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#speech-to-speech-on-the-duck). It installs the bridge, pairs it and starts it at boot. Then go on with [Make a call](https://cagataycali.github.io/quack-the-microduck/duck-audio/#make-a-call).

**On another Linux device**

The device needs Python 3.11 or later, the `alsa-utils` commands `arecord` and `aplay`, access to its audio devices and a network route to the dashboard. Download **audio bridge** there or copy [duck_audio.py](https://github.com/cagataycali/quack-the-microduck/blob/main/app/duck_audio.py) to it. Run as an ordinary user with audio access. In the folder with the bridge, prepare an isolated environment.

```sh
python3 -m venv .voice
. .voice/bin/activate
python3 -m pip install 'websockets>=15,<17' 'numpy>=1.24' 'pywebrtc-audio==0.2.0'
```

Open the duck in **Agents → Voice** and press **Pair**. Run the displayed command on that device in the activated environment, and enter the pairing key at the hidden prompt. Leave the bridge running. For unattended startup, it accepts `--key-file PATH` pointing to an owner-only file with mode `0600`. Keep it outside the source tree.

Each key works for one duck. The server stores a fingerprint of it. Use **Unpair** to revoke it if lost.

The bridge keeps its microphone closed until a voice call, an enabled device Thinker, a duck that [speaks by itself](https://cagataycali.github.io/quack-the-microduck/duck-audio/#let-the-thinker-speak) or a recording [run](https://cagataycali.github.io/quack-the-microduck/dataset/) asks for sound. The dashboard shows a red microphone meanwhile.

## Make a call

Open the connected duck in **Agents → Voice** and choose **Talk through**. **End call** stops it, and so does closing the tab that started it. Otherwise it runs until you end it, and keeps billing while it runs. What you and the duck say appears in the shared chat under its name.

> [!WARNING]
> Anyone within earshot can speak to the agent and use the same tools as browser voice, including movement, memory and camera tools when configured. Enable motion only in a clear area with someone present. Ending a voice call does not stop a motion already accepted by the robot: use **Stop**.

- Talk over the duck to interrupt what it says. The agent keeps only what you heard of its reply. A tool it already called carries on.
- A request without a name normally applies to the speaking duck. Explicit names and “everyone” work across the flock. An unqualified stop still applies to everyone.
- Start at low volume and try one duck first. Several microphones in one room may hear each other or act on the same request, and each simultaneous call can incur separate provider charges.

**How it tells your voice from its own**

The bridge cancels the duck’s own voice in its microphone with WebRTC’s echo canceller ([pywebrtc-audio](https://github.com/strands-labs/pywebrtc-audio)), and passes everything else on. When the speech model hears you talking over the duck, the dashboard stops the duck's speaker. Without pywebrtc-audio the bridge mutes its microphone while the duck speaks, and only loud, sustained speech gets through. The server's log notes each reply that was cut off and each sound without a transcript. Interrupting the bridge with Ctrl+C releases the devices.

## Continuous observation

With **Use duck camera and microphone**, the Thinker watches and listens through a real duck without a browser. [Let it see and hear all the time](https://cagataycali.github.io/quack-the-microduck/roam/#let-it-see-and-hear-all-the-time) has the steps and the costs. The process resumes after a server restart or bridge reconnection, and its status stands next to the duck’s name.

A call, the Thinker and recordings share the microphone: all get the same stream at the same moment, even while the duck talks. When the bridge loses its connection, they wait up to 20 seconds for it and carry on. A call and the Thinker also share one [activity log](https://cagataycali.github.io/quack-the-microduck/architecture/#activity-log).

- Ending a call leaves an enabled Thinker listening. To turn off all capture, end the call and switch off **Think in the background** for the same duck. Unpairing revokes access and disables device capture.
- **Start live interaction** on a real duck also listens through its bridge when one is connected, and falls back to the browser microphone otherwise. Live interaction and **Use duck camera and microphone** cannot run at the same time for one duck.

## Let the Thinker speak

The duck can also speak up by itself. Turn on **May speak out loud** in **Agents → Thinker**. The Thinker then leaves a line, and the voice you chose under **Agents → Voice** says it. This works for scheduled checks, for **Use duck camera and microphone** and for live interaction.

- **During a call** the line is spoken at the next pause, without interrupting anyone. For a duck without its own call, a browser call speaks instead. The call answers people, and the Thinker adds what it sees.
- **Without a call** the duck speaks through its audio bridge. With **Use duck camera and microphone** the Thinker also hears people and holds a conversation with them: it answers, asks back and jokes, also while it walks. What they said goes to the chat in writing, because that is how it remembers the talk. When nobody is around it may make a remark to itself now and then. **Talk through** takes over at any time.

Each spoken line is a billable reply of the voice model. Switch **May speak out loud** off to keep a duck's thoughts in writing.

**Why it does not answer itself**

The Thinker reads what it said out loud, what people said and what other ducks said, each marked as such. Without a call the bridge opens the microphone while the duck speaks, but the voice model gets none of its sound.

## The beak goes along

While a duck speaks, its beak opens and shuts with its voice: wider for the loud parts, shut in the pauses. That works in every call, through its own speaker or in the browser, and when its Thinker speaks up. It is only a movement. The duck makes no sound for it.

Whatever else needs the beak comes first. It stays as it is while the duck holds something, while somebody has opened it or gave it a [motion of its own](https://cagataycali.github.io/quack-the-microduck/moves/#take-hold-of-something), and during moves, expressions and games that use it. It stays shut with motion off, with **Gestures** switched off in **Settings → What agents may do**, and after **Stop** until the duck's next reply.

## Audio setup

On a MicroDuck the service passes `--input plughw:CARD=facemic,DEV=0`, the face microphone, and nothing else is needed.

**Other devices and busy sound cards**

The bridge uses the default ALSA input and output with 16-bit mono PCM at the provider’s requested rates. For another device use `arecord -L` and `aplay -L`, then pass `--input NAME` or `--output NAME` to the bridge. Choose a plug device if the codec needs sample rate conversion. If a device is busy, close other recorders and check whether the configured PCM supports mixing with the duck’s own sounds. Reconnect after changing audio settings.

MicroDuck’s [recording tool](https://github.com/pollen-robotics/microduck/blob/main/duckctl/src/record.rs) captures microphone samples with ALSA, and its [sound service](https://github.com/pollen-robotics/microduck/blob/main/robotd/src/sound.rs) uses ALSA playback for clips.
