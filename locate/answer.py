"""The words that go to LocateAnything, and the boxes that come back. Needs no model.

The model answers in text, with corners from 0 to 1000:
    <ref>sock</ref><box><312><144><688><902></box><box><10><20><30><40></box><|im_end|>
    <ref>sock</ref><box>none</box><|im_end|>
It gives no scores, so none are reported. How likely "none" was is known, though. It says little by itself, since the
model is less sure of some words than of others, so it is compared with what is usual for the word (USUAL)."""

import math
import re

# What one request may ask for.
WORDS, LENGTH = 80, 60
# Boxes kept for one word. The same thing named over and over is a sign that the model is stuck.
MOST = 20
# Boxes of one word that share more than this are one thing.
SAME = 0.8
# Thinner than this, in thousandths of the picture, is no box.
THIN = 3
# Up to this many words were typed by somebody; more is a list of everything a home may have, most of it not there.
FEW = 6
# How much surer than usual the model has to be, for words that were typed and for a long list.
TYPED, LISTED = 2, 4
# A box over more than this part of the picture has to be surer still.
LARGE = 0.15
# How unsure the model is about a word when the thing is not there, as log-odds of its own "none". It sees a cup or a
# table nearly everywhere, and a broom hardly ever. Measured on 45 pictures of one home, drawn towards the mean.
USUAL = {
    "person": -0.8, "cat": 2.5, "dog": 2.2, "chair": 0.2, "table": -2.2, "desk": -0.2, "sofa": 1.2, "couch": 1.3,
    "bed": 1.3, "shelf": -0.1, "cabinet": -1.0, "drawer": 0.9, "door": -0.2, "window": 0.5, "curtain": 0.0,
    "rug": 0.6, "lamp": 1.0, "tv": -1.0, "monitor": -0.2, "laptop": 0.7, "keyboard": 2.1, "computer mouse": 1.7,
    "phone": 1.1, "remote control": 1.5, "book": -0.9, "paper": 0.6, "pen": 1.2, "cup": -0.6, "bottle": -0.7,
    "plate": 0.5, "bowl": 0.4, "bag": 0.6, "backpack": -0.2, "suitcase": -0.5, "cardboard box": 0.0, "basket": 0.8,
    "white basket": 0.8, "sock": -0.1, "shoe": -0.5, "slipper": 0.2, "clothes": 0.6, "towel": 0.4, "blanket": -0.2,
    "pillow": 0.4, "toy": 0.6, "ball": 0.6, "plant": 1.6, "vase": 0.7, "trash can": 1.2, "cable": 0.6,
    "power strip": 0.9, "charger": -0.4, "speaker": -0.4, "headphones": -0.2, "camera": 1.2, "tool": -0.2,
    "3d printer": 1.0, "filament spool": 0.7, "printed sign": 1.1, "duck robot": 1.6, "picture frame": 0.8,
    "mirror": 1.1, "clock": 1.2, "fan": 0.8, "vacuum cleaner": 0.0, "broom": 3.0, "stairs": 1.3,
}  # fmt: skip
OTHERS = 0.5
ASK = "Locate all the instances that matches the following description: "

BOX = re.compile(r"<box>(.*?)(?:</box>|$)", re.S)
CORNERS = re.compile(r"<(\d{1,4})>")


def clean(word):
    """A word as the model may read it: without its own marks and without control characters."""
    word = re.sub(r"<[^>]*>?|[>|]", " ", word)
    return " ".join("".join(c if c.isprintable() else " " for c in word).split()).strip(" .,;")


def check(words):
    """The words as they were sent, each once, if they make a question."""
    if not isinstance(words, list) or not 0 < len(words) <= WORDS:
        raise ValueError(f"Send a list of 1 to {WORDS} words")
    if not all(isinstance(word, str) and len(word) <= LENGTH and clean(word) for word in words):
        raise ValueError(f"Every word needs 1 to {LENGTH} characters")
    return list(dict.fromkeys(words))


def limits(words):
    """For each word, how unsure the model may be (log-odds of "none") for its boxes to count."""
    return [
        USUAL.get(clean(word).lower(), OTHERS) - (LISTED if len(words) > FEW else TYPED) for word in words
    ]


def surer(none, limit, box):
    """How much surer than needed the model is of a box, with corners from 0 to 1000. Below zero it does not count."""
    none = min(max(none, 1e-5), 1 - 1e-5)
    part = max(0, box[2] - box[0]) * max(0, box[3] - box[1]) / 1e6
    return limit - math.log(none / (1 - none)) - 4 * max(0, part - LARGE)


def tidy(found):
    """One name for each thing. `found` holds how sure a word was, the word and the box. Where boxes of different words
    share more than SAME, the word that was the furthest above its limit stays, and the first one when they are even."""
    kept = []
    for one in sorted(found, key=lambda one: -one[0]):
        if not any(one[1] != old[1] and shared(one[2], old[2]) > SAME for old in kept):
            kept.append(one)
    return [one for one in found if one in kept]


def shared(a, b):
    """How much of two boxes is common to both, from 0 to 1."""
    both = max(0, min(a[2], b[2]) - max(a[0], b[0])) * max(0, min(a[3], b[3]) - max(a[1], b[1]))
    return both / ((a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - both or 1)


def read(text):
    """The answer for one word: its boxes with corners from 0 to 1, and whether the answer broke off."""
    boxes = []
    for inside in BOX.findall(text):
        corners = [int(n) for n in CORNERS.findall(inside)]
        if len(corners) != 4 or max(corners) > 1000:
            continue
        x0, x1 = sorted(corners[::2])
        y0, y1 = sorted(corners[1::2])
        box = [x0 / 1000, y0 / 1000, x1 / 1000, y1 / 1000]
        if min(x1 - x0, y1 - y0) < THIN or any(shared(box, old) > SAME for old in boxes):
            continue
        boxes.append(box)
        if len(boxes) == MOST:
            break
    return boxes, "<|im_end|>" not in text
