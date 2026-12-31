# How it works

For people who change Quack: how the server, the flock, the safety checks, the agents and the tests fit together.

```text
Owner and friends on one HTTPS hostname
     │   protected HTTP, control socket and video sockets
Cloudflare Tunnel on the Linux host
     │   HTTP over 127.0.0.1
FastAPI process ────── SQLite history, ducks, moves, invitations and passkeys
     │                Strands agents for chat, voice, Telegram and thinking
     │                     │ bounded tools with a duck's name
     └─ fleet ◀────────────┘
          ├─ controller ── simulated duck
          ├─ controller ── one LAN connection to a MicroDuck
          │                   ├─ authenticated signalling via TCP 9443
          │                   ├─ WebRTC H.264 and ordered control data channel
          │                   ├─ authenticated management via TCP 9444
          │                   ├─ the same over the internet, for a duck on another network
          │                   └─ optional Bluetooth fallback
          └─ …one per duck you add

Hugging Face ── library ── rehearsal in a separate process ── moves
```

Run a single process and one Uvicorn worker. All browser tabs observe the same connections. The supervisors, control owners, command generations, sign-in challenges and current frames are in process memory. Two processes aimed at one duck would make independent ownership decisions.

`app/fleet.py` holds one controller, recorder and device per duck. They share nothing that could let one duck hold up another: a command for several ducks runs in parallel, and each gives its own answer. Adding, changing and removing ducks happens while the others keep running. Every duck's watchdog runs on the same event loop, so planning a route, drawing the map for an agent and cutting out pictures of what a camera recognised run in threads. Stop ends a trip without waiting for its plan.

## Access and storage

- `app/config.py` validates process settings. `deploy/profiles.py` separates host files, checks the other deployments in this checkout and generates owner tokens. Compose uses one named memory volume per project. The first duck can be configured there. Others are added in the dashboard by the owner, and their setup codes are stored in the same database.
- `app/auth.py` checks the exact Host and Origin. A recovery token or user-verified WebAuthn assertion issues a twelve-hour HttpOnly SameSite=Strict session. The database keeps only a hash of it, keyed with the owner token, so an update signs nobody out and a new owner token signs out everybody. HTTPS sessions use a Secure host-only cookie. Passkey enrollment requires an existing session. Registration challenges are bound to that session. Login challenges expire in 90 seconds and are single use.
- Static app assets, the manifest, the sign-in shell, the minimal health endpoint, sign-in status and sign-in operations are public. Telemetry, commands, video, agent turns, preferences, passkey management and logs require owner access. The browser never needs tunnel or setup credentials. A model API key can be entered in Settings. Responses only say whether one is saved.
- `app/guests.py` handles invitations. A link carries a random code after `#`, so it never reaches a server log. It opens once. Only hashes of the code and of the guest's session are stored. Guests are closed out by default: the owner check ignores them, and a short list names the only routes and folders that all of them reach. `FEATURES` adds those of each part that the owner switched on for them, for the ducks of their invitation. All of them together are the whole dashboard, except what lets somebody in. A test lists every route and fails for a new one that is in neither group. Every duck a guest asks for is looked up among the ones they were given.
- A friend talks to the owner's agent, in the owner's conversation. `scope` in `app/agent.py` gives that turn or call only the ducks of the invitation, `NEEDS` says which tools go with which switch, and messages from Telegram are there only with `log`. A command needs the controls in the friend's own page.
- `make start` runs the same dashboard with a loopback origin and nothing to set up (`at_home` in `app/__main__.py`). It makes its own owner token and keeps it with its database in `.data/local`. The link it prints carries a random code after `#`, so the code reaches no server log. `POST /api/auth/start` turns it into a session until the program ends. Only a loopback origin has such a link.
- `app/store.py` uses SQLite WAL. It stores passkey public material, settings, model API keys, setup codes and the Telegram bot token in plain text, notes, actions, warnings, tool outcomes and the text of every conversation. The server keeps shared chat history and prunes operational events after about 5,000 entries. The browser loads 40 chat rows at a time and 80 activity rows. Chat image previews are transient. Manual recordings are compressed files with joint angles, status, odometry, body IMU and the map pose, up to ten minutes each, and each also keeps a run open while it records. The separate [runs](https://cagataycali.github.io/quack-the-microduck/dataset/) persist command and sensor timelines, camera frames and the text of motion turns in `runs.db`, and each real duck's full-rate video and microphone in `footage/`. Exports and syncs share the camera, sound and text unless the owner turns them off.

## Control

`app/control.py` checks both human and agent commands. It requires fresh state, current health, posture, the robot's own policy for walking or for roller skates, homing, enabled servos and a clear safety report before anything moves. Conflicting onboard behaviors block new control. Switching motion on never powers the servos or moves a robot that lies on the floor. **Get up** does both (`Controller.get_up`): it powers the joints and hands the robot to its own standing policy. The owner can always press it, and a friend who may drive or an agent that may move can do it while motion is on. The [Care page](https://cagataycali.github.io/quack-the-microduck/architecture/#care) also switches the servos on and off.

**The controls belong to the dashboard, not to a person.** Everybody who may drive can do so at any time, and the newest press counts.

| Condition | Dashboard behavior |
| --- | --- |
| Somebody presses something while a duck is busy | It ends the walk, combo, trip or game that runs, whoever began it, and starts as soon as the duck stands. A move that a real duck plays goes on to its end first, and the page says “Next: …”. |
| An agent wants a duck that is busy | With `when: "next"` it waits in line, with `"now"` it ends what runs. The Thinker never ends what a person began. |
| Two people hold a direction | The one who pressed last drives. The other hold ends and does not come back by itself. |
| The owner closes the last dashboard | Friends with supervised access can only look. |
| A combo runs | Head, sounds, light and volume go beside it. Anything else ends it before the next step, as Stop does. It also ends when the person who started it leaves. |
| A game runs | Driving, sounds, light and volume go with it. Something else ends it, and so does Stop, or when the last person leaves. The dashboard asks until the robot confirms, also after a restart. |
| A game runs that nobody started here | Show it and refuse to move until somebody ends it. |
| **Motion** is off | Nothing moves, for anybody. Saved per duck (`motion:<slug>`). A real duck that is new here starts like this, and so does another robot under the same name. Only the owner switches it on. |
| Stop | Ends everything that runs or waits, under a new command generation. Motion stays on, so the next press works at once. |
| Hold a direction with the drive pad visible | Send a bounded twist at 10 Hz. The diagonal linear speed cannot exceed the selected speed (Gentle 0.2, Normal 0.3, Fast 0.4 m/s, a half, three quarters and all of the top speed). Backward and sideways stop at 0.3 m/s and turns run at 1 rad/s, the robot's own pad limits. Agent combos walk at 0.4 m/s, and a combo turn eases off near its angle. On a real duck the walking policy often keeps standing when asked to walk backward, slowly or to turn on the spot. When a moving command leaves its legs still, the dashboard adds 0.2 m/s to the duck's right for 0.6 s, at once for those commands and after a second for any other. Stepping right always started the gait on a measured duck, and stepping left never did. Once stepping, the duck follows the command. Walking also re-centres the head if a look or a camera tap set it, because robotd keeps that head command and shows it again as soon as the duck moves. |
| Focus a field, start composing text, open chat or a dialog, or hide controls | Release any hold. Ignore movement shortcuts during editing and require the sticks to return to center before moving again. |
| Release, cancel, blur, hide the page, change views or close a session | Release the hold and request zero twist. |
| Hold updates cease for 320 ms | The watchdog zeros drive. That hold counts only again after it was let go. |
| The server is late with a walk that it makes itself, in a combo or a trip | Zero drive after the same 320 ms. The command generation stays, because nobody let go of anything. After a pause of the whole server, the walk waits for fresh telemetry. Its next step passes every check again. |
| Delayed packet from before Stop or rearming | Reject its old command generation. A drive packet must echo a state stamp less than 450 ms old. |
| Telemetry older than 850 ms or health older than four seconds | Zero drive at once, refuse commands and show stale readings. Drop ownership if the stall lasts five seconds. |
| Camera-dependent drive loses fresh frames | Zero drive and advance the command generation. Returning frames cannot restore the old hold. |
| Sit, stand or play an expression | Check availability and block overlapping movement. Ask for confirmation if an expression includes a sit. |
| A duck's own move tips it over | Keep control during the move. Any other fall, or picking it up, drops it. |
| Install a policy on a real duck | Block every command until the robot reports that it is homed again. |
| Stop while a physical skill runs | Request zero twist immediately. Keep the skill guard until the expected duration ends. |

The watchdog runs every 40 ms. These are dashboard thresholds. Network delays, CPU scheduling and the robot's own control logic affect observed timing. Stop is available over an independent HTTP request even during a model call. A lost acknowledgement is reported as unconfirmed. See [Pollen's intent code](https://github.com/pollen-robotics/microduck/blob/7cc3999/robotd/src/intents.rs).

### Care

`app/firmware.py` holds one table with every other call of the robot. Each entry names its parameters, how long it may take, whether it moves joints, and whether it uses the management connection. Nothing outside the table can be sent. Calls that cut or restore power need the duck's motion flag and a duck that nobody else controls. Calls that reload policies block every other command until the robot is homed again. A call that takes longer than 20 seconds becomes a job that the browser asks for again. Wi-Fi passwords are never logged or repeated in an error.

`app/lane.py` authenticates a separate TCP 9444 session. It correlates replies, handles progress while awaiting a result and closes idle sessions. The server may switch to Bluetooth before authentication. It never repeats a dispatched write after a disconnect.

`app/bluetooth.py` finds the duck by its advertisement, runs the same Noise handshake with the same setup code over GATT, and hangs up shortly after the last call. The server needs `DUCK_BLUETOOTH=1` for it. In Docker it reaches the host's Bluetooth through a filtering bus proxy in a container of its own.

## Device and media

`app/gateway.py` implements the initiator side of the pinned [duck-auth protocol](https://github.com/pollen-robotics/microduck/tree/7cc3999/duck-auth/src) with the Noise library. The factory ID is part of the handshake. It sends no WebSocket bytes until mutual confirmation succeeds. Signalling is an inner WebSocket framed inside authenticated records. An unexpected session or ambiguous producer is refused.

**A duck on another network** cannot be reached, but it can reach the dashboard. The program on the duck says which address it has, over the connection that also keeps the list of networks. `at_home` in `app/gateway.py` tries that one if it is on a network of the dashboard's computer, so a new address from the router needs no change here, and then the saved one. When neither answers, `reach` asks the program to open one more WebSocket to `/ws/duck-road/{slug}` with a ticket that counts once. `app/duck_wifi.py` joins that to a port of the robot's gateway on the duck itself. The same handshake follows, so the program and the tunnel only see what the setup code has encrypted. Another device that has the duck's old address fails that handshake too, and the duck is asked instead.

Picture and commands are WebRTC packets, on a second such connection. For each address the robot names, `app/roads.py` listens on loopback and passes on what aiortc sends there. The answer to the robot names no address of the dashboard's network. The connection delivers everything in order, so a slow one would fall behind. Each side therefore says every 20 ms what has arrived, and packets of the picture are dropped while an earlier one has been on its way for 0.2 seconds longer than the quickest. Commands and telemetry always go. On the duck, packets go only to an address of its own that is not loopback. Every 30 seconds an idle duck is looked for at home again.

**The motion sensor in the head** comes over such a connection too, also at home. On newer boards the robot's gateway asks a part of the robot for it that cannot read it. The program on the duck asks the right one, `robotd`. That socket takes any command without a key, so the program sends only this one request and passes on the answers, about 14 a second. The dashboard cannot send anything there. It reads all the time while the duck is connected, so every recorded run has the readings. Without the program the dashboard asks the gateway, which works on older boards. That takes a second connection with a picture of its own, so it happens only while somebody looks.

The robot's camera adapts to that network, as it does for a browser: `app/pace.py` reports ten times a second when each packet of the picture arrived (transport-wide congestion control), and the robot's own estimator sets the rate. So little has to stay behind. What does is not asked for again, and an answer may take up to `PATIENCE` seconds, because a phone's network stands still now and then and connecting again takes longer.

`app/hardware.py` answers the board's offer using aiortc, accepts its control data channel and consumes the H.264 track. `app/protocol.py` correlates JSON-RPC responses, treats `accepted: false` as refusal and discards malformed state. The app asks for a 15 Hz subscription and polls health and policy information every 1.5 seconds. A browser socket holds the link open. A machine read requests it for twelve seconds, so the first read can return offline while negotiation proceeds.

The arming dialog lists every duck it is about to enable. The setup secret stays on the server. **Details** in the duck's panel compares measured joint angles with requested targets. Optional joint velocities (rad/s) and motor current magnitudes (mA) are shown only when the device provides a complete finite vector. Missing values are displayed as dashes.

The decoder drains incoming frames while a background thread rotates and compresses the newest candidate. At most one frame waits for encoding. The dashboard serves up to 12 JPEGs per second, bounded to 960 by 720. Each video socket pulls one frame at a time. The browser clears a stalled view and reconnects. A frame older than 1.5 seconds or associated with a stale link is unavailable.

`app/sim.py` interpolates Pollen's original expression tracks, models stance and leg movement, and integrates the requested twist in a bounded practice room. Learned moves replay their recorded physics, trunk included. `app/playroom.py` adds a ball, a laser dot, a distance sensor and the map it makes, so games and senses work without a robot. `frontend/src/model.ts` binds measured joints to the training model's hinges and approximates the lower jaw. The camera uses the head-roll link and tracks the lens. The practice cones are visual markers. Driving has no collision dynamics, simulated images are rendered locally, and its snapshot endpoint returns 503.

The telemetry summary and picture-in-picture window share the existing dashboard state and Stop action. The detached window follows the selected duck or the whole flock. It opens no additional robot connection. Without Document Picture-in-Picture, the same readings stay on the page.

The browser asks for the map, the distance sensor or the gamepad readout only while it shows them. The robot starts each of these streams when it is first needed and sends it until the link to the robot closes. The picture of the map stops a moment after nobody looks at it.

The simulator includes two renders of each of eight voice-bank tags alongside the expression audio. A successful action returns the clip URL only to the tab that requested it. **Mute** applies to local playback. The board generates its own voice from its hardware identity. To rebuild the preview files with Rust 2024 support, run `python3 scripts/bake_sounds.py /path/to/microduck` using the [pinned source](https://cagataycali.github.io/quack-the-microduck/research/).

## Strands

`app/agent.py` creates a Strands agent per turn with the current status and a bounded conversation window. It uses the [Strands tool API](https://strandsagents.com/docs/user-guide/concepts/tools/python-tools/). The offline model parses a small command vocabulary. `app/providers.py` builds the adapter for Anthropic, OpenAI, Google Gemini, Amazon Bedrock, Ollama or an OpenAI-compatible server. A change applies to the next message. The tool set is the same.

`app/generation.py` maps model IDs to request settings. The dashboard requests the largest known output budget for the streaming API. It uses [OpenAI model limits](https://developers.openai.com/api/docs/models/), [Gemini thinking levels](https://ai.google.dev/gemini-api/docs/thinking), Strands model metadata and the [Claude model API](https://platform.claude.com/docs/en/api/models/retrieve). [Bedrock Converse](https://docs.aws.amazon.com/bedrock/latest/APIReference/API_runtime_InferenceConfiguration.html) can set the model maximum itself. [Ollama](https://docs.ollama.com/capabilities/thinking) advertises thinking controls through `/api/show` and receives `num_predict=-1`. Unknown models use server defaults where the API allows it. The dashboard stores reasoning and detail preferences by provider, server URL and model ID. Choosing **Provider default** omits the reasoning override. The provider can count reasoning against the output budget.

`app/conversation.py` pairs the SDK’s completed `toolUse` and `toolResult` blocks by `toolUseId`. The browser receives text deltas, tool starts, results and opaque references to pictures. The [Strands event definitions](https://github.com/strands-agents/harness-sdk/blob/main/strands-py/src/strands/types/_events.py) distinguish model messages from tool result messages. What the model shares of its reasoning comes as a part of the type `reasoning` before the words or the tool it led to, and Talk folds it up. It is saved with the answer. The log that other agents read does not have it. OpenAI is asked for a summary of it (`openai_model` in `app/providers.py`), and an account that gets none is not asked again for an hour. Claude is asked with `display: summarized` and Gemini with `include_thoughts`. Partial input deltas stay out of the UI.

SQLite stores the full message. `chat_parts` preserves the order of interleaved text, tool details and frame references. A plain reply only needs its activity row. Each stream event renews the idle deadline. The dashboard accepts up to 16 MiB per chat or run review request and 64 KiB for other HTTP requests. Deleting an activity row also removes its parts. The prompt builder reads text rows only. Camera bytes for chat and voice live in a 24 MiB process cache. Owner requests can fetch a picture for up to 15 minutes. Restarting the server clears the cache. Markdown renders as Preact elements with HTTP or HTTPS links. HTML stays literal except for line breaks. Incomplete delimiters are repaired only for the streaming preview. Remote pictures in Markdown require a click to open.

Each provider keeps its own model and key. The Anthropic, OpenAI and Gemini addresses are fixed. Changing the base URL of a compatible server drops its saved key. Plain HTTP is limited to local network names and addresses, and link-local addresses are refused.

| Tool | Scope |
| --- | --- |
| `duck_status` | Battery, temperatures, connection, posture, moves and motion restrictions. |
| `duck_stop` | Zero twist, end games and combos, and forget what waits. |
| `duck_get_up` | Stand a fallen duck back up, or start one that has not started. Motion, the switches for gestures and moves and the Thinker's **May gesture** have to be on, and nobody may have pressed Stop since the answer began. |
| `duck_look`, `duck_expression`, `duck_sound`, `duck_light` | One gesture. |
| `duck_play`, `duck_photo` | Start or end a game, or take a photo. |
| `duck_look_at` | Turn the head, or the whole duck, to one or more AprilTags by name or number, until the camera has each in the middle. |
| `duck_volume` | How loud the duck is. |
| `duck_idle` | Whether a real duck glances around while idle, or keeps its head still. |
| `duck_report` | Health, lifetime, software, gamepad, policies or map in the robot's own words. |
| `duck_beak` | Move the beak along points in time, beside whatever else the duck does or together with steps. After a move that went down to the floor it reports when and where the beak was, and whether it holds something. |
| `duck_lidar` | How far away things are in front of the head: the nearest one, and the nearest in each ninth of what the distance sensor sees. `duck_camera` says the same with its newest picture. |
| `duck_read_tag`, `duck_write_tag` | Ask for an NFC tag at the head, and read it or write a text on it. A tag that somebody holds there unasked starts [an answer by itself](https://cagataycali.github.io/quack-the-microduck/agents/#nfc-tags). |
| `duck_perform` | A combo: a list of steps such as `walk forward 1`, `curious`, `go to kitchen`, `explore` or any learned move. |
| `duck_map` | The duck's own map as a picture with a metre grid and as text with coordinates, with where the duck stands and its named places. |
| `duck_go_to` | Walk to x, y on the map, or to a named place, around what the map shows and what the ToF sees on the way. |
| `duck_explore` | Walk to the most promising edge of the map and look all around there, so the map grows. |
| `duck_wander` | Switch the robot's own autonomy (`autod`) on or off. It roams, surveys so its map grows, naps, and chases a dot or its ball, until switched off. |
| `duck_place` | Name the spot where the duck stands, or any x, y, or forget a name. A forgotten map forgets its places. |
| `duck_sightings` | What a real duck's camera recognised, where on its map and when, with pictures on request. Needs agent camera access. |
| `duck_find_moves` | Search published policies. |
| `duck_learn_move` | Rehearse one and teach it. |
| `duck_forget_move` | Remove a learned move. |
| `duck_remember`, `duck_recall`, `duck_forget` | Save, search and delete what the ducks know. See [Memory](https://cagataycali.github.io/quack-the-microduck/architecture/#memory). |
| `duck_camera` | The current frame, or up to five from the last ten seconds, with the AprilTags in it by name and distance and what the detector recognised, in words and drawn on the picture. Off until allowed in Settings. |
| `duck_record_video`, `duck_video_result` | Records as many seconds as asked from one real duck's camera at 4 fps, with sound from its own microphone while its audio bridge is connected and free. GPT-6.3 Astra then watches the clip through `video_read` and answers the agent's question. Recording runs in the background, so the agent can move the duck or talk meanwhile; `duck_video_result` returns the numbered video's answer when it is ready, and `wait` makes the recording call itself wait instead. It uses the saved model when that is Astra, otherwise Astra on a saved OpenAI key. Needs agent camera access. Every agent has it: chat, Telegram, voice calls and the Thinker's checks. |
| `duck_message` | The Thinker only: send the owner a Telegram message, with the current frame when photos are allowed, when something is worth interrupting them for. |
| `voice_say` | The Thinker only, while a voice call or the duck's audio bridge can speak for it: say something out loud at the next pause. |
| `set_chips` | Set the [suggestion chips](https://cagataycali.github.io/quack-the-microduck/architecture/#suggestion-chips) above the chat's text field. Every agent except Telegram's has it. |

Every tool that concerns a duck takes `name`: one name, several, or “all”. Without it the tool uses the ducks selected on the dashboard, or the only one. The model's tool list never contains the names of moves. They come from each duck's current state.

No tools expose raw RPC, shell commands, the file system, URL fetching, power or arming. Tools for different ducks run in parallel. Those for one duck wait for each other, so a model can ask for several things at once. A call is bound to the originating tab and to the control generation of each duck when the turn began, so nothing starts after Stop. Hardware gestures require the duck's motion flag, operator confirmation and the gesture setting. Walking, sitting and moves require a second setting. The tool guard enforces these rules independent of the model prompt. An authenticated service request without a live peer can check status or stop.

### Moves

- `GET /api/moves/gallery` reads the [Pollen catalogue](https://pollen-robotics.com/data/microduck-policies.json) with a ten-minute cache. On a failed refresh the last result is marked stale. The separate preview index and lazy video players let people watch clips before loading a manifest. The client can request the 50 Hz pose sequence from `POST /api/moves/rehearse?frames=true` for a local replay.
- `app/library.py` lists public repositories that mention MicroDuck, reads their manifests and pins every file to a commit. All text from publishers is trimmed, shown as text and marked as written by strangers in the agent's prompt. Downloads are bounded and only follow redirects within Hugging Face.
- `app/rehearse.py` runs one ONNX network in its own process with limits on time and memory and without the server's environment. It follows the robot's observation layout and 50 Hz loop, with Pollen's backlash model and the [BAM](https://github.com/Rhoban/bam) servo friction model. A policy passes when the duck is upright after handing back to the official standing policy. If it lay on the floor before that, the move is marked `tipped`: people and agents are told, and nothing is refused.
- `app/moves.py` teaches ducks. On a real one it calls `policy.fetch` with the pinned commit, `robot.setSkill`, and then waits until `robot.policies` confirms the reload. If someone replaces that file later, the move loses its passed rehearsal.
- `app/steps.py` is the step grammar that the agent, the dashboard and the offline model share.

### Other agents

`app/agents.py` supervises the Telegram listener and an independent Thinker for each duck. A Thinker starts with its controller and stops on removal, replacement or shutdown. A failed one retries after 5 seconds, then waits longer each time up to 5 minutes.

- **Shared memory.** Every message has a channel. A turn carries its own channel's history as messages, on Telegram only the talk with the person it answers. The [activity log](https://cagataycali.github.io/quack-the-microduck/architecture/#activity-log) and the [notes](https://cagataycali.github.io/quack-the-microduck/architecture/#memory) that fit the moment are in the system prompt as untrusted context. The log includes final observations, actions and voice transcripts. Internal prompts and model reasoning are excluded. Dashboard voice has a separate history window. A Thinker reads whose words each entry holds: its own spoken words, a person's or another duck's. Telegram’s `/clear` removes the earlier talk with the person who sent it from future context (`since.telegram:<id>`). OpenAI Realtime receives updated session instructions during a call. Other voice providers get the history at connection and can refresh it through `duck_recall`.
- **NFC tags** (`app/scans.py`). The robot tells nobody about a tag except its own log. The program on the duck passes on the lines of `nfcd` that name a tag, over the connection for its networks, and the dashboard reads them. The duck chirps when a tag is for its agent, and one turn of the chat agent starts as a visitor named “NFC tag”, with `voice_say` when the duck can speak. One turn runs at a time, and of the tags that come meanwhile only the last one counts.
- **Telegram** (`app/telegram.py`) uses long polling, so it needs no public webhook. Only numeric user IDs that redeemed a one-time link are answered, in private chats. `/stop` can name ducks. The update offset is saved before a message is handled, so a restart never repeats a request. Commands and chats run beside the loop that receives messages, so Stop never waits for one. Stop works even for late messages. Others older than two minutes are declined. The owner is whoever connected to an empty list. `telegram.owner` keeps their ID when they are removed, so that no friend moves up. Until they connect again, the Thinker has nobody to write to.
- **Thinker** (`app/thinker.py`) defaults to a four-second interval for new background schedules. Existing active schedules retain their cadence. Slower options are 5, 15, 60 or 240 minutes. Checks can overlap across ducks. Each duck has a separate busy flag, timer and failure state. Its agent gets a view of one controller, so even an “all” tool request stays local to that duck. Gestures and movement, messages and photos each have a switch. It has every agent tool and lives as a character of its own: with people when they are there, up and about when they are not. Each turn begins with what the duck is in the middle of (`Thinker.moment`): what runs and who began it, who drives, the last stop, what it did lately and how that ended, and the plan it left itself in its last turn. An answer that begins with “Nothing new” stays out of the chat, and its rest is that plan.
- **Voice bridge** (`app/voice_bridge.py`) lets a Thinker speak. `voice_say` leaves a line in the `voice_bridge` table of `memory.db`. The duck's own call takes it, or the dashboard's call when the duck has none, and sends it to the speech model as text input once nobody has spoken for a second. An urgent line skips that second and goes first. Neither interrupts anyone. The spoken reply is stored like any other, so the Thinker reads its own words at its next check. A line is handed out once and dropped after a minute. When no call is running, a duck with a connected audio bridge opens one that only speaks (`Devices.speak`). It has no tools, forwards no microphone sound to the speech model, and ends 20 seconds after its last line or as soon as someone starts a real call. If the provider refuses it, the duck stays silent for a minute. Without a call or a bridge the tool is absent and nothing is queued.
- **Voice** (`app/voice.py`) runs a Strands `BidiAgent` for one browser call plus an independent agent per [paired duck](https://cagataycali.github.io/quack-the-microduck/duck-audio/). Each call acts for the person who started it. The duck’s name supplies the default motion target. The bridge receives audio and playback events only. The browser sends 16-bit PCM and plays the reply. It sends silence while the duck is speaking until someone is clearly louder. A session runs until someone ends it or the tab's control socket closes. It has no time limit. Speech models take no pictures from tools, so `duck_camera` asks the chat model to describe the frame, and `duck_map` and `duck_sightings` answer in text. An OpenAI call also gets the current picture of its real duck as it starts, with the tags and things in it by name, and again on a new connection (`Voice.shown`). It goes in as an item of the conversation and asks for no reply. It is sent only with agent camera access and when chat uses the same service, because people allowed pictures to go there. The prompt of a call says what the duck is in the middle of and what its Thinker is up to (`Thinker.situation`).
- **The talking beak** (`app/lips.py`). The sound of a reply comes faster than it is spoken. So each twentieth of a second of it becomes an opening of the beak, kept with the time at which it will be heard. How loud the voice usually is sets the scale. `Controller.talk` decides whether the beak may go along, and nothing else of the duck counts as busy meanwhile.

A game that a Thinker began, such as roaming, goes on between its turns (`Controller.roaming`). It needs no open dashboard. Driving, a move, a combination or a request to another agent ends it, as do Stop, a failed or switched-off Thinker and the switches for agent movement. A game that a person began is never the Thinker's own.

Telegram and scheduled check-ins need no open dashboard. On hardware they can gesture while the duck's motion is on and agent gestures are allowed. A voice gesture is bound to the command generation in which the reply began.

### Suggestion chips

The chips above the chat's text field are set by the agents while they work (`app/suggest.py`). Each has a label and, when they differ, the full words it sends. A tap posts those words to the chat as if the person had typed them, so nothing gets around the rules for real ducks.

- **Shared.** They lie in the `chips` table of `memory.db` per duck, and once for the screen that shows the whole flock. Chat, voice calls, each duck's own voice and the Thinkers read the same ones in their prompt and replace them with `set_chips`. Telegram's agent has no such tool, because nobody there sees the chips and that talk is private.
- **No request of their own.** A model sets them in the same message as its answer, and the turn ends there (`LastWords` in `app/agent.py`). A look, a light, a sound or an expression beside the words ends it too when it worked (`ASIDES`). An OpenAI voice call reports the result without asking for another reply. A Thinker that answers with JSON, such as Astra, has a `chips` field instead of the tool, and `null` leaves the chips as they are. Gemini and Nova voice sessions always go on after a tool.
- **On the screens.** `/ws` sends the owner a `chips` packet on connection, before the first `state`, and after each change: `{"type": "chips", "all": [], "ducks": {"duck": [{"label": "Go home", "say": "Walk back to your charger"}]}}`. A screen with exactly one duck chosen, open or the only one ticked, takes that duck's chips, else those in `all`. With several it takes `all`. With neither, a screen shows its own fixed suggestions. Guests get no packet and cannot chat.
- **Their time.** A chip that somebody took is used up. The others go half an hour after they were set, with their duck, or with `DELETE /api/chips?duck=`.
- **What they say.** One line of plain text, without control and invisible characters. A label over 60 characters is cut with an ellipsis, words over 500 make no chip, and a row has at most eight.

Without a model, `suggest Battery? | Go home = Walk back to your charger` in the chat sets chips by hand, and `suggest` alone takes them away.

### Memory

`app/memory.py` holds what every agent is told about learning, and saves and finds notes for all of them. `app/recall.py` is the search.

- **Saving.** `duck_remember` takes one fact, who or what it is about, and in `replaces` the numbers of notes that it corrects or repeats. The first of those gets the new words and the others go. A fact that is known already is only confirmed. Like the chips, a note comes with the answer and costs no request of its own (`QUIET` in `app/agent.py`). An Astra turn has a `remember` field in its JSON answer.
- **The prompt.** All notes are there while they fit into 5,000 characters. After that the important ones come first, then those that fit what is asked, the places nearby and what the camera saw lately, then the newest. Every note is one line with its number under a heading that says it is no request, so a saved text cannot pose as another part of the prompt.
- **Looking up.** `duck_recall` searches notes, the activity table, places and sightings, or shows a stretch of time. A question comes with its answer. Hits are ordered by how many of the words they have, how rare those are and how new the row is.
- **The index.** `recall.db` beside `memory.db` is a full-text index (SQLite FTS5). It is filled at start with whatever is missing, made anew when it is damaged, and can be deleted at any time. The words are folded first (small letters, no accents, ı as i) and found by the beginnings of their other forms, with Turkish and English endings taken off. Without FTS5 every row is compared instead. A search runs in a thread with connections of its own, so it never holds up the controls.
- **Private talk.** `telegram_talk` holds with whom each row on Telegram was, and `notes.person` who alone gets a note back. Rows of an older version have no person unless only one ever wrote. Nobody finds those, and no agent on Telegram gets them.
- **By itself.** Besides what an agent saves, a trip writes down where something blocked its way (`Store.meet`), beside what the camera recognised.

- **Reflection.** `app/reflection.py` has the chat model read what is new once a conversation has been quiet for 10 minutes, home and each person on Telegram apart. It has only the memory tools. How far each conversation was read is in the settings (`memory.read:`), and stretches from before the switch was on wait in `memory.skipped:` for `POST /api/memory/past`. That cuts them into pieces of 60,000 characters, or 12,000 for a model of unknown size. What failed is read again with the next conversation, not over and over.

The new columns and tables are added at start. An older version can still open the database.

### Activity log

Everything said and done is a row in the `activity` table, with its channel, duck and actor. Chat, voice, Telegram and each Thinker are one mind in different places, so each gets the same log in its prompt (`Store.shared`), with whose words or deeds each line holds. Only the agent on Telegram gets less: of what was written there, just the talk with the person it answers, and of the rest only what people did with a duck's controls. The owner's gets what was said at home too. The log has

- the last 12 things said or noticed on each channel, and by each duck for voice and the Thinker,
- the last six tool results of the agents there,
- the last six different things people did by hand, such as driving, a combo or a stop.

The log is read again for every turn. It also reaches agents already at work: a voice call gets new instructions when it changes, and a chat, Telegram or Thinker turn finds what is new in its next tool result (`News` in `app/agent.py`). The log is information and never a request. The agents at home see the latest lines from Telegram too, and their prompt tells them not to pass private messages on.

### Live interaction

The owner can run several live Thinker sessions in a visible tab. Each duck has its own socket and media pipeline. Simulations and browser voice clone active input tracks. Ending one session releases only its tracks and resumes only its background schedule. `app/live_thinker.py` binds the session to the owner, tab, duck and control generation. It checks permissions and control state throughout capture. The browser must confirm a fresh challenge before each expression. A disconnect cancels pending work. A stop request pauses controls.

With device capture enabled, `app/robot_thinker.py` gets JPEGs from the controller and PCM from the paired bridge. It samples four frames per second, converts speech input to 16 kHz and continues capturing while inference runs. Each clip begins where the last one ended, so no word falls between two turns: it holds 4 to 20 seconds, and a longer one is read with fewer pictures a second. While the camera pauses for up to 10 seconds, the Thinker listens on with the last picture and is told so. Live media is transient. Each turn also gets every tool of a scheduled check as an OpenAI function (`Hands` in `app/agent.py`), under the same permissions and control generation, after it has read the clip. Work with tools has no step limit. While one turn is busy with its tools, a second one without tools keeps watching, can speak, can stop the duck and hears new requests for the next turn. `heard` holds what people said to the duck. It becomes a row of the `voice` channel, like the words of a call, so Talk shows it and every agent knows. While a call runs, that call does this instead. The message of a turn may be empty and mostly is, `plan` is for the next turns, and only a message becomes a thought in the log. A turn opens with what came before it (`Thinker.moment`): the last words said out loud, what the duck did and what it told itself in the last ten minutes. It also says how long nobody saw or heard anything of it (`Thinker.pace`), whether the duck sits, how long it has been at one spot by its own count of its steps, and whether somebody holds it. Talk shows each turn as it goes on (`Thinker.begin`), and keeps no row for a quiet one: `mind` in the state of `/ws` grows with everything new, and the page then asks for the turns that it does not know to their end. OpenAI is asked for a summary of the reasoning (`astra.create`), as for the chat. Where the account does not get one, the Thinker goes on without it. The summary is folded up above the entry it led to, as a part of the type `reasoning`. Other agents do not get it. Without an owner holding controls, movement tools refuse and the closing gesture is observation or stop. That gesture requires the same armed owner, control generation, permission and available expression when the result arrives. The ordinary schedule pauses during device capture.

The browser sends 16 kHz mono PCM in 250 ms packets. For simulation it includes a JPEG with each packet. For hardware the server pairs each packet with a fresh camera frame. The server keeps a rolling four-second window. It can analyze two windows concurrently and keep capturing while the duck speaks or moves. When both slots are occupied, the next free slot takes the newest window. Only the latest pending reaction can move the duck, and expressions run one at a time. Stop takes precedence over pending gestures.

`app/astra.py` uses [OpenAI’s client-side video reader](https://developers.openai.com/api/docs/guides/tools-video-understanding) with `store=false`. The server returns requested frames and audio to OpenAI and includes the [activity log](https://cagataycali.github.io/quack-the-microduck/architecture/#activity-log) and saved notes. It requires both media types and a valid selection from the duck’s available expressions or stop. While the duck can speak, the same answer carries a `voice_say` line, which is empty when the duck stays silent. Gestures and spoken lines expire after 30 seconds. Live replies and accepted expressions appear in shared chat. The live media stays in memory. Run exports exclude live replies and panel media.

The per-model [Fast setting](https://developers.openai.com/api/docs/guides/fast-mode) sends `service_tier=fast` for both Strands Responses requests and client video reads. Project default omits the parameter. Standard sends `default`. A live reaction reports the service tier returned by the API, including a mixture of tiers when reads and the final reply run at different speeds.

## API reference

The browser uses session cookies. A trusted local integration may use an `Authorization: Bearer …` header with the owner token. A [paired phone](https://cagataycali.github.io/quack-the-microduck/phones/), such as one with the [iPhone](https://cagataycali.github.io/quack-the-microduck/ios-app/#how-it-works-for-the-curious) or [Android app](https://cagataycali.github.io/quack-the-microduck/android-app/#how-it-works-for-the-curious), sends its own key the same way. Never put either in a URL. Requests to loopback on a deployed instance must send its public Host. Browser mutations and WebSocket upgrades must have the exact public Origin, unless they carry the owner token or a phone key.

| Route | Purpose |
| --- | --- |
| `GET /api/health` | Minimal process liveness. |
| `GET /api/auth/status` | Login state, display name and shell color. |
| `POST /api/auth/join` | Open an invitation once. |
| `GET /api/config` and `PUT /api/config` | Read instance metadata or update personality, the agent switches and the model provider. `agent_moves`, `agent_camera`, `agent_tags` and `agent` stay as they are when left out. |
| `/api/ducks` | List, add, change or remove ducks. A change to another robot (`robot_id`, or between simulated and real) drops what belonged to the old one, as a removal does (`Fleet.forget`). A new address drops nothing. |
| `/api/guests` | List, invite or remove friends. |
| `PUT /api/guests/{key}` | Change what a friend may do: `control`, `supervised` and `features` (`talk`, `voice`, `teach`, `map`, `photos`, `care`, `runs`, `agents`, `settings`, `log`). Their page connects again and reads its rights anew. |
| `/api/phones` | List paired phones, show a one-time pairing code, or remove a phone. |
| `POST /api/phones/claim` | Trade a pairing code for a phone key, once. |
| `GET /api/moves/previews` | Preview assets indexed by repository from Pollen’s [robot previews](https://huggingface.co/datasets/pollen-robotics/robot-previews), plus published replays. |
| `GET /api/moves/gallery` | All Pollen gallery cards, generation time and cache status. |
| `GET /api/moves?q=` | Search published policies. Pass `slot` and `mode` to search compatible slot replacements. |
| `POST /api/firmware/{duck}/report` | Collect a local diagnostic file for the owner. |
| `POST /api/moves/rehearse` and `POST /api/moves` | Rehearse a policy, or teach it to `ducks`. |
| `DELETE /api/moves/{duck}/{name}` | Forget a move. |
| `POST /api/models` | List a provider's models with a new or saved key. |
| `POST /api/models/options` | Get available reasoning levels, output budget and saved preferences for a model without contacting a provider. |
| `GET /api/firmware/{duck}` and `POST` | What the Care page needs. Send `call`, `params` and `peer`. Returns `result`, or a `job` to ask for under `/jobs/{id}`. |
| `POST /api/firmware/{duck}/slot` | Use a public policy in one of the robot's own slots. |
| `GET /api/firmware/{duck}/photos/{name}` | A photo that was fetched from the robot before. |
| `GET /api/telemetry` or `/api/state` | Current state, safety, readings, capabilities and controls. Add `?duck=` here and to the camera and recording routes to choose one. |
| `GET /api/camera/snapshot` | One fresh JPEG or 503. |
| `GET /api/camera/stream` | Multipart JPEG for compatible authenticated clients. |
| `GET /api/log?after=0` | Recent activity, oldest first. |
| `GET /api/chat/history?before=0&after=0` | Shared messages between exclusive row IDs with ordered text, tool calls, results and picture references. |
| `GET /api/chat/images/{key}` | A temporary picture for the owner. Expired previews return 404. |
| `DELETE /api/chips?duck=` | Take away the [suggestion chips](https://cagataycali.github.io/quack-the-microduck/architecture/#suggestion-chips) that a screen with this duck shows, or without `duck` those for the whole flock. |
| `POST /api/chat` or `/api/chat/stream` | Supply `message`, optional same-session `peer` and optional `picture`. Streaming emits NDJSON events. The last one is `done`, with the `id` of the saved answer when an agent gave it, or `error`, with `unsent: true` when the message was not taken. Up to four messages are answered side by side. |
| `POST /api/control/stop` | Independent stop request, for all ducks or the listed `ducks`. `source` names the control that sent it in the activity log. `release: true` also switches motion off. |
| `GET /api/agents` | Voice, Telegram, `thinkers` keyed by duck ID, settings and the newest 300 notes, with `notes_total`. Each note has `id`, `ts`, `text`, `about`, `confirmed`, `channel`, `duck`, `important` and `private`, the name of the person on Telegram who alone gets it back. `max_notes` is always above the total, for apps that knew a limit. Keys and tokens are never included. |
| `PUT /api/agents/{voice,telegram}` | Change the voice provider or Telegram settings. |
| `PUT /api/agents/thinker/{slug}` | Set one schedule, device capture and gesture permissions. |
| `PUT /api/agents/thinker/{slug}/on` | `on` switches this duck's Thinker on as it was the last time, or off. Refused with 409 until it was on once through the request above. |
| `GET /api/agents/thinker/{slug}/turns?after=` | Its last 40 turns, or those after a turn's `id`, also the one that goes on. Each has `id`, `ts`, `plan`, `over`, `row`, the ID of its row in the chat or 0, and `parts` like an answer of the chat: `frames`, `reasoning`, `tool` and `text`. |
| `POST /api/agents/telegram/link` | Create the one-time link for a new person. |
| `POST /api/agents/telegram/people` | Allow somebody by `id`, their Telegram user ID, or change who they are here. `name` and `owner` are optional. `strangers` in `GET /api/agents` lists who wrote lately without being allowed. |
| `POST /api/agents/thinker/{slug}/now` | Ask this duck for an immediate scheduled check. |
| `GET /api/notes?q=&page=1&size=50` | One page of the notes, the newest first or those that fit `q`, best first. Returns `notes`, `found`, `total`, `page` and `more`. |
| `GET` and `PUT /api/memory` | Whether the ducks learn after each conversation, and turn it on or off with `reflect`. `GET` also counts in `unread` the model requests that learning from the past takes. |
| `POST` and `DELETE /api/memory/past` | Start or stop learning from the past. `memory` in `/api/agents` has `past`, `piece` and `pieces` meanwhile, and `error` when something failed. |
| `POST /api/notes`, `PUT` and `DELETE /api/notes/{id}` | Add, correct or forget a note. Send `text`, and optionally `about` and `important`. `PUT` also takes `private: false`, which opens a private note to everyone, and returns the note. |
| `/api/runs` | The owner's [runs](https://cagataycali.github.io/quack-the-microduck/dataset/). Use `/settings` for capture options, `/export` for ZIP downloads, `/hub` for manual sync and progress, and `/{id}` for replay, review and deletion. |
| `/api/recordings` | List and start recordings. Add `/stop` to finish, or an ID to read or delete one. |
| `WS /ws/thinker` | Start a live interaction with a tab ID, duck, control generation and turn interval. Send microphone packets with optional simulation video and confirm each pending expression. |
| `/api/agents/device` | Owners can download `/bridge`, pair a duck, start and end a call or revoke a pairing. |
| `WS /ws/duck-wifi/{slug}` | Outbound connection of the program that keeps a duck's Wi-Fi networks, with the same pairing key. It carries network names, their order and new passwords. The dashboard stores none of them. It is also where the dashboard asks a duck on another network to come. |
| `WS /ws/duck-road/{slug}` | One connection that such a duck opened when it was asked, with the pairing key and the ticket of that request. It carries one port of the robot's gateway, or the packets of picture and commands. |
| `WS /ws/duck-audio/{slug}` | Outbound duck bridge connection using a device-specific pairing key. The dashboard opens the audio path after an owner starts a call. |
| `WS /ws/voice` | Send the tab identity, then microphone samples. Returns speech as binary and events as JSON. |
| `WS /ws` | State of every visible duck at 15 Hz, and commands. `to` maps each duck to the generation and stamp last seen. `{"watch": ["map"]}` adds a sense. A command over 4 KiB, such as a combo of 200 steps, is refused with a reason. The socket closes for more than 64 KiB, or for more than five of those within 10 seconds. The owner also gets the [suggestion chips](https://cagataycali.github.io/quack-the-microduck/architecture/#suggestion-chips). |
| `WS /ws/video?duck=` | Send `next` for the next fresh JPEG in a binary frame. Send `tags` for a JSON header followed by its JPEG. The header carries `frame_time` (server monotonic seconds at camera receipt), `frame_age_ms`, `wait_ms` spent waiting on the server, `unavailable` for detector failure and the same optional [`apriltags` reading as a run](https://cagataycali.github.io/quack-the-microduck/dataset/#check-the-printed-lane). |

## Validation

```sh
make install
(cd frontend && npx playwright install chromium)
make check
make lint               # ruff and Prettier
make media              # peers using in-memory datagrams
make webrtc             # adds UDP loopback
```

- `make test` builds the frontend and runs pytest plus Node model checks. It tests the Noise handshake with a responder, WebSocket framing, signalling transcripts, video processing, RPC refusals, simulated motion, session and access rules, Strands tools, profile isolation and mocked Cloudflare operations. The Bedrock test runs Strands with the actual AWS SDK input schema and simulated API responses. No AWS credentials or model invocations are needed. Moves run real MuJoCo rehearsals of small networks from an in-memory Hugging Face. Voice runs the actual Strands OpenAI adapter against a scripted socket. Telegram uses an in-memory Bot API. Async tests run on the clock in `tests/clock.py`, which stands still while code runs and jumps ahead when everything waits. A slow computer then changes nothing. Tests that start a process or open a socket use `run_async_live` and real time.
- `make e2e` uses Chromium, a virtual WebAuthn authenticator and temporary FastAPI apps over an in-process test bridge. Two suites use a clearly labeled hardware-shaped fixture. One tests camera loss with a video pattern. The other opens every Care topic against the sample answers, with and without Bluetooth. A further one plays the games and looks at the map and the distance sensor. Another onboards two more ducks, drives them together, learns a move and lets a friend join from a second browser. Voice uses Chromium's artificial microphone. No credentials, real board, DNS or listening TCP port are needed, and the browser cannot resolve real hosts. Screenshots go to `frontend/test-results/`. On a restricted macOS test worker that cannot start Chromium helpers, use `DUCK_SINGLE_PROCESS=1 make e2e`.
- `make media` runs two real aiortc peers with their datagrams delivered in memory. This exercises the Noise handshake, encrypted WebSocket signaling, offer/answer, ICE, DTLS, H.264, a rotated JPEG, telemetry, a Strands gesture, manual drive and an acknowledged Stop. The board and its signaling service are local fixtures. We pin aiortc 1.17.2 for the [DTLS record handling fix](https://aiortc.readthedocs.io/en/stable/changelog.html) needed with cryptography 51.
- `make webrtc` runs this test and repeats the exchange over UDP on 127.0.0.1. It requires permission to bind sockets. Neither test needs a robot, an external STUN server or cloud credentials.
- `make protocol MICRODUCK=../microduck` uses Cargo and the [pinned Rust sources](https://cagataycali.github.io/quack-the-microduck/research/). It submits dashboard RPC packets to Pollen’s parser, including every sound, expression and game and every call on the Care page. It checks which link the robot allows each call on, runs the Bluetooth handshake against Pollen's own code, and compares our sample answers with what Pollen's types would send. It also sends the serializer’s normal state packet through the dashboard decoder. The optional `move.limited_by` field is absent when empty.
- The GitHub workflow runs the above plus Compose validation and a container smoke test. The simulator, test gateway and local peer do not establish compatibility with the particular firmware shipped on a board. Complete the [commissioning procedure](https://cagataycali.github.io/quack-the-microduck/deployment/#connect-a-real-duck) on delivery.
- For live frontend development, use `make dev-api` and `cd frontend && npm run dev` in separate terminals. Open `http://127.0.0.1:5173`.

### Rebuild the model

The prebuilt model is checked in. For a reproducible rebuild, use [MicroDuck RL at the pinned revision](https://github.com/pollen-robotics/microduck_rl/tree/1e79c29c97d8b38aee9eefde77a545860ba7658e), install NumPy and SciPy into a Python environment, run `npm ci` in `frontend`, then run

```sh
python scripts/bake_model.py /path/to/microduck_rl/src/mjlab_microduck/robot/microduck
```

The script indexes STL vertices, smooths within creases, samples ambient occlusion, quantizes geometry and runs Meshoptimizer with error limits for the visible shells. Check the result with `make test`. The [asset credits](https://cagataycali.github.io/quack-the-microduck/project/credits/) list the source licenses and modifications.

The physics model is checked in too. Rebuild it with `python scripts/bake_physics.py` and the same folder of [revision 5cb94ac](https://github.com/pollen-robotics/microduck_rl/tree/5cb94acc14fdaeca0e0e2b20e076b18761db0aaf).
