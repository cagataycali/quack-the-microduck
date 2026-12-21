# Prepare a MicroDuck

Do this once on each physical duck. It lets the duck learn moves from any Hugging Face account, draws the floor map, and installs the bridge that lets agents hear and speak through the duck. A duck works with the dashboard without any of it.

Hold the face button for five seconds. The network light blinks blue while SSH is open over Wi-Fi, for 30 minutes. Log in from a computer on the same network.

```sh
ssh microduck@<duck-ip>
```

The robot's system is read-only and most of `/var/lib` is cleared at every boot. Everything below keeps its files in `/var/lib/robot`, which survives reboots and OS updates.

## Robot settings

Paste this function into the duck's shell. It changes one setting in the robot's own overrides, `/var/lib/robot/robotd.toml`, and keeps the previous file as `robotd.toml.bak`. The same settings are also in `sudo robotctl configure`, a full-screen editor.

```sh
duck_set() {  # duck_set <table> <key> <value>
  f=/var/lib/robot/robotd.toml
  sudo touch "$f" && sudo cp -p "$f" "$f.bak" || return
  sudo awk -v t="[$1]" -v k="$2" -v v="$3" '
    function put() { print k " = " v; done = 1 }
    $0 == t { print; inside = 1; next }
    inside && /^\[/ { if (!done) put(); inside = 0 }
    inside && $0 ~ "^" k "[ \t]*=" { if (!done) put(); next }
    { print }
    END { if (!done) { if (!inside) { print ""; print t } put() } }
  ' "$f.bak" | sudo tee "$f" >/dev/null
}
```

```sh
# Learn moves published outside Pollen's Hugging Face account. Takes effect at the next download.
duck_set policy allow_community true
# Draw the floor map shown under Map
duck_set map enabled true && sudo systemctl restart mapd
# Show what this robot changes from the defaults
robotctl configure --list
```

Without `allow_community`, learning a move from another account fails with “… is a community policy, and this robot only fetches policies from pollen-robotics”. Turning it off again stops new downloads but leaves learned moves installed. Other robot settings are read when the robot service starts. Sit the duck down, change them, then run `sudo systemctl restart robotd`.

## Speech to speech on the duck

A small [bridge](../app/duck_audio.py) on the duck carries its face microphone and speaker to the dashboard. The duck opens the connection, so it needs no inbound port. It powers voice calls through the duck and lets the Thinker hear through the duck. See [Talk through a MicroDuck](duck-audio.md) for calls and audio settings.

1. In the dashboard, choose a provider under **Agents → Voice**, then press **Pair** beside the duck. Copy the pairing key, which is shown once. The command shown there ends in `/ws/duck-audio/<slug>`. You need that `<slug>`.
2. From this repository on your computer, copy the bridge to the duck and log in.

   ```sh
   scp app/duck_audio.py microduck@<duck-ip>:/tmp/duck_audio.py
   ssh microduck@<duck-ip>
   ```

3. On the duck, install a standalone Python 3.12, which takes about 100 MB, together with the bridge. The duck has no Python of its own.

   ```sh
   D=/var/lib/robot/duck-audio
   sudo install -d -o microduck -g microduck -m 750 "$D" && cd "$D" &&
   curl -fsSLo python.tar.gz https://github.com/astral-sh/python-build-standalone/releases/download/20261215/cpython-3.12.16%2B20261215-aarch64-unknown-linux-gnu-install_only_stripped.tar.gz &&
   echo '377068f63325422b75679c9c1b3f9a73d5630ea545b289cfe4bc6b969dfd1c20  python.tar.gz' | sha256sum -c - &&
   tar -xzf python.tar.gz && rm python.tar.gz &&
   python/bin/python3 -m pip install --quiet --no-cache-dir --disable-pip-version-check 'websockets>=15,<17' 'numpy>=1.24' 'pywebrtc-audio==0.2.0' &&
   install -m 640 /tmp/duck_audio.py duck_audio.py && echo installed
   ```

4. Save the pairing key. It is read without echoing and stored in a file only you can read.

   ```sh
   (cd /var/lib/robot/duck-audio && umask 077 && read -rsp 'Pairing key: ' KEY && echo && printf '%s\n' "$KEY" > key)
   ```

5. Start the bridge at boot. Set your dashboard's hostname and the duck's slug first. The service file belongs on the read-only system partition, so this step makes it writable briefly and then read-only again.

   ```sh
   DASHBOARD=duck.example.com SLUG=duck
   sudo mount -o remount,rw / &&
   sudo tee /etc/systemd/system/duck-audio.service >/dev/null <<EOF &&
   [Unit]
   Description=Quack the MicroDuck voice bridge
   Wants=network-online.target
   After=network-online.target sound.target
   RequiresMountsFor=/var/lib/robot

   [Service]
   User=microduck
   Group=microduck
   SupplementaryGroups=audio
   WorkingDirectory=/var/lib/robot/duck-audio
   Environment=PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 HOME=/tmp
   ExecStart=/var/lib/robot/duck-audio/python/bin/python3 -I /var/lib/robot/duck-audio/duck_audio.py wss://$DASHBOARD/ws/duck-audio/$SLUG --key-file /var/lib/robot/duck-audio/key --input plughw:CARD=facemic,DEV=0 --output default
   Restart=always
   RestartSec=10
   NoNewPrivileges=yes
   ProtectSystem=strict
   ProtectHome=yes
   PrivateTmp=yes

   [Install]
   WantedBy=multi-user.target
   EOF
   sudo systemctl daemon-reload && sudo systemctl enable duck-audio
   sudo mount -o remount,ro /
   sudo systemctl restart duck-audio && journalctl -u duck-audio -n 20 --no-pager
   ```

**Agents → Voice** then shows the duck as **Connected**. Choose **Talk through** to speak with the agent through the duck. Live interaction and **Use duck camera and microphone** in **Agents → Thinker** now listen through the duck as well.

The bridge keeps the microphone closed until a call or the Thinker asks for sound. An OS update replaces the system partition and removes the service, but the files in `/var/lib/robot/duck-audio` stay. Repeat step 5 after an update. To pair again, press **Unpair** and **Pair**, repeat step 4, then run `sudo systemctl restart duck-audio`. To remove the bridge, run `sudo systemctl disable --now duck-audio`, delete the service file the same way it was written, and remove `/var/lib/robot/duck-audio`.
