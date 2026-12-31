# Prepare a MicroDuck

Do this once on each real duck, and it learns moves from everyone, draws its map and gets a voice.

That is four things: [moves](https://cagataycali.github.io/quack-the-microduck/moves/) from anyone on Hugging Face, the [map](https://cagataycali.github.io/quack-the-microduck/roam/) it roams by, [its own voice](https://cagataycali.github.io/quack-the-microduck/duck-audio/), and [several Wi-Fi networks](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#several-wi-fi-networks) to choose from. Each part is optional. A duck walks, talks in chat and learns Pollen's moves without any of it.

## Log in to the duck

1. Hold the face button for five seconds. The network light blinks blue while SSH is open over Wi-Fi, for 30 minutes.
2. Log in from a computer on the same network.

    ```sh
    ssh microduck@<duck-ip>
    ```

**Where the files stay**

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
# Draw the floor map shown under Roam
duck_set map enabled true && sudo systemctl restart mapd
# Show what this robot changes from the defaults
robotctl configure --list
```

**Undo, and other settings**

Without `allow_community`, learning a move from another account fails with “… is a community policy, and this robot only fetches policies from pollen-robotics”. Turning it off again stops new downloads but leaves learned moves installed.

Other robot settings are read when the robot service starts. Sit the duck down, change them, then run `sudo systemctl restart robotd`.

## Speech to speech on the duck

A small [bridge](https://github.com/cagataycali/quack-the-microduck/blob/main/app/duck_audio.py) on the duck carries its face microphone and speaker to the dashboard. The duck opens the connection, so it needs no inbound port. [Its voice](https://cagataycali.github.io/quack-the-microduck/duck-audio/) has the calls themselves, and how the duck speaks by itself.

1. In the dashboard, choose a provider under **Agents → Voice**, then open the duck there and press **Pair**. Copy the pairing key, which is shown once. The command shown there ends in `/ws/duck-audio/<slug>`. You need that `<slug>`.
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

6. Let the voice and the robot's own sounds overlap. On the duck only one program at a time can use the speaker. This file mixes them instead. Without it the bridge waits until the robot's sound has ended.

    ```sh
    sudo mount -o remount,rw / &&
    sudo tee /etc/asound.conf >/dev/null <<'EOF'
    # Written for the audio bridge (duck-the-mini). Mixes everything that plays on this duck, so its own sounds
    # and its voice can overlap. Without this file only one program at a time can use the speaker.
    # The names are those of /etc/alsa/conf.d/60-microduck-beta.conf. Delete this file to undo it.
    pcm.duck_mix {
      type dmix
      ipc_key 726821
      ipc_perm 0666
      slave {
        pcm "hw:rockchiprk809"
        format S16_LE
        rate 48000
        channels 2
        period_size 960
        buffer_size 3840
      }
    }

    pcm.!default {
      type asym
      playback.pcm "plug:duck_mix"
      capture.pcm "plughw:facemic"
    }
    EOF
    sudo mount -o remount,ro /
    ```

   The card names are those of the beta board, in `/etc/alsa/conf.d/60-microduck-beta.conf`. `aplay -l` lists yours. Delete the file to undo it.

**Agents → Voice** then shows the duck as **Connected**. Open it and choose **Talk through** to speak with the agent through the duck. Live interaction and **Use duck camera and microphone** in **Agents → Thinker** now listen through the duck as well.

The bridge keeps the microphone closed until a call or the Thinker asks for sound.

- **After an OS update,** repeat steps 5 and 6. An update replaces the system partition and removes the service, but the files in `/var/lib/robot/duck-audio` stay.
- **To pair again,** press **Unpair** and **Pair**, repeat step 4, then run `sudo systemctl restart duck-audio`.
- **To remove the bridge,** run `sudo systemctl disable --now duck-audio`, delete the service file the same way it was written, and remove `/var/lib/robot/duck-audio`.

## Several Wi-Fi networks

A duck can know several networks, for example your home and the hotspot of your phone. It joins the first one in reach by itself, also after a restart and without a dashboard. A small [program](https://github.com/cagataycali/quack-the-microduck/blob/main/app/duck_wifi.py) on the duck lets you change that list under **Care → Wi-Fi**: add a network before you need it, move it up or down, use another one now, or forget it. When a network further up is in reach again, the program brings the duck back to it within a few minutes.

The same program keeps the way to your dashboard open. At home the two talk over your own network. When the dashboard does not find the duck there, the duck comes to the dashboard's address by itself, over whatever network it is on. You drive it, see through its camera and open Care as always, and its card says that it is **on another Wi-Fi**.

**What is different away from home**

- **A little later.** What you press and what you see travels over the internet. On a slow connection the picture gets coarser and shows fewer frames, so that your commands still get through. When the connection stands still, the duck stops its legs after half a second.
- **Mobile data.** The camera takes 1 to 2 GB an hour on a fast connection and less on a slow one, while somebody has the dashboard open.
- **Private.** Everything goes through your own tunnel. The robot's gateway still asks for the setup code, and controls and care stay encrypted between the duck and your dashboard.

It also reads the motion sensor in the duck's head for **Care → Diagnostics**. On newer boards the robot's gateway cannot. And it tells the dashboard when somebody holds an [NFC tag](https://cagataycali.github.io/quack-the-microduck/agents/#nfc-tags) to the duck: it follows the log of the robot's tag reader, and passes on the lines about tags and nothing else.

The program needs the pairing key and the Python of [its voice](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#speech-to-speech-on-the-duck), steps 1 to 4.

1. From this repository on your computer, copy the program to the duck and log in.

    ```sh
    scp app/duck_wifi.py microduck@<duck-ip>:/tmp/duck_wifi.py
    ssh microduck@<duck-ip>
    ```

2. On the duck, give the program a folder of its own. It runs as root, because only root may change networks, so nobody else may write there. Everything in it, Python and the key included, is therefore a copy.

    ```sh
    A=/var/lib/robot/duck-audio W=/var/lib/robot/duck-wifi
    sudo install -d -m 700 "$W" &&
    sudo cp -r --no-preserve=ownership "$A/python" "$W/" &&
    sudo install -m 600 "$A/key" "$W/key" &&
    sudo install -m 600 /tmp/duck_wifi.py "$W/duck_wifi.py" && echo installed
    ```

3. Start it at boot. Set your dashboard's hostname and the duck's slug first.

    ```sh
    DASHBOARD=duck.example.com SLUG=duck
    sudo mount -o remount,rw / &&
    sudo tee /etc/systemd/system/duck-wifi.service >/dev/null <<EOF &&
    [Unit]
    Description=Quack the MicroDuck Wi-Fi networks
    After=NetworkManager.service
    RequiresMountsFor=/var/lib/robot

    [Service]
    WorkingDirectory=/var/lib/robot/duck-wifi
    Environment=PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 HOME=/tmp
    ExecStart=/var/lib/robot/duck-wifi/python/bin/python3 -I /var/lib/robot/duck-wifi/duck_wifi.py wss://$DASHBOARD/ws/duck-wifi/$SLUG --key-file /var/lib/robot/duck-wifi/key
    Restart=always
    RestartSec=10
    CapabilityBoundingSet=
    NoNewPrivileges=yes
    ProtectSystem=strict
    ReadWritePaths=/var/lib/robot/network
    ProtectHome=yes
    PrivateTmp=yes
    PrivateDevices=yes
    RestrictAddressFamilies=AF_UNIX AF_INET AF_INET6

    [Install]
    WantedBy=multi-user.target
    EOF
    sudo systemctl daemon-reload && sudo systemctl enable duck-wifi
    sudo mount -o remount,ro /
    sudo systemctl restart duck-wifi && journalctl -u duck-wifi -n 20 --no-pager
    ```

Open **Care → Wi-Fi**. The page now shows **Saved networks**.

- **Passwords** stay on the duck, in `/var/lib/robot/network`, where only root can read them. The dashboard passes a new one on and does not store it.
- **After an OS update,** repeat step 3. The networks and their order stay.
- **To update the program,** repeat step 1 and the line with `duck_wifi.py` in step 2, then run `sudo systemctl restart duck-wifi`.
- **After pairing again,** repeat the line with `key` in step 2, then run `sudo systemctl restart duck-wifi`.
- **To remove it,** run `sudo systemctl disable --now duck-wifi`, delete the service file the same way it was written, and remove `/var/lib/robot/duck-wifi`. The duck keeps its networks and their order.
