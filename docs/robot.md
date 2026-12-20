# Everything the robot can do

The dashboard supports MicroDuck APIs 78 and 79 using the factory setup code. [Firmware compatibility](research.md) lists the tested sources. Commission each duck as described in [Deployment](deployment.md#connect-a-physical-duck).

## On the dashboard

These work for every ticked duck, also the simulated ones unless noted.

| Where | What |
| --- | --- |
| Drive | Walk, step sideways, turn, sit down, stand up. |
| Head | Yaw, pitch, tilt and neck. In the **Camera** view, click on something to look at it. |
| Body | Height, lean to the side and front, and the beak. The duck must stand still for the first three. |
| Expressions | The 13 tracks that ship with the robot. |
| Moves and combos | [Trained policies from Hugging Face](flock.md#moves), alone or in a row. |
| Play | **Play ball** finds the purple ball and kicks it. **Laser chase** runs after a dot. **On its own** lets the duck wander. **Theremin** plays notes from a hand in front of the beak. |
| Play, real ducks only | **Gamepad ball** puts the kicks on the bumpers of the robot's own gamepad. **Take a photo** poses, counts down with the light and keeps the picture on the robot. |
| Sounds | The voice bank, with alarm and wheee. Hold the button for the wheee. The volume is the robot's own. |
| Light | On, off, seven colors and brightness. |
| Map | The floor plan that the duck draws where it stops and looks around. **Forget map** starts it again. The robot ships with mapping off: it maps only while it runs on its own, or after `duck_set map enabled true` and `sudo systemctl restart mapd` on the duck. See [Robot settings](microduck-setup.md#robot-settings). |
| Depth | The distance sensor, 8 by 8 values in centimetres. |
| Camera | Frames around the ducks and people that the robot recognises, and around the ball and the dot during a game. |

## How far it moves

The dashboard takes its limits from the duck rather than setting its own.

| Movement | Range | Where it comes from |
| --- | --- | --- |
| Walking | 0.4 m/s forward, 0.3 m/s backward and sideways | The robot's own pad limits, `[pad_drive]` in `robotd.toml`, which match the range its walking policy was trained on |
| Turning | 1 rad/s (57° a second) | The same pad limits |
| Head | Yaw ±170°, pitch ±90°, tilt ±25°, neck −90° to 60° | The joint ranges in the duck's own model, `app/physics/duck.xml`. As on the robot's pad, the walking policy decides how far the head really goes while walking. |
| Body | Height −25 to +10 mm, lean ±15° | `[pad_body]` in `robotd.toml`, the range the policy was trained on |
| Move commands | Each move's own range | The robot checks the command against the range declared for that move and names the problem when it refuses |
| Combos, walks, turns and waits | No length limit | |

A head command past a joint's end goes to the end and says so. The settings panel's three speed presets are half, three quarters and all of the top speed. A turn in a combo starts at full rate, eases off over its last 0.4 seconds and stops at the angle the duck measures. On hardware, walking starts with the head ahead if a look or a camera tap left it turned.

A game ends with **End game**, **Stop**, or when the person who started it leaves. The dashboard never turns on a game by itself. It asks before a real duck walks on its own.

## Care

Open a duck and choose the heart in the bar for **Care**. Only the owner sees it. A simulated duck shows its health and lifetime there. A real one has all of this.

| Topic | What you can do | Uses management |
| --- | --- | --- |
| Health | Battery, temperatures, control loop, motor bus, balance sensor | |
| Diagnostics | Body and head sensors, pose, joint protection, detector timing, outbound video, local support report | |
| Power | Start, return home, rest, go limp, restart individual motors or the computer, shut down | |
| Lifetime | Activity, media sessions, voltage, records, current and retired motors, full diary | Add a note, publish a card |
| Policies | Replace and restore slots, search the catalogue, tune skills, inspect load errors and install the official set | Change between feet and roller skates |
| Gamepad | Battery, buttons, a live test, forget one | Pair one |
| Photos | | All of it |
| Tags | | Write and read NFC tags that start something |
| Recognition | Install the duck and person detectors | |
| Name and looks | The robot's own name, shell and stickers | |
| Wi-Fi | Status, networks in reach | Join or forget a network |
| Account and privacy | Sign the robot in to Hugging Face, share usage data with Pollen or not | |
| Software updates | Check, versions, history with every step | Update, go back, pick a version |
| Operating system | Check, update, use the other copy, automatic updates, early versions | |
| Services and logs | State and log of every program | |

**Power** needs the same permission as driving. Go limp and restart motors make the duck collapse, so hold it with both hands. A replaced policy stays after a restart and was not rehearsed here for that use.

## Ask the agent

Each of these takes a duck's name, several names or “all”.

- “Sky, crouch, lean left, red light, then chirp”
- “Everyone, play ball”, “end the game”
- “Sun, take a photo”
- “How far has Sky walked?”, “Does Sun need an update?”, “Is the map ready?”
- “Set the volume to 40”

Games, photos and walking on real ducks follow the second agent switch in **Settings**. Both agent switches start on. The agent cannot use the power, network, account or update pages. The thinker cannot start games or move ducks.

## Connections and privacy

Care uses the setup code to authenticate Wi-Fi management on port 9444. [Bluetooth](deployment.md#bluetooth) is the fallback if the port cannot be reached. On authentication failure, check the address and setup code. If a connection drops mid-command, refresh the relevant status before trying again.

Hugging Face sign-in also registers the robot for remote access through Pollen’s relay. Video can consume the account’s bandwidth. Leave the robot signed out for local use. The dashboard has separate authentication.

**Download report** collects status and service logs on request. The report omits account names, network identifiers and diary text. Logs may still contain private information. Inspect the file before sharing.

## What a dashboard cannot do

| Feature | Why | Where it works |
| --- | --- | --- |
| Duck choir | The robot refuses it from the network and Bluetooth | Pollen's tools on the robot |
| Follow a person or a duck, on or off | Only a setting on the robot | `sudo robotctl configure` |
| Theremin, recognition, community policies, on its own | Each has a setting that must be on | `sudo robotctl configure`, or `duck_set` from [Robot settings](microduck-setup.md#robot-settings) |
| Keep a software version, or return to the factory version | Refused from outside | `robotctl` on the robot |
| Pairing PIN | Refused from outside | On the robot |
| Hear through the robot | The robot sends no sound over its API | The [audio bridge](microduck-setup.md#speech-to-speech-on-the-duck) on the duck |

When a setting is off, the robot refuses and the dashboard shows its words, which name the setting.
