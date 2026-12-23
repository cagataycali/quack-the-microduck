# Drive your duck

Hold the controls, take your MicroDuck for a walk, and see what it sees.

**Hold W, and it walks. Let go, and it stops.** Open **Drive** in [the demo](quickstart.md) or on your dashboard. A real duck waits until you press **Enable controls**. [Stay safe](quickstart.md#stay-safe) first.

::clip controls | **Drive** opens the panel. Hold an arrow to walk, drag a slider to turn the head, tap an expression. || **Drive** opens the controls. Hold an arrow, and it walks. Let go, and it stops.

## Keys and gamepad

| Input | What it does |
| --- | --- |
| <kbd>W</kbd> <kbd>S</kbd>, <kbd>A</kbd> <kbd>D</kbd>, <kbd>Q</kbd> <kbd>E</kbd> | Walk, step sideways and turn while **Drive**, **Teach** or **Roam** is open. On a phone, touch and hold the arrows. |
| Gamepad sticks | The left stick walks and the right stick turns. Center them before moving again after typing. |
| <kbd>Space</kbd>, or <kbd>B</kbd> on a gamepad | **Stop**. <kbd>B</kbd> works even when the panel is hidden. Space works outside text fields and focused controls. |
| <kbd>⌘ K</kbd> or <kbd>Ctrl K</kbd> | **Jump to** a duck, a control or a tool. Use <kbd>↑</kbd> and <kbd>↓</kbd> to choose and <kbd>Enter</kbd> to open. On a phone, tap the magnifying glass. |
| <kbd>/</kbd> | Open **Talk**. <kbd>Enter</kbd> sends and <kbd>Shift Enter</kbd> starts a new line. |
| <kbd>Esc</kbd> | Hide the panel or close search. |

The duck also stops walking when you type in a field, open Talk or hide the panel.

## What you look at

**3D** shows the duck as it stands now. Drag to orbit, pinch or scroll to zoom. The other views show what the duck itself knows.

| View | What it shows |
| --- | --- |
| **Camera** | What a real duck sees. A simulated duck shows a practice room from its head. Click on something and the duck looks at it. |
| **Map** | The duck's own floor map. Click it to send the duck somewhere. |
| **Depth** | The distance sensor, 8 by 8 values in centimetres. |

## Find your way around

**Drive**, [**Talk**](agents.md), [**Teach**](moves.md) and [**Roam**](roam.md) stand at the top of the dashboard, and at the bottom of the screen on a phone. They lead to everything a duck does. The rest is around them.

| Button | What it is for |
| --- | --- |
| **Add a duck** | A second duck, or a tenth. Tick the ones that follow the controls. See [Ducks and friends](flock.md). |
| **Care** (the heart) | Health and lifetime. For a real duck also power, Wi-Fi, updates, photos, tags and logs. See [Care](robot.md#care). |
| **Get up** | At the top of the panel when a real duck has fallen or not started. One press hands it to its standing policy. |
| **Agents** | Voice, Telegram, the Thinker and what they remember. See [Talk to your duck](agents.md). |
| **[Runs](dataset.md)** | Everything the ducks did, to watch again, rate and share. |
| **Arena** | Four ducks in one physics scene. See [Team arena](arena.md). |
| **Settings** | Your ducks, the model, phones and passkeys, the theme and the activity log. |

The dashboard works in the browser of your phone. The app for [iPhone](ios-app.md) and [Android](android-app.md) adds sticks, widgets, a floating camera window, a Stop on the locked phone and an app for your watch.

## Watch and record

<picture><source media="(max-width: 45em)" srcset="screens/telemetry-phone.png"><img src="screens/telemetry.png" width="1440" alt="Telemetry for one duck: battery, control loop, temperatures, requested and applied speeds, and joint angles"></picture>

**Telemetry** opens from the readings on the stage: temperatures, motion, target and measured joint angles, and what the servos draw when the duck reports it.

- **PiP** keeps status, battery, speed and temperature in view while you do something else. Some browsers open a separate window with **Stop**; others pin the readings in the dashboard.
- **Record**, under Telemetry, saves up to ten minutes of movement to replay in 3D.
- **[Runs](dataset.md)** are recorded by themselves whenever a duck does something, with all sensors, and with a real duck's camera and microphone.

A simulated duck's readings are generated. A real duck's never are.

## Stop

**Stop** brings the walking speed of every duck to zero and ends trips, games and combos. A real duck enabled with **Keep controls on until I press Release** stays ready for you and the agent; otherwise Stop pauses its controls. **Release** in the “In control” bar turns them off.

> [!WARNING]
> Stop cannot turn the motors off, cancel a running physical skill or override another controller.
