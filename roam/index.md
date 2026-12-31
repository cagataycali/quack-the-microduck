# Let your duck roam

A MicroDuck maps your home, remembers what it saw, goes where you ask, and wanders when you don't.

**Say “go to the kitchen door”, and it finds the way.** A real duck draws the map of your home by itself. A [simulated duck](https://cagataycali.github.io/quack-the-microduck/quickstart/) has a practice room: it maps it, plays the games and wanders there, but it recognises nothing.

## Going somewhere

(Picture: The map of a simulated duck's practice room, with the duck on its way to a spot)

Open **Roam**, tap a spot on the map and press **Send Duck here**. Or say “go to the kitchen door”. The duck walks there around what is in its way. **End** or **Stop** ends a trip at once.

- **Name a spot** with “call this spot the kitchen door”, and it appears on the map.
- **An empty map?** Press **Let it look around**. **Explore** then walks to where the map ends.
- **Forget this map…**, in **About this map** at the end of **Roam**, starts again.
- **On a real duck, switch the map on once.** The duck draws it by itself, where it stops and looks around, but the robot ships with this off. Run `duck_set map enabled true && sudo systemctl restart mapd` on the duck, as in [Robot settings](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#robot-settings).

**How it plans and walks**

The robot's own `mapd` builds the map from the distance sensor in its head and odometry at every stop where it looks around, closes loops, and says where the duck is in it. The dashboard plans on that map (`app/navigate.py`):

- **Path.** A* over the map, keeping 12 cm from walls when it can. Floor the map has not seen costs more but is allowed, since the map holds only where the duck stopped and looked. A goal inside furniture stops on the nearest open floor.
- **Walking.** The same drive commands as the pad. It turns on the spot toward a waypoint more than about 35° off its nose and slows near the goal. It arrives within 8 cm.
- **Obstacles.** Each frame of the distance sensor is reprojected the way the firmware's own autonomy does it: levelled by gravity, floor returns dropped, and two neighbouring hits needed. Something within 15 cm of the beak stops the duck, is added to the trip's map, and the path is planned again. When such things leave no way at all, the duck forgets all but the latest and tries again, up to three times.
- **Lost.** When `mapd` loses the duck's place, it stops and looks, turning a sixth of a circle at a time, until the map recognises the room.
- **Exploring.** It picks the biggest edge between seen floor and the unknown, weighed by how far away it is, walks there and looks all around in four stops.

## Remembering what it saw

- “Where did you see the cat?”
- “Who came by today?”
- “Go to the cat”

A real duck recognises people, cats, dogs, birds and 70 other kinds of everyday things, and puts each on its map. A trip to a name that is not a saved place goes to where that kind of thing was seen last.

Allow agent camera access in **Settings** for this. The dashboard then looks at one frame a second. Frames never leave it for this.

The Map shows the last half hour's sightings, and agents see the last ten minutes' in their context. A trip also keeps where something blocked the way that the map does not show, as an “obstacle”. **Forget this map…** forgets all of it with the places.

**How a picture becomes a spot on the map**

Recognition runs on the dashboard with [YOLOX](https://github.com/Megvii-BaseDetection/YOLOX) (`app/detector.py`), also when the camera view [uses Locate Anything](https://cagataycali.github.io/quack-the-microduck/deployment/#choose-what-it-recognises). The bottom middle of each box is where the thing meets the floor. The dashboard follows the camera ray through the duck's measured head pose and gravity to the floor, then puts that point on the map. Something seen again within 70 cm in the next quarter of an hour counts as the same sighting. Each sighting keeps its first and last time, how often it was seen, and a small picture for the newest 500.

The container image fetches the YOLOX-s weights when it is built and checks their SHA-256. Outside the container, download [`yolox_s.onnx`](https://github.com/Megvii-BaseDetection/YOLOX/releases/download/0.1.1rc0/yolox_s.onnx) into `models/`, or set `DUCK_DETECTOR` to its path. Without the weights, nothing is recognised and everything else works.

## Let it go

Two things stand at the top of **Roam**, since they are what a duck likes best. You can also say “follow me” or “walk around on your own”.

| Press | What the duck does | Needs |
| --- | --- | --- |
| **Follow me** | Walks after the person its camera sees and stops about 30 cm short. | Real duck whose firmware has `robot.follow` |
| **Wander** | Switches on the robot's own autonomy. It roams, stops to look around so its map grows, naps, and chases a dot or its ball. | Any duck |

**Explore** and **Look around** join them once the duck knows its room. A duck that sits stands up first. **Stop** while it gets up means that it goes nowhere.

## Games

Start one under **Roam**, or say “play ball”.

(Film: It looks for the purple ball, walks up to it and kicks.)

| Game | What the duck does | Needs |
| --- | --- | --- |
| **Play ball** | Finds the purple ball and kicks it. | Any duck |
| **Laser chase** | Runs after a dot on the floor. | Any duck |
| **Theremin** | Plays notes from a hand in front of the beak. | Any duck |
| **Gamepad ball** | Puts the kicks on the bumpers of the robot's own gamepad. | Real duck |

**Take a photo** poses, counts down with the light and keeps the picture on the robot (real duck).

Whatever goes on, also **Follow me** and **Wander**, ends with **End game**, **Stop**, or when nobody has the dashboard open any more. Whatever else somebody starts ends it too. The dashboard never starts a game by itself, and asks before a real duck walks on its own.

## A life of its own

The Thinker lets a duck live in the room as a small, funny character. It needs a [deployed dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/) and a [model](https://cagataycali.github.io/quack-the-microduck/agents/#choose-a-model). Select the duck in **Agents → Thinker** and turn on **Think in the background**. From then on, **Thinker** in the header switches it off and back on as it was, from every place.

- **Someone is there.** It turns to them, goes to them, stops at a polite distance and begins something with them: a move, a question or a game. When you are busy, it goes about its own life near you. With **May speak out loud** on it holds the conversation, unless a voice call is running: then the call does the talking.
- **Nobody is there.** It is up and about: it roams, walks up to what catches its eye, explores unknown floor and names landmarks, visits places it knows, looks for its people and plays with the moves it has learned.
- **It does not sit still.** While it is awake, nearly every turn has something for you to see or hear, and mostly several things at once: a few steps, a move, a face, its light, a remark. It knows how long it has been quiet.
- **Its body comes first.** It gets up after a fall, rests on a low battery and stays put after someone stopped it or told it to stay. When it sits, it stands up by itself after a minute or two. On a table it is told not to walk, but it cannot always tell, so keep it on the floor.
- **It rarely writes.** Its walks and other actions are in the activity log anyway. The chat gets a sentence only when something is worth telling, such as what it found or what was refused. What you say to it stands in Talk too, so you see that it heard you.
- **You can watch it think.** In Talk its turns look like the answers of the chat, also while one goes on: what it saw, **Its reasoning**, each tool with what came back, and what it told itself for later. Turns in which it only watched share one line, which you can open. The last 40 turns are there until the server restarts, their pictures for about 15 minutes. OpenAI gives the longer reasoning only to some accounts.

**You stay in charge.** It moves only with **May gesture** and the duck's **Motion** on. What you ask for or do by hand comes first: driving, starting something else or **Stop** ends what it began by itself. To keep it still, switch **May gesture** off. It cannot switch **Motion** on by itself.

> [!NOTE]
> **It costs money while it runs.** **Continuous** starts up to one check every four seconds: up to 21,600 billable turns a day **per duck**. Slower schedules of 5, 15, 60 or 240 minutes cost less. New ducks start with checks off.

### Let it see and hear all the time

On a real duck the Thinker can watch and listen without a browser, and answer the people near it.

1. [Install and pair the audio bridge](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#speech-to-speech-on-the-duck).
2. Choose GPT-6.3 Astra in **Settings** and allow agent camera access.
3. In **Agents → Thinker**, choose **Continuous** and turn on **Use duck camera and microphone**.

It then sends clips of 4 to 20 seconds to OpenAI, each from where the last one ended. Talk says whether the duck listens to you now. The duck hears what people near it ask and does it: it walks, performs moves, uses its map, remembers and messages you. While it is busy it keeps watching, so it still hears “stop”, and it learns what you say in a call or in chat meanwhile. [Its voice](https://cagataycali.github.io/quack-the-microduck/duck-audio/) has how it speaks, and how a call and the Thinker share the microphone.

**Schedules, permissions and several ducks**

- Each schedule runs on the server, even with the browser closed. Roaming goes on between two checks without any model call. It ends when you drive, start something else, press **Stop** or switch the Thinker or **May gesture** off. Opening the dashboard does not interrupt the duck.
- Each duck checks its own status and permitted camera frames and reads the flock's shared timeline: what a person said near each duck, and how it replied. Its tools reach only that duck.
- A browser interaction pauses that duck's scheduled checks while the others go on. Enabling one duck leaves the others unchanged. Existing settings belong to the original duck.
- While its **Motion** is off it can still watch, talk and post observations.
