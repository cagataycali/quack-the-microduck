# Everything the robot can do

::scene lean | One sentence, four steps: `Lean left, then lean right, then crouch, then stand tall`.

The dashboard supports MicroDuck APIs 78 and 79 with the factory setup code. [Firmware compatibility](research.md) lists the tested sources. Commission each duck as in [Deployment](deployment.md#connect-a-physical-duck).

## On the dashboard

Everything here works for every ticked duck, simulated ones too unless noted.

| Where | What |
| --- | --- |
| Drive | Walk, step sideways, turn, sit down, stand up. |
| Head | Yaw, pitch, tilt and neck. In the **Camera** view, click on something to look at it. |
| Body | Height, lean to the side and front, and the beak. The duck must stand still for the first three. |
| Expressions | The 13 tracks that ship with the robot. |
| Moves and combos | [Trained policies from Hugging Face](flock.md#moves), alone or in a row. |
| Play | **Play ball** finds the purple ball and kicks it. **Laser chase** runs after a dot. **Wander** switches on the robot's own autonomy: it roams, stops to look around so its map grows, naps, and chases a dot or its ball (agents use `duck_wander`). **Theremin** plays notes from a hand in front of the beak. **Follow me** walks after the person its camera sees and stops about 30 cm short; it needs a real duck whose firmware has `robot.follow`. |
| Play, real ducks only | **Gamepad ball** puts the kicks on the bumpers of the robot's own gamepad. **Take a photo** poses, counts down with the light and keeps the picture on the robot. |
| Sounds | The voice bank, with alarm and wheee. Hold the button for the wheee. The volume is the robot's own. |
| Light | On, off, seven colors and brightness. |
| Map | The floor plan the duck draws where it stops and looks around. Click a spot to send the duck there. Named places and the path under way appear on it. **Forget map** starts again. Mapping ships off: see [Going somewhere](#going-somewhere). |
| Depth | The distance sensor, 8 by 8 values in centimetres. |
| Camera | Frames around the ducks and people the robot recognises, and around the ball and the dot during a game. |

::scene ball | **Play ball**: the duck finds the purple ball, walks up and kicks it.

A game ends with **End game**, **Stop**, or when the person who started it leaves. The dashboard never starts a game by itself, and asks before a real duck walks on its own.

## How far it moves

::scene walk | `Walk forward 1, then turn left 90 degrees`. The turn ends when the duck's own heading has turned that far.

The dashboard takes its limits from the duck rather than setting its own.

| Movement | Range | Where it comes from |
| --- | --- | --- |
| Walking | 0.4 m/s forward, 0.3 m/s backward and sideways | The robot's own pad limits, `[pad_drive]` in `robotd.toml`, which match the range its walking policy was trained on |
| Turning | 1 rad/s (57° a second) | The same pad limits |
| Head | Yaw ±170°, pitch ±90°, tilt ±25°, neck −90° to 60° | The joint ranges in the duck's own model, `app/physics/duck.xml`. As on the robot's pad, the walking policy decides how far the head really goes while walking. |
| Body | Height −25 to +10 mm, lean ±15° | `[pad_body]` in `robotd.toml`, the range the policy was trained on |
| Move commands | Each move's own range | The robot checks the command against the range declared for that move and names the problem when it refuses |
| Combos, walks, turns and waits | No length limit | |

??? note "The finer points"
    A head command past a joint's end goes to the end and says so. The settings panel's three speed presets are half, three quarters and all of the top speed. A turn in a combo starts at full rate, eases off over its last 0.4 seconds and stops at the angle the duck measures. On hardware, walking starts with the head ahead if a look or a camera tap left it turned.

## Ask the agent

Each of these takes a duck's name, several names or “all”.

- “Sky, crouch, lean left, red light, then chirp”
- “Everyone, play ball”, “end the game”
- “Sun, take a photo”
- “How far has Sky walked?”, “Does Sun need an update?”, “Is the map ready?”
- “Set the volume to 40”
- “Sky, explore the room”, “call this spot the kitchen door”, “go to the kitchen door”, “walk to x 1.2, y −0.4”
- “Where did you last see the cat?”, “Did anyone come by?”, “Go to the dog”
- “Get up”, “Sun, wake up” (when a duck has fallen over or has not started)

Games, photos and walking on real ducks follow the second agent switch in **Settings**. Both agent switches start on. A fall pauses controls, so an agent can get a duck up only while its controls are kept on. Apart from getting up, agents cannot use the power, network, account or update pages. The Thinker has the same tools as the other agents.

## Going somewhere

![The real duck's own floor map, with the things its camera recognised and the refrigerator it was just sent to](screens/map.png)

The duck maps its home itself, and the dashboard walks it there: click the **Map**, or say “go to the kitchen door”. **Stop** ends a trip at once.

The robot ships with mapping off. It maps while it runs on its own, or after `duck_set map enabled true` and `sudo systemctl restart mapd` on the duck. See [Robot settings](microduck-setup.md#robot-settings).

??? note "How it plans and walks"
    `mapd` builds the map from the head ToF and odometry at every stop where it looks around, closes loops, and says where the duck is in it. The dashboard plans on that map (`app/navigate.py`):

    - **Path.** A* over the map, keeping 12 cm from walls when it can. Floor the map has not seen costs more but is allowed, since the map holds only where the duck stopped and looked. A goal inside furniture stops on the nearest open floor.
    - **Walking.** The same drive commands as the pad. It turns on the spot toward a waypoint more than about 35° off its nose and slows near the goal. It arrives within 8 cm.
    - **Obstacles.** Each ToF frame is reprojected the way the firmware's own autonomy does it: levelled by gravity, floor returns dropped, and two neighbouring hits needed. Something within 15 cm of the beak stops the duck, is added to the trip's map, and the path is planned again.
    - **Lost.** When `mapd` loses the duck's place, it stops and looks, turning a sixth of a circle at a time, until the map recognises the room.
    - **Exploring.** It picks the biggest edge between seen floor and the unknown, weighed by how far away it is, walks there and looks all around in four stops.

## Remembering what it saw

While agents may use the camera (**Settings**), the dashboard looks at one frame a second from each physical duck with [YOLOX](https://github.com/Megvii-BaseDetection/YOLOX) (`app/detector.py`). It recognises people, cats, dogs, birds and 70 other kinds of everyday things, and puts each on the map. Frames never leave the dashboard for this.

Ask “where did you see the cat?” or “who came by today?”, or say “go to the cat”: a trip to a name that is not a saved place goes to where that kind of thing was seen last. The Map shows the last half hour's sightings, and agents see the last ten minutes' in their context. **Forget map** forgets them with the places.

??? note "Weights, and how a box becomes a spot on the map"
    The container image fetches the YOLOX-s weights when it is built and checks their SHA-256. Outside the container, download [`yolox_s.onnx`](https://github.com/Megvii-BaseDetection/YOLOX/releases/download/0.1.1rc0/yolox_s.onnx) into `models/`, or set `DUCK_DETECTOR` to its path. Without the weights, nothing is recognised and everything else works.

    The bottom middle of each box is where the thing meets the floor. The dashboard follows the camera ray through the duck's measured head pose and gravity to the floor, then puts that point on the map. Something seen again within 70 cm in the next quarter of an hour counts as the same sighting. Each sighting keeps its first and last time, how often it was seen, and a small picture for the newest 500.

## Care

Open a duck and choose the heart in the bar. Only the owner sees **Care**. A simulated duck shows its health and lifetime there; a real one has all of this.

??? note "Everything in Care"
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

> [!CAUTION]
> **Power** needs the same permission as driving. Go limp and restart motors make the duck collapse, so hold it with both hands. A replaced policy stays after a restart and was not rehearsed here for that use.

## Connections and privacy

- Care uses the setup code to authenticate Wi-Fi management on port 9444. [Bluetooth](deployment.md#bluetooth) is the fallback if the port cannot be reached. On authentication failure, check the address and setup code. If a connection drops mid-command, refresh the status before trying again.
- Hugging Face sign-in also registers the robot for remote access through Pollen's relay, and video can use the account's bandwidth. Leave the robot signed out for local use. The dashboard has its own sign-in.
- **Download report** collects status and service logs on request, without account names, network identifiers or diary text. Logs may still hold private information, so read the file before sharing it.

## What a dashboard cannot do

| Feature | Why | Where it works |
| --- | --- | --- |
| Duck choir | The robot refuses it from the network and Bluetooth | Pollen's tools on the robot |
| Follow a person or a duck, on firmware without `robot.follow` | Only a setting on the robot | `sudo robotctl configure` |
| Theremin, recognition, community policies, on its own | Each has a setting that must be on | `sudo robotctl configure`, or `duck_set` from [Robot settings](microduck-setup.md#robot-settings) |
| Keep a software version, or return to the factory version | Refused from outside | `robotctl` on the robot |
| Pairing PIN | Refused from outside | On the robot |
| Hear through the robot | The robot sends no sound over its API | The [audio bridge](microduck-setup.md#speech-to-speech-on-the-duck) on the duck |

When a setting is off, the robot refuses and the dashboard shows its words, which name the setting.
