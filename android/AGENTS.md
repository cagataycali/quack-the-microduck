# Quack for Android and Wear OS

Read [../AGENTS.md](../AGENTS.md) first, then "What both apps share" in [../ios/AGENTS.md](../ios/AGENTS.md): driving, Stop, keys, privacy, texts and the demo flock work the same here. This page has only what is different. [README.md](README.md) lists every script, [docs/DESIGN.md](docs/DESIGN.md) says how it should feel.

## Map

| Module | Holds |
| --- | --- |
| `kit` | Everything without a screen, in plain Kotlin without Android classes: API, `Flock`, `Drive`, `Consent`, pairing, voice, demo flock. It is `QuackKit`, file by file |
| `look` | Colours, font, pixel duck and small parts, for phone and watch |
| `app` | Phone and tablet. `app/AppModel.kt` is what the screens share, `system/` has notifications, widgets, tiles and commands from other apps |
| `wear` | The watch, with an APK of its own and the same application id |

`QuackApp.kt` hands `kit` what it needs from Android: clock, vault, network, decoder. Nothing connects there.

## What is different here

- **Everything from outside is an `Order`** (`kit/…/Order.kt`): shortcuts, tiles, widgets, watch, Tasker. A new kind needs `isFree`, `stirs`, `question` and `patience`. An order is never retried.
- **Names for other apps never change** (`Outside.kt`). The switch for them is off by default, and a real duck needs one more permission.
- **No Google Play services in the phone app**, except for the optional link to a watch. Add no library that needs them, and none that counts people.
- Plain HTTP is allowed by the manifest, because a dashboard at home may use it. Only `Transport.kt` refuses to send a key to a public address without encryption. Keep that check.
- The key is encrypted with the Android Keystore (`KeystoreVault`), and nothing is in the backup. To a watch it goes only in a message to one that is near, never in a synced item.
- A phone call that rings or begins ends driving (`DriveHands.kt`).
- Any app may start an activity, so debug arguments (`Args.kt`) work only in debug builds.
- Names of enum values are lower case, to match Swift.

## Check your work

```sh
scripts/kit.sh [filter]        # everything without a screen, against a dashboard of its own
scripts/build.sh [app|wear|release]
scripts/taps.sh unit           # the app's tests without an emulator
scripts/taps.sh [Class[#test]] # an emulator, touched like a finger would. SIZE=old or tablet
scripts/wear_taps.sh           # the watch
scripts/shot.sh drive out      # pictures. DARK=1, FONT=2.0, SIZE=landscape or tablet
```

GitHub runs `kit.sh` and an unsigned release build. It runs neither `taps.sh` nor the watch's tests, so letting go of the stick is only checked when you do it.

The scripts share a small pool of emulators and wait for a free one. Use them instead of starting your own.

## Releases

Raise `quack.version` and `quack.build` in `gradle.properties`, write `docs/release-notes.md`, then the owner runs `scripts/release.sh publish`. The signing key lies outside the repository and stays the same for ever: with another one people would have to remove the app before they can update. The release on GitHub has to be marked as the latest, because the download links go there.
