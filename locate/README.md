# Find anything by name in the camera picture

This container is the other choice beside YOLOX. Send it a picture and up to 80 names, and it answers with boxes. It runs NVIDIA's LocateAnything-3B on your own GPU. It has no network, keeps no picture, and logs neither the pictures nor what people look for.

**The model is for research and evaluation only.** Its [NVIDIA License](https://huggingface.co/nvidia/LocateAnything-3B/blob/c32291ca5e996f5a7a485845b4f57a233936bba0/LICENSE) does not allow commercial use. That is why it is neither in this repository nor in the image: you download it yourself, and its license comes with it. Our code here is MIT.

## Set it up

[Choose what it recognises](../docs/deployment.md#choose-what-it-recognises) has the commands. You need:

- an NVIDIA GPU with about 12 GB of free memory and a driver for CUDA 13
- the [NVIDIA Container Toolkit](https://docs.nvidia.com/datacenter/cloud-native/container-toolkit/latest/install-guide.html), set up for Docker
- 15 GB of disk, of which 7.7 GB are the model

We have run it on a Jetson AGX Thor only. If it works on yours, or does not, please [tell us](https://github.com/cagataycali/quack-the-microduck/issues).

`Ready` in its log (`docker logs microduck-duck-locate-1`) says that it has the model. Until then, and while it looks at another picture, it answers 503. Nobody waits in line, because by then the picture would be old.

## Ask it

It listens on the Unix socket `/run/locate/finder.sock`.

| Request | Answer |
| --- | --- |
| `GET /health` | `{"ready": true, "model": "...", "revision": "...", "scores": false}` |
| `POST /locate` with `{"image": "<JPEG in base64>", "words": ["sock", "white basket"]}` | `{"boxes": [{"label": "sock", "box": [0.31, 0.8, 0.55, 0.99], "score": null}], "took_ms": 350, "cut": false}` |

Corners go from 0 to 1: left, top, right, bottom. A label is the word exactly as you sent it. `score` is always `null`, because the model gives none. `cut` says that an answer was ended early. 422 means that the picture or the words are no good.

Any other model that answers like this can take its place.

## How it decides

- **Every name is a row of its own.** All rows share one look at the picture, so no name gets lost behind another.
- **A name counts when the model is surer than usual.** It sees a cup or a table nearly everywhere, and a broom hardly ever. `USUAL` in `answer.py` holds what is usual for each name, measured on 45 pictures of one home. In a list of more than six names it has to be surer than for names that somebody typed.
- **A thing has one name.** Where boxes of two names share more than 80 %, the surer name stays.
- **An answer ends where the model ends it.** NVIDIA's own decoder goes on and adds wrong boxes.

## How fast and how good

Measured on a Jetson AGX Thor with pictures of 960 x 540 from a duck's camera, in one home:

| Names | Median | 95 % |
| --- | --- | --- |
| 1 | 0.26 s | 0.50 s |
| 4 | 0.39 s | 0.57 s |
| 10 | 0.57 s | 0.75 s |
| 20 | 0.67 s | 0.86 s |
| 40 | 0.85 s | 1.07 s |
| 65 | 1.19 s | 1.89 s |

In fuller rooms 65 names took 1.54 s (median) and 2.25 s (95 %).

On the 45 pictures, with the names that both models know:

| | Right | Missed | Wrong |
| --- | --- | --- | --- |
| Locate Anything, asked for 65 names | 30 | 10 | 8 |
| YOLOX | 13 | 27 | 9 |

With all 65 names it found about half of what was there. Small things on the floor are harder in a long list: it found 5 of 38 socks, and more when only `sock` was asked for. The limits in `answer.py` were set on the same pictures, so expect a little less elsewhere. **Do not let a robot act on a box alone.**
