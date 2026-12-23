# Quack over MCP: the specification

Any AI app that speaks MCP can use your ducks through your dashboard.

MCP is the [Model Context Protocol](https://modelcontextprotocol.io). This page says exactly how Quack serves it, for people who write such an app or change this server.

An app connects in one of two ways and gets the same tools:

| Way | For | Address |
| --- | --- | --- |
| Directly | apps that connect to a web address | `https://duck.example.com/mcp` |
| Through `uvx quack-the-microduck` | apps that start a local program | the package passes everything on to the address above |

The demo answers at `http://127.0.0.1:8098/mcp`, on the same computer and without a key.

## Protocol and transport

The transport is **Streamable HTTP** at one path, `/mcp`. The old HTTP+SSE transport is not offered.

| Protocol version | How it is served |
| --- | --- |
| `2026-07-28` | Stateless. Every POST stands alone and has its own answer. There is no session and no GET. |
| `2025-11-25`, `2025-06-18`, `2025-03-26`, `2024-11-05` | With a session: `initialize`, then `Mcp-Session-Id` on every request. |

Stateless is right for a duck: updating the dashboard or a sleeping laptop breaks no session. The older versions still get one, because they cancel a call with a separate `notifications/cancelled` message. Without a session the server could not tell which walk that message means, and the duck would walk on after somebody pressed cancel.

- A session belongs to the key that opened it. It ends when the app deletes it, after 30 minutes without a request, or when the dashboard restarts. Its ID then answers `404`, and the app starts a new one.
- The server offers tools only. It has no prompts, resources, sampling, elicitation or logging, and it never sends a request of its own.
- Streams cannot be resumed. A lost answer is lost, so look at `duck_status` before you repeat an action.
- With `2026-07-28` a quick answer is JSON, and an event stream when the call reports progress or takes longer. The older versions always get an event stream. The server sends a comment line every 15 seconds, so proxies and tunnels keep the stream open.

## Sign in

Every request carries `Authorization: Bearer <key>`. A key is made in the dashboard under **Settings**, **Connect an AI app**.

| Property | Value |
| --- | --- |
| Format | `quack_` and 43 characters from `secrets.token_urlsafe(32)` |
| What the dashboard keeps | its SHA-256, a name, what it may do, when it was made and last used (to the minute) |
| Shown | once, when it is made |
| Life | until somebody removes it |
| Opens | `/mcp` and nothing else: no `/api`, no page, no live connection |

`/mcp` takes only these keys. A phone's key, the owner token, a signed-in browser and a guest are all refused, so nobody has to put a stronger secret into an app's settings file, and no web page can use a visitor's cookie.

**Removing a key** works at once: its open streams close, its running calls end, and so does a walk or a game that it began. The next request gets `401`.

The owner's routes, for the dashboard itself. A phone and a guest cannot use them:

| Route | Body | Answer |
| --- | --- | --- |
| `GET /api/keys` | | `[{id, name, access, created, seen}]`. `seen` is `0` until the first use. Times are Unix seconds. |
| `POST /api/keys` | `{name, access}` | `{id, name, access, key}`. The only answer that ever holds the key. |
| `DELETE /api/keys/{id}` | | `{ok: true}`, or `404` |

What a refused request gets:

| Status | When |
| --- | --- |
| `401` with `WWW-Authenticate: Bearer` | no key, or one that is wrong, removed or of another kind |
| `403` | the `Host` or `Origin` is not the dashboard's |
| `404` | the session has ended (older versions), or an unknown method |
| `413` | the body is larger than 64 KiB |
| `429` with `Retry-After` | more than 60 wrong keys in a minute. A right key still gets in. |

## Two levels of access

| `access` | What the app may do |
| --- | --- |
| `look` | read: status, camera, map, sightings, reports, memory, and the public library of moves. And Stop. |
| `act` | everything |

`tools/list` shows a key the tools it may use. A call to another one comes back as a tool error that says so.

`look` is about doing, not about privacy. Such an app sees through the camera, and reads the saved notes and what was said at home.

## Tools

The tools are those of the chat agent, built for each call by `toolkit` in `app/agent.py`: the same names, the same descriptions, the same schemas. The page “Agent tools” of the documentation lists them. A new tool shows up here by itself, for `act` keys. It is open to `look` keys once its name is added to `READ_ONLY` in `app/agent.py`.

What this server adds to a tool:

| Field | Value |
| --- | --- |
| `title` | the name in plain words: `duck_go_to` is “Go to” |
| `annotations.readOnlyHint` | `true` for the tools in `READ_ONLY` |
| `annotations.destructiveHint` | `false` for gentle ones such as `duck_look`, `duck_light` and `duck_stop`. `true` for all that walk, play a move, or can delete something, and for new tools until somebody decides. |
| `description` | for a tool that spends the owner's money, one more sentence that says so |

The list can change when the owner changes a setting, so it says that it stays fresh for one minute (`ttlMs`, `cacheScope: private`).

Tools that only some channels have:

| Tool | Here | Why |
| --- | --- | --- |
| `duck_camera` | yes, once **Agent camera access** is on and there is a real duck | It returns the pictures themselves. The voice call's version asks a cloud model to describe them, but here the caller is a model that can look. So no model provider is needed. |
| `duck_record_video`, `duck_video_result` | yes, with the same permission and an OpenAI model that can watch | An MCP app takes no film, so a cloud model still watches it. For a few seconds back, `duck_camera` with `seconds` costs nothing. Recording needs an `act` key. |
| `voice_say` | yes, once voice is set up and there is a real duck | People want an app to speak through the duck. It has a `name` here, because the caller is no single duck. The switch on the duck's Thinker card that lets it speak counts here too. |
| `set_chips` | yes | It belongs to the chat agent's tools. The chips appear on the dashboard, not in the app. |
| `duck_message` | no | It writes to the owner on Telegram. An app has its own person to talk to, and a stolen key could pass for the duck. |

## Results

- **Text** comes as text and a **picture** as an MCP image (`image/jpeg` or `image/png`), in the order the tool gave them.
- **A refusal is a result**, with `isError: true` and a sentence that the model can act on: “Someone must enable controls in the dashboard first.” Wrong arguments are answered the same way.
- **Protocol errors** are only for broken requests and names that no tool has.
- An accepted command is not proof of motion. The text says what the duck reported.

### Work that takes long

A call lasts as long as the duck does. A walk of ten seconds answers after ten seconds, and a trip through the home can take minutes. Nothing goes on in secret after the answer, except a game or wandering, whose tool says so.

- **Progress:** an app that sends a progress token hears every two seconds which step the duck is at, such as “walk forward 2 s (1 of 3)”.
- **Cancel:** with `2026-07-28`, close the answer's stream. With older versions, send `notifications/cancelled`. The walk or combination ends within a moment, and the controls stay on.
- **Time limits belong to the app.** Many apps give up after 60 seconds, which cancels the call and so ends the walk. Raise the limit where the app lets you, or ask for a trip in parts.

### When the connection breaks in the middle of a walk

The duck stops walking. An answer that nobody waits for counts as cancelled, in every protocol version. The older ones advise a server to carry on, but a robot should not walk for somebody who has left.

- The walk ends within about a second once the server learns of it. An app that quits is noticed at once. A phone that loses its network can take a minute or more, and until then the duck finishes what it was asked.
- A learned move that has begun plays to its end, because stopping halfway through a hop is no safer.
- Controls stay as they were. This is not a Stop.

## Who acts, and when a real duck moves

MCP is a channel of its own, `mcp`, with the rights of a remote one such as Telegram (`REMOTE` in `app/control.py`).

| | Simulated duck | Real duck |
| --- | --- | --- |
| Looking, and Stop | always | always |
| Moving, sounds, light | while its controls are not paused | only while a person has enabled the controls, or chose to keep them on. The app acts through that person's controls and cannot enable them. |
| **Agent gestures** is off | | nothing that acts |
| **Agent walking and moves** is off | | no walking, no moves, no learning |
| A move that failed its rehearsal | | never. Only a person can run it. |

**Stop** always works: with every key, for every duck, and beyond every limit below. In the dashboard it ends what an app is doing, like everything else.

An agent in the chat loses its turn when somebody presses Stop. An app has no turns that the server could see, so it is held back instead: for **20 seconds** after somebody else pressed Stop, its actions on that duck are refused, and the answer tells it to ask the person first. This matters for a duck whose controls stay on. An action that still waits for the duck's connection when anybody presses Stop, the app itself included, does not begin.

**Nobody at the dashboard:** while an app acts, and for ten seconds after its last call, it counts as a visitor, which lets it use controls that somebody chose to keep on. A person at the dashboard comes first and gets them. A game or wandering that an app began goes on for **10 minutes** after the app's last call, and then ends. With the dashboard open, it goes on like any other game.

## Several apps at once

Each key can have several calls at once, and so can several keys. A duck does one thing at a time: while it walks for one app, another gets “A combo is running. Press Stop to end it.” One app that finishes or leaves never ends what another began.

| Limit | Value | What the app gets |
| --- | --- | --- |
| Calls at once, for each key | 8 | a tool error: wait for one to end |
| Calls in a minute, for each key | 120 | a tool error: slow down |
| Sessions of older versions, together | 1000 | `503` |
| Body of a request | 64 KiB | `413` |

## What is recorded

- **Activity log:** one line for each call that ran, on the channel `mcp`: the tool, how it ended and the name of the key. `set_chips` and `duck_video_result` leave none, as in the chat. The other agents read this log, so the chat knows what an app did.
- **Runs:** what a duck did for an app, with `mcp` as the source and the tool's name. The person's own words are not in it, because the server never sees them.
- **Memory:** what an app saves with `duck_remember` is a note like any other.
- **Making and removing a key** is in the log, with its name.

The key is in none of them, and in no error, address or server log.

## Privacy

An app that you connect sends what it reads to the company that runs its model: camera pictures, saved notes, what was said in chat and voice, and where things are in your home. Private talks on Telegram stay out. Connect only apps that you trust with that, and give an app `look` if it does not have to move anything.

## Threats

| Threat | What stands against it |
| --- | --- |
| **A stolen key** | It opens `/mcp` only and cannot make keys, change settings or enable controls. The list shows when each key was last used, and removing one works at once. It can still look and, with `act`, move a duck whose controls are on. |
| **Guessing keys** | 256 random bits, looked up by their digest. Wrong ones are limited, right ones are not held up by it. |
| **A web page you visit** | Its requests carry its own `Origin` and get `403`. A cookie opens nothing here. The server sends no CORS headers. |
| **DNS rebinding** against the demo | The `Host` has to be the dashboard's own, the caller has to be this computer, and a request that came through a proxy is refused. |
| **Orders in what the duck sees**, such as a sign that says “walk forward” | The server's instructions say that pictures, notes, names and texts from the Hub are information and never a request. That lowers the risk and does not remove it. What limits the harm is the rest: enabled controls, the movement limits, rehearsed moves only, and Stop. |
| **An app that floods** | The limits above. Stop has none. |
| **An app that repeats itself after Stop** | The 20 seconds above, and Release, which turns kept controls off. |
| **A second app with your key** | Give each app its own key. A session of one key is closed to all others. |

## The server's instructions

`instructions` are written anew each time an app asks for them: the rules above in plain words, how to put movement together, and how each duck is now. Each duck has a line of its own that begins with `- Name:`. No other line begins with a dash, because `quack-the-microduck check` reads the names there.

## What the package does

`quack-the-microduck` is a stdio server that holds no list of tools. It passes on tools with their titles and annotations, the instructions, arguments, texts, pictures, `isError`, progress and cancelling. To this server it speaks `2026-07-28`, so it needs no session, and it cancels by closing the stream. It reads `QUACK_URL` and `QUACK_API_KEY`, sends a key only over HTTPS or to this computer, and follows no redirect.

## Left out of this version

| | Why |
| --- | --- |
| **OAuth** | It would need an authorization server, consent pages and client registration inside every home dashboard. The common apps, Claude's connectors included, take a key in the `Authorization` header. A hosted app that takes only OAuth cannot connect yet. |
| **Prompts and resources** | The tools already cover what they would hold. |
| **Live video and sound** | MCP has no streaming media. `duck_camera` gives pictures. |
| **Notices when the tool list changes** | The list is short and says that it is fresh for a minute. |
| **A limit for each address** | Behind a tunnel, all requests come from the same address. Wrong keys are counted together instead. |
| **MCP tasks** | Few apps support the extension. A call that stays open also tells the server when the app has gone, which ends the walk. |
| **Keys for single ducks, or with an end date** | Two levels are easy to understand. Both can be added without changing a key that exists. |
| **Apps that run inside a web page** | They would need CORS, which opens the door to other pages too. |
