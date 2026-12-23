# Drive your duck

Take it for a walk, and see what it sees. Start [the demo](quickstart.md) or sign in to your deployed dashboard, then open **Drive**.

::clip controls | **Drive** opens the panel: hold an arrow to walk, drag a slider to turn the head, tap an expression.

A real duck moves only after you press **Enable controls** and confirm. Read [Stay safe](quickstart.md#stay-safe) before the first walk.

## Keys and gamepad

| Input | What it does |
| --- | --- |
| **W / S**, **A / D**, **Q / E** | Walk, step sideways and turn while **Drive**, **Teach** or **Roam** is open. On a phone, touch and hold the arrows. |
| Gamepad sticks | The left stick walks and the right stick turns. Center them before moving again after typing. |
| **Space**, or **B** on a gamepad | **Stop**. **B** works even when the panel is hidden. Space works outside text fields and focused controls. |
| **⌘ K** or **Ctrl K** | **Jump to** a duck, a control or a tool. Use ↑ and ↓ to choose and Enter to open. On a phone, tap the magnifying glass. |
| **/** | Open **Talk**. **Enter** sends and **Shift+Enter** starts a new line. |
| **Esc** | Hide the panel or close search. |

The duck stops walking when you let go, type in a field, open Talk or hide the panel.

## Find your way around

Four words lead to everything a duck does.

| Word | What is there |
| --- | --- |
| **Drive** | The drive pad, head, body, expressions, sounds and light. |
| **[Talk](agents.md)** | The conversation with your agents. They change the suggestions above the text field to what fits now. A tap sends the words as if you had typed them, and the cross takes them away. |
| **[Teach](moves.md)** | The moves your duck knows, combos, and **Find moves** for new ones. |
| **[Roam](roam.md)** | The map, games, and what the duck does by itself. |

On the stage you choose what you look at.

| View | What it shows |
| --- | --- |
| **3D** | The duck as it stands now. Drag to orbit, pinch or scroll to zoom. |
| **Camera** | What a real duck sees. A simulated duck shows a practice room from its head. Click on something and the duck looks at it. |
| **Map** | The duck's own floor map. Click it to send the duck somewhere. |
| **Depth** | The distance sensor, 8 by 8 values in centimetres. |

The rest is around it.

| Button | What it is for |
| --- | --- |
| **Add a duck** | A second duck, or a tenth. Tick the ones that follow the controls. See [Ducks and friends](flock.md). |
| **Care** (the heart) | Health and lifetime. For a real duck also power, Wi-Fi, updates, photos, tags and logs. See [Care](robot.md#care). |
| **Get up** | At the top of the panel when a real duck has fallen or not started. One press hands it to its standing policy. |
| **Agents** | Voice, Telegram, the Thinker and what they remember. See [Talk to your duck](agents.md). |
| **[Runs](dataset.md)** | Everything the ducks did, to watch again, rate and share. |
| **Arena** | Four ducks in one physics scene. See [Team arena](arena.md). |
| **Settings** | Your ducks, the model, phones and passkeys, the theme and the activity log. |

On a phone, the dashboard works in the browser. The app for [iPhone](ios-app.md) and [Android](android-app.md) adds sticks, widgets, a floating camera window, a Stop on the locked phone and an app for your watch.

## Watch and record

![Telemetry for one duck: battery, control loop, temperatures, requested and applied speeds, and joint angles](screens/telemetry.png)

- **Telemetry** opens from the readings on the stage: target and measured joint angles, motion and temperatures, and servo current and velocity when the duck reports them. In the flock view, expand any duck's readings without changing which ducks you control.
- **PiP** keeps status, battery, control rate, board temperature and speed in view. Browsers with Document Picture-in-Picture open a separate window with **Stop**; others pin the readings in the dashboard.
- **Record**, under Telemetry, saves up to ten minutes of movement to replay in 3D. A simulated duck's readings are generated; a real duck's never are.
- **[Runs](dataset.md)** are recorded by themselves whenever a duck does something, with all sensors, and with a real duck's camera and microphone.

## Stop

**Stop** zeros the drive velocity of every duck and ends trips, games and combos. A real duck enabled with **Keep controls on until I press Release** stays ready for you and the agent; otherwise Stop pauses its controls. **Release** in the “In control” bar turns them off.

Stop cannot turn the motors off, cancel a running physical skill or override another controller.
