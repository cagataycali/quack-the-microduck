# Quack for iOS: notes for Claude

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

## Check your work
- `scripts/kit.sh [filter]`: package tests, seconds.
- `scripts/build.sh`: all four targets; prints only errors. `scripts/build.sh watch`: the watch alone.
- `scripts/shot.sh <screen[,screen…]> [folder]`: screenshots in a simulator from a small shared pool. Look at them, light and `DARK=1`.
- `scripts/sim.sh <port>`: a private local dashboard with a simulated duck. Use your own port and stop it at the end.
