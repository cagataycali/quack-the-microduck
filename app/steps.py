import math
import re
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path

from . import beak
from .protocol import LIGHTS, SOUNDS, TRACKS, Refused
from .tags import called, number_of

# The duck's own pad limits, robotd's [pad_drive] defaults: 0.4 m/s forward, 0.3 m/s backward or sideways and
# 1 rad/s of turn. Its walking policy was trained on this range. Walks and turns use all of it.
TOP_SPEED, BACK_SPEED, SIDE_SPEED, TURN_RATE = 0.4, 0.3, 0.3, 1.0
WALK_SPEED = TOP_SPEED
# A turn eases off over its last TURN_EASE seconds, down to TURN_SLOWEST of the rate, to stop at its angle.
TURN_EASE, TURN_SLOWEST = 0.4, 0.3
# From a standstill the official walk never started backward, slowly or turning on the spot, yet always started
# at once stepping to its right, and then followed any command. Stepping to its left never started it.
# So a moving command whose legs stay still gets a short nudge to the right (negative y): at once for
# those, after STILL_SECONDS for anything else. Any other walking policy gets no nudge.
KICK_SIDE, KICK_SECONDS, STILL_SECONDS, KICK_BELOW = -0.2, 0.6, 1.0, 0.2
# Leg joints in the robot's joint order, and how far one of them moves between readings when it steps.
LEGS, STEP_SWING = (0, 1, 2, 3, 4, 10, 11, 12, 13, 14), 0.1


def joint_reach(*names):
    """Each joint's travel in whole degrees, from the duck's own model."""
    joints = {
        j.get("name"): j.get("range")
        for j in ET.parse(Path(__file__).parent / "physics" / "duck.xml").iter("joint")
    }
    return [tuple(round(math.degrees(float(v))) for v in joints[name].split()) for name in names]


# The head can go as far as its joints do. As on the duck's own pad, the walking policy decides how far it
# really turns while walking.
REACH = dict(
    zip(("neck", "pitch", "yaw", "roll"), joint_reach("neck_pitch", "head_pitch", "head_yaw", "head_roll"))
)
# The body pose the policy was trained on, robotd's [pad_body] defaults: height in millimetres, lean in degrees.
POSE = {"height": (-25, 10), "roll": (-15, 15), "pitch": (-15, 15)}
EXAMPLES = "curious, chirp, look left, lean right, crouch, red light, walk forward 2, turn right 90 degrees, sit, wait 1"

LEANS = {
    "left": (-12, 0),
    "right": (12, 0),
    "forward": (0, 12),
    "forwards": (0, 12),
    "back": (0, -12),
    "backward": (0, -12),
    "backwards": (0, -12),
}
HEIGHTS = {
    "crouch": POSE["height"][0],
    "crouch down": POSE["height"][0],
    "squat": POSE["height"][0],
    "get low": POSE["height"][0],
    "stretch": POSE["height"][1],
    "stretch up": POSE["height"][1],
    "stand tall": POSE["height"][1],
    "straighten": 0,
    "straighten up": 0,
    "stand straight": 0,
}
SEATS = {"sit": "sit", "sit down": "sit", "stand": "stand", "stand up": "stand", "get up": "stand"}
AHEAD = {"ahead", "forward", "forwards", "center", "centre", "straight", "straight ahead"}
WAYS = {
    "forward": (1, 0),
    "forwards": (1, 0),
    "ahead": (1, 0),
    "back": (-1, 0),
    "backward": (-1, 0),
    "backwards": (-1, 0),
    "left": (0, 1),
    "right": (0, -1),
}
LEADING = re.compile(
    r"^(?:(?:and|then|please|now|do|does|play|act|be|feel|show|perform|make|say|a|an|the|some) )+"
)


@dataclass(frozen=True)
class Step:
    kind: str
    label: str
    name: str = ""
    seconds: float = 0
    x: float = 0
    y: float = 0
    turn: float = 0
    # Radians a turn should cover by the duck's own heading. 0 turns for a fixed time.
    angle: float = 0
    yaw: float = 0
    pitch: float = 0
    roll: float = 0
    height: float = 0
    level: float = 1
    # The motion of the beak that starts here, as (seconds, opening). The next step does not wait for its end.
    points: tuple = ()
    on: bool = True
    # A trip ends this far from its goal: a polite distance from a person or an animal.
    short: float = 0


def parse(text):
    if match := re.fullmatch(
        r"(?:move )?(?:the |your )?beak((?: +[\d.]+:[\d.]+)+)", text.lower().strip(" .!")
    ):
        return Step("mouth", "move beak", points=beak.course(at.split(":") for at in match[1].split()))
    words = " ".join(re.sub(r"[^\w.°-]", " ", text.lower()).split())
    words = LEADING.sub("", words)
    if not words or len(words) > 60:
        raise Refused(f"Write short steps such as {EXAMPLES}")
    if match := re.fullmatch(
        r"(?:wait|pause|hold|rest)(?: for)?(?: ([\d.]+) ?(?:s|sec|seconds?)?)?", words
    ):
        seconds = number(match[1], 1)
        return Step("wait", f"wait {seconds:g} s", seconds=seconds)
    if match := re.fullmatch(
        r"(?:look|face|glance) (?:to the )?([a-z ]+?)(?: ([\d.]+) ?(?:°|deg|degrees)?)?", words
    ):
        way, angle = match[1], match[2]
        if way in AHEAD:
            return Step("head", "look ahead", seconds=0.5)
        if way in ("left", "right"):
            low, high = REACH["yaw"]
            turn = number(angle, 35, high) if way == "left" else -number(angle, 35, -low)
            return Step("head", f"look {way}", seconds=0.5, yaw=turn)
        if way in ("up", "down"):
            low, high = REACH["pitch"]
            down = number(angle, 18, high) if way == "down" else -number(angle, 18, -low)
            return Step("head", f"look {way}", seconds=0.5, pitch=down)
    if match := re.fullmatch(
        r"(?:turn|spin|rotate)(?: around)?(?: (?:to the )?(left|right))?(?: for)?"
        r"(?: ([\d.]+) ?(s|sec|seconds?|°|deg|degrees)?)?",
        words,
    ):
        way, value, unit = match[1] or "left", match[2], match[3] or ""
        around = words.startswith("spin") or "around" in words
        angle = math.radians(360 if words.startswith("spin") else 180 if around else 90)
        if value:
            degrees = unit and not unit.startswith("s") or not unit and float_or_refuse(value) > 10
            angle = math.radians(float_or_refuse(value)) if degrees else 0
        seconds = round(max(0.2, angle / TURN_RATE if angle else float_or_refuse(value)), 1)
        label = f"turn {way} {math.degrees(angle):.0f}°" if angle else f"turn {way} {seconds:g} s"
        return Step("drive", label, seconds=seconds, turn=1 if way == "left" else -1, angle=angle)
    if match := re.fullmatch(r"(look|glance|face|turn)(?: (?:at|to|towards?))?(?: the)? (.+)", words):
        # Only its head, or all of it.
        body = match[1] in ("face", "turn")
        if (tag := number_of(match[2])) is not None:
            return Step("face", f"{'turn to' if body else 'look at'} {called(tag)}", str(tag), on=body)
    if match := re.fullmatch(
        r"(?:walk|go|move|step|waddle|march)(?: (?:to the )?([a-z]+))??(?: for)?(?: ([\d.]+) ?(?:s|sec|seconds?)?)?",
        words,
    ):
        way = match[1] or "forward"
        if way in WAYS:
            x, y = WAYS[way]
            seconds = number(match[2], 2)
            return Step("drive", f"walk {way} {seconds:g} s", seconds=seconds, x=x, y=y)
    if match := re.fullmatch(
        r"(?:go|walk|head|navigate|return|move)(?: back)? to (?:x )?(-?[\d.]+) ?m?(?: and| y)* (-?[\d.]+) ?m?",
        words,
    ):
        x, y = float_or_refuse(match[1]), float_or_refuse(match[2])
        return Step("go", f"go to ({x:.2f}, {y:.2f})", x=x, y=y)
    place = re.fullmatch(
        r"(?:go|walk|head|navigate|return|come)(?: back)? to (?:the |your |my )?([a-z][\w -]{0,40})", words
    )
    if place and place[1] not in WAYS:
        return Step("go", f"go to {place[1]}", place[1])
    if re.fullmatch(r"explore(?: the| your)?(?: room| home| house| map)?", words):
        return Step("explore", "explore")
    if re.fullmatch(r"(?:survey|look all around|look around the room|scan the room)", words):
        return Step("survey", "look all around")
    if match := re.fullmatch(r"lean (?:to the )?([a-z]+)(?: ([\d.]+) ?(?:°|deg|degrees)?)?", words):
        if match[1] in LEANS:
            roll, pitch = (
                math.copysign(number(match[2], 12, POSE[key][1] if v > 0 else -POSE[key][0]), v) if v else 0
                for key, v in zip(("roll", "pitch"), LEANS[match[1]])
            )
            return Step("pose", f"lean {match[1]}", seconds=0.9, roll=roll, pitch=pitch)
    if words in HEIGHTS:
        return Step("pose", words, seconds=0.9, height=HEIGHTS[words])
    if match := re.fullmatch(r"(open|close|shut) (?:the |your )?(?:beak|mouth|bill)", words):
        wide = match[1] == "open"
        return Step("mouth", f"{'open' if wide else 'close'} beak", seconds=0.4, level=float(wide))
    if match := re.fullmatch(
        rf"(?:turn |switch )?(?:(on|off) )?(?:the )?(?:({'|'.join(LIGHTS)}) )?"
        rf"(?:light|lamp|flashlight)s?(?: (on|off|{'|'.join(LIGHTS)}))?",
        words,
    ):
        off = "off" in match.groups()
        color = next((word for word in match.groups() if word in LIGHTS), "")
        return Step(
            "light", "light off" if off else f"{color or 'the'} light", color, seconds=0.2, on=not off
        )
    if match := re.fullmatch(r"whe+(?: for)?(?: ([\d.]+) ?(?:s|sec|seconds?)?)?", words):
        return Step("sound", "wheee", "wheee", seconds=number(match[1], 1.5))
    if words in SEATS:
        return Step("seat", SEATS[words], SEATS[words])
    if words in SOUNDS:
        return Step("sound", words, words, seconds=0.6)
    if (track := words.replace(" ", "_").replace("-", "_")) in TRACKS:
        return Step("express", words, track, seconds=TRACKS[track][-1]["t"])
    return Step("move", words, words)


def float_or_refuse(text):
    try:
        return float(text)
    except ValueError:
        raise Refused(f"{text[:20]} is not a number") from None


def number(text, fallback, longest=math.inf):
    """A duration, or an angle within what the joint can reach."""
    return min(longest, max(0.2, float_or_refuse(text))) if text else fallback


def split(text):
    parts = re.split(r"\s*(?:,|;|\n|→|>|\bthen\b|\band\b)\s*", text, flags=re.I)
    return [part for part in parts if part.strip(" .!")]


def tokens(text):
    return {
        re.sub(r"(?:ping|ing|ed|s)$", "", w) if len(w) > 4 else w
        for w in re.findall(r"[a-z0-9]+", text.lower())
    }


def exact_move(text, moves):
    wanted = re.findall(r"[a-z0-9]+", text.lower())
    return next((key for key in moves if re.findall(r"[a-z0-9]+", key.lower()) == wanted), None)


def find_move(text, moves):
    if key := exact_move(text, moves):
        return key
    wanted = tokens(text) - {"move", "trick", "a", "the", "to"}
    if not wanted:
        return None
    named = [key for key in moves if wanted <= tokens(key)]
    described = [key for key, move in moves.items() if wanted <= tokens(move.about)]
    return named[0] if named else described[0] if len(described) == 1 else None
