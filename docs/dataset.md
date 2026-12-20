# Run dataset

Open **Run dataset** in the header to review a run. Pick a duck and an outcome to filter the list. Choose a run to replay it, check commands and safety limits, give it a task, and record an outcome and a note. Use **Export ZIP** for one run or **Export filtered** for the entire selection across pages.

## Capture

Automatic recording starts with an accepted dashboard command. Each duck gets its own timeline. A shared group ID links ducks that start together and consecutive two-minute segments of long sessions. The recorder follows combos, active effects, games and driving. It closes after one idle second or when control ends. Moving agent turns record their source tool and the resolved controls. A command acknowledgement alone leaves the outcome unrated.

Live Thinker expressions use the source `thinker` and tool `duck_expression`. Browser video, microphone audio and live replies stay out of the dataset. The separate **Robot camera** option can still save the duck’s own camera frames during a run.

Idle chat, rejected commands, watching videos, rehearsals, maintenance and motion started outside this dashboard do not open runs. The **Record** control under **Telemetry** remains independent.

**Capture settings** apply to the dashboard. Automatic recording defaults to on, including guest controls. Tell guests before sharing control. Guest runs use the source `guest` without invitation details. The owner can pause recording and separately opt into two kinds of additional data.

- **Robot camera** stores fresh JPEGs available during runs. The recorder uses the existing feed. A frame older than 250 ms or larger than 1 MiB is missing. Repeated observations reference one image. The simulation stores scene state and can reconstruct its head view offline.
- **Chat and Telegram text for actions** can retain the full instruction, public tool response and assistant answer with Markdown and line breaks. The filter drops an entire field if it detects a possible secret or URL. Basic secret filtering cannot detect all personal information. Voice, private instructions, internal reasoning, memory history, uploaded chat images and microphone audio are excluded.

Review before sharing. Settings apply to future capture. Delete saved runs separately, including after removing a duck. Recordings stay on the dashboard until you export or sync them. Protect the data volume and its backups.

## Sync to Hugging Face

1. Choose **Run dataset** and filter by duck or outcome, or open a single run. Save any review changes first.
2. Expand **Sync to Hugging Face**. Enter the dataset ID `owner/name` or its Hugging Face dataset URL. Use a [write token](https://huggingface.co/settings/tokens) authorized for the destination. The dashboard remembers the repository in this browser and uses the token for the current transfer only.
3. For a new dataset, select **Create a private dataset if missing**. Existing public destinations require separate confirmation. Verify the run count and choose **Sync**. Matching runs include all pages and exclude active recordings.
4. Reopen the panel to check progress. The server compares file hashes and verifies each commit. Retry after a failure or restart to pick up missing files. One transfer can run at a time. Training is a separate step.

Each run has a complete `microduck/runs/ab/<run_id>.zip` archive and a matching `microduck/ecot/ab/<run_id>.jsonl` example, where `ab` is the first two characters of the run ID. Each archive contains one episode, so use `run_id` across files. The landing repository may already contain other data. Reserve these paths for Duck. Review edits replace that run’s files in a new commit. Removing a run locally leaves the uploaded files and their Git history intact. Use a private destination for sensitive data and review images and labels before sharing.

## Files and timing

The capture process samples at a nominal 10 Hz. Actual times are preserved. A bounded queue feeds a background SQLite writer in `runs.db` alongside the dashboard database. The writer commits in batches roughly every 200 ms. Abrupt shutdown can lose a pending batch. On restart, partially committed runs are marked interrupted. A storage failure, an overfull queue or less than 1 GiB free pauses capture. Check disk space and restart the dashboard to resume. Old runs are never automatically pruned. SQLite can reuse freed pages after deletion.

The [ECoT paper](https://arxiv.org/abs/2407.08693) connects language, visual grounding and actions. These exports provide observed transitions and reviewer labels for preparing that kind of data. They do not generate explanations of intent.

Each ZIP contains `schema.json` and one `episodes/<id>/` folder per run.

| File | Contents |
| --- | --- |
| `run.json` | Duck, mode, group, source, model, wall time, task, outcome, notes, duration and end status |
| `frames.jsonl` | Joint angles, optional targets, currents and velocities, requested and applied twists, limits, policy, safety, detections, battery, optional scene pose and image reference |
| `events.jsonl` | Accepted command arguments, combo step indices, policy source when available, agent tool associations and results, releases and stops |
| `ecot.json` | A ChatML-style task and normalized control calls paired with observed results, inclusive frame spans, action chunks and annotations |
| `camera/*.jpg` | Optional head camera observations |

`ts` is Unix time. Relative `t` and `image_t` are seconds from the monotonic start. `state_age` is the age of the latest device update. `frame_index` identifies the last sample at or before a command. An action span starts with the next available sample and ends at the next command boundary. Very short commands can share a sample. Use the raw events for exact ordering. The applied twist reports the velocity selected by the controller. Use a separate odometry source to estimate actual displacement. Simulated joints and camera views come from the simulator.

## Convert offline

Use the [LeRobot v3](https://huggingface.co/docs/lerobot/en/lerobot-dataset-v3) writer from a separate environment. From the project root, choose a new destination directory.

```sh
uv run --no-project --python 3.12 --with lerobot==0.5.1 scripts/export_dataset.py duck-runs.zip --output .data/drive --mode sim
```

The converter accepts multiple ZIPs and skips duplicate IDs, interrupted sessions, missing actions, stale measurements and timing gaps. It expects one observation per 100 ms interval and keeps the actual time of each sample. It saves one episode per segment. `observation.state` has 15 joint angles in radians. The default `action` contains forward and lateral speed in m/s and yaw rate in rad/s. For expressions and posture policies, `--action targets` selects the 15 servo targets in radians where available. These samples are intended for post-training at dashboard rate. The firmware control loop runs at a different rate.

Use `--outcome success` to select reviewed examples. Use `--mode robot --camera` to require complete camera coverage. The camera feature is RGB at 320 × 240. For synthetic head views, install the frontend dependencies and Chromium once.

```sh
(cd frontend && npm ci && npx playwright install chromium)
uv run --no-project --python 3.12 --with lerobot==0.5.1 scripts/export_dataset.py duck-runs.zip --output .data/sim-vision --render-sim --action targets
```

The renderer uses the local practice room, saved joint angles, body pose and toy positions. It runs in an offline browser and accepts simulated runs only. LeRobot uses a regular 10 Hz clock. The `timing` feature preserves observed elapsed time and telemetry age. `quality` records limits, falls and simulation mode. `reasoning/episode_*.ecot.json` links annotations and control spans to the chosen actions and identifies the image source. Raw frame and event timelines stay alongside it.
