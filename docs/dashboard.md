# Use the dashboard

Run `make demo` and open [127.0.0.1:8098](http://127.0.0.1:8098), or sign in to your deployed dashboard.

The local preview has no login and accepts only direct loopback requests. It only runs simulated ducks and local Strands commands. It ignores production profiles, hardware addresses and cloud models. Never expose the preview through a tunnel.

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

- Choose **Controls** to reveal the panel. It starts closed. **Sections** takes you straight to expressions, moves, sound or another control.
- Drag to orbit the digital twin. Pinch, scroll or use the zoom buttons. Select **Camera** to steer through a synthetic practice room from the duck's head.
- Choose **Add a duck** for a second one, then tick the ducks that should follow the controls.
- Open **Find moves** to watch policy videos inline, browse Pollen’s official set or search Hugging Face. **Simulate** plays a physics rehearsal in the twin. Chain learned moves under **Combo**.
- Bend the body, switch on the light or start a game under **Play**. Open **Games** from any live view: the digital twin follows the ball or laser dot, and **End game** ends play for the selected ducks. Watch the **Map** grow and see the **Depth** sensor.
- Open **Arena** (the orbit icon on phones) to simulate four ducks together. Compare **MAPPO** and **Independent** with identical starts. Drag to orbit, scrub time, or use **Move targets** to place each mark on the floor. **Dashboard** or Escape returns to the individual controls. See [Arena setup and model files](arena.md).
- Try **Battery?**, **Look left, then chirp** or **Find moves hop** in chat. The offline command model uses the Strands SDK. On a deployment, choose a model provider in **Settings** for open-ended conversation.
- The heart opens **Care**. On a real duck it holds power, Wi-Fi, gamepad, policies, updates, photos, tags and logs.

## Watch and record

![Telemetry for one duck: battery, control loop, temperatures, requested and applied speeds, and joint angles](screens/telemetry.png)

- Select the readings to open **Telemetry**. Compare target and measured joint angles, review motion and temperatures, and see servo current and velocity when the duck reports them. In the flock view, expand any duck’s readings without changing which ducks you control.
- **PiP** keeps status, battery, control frequency, board temperature and applied speed in view for the current duck or flock. Browsers with Document Picture-in-Picture open a separate window with **Stop**. Other browsers pin the readings in the dashboard.
- **Record** saves up to ten minutes of movement at a time to replay in the twin. The simulation generates its readings. Physical mode never substitutes simulated readings or images.
- Use **[Run dataset](dataset.md)** in the header to replay automatically captured runs, label outcomes, download examples or sync them to a Hugging Face dataset repository. Camera and chat storage for runs are optional.

## Stop

**Stop** zeros the drive velocity of every duck and ends their games and combos. A real duck enabled with **Keep controls on until I press Release** stays ready for you and the agent. Otherwise Stop pauses its controls. **Release** in the "In control" bar turns them off. Stop cannot cut servo power, cancel a running physical skill or override another controller.
