# Talk through a MicroDuck

The microphone beside chat starts a browser call. **Agents → Voice** also offers a separate call for each physical duck. Each call uses the saved voice provider and its own conversation session. Public transcripts and tool activity appear in shared chat under the speaking duck’s name. The dashboard shows a red microphone when a duck call, a device Thinker or a recording [run](dataset.md) is using audio.

MicroDuck’s [recording tool](https://github.com/pollen-robotics/microduck/blob/main/duckctl/src/record.rs) captures microphone samples with ALSA. The [sound service](https://github.com/pollen-robotics/microduck/blob/main/robotd/src/sound.rs) uses ALSA playback for clips. The dashboard supplies a small outbound bridge for live speech. It leaves the firmware and video stream unchanged.

## Pair each duck

1. Add a physical duck on an HTTPS dashboard. Choose and save the provider in **Agents → Voice**. Keep provider credentials on the dashboard.
2. On a MicroDuck, follow [Speech to speech on the duck](microduck-setup.md#speech-to-speech-on-the-duck). It installs Python, the bridge and its key in `/var/lib/robot/duck-audio` and starts the bridge at boot. Skip steps 3 and 4 here.

   On another Linux device, download **audio bridge** there or copy [duck_audio.py](../app/duck_audio.py) to it. The device needs Python 3.11 or later, the `alsa-utils` commands `arecord` and `aplay`, access to its audio devices and a network route to the dashboard. Run as an ordinary user with audio access. In the folder with the bridge, prepare an isolated environment.

   ```sh
   python3 -m venv .voice
   . .voice/bin/activate
   python3 -m pip install 'websockets>=15,<17' 'numpy>=1.24' 'pywebrtc-audio==0.2.0'
   ```

3. Press **Pair** beside the duck. Run the displayed command on that duck in the activated environment. Enter its pairing key at the hidden prompt. Each key works for one duck. The server stores a fingerprint. Use **Unpair** to revoke it if lost.
4. Leave the bridge running. Its microphone stays closed until a voice call, an enabled device Thinker or a recording [run](dataset.md) requests audio. For unattended startup, the bridge accepts `--key-file PATH` pointing to an owner-only file with mode `0600`. Keep it outside the source tree. No inbound port is required on the duck.

## Make a call

Choose **Talk through** beside the connected duck. Keep the initiating dashboard tab connected. **End call** stops one duck. Closing the tab or losing the session also ends the call. Otherwise it runs until you end it, and keeps billing while it runs. Interrupting the bridge with Ctrl+C releases the devices. Each simultaneous call can incur separate provider charges.

Anyone within earshot can speak to the agent and use the same tools as browser voice, including movement, memory and camera tools when configured. Enable motion only in a clear area with someone present. A request without a target normally applies to the speaking duck. Explicit names and “everyone” work across the flock. An unqualified stop still applies to everyone. Use the dashboard stop control whenever needed. Ending a voice call does not stop a motion already accepted by the robot.

Start at low volume and try one duck first. The bridge cancels the duck’s own voice in its microphone with WebRTC’s echo canceller ([pywebrtc-audio](https://github.com/strands-labs/pywebrtc-audio)), and passes everything else on. When the speech model hears you talking over the duck, the dashboard stops the duck's speaker, and the agent keeps only what you heard of its reply. Without pywebrtc-audio the bridge mutes its microphone while the duck speaks, and only loud, sustained speech gets through. Multiple microphones in one room may hear each other or act on the same request. Keep other calls off until you have checked acoustics and targeting.

## Continuous observation

Select the duck under **Agents → Thinker**. Choose **Continuous** with GPT-6.3 Astra and allow agent camera access. **Use duck camera and microphone** starts a server process that pairs the robot’s own camera with its microphone. The process stays active after you close the browser and resumes after a server restart or bridge reconnection. Check the status next to the duck’s name. Each enabled duck uses separate model calls. The bridge can serve this process and a voice call together.

The voice call and the Thinker share recent transcripts and observations. Ending a call leaves an enabled Thinker listening. To turn off all capture, end the call and switch off **Think in the background** for the same duck. Unpairing revokes access and disables device capture. **Start live interaction** on a physical duck also listens through its bridge when one is connected, and falls back to the browser microphone otherwise. Live interaction and **Use duck camera and microphone** cannot run at the same time for one duck.

## Audio setup

The bridge uses the default ALSA input and output with 16-bit mono PCM at the provider’s requested rates. On a MicroDuck the service passes `--input plughw:CARD=facemic,DEV=0`, the face microphone. For another device use `arecord -L` and `aplay -L`, then pass `--input NAME` or `--output NAME` to the bridge. Choose a plug device if the codec needs sample rate conversion. If a device is busy, close other recorders and check whether the configured PCM supports mixing with the duck’s own sounds. Reconnect after changing audio settings.
