# Everything your duck can do

What it can do, how far it moves, how you look after it, and what no dashboard can do.

**One duck, every control.** Everything works for every ticked duck, simulated ones too unless noted. A real duck needs MicroDuck API 78 or 79 ([Firmware compatibility](https://cagataycali.github.io/quack-the-microduck/research/) lists the tested sources), its factory setup code, and the checks in [Give your duck a home](https://cagataycali.github.io/quack-the-microduck/deployment/#connect-a-real-duck).

## On the dashboard

| Where | What |
| --- | --- |
| **Drive** | Walk, step sideways, turn, sit down, stand up. |
| Head | Pull its knob to turn and nod. **Exact values** has a slider for each, and for tilt and neck. In the **Camera** view, click on something to look at it. |
| Body | Pull its knob to crouch and lean to the side. **Exact values** has height, lean to the side and front, and the beak. The duck must stand still for the first three. |
| Expressions | The 13 tracks that ship with the robot. |
| Sounds | The voice bank, with alarm and wheee. Hold the button for the wheee. The volume is the robot's own. |
| Light | On, off, seven colors and brightness. |
| **Talk** | [Plain words](https://cagataycali.github.io/quack-the-microduck/agents/), turned into any of these. |
| **Teach** | [Moves from Hugging Face](https://cagataycali.github.io/quack-the-microduck/moves/), alone or in a combo. |
| **Roam** | The [map](https://cagataycali.github.io/quack-the-microduck/roam/#going-somewhere), [games](https://cagataycali.github.io/quack-the-microduck/roam/#games) and photos. |
| **Camera** | Frames around the ducks and people the robot recognises, and around the ball and the dot during a game. |
| **Depth**, in the camera view | The distance sensor, as distances in the picture or all 64 values. |

## How far it moves

The dashboard takes its limits from the duck rather than setting its own.

| Movement | Range | Where it comes from |
| --- | --- | --- |
| Walking | 0.4 m/s forward, 0.3 m/s backward and sideways | The robot's own pad limits, `[pad_drive]` in `robotd.toml`, which match the range its walking policy was trained on |
| Turning | 1 rad/s (57° a second) | The same pad limits |
| Head | Turn ±170°, nod ±90°, tilt ±25°, neck −90° to 60° | The joint ranges in the duck's own model, `app/physics/duck.xml`. As on the robot's pad, the walking policy decides how far the head really goes while walking. |
| Body | Height −25 to +10 mm, lean ±15° | `[pad_body]` in `robotd.toml`, the range the policy was trained on |
| Move commands | Each move's own range | The robot checks the command against the range declared for that move and names the problem when it refuses |
| Combos, walks, turns and waits | No length limit | |

**The finer points**

A head command past a joint's end goes to the end and says so. The paces beside the stick and the keys, Gentle, Normal and Fast, are half, three quarters and all of the top speed. A turn in a combo starts at full rate, eases off over its last 0.4 seconds and stops at the angle the duck measures. On hardware, walking starts with the head ahead if a look or a camera tap left it turned.

## Going somewhere

Click the map, or say “go to the kitchen door”. [Let your duck roam](https://cagataycali.github.io/quack-the-microduck/roam/#going-somewhere) has the map, and how the duck finds its way.

## Remembering what it saw

A real duck recognises people, pets and things, and knows where it saw them. See [Remembering what it saw](https://cagataycali.github.io/quack-the-microduck/roam/#remembering-what-it-saw).

## Care

Press the duck's name at the top left and choose **Care**. Only the owner sees **Care**. The top says whether your duck is well and, if not, the one thing to do about it. Everything else opens from the list below. A simulated duck shows its health and lifetime there; a real one has all of this.

| Topic | What you can do | Uses management |
| --- | --- | --- |
| Health | Battery, temperatures, motors, balance sensor, and more numbers under **Details** | |
| Power | Start, rest, shut down, go limp, return home, restart individual motors or the computer | |
| Lifetime | Activity, remote visits, voltage, records, current and retired motors, full diary | Add a note, publish a card |
| Diagnostics | Body and head sensors, pose, joint protection, detector timing, outbound video | |
| How it moves | Its policies: replace and restore slots, search the catalogue, tune moves, inspect load errors and install the official set | Change between feet and roller skates |
| Gamepad | Battery, buttons, a live test, forget one | Pair one |
| Photos | | All of it |
| Tags | The last tag somebody held to its head. [What tags can do](https://cagataycali.github.io/quack-the-microduck/agents/#nfc-tags) | Write and read NFC tags that start something |
| Recognition | Install the duck and person detectors | |
| Name and looks | The robot's own name, shell and stickers | |
| Wi-Fi | Status, networks in reach | Join or forget a network. With [a small program on the duck](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#several-wi-fi-networks): add networks ahead, put them in order, change between them, and reach the duck while it is on another one |
| Account and privacy | Sign the robot in to Hugging Face, share usage data with Pollen or not | |
| Software updates | Check, versions, history with every step | Update, go back, pick a version |
| Operating system | Check, update, use the other copy, automatic updates, early versions | |
| Services and logs | State and log of every program | |
| Support report | One file with status and logs, for the people who help you | |

While an update runs, Care says how far it is and keeps you from restarting, shutting down or changing versions. Leave the duck switched on and on its charger. The update goes on when you close the page.

> [!CAUTION]
> **Power** needs the same permission as driving. Go limp and restart motors make the duck collapse, so hold it with both hands. A replaced policy stays after a restart and was not rehearsed here for that use.

## Connections and privacy

- **Management** uses the setup code to authenticate on port 9444. [Bluetooth](https://cagataycali.github.io/quack-the-microduck/deployment/#bluetooth) is the fallback if the port cannot be reached. On authentication failure, check the address and setup code. If a connection drops mid-command, refresh the status before trying again.
- Hugging Face sign-in also registers the robot for remote access through Pollen's relay, and video can use the account's bandwidth. Leave the robot signed out for local use. The dashboard has its own sign-in.
- **Care → Support report** collects status and service logs on request, without account names, network identifiers or diary text. Logs may still hold private information, so read the file before sharing it.

## What a dashboard cannot do

| Feature | Why | Where it works |
| --- | --- | --- |
| Duck choir | The robot refuses it from the network and Bluetooth | Pollen's tools on the robot |
| Follow a person or a duck, on firmware without `robot.follow` | Only a setting on the robot | `sudo robotctl configure` |
| Theremin, recognition, community policies, on its own | Each has a setting that must be on | `sudo robotctl configure`, or `duck_set` from [Robot settings](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#robot-settings) |
| Keep a software version, or return to the factory version | Refused from outside | `robotctl` on the robot |
| Pairing PIN | Refused from outside | On the robot |
| Hear through the robot | The robot sends no sound over its API | The [audio bridge](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#speech-to-speech-on-the-duck) on the duck |

When a setting is off, the robot refuses and the dashboard shows its words, which name the setting.
