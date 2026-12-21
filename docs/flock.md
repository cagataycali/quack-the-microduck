# Several ducks, friends and moves

::clip flock | Add a duck, then drive the whole flock with one set of controls.

## Add your ducks

Choose **Add a duck** in the bar under the header. One dashboard holds as many ducks as you add.

1. Give it a name. People and agents use this name, so it must be unique.
2. Choose **Real MicroDuck** and enter its address and setup code ([Bluetooth setup](deployment.md#bluetooth) also works without an address), or choose **Simulated duck** to practise.
3. Wait for “connected”. If the duck stays offline, the window says why.
4. **Allow movement from this dashboard** starts on. Untick it for a duck you only watch; change it later in the duck's settings. A real duck still moves only after you press **Enable controls** and confirm, so check its camera, posture and battery first.

The setup code stays on the server and never goes back to a browser. A duck configured in the host's environment keeps its connection there; you can still rename and recolor it.

## Control one or many

**All ducks** shows the whole flock. The drive pad, head, body, expressions, moves, combos, games, sounds and light go to every ticked duck that is ready, at once. If one duck refuses, the others carry on and the message names it.

- Every real duck needs **Enable controls** once; one confirmation covers all the ticked ones. With **Keep controls on until I press Release**, Stop, a closed tab, a restart, brief signal loss or a fall never ask again. Commands wait while a duck is unsafe or out of touch.
- **Stop all** and the space bar stop every duck. Each card has its own **Stop**.
- Select the count above the cards to compare the flock's telemetry. Open one duck for the large view and manual recordings. On a phone, the duck selector switches views.
- The [run dataset](dataset.md) records every duck's actions, guests' too. Only the owner can review or export runs.

In chat, voice and Telegram, use names: “Sky and Sun, sit, then chirp”, “everyone, look left”, “Sky, stop”. Without a name the agent uses the ducks ticked on your dashboard. A plain “stop” on any channel is handled before the model sees it.

## Invite a friend

Choose **Invite a friend**, pick the ducks, whether they may drive or only watch, and for how long, then send the link.

| | Owner | Friend who drives | Friend who watches |
| --- | --- | --- | --- |
| See the chosen ducks and their cameras | all | yes | yes |
| Stop the ducks they can see | yes | yes | yes |
| Drive, head, body, expressions, sounds, light, combos, games, learned moves | yes | yes | no |
| Map, depth, volume, photos, Care | yes | no | no |
| Find and add moves, chat, voice, recordings, log, settings | yes | no | no |

- The link opens once, within a day, and then belongs to that browser. The server keeps only a hash of it.
- **Only while I have the dashboard open** starts on: when you leave, your friend's controls pause.
- **Take back** returns a duck to you and **Remove** ends the visit, both at once. The log names who did what.

## Ducks that hear each other

Newer MicroDuck firmware puts a quiet Bluetooth beacon on the air and listens for other ducks. **Ducks nearby**, in a duck's telemetry, lists the ducks it hears, loudest first: right beside it, nearby, across the room or far away. Hover for the signal strength in dBm. The picture-in-picture card shows the same list in one line.

Ducks on this dashboard appear by name, from the beacon id a duck reports or its serial; others by beacon id. Walls, people and the way a duck faces change the signal, so treat it as a rough guide. It needs firmware that lists the ducks it hears (robot API 91 or newer), part of Pollen's autonomy work and not in a release yet. With older firmware the section stays hidden.

## Moves

::scene kick | Learned moves answer to their names: `Kick right, then kick left`.

People train MicroDuck moves and share them on Hugging Face. Open **Find moves**, pick one, **Simulate** it, then **Run now**.

| Tab | What it lists |
| --- | --- |
| **Hub search** | Every MicroDuck repository on Hugging Face, by keyword, author such as `pollen-robotics`, or exact `owner/repository`. **Show more** loads the next page. |
| **Gallery** | The [Pollen Robotics catalogue](https://pollen-robotics.com/microduck/policies/), with videos, filters for rollers and hardware changes, and **Inspect** to check a repository. |
| **Official** | The individual networks in [Pollen's policy set](https://huggingface.co/pollen-robotics/microduck-policies). Some belong in a slot under **Care → Policies**. |

**Simulate** runs the network on the dashboard server without installing it or sending the robot anything. Drag the timeline to check the motion and the return to standing. **Run now**:

1. downloads the network at one exact commit,
2. rehearses it in MuJoCo with Pollen's training model and measured servo behavior (one to three seconds the first time),
3. teaches it to the ticked ducks under its published name,
4. runs it.

A simulated duck replays the rehearsal, so what you see is the physics. A real duck downloads the same commit and runs the network on board, the way Pollen's own tools install it. Learned moves stay after a restart, newest first; remove them at the bottom of **Find moves**. Policies without a fixed length run until told otherwise, so they also ask for seconds and a command.

??? note "Search, videos and what can rehearse"
    - A repository that cannot load is still listed, last, with the reason. One with several networks has to name the move's own in its manifest's `policy_file`, because neither the dashboard nor the robot guesses which network to run.
    - Videos play muted and looped while on screen, and only load when you scroll near them. With reduced motion on, they wait for you to press play. **Pollen preview** marks a rendered simulation and **Author video** footage from the publisher. The browser fetches posters and playback from Hugging Face. **Simulator** opens the hosted simulator.
    - Missing manifests, unsupported controllers, modified hardware and roller-only networks can keep a standard duck from rehearsing a move. The gallery still lists them, and a card without footage can still offer a local 3D rehearsal if the move is compatible.

### On a real duck

- A policy from outside Pollen's account needs `policy.allow_community` on the robot. Without it, learning fails with “… is a community policy, and this robot only fetches policies from pollen-robotics”. Run `duck_set policy allow_community true` from [Robot settings](microduck-setup.md#robot-settings) once on the duck; no restart needed.
- The robot homes again for about a second while it loads a new policy.
- A move that fell in its rehearsal is refused. You can install it anyway after a warning; the agent cannot.
- The real robot can behave differently from the simulation. Try each new move on a clear, level floor with your hand near the duck.

## Combos

::scene express | A combo is any list of steps, with no limit on their number or length: `Curious, then laugh, then wheee`.

Build one under **Combo**, or ask: “Sky, curious, hop twice, turn around and sit”. **Stop** ends it at any time.

| Step | Examples |
| --- | --- |
| Walk and turn | `walk forward 2`, `walk left 1`, `turn right 90 degrees` |
| Look | `look left`, `look up` |
| Body and light | `lean right`, `crouch`, `stretch`, `open beak`, `red light` |
| Posture and pauses | `sit`, `stand`, `wait 1` |
| Expressions and sounds | `curious`, `chirp` |
| Moves | the name of anything the duck has learned |

The whole list is checked before the first step, and sitting down or standing up is added where a step needs it. Stop, a fall, a lost link or another person taking control ends it.

On a real duck, `turn left 90 degrees` turns on the spot, stops when the duck's own heading has turned that far, and reports the angle it reached. A walk or turn whose legs never stepped fails with “Its legs never stepped” instead of reporting success. When walking starts, the head returns to the centre if a look or a camera tap had turned it.

On real ducks two switches under **Settings** cover the agents: one for gestures, one for walking, sitting and moves. Both start on, and agents act only while a person has the controls enabled.
