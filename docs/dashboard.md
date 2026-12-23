# Drive your duck

Hold the controls, take your MicroDuck for a walk, and see what it sees.

**Hold W, and it walks. Let go, and it stops.** Open **Drive** in [the demo](quickstart.md) or on your dashboard. A real duck waits until you press **Enable controls**. [Stay safe](quickstart.md#stay-safe) first.

::clip controls | **Drive** opens the panel. Hold an arrow to walk, turn the head, tap an expression. || **Drive** opens the controls. Push the stick, and it walks. Let go, and it stops.

## Keys and gamepad

| Input | What it does |
| --- | --- |
| <kbd>W</kbd> <kbd>S</kbd>, <kbd>A</kbd> <kbd>D</kbd>, <kbd>Q</kbd> <kbd>E</kbd> | Walk, step sideways and turn while **Drive** is open. <kbd>↑</kbd> <kbd>↓</kbd> <kbd>←</kbd> <kbd>→</kbd> walk and turn too. On a phone, push the round stick with one thumb: up walks, to the side turns, and further out is faster. |
| Gamepad sticks | The left stick walks and the right stick turns, in **Drive**, **Teach** and **Roam**. Center them before moving again after typing. |
| <kbd>Space</kbd>, or <kbd>B</kbd> on a gamepad | **Stop**. Both work on every screen, whatever is open. In a text field <kbd>Space</kbd> writes a space, and when you move around with <kbd>Tab</kbd> it presses the focused button. |
| <kbd>⌘ K</kbd> or <kbd>Ctrl K</kbd> | Open the **Menu** and search it for a duck, a control or a tool. Use <kbd>↑</kbd> and <kbd>↓</kbd> to choose and <kbd>Enter</kbd> to open. |
| <kbd>/</kbd> | Open **Talk**. <kbd>Enter</kbd> sends and <kbd>Shift Enter</kbd> starts a new line. |
| <kbd>Esc</kbd> | Close the panel or the menu. In a page inside a dialog it goes back one step. |

The duck also stops walking when you type in a field, open Talk or hide the panel, when a second finger touches the screen, and when the connection or the page goes away. Turn a phone on its side to drive with the whole picture in view.

## What you look at

**3D** shows the duck as it stands now. Drag to orbit, pinch or scroll to zoom. The other views show what the duck itself knows.

| View | What it shows |
| --- | --- |
| **Camera** | What a real duck sees. A simulated duck shows a practice room from its head. Click on something and the duck looks at it. The buttons in the corner save a photo or a clip from a real duck. |
| **Map** | The duck's own floor map. Press a spot or a place to send the duck there. |
| **Depth**, a button in the camera view | The distance sensor, 8 by 8 values in centimetres. |

## Find your way around

**Drive**, [**Talk**](agents.md), [**Teach**](moves.md) and [**Roam**](roam.md) stand at the top of the dashboard, and at the bottom of the screen on a phone. They lead to everything a duck does, and all open in the same panel: beside the picture on a computer, over its lower part on a phone, where you drag it up for more room.

The duck's name at the top left has its battery and what it is doing beside it. Press it for everything about that duck: **Care**, its settings, **Details** and your other ducks. Everything else is in the **Menu**. The first visit offers a short welcome, and the menu has it again.

| Where | What it is for |
| --- | --- |
| **Add a duck**, under the duck's name | A second duck, or a tenth. Open one, or **All ducks**, and tick the ones that follow the controls. See [Ducks and friends](flock.md). |
| **Care**, under the duck's name | Health and lifetime. For a real duck also power, Wi-Fi, updates, photos, tags and logs. See [Care](robot.md#care). |
| **Get up** | At the top of the panel when a real duck has fallen or not started. One press hands it to its standing policy. |
| **Agents**, in the menu | Voice, Telegram, the Thinker and what they remember. See [Talk to your duck](agents.md). |
| **[Runs](dataset.md)**, in the menu | Everything the ducks did, to watch again, rate and share. |
| **Team arena**, in the menu | Four ducks in one physics scene. See [Team arena](arena.md). |
| **Settings**, in the menu | Your ducks, phones, friends and AI apps, passkeys, the agent, sounds, the theme, what agents may do, and the activity log. |

The dashboard works in the browser of your phone. The app for [iPhone](ios-app.md) and [Android](android-app.md) adds widgets, a floating camera window, a Stop on the locked phone and an app for your watch.

## Watch and record

<picture><source media="(max-width: 45em)" srcset="screens/telemetry-phone.png"><img src="screens/telemetry.png" width="1440" alt="Telemetry for one duck: battery, control loop, temperatures, requested and applied speeds, and joint angles"></picture>

The picture shows how the duck's body is doing: its warmest motor, its board, and how often per second it corrects its balance (**Loop**, 50 is normal). A motor turns amber from 60 °C, ten degrees before it switches itself off, and the board when it slows down to cool off. Let the duck sit for a while then.

Press the duck's name and open **Details** for all readings: temperatures, motion, target and measured joint angles, and what the servos draw when the duck reports it.

- **Keep in a small window** keeps status, battery, speed and temperature in view while you do something else. Some browsers open a separate window with **Stop**; others pin the readings in the dashboard.
- **Record**, further down in Details, saves up to ten minutes of movement to replay in 3D.
- **[Runs](dataset.md)** are recorded by themselves whenever a duck does something, with all sensors, and with a real duck's camera and microphone.

A simulated duck's readings are generated. A real duck's never are.

## Stop

**Stop** brings the walking speed of every duck to zero and ends trips, games and combos. A real duck enabled with **Keep controls on until I press Release** stays ready for you and the agent; otherwise Stop pauses its controls. **Release** at the top of the panel turns them off.

On a phone, **Stop** stays at the same place on every page and in every dialog, and it acts the moment your finger comes down, also with a palm on the glass. While the duck can hear you, a microphone sign with **End** stays in sight.

> [!WARNING]
> Stop cannot turn the motors off, cancel a running physical skill or override another controller.
