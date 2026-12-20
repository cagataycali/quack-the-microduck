# Several ducks, friends and moves

## Add your ducks

Choose **Add a duck** in the bar under the header. One dashboard holds as many ducks as you add.

1. Give it a name. People and agents use this name, so it must be unique.
2. Choose **Real MicroDuck** and enter its address and setup code ([Bluetooth setup](deployment.md#bluetooth) also works without an address), or choose **Simulated duck** to practise.
3. Wait for “connected”. If the duck stays offline, the window says why.
4. **Allow movement from this dashboard** starts on. Untick it to add a duck for watching only, and change it later under the duck's settings. A real duck still moves only after you press **Enable controls** and confirm. Check the camera, posture and battery before you do.

The setup code is stored on the server and never goes back to a browser. A duck that is configured in the host's environment keeps its connection there. You can still rename and recolor it.

## Control one or many

**All ducks** shows the whole flock. Tick the ducks that should follow the controls. The drive pad, head, body, expressions, moves, combos, games, sounds and light go to every ticked duck that is ready, at the same time. Select the count above the cards to compare telemetry for the whole flock. Expand a duck’s readings for details. The check marks show which ducks are selected. On a phone, use the duck selector to switch views. Open a single duck for the large view and manual recordings. The [run dataset](dataset.md) records actions for the whole flock, including guest controls. Only the owner can review or export runs.

- Every real duck needs **Enable controls** once. One confirmation covers all the ticked ones. With **Keep controls on until I press Release** ticked, the choice is saved for that duck: Stop, a closed tab, a dashboard restart, brief signal loss or a fall never ask again. Commands wait while the duck is unsafe or out of touch. Press **Release** to turn it off.
- **Stop all** and the space bar stop every duck. Each card also has its own **Stop**.
- If one duck refuses a command, the others carry on and the message says which one refused.

In chat, voice and Telegram, use names: “Sky and Sun, sit, then chirp”, “everyone, look left”, “Sky, stop”. Without a name the agent uses the ducks selected on your dashboard. A plain “stop” on any channel is handled before the model sees it.

## Invite a friend

Choose **Invite a friend**, pick the ducks, whether they may control or only watch, and for how long. Send them the link.

| | Owner | Friend who controls | Friend who watches |
| --- | --- | --- | --- |
| See the chosen ducks and their cameras | all | yes | yes |
| Stop the ducks they can see | yes | yes | yes |
| Drive, head, body, expressions, sounds, light, combos, games, learned moves | yes | yes | no |
| Map, depth, volume, photos, Care | yes | no | no |
| Find and add moves, chat, voice, recordings, log, settings | yes | no | no |

- The link opens once, within a day, and then belongs to that browser. The server keeps only a hash of it.
- **Only while I have the dashboard open** is on at first. When you leave, your friend's controls pause.
- You can take a duck back with **Take back**, and end a visit with **Remove**. Both work at once.
- The log names who did what.

## Moves

Open **Find moves** to choose a policy.

- **Hub search** accepts keywords or an exact public `owner/repository`.
- **Gallery** lists the [Pollen Robotics catalogue](https://pollen-robotics.com/microduck/policies/). Search by author, description or event. Filter for rollers or hardware changes. **Inspect** checks the selected repository. **With video** filters for clips. Select a thumbnail to watch inline. **Pollen preview** marks a rendered simulation. **Author video** marks footage supplied by the publisher. The browser requests posters and playback from Hugging Face. **Simulator** opens the hosted simulator. A card without footage can still offer a local 3D rehearsal if the move is compatible.
- **Official** lists the individual networks in [Pollen’s policy set](https://huggingface.co/pollen-robotics/microduck-policies). Some belong in a specific slot under **Care → Policies**.

**Simulate** runs the selected network on the dashboard server without installing it or sending a command to the robot. Drag the timeline to inspect the motion and the return to standing. Missing manifests, unsupported controllers, modified hardware and roller-only networks can prevent a standard duck from rehearsing a move. The gallery still lists those entries.

**Run now** follows these steps.

1. Download the network at one exact commit.
2. Rehearse it in MuJoCo on the server, with Pollen's training model and measured servo behavior. This takes one to three seconds the first time.
3. Teach it to the ticked ducks under its published name.
4. Run it.

A simulated duck replays the rehearsal, so what you see is the physics. A real duck downloads the same commit itself and runs the network on board, the way Pollen's own tools install it. Learned moves stay after a restart, newest first. Remove them at the bottom of **Find moves**.

Policies without a fixed length run until told otherwise, so they also ask for seconds and a command.

### On a real duck

- A policy from outside Pollen's account needs `policy.allow_community` on the robot. Without it, learning fails with “… is a community policy, and this robot only fetches policies from pollen-robotics”. Log in to the duck and run `duck_set policy allow_community true` from [Robot settings](microduck-setup.md#robot-settings) once. It needs no restart.
- The robot homes again for about a second while it loads a new policy.
- A move that fell in its rehearsal is refused. You can install it anyway after a warning. The agent cannot.
- The real robot can behave differently from the simulation. Try each new move on a clear, level floor with your hand near the duck.

## Combos

A combo is a list of short steps with no limit on their number or length. Build one under **Combo**, or ask: “Sky, curious, hop twice, turn around and sit”. **Stop** ends it at any time.

On a real duck, `turn left 90 degrees` turns on the spot and stops when the duck's own heading has turned that far. It reports the angle it reached. A walk or turn whose legs never stepped fails with “Its legs never stepped” instead of reporting success. When walking starts, the head returns to the centre if a look or a tap on the camera feed had turned it.

| Step | Examples |
| --- | --- |
| Walk and turn | `walk forward 2`, `walk left 1`, `turn right 90 degrees` |
| Look | `look left`, `look up` |
| Body and light | `lean right`, `crouch`, `stretch`, `open beak`, `red light` |
| Posture and pauses | `sit`, `stand`, `wait 1` |
| Expressions and sounds | `curious`, `chirp` |
| Moves | the name of anything the duck has learned |

The whole list is checked before the first step. Sitting down and standing up are added where a step needs them. Stop, a fall, a lost link or another person taking control ends it.

On real ducks two switches under **Settings** cover the agents: one for gestures and one for walking, sitting and moves. Both start on, and agents act only while a person has the controls enabled. The thinker never gets moves.
