# The dashboard, as the app sees it

The source of truth is `../app` (server) and `../frontend/src` (how the web client behaves). Read them; never change them. `QuackKit` already speaks everything below, so use its types and add what is missing there.

## Reach and identity
- Pairing: the QR code under the dashboard's Settings → Phones holds `quack://pair?url=<origin>&code=<code>`: five minutes, one use. `API.pair` trades it for this phone's key.
- Every request and socket then carries `Authorization: Bearer <key>`. HTTP 401 or socket close code 4401: the owner removed this phone. 403 on `/api/phones` and passkeys: a phone key may not do that.
- A local dashboard (`scripts/sim.sh <port>`) wants a key too. The script enters one as a phone and names the file with it; a debug build and the tests use that. The owner token opens no socket without an Origin header. An empty token sends an Origin header instead, and only pairing does that.

## `/ws`: the live link (`Flock`)
- In: `flock` (who the ducks are), `state` about 15 times a second (how they are), `grid` (the map), `chips` (what the agents suggest), `ack` / `error` for a command id.
- `chips`: `{"all": [chip], "ducks": {"<id>": [chip]}}` with `chip = {"label", "say"}`. It comes once before the first `state`, and again after every change; each one replaces everything before it. With exactly one duck chosen show `ducks[id]`, else, and when that is empty, `all`; when that is empty too, the app's own. An older dashboard never sends it. A tap sends `say` to the chat like typed words, nothing more. `DELETE /api/chips?duck=<id>` clears that duck's and the flock's, without `duck` only the flock's. The dashboard takes a used one away and lets all of them go stale after half an hour. Without a model the words `suggest Battery? | Go home = Walk back to your charger` set some without a model. See `Chips.swift` and `app/suggest.py`.
- Out: `select` (detailed telemetry only comes when exactly one duck is selected), `watch` (`map depth pad updates diagnostics imu`; use `flock.watch("my screen", .map)` and nil when it closes) and commands.
- Commands name an epoch and a stamp per duck, taken from the newest state. A command older than 1.5 s, or a drive packet older than 0.45 s, is refused. `Flock.send` and `Drive` do this for you.
- A command over 4 KiB, such as a combo of 200 steps, gets an `error` that says so. More than five of those within 10 seconds close the socket.

| action | parameters | which ducks | notes |
|---|---|---|---|
| `arm` | `keep` bool | `canEnable` | use `flock.enable(keep:)`. A real duck needs a person's yes the first time |
| `drive` / `release` | `x y turn` −1…1, `speed` 0.03…0.4, `camera` | `canWalk` | use `Drive`. +x forward, +y left, +turn left |
| `head` | `yaw pitch roll neck` degrees | `free` | ranges in `settings.reach.head`. +yaw left, +pitch down |
| `aim` | `x y` −1…1 in the camera picture, `aspect` width/height | `free` | looks at a point of the picture; at most one per 0.15 s |
| `pose` | `height` mm, `roll pitch` degrees | `free` | `settings.reach.body` |
| `mouth` | `level` 0…1, or `points` `[[seconds, 0…1], …]` | `free` | with `points` a motion that runs beside everything else and stays at its last point. Goes during a move too. Once open, the beak stays open until something shuts it, or Stop |
| `express` | `name` from `duck.expressions` | `free` | `settings.withPosture` ones also sit it down: ask first |
| `sound` | `name` from `settings.sounds`, `on` for a held `wheee` | `ready` | |
| `light` | `on`, `name` colour from `settings.lights`, `level` 0…1 | `ready` | |
| `volume` | `level` 0…1 | `ready` | |
| `photo` | | `free`, real | takes a picture on the duck |
| `play` | `name` (`ball laser solo theremin follow`), `on`, `alone` | `ready` | `{on: false}` ends games, also when not ready. The walking ones need a clear floor: ask first |
| `seat` | `name`: `sit` or `stand` | `ready` | `duck.seat` says which it is now; nil = cannot |
| `move` | `name` from `duck.moves` | knows it | `trusted == false`: it fell in its rehearsal, ask first. `tipped`: it lay down on the way and got up again |
| `combo` | `steps`: words such as `walk forward 1`, `turn left 90 degrees`, `look down`, `sit`, `wait 1`, any expression, move or sound | `ready` | runs one after another; progress in `control.combo` |
| `stop` | | all | use `flock.halt()` / `model.stopAll()` |

`Duck.ready / canWalk / free / canEnable / mood / performing` hold the dashboard's own rules. `control.blocked` is the reason in words; `control.pauseReason` says who stopped it.

**Who may drive.** Everyone who is signed in, and the newest press counts. Nobody holds a duck for themselves: `busy` is always false and `holder` null. `paused` means that motion is switched off for everybody, which only the owner's `release: true` does, and `arm` switches it on again. Stop leaves it on and raises `epoch`. `by` names somebody else who moves the duck now, and `next` lists what waits. A dashboard from before 23 December 2026 still gives one connection the controls, which the apps also understand.

## Other sockets
- `/ws/video?duck=<id>`: send the text `next`, receive one JPEG, repeat. Closes with 1013 when there is no fresh frame. Send `tags` instead of `next` to get a JSON text before each JPEG: `{frame_time, frame_age_ms, wait_ms, unavailable, apriltags}`. `apriltags` is null or `{size: [w, h], tags: [{id, name, corners_px, center_px, axes_px, distance_m}], issue, lens_corrected, lane}` in pixels of exactly that JPEG. `name`, `axes_px` and `distance_m` can be null. A dashboard from before AprilTags closes with 1008: go on with `next`. The server waits up to 5 s for a new picture, because a duck can be on a phone's hotspot, so wait longer than that before connecting again.
- `/ws/voice`: send `flock.peer` as text. Receive JSON `ready {input, output, barge}` (sample rates), `reply`, `flush` (drop unplayed sound), `transcript {role: user|reply, id, text, final}`, `tool {name, ok, text}`, `end {text}`, and binary PCM16 mono at `output` Hz. Send binary PCM16 mono at `input` Hz in frames of at most 4096 bytes, and `{"type":"barge","dropped_ms":n}` when the person talks over the reply. See `voice.ts` and `media.ts` (`EchoGuard`).
- `/ws/thinker`: the live Thinker session. First text `{"peer","duck","epoch","seconds":4|6|15|30|60}`, then `ready {fps, rate, seconds, chunk_bytes, jpeg_bytes, microphone: duck|browser}`. Then `fps` packets a second: 4 bytes big-endian length, PCM16 at `rate` for 1/fps s, and for a **simulated** duck also a JPEG of the phone's camera. Split into messages of `chunk_bytes`. Answer `confirm {id}` with that id as text. Also `thinking {turn}`, `reaction {expression, message, …}`, `retry {seconds}`, `stale`, `end {text}`. See `interaction.ts` and `app/live_thinker.py`.

## HTTP
See `API.swift`; every endpoint is there: control, chat (`ask` streams), agents, notes, settings, ducks, friends, moves, runs, recordings and care (`firmware` calls the robot's own software by name; the list is `CALLS` in `app/firmware.py`, and `frontend/src/care/*.tsx` shows how each is used).

A duck's state has more parts that older dashboards do not send:
- `found`: `{words, state: looking|ok|unavailable, boxes: [{label, box: [x0, y0, x1, y1]}], age_ms, moved}` while Locate Anything looks through its camera. Boxes are shares of the picture. `moved` means that the duck has walked since, so they no longer fit. `PUT /api/look/<duck>` with `{words: [...]}` says what to look for, an empty list means everything.
- `beak`: `{open, holds}`, how far open it really is (0…1), and whether the shut beak has something between its halves: null while it is not shut. The whole of it is null for a duck that is offline.
- `scanned`: the last NFC tag somebody held to its head or that is in its beak: `{uid, place: head|beak, kind: text|empty|unreadable|robot, records: [{type, value}], at}`, or null. `at` is in seconds since 1970. The dashboard's agent answers `text`, `empty` and `unreadable` ones at the head by itself, in the chat, when `agent_tags` in the settings is on.
- `depth.seen.at` (with `watch: ["depth"]`): for each of the `rows × cols` distances in `mm`, in the same order, where the zone is in the camera picture: `[x, y]` as shares of its width and height from the top left, or null when it is outside the picture or has no distance. The whole of `at` is null for a simulated duck and on older dashboards. Draw a dot there: the nearer, the larger and brighter, `nearness = 1 − clamp((mm − 80) / 2400, 0, 1)^0.6`, and write the distance at the nearest one. See `frontend/src/Lidar.tsx`.
- `away`: the duck is on another Wi-Fi and is reached over the internet. Its answers take longer, and its local address is of no use.

A message to the agents names a tag as `Sock basket (tag 198)`, or `tag 7` without a name. Both apps and the web page write it that way.

Run samples can include an optional `apriltags` reading for the image at `image_t`. It is null in the demo and absent in older runs.

## Costs
On a real dashboard, chat, voice and the Thinker use the owner's paid model keys. Never point a test at anything but `scripts/sim.sh` or the demo flock: a dashboard from that script has no model key.
