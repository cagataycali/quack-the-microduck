"""What is in a camera frame: YOLOX-s, Apache-2.0 (github.com/Megvii-BaseDetection/YOLOX), trained on COCO.

People, animals and everyday things. It runs on the dashboard's own CPU with onnxruntime. The weights are
fetched into the image at build time (see the Dockerfile), or to the path in DUCK_DETECTOR."""

import io
import os
from pathlib import Path

import numpy as np
from PIL import Image

SIZE = 640
STRIDES = (8, 16, 32)
# Scores below this are left out, and boxes of one kind overlapping more than NMS are one thing.
LEAST, NMS = 0.45, 0.45
MODEL = Path(os.environ.get("DUCK_DETECTOR", Path(__file__).parent.parent / "models" / "yolox_s.onnx"))
COCO = [
    "person",
    "bicycle",
    "car",
    "motorcycle",
    "airplane",
    "bus",
    "train",
    "truck",
    "boat",
    "traffic_light",
    "fire_hydrant",
    "stop_sign",
    "parking_meter",
    "bench",
    "bird",
    "cat",
    "dog",
    "horse",
    "sheep",
    "cow",
    "elephant",
    "bear",
    "zebra",
    "giraffe",
    "backpack",
    "umbrella",
    "handbag",
    "tie",
    "suitcase",
    "frisbee",
    "skis",
    "snowboard",
    "sports_ball",
    "kite",
    "baseball_bat",
    "baseball_glove",
    "skateboard",
    "surfboard",
    "tennis_racket",
    "bottle",
    "wine_glass",
    "cup",
    "fork",
    "knife",
    "spoon",
    "bowl",
    "banana",
    "apple",
    "sandwich",
    "orange",
    "broccoli",
    "carrot",
    "hot_dog",
    "pizza",
    "donut",
    "cake",
    "chair",
    "couch",
    "potted_plant",
    "bed",
    "dining_table",
    "toilet",
    "tv",
    "laptop",
    "mouse",
    "remote",
    "keyboard",
    "cell_phone",
    "microwave",
    "oven",
    "toaster",
    "sink",
    "refrigerator",
    "book",
    "clock",
    "vase",
    "scissors",
    "teddy_bear",
    "hair_drier",
    "toothbrush",
]
LABELS = [name.replace("_", " ") for name in COCO]
ANIMALS = {"bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe"}


def grid():
    cells, strides = [], []
    for stride in STRIDES:
        side = SIZE // stride
        ys, xs = np.meshgrid(np.arange(side), np.arange(side), indexing="ij")
        cells.append(np.stack([xs, ys], -1).reshape(-1, 2))
        strides.append(np.full((side * side, 1), stride))
    return np.concatenate(cells).astype(np.float32), np.concatenate(strides).astype(np.float32)


CELLS, CELL_STRIDES = grid()


def decode(raw, scale, width, height):
    """YOLOX's raw output, one row per anchor point, into boxes on the original picture, as
    (label, score, x0, y0, x1, y1) with corners from 0 to 1."""
    raw = raw.reshape(-1, 5 + len(LABELS))
    centre = (raw[:, :2] + CELLS) * CELL_STRIDES
    size = np.exp(raw[:, 2:4]) * CELL_STRIDES
    scores = raw[:, 4:5] * raw[:, 5:]
    kind = scores.argmax(1)
    score = scores[np.arange(len(kind)), kind]
    keep = score >= LEAST
    corners = np.concatenate([centre - size / 2, centre + size / 2], 1)[keep] / scale
    kind, score = kind[keep], score[keep]
    found = []
    for k in np.unique(kind):
        mine = np.where(kind == k)[0]
        order = mine[np.argsort(-score[mine])]
        while len(order):
            best, order = order[0], order[1:]
            found.append((best, k))
            if not len(order):
                break
            a, b = corners[best], corners[order]
            w = np.clip(np.minimum(a[2], b[:, 2]) - np.maximum(a[0], b[:, 0]), 0, None)
            h = np.clip(np.minimum(a[3], b[:, 3]) - np.maximum(a[1], b[:, 1]), 0, None)
            overlap = (
                w * h / ((a[2] - a[0]) * (a[3] - a[1]) + (b[:, 2] - b[:, 0]) * (b[:, 3] - b[:, 1]) - w * h)
            )
            order = order[overlap <= NMS]
    boxes = []
    for best, k in found:
        x0, y0, x1, y1 = corners[best]
        boxes.append(
            (
                LABELS[k],
                round(float(score[best]), 3),
                *(
                    round(float(np.clip(v, 0, 1)), 4)
                    for v in (x0 / width, y0 / height, x1 / width, y1 / height)
                ),
            )
        )
    return sorted(boxes, key=lambda b: -b[1])


class Detector:
    """Loaded on first use, so a dashboard without the weights runs as before."""

    def __init__(self, path=MODEL):
        self.path, self.session = Path(path), None

    def ready(self):
        return self.path.is_file()

    def __call__(self, picture):
        if self.session is None:
            import onnxruntime as ort

            options = ort.SessionOptions()
            options.intra_op_num_threads = max(1, min(4, (os.cpu_count() or 2) // 2))
            self.session = ort.InferenceSession(str(self.path), options, providers=["CPUExecutionProvider"])
        image = Image.open(io.BytesIO(picture)).convert("RGB")
        width, height = image.size
        scale = min(SIZE / width, SIZE / height)
        fitted = image.resize((round(width * scale), round(height * scale)), Image.BILINEAR)
        canvas = np.full((SIZE, SIZE, 3), 114, np.float32)
        canvas[: fitted.height, : fitted.width] = np.asarray(fitted, np.float32)[:, :, ::-1]
        tensor = canvas.transpose(2, 0, 1)[None]
        name = self.session.get_inputs()[0].name
        raw = self.session.run(None, {name: tensor})[0]
        return decode(raw, scale, width, height)
