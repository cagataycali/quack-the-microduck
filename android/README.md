# Quack for Android and Wear OS

<img src="../docs/media/quack-icon.svg" width="96" alt="The Quack icon: a pixel robot duck on green">

The remote for a flock of small walking robot ducks, for Android phones, tablets and watches: see what a duck sees, drive it, talk to it, and stop it from anywhere. It connects to your own [Quack dashboard](https://github.com/cagataycali/quack-the-microduck). There is no other server and no account.

**Just want the app?** [Download it](../docs/android-app.md#get-it). No robot and no dashboard? Choose **Try the demo flock** on the first screen.

## Build

You need JDK 21 and the Android SDK (platform 37.2), on a Mac or Linux. Gradle fetches everything else.

```sh
scripts/build.sh app        # the app is then in app/build/outputs/apk/debug/
```

`scripts/env.sh` finds Java and the SDK in their usual places on a Mac. Elsewhere, set `JAVA_HOME` and `ANDROID_HOME`. Android Studio opens this folder too.

| Command | What it does |
|---|---|
| `scripts/build.sh [app\|wear\|release]` | Builds the app and the watch app, or one of them, and prints only errors |
| `scripts/kit.sh [filter]` | Tests the part without screens on this computer, against a dashboard of its own with a simulated duck |
| `scripts/kit_voice.sh` | Tests whole voice calls and live sessions against a private dashboard with pretend speech. It costs nothing |
| `scripts/taps.sh [Class[#test]]` | Touches the app in an emulator like fingers would, and checks on the dashboard what really happened. `scripts/taps.sh unit` runs the app's tests that need no phone |
| `scripts/shot.sh <screen[,screen…]> [folder]` | Pictures of screens from an emulator without a window. `DARK=1`, `FONT=2.0`, `SIZE=tablet`, `landscape`, `new` (Android 17), `old` (Android 10) or `watch` |
| `scripts/readme_shots.sh` | Takes the pictures of the README and the guide again, from the demo flock |
| `scripts/sim.sh <port>` | Starts a private local dashboard with a simulated duck and says where its key is. `scripts/sim.sh <port> stop` ends it |
| `scripts/emu.sh` | The pool of emulators behind these, also for work by hand: `run`, `start`, `stop`, `list`, `down` |
| `scripts/icon.py` | Draws the launcher icon and the notification's small duck from the pixels in `PixelDuck.kt` |
| `scripts/release.sh [publish]` | Builds, signs and checks what people download, and puts it on GitHub |

The tests and `sim.sh` start the dashboard from this repository, so run `make install` in its main folder once. The emulators run on a Mac with Apple silicon and need the system images `android-36;google_apis`, `android-37.0;google_apis`, `android-29;google_apis` and `android-36;android-wear-signed`, all `arm64-v8a`. GitHub runs `kit.sh` and builds both apps for every change in `app/` and here.

## Pair a phone

1. On your dashboard, open **Settings → Phones**, type a name for the phone and choose **Pair a phone**.
2. In the app, choose **Scan the dashboard's code** and hold the phone in front of it.
3. Without a camera, use **Copy link** on the dashboard and **Use a pairing link** in the app.

No phone can reach a dashboard on your computer (`make start` or `scripts/sim.sh`). A debug build opens it with its key, which `shot.sh` reads from the folder of `sim.sh`:

```sh
scripts/sim.sh 8123
DASHBOARD=http://127.0.0.1:8123 scripts/shot.sh drive
```

## How it is organised

| Folder | Holds |
|---|---|
| `kit` | Everything without a screen, in plain Kotlin: the dashboard's API and live link, ducks, driving, pairing, voice and the demo flock, with the tests. It is the iPhone app's `QuackKit`, file by file |
| `look` | Compiled into both apps: colours, the font, the pixel duck and small parts |
| `app` | The app for phones and tablets, one package for each part. `app/AppModel.kt` is what the screens share |
| `wear` | The watch app, its tile and its complications |
| `docs` | [Design](docs/DESIGN.md) and the [text of the release](docs/release-notes.md) |

Both apps speak the same [API](../ios/docs/API.md) and use the same words as the [iPhone app](../ios/README.md). A feature that one of them gets belongs into the other as well.

**No Google services.** Only the link to a watch uses Google Play services, because Android has no other. Everything else has to work on a phone without them. The app has no analytics, and it contacts nobody but the dashboard and, for the films of moves, Hugging Face.

## Make a release

1. Raise `quack.version` and `quack.build` in `gradle.properties`, write `docs/release-notes.md`, and get both onto `main`.
2. Run `scripts/release.sh`. It leaves `Quack.apk`, `Quack-watch.apk` and `SHA256SUMS.txt` in `build/release`, after checking their name, version, signature and alignment.
3. Try both on real devices, over the version before. Then run `scripts/release.sh publish`.

The names of the files never change, so the download links always lead to the newest version. `QUACK_SIGNING` names a file with the signing key, which is not in the repository. Every version needs the same key, or people have to remove the app before they can install the new one. The [guide](../docs/android-app.md#check-the-file) shows its fingerprint.

The privacy policy is in the app and on the website. Change `docs/android-privacy.md` in the main folder and copy it over `app/src/main/assets/privacy-policy.md`; a test compares them.

## Stay safe

A real duck walks. Keep it on a clear, level floor, never on a table, and keep an eye on it. **Stop** ends walking, trips, games and combos; a single move that already runs plays to its end. It needs a connection and does not switch the motors off. The robot's own software has the final say on every command.

## Credits and licences

The code of the app is under the [MIT licence](../LICENSE), like the rest of this repository. Quack is an independent project. It is not made, endorsed or supported by Google or by [Pollen Robotics](https://www.pollen-robotics.com), the maker of MicroDuck.

The duck's 3D shape (`../ios/Quack/duck.bin`, which the build copies) and the pixel duck, and with it the app icon, are adapted from Pollen Robotics' [MicroDuck RL](https://github.com/pollen-robotics/microduck_rl) meshes. They are shared under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/): **not for commercial use**. The [credits](../licenses/README.md#the-android-app) list the libraries and the font in the app.
