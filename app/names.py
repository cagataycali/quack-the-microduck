import re

from .protocol import Refused

EVERYONE = (
    "all",
    "everyone",
    "everybody",
    "every duck",
    "all ducks",
    "all of them",
    "all of you",
    "both",
    "the flock",
    "flock",
    "the ducks",
    "ducks",
)
STOP = {"stop", "halt", "freeze"}
AROUND_STOP = {
    "please",
    "now",
    "it",
    "that",
    "driving",
    "moving",
    "walking",
    "everything",
    "right",
    "the",
    "duck",
    "robot",
    "robots",
    "and",
}


def clean(text):
    return " ".join(re.sub(r"(?!(?<=\d)\.\d)[^\w ]", " ", text.lower().replace("'", "")).split())


def take(text, names):
    rest = f" {clean(text)} "
    found, everyone = [], False
    for word in sorted([*names, *EVERYONE], key=len, reverse=True):
        if (spelled := clean(word)) and f" {spelled} " in rest:
            rest = rest.replace(f" {spelled} ", "  ")
            if word in names:
                found.append(word)
            else:
                everyone = True
    return " ".join(rest.split()), [name for name in names if name in found], everyone


def stop_target(text, names):
    rest, found, everyone = take(text, names)
    words = rest.split()
    if not STOP & set(words) or not set(words) <= STOP | AROUND_STOP:
        return None

    return (
        []
        if everyone
        or set(words) & {clean(name) for name in names}
        or any(clean(name) in AROUND_STOP for name in found)
        else found
    )


def resolve(text, names):
    if clean(text) in EVERYONE:
        return list(names)
    by_name = {clean(name): name for name in names}
    if clean(text) in by_name:
        return [by_name[clean(text)]]
    parts = [part for part in re.split(r"\s*(?:,|&|\band\b)\s*", text) if part.strip()]
    if unknown := [part.strip() for part in parts if clean(part) not in by_name]:
        raise Refused(f"No duck named {unknown[0][:40]}. The ducks are {', '.join(names)}.")
    chosen = {by_name[clean(part)] for part in parts}
    return [name for name in names if name in chosen]
