# HTTP API

Every route the dashboard serves, read from the FastAPI decorators in `app/` at each docs build. **Who** is worked out from the same code that decides it: the public list in `app/auth.py` and the guest list in `app/guests.py`. [How it works](https://cagataycali.github.io/quack-the-microduck/architecture/#api-reference) explains what the main routes are for.

- **owner**: a signed-in session cookie, `Authorization: Bearer` with the owner token for a trusted local integration, or a [paired phone](https://cagataycali.github.io/quack-the-microduck/phones/)'s key. Phones cannot manage phones, passkeys or the keys of AI apps. Never put a token or key in a URL.
- **guest**: a friend's invitation session. The handler then checks which ducks they were given.
- **public**: no sign-in. Every request still needs the instance's exact Host, and every write the exact Origin.
- **duck key**: the audio bridge on a paired duck, with its own pairing key.

AI apps use `/mcp` with a key of their own, which opens none of these routes. See the [MCP specification](https://cagataycali.github.io/quack-the-microduck/mcp-spec/).

## Under /api

JSON unless the route sends a picture, a file or a stream.

| Method | Path | Who | Takes | Source |
| --- | --- | --- | --- | --- |
| GET | `/api/agents` | owner guest with `agents` | — | describe |
| GET | `/api/agents/device/bridge` | owner | — | bridge |
| DELETE | `/api/agents/device/{slug}` | owner | `slug` path · str | unpair |
| POST | `/api/agents/device/{slug}/pair` | owner | `slug` path · str | pair |
| POST | `/api/agents/device/{slug}/start` | owner guest with `voice` | `slug` path · strbody `StartCall`: `peer` | start |
| POST | `/api/agents/device/{slug}/stop` | owner guest with `voice` | `slug` path · str | stop |
| PUT | `/api/agents/telegram` | owner | body `TelegramSettings`: `on`, `token` | telegram |
| POST | `/api/agents/telegram/link` | owner | — | link |
| POST | `/api/agents/telegram/people` | owner | body `TelegramPerson`: `id`, `name`, `owner` | allow_person |
| DELETE | `/api/agents/telegram/people/{key}` | owner | `key` path · int | remove_person |
| PUT | `/api/agents/thinker` | owner | `slug` query · strbody `ThinkerSettings`: `on`, `minutes`, `gestures`, `telegram`, `photos`, `senses`, `speak` | thinker |
| POST | `/api/agents/thinker/now` | owner | `slug` query · str | think |
| PUT | `/api/agents/thinker/{slug}` | owner guest with `agents` | `slug` path · strbody `ThinkerSettings`: `on`, `minutes`, `gestures`, `telegram`, `photos`, `senses`, `speak` | thinker |
| POST | `/api/agents/thinker/{slug}/now` | owner guest with `agents` | `slug` path · str | think |
| PUT | `/api/agents/thinker/{slug}/on` | owner guest with `agents` | `slug` path · strbody `On`: `on` | switch_thinker |
| GET | `/api/agents/thinker/{slug}/turns` | owner guest with `agents` | `slug` path · str`after` query · int = `0` | turns |
| PUT | `/api/agents/voice` | owner guest with `agents` | body `VoiceChoice`: `provider`, `model`, `voice`, `api_key` | voice |
| POST | `/api/arena` | owner guest with `settings` | body `Trial`: `mode`, `policy`, `seed`, `targets` | run |
| GET | `/api/auth/credentials` | owner | — | passkeys |
| DELETE | `/api/auth/credentials/{key}` | owner | `key` path · str | remove |
| POST | `/api/auth/join` | public | body `Join`: `code` | join |
| POST | `/api/auth/logout` | owner guest | — | logout |
| POST | `/api/auth/start` | public | body `Start`: `code` | start |
| GET | `/api/auth/status` | public | — | status |
| POST | `/api/auth/token` | public | body `SignIn`: `token` | token |
| POST | `/api/auth/{operation}/begin` | public <small>`/api/auth/login/begin`</small> owner | `operation` path · Literal['register', 'login'] | begin |
| POST | `/api/auth/{operation}/finish` | public <small>`/api/auth/login/finish`</small> owner | `operation` path · Literal['register', 'login']body `Finish`: `ticket`, `credential`, `label` | finish |
| GET | `/api/camera/snapshot` | owner guest | `duck` query · str | snapshot |
| GET | `/api/camera/stream` | owner | `duck` query · str | video |
| POST | `/api/chat` | owner | body `Ask`: `message`, `peer`, `picture` | chat |
| GET | `/api/chat/history` | owner guest with `talk` | `before` query · int = `0``after` query · int = `0` | history |
| GET | `/api/chat/images/{key}` | owner guest with `talk` | `key` path · str | chat_image |
| POST | `/api/chat/stream` | owner guest with `talk` | body `Ask`: `message`, `peer`, `picture` | stream |
| DELETE | `/api/chips` | owner guest with `talk` | `duck` query · str | clear_chips |
| GET | `/api/config` | owner guest | — | configuration |
| PUT | `/api/config` | owner guest with `settings` | body `Preferences`: `personality`, `agent_gestures`, `agent_moves`, `agent_camera`, `agent_tags`, `agent` | change_config |
| POST | `/api/control/stop` | owner guest | body `Halt` (optional): `ducks`, `source`, `release` | stop |
| GET | `/api/ducks` | owner guest with `settings` | — | ducks |
| POST | `/api/ducks` | owner guest with `settings` | body `DuckForm`: `name`, `color`, `mode`, `host`, `setup`, `allow_motion` | add_duck |
| PUT | `/api/ducks/{key}` | owner guest with `settings` | `key` path · strbody `DuckForm`: `name`, `color`, `mode`, `host`, `setup`, `allow_motion` | change_duck |
| DELETE | `/api/ducks/{key}` | owner guest with `settings` | `key` path · str | remove_duck |
| GET | `/api/emotions/{name}/audio` | owner guest | `name` path · str | emotion_sound |
| GET | `/api/firmware/{key}` | owner guest with `care` | `key` path · str | links |
| POST | `/api/firmware/{key}` | owner guest with `care` | `key` path · str`req` query · Askedbody `Request`: `call`, `params`, `peer` | call |
| POST | `/api/firmware/{key}/get-up` | owner guest with `care` | `key` path · str`req` query · Askedbody `Someone`: `peer` | get_up |
| GET | `/api/firmware/{key}/jobs/{job}` | owner guest with `care` | `key` path · str`job` path · str | job |
| GET | `/api/firmware/{key}/photos/{name}` | owner guest with `care` | `key` path · str`name` path · str`preview` query · bool = `False` | photo |
| POST | `/api/firmware/{key}/report` | owner guest with `care` | `key` path · str | report |
| POST | `/api/firmware/{key}/slot` | owner guest with `care` | `key` path · str`req` query · Askedbody `SlotPolicy`: `slot`, `sha`, `id` | slot |
| GET | `/api/guests` | owner | — | list_guests |
| POST | `/api/guests` | owner | body `Invitation`: `control`, `supervised`, `features`, `name`, `ducks`, `hours` | invite |
| PUT | `/api/guests/{key}` | owner | `key` path · intbody `Rights`: `control`, `supervised`, `features` | change_guest |
| DELETE | `/api/guests/{key}` | owner | `key` path · int | end_visit |
| GET | `/api/health` | public | — | health |
| PUT | `/api/idle/{duck}` | owner guest with `photos` | `duck` path · strbody `Idle`: `glances` | idle |
| GET | `/api/keys` | owner | — | keys |
| POST | `/api/keys` | owner | body `NewKey`: `name`, `access` | make |
| DELETE | `/api/keys/{key}` | owner | `key` path · str | remove |
| GET | `/api/log` | owner guest with `log` | `after` query · int = `0` | log |
| PUT | `/api/look/{duck}` | owner guest | `duck` path · strbody `LookFor`: `words` | look_for |
| GET | `/api/memory` | owner guest with `agents` | — | describe_memory |
| PUT | `/api/memory` | owner guest with `agents` | body `MemorySettings`: `reflect` | memory_settings |
| POST | `/api/memory/past` | owner guest with `agents` | — | learn_past |
| DELETE | `/api/memory/past` | owner guest with `agents` | — | stop_learning |
| POST | `/api/models` | owner guest with `settings` | body `ModelChoice`: `provider`, `model`, `api_key`, `url`, `region`, `effort`, `tier`, `verbosity` | models |
| POST | `/api/models/options` | owner guest with `settings` | body `ModelChoice`: `provider`, `model`, `api_key`, `url`, `region`, `effort`, `tier`, `verbosity` | model_options |
| GET | `/api/moves` | owner guest with `teach` | `q` query · str`slot` query · str`mode` query · Literal['walk', 'roller'] = `'walk'``skip` query · int = `0` | search_moves |
| POST | `/api/moves` | owner guest with `teach` | body `Lesson`: `id`, `sha`, `seconds`, `command`, `ducks`, `anyway` | learn |
| GET | `/api/moves/gallery` | owner guest with `teach` | — | gallery |
| GET | `/api/moves/previews` | owner guest | — | previews |
| POST | `/api/moves/rehearse` | owner guest with `teach` | `frames` query · bool = `False`body `Lesson`: `id`, `sha`, `seconds`, `command`, `ducks`, `anyway` | rehearse |
| DELETE | `/api/moves/{duck}/{name}` | owner guest with `teach` | `duck` path · str`name` path · str | forget |
| GET | `/api/notes` | owner guest with `agents` | `q` query · str`page` query · int = `1``size` query · int = `50` | find_notes |
| POST | `/api/notes` | owner guest with `agents` | body `Note`: `text`, `about`, `important` | add_note |
| PUT | `/api/notes/{key}` | owner guest with `agents` | `key` path · intbody `NoteChange`: `text`, `about`, `important`, `private` | change_note |
| DELETE | `/api/notes/{key}` | owner guest with `agents` | `key` path · int | forget |
| GET | `/api/phones` | owner | — | phones |
| POST | `/api/phones/claim` | public | body `Claim`: `code` | claim |
| POST | `/api/phones/pairing` | owner | body `Pairing`: `name` | pair |
| DELETE | `/api/phones/{key}` | public <small>`/api/phones/claim`</small> owner | `key` path · str | remove |
| GET | `/api/recordings` | owner guest with `runs` | `duck` query · str | takes |
| POST | `/api/recordings` | owner guest with `runs` | `duck` query · str | start |
| POST | `/api/recordings/stop` | owner guest with `runs` | `duck` query · str | stop |
| GET | `/api/recordings/{key}` | owner guest with `runs` | `key` path · str`duck` query · str | read |
| DELETE | `/api/recordings/{key}` | owner guest with `runs` | `key` path · str`duck` query · str | remove |
| GET | `/api/runs` | owner guest with `runs` | `offset` query · int = `0``duck` query · str`outcome` query · str`q` query · str | runs |
| GET | `/api/runs/export` | owner guest with `runs` | `id` query · str`duck` query · str`outcome` query · str`q` query · str | export |
| GET | `/api/runs/hub` | owner guest with `runs` | — | status |
| POST | `/api/runs/hub` | owner guest with `runs` | body `Destination`: `repo`, `count`, `token`, `create`, `public`, `id`, `duck`, `outcome`, `q` | upload |
| POST | `/api/runs/settings` | owner guest with `runs` | body `Options`: `enabled`, `camera`, `audio`, `text` | change |
| GET | `/api/runs/{key}` | owner guest with `runs` | `key` path · str | read |
| POST | `/api/runs/{key}` | owner guest with `runs` | `key` path · strbody `Review`: `task`, `outcome`, `note` | review |
| DELETE | `/api/runs/{key}` | owner guest with `runs` | `key` path · str | remove |
| GET | `/api/runs/{key}/camera/{i}` | owner guest with `runs` | `key` path · str`i` path · int | image |
| GET | `/api/runs/{key}/sound` | owner guest with `runs` | `key` path · str | sound |
| GET | `/api/runs/{key}/video` | owner guest with `runs` | `key` path · str | video |
| GET | `/api/sounds/{name}/{variant}` | owner guest | `name` path · str`variant` path · int | voice_sound |
| GET | `/api/state` | owner | `duck` query · str | telemetry |
| GET | `/api/telemetry` | owner | `duck` query · str | telemetry |

## WebSockets

Upgrades need the exact public Origin, like browser writes.

| Method | Path | Who | Takes | Source |
| --- | --- | --- | --- | --- |
| WS | `/ws` | owner guest | — | socket |
| WS | `/ws/duck-audio/{slug}` | duck key | `slug` path · str | audio |
| WS | `/ws/duck-road/{slug}` | handler | `slug` path · str | way |
| WS | `/ws/duck-wifi/{slug}` | handler | `slug` path · str | wifi |
| WS | `/ws/thinker` | owner guest | — | thinker_socket |
| WS | `/ws/video` | owner guest | — | camera_socket |
| WS | `/ws/voice` | owner guest | — | voice_socket |

## App shell

The page, its icons and its built assets. Only Host and Origin are checked.

| Method | Path | Who | Takes | Source |
| --- | --- | --- | --- | --- |
| GET | `/` | public | — | index |
| GET | `/app-icon-{size}.png` | public | `size` path · int | launcher_icon |
| GET | `/assets/{file}` | public | `file` path | StaticFiles |
| GET | `/duck.bin` | public | — | model |
| GET | `/favicon.svg` | public | — | icon |
| GET | `/manifest.webmanifest` | public | — | manifest |
