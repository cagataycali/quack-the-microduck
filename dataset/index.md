# Runs: watch again, rate and share

Whenever a duck does something, the dashboard records it, so you can watch it again and say how it went.

(Picture: One recorded run of a ball game, played again in 3D)

1. Open **Runs**. Find a run by its words, or filter by duck and outcome.
2. Choose a run to replay it in 3D, video and sound, and to check commands and safety limits.
3. Say how it went, what it was about, and add a note.
4. Share it if you like. **Share this run** saves one run as a ZIP file. **Share these runs** at the end of the list saves the entire selection across pages.
5. **Delete run** asks first. There is no way back.

## Check the printed lane

Open a run and choose **Show camera** if you are watching the 3D view. Pause and expand **AprilTags** below the picture to see the IDs, pixel positions and lane fit for that sample. Choose **First lane fit** to pause on the first picture that passes both geometry checks. The totals count each camera image once. A picture without a measurement has no overlay. Only the camera sharing option includes these observations in an export.

In `frames.jsonl`, `apriltags` refers to the JPEG at `image_t`, which can precede the joint measurement at `t`. Match by timestamp and skip repeated image indices when counting independent observations. A missing or null field means no reading. An empty `tags` array means the detector saw no 36h11 tags. Coordinates start at the middle of the top left pixel of the JPEG and increase right and down. `corners_px` goes from the tag's own top left corner to its top right, bottom right and bottom left. `axes_px` has the tips of the arrows X (to the tag's right), Y (to its top) and Z (out of its face), which start at `center_px`. It is null without a calibrated lens and missing in older runs. `name` and `distance_m`, from the camera to the tag's middle, are known for tags of the [printed set](https://cagataycali.github.io/microduck-objects/) and assume its original sizes. The arrows show directions. On a small tag they are drawn longer than its side.

- The four 40 mm floor tags 194–197 define a plane. The basket sign 198 is upright and excluded. Missing or repeated floor IDs, inconsistent corners or a bar outside the picture leave `lane` null. The maximum corner residual must be at most 2 mm, and at most 3 mm when predicting each tag from the other three. These checks measure agreement with the layout. They do not guarantee physical accuracy.
- `lane.image_to_lane` maps a pixel on the deck to millimetres towards the basket and left of the centre line, measured from the near edge. For `lens_corrected` readings, undistort the pixel first using the supplied JPEG-scale `camera_matrix` and `distortion`. Keep the result in pixel coordinates. Multiply the matrix by `[u, v, 1]` and divide by the third component.
- `lane.bar_px` outlines the printed reference at (65, 0) mm. `bar_camera_mm` estimates its centre relative to a calibrated camera, in right, down and forward order. It is null without a consistent camera pose. It does not locate the sock or verify a grasp.

## Match readings with pictures

- `head_imu` is the newest reading of the sensor in the head, at most half a second old. `t_ns` is the robot's own clock. The program on the duck that keeps [its Wi-Fi networks](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#several-wi-fi-networks) brings it. Without that program it is null.
- `found` stands once for each answer of Locate Anything, in the frame whose picture it is about. The answer itself came about a second later, sometimes after the end of the run. Its own `image_t` is the exact moment it saw, at most 0.1 s from the picture of that frame. `words` is what somebody had asked for. When it is empty, the answer is about its list of things at home. Boxes are shares of the picture, without a score.
- Both `found` and `apriltags` belong to the camera. An export without the camera leaves them out.

## What is recorded

A run starts with an accepted command and ends after one idle second or when control ends. Combos, games and driving all count. Every run keeps:

- **Sensors** at 10 Hz: joints, servo targets, currents and velocities, odometry, the IMU in the body and the one in the head, the pose on the SLAM map, the planned route, the depth grid, sensor poses, safety, detections, impact guard, loop rate and battery.
- **Camera frames**: one JPEG per sample, from the existing feed.
- **What is in the picture**: every [AprilTag](https://cagataycali.github.io/quack-the-microduck/dataset/#check-the-printed-lane) with corners, name and distance, and the boxes of [Locate Anything](https://cagataycali.github.io/quack-the-microduck/deployment/#choose-what-it-recognises) where that is set up. It looks for as long as a run records, also when nobody watches.
- **What it touches**: an [NFC tag](https://cagataycali.github.io/quack-the-microduck/agents/#nfc-tags) held to its head or put into its beak, when, and what is written on it. Passwords and links are left out.
- **Video**: every frame a real duck's camera sends, at its own frame rate, as H.264 in an MP4.
- **Sound**: a real duck's microphone through its [audio bridge](https://cagataycali.github.io/quack-the-microduck/duck-audio/), as a 16 kHz WAV. With no bridge connected, the run has no sound.
- **Text**: what you asked in chat, on Telegram or by voice, what the agent said and reasoned before each command, public tool responses and its answer.

The browser's own camera and microphone and the sound of voice replies stay out. So do idle chat, rejected commands, watching videos, rehearsals, maintenance and motion started outside this dashboard.

Recording is on by default, also while guests drive, so tell them before sharing control. The owner can pause it in **Runs → Recording**. Old runs are never deleted automatically; delete them yourself, including after removing a duck.

**The finer points of recording**

- Each duck gets its own timeline. A shared group ID links ducks that start together and consecutive two-minute segments of long sessions. Moving agent turns record their source tool and the resolved controls. A command acknowledgement alone leaves the outcome unrated.
- Live Thinker expressions use the source `thinker` and tool `duck_expression`, with the Thinker's reason as the thought. Guest runs use the source `guest` without invitation details.
- A take with **Record** under **Details** also keeps a run open for as long as it records, with the source `recording`, so the take's camera frames and sensors land in the run too. Commands during a take open their own runs in the same way as without one.
- A camera frame older than 250 ms or larger than 1 MiB is missing, and so are the first frames while the video link opens. Repeated observations reference one image. Each video frame keeps the time it arrived, measured from the run's start.
- The first sound sample is the run's start. A run opens the bridge's microphone while it records and shares it with voice calls and the Thinker.
- A voice request is what the voice model heard you say, and its answer is what the duck said back. Text keeps its Markdown and line breaks. Private instructions, memory history and uploaded chat images are excluded.
- While a run records, the dashboard keeps the duck's map and depth streams on, and keeps the camera coming even when no browser is watching. The simulation records scene state instead of a camera and can reconstruct its head view offline.

## What leaves the dashboard

A run stays on the dashboard until you export or sync it. **Share for training** in **Runs → Recording** then decides what goes along. Sensors and commands always do. These three are on by default; turn one off to leave it out:

- **Camera frames and video** include the JPEGs, AprilTag readings and the MP4.
- **Microphone sound**: the WAV.
- **Agent text and thoughts**: the request, the agent's thoughts and reasoning, tool responses and answer. Without it, a run's task falls back to the command's title unless a reviewer wrote one.

`run.json` lists what was shared under `shared`.

> [!WARNING]
> Runs show your home. Look at the pictures and the text before you share them. A filter drops an entire text field if it detects a possible secret or URL, but it cannot detect all personal information. Protect the data volume and its backups. Deleting a run deletes its video and sound.

## Sync to Hugging Face

On a deployed dashboard, runs can go straight to a dataset of yours.

1. Open **Runs** and search or filter, or open a single run. Save any review changes first.
2. Choose **Share** and go to **Sync to Hugging Face**. Enter the dataset ID `owner/name` or its Hugging Face dataset URL. Use a [write token](https://huggingface.co/settings/tokens) authorized for the destination. The dashboard remembers the repository in this browser and uses the token for the current transfer only.
3. For a new dataset, select **Create a private dataset if missing**. Existing public destinations require separate confirmation. Verify the run count and choose **Sync**. Matching runs include all pages and exclude active recordings.
4. Reopen the page to check progress. The server compares file hashes and verifies each commit. Retry after a failure or restart to pick up missing files. One transfer can run at a time. Training is a separate step.

Review edits replace that run’s files in a new commit. Removing a run locally leaves the uploaded files and their Git history intact, so use a private destination for sensitive data.

**Where the files go**

Each run has a complete `microduck/runs/ab/<run_id>.zip` archive and a matching `microduck/ecot/ab/<run_id>.jsonl` example, where `ab` is the first two characters of the run ID. Each archive contains one episode, so use `run_id` across files. The landing repository may already contain other data. Reserve these paths for Duck.

## Files and timing

The rest of this page is for people who work with the data.

**How a run is captured**

The capture process samples at a nominal 10 Hz. Actual times are preserved. A bounded queue feeds a background SQLite writer in `runs.db` alongside the dashboard database. The writer commits in batches roughly every 200 ms. Abrupt shutdown can lose a pending batch. On restart, partially committed runs are marked interrupted. A storage failure, an overfull queue or less than 1 GiB free pauses capture. Check disk space and restart the dashboard to resume. SQLite can reuse freed pages after deletion.

**How a thought finds its moment in the video**

The [ECoT paper](https://arxiv.org/abs/2407.08693) connects language, visual grounding and actions. Each run's `ecot.json` follows that chain: the request, then for each command what the agent said and reasoned before it, the command itself and what the duck observed after it. Each command's `_meta.time_span` gives its start and end in seconds from the run's start, the clock `camera.mp4` and `microphone.wav` use, so you can play the moment each thought led to. `media` names both files in the archive. A synced run's files are in its `microduck/runs/` archive.

Thoughts come from the agent's own words and, for models that share it, its reasoning. Manual commands have none. The dashboard records them as they happen and does not write explanations afterwards.

Each ZIP contains `schema.json` and one `episodes/<id>/` folder per run.

| File | Contents |
| --- | --- |
| `run.json` | Duck, mode, group, source, model, wall time, task, command title, outcome, notes, duration and end status, what was shared, `footage`, and `setup`: the camera's size, rotation and calibrated intrinsics, the robot model's sensor geometry with each depth zone's direction, and the depth sensor |
| `frames.jsonl` | Joint angles, optional targets, currents and velocities, requested and applied twists, limits, policy, safety, battery and image reference. Odometry, body IMU, the pose on the SLAM map or why it is unknown, the planned route, the depth grid, camera, depth and head IMU poses on the body, hearing, impact guard and control loop rate. Detections from the robot's detectors and YOLOX. Optional scene pose |
| `events.jsonl` | Accepted command arguments, combo step indices, policy source when available, agent tool associations and results, the agent's `thought` and `reasoning` before a command, NFC tags (`nfc`), releases and stops |
| `ecot.json` | A ChatML-style task, then each control call with the agent's thought as its content and reasoning as `reasoning_content`, paired with observed results. Inclusive frame spans, time spans in the video and sound, the `media` files, action chunks and annotations |
| `camera/*.jpg` | Head camera observations, one per sample, when the camera is shared |
| `camera.mp4` | The head camera at its own frame rate, H.264, timestamps in seconds from the run's start, when the camera is shared. `run.json` `footage.video` gives its frames, measured frame rate, size and first and last times |
| `microphone.wav` | The duck's microphone, 16 kHz mono, starting at the run's start, when sound is shared. `run.json` `footage.audio` gives its length and how much of it was heard |

**What the clocks and indices mean**

`ts` is Unix time. Relative `t` and `image_t` are seconds from the monotonic start. `state_age` is the age of the latest device update. `frame_index` identifies the last sample at or before a command. An action span starts with the next available sample and ends at the next command boundary. Very short commands can share a sample. Use the raw events for exact ordering. The applied twist reports the velocity selected by the controller. `odom` is the robot's own estimate of where it went since it started, and `map_pose` places it on the SLAM map. `schema.json` describes each field and its units. Simulated joints and camera views come from the simulator. Values that are not finite numbers are saved as null.

## Convert offline

Use the [LeRobot v3](https://huggingface.co/docs/lerobot/en/lerobot-dataset-v3) writer from a separate environment. From the project root, choose a new destination directory.

```sh
uv run --no-project --python 3.12 --with lerobot==0.5.1 scripts/export_dataset.py duck-runs.zip --output .data/drive --mode sim
```

**What a sample holds, and what is skipped**

The converter accepts multiple ZIPs and skips duplicate IDs, interrupted sessions, missing actions, stale measurements and timing gaps. It expects one observation per 100 ms interval and keeps the actual time of each sample. It saves one episode per segment. `observation.state` has 15 joint angles in radians. The default `action` contains forward and lateral speed in m/s and yaw rate in rad/s. For expressions and posture policies, `--action targets` selects the 15 servo targets in radians where available. These samples are intended for post-training at dashboard rate. The firmware control loop runs at a different rate.

- `--outcome success` selects reviewed examples.
- `--mode robot --camera` requires complete camera coverage. The camera feature is RGB at 320 × 240.
- `--sensors` adds `observation.odometry` (x, y in metres and yaw) and `observation.imu` (gyro and orientation quaternion), and skips runs without them. Every other measurement stays in the raw frames next to each episode.

For synthetic head views, install the frontend dependencies and Chromium once.

```sh
(cd frontend && npm ci && npx playwright install chromium)
uv run --no-project --python 3.12 --with lerobot==0.5.1 scripts/export_dataset.py duck-runs.zip --output .data/sim-vision --render-sim --action targets
```

**How the synthetic views are made**

The renderer uses the local practice room, saved joint angles, body pose and toy positions. It runs in an offline browser and accepts simulated runs only. LeRobot uses a regular 10 Hz clock. The `timing` feature preserves observed elapsed time and telemetry age. `quality` records limits, falls and simulation mode. `reasoning/episode_*.ecot.json` links annotations and control spans to the chosen actions and identifies the image source. Raw frame and event timelines stay alongside it.
