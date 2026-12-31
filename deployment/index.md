# Give your duck a home

One small Linux machine looks after every duck at home, and you reach it from anywhere.

It runs the dashboard for your MicroDuck day and night, with sign-in, real ducks, voice and phones. Nothing opens on your router.

## What you need

- A Linux machine on the same network as your ducks, with Docker Engine, a Compose v2 plugin with `up --wait`, Make and Python 3.9 or later. No GPU, unless you want to [find things by name](https://cagataycali.github.io/quack-the-microduck/deployment/#choose-what-it-recognises).
- A domain whose DNS zone is active on Cloudflare. You always sign in through its tunnel, at home too.
- For a real duck: its address and the setup code from its card. You can start with simulated ducks and add it later.

Replace `example.com` on this page with your own domain.

## The short way

1. **Get Quack.** On the Linux machine, in a folder of your choice:

    ```sh
    git clone https://github.com/cagataycali/quack-the-microduck.git
    cd quack-the-microduck
    ```

2. **Give your duck an address.** Put your own domain where it says `example.com`:

    ```sh
    python3 scripts/duck.py init duck --domain example.com
    ```

    It answers with the duck's name, its address and what is still missing:

    ```text
    duck  https://duck.example.com  127.0.0.1:8098  sim  tunnel pending
    ```

3. **Start the dashboard.** It builds everything first, so the first start takes the longest.

    ```sh
    make up
    ```

    The same line comes back when it runs. Nobody outside can reach it yet.

4. **Lay the way in.** [Create a tunnel at Cloudflare](https://cagataycali.github.io/quack-the-microduck/deployment/#use-a-preconfigured-tunnel), copy its token and paste it when this asks. Nothing shows while you paste.

    ```sh
    make tunnel
    ```

    The end of the line has changed:

    ```text
    duck  https://duck.example.com  127.0.0.1:8098  sim  tunnel configured
    ```

5. **Open the door.** This starts the tunnel and checks your address from outside.

    ```sh
    make deploy
    ```

    When everything is right, it says so:

    ```text
    https://duck.example.com Public HTTPS and anonymous access checks passed
    ```

6. **Come in.** This prints your first sign-in, so run it in a private terminal.

    ```sh
    make token
    ```

    Open `https://duck.example.com`, enter it and [save a passkey](https://cagataycali.github.io/quack-the-microduck/deployment/#sign-in). A simulated duck is already there.

**To bring your own duck home**, choose **[Add a duck](https://cagataycali.github.io/quack-the-microduck/flock/#add-your-ducks)**. Read [Connect a real duck](https://cagataycali.github.io/quack-the-microduck/deployment/#connect-a-real-duck) before it takes its first step. The rest of this page explains each part.

## Prepare the host

`python3 scripts/duck.py init` writes a profile to `instances/<id>/.env`. It never overwrites one that exists. All Make commands default to `ID=duck`, and `make list` checks every profile.

The profile is a private file with a random recovery token. Keep the entire `instances/` directory outside Git and container build contexts. Only trusted operators should have access to Docker or the deployment account: Docker administrators can inspect container environments.

To change a value, edit its literal `KEY=value` line without surrounding quotes or shell expansion, and use `chmod 600` after editing. A second dashboard, with another name, port and color, starts with

```sh
python3 scripts/duck.py init wren --name Wren --domain example.com --port 8102 --color sky
```

**What each field of the profile means**

| Profile field | Meaning |
| --- | --- |
| `DUCK_ID` | Stable lowercase slug used for the folder, Compose project and SQLite storage. |
| `DUCK_NAME` | Display name. Change this label and redeploy without changing the robot ID or URL. |
| `DUCK_ORIGIN` | Exact public origin with HTTPS and no trailing slash. The hostname also scopes passkeys. |
| `DUCK_PORT` | Unique loopback port on the Linux host. |
| `DUCK_COLOR` | Initial shell color. Choose cream, sky, lavender or graphite. Settings can override it later. |
| `DUCK_OWNER_TOKEN` | Recovery credential and optional service bearer token with full owner authority. |
| `DUCK_MODE` | `sim` until you attach hardware. In `robot` mode a failed connection stays offline. |
| `DUCK_HOST`, `DUCK_ROBOT_ID`, `DUCK_SETUP_CODE` | LAN target, original factory identity and secret. Use the attachment command below. |
| `DUCK_ALLOW_MOTION` | Host permission for a human to enable control. Starts at `0` on every attachment. |
| `DUCK_VISION` | What names the things in the camera view: `yolox`, or `locate-anything` with an NVIDIA GPU. See [Choose what it recognises](https://cagataycali.github.io/quack-the-microduck/deployment/#choose-what-it-recognises). |
| `TZ` | Your time zone, such as `Europe/Berlin`. The agents know what time it is, and the Thinker keeps quiet at night. Left empty, the duck lives in UTC. |

**What runs, and what must stay closed**

The dashboard runs in Docker with host networking and binds only to IPv4 loopback. Cloudflare Tunnel carries HTTPS and WebSockets to that listener. The app image supplies Python 3.12, the Linux media packages and a compiled frontend. Build from the same checkout for every instance.

Never expose the robot gateway, WebRTC signalling service, a dashboard started with `make start`, or raw robot services to the internet. A public cloud VM needs a verified private route to the robot and working ICE connectivity. Use one Linux host with LAN access to the ducks, or repeat the steps on separate hosts.

`make list` verifies all local profiles without printing credentials. It rejects duplicate origins, host addresses, ports, owner tokens, device IDs, setup secrets and run tokens. These checks apply within this checkout. Keep separate hosts mapped to distinct physical devices.

## Cloudflare

Use one of these two ways for each profile. Enable WebSockets, use HTTPS, and avoid caching or transforming `/api/*` and `/ws*`.

### Use a preconfigured tunnel

1. In the [Cloudflare dashboard](https://developers.cloudflare.com/tunnel/get-started/), create a remotely managed tunnel for this dashboard.
2. Set its published hostname to `duck.example.com`, service type to HTTP, and origin to `127.0.0.1:8098`. Preserve the incoming Host header or explicitly set it to the public hostname. Do the same for each new name and port.
3. Copy the long connector token from the installation instructions, without the rest of the command, and paste it when the first command asks:

```sh
make tunnel ID=duck
make deploy ID=duck
```

The command does not echo the token. It passes [TUNNEL_TOKEN](https://developers.cloudflare.com/tunnel/reference/run-parameters/) only to the tunnel container.

### Automatically create a dedicated tunnel

Supply `CF_ACCOUNT_ID`, `CF_ZONE_ID` and `CF_API_TOKEN` in the host shell, preferably through a secret manager. Limit the token to the target account and zone with Cloudflare Tunnel Write and DNS record read and write access. The management token stays outside both containers.

```sh
make provision ID=duck
make deploy ID=duck
unset CF_API_TOKEN
```

**What provisioning does, and how to resume it**

Provisioning creates `quack-the-microduck-duck`, routes only `duck.example.com` to `http://127.0.0.1:8098`, adds a final 404 rule and creates a proxied CNAME. It refuses to replace existing DNS records. The instance stores a tunnel ID and route in `cloudflare.json`, and the private run token in `tunnel.token`. See [Cloudflare's remote tunnel API guide](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/get-started/create-remote-tunnel-api/) and [run-token endpoint](https://developers.cloudflare.com/api/resources/zero_trust/subresources/tunnels/subresources/cloudflared/subresources/token/methods/get/).

If an API call fails partway through, rerun `make provision` or `make deploy` with the management variables still set. The tool tracks the tunnel, ingress and DNS steps independently and can resume once it has saved the tunnel ID. If the initial create request lost its response, check Cloudflare for that name before creating another tunnel.

`make deploy` can also provision a missing tunnel when those variables are present. After setup only the tunnel run token is required.

Verify the public hostname before attaching a real duck: `make verify ID=duck` checks HTTPS, the expected dashboard name and that unauthenticated telemetry and snapshots both return 401. It sends no recovery credential.

## Sign in

1. Run `make token ID=duck` in a private terminal. Store this recovery token in a password manager.
2. Go to the public URL. Enter the owner token, open **Settings → Passkeys**, name the device and choose **Add a passkey**. Lock the dashboard and test signing back in with that passkey.
3. On a phone, [pair the app](https://cagataycali.github.io/quack-the-microduck/phones/). Or use the browser's Add to Home Screen or Install command, which takes this dashboard's name. Enroll a passkey on each hostname.

Sessions expire after twelve hours. An update or a restart signs nobody out: the open page loads the new version by itself, where you were, and says so. Removing a passkey or changing the owner token signs out all browsers for this duck. Never paste these credentials into chat, issues, logs or Git.

**If a token got out**

- **Recovery token:** replace it with a newly generated high-entropy token, redeploy and revoke unrecognized passkeys.
- **Tunnel token:** rotate it in Cloudflare, then replace it with `make tunnel` and redeploy.

## Connect a real duck

Read [Stay safe](https://cagataycali.github.io/quack-the-microduck/quickstart/#stay-safe) first. Then add the duck in the dashboard with [Add a duck](https://cagataycali.github.io/quack-the-microduck/flock/#add-your-ducks), and go through the checks below before it walks.

Use the release and setup instructions that come with the robot. Give it a fixed address: a DHCP reservation, or a hostname resolvable from the container, avoids relying on multicast DNS in Docker. Close other consoles that hold a media session.

1. **Is it the right duck, and is it well?** Move a marker in front of its camera. Verify the orientation, battery, loop rate, posture, seated status and live joint readings. The first connection takes several seconds. Check the reported daemon/API numbers in Settings against [the tested firmware](https://cagataycali.github.io/quack-the-microduck/research/). On differences, verify the delivered release before you switch motion on.
2. **Is it ready to walk?** Use the manufacturer's local procedure to put the robot in a healthy, enabled and homed walk policy. Provide a clear level area, keep people and pets away, maintain direct sight, and have the physical controls within reach. Keep other control sources idle.
3. **Take the first step.** In **Drive**, press **Switch motion on** and test a small head movement. Start with Gentle speed and a short hold. Verify the robot stops on release, loss of focus and **Stop**. Acknowledgement is evidence the daemon accepted a command. Observe the actual robot.
4. **Who can move it?** Everybody who can open the dashboard, and the newest press counts. Try it with a second browser. Test **Stop**, then switch **Motion** off and check that nothing moves the duck. Agent gestures and moves start on. Turn them off in **Settings → What agents may do** to commission without agents.

> [!WARNING]
> **Stop is a drive command.** It requests zero velocity and ends games and combos. It does not keep the duck still: anybody can go on afterwards. Switch **Motion** off for that. It cannot turn the motors off, stop another controller, cancel an active skill or guarantee delivery during network loss. Use the manufacturer's physical procedure whenever necessary. The simulator is kinematic and cannot validate gait stability, contact, braking distance or camera latency.

[Prepare a MicroDuck](https://cagataycali.github.io/quack-the-microduck/microduck-setup/) once on each duck so that it learns moves from everyone, draws its map and gets a voice.

**Configure the first duck on the host instead**

The dashboard's own form is easier. These commands put the first duck into the host's environment.

```sh
python3 scripts/duck.py attach duck --host <duck-ip> --robot-id duck-ab12
make deploy ID=duck
make probe ID=duck
```

Enter the `md1` code or full QR line at the hidden prompt. The ID must match. Attachment starts in monitoring mode. The first authenticated dashboard socket or diagnostic read requests the camera and telemetry session. After the checks above, allow this profile to request physical control:

```sh
python3 scripts/duck.py motion duck on --robot-id duck-ab12
make deploy ID=duck
```

To return to monitoring mode, stop the robot, then run the same with `motion duck off`.

The original robot ID in the printed code persists across display-name changes. Pollen's [setup-code documentation](https://github.com/pollen-robotics/microduck/blob/7cc3999/docs/robot/duckctl.md) and [parser](https://github.com/pollen-robotics/microduck/blob/7cc3999/duckctl/src/setup_code.rs) describe this identity. Use the real address and ID in place of the examples.

**How the dashboard reaches the robot**

It expects a secure LAN gateway on TCP 9443 and direct WebRTC media connectivity between the Linux host and the board. The dashboard host terminates ICE and DTLS.

A duck on another network can come to the dashboard's own address instead, through the tunnel. That needs [a small program on the duck](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#several-wi-fi-networks). The local network is always tried first, and no port opens anywhere for it.

## Bluetooth

Bluetooth helps when a new duck has no address yet, or when its management port (TCP 9444, for setup, pairing, updates, photos, tags and mode changes) is unavailable. Keep both gateway ports on the local network.

```sh
bluetoothctl show          # the host needs a working adapter
# In instances/duck/.env set DUCK_BLUETOOTH=1
make deploy ID=duck
```

To set up a new robot, add it in the dashboard using the setup code or a photo of its QR label. Leave the address blank, join the network under **Care → Wi-Fi**, refresh the network reading and save the advertised address. Verify the camera and robot identity before enabling movement. The duck must be within a few metres, and one duck is asked at a time.

**What this opens**

It starts a small helper container from `compose.bluetooth.yaml`. The helper holds the host's system bus and passes on only its Bluetooth service. The dashboard keeps its own limits, but it can now use every Bluetooth device of this computer. To switch it off again, run `make down`, set the value back to 0 and deploy. The duck uses the same setup code as on the network and proves it with the same handshake.

## Choose what it recognises

Two models can put names on what the camera sees. You get YOLOX unless you choose otherwise.

| | YOLOX, the default | Locate Anything |
| --- | --- | --- |
| Knows | People, pets and 70 other everyday kinds of things | About 65 household things, such as socks, cables and boxes, and whatever you type in **Look for** |
| Needs | Nothing more | An NVIDIA GPU with about 12 GB of free memory, 15 GB of disk |
| Answers | About every second | In one to two seconds |
| Use | Free, Apache 2.0 | Research and evaluation only |

YOLOX is part of the dashboard, so there is nothing to do. For Locate Anything, get its model once, then change over:

```sh
python3 scripts/duck.py vision duck locate-anything
locate/fetch.sh                        # 7.7 GB, checked file by file
make down ID=duck
make deploy ID=duck
```

This saves `DUCK_VISION=locate-anything` in the instance's `.env`. To go back, choose `yolox` and run the last two lines again. A new instance can start with it: `python3 scripts/duck.py init duck --vision locate-anything`.

Locate Anything draws the boxes in the dashboard's camera view, and only while somebody has it open. The map, the agents and the phone apps keep YOLOX. Its boxes also come back in the camera view when Locate Anything does not answer.

**How the two meet**

Locate Anything runs in a container of its own, with the GPU and without a network. It answers on a socket that only the dashboard shares, and keeps no picture. [Its README](https://github.com/cagataycali/quack-the-microduck/tree/main/locate) says how it decides, how good it is and what it answers, in case you want to put another model there. The names it is asked for are `THINGS` in `app/finder.py`. NVIDIA allows its model for research and evaluation only, so you download it yourself and it is not part of Quack.

## Give it words

Without a model, Talk understands short commands. For conversation, [choose a model](https://cagataycali.github.io/quack-the-microduck/agents/#choose-a-model) in **Settings**: the next message uses it. Voice, Telegram and the Thinker are set up under **Agents**. Voice reuses the OpenAI or Gemini key from Settings.

- Keys are stored in this instance's SQLite database, so protect its backups.
- One bot serves all ducks of a dashboard. Give separate dashboards their own bots, because two programs cannot listen to one. To leave, choose **Remove bot** and revoke the token with BotFather.
- The model receives the current question, recent complete conversation pairs, status, tool results and personality preference. It receives a fresh frame only on a turn where the camera attachment is selected. Frames stay out of the local database. Chat and activity text persist in it. Never put secrets in the style preference or chat.

**Amazon Bedrock from the host**

To make Bedrock the default from the host, set `STRANDS_MODEL_ID` to a Bedrock model or inference profile available to your account, set `AWS_REGION`, and supply an authorized credential source in that instance's private file. The example includes `AWS_BEARER_TOKEN_BEDROCK` and the optional key fields `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` and `AWS_SESSION_TOKEN`. Use only one credential method. Follow [Strands Bedrock configuration](https://strandsagents.com/docs/user-guide/sdk/model-providers/amazon-bedrock/) and [Bedrock API key guidance](https://docs.aws.amazon.com/bedrock/latest/userguide/api-keys.html). The model needs tool support. To attach a frame it also needs image input. Redeploy after changing host settings. Bedrock usage may incur charges.

## Camera forwarding

Leave `DUCK_FRAME_RECEIVER` empty to disable starting outbound streams. Set it only for a trusted `wss://` receiver that can handle the robot’s account token. The owner starts and stops forwarding in **Care → Diagnostics**. Forwarding can continue after closing the page. **Record clip** saves up to a minute of silent video in the browser.

## Names, updates and recovery

- **Update:** review changes, let the duck come to rest, back up, update the checkout and run `make deploy ID=<slug>`. An update signs the owner out. Friends stay. This does not touch the robots. Their own software has its page under [Care](https://cagataycali.github.io/quack-the-microduck/robot/#care).
- **Back up** `instances/<id>/` and the corresponding Compose volume `microduck-<id>_memory` securely. Stop the instance first so SQLite is quiescent. Keep the database, WAL and SHM files together. Restore with the same slug and file ownership. The container runs as UID/GID 10001.
- **Look inside:** `make logs ID=duck` prints the most recent container logs. `make probe` runs local authenticated diagnostics. `make verify` checks the public route. `make down` stops just that project, with all its ducks, and preserves DNS and its named volume. A stopped tunnel can still have a published DNS record.
- **Rename:** to change the first robot's label while keeping `duck.example.com`, edit only `DUCK_NAME` and redeploy. To give it a new hostname before attachment, create a fresh named profile, verify it, and stop the temporary one. Enroll fresh passkeys on the new hostname. Preserve the old profile until the migration is complete.
- **Something is wrong:** a 403 usually means a different Host or Origin reached the server. A tunnel error calls for checking the origin port, loopback health and connector token. If the dashboard works but the robot stays offline, check the reserved address, gateway, setup identity, network isolation, active consoles and installed firmware. [Troubleshooting](https://cagataycali.github.io/quack-the-microduck/troubleshooting/) has more.
