# Quickstart

Three commands, and a simulated MicroDuck walks across your screen.

```sh
git clone https://github.com/cagataycali/quack-the-microduck.git
cd quack-the-microduck
make demo
```

You need no robot, only macOS or Linux with Git, Make, Node.js 24 and [uv](https://docs.astral.sh/uv/) or Python 3.12.

**Open [127.0.0.1:8098](http://127.0.0.1:8098). Your duck is waiting.** The first start takes a few minutes: it installs everything into the project's folder and builds the dashboard.

## Four things to try

1. <picture><source media="(prefers-reduced-motion: reduce)" srcset="media/story/drive-still.webp"><img src="media/story/drive.webp" width="240" height="180" alt="A duck walks forward and turns"></picture>

    **Drive.** Open **Drive** and hold <kbd>W</kbd> <kbd>A</kbd> <kbd>S</kbd> <kbd>D</kbd> to walk and <kbd>Q</kbd> <kbd>E</kbd> to turn. <kbd>Space</kbd> stops. A gamepad works too.

2. <picture><source media="(prefers-reduced-motion: reduce)" srcset="media/story/talk-still.webp"><img src="media/story/talk.webp" width="240" height="180" alt="A duck looks left, then turns right"></picture>

    **Talk.** Type `Look left, then turn right 45 degrees and chirp`. The agent turns it into steps, and the duck does them.

3. <picture><source media="(prefers-reduced-motion: reduce)" srcset="media/story/teach-still.webp"><img src="media/story/teach.webp" width="240" height="180" alt="A duck kicks with one foot, then with the other"></picture>

    **Teach.** Open **Teach → Find moves → By Pollen** and press **Rehearse** on any move. You see it rehearsed in physics. **Teach Duck** teaches it to your duck, which then knows it by name.

4. <picture><source media="(prefers-reduced-motion: reduce)" srcset="media/story/roam-still.webp"><img src="media/story/roam.webp" width="240" height="180" alt="A duck walks, looks around and walks on"></picture>

    **Roam.** Open **Roam** and choose **Play ball**. The duck looks for the purple ball, and the **Map** fills in on the way.

::clip games | **Play ball**, started under **Roam**.

[Drive](dashboard.md), [Talk](agents.md), [Teach](moves.md) and [Roam](roam.md) have a page each. For more ducks, press your duck's name and **Add a duck**: [Ducks and friends](flock.md).

## Stay safe

> [!WARNING]
> A MicroDuck is a walking robot, and agents can move it once someone enables its controls.
>
> - Run it on the floor with space around it, never on a table.
> - Keep **Stop** in reach: Space, or **B** on a gamepad. It stops every duck and ends trips, games and combos. A single move that has begun plays to its end, and the motors stay on.
> - **Rehearse** a move from someone else's account before you run it. On a real duck, agents only run moves that passed a rehearsal.
> - Speeds, head travel and body lean follow [the robot's own limits](robot.md#how-far-it-moves). A walk or turn has no time limit, so stop one that goes wrong.
> - Charge the duck before long sessions.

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

The app for [iPhone](ios-app.md) and [Android](android-app.md) has a demo flock inside, so you can try it right away and [pair it](phones.md) with your deployed dashboard later.
