# Quack for iPhone, iPad and Apple Watch

<img src="AppStore/icon/icon-1024.png" width="120" alt="The Quack icon: a pixel robot duck on green">

The remote for a flock of small walking robot ducks: see what a duck sees, drive it, talk to it, and stop it from anywhere. It connects to your own [Quack dashboard](https://github.com/cagataycali/quack-the-microduck). There is no other server and no account.

No robot and no dashboard? Choose **Try the demo flock** on the first screen.

## Build

You need Xcode 27.3 and, for a phone, iOS 26 or later (watchOS 26 for the watch). There are no packages to download.

```sh
open Quack.xcodeproj        # choose the Quack scheme and run
```

To run it on your own phone, set your team and a bundle id of your own in `Config/Quack.xcconfig`. Every other name follows from these two.

From the command line:

| Command | What it does |
|---|---|
| `scripts/build.sh` | Builds the app, widgets, watch app and its complications for the simulator, and prints only errors |
| `scripts/kit.sh [filter]` | Tests the package on the Mac, against a dashboard of its own with a simulated duck |
| `scripts/shot.sh duck,drive [folder]` | Takes pictures of screens. `DARK=1` for dark mode, `SIZE=accessibility-large` for big text |
| `scripts/sim.sh <port>` | Starts a private local dashboard with a simulated duck and says where its key is. `scripts/sim.sh <port> stop` ends it |
| `scripts/store_shots.sh [iphone\|ipad]` | Takes the App Store pictures from the demo flock |
| `scripts/phone.sh`, `scripts/archive.sh` | Install on a connected iPhone, and make the build for TestFlight |

The tests and `sim.sh` start the dashboard from this repository, so run `make install` in its main folder once.

## Pair a phone

1. On your dashboard, open **Settings → Phones**, type a name for the phone and choose **Pair a phone**.
2. In the app, choose **Scan the dashboard's code** and hold the phone in front of it. The iPhone's own camera app works too.
3. Without a camera, use **Copy link** on the dashboard and **Use a pairing link** in the app.

A code works once, within five minutes. The phone then keeps a key of its own in the keychain. **Remove** on the dashboard ends it at once. No phone can reach a dashboard on your computer (`make start` or `scripts/sim.sh`). A debug build in the simulator opens it with its key:

```sh
scripts/sim.sh 8123      # names the file with the key
scripts/shot.sh drive shots -- -demo NO -dashboard http://127.0.0.1:8123 -token "$(cat <file>)"
```

## How it is organised

| Folder | Holds |
|---|---|
| `Packages/QuackKit` | Everything without a screen: the dashboard's API and live link, ducks, driving, pairing, voice and the demo flock, with the tests |
| `Shared` | Compiled into all four targets: colours, the pixel duck, small parts, Siri's actions, the privacy manifest |
| `Quack` | The app, one folder for each part. `App/AppModel.swift` is what the screens share |
| `QuackWidgets`, `QuackWatch`, `QuackWatchWidgets` | Widgets, controls and Live Activity; the watch app; its complications |
| `Config` | Names, team, version, permissions |
| `AppStore` | Store texts, review notes, privacy answers, the icon's source and the screenshot frames |
| `docs` | [Design](docs/DESIGN.md), [the dashboard's API](docs/API.md), [Siri](docs/SIRI.md) |

The icon is drawn from the same pixels as the duck in the app. After changing `Shared/Theme/PixelDuck.swift`, run `swift AppStore/icon/make.swift`.

## Stay safe

A real duck walks. Keep it on a clear, level floor, never on a table, and keep an eye on it. **Stop** ends walking, trips, games and combos; a single move that already runs plays to its end. It needs a connection and does not switch the motors off. The robot's own software has the final say on every command.

## Credits and licences

The code of the app is under the [MIT licence](../LICENSE), like the rest of this repository. Quack is an independent project. It is not made, endorsed or supported by [Pollen Robotics](https://www.pollen-robotics.com), the maker of MicroDuck.

The duck's 3D shape (`Quack/duck.bin`) and the pixel duck, and with it the app icon, are adapted from Pollen Robotics' [MicroDuck RL](https://github.com/pollen-robotics/microduck_rl) meshes. They are shared under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/): **not for commercial use**. The dashboard's [credits](https://github.com/cagataycali/quack-the-microduck/blob/main/licenses/README.md) have the details.
