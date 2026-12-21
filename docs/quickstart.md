# Quickstart

No robot needed: the dashboard starts with a simulated duck. You need macOS or Linux with Git, Make, Node.js 24 and [uv](https://docs.astral.sh/uv/) or Python 3.12.

```sh
git clone https://github.com/cagataycali/quack-the-microduck.git
cd quack-the-microduck
make demo
```

Open [127.0.0.1:8098](http://127.0.0.1:8098) and meet your first duck. `make demo` installs the Python dependencies into `.venv`, builds the dashboard and starts it.

The preview has no sign-in, so it answers only your own computer and runs only simulated ducks. Never expose it through a tunnel.

## Drive it

::scene drive | Hold **W** **A** **S** **D** to walk and **Q** **E** to turn. **Space** stops. A gamepad works too.

## Ask it

::scene look-turn | Type `Look left, then turn right 45 degrees and chirp`. The agent turns it into steps, and the duck does them.

The preview's offline model understands short commands like this one, through the real Strands tool loop. For open conversation, voice, Telegram and the Thinker, deploy the dashboard and pick a model in **Settings**. See [Agents](agents.md).

## Grow the flock

::clip flock | **Add a duck**, then drive every ticked duck at once.

## Play

::clip games | **Games → Play ball**, then open the **Map** and watch it fill in.

Under **Moves**, **Find moves → Official → Simulate** rehearses a trained move in physics before any duck tries it. [Use the dashboard](dashboard.md) has every key and button.

## Bring your real ducks

Any small Linux machine that stays on will do. It needs Docker Engine with Compose v2, Make and Python 3.9 or later, and no GPU. A domain on Cloudflare lets you reach it from anywhere.

```sh
python3 scripts/duck.py init duck --domain example.com
make up                    # the dashboard on 127.0.0.1:8098, with sign-in
make deploy                # the Cloudflare Tunnel, checked over HTTPS
make token                 # your first sign-in, in a private terminal
```

[Deployment](deployment.md) covers the tunnel, sign-in and the first duck. [Prepare a MicroDuck](microduck-setup.md) once on each duck for community moves, the floor map and its voice.

## Stay safe

> [!WARNING]
> A MicroDuck is a walking robot, and agents can move it once someone enables its controls.
>
> - Run it on the floor with space around it, never on a table.
> - Keep **Stop** in reach: Space, or **B** on a gamepad. It stops every duck and ends their games and combos. It does not cut servo power.
> - **Simulate** a move from someone else's account before you run it. On a real duck, agents only run moves that passed a rehearsal.
> - Speeds, head travel and body lean follow [the robot's own limits](robot.md#how-far-it-moves). A walk or turn has no time limit, so stop one that goes wrong.
> - Charge the duck before long sessions.
