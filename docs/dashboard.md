# Use the dashboard

Run `make demo` and open [127.0.0.1:8098](http://127.0.0.1:8098), or sign in to your deployed dashboard.

::clip controls | **Controls** opens the panel: hold an arrow to walk, drag a slider to turn the head, tap an expression.

## Keys and gamepad

| Input | What it does |
| --- | --- |
| **W / S**, **A / D**, **Q / E** | Walk, step sideways and turn while the Controls tab is visible. On a phone, touch and hold the arrows. |
| Gamepad sticks | The left stick walks and the right stick turns. Center them before moving again after typing. |
| **Space**, or **B** on a gamepad | **Stop**. **B** works even when the panel is hidden. Space works outside text fields and focused controls. |
| **⌘ K** or **Ctrl K** | **Jump to** a duck, a control or a tool. Use ↑ and ↓ to choose and Enter to open. On a phone, tap the magnifying glass. |
| **/** | Open chat. **Enter** sends and **Shift+Enter** starts a new line. |
| **Esc** | Hide the Controls panel or close search. |

Releasing the input, focusing a field, opening chat or hiding controls releases movement.

## Find your way around

| Where | What it does |
| --- | --- |
| **Controls** | The drive pad, head, body, expressions, moves, combos, sound and light. **Sections** jumps straight to one. |
| **Digital twin** | Drag to orbit, pinch or scroll to zoom. **Camera** steers through a synthetic practice room from the duck's head. |
| **Add a duck** | A second duck, or a tenth. Tick the ones that follow the controls. See [Several ducks](flock.md). |
| **Find moves** | Trained moves from Hugging Face. **Simulate** plays a physics rehearsal in the twin, and **Combo** chains learned moves. See [Moves](flock.md#moves). |
| **Games** | **Play ball**, **Laser chase**, **Wander** and more, from any live view. **End game** ends play for the selected ducks. |
| **Map** and **Depth** | The duck's own floor map: click it to send the duck somewhere. Depth shows the distance sensor. |
| **Arena** | Four ducks in one physics scene (the orbit icon on phones). See [Team arena](arena.md). |
| Chat | Try **Battery?**, **Look left, then chirp** or **Find moves hop**. The preview's offline model uses the Strands SDK; on a deployment, pick a model in **Settings**. |
| **Get up** | Above **Drive** when a real duck has fallen or not started. One press hands it to its standing policy. |
| **Care** (the heart) | On a real duck: power, Wi-Fi, gamepad, policies, updates, photos, tags and logs. See [Care](robot.md#care). |

The local preview has no login and accepts only direct loopback requests. It runs only simulated ducks and local Strands commands, and ignores production profiles, hardware addresses and cloud models.

## Watch and record

![Telemetry for one duck: battery, control loop, temperatures, requested and applied speeds, and joint angles](screens/telemetry.png)

- **Telemetry**: select the readings. Compare target and measured joint angles, review motion and temperatures, and see servo current and velocity when the duck reports them. In the flock view, expand any duck's readings without changing which ducks you control.
- **PiP** keeps status, battery, control rate, board temperature and speed in view. Browsers with Document Picture-in-Picture open a separate window with **Stop**; others pin the readings in the dashboard.
- **Record** saves up to ten minutes of movement to replay in the twin. A simulated duck's readings are generated; a real duck's never are.
- **[Run dataset](dataset.md)** replays every captured run, with all sensors, full-rate camera video and the duck's microphone. Label outcomes, download examples or sync them to Hugging Face. **Share for training** chooses what leaves the dashboard.

## Stop

**Stop** zeros the drive velocity of every duck and ends their games and combos. A real duck enabled with **Keep controls on until I press Release** stays ready for you and the agent; otherwise Stop pauses its controls. **Release** in the “In control” bar turns them off.

Stop cannot cut servo power, cancel a running physical skill or override another controller.
