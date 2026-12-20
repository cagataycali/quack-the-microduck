# Deployment and commissioning

Replace `example.com` in these instructions with your own domain. Use one Linux host with LAN access to the ducks, or repeat the steps on separate hosts. A public cloud VM needs a verified private route to the robot and working ICE connectivity. The dashboard runs in Docker with host networking and binds only to IPv4 loopback. Cloudflare Tunnel carries HTTPS and WebSockets to that listener. Never expose the robot gateway, WebRTC signalling service, simulator preview, or raw robot services to the internet.

## Prepare the host

Use Python 3.9+, Make, Docker Engine and a Compose v2 plugin with `up --wait`. Build from the same checkout for every instance. The app image supplies Python 3.12, the Linux media packages and a compiled frontend.

```sh
make list
python3 scripts/duck.py init duck --domain example.com
make up
make probe
```

Run these commands from the project root. Skip initialization if the profile already exists. All Make commands default to `ID=duck`. The script refuses to overwrite an existing profile. A custom deployment can start with

```sh
python3 scripts/duck.py init wren --name Wren --domain example.com --port 8102 --color sky
```

Each `instances/<id>/.env` is a private file, generated with a random recovery token. Edit its literal `KEY=value` lines without surrounding quotes or shell expansion. Use `chmod 600` after editing. Keep the entire `instances/` directory outside Git and container build contexts. Only trusted operators should have access to Docker or the deployment account. Docker administrators can inspect container environments.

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

`make list` verifies all local profiles without printing credentials. It rejects duplicate origins, host addresses, ports, owner tokens, device IDs, setup secrets and run tokens. These checks apply within this checkout. Keep separate hosts mapped to distinct physical devices.

## Cloudflare

Use one of the following two paths for each profile. The hostname's DNS zone must already be active on Cloudflare. Enable WebSockets, use HTTPS, and avoid caching or transforming `/api/*` and `/ws*`. A dedicated tunnel is separate from the tunnels for Scout, Neon and Tiny.

### Automatically create a dedicated tunnel

Supply `CF_ACCOUNT_ID`, `CF_ZONE_ID` and `CF_API_TOKEN` in the host shell, preferably through a secret manager. Limit the token to the target account and zone with Cloudflare Tunnel Write and DNS record read and write access. The management token stays outside both containers. See [Cloudflare's remote tunnel API guide](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/get-started/create-remote-tunnel-api/) and [run-token endpoint](https://developers.cloudflare.com/api/resources/zero_trust/subresources/tunnels/subresources/cloudflared/subresources/token/methods/get/).

```sh
make provision ID=duck
make deploy ID=duck
unset CF_API_TOKEN
```

Provisioning creates `duck-the-mini-duck`, routes only `duck.example.com` to `http://127.0.0.1:8098`, adds a final 404 rule and creates a proxied CNAME. It refuses to replace existing DNS records. The instance stores a tunnel ID and route in `cloudflare.json`, and the private run token in `tunnel.token`. If an API call fails partway through, rerun `make provision` or `make deploy` with the management variables still set. The tool tracks the tunnel, ingress and DNS steps independently and can resume once it has saved the tunnel ID. If the initial create request lost its response, check Cloudflare for that name before creating another tunnel.

`make deploy` can also provision a missing tunnel when those variables are present. After setup only the tunnel run token is required. Verify the public hostname before attaching hardware.

### Use a preconfigured tunnel

In the [Cloudflare dashboard](https://developers.cloudflare.com/tunnel/get-started/), create a remotely managed tunnel for this robot. Set its published hostname to `duck.example.com`, service type to HTTP, and origin to `127.0.0.1:8098`. Preserve the incoming Host header or explicitly set it to the public hostname. Do the same for each new name and port. Use the long connector token from the installation instructions, without the rest of the command.

```sh
make tunnel ID=duck
make deploy ID=duck
```

The command prompts without echoing the token. It passes [TUNNEL_TOKEN](https://developers.cloudflare.com/tunnel/reference/run-parameters/) only to the tunnel container.

## Sign in

1. Run `make verify ID=duck` to check HTTPS, the expected dashboard name and that unauthenticated telemetry and snapshots both return 401. No recovery credential is sent by this probe.
2. Run `make token ID=duck` in a private terminal. Store this recovery token in a password manager.
3. Go to the public URL. Enter the owner token, open **Settings**, name a device and choose **Add passkey**. Lock the dashboard and test signing back in with that passkey.
4. On mobile, use the browser's Add to Home Screen or Install command. The manifest uses this robot's display name. Repeat enrollment on each hostname.

Sessions expire after twelve hours or a process restart. Removing a passkey signs out all browsers for this duck. If a recovery token is exposed, replace it with a newly generated high-entropy token, redeploy and revoke unrecognized passkeys. Rotate a compromised tunnel token in Cloudflare, then replace it with `make tunnel` and redeploy. Never paste these credentials into chat, issues, logs or Git.

## Connect a physical duck

Add ducks in the dashboard with [Add a duck](flock.md#add-your-ducks). The commands below configure the first one in the host's environment instead. The safety steps apply to both.

Use the release and setup instructions that come with the device. This adapter expects a secure LAN gateway on TCP 9443 and direct WebRTC media connectivity between the Linux host and the board. The dashboard host terminates ICE and DTLS. The tunnel only reaches the dashboard. Reserve a LAN address or use a hostname resolvable from the container. A DHCP reservation avoids relying on multicast DNS in Docker. Close other consoles that hold a media session.

The original robot ID in the printed code persists across display-name changes. Pollen's [setup-code documentation](https://github.com/pollen-robotics/microduck/blob/7cc3999/docs/robot/duckctl.md) and [parser](https://github.com/pollen-robotics/microduck/blob/7cc3999/duckctl/src/setup_code.rs) describe this identity. Use the real address and ID in place of the examples.

```sh
python3 scripts/duck.py attach duck --host 192.168.1.42 --robot-id duck-ab12
make deploy ID=duck
make probe ID=duck
```

Enter the `md1` code or full QR line at the hidden prompt. The ID must match. Attachment starts in monitoring mode. The first authenticated dashboard socket or diagnostic read requests the camera and telemetry session. Expect several seconds for initial negotiation.

1. Confirm the correct physical robot by moving a marker in front of its camera. Verify the orientation, battery, loop rate, posture, seated status and live joint readings. Check the reported daemon/API numbers in Settings against [the reviewed protocol](research.md). On differences, verify the delivered release before enabling controls.
2. Use the manufacturer's local procedure to put the robot in a healthy, enabled and homed walk policy. Provide a clear level area, keep people and pets away, maintain direct sight, and have the physical controls within reach. Keep other control sources idle.
3. Allow this profile to request physical control only after these checks.

```sh
python3 scripts/duck.py motion duck on --robot-id duck-ab12
make deploy ID=duck
```

4. Sign in, press **Enable controls**, check the name in the dialog, confirm the warning, and test a small head movement. Start with Gentle speed and a short hold. Verify the robot stops on release, loss of focus and **Stop**. Acknowledgement is evidence the daemon accepted a command. Observe the actual robot.
5. Check that a second browser is a viewer while the first owns control. Test **Release** and **Stop**. Controls stay on until one of them, a closed tab, a lost link or a fall. Agent gestures and moves start on. Turn them off under Settings to commission without agents.

**Stop is a drive command.** It requests zero velocity and ends games and combos. It pauses this dashboard unless the owner kept controls on. It cannot cut torque, stop another controller, cancel an active skill or guarantee delivery during network loss. Use the manufacturer's physical procedure whenever necessary. The simulator is kinematic and cannot validate gait stability, contact, braking distance or camera latency.

To return to monitoring mode, stop the robot, release control, then run

```sh
python3 scripts/duck.py motion duck off --robot-id duck-ab12
make deploy ID=duck
```

To use moves that other people published, allow them on the robot once with `duck_set policy allow_community true` from [Robot settings](microduck-setup.md#robot-settings), or set `policy.allow_community` in `sudo robotctl configure`. Pollen's own moves need nothing. The same command holds the switches for [the theremin, recognition and following](robot.md#what-a-dashboard-cannot-do).

## Camera forwarding

Leave `DUCK_FRAME_RECEIVER` empty to disable starting outbound streams. Set it only for a trusted `wss://` receiver that can handle the robot’s account token. The owner starts and stops forwarding in **Care → Diagnostics**. Forwarding can continue after closing the page. **Record clip** saves up to a minute of silent video in the browser.

## Bluetooth

Care uses authenticated TCP 9444 for setup, pairing, updates, photos, tags and mode changes. Keep both gateway ports on the local network. Bluetooth can connect if the management port is unavailable or the duck has no address yet.

To set up a new robot, enable Bluetooth on the host. Add the duck in the dashboard using the setup code or a photo of its QR label. Leave the address blank, join the network under **Care → Wi-Fi**, refresh the network reading and save the advertised address. Verify the camera and robot identity before enabling movement.

```sh
bluetoothctl show          # the host needs a working adapter
# In instances/duck/.env set DUCK_BLUETOOTH=1
make deploy ID=duck
```

This starts a small helper container from `compose.bluetooth.yaml`. The helper holds the host's system bus and passes on only its Bluetooth service. The dashboard keeps its own limits, but it can now use every Bluetooth device of this computer. To switch it off again, run `make down`, set the value back to 0 and deploy.

The duck uses the same setup code as on the network and proves it with the same handshake. It must be within a few metres, and one duck is asked at a time.

## Open-ended Strands chat

The default local model accepts a small set of commands through the actual Strands tool loop. For conversation, open **Settings** and choose Anthropic, OpenAI, Google Gemini, Amazon Bedrock, Ollama or an OpenAI-compatible server. Add a key, press **Load models**, choose one and save. The next message uses it, and each provider's settings are remembered. Keys are stored in this instance's SQLite database, so protect its backups.

Voice, Telegram and the thinker are set up under **Agents**. Voice reuses the OpenAI or Gemini key from Settings. One bot serves all ducks of a dashboard. Give separate dashboards their own bots, because two programs cannot listen to one. To leave, choose **Remove bot** and revoke the token with BotFather.

To make Bedrock the default from the host instead, set `STRANDS_MODEL_ID` to a Bedrock model or inference profile available to your account, set `AWS_REGION`, and supply an authorized credential source in that instance's private file. The example includes `AWS_BEARER_TOKEN_BEDROCK` and optional AWS key fields. Use only one credential method. Follow [Strands Bedrock configuration](https://strandsagents.com/docs/user-guide/sdk/model-providers/amazon-bedrock/) and [Bedrock API key guidance](https://docs.aws.amazon.com/bedrock/latest/userguide/api-keys.html). The model needs tool support. To attach a frame it also needs image input. Redeploy after changing host settings.

The configured model receives the current question, recent complete conversation pairs, status, tool results and personality preference. It receives a fresh frame only on a turn where the camera attachment is selected. Bedrock usage may incur charges. Frames stay out of the local database. Chat and activity text persist in it. Never put secrets in the style preference or chat.

## Names, updates and recovery

- To change the first robot's label while keeping `duck.example.com`, edit only `DUCK_NAME` and redeploy. To give it a new hostname before attachment, create a fresh named profile, verify it, and stop the temporary one. Enroll fresh passkeys on the new hostname. Preserve the old profile until the migration is complete.
- `make logs ID=duck` prints the most recent container logs. `make probe` runs local authenticated diagnostics. `make verify` checks the public route. `make down` stops just that project, with all its ducks, and preserves DNS and its named volume. A stopped tunnel can still have a published DNS record.
- Back up `instances/<id>/` and the corresponding Compose volume `microduck-<id>_memory` securely. Stop the instance first so SQLite is quiescent. Keep the database, WAL and SHM files together. Restore with the same slug and file ownership. The container runs as UID/GID 10001.
- For updates, review changes, release control, back up, update the checkout and run `make deploy ID=<slug>`. An update signs the owner out. Friends stay. This does not touch the robots. Their own software has its page under [Care](robot.md#care).
- A 403 usually means a different Host or Origin reached the server. A tunnel error calls for checking the origin port, loopback health and connector token. If the dashboard works but the robot stays offline, check the reserved address, gateway, setup identity, network isolation, active consoles and installed firmware.
