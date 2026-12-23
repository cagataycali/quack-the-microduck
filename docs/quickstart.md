# Quickstart

Meet a duck in a few minutes. It is simulated, so you need no robot, only macOS or Linux with Git, Make, Node.js 24 and [uv](https://docs.astral.sh/uv/) or Python 3.12.

```sh
git clone https://github.com/cagataycali/quack-the-microduck.git
cd quack-the-microduck
make demo
```

The first start installs everything into the project's folder and builds the dashboard, which takes a few minutes. Then open [127.0.0.1:8098](http://127.0.0.1:8098). Your duck is waiting.

## Drive

::scene drive | Open **Drive** and hold **W** **A** **S** **D** to walk and **Q** **E** to turn. **Space** stops. A gamepad works too.

## Talk

::scene look-turn | Type `Look left, then turn right 45 degrees and chirp`. The agent turns it into steps, and the duck does them.

The demo understands short commands like this one, without a model or an account. For open conversation and voice, use a [deployed dashboard](#the-demo-and-a-deployed-dashboard).

## Teach

Open **Teach → Find moves → Official** and press **Simulate** on any move. You see it rehearsed in physics before a duck tries it. **Run now** teaches it to your duck, which then knows it by name.

## Roam

::clip games | Open **Roam**, choose **Play ball** and watch the **Map** fill in as the duck looks for it.

## Grow the flock

::clip flock | **Add a duck**, then drive every ticked duck at once.

## The demo and a deployed dashboard

The demo runs on your computer while the command runs. It has no sign-in, so it answers only this computer: never expose it through a tunnel. A [deployed dashboard](deployment.md) is the same page, always on, on a small Linux machine at home.

| | The demo | Deployed dashboard |
| --- | :-: | :-: |
| Simulated ducks: walking, moves, combos, games and the map | ✓ | ✓ |
| Talk | Short commands | Your model, or short commands |
| Voice, Telegram and the Thinker | – | ✓ |
| Real ducks, with their camera, microphone and speaker | – | ✓ |
| Your own ducks in the phone app | – | ✓ |
| Sign-in, and invitations for friends | – | ✓ |
| Sharing runs on Hugging Face | – | ✓ |

## Next

- **[Give your duck a home](deployment.md).** Set up the deployed dashboard and connect a real MicroDuck.
- **Take it along.** The app for [iPhone](ios-app.md) and [Android](android-app.md) has a demo flock inside, so you can try it right away. [Pair it](phones.md) with your deployed dashboard later.
- **Go deeper.** [Drive](dashboard.md), [Talk](agents.md), [Teach](moves.md) and [Roam](roam.md) have a page each.

## Stay safe

> [!WARNING]
> A MicroDuck is a walking robot, and agents can move it once someone enables its controls.
>
> - Run it on the floor with space around it, never on a table.
> - Keep **Stop** in reach: Space, or **B** on a gamepad. It stops every duck and ends trips, games and combos. A single move that has begun plays to its end, and the motors stay on.
> - **Simulate** a move from someone else's account before you run it. On a real duck, agents only run moves that passed a rehearsal.
> - Speeds, head travel and body lean follow [the robot's own limits](robot.md#how-far-it-moves). A walk or turn has no time limit, so stop one that goes wrong.
> - Charge the duck before long sessions.
