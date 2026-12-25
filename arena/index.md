# Team arena

Can four simulated ducks trade places in one room without touching?

Open **Arena** and find out. The four share one MuJoCo world, and each adjusts its route as the others move. It needs [two public files](https://cagataycali.github.io/quack-the-microduck/arena/#assets), and works on your own computer too. Only the owner can start it, and it sends no robot commands: the scene is a separate experiment with its own starting poses.

- **Crossing** trades opposite corners, **Orbit** rotates a square by 90 degrees, and **Wedge** brings the middle pair of a line forward.
- Each round is a new 8.4-second simulation to play back, pause, scrub or change in speed. Switch controllers to replay the same start. **New start** changes the seed.
- **Move targets** opens a top view. Pick a duck and click the ground, then choose **Run targets**. Marks must be 21 cm apart. Custom layouts are outside the validated presets.
- Contact, loss of balance and missed goals count as failures.

The four slots take the names and shell colors of your first four ducks. Missing ducks use labeled virtual stand-ins, and **Rotate roster** changes the names when you have more than four. **Stop** still applies to your flock. The dashboard URL with `#arena` opens it directly.

## Assets

Keep both files under `arena/` inside the instance data directory. For a dashboard started with `make start` this is `.data/local/arena/`. For a deployed dashboard it is `/data/<DUCK_ID>/arena/` inside the persistent volume. The server account needs read access. Weights stay outside the frontend and Git.

| File | Origin | SHA-256 for the tested version |
| --- | --- | --- |
| `velstand.onnx` | [Pollen VelStand](https://huggingface.co/pollen-robotics/microduck-policies/blob/df9dd1a8dc0d266234776c71637a34a3da255644/velstand.onnx) | `ce894d30b3343036d499bfac1102bdaa58d59a21c1b58401ecb70fb6a2f63e0a` |
| `actor.npz` | [Team Crossing](https://huggingface.co/cagataydev/microduck-team-crossing/blob/fb57a36416decaba74896845b20469119b6f8167/actor.npz) | `b859992bbd0ac4bb910fbfd1f3e468f14fce51713ceebc1cce4b59f2df94ffa9` |

The independent baseline requires only the gait. The MAPPO actor uses relative positions and velocities from MuJoCo. The central critic runs only during training. The gait drives all four bodies through the dashboard servo model at a shared 5 ms physics step. Arena poses and scores come from the server. The client displays 25 frames per second.

Both files are public. To install them for the dashboard on this computer, run this from the repository root:

```sh
mkdir -p .data/local/arena && (cd .data/local/arena &&
curl -fsSLo velstand.onnx https://huggingface.co/pollen-robotics/microduck-policies/resolve/df9dd1a8dc0d266234776c71637a34a3da255644/velstand.onnx &&
curl -fsSLo actor.npz https://huggingface.co/cagataydev/microduck-team-crossing/resolve/fb57a36416decaba74896845b20469119b6f8167/actor.npz &&
printf '%s  %s\n' ce894d30b3343036d499bfac1102bdaa58d59a21c1b58401ecb70fb6a2f63e0a velstand.onnx \
  b859992bbd0ac4bb910fbfd1f3e468f14fce51713ceebc1cce4b59f2df94ffa9 actor.npz | shasum -a 256 -c -)
```

Then check the weights with
`DUCK_ARENA_ASSETS="$PWD/.data/local/arena" .venv/bin/python -m pytest -q tests/test_arena.py`.
