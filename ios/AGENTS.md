# Quack for iPhone, iPad and Apple Watch

Read [../AGENTS.md](../AGENTS.md) first. The Android app is the same product, so most of this holds for both. [../android/AGENTS.md](../android/AGENTS.md) has what is different there.

SwiftUI app for iPhone, iPad and Apple Watch that controls robot ducks through the owner's own dashboard (`..`). iOS 26 / watchOS 26, Xcode 27.3, no third-party packages, no server of its own.

## Read first
`docs/DESIGN.md` (what and how it should feel), `docs/API.md` (the dashboard), then `Packages/QuackKit/Sources/QuackKit` (all of it, it is short).

## Map
- `Packages/QuackKit`: models, `API` (HTTP), `Flock` (the live link and state), `Drive`, `Remote` (one-shot commands for Siri, widgets, watch), `Glance` (small state for widgets), `Vault` (keychain and App Group), `Demo*` (the pretend dashboard). No UI. Tested on the Mac with `scripts/kit.sh`.
- `Shared/`: compiled into all four targets. Keep it extension-safe and watchOS-safe. `Theme`, small parts, App Intents, the Live Activity's attributes.
- `Quack/`: the app. `App/AppModel.swift` is the shared state (`model.send`, `model.attempt`, `model.say`, `model.go`), `App/RootView.swift` the tabs and the Stop bar.
- `QuackWidgets/`, `QuackWatch/`, `QuackWatchWidgets/`.
- `Config/Quack.xcconfig`: bundle id, team, version. Everything else follows `QUACK_BUNDLE`; never write the bundle id or App Group out in code (`Vault.group`).
- The project uses synchronized folders: new files are picked up by themselves. Do not edit `project.pbxproj`.

## Rules
- Comments say why, not what. Plain words. No motion names, durations or poses in the code: they come from the dashboard.
- Files stay short and focused. Reuse the shared parts; do not make a second button style, camera view or duck picker.
- Views read small pieces of `Flock`, because `live` changes 15 times a second. Never decode or draw heavy things in `body`.
- Every command goes through `model.send` / `Flock.send` / `Drive` / `Remote`, never a raw socket.
- Anything that walks a **real** duck by itself (games, wander, go there, untrusted moves) asks first.
- **The app must always work with the existing dashboard.** Everything that talks to it is tested against the real server code in `..`, started by `scripts/kit.sh` with a simulated duck. A fake may be added for what a simulated duck cannot do, but it never replaces that test. When the server and the app disagree, the server is right.
- Never contact the live dashboard, a real duck, or paid models from tests. Never print or log a token.

## What both apps share

- **Look for the twin before you change a file.** Types, layers and most tests have the same names in Swift and Kotlin. A feature that one app gets belongs into the other. If you cannot build both, say so.
- **State:** `Flock.live` changes 15 times a second. Screens read `calm`, which changes only when something visible does.
- **Outside the app:** Siri, widgets, tiles and watches use the open app's link if there is one, else a link of their own for some seconds. A walk that could not start at once is dropped, never retried: one that starts minutes late is worse than none.
- **Demo flock:** `DemoTransport` stands in for the network, so screens cannot tell. It contacts nobody. Every new route and answer needs its pretend version in both apps. `DemoShapeTests` compares them with the real server and is the test that fails first when an answer changes.

### Driving and Stop

- A packet goes out every 100 ms while something is held, or not at all. `release` goes to all ducks.
- After Stop, a refusal, a lost link, a changed epoch or a duck that newly appears among the driven ones the stick has to be at rest before it counts again. Without that, a thumb that still holds walks on.
- Finger up, covered view, another tab, a changed window, an app in the background: each ends driving. The pads use their own touch handling (`DrivePad`), because gesture recognisers do not promise an end.
- Stop goes over the open link, and over HTTP after 0.3 s or at once if the link fails. **Not both at once:** two Stops raise the epoch twice, and the late one undoes what a person did in between. It has a connection of its own, so that nothing slow is ahead of it.
- Stop asks nothing, needs no unlocked phone and no consent. A typed or spoken "stop" passes the question about AI services.
- `Steps.question` (`Risk.swift`, `Risk.kt`) decides what is asked before a **real** duck moves by itself. An unknown duck counts as real.

### Keys and privacy

- The key of a dashboard goes only to that dashboard: no redirect to another host, no plain HTTP outside the home network, not into a log, not into a backup. A watch gets it only while it is near.
- "The key cannot be read now" (before the first unlock) is not "there is no key". Never forget a pairing for it.
- Forgetting a dashboard removes the key, names, places, pictures and answers, at once and also from widgets.
- Nothing goes to an AI service before the person said yes, for each kind of thing and each service (`Consent`). New ones ask again.
- If you add a request, a store, a permission or a service, read both privacy policies and change them in the same commit. The policy exists in the app and in `../docs/`, and a test compares them. On iOS also `Shared/PrivacyInfo.xcprivacy`.

### Texts

They stand in the code, in English. The UI tests find buttons by them, so search before you reword. Use the duck's name, and "it". Never pretend: "The link to Pip broke. It stops by itself." Buttons are at least 44 points or 48 dp, and everything has to fit at twice the text size.

## Recipes

- **A route:** the server first. Then `docs/API.md`, `API.swift` and `API.kt` with defaults for missing fields, and the demo answer in both apps.
- **A command:** `model.send("name", …, to: \.free)` with the narrowest filter, the pretend ducks in `DemoControl`, and a question in `Steps` if it can walk or fall.
- **A screen:** a case in `Screen`, a line in `Quack/App/Screens.swift`. Stop stays in reach, in sheets too.
- **A tool of the agent:** usually nothing. `ToolCard` shows any tool.
- **A Siri action:** `Shared/Intents`, with an `authenticationPolicy`. At most ten App Shortcuts, and the app's name in every phrase. `SIRI_TOOLS` is off on purpose, see `docs/SIRI.md`.

## Traps

- **GitHub does not build this app.** A change in `../app/` can break it and stay green. Run `scripts/kit.sh`.
- `Quack/duck.bin` is a copy of `../frontend/public/duck.bin`, and Android builds with it. `demo.json` is in both apps.
- `kit.sh` splits the suites by name, and one that ran nothing fails.
- Debug arguments such as `-token` work only in debug builds. Keep it so.
- The icon is drawn from `PixelDuck.swift` by `AppStore/icon/make.swift`.
- `docs/API.md` is the contract of both apps. When it and `../app/` disagree, the server is right and the page is wrong.

## Check your work
- `scripts/kit.sh [filter]`: package tests, seconds.
- `scripts/build.sh`: all four targets; prints only errors. `scripts/build.sh watch`: the watch alone.
- `scripts/shot.sh <screen[,screen…]> [folder]`: screenshots in a simulator from a small shared pool. Look at them, light and `DARK=1`.
- `scripts/sim.sh <port>`: a private local dashboard with a simulated duck. It says where its key is. Use your own port and stop it at the end.
- `scripts/taps.sh [Class[/test]]`: the UI tests, after `build.sh`. They guard letting go of the stick when you leave the app. Nothing runs them but you.
- `scripts/kit_voice.sh`: calls and live sessions with pretend speech, free of charge.
- For your own phone, put your team and bundle id into `Config/Local.xcconfig`, which Git ignores. Only the owner uploads builds.
