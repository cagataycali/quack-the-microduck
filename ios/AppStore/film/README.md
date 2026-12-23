# Films of the app

Every film is made by scripts from the app in a simulator. A real finger event taps and drags; nothing is drawn or staged by hand, except the captions and the light dot that shows where the finger is.

```sh
scripts/build.sh                                   # the app
scripts/film.sh iphone film-duck film-drive …      # films the takes; the recordings stay in ~/Library/Caches/quack-build/film/iphone
LOOK=/tmp/look scripts/cut.sh preview-iphone       # cuts them, and puts one picture of every second into /tmp/look
```

`takes/*.txt` say what the finger does. `*.json` say how a film is cut. Neither needs a build when it changes.

## Takes

One line, one step. A `#` begins a comment.

| Step | What it does |
| --- | --- |
| `open <screen> [duck=Biscuit] [scenes=armed] [arguments]` | Starts the app with the demo flock on that screen. `duck=all` chooses all ducks, `duck=-` leaves what is chosen. Scenes are those of `-demoScene`. |
| `open fresh` | Starts the app as somebody finds it who just installed it |
| `wait 1.5` | Seconds |
| `find walk other Walk` | Looks for something on the screen and gives it a name. Kinds: `button`, `starts` (a button whose name starts so), `tab`, `image`, `text`, `field`, `cell`, `other`, `any`; `home:button` looks on the Home Screen. |
| `point kitchen 0.55 0.54` | Gives a place a name, in shares of the screen |
| `press walk [seconds]` | A tap, or a long one |
| `hand walk 0 \| walk*0,-0.3 0.4 & turn 1 \| …` | Fingers. Each stop is a place and the second when the finger is there; `*` moves the place by shares of its own width; `&` begins the next finger. |
| `begin …`, `finish` | The same, but the next steps already go on |
| `type words` | Types like a person |
| `take <name>`, `cut` | Starts and ends a recording |
| `mark <name>` | Writes down this moment, for the cut |
| `photo <name> [places where a finger is shown]` | A picture |
| `until <words>`, `gone <words>` | Waits until these words are on the screen, or no longer |
| `never <words>` | Breaks off when these words are on the screen, so that the take is played again |
| `home`, `swipe`, `turn sideways`, `turn upright`, `close` | The device |
| `dashboard` | Starts a local dashboard with simulated ducks, `scripts/sim.sh 8126` |
| `tree <name>` | Prints everything on the screen, to find names |

Look things up before `take`: a search makes the app stutter, and that is seen.

## Cuts

`size`, `bits` and `poster` (seconds) describe the file. With `full` the screen fills the film, as the App Store wants a preview; otherwise the device stands on green with the words beside it. `sound: false` leaves the sound track out, and `about` also writes the poster and the JSON file that the docs want.

A scene has a `take` (`iphone/drive`), `from` and `to` (marks, with `+0.5` for later), and a `title` and `text`. A scene without a take is a title. `touch: false` hides the finger. `speed`, `long`, `place`, `picture`, `beside`, `crop` and `cut` are explained in `cut.swift`. In `to`, `end` is the end of the recording, not a mark.

| Film | For |
| --- | --- |
| `review` | App Review. Not in git, because it is big. Its QR code is put in front by hand and never committed. |
| `preview-iphone` | The App Store's preview. Not in git either. |
| `ios-app` | The docs and the README: `scripts/cut.sh ios-app AppStore/film/docs/ios-app.mp4` |

## Rules

- Only the app itself is shown, and only invented ducks, rooms and addresses.
- No caption says that Stop ends a move. A real duck plays a move that already runs to its end.
- App previews: 15 to 30 seconds, 886 × 1920 (iPhone), 1200 × 1600 (iPad), H.264 with 10 to 12 Mbit/s, at most 30 frames a second, stereo AAC with 256 kbit/s, at most 500 MB.
