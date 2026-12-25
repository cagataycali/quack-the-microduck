# The server (`app/`)

Read [../AGENTS.md](../AGENTS.md) first: the rules, the four words (peer, newest, epoch, stamp) and what released apps need. Names here are functions to search for, because line numbers go stale.

## Where things are

| Part | Files |
| --- | --- |
| Start and access | `__main__.py`, `config.py`, `server.py` (routes, sockets, limits; decides nothing about safety), `auth.py` (`Gate`: Host, Origin, sessions, passkeys), `phones.py`, `guests.py`, `keys.py` (keys of AI apps) |
| Control | `fleet.py` (one controller, device and recorder per duck, and the peers), `control.py` (`Controller`: who may move a duck, all safety checks, games, combos, trips, Stop), `steps.py` (words to steps, and how far things move), `navigate.py`, `mapview.py`, `names.py` (duck names in text, and what means Stop) |
| Robot | `protocol.py` (`Device`, `Rpc`, `Refused`, `Gone`), `hardware.py` (real), `sim.py` and `playroom.py` (simulated), `gateway.py` (encrypted Wi-Fi link, at home first and else over the internet), `roads.py` (the connections a duck on another network opens), `pace.py` (tells the robot how its picture arrives, so that it fits a slow network), `lane.py` (management link), `bluetooth.py`, `firmware.py` (Care: `CALLS` is the complete list of calls that may reach a robot), `networks.py` (its saved Wi-Fi networks, the calls with `listed`) and `duck_wifi.py` (keeps them, opens those connections and tells about NFC tags, runs **on the duck** as root: one file, no imports from `app`), `support.py` |
| Agents | `agent.py` (tools, prompt, one turn), `scans.py` (answers NFC tags), `tools.py` (`@tool`), `agents.py` (switches and their routes), `providers.py`, `generation.py`, `conversation.py`, `suggest.py`, `telegram.py`, `mcp_server.py` |
| Voice | `voice.py` (one speech call), `device_voice.py` (the duck's own microphone and speaker), `duck_audio.py` (runs **on the duck**: one file, no imports from `app`), `voice_bridge.py`, `lips.py` (the beak goes along with the voice) |
| Thinker | `thinker.py` (a duck's own agent), `robot_thinker.py` (real camera and microphone), `live_thinker.py` (the browser's), `astra.py` |
| Memory | `memory.py`, `recall.py` (`recall.db`, can always be rebuilt), `reflection.py`, `store.py` (`memory.db`: everything except runs) |
| Runs | `episodes.py` (`runs.db`), `footage.py`, `dataset.py`, `hub_sync.py`, `recorder.py` (the Record button, a format of its own) |
| Moves | `library.py` (finds policies, pinned to a commit), `rehearse.py` (runs alone as `python -I`, imports nothing from `app`), `moves.py` |
| Seeing | `sightings.py`, `detector.py`, `apriltags.py` (needs OpenCV, from the robot extra), `tags.py` (what each tag stands for), `marks.py` (a picture for agents, in words and drawn on), `lidar.py` (where the distance sensor's zones are in the picture, and in words), `finder.py` (finds what somebody typed, with a model in a container of its own) |
| Looks unused, is not | `health.py` (called by `compose.yaml`), `Store.migrate_thinker`, `app/sounds/`, `app/emotions/` |

## How a command is checked

`Controller.perform` goes in this order, and the order matters: Stop (no check at all) → is the peer known → release → limits of guests → end a game → `watch` → epoch → age of the stamp → arm, which is motion on → is motion off → `blocked` → is this step of a combo still wanted → **a person makes way** (`steer` for driving, `insist` for the rest) → is a combo running → what agents may do → what goes beside a game → the action.

- `drive` and `release` are awaited in the receive loop of `/ws`. Everything else is a task, and Stop has places of its own. **`drive` must never wait there**, or Stop waits behind it. So `steer` answers “Waiting” until the way is clear, and the next packet tries again.
- After an `await` inside an action the epoch is compared again. If you add an `await`, compare again.
- Agents take their turn with `async with control.turn(...)`: `next` waits until the duck is free, `now` ends what runs. A person who presses something ends the turn, and the reason is in `Turn.over`. A move that a real duck plays cannot be cut short, so whatever comes next waits for its end.
- `off` is **Motion**, kept per duck as `motion:<slug>`. Stop leaves it alone.
- `blocked` wants the robot online, healthy, upright, homed, with a known policy, and nobody else's game.
- `Hardware.drive` sends a notification without an answer. `command` needs `accepted: true`. `tell` is a notification, `ask` returns data.
- `Gone` means that nobody knows whether it happened: **never repeat a write**. `Refused` means that it did not happen, and its text is shown to people.
- A failed sign-in to the robot never falls back to Bluetooth.

The sets at the top of `control.py` decide who may do what. A command that is missing in one of them gets a wrong permission, not an error:

| Set | Meaning |
| --- | --- |
| `SMALL` | agents may do it with gestures alone |
| `ALONGSIDE`, `PLAYFUL` | goes beside a combo, or beside a game |
| `LASTING` | stays behind afterwards, so guests need the switch **Photos and volume** |
| `BODY` | needs the whole body, so it ends what runs or waits for it |
| `REMOTE` | channels that have no page open: they do not count as somebody at the dashboard |
| `PACE` | the shortest time between two |

## One loop

One process, one worker, one event loop: HTTP, sockets, all controllers and watchdogs, simulators, `memory.db`. The controller has no lock. It is right only because nothing runs between two `await`s.

- Never call a controller from a thread. Never block the loop: a slow function there stops the watchdog of every duck. Use `asyncio.to_thread` for files, pictures and long computing, and expect the state to have changed when it returns.
- `memory.db` belongs to the loop. `runs.db` has a writer thread, and its readers are plain `def` routes with connections of their own.
- An exception in `Capture.accept` or its sampling ends **all** recording until the restart. People only see a small notice.
- Clocks: stamps and sessions are `time.monotonic()`, rows and keys are Unix time, `t` in live state is the robot's own clock. Never compare two of them.

## Agents

All channels (`chat`, `voice`, `telegram`, `thinker`, `mcp`) get their tools from `make_tools`, mostly through `toolkit`, and act through `Controller.perform`. Voice builds its own list, because a picture in a tool result would end a speech call. Its camera tool asks the chat model to describe the picture. The one picture a call gets by itself, as it starts, goes in as an item of the conversation (`Realtime.show`), and only to a service that chat sends pictures to as well: the apps ask people for no more than that (`Sharing`).

**An acting tool goes through `on_ducks`**: pick the ducks → the switch "Agent gestures" → motion → epoch → its turn → do it → write it down. With `acting=False` all of that is skipped, and you have to replace what you need.

- The tools remember the epoch at the moment they are built. An answer that was on its way when somebody pressed Stop moves nothing. In a call the epoch is renewed with each reply.
- `Brain.halt` and the voice's `hush` recognise Stop without a model. `names.stop_target` knows only English; another language goes to the model.
- A person ends what anybody began. The **Thinker** never ends what a person began or asked an agent for, and nothing it began outlives it.
- What people say to a Thinker with a microphone becomes a `voice` row through `Thinker.hear`, never while a call that hears them runs, or it would stand there twice.
- The last turns of a Thinker are in `Thinker.mind`, only in memory: what it saw, its reasoning, its tools and what it told itself (`begin`, `end`). A row for each turn would push the conversation out, and rows with parts are never deleted. Whatever adds something to a turn calls `bump`, or the screens do not ask for it.
- What a Thinker saw is in `Store.glimpses`, apart from `Store.frames`, or it would push the pictures of the chat out.
- `Agents.switch_thinker`, the switch in the header, only flips what was set. The first time leads to its page, because that says what it costs.
- All channels know of each other through one activity log (`Store.shared`, `News`). It is written into every prompt.
- **Private talk stays with its person.** What somebody writes on Telegram is in `telegram_talk` with their id. History, `duck_recall` and notes for one person must never hold another's. `memory.readers` decides who may find what. A new private channel needs the same, because `readers` takes every channel but Telegram for talk at home.
- Everything from outside is called untrusted in the prompt: log, notes, names, texts from the Hub, what the camera sees. Keep it below that sentence and on one line each (`memory.line`, `suggest.plain`).
- A bridge line (`voice_bridge.py`) is words for the voice to say, never a request. A call that only speaks has no tools.

**MCP** (`mcp_server.py`, [specification](../docs/mcp-spec.md)): `/mcp` takes only keys from `keys.py`, and such a key opens nothing else. A `look` key gets `READ_ONLY` and Stop, so a new tool that only reads belongs into that set. When the app leaves, its walk ends. After somebody else's Stop an app is held back for 20 seconds. Results that are refusals are results with `isError`, not protocol errors.

**What costs money:** each chat, Telegram and Thinker turn, every clip for Astra, reflection, a call for as long as it is open, `duck_camera` during a call, and a spoken line, which opens a whole call. Do not add a request where the last answer could carry the data. Chips and notes ride along for that reason (`LastWords`, `QUIET`).

### Prompts

| Text | Where |
| --- | --- |
| Rules for everyone | `instructions` in `agent.py` |
| The character of the duck, for the Thinker, voice and chat. Telegram does not get it | `SOUL` in `agent.py` |
| Who is there, their state and moves | `introduce` |
| Manners of a channel | `MANNERS` |
| How to put movement together | `moving` |
| Memory | `memory.py`, `prompt` |
| Thinker | `drives`, `watching`, `goals` in `thinker.py`. `watching` and `goals` are two prompts: a rule in one is not in the other |
| Tools | their docstrings. Each is sent with every request, so length costs money |

- Search `tests/` for the sentence before you change it. Many are asserted word for word, and some in their order.
- "Nothing new" is parsed. Reword it, and the chat fills with it.
- `store.py` (`DEEDS`) and `thinker.py` (`ACTS`) find log rows **by their wording**. Reword a log line, and it enters or leaves the prompts without a sound.
- A test proves that a sentence is there, not that a model obeys it. Say in the pull request whether you tried it with a real one.

## Recipes

**Agent tool.** Write it in `make_tools` with `@tool` from `tools.py`, which reads the signature and docstring once and not for every turn, and a name that begins with `duck_`. The docstring says what it does and when to use it, then `Args:`. Use `on_ducks` or `perform`. Add it to the list that is returned. Then: `BESIDE` if it must not end a game, `QUIET` if the model needs nothing back, `READ_ONLY` if it only reads, the two exact tool sets (`tests/test_agent.py`, `tests/test_bedrock.py`), its name in `docs/architecture.md`, and `OWNERS` in `docs/hooks/gen.py` for a new function that builds tools. Return text through `report` or `answer`, pictures through `showable`. Voice, MCP and the apps' tool cards then have it by themselves. Friends get it with **Talk**, unless `NEEDS` names another switch.

**API route.** Put it into `create_app` or a module's `router(lambda: obj)`. By default the owner, phones and the service token may call it. Friends share the dashboard, so a new route goes into `FEATURES`, with the switch it belongs to and `{duck}` where one is named. Only what lets somebody in stays with the owner. When a duck comes in the body, use `fleet.get(key, visitor(req))`. Phones are kept out by `OWNER_ONLY`. Paths outside `/api/` are public. A WebSocket skips the HTTP middleware: call `accept` first, and check again while it is open. Validation errors always read "Invalid request", so that a secret is not repeated. Then `tests/test_server.py` (the list of protected paths), `tests/test_fleet.py` (guests), `docs/architecture.md`, `frontend/src/api.ts`, `ios/docs/API.md`, both apps.

**Setting.** `store.put(key, "on")`. `Store.allows` says yes when nothing is saved, except for the agent camera. A new field in `Preferences` or `ThinkerSettings` needs a default that leaves the saved value alone. A setting of one duck is stored as `name:<slug>`, or below `thinker:<slug>.`; `Store.forget_robot` has to delete it. `Fleet` calls that when a duck is removed and when another robot gets its entry, which inherits nothing from the old one, above all not its controls.

**Table or column.** A table: `CREATE TABLE IF NOT EXISTS` in `Store.__init__`. A column: `Store.columns`, because changing the `CREATE` does nothing for people who have the table. For `runs.db`: `ADDED`. Name the columns in every `INSERT`. Test with an old database, as `test_old_dashboard_becomes_a_flock_of_one` does.

**Something a duck does.** `Command.action` and its fields → the sets above → `Controller.request` → `Simulator.command` or `tell` → `episodes.FIELDS`, or no run records it → `steps.parse`, and `plan` and `step` in `control.py`, if combos may have it → `ios/docs/API.md`, dashboard, both apps with their demo flock. It has to end with Stop. If it walks or may fall, it asks first.

**Care call.** A parameter model and an entry in `CALLS` with the right `radio`, `moves`, `homes`, `ends` → the simulator's answers → `tests/robot_answers.py` → `frontend/src/care/`.

**Live state.** `Controller.live` goes out 15 times a second, `about` only when it changes: never put a running number into `about`. Large fields only for a single selected duck, costly sensors only while somebody watches (`Watch`). Then `api.ts` with a value for "unknown", `Duck.swift`, `Duck.kt`.

**Model provider.** `PROVIDERS` and the `Literal` in `ModelChoice`, `build` with the import inside, `fetch_models`, `generation.profile`, `requirements.txt`, `tests/test_providers.py`, `docs/agents.md`. Never pass on the provider's own error text: it can hold the key.

**Voice provider.** `SPEECH` and `build` in `voice.py`. Without what `Realtime` adds it cannot cut off its words or get fresh context.

**Channel.** `Store.shared`, `MANNERS`, `REMOTE`, `memory.readers`, and a search for `channel ==` and `channel !=`. Send everything through `Brain.turn`: Stop, storage and redaction are there.

**Something in a run.** `Capture.sample` for every moment, `accept` for a deed, `setup` for once. Describe it in `dataset.SCHEMA`. If it can hold private words, handle it in `shared`. Then `docs/dataset.md`.

**Physics of rehearsals.** Raise the number in the cache key in `library.py`, or old results still count as passed.

## Traps

- `Store.add(…, duck=…)` takes the duck's **name**, settings take its **slug**.
- `name=""` in a tool means the selected ducks, except for status, Stop and ending a game: there it means all.
- `Fleet.locked` is the duck from the environment. It cannot be removed or readdressed.
- 15 joints, the beak is number 9. Policies trained without the beak have 14. Quaternions have w first. Row 0 of the map is the lowest y.
- A trained move that runs is not cut short by Stop on a real duck, only in the simulator.
- `strands-agents` is pinned, because `Realtime` in `voice.py` overrides private names of it. Read that class before you raise the version.
- `httpx` has to stay at WARNING: the address of Telegram's API holds the bot's token.
- Heavy SDKs are imported inside functions, so that the dashboard starts fast, and without them.
- `API_VERSION` is only what we announce. Newer fields are read when a robot sends them.
- `LocalCommands` answers where no model is connected, and in many tests. It is a closed list on purpose and never learns the name of a move.

## Tests

`RecordingDuck` in `tests/conftest.py` is a simulated duck that remembers what it was told. `scripted` in `tests/test_agents.py` plays a model, `FakeSpeech` and `FakeTelegram` in `tests/standins.py` play the services. Async tests use `@run_async`. A new test must not reach the network: nothing stops it.

These hold the rules that break in silence. Run them after any change in control or agents: `tests/test_control.py`, `tests/test_games.py`, `tests/test_fleet.py`, `tests/test_alive.py`, `tests/test_agents.py`, `tests/test_voice_bridge.py`, `tests/test_memory.py`, `tests/test_mcp.py`, `tests/test_server.py`.
