# Teach your duck a trick

Pick a move that somebody trained, watch it rehearsed, and your duck knows it by name.

**Watch it first. Then teach it.** Open **Teach → Find moves** and press a move to see its film. **Rehearse** plays it in physics and installs nothing. **Teach Duck** teaches it to your duck, a [simulated one](quickstart.md) too.

## Moves to try

This project's author, [cagataydev](https://huggingface.co/cagataydev) on Hugging Face, trained more than a hundred moves in simulation. Here are nine. Slow Motion, Marching Band and Beatbox Battle have sound.

<!-- moves:gallery: the site draws these nine as a grid from mkdocs.yml (docs/hooks/opener.py) -->

| Silly walks | Showtime | Game day |
| :-: | :-: | :-: |
| [<picture><source media="(prefers-reduced-motion: reduce)" srcset="media/policies/drunk-duck-still.webp"><img src="media/policies/drunk-duck.webp" width="240" alt="Watch Drunk Duck's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-002-drunk-duck/resolve/main/replay.mp4)<br>**[Drunk Duck](https://huggingface.co/cagataydev/microduck-002-drunk-duck)**<br>A dramatically wobbly duck that always tries to catch itself. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="media/policies/ballet-solo-still.webp"><img src="media/policies/ballet-solo.webp" width="240" alt="Watch Ballet Solo's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-033-ballet-solo/resolve/main/replay.mp4)<br>**[Ballet Solo](https://huggingface.co/cagataydev/microduck-033-ballet-solo)**<br>A stepping pirouette around a small patch of floor. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="media/policies/stadium-wave-still.webp"><img src="media/policies/stadium-wave.webp" width="240" alt="Watch Stadium Wave's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-096-stadium-wave/resolve/main/replay.mp4)<br>**[Stadium Wave](https://huggingface.co/cagataydev/microduck-096-stadium-wave)**<br>A crouch travels along a row of four ducks and back. |
| [<picture><source media="(prefers-reduced-motion: reduce)" srcset="media/policies/crab-walk-still.webp"><img src="media/policies/crab-walk.webp" width="240" alt="Watch Crab Walk's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-026-crab-walk/resolve/main/replay.mp4)<br>**[Crab Walk](https://huggingface.co/cagataydev/microduck-026-crab-walk)**<br>Slides sideways along a shelf of toys and keeps them in view. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="media/policies/marching-band-still.webp"><img src="media/policies/marching-band.webp" width="240" alt="Watch Marching Band's full replay with sound (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-031-marching-band/resolve/main/replay.mp4)<br>**[Marching Band](https://huggingface.co/cagataydev/microduck-031-marching-band)**<br>Its head keeps time through a sweeping turn. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="media/policies/floor-is-lava-still.webp"><img src="media/policies/floor-is-lava.webp" width="240" alt="Watch Floor Is Lava's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-047-floor-is-lava/resolve/main/replay.mp4)<br>**[Floor Is Lava](https://huggingface.co/cagataydev/microduck-047-floor-is-lava)**<br>Forward, sideways, a pause, then across. |
| [<picture><source media="(prefers-reduced-motion: reduce)" srcset="media/policies/slow-motion-still.webp"><img src="media/policies/slow-motion.webp" width="240" alt="Watch Slow Motion's full replay with sound (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-025-slow-motion/resolve/main/replay.mp4)<br>**[Slow Motion](https://huggingface.co/cagataydev/microduck-025-slow-motion)**<br>Stretches every stride, shown in real time. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="media/policies/beatbox-battle-still.webp"><img src="media/policies/beatbox-battle.webp" width="240" alt="Watch Beatbox Battle's full replay with sound (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-030-beatbox-battle/resolve/main/replay.mp4)<br>**[Beatbox Battle](https://huggingface.co/cagataydev/microduck-030-beatbox-battle)**<br>A triple accent, a deliberate pause, then a faster reply. | [<picture><source media="(prefers-reduced-motion: reduce)" srcset="media/policies/duck-tag-still.webp"><img src="media/policies/duck-tag.webp" width="240" alt="Watch Duck Tag's full replay (MP4)"></picture>](https://huggingface.co/cagataydev/microduck-020-duck-tag/resolve/main/replay.mp4)<br>**[Duck Tag](https://huggingface.co/cagataydev/microduck-020-duck-tag)**<br>Closes in, tips its head to tag, and escapes backward. |

<!-- /moves:gallery -->

To find them in the dashboard, open **Find moves → All moves** and type `cagataydev`, or paste a repository id such as `cagataydev/microduck-026-crab-walk`. [The collection](https://huggingface.co/collections/cagataydev/microduck) has the rest, along with [Team Crossing](https://huggingface.co/cagataydev/microduck-team-crossing), which steers four ducks in the [team arena](arena.md).

> [!WARNING]
> All nine were trained and tested in simulation. Crab Walk has also run on a real duck, in [the film below](#on-a-real-duck). That is one duck on one floor. Ballet Solo crossed a modeled joint limit in all 48 of its fresh simulations, so never run it on a real duck. Slow Motion's page also says to keep it in simulation. **Rehearse** any other move before you run it on a real duck.

## Watch it, then teach it

1. **Find it.** Open **Teach**. **Something new**, at the top, shows three moves from the gallery, others every day. Press one, or **Find moves** for all of them. You can also ask: “find moves hop”.
2. **Rehearse** plays the move in physics on the dashboard, and says how long it takes and whether the duck stays on its feet. Nothing is installed, and the robot gets nothing.
3. **Teach Duck** teaches it to the ticked ducks under its published name. **Do it now** runs it.

From then on the move is under **Teach**, in combos and in conversation: “Sky, crab walk”. Press it there to see its rehearsal again before **Do it**. Learned moves stay after a restart, newest first. **Forget this move…** on the move's page removes one, and **Tidy up…** below the list removes several. A real duck has to stand or sit still with **Motion** on for that, and takes a few seconds for each. What came with the robot stays. Moves without a fixed length run until told otherwise, so they also ask for seconds and a command.

??? note "What happens when you teach a move"
    1. The dashboard downloads the network at one exact commit.
    2. It rehearses it in MuJoCo with Pollen's training model and measured servo behavior (one to three seconds the first time).
    3. It teaches it to the ticked ducks. A simulated duck replays the rehearsal, so what you see is the physics. A real duck downloads the same commit and runs the network on board, the way Pollen's own tools install it.
    4. **Do it now** runs it.

## Find a move

**Find moves** has three tabs.

| Tab | What it lists |
| --- | --- |
| **Gallery** | The [Pollen Robotics catalogue](https://pollen-robotics.com/microduck/policies/), with films, and **Filters** for rollers and hardware changes. Press a card to open the move. |
| **All moves** | Every MicroDuck repository on Hugging Face, by keyword, author such as `pollen-robotics`, or exact `owner/repository`. **Show more** loads the next page. |
| **By Pollen** | The individual networks in [Pollen's policy set](https://huggingface.co/pollen-robotics/microduck-policies). Some belong in a slot under **Care → How it moves**. |

??? note "Search, videos and what can rehearse"
    - A repository that cannot load is still listed, last, with the reason. One with several networks has to name the move's own in its manifest's `policy_file`, because neither the dashboard nor the robot guesses which network to run.
    - Videos play muted and looped while on screen, and only load when you scroll near them. With reduced motion on, they wait for you to press play. **Pollen preview** marks a rendered simulation and **Author video** footage from the publisher. The browser fetches posters and playback from Hugging Face. **Simulator** opens the hosted simulator.
    - Missing manifests, unsupported controllers, modified hardware and roller-only networks can keep a standard duck from rehearsing a move. The gallery still lists them, and a card without footage can still offer a local 3D rehearsal if the move is compatible.

## On a real duck

::clip real-teach | The gallery, then Crab Walk: its rehearsal in 3D, and **Do it** on a real duck. The film is shortened.

- **Allow moves from everyone once.** A move from outside Pollen's account needs one setting on the robot. Run `duck_set policy allow_community true` from [Robot settings](microduck-setup.md#robot-settings) on the duck; no restart needed. Without it, learning fails with “… is a community policy, and this robot only fetches policies from pollen-robotics”.
- **Stay close the first time.** The real robot can behave differently from the simulation. Try each new move on a clear, level floor with your hand near the duck.
- **A move that fell in its rehearsal is refused.** You can install it anyway after a warning; an agent cannot.
- **A move that tips over and gets up again is marked “Tips over”.** The dashboard asks before a real duck does it. Agents are told and may do it.
- The robot homes again for about a second while it loads a new move.

## Combos

A combo is any list of steps, with no limit on their number or length. Press the steps in order under **Teach → Make your own**, or just say it: “Sky, curious, hop twice, turn around and sit”. **End** or **Stop** ends it at any time, and so does the next thing somebody presses. For a real duck, the button below tries it on a simulated one first.

::scene lean | One sentence, four steps.

::clip real-combo | Five steps on a real duck: curious, walk forward, turn left, excited, chirp. It asks whether the floor is clear before it walks. The film is shortened.

| Step | Examples |
| --- | --- |
| Walk and turn | `walk forward 2`, `walk left 1`, `turn right 90 degrees` |
| Look | `look left`, `look up` |
| Body and light | `lean right`, `crouch`, `stretch`, `open beak`, `red light` |
| The beak over time | `beak 0:1 1.4:1 1.6:0`: seconds and how far open, from 0 to 1. The next step starts with it |
| Posture and pauses | `sit`, `stand`, `wait 1` |
| Expressions and sounds | `curious`, `chirp` |
| Go somewhere | `go to kitchen`, `explore` |
| Moves | the name of anything the duck has learned |

??? note "How a combo runs"
    The whole list is checked before the first step, and sitting down or standing up is added where a step needs it. Stop, a fall, a lost link or something newer that a person asks for ends it. A learned move in it plays to its end first.

    On a real duck, `turn left 90 degrees` turns on the spot, stops when the duck's own heading has turned that far, and reports the angle it reached. A walk or turn whose legs never stepped fails with “Its legs never stepped” instead of reporting success. When walking starts, the head returns to the centre if a look or a camera tap had turned it.

## Take hold of something

The beak has a motion of its own, beside whatever the rest of the duck does. Give it as points: the seconds from its start, and how far open the beak is then, from 0 (shut) to 1.

```text
beak 0:1 1.4:1 1.6:0, ground pick
```

The beak opens as Ground Pick begins, stays open on the way down, and shuts while it is down there. It then stays shut, also while the duck walks.

Agents have this as a tool, so you can ask for it in your own words: “Pick up the sock. Keep your beak open until you are down there.” They also design other motions with it. For speech they need none, because the beak [goes along with the voice](duck-audio.md#the-beak-goes-along) by itself. After each dip the duck tells them three things from its own sensors:

- **When** the beak was down, to choose the moment for shutting it.
- **Where**: how far above the floor, and how far ahead of its toes. The stock dip of a real duck ends 2 to 4 cm above the floor, so it takes a bunched sock or a thing that stands up, and passes over a flat one. For things in the camera picture the duck tells the same distance, so an agent can see that it stood too far away.
- **Whether it holds something.** A beak with cloth between its halves does not shut all the way. As long as it holds something, a real duck does not glance around by itself, because it would open its beak.

An open beak stays open until something shuts it: `close beak`, the next motion, or Stop.

## Share a move

Trained one of your own? Publish it as a public Hugging Face model, and it appears in **All moves** for everyone.

1. Put `microduck` in the model's name.
2. Add an ONNX file and a `manifest.json` at its root. Crab Walk's [`manifest.json`](https://huggingface.co/cagataydev/microduck-026-crab-walk/blob/main/manifest.json) is a working example, with `obs_len`, `action_len` and the `command` the move runs with.
3. Add a `replay.mp4`, so people can watch it first.

Want to train one from what your ducks do? [Runs](dataset.md) become a training dataset.
