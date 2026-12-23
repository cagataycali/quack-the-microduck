#!/usr/bin/env python3
"""Draws the launcher icon, its one-colour layer and the notification's small duck from the squares of PixelDuck.kt.

    scripts/icon.py            writes the vector drawables that the app and the watch app share
"""
import pathlib
import re

root = pathlib.Path(__file__).resolve().parent.parent
source = (root / "look/src/main/kotlin/technology/tiny/quack/look/PixelDuck.kt").read_text()


def rows(marker):
    part = source.split(f"        // {marker}\n")[1].split("\n        )")[0]
    return [list(row) for row in re.findall(r'"([.a-z]{27})"', part)]


head, jaw, body = rows("head"), rows("jaw"), rows("body")


def closed(duck):
    for y, row in enumerate(jaw):
        for x, ink in enumerate(row):
            if ink != ".":
                duck[12 + y][x] = ink
    return duck


bust = closed([row[:] for row in head[:-1] + body])
face = closed([row[:] for row in head])[:16]
inks = {"o": "1B1D2B", "w": "FFFAF0", "s": "F2E3C3", "v": "25272B", "g": "33353A", "p": "121415", "x": "FFFFFF", "l": "FFC24D", "a": "FF9A0F", "d": "D46A00"}
# How strong each part is where the system paints everything in one colour. The outline stays empty.
depth = {"w": 1, "x": 1, "s": 0.78, "l": 1, "a": 0.8, "d": 0.6, "v": 0.2, "g": 0.2, "p": 0.08}


def paths(duck, cell, left, top, to, paint):
    """One path for each colour. The last row goes on down to `to`, so the body has no lower edge."""
    count = max(len(duck), int((to - top) / cell)) if to else len(duck)
    found = {}
    for y in range(count):
        row = duck[min(y, len(duck) - 1)]
        x = 0
        while x < len(row):
            end = x + 1
            while end < len(row) and row[end] == row[x]:
                end += 1
            if row[x] in paint:
                w = (end - x) * cell
                found.setdefault(row[x], []).append(f"M{left + x * cell:g},{top + y * cell:g}h{w:g}v{cell:g}h-{w:g}z")
            x = end
    return "\n".join(f'    <path android:fillColor="{paint[ink]}" android:pathData="{"".join(runs)}" />' for ink, runs in found.items())


def vector(size, view, content):
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by scripts/icon.py. -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{size}dp" android:height="{size}dp"'
            f' android:viewportWidth="{view}" android:viewportHeight="{view}">\n{content}\n</vector>\n')


colours = {ink: f"#{rgb}" for ink, rgb in inks.items()}
white = {ink: f"#{round(alpha * 255):02X}FFFFFF" for ink, alpha in depth.items()}
# An adaptive icon is 108 wide and shows a circle or a square of 72 in the middle. Two to a square is a whole number of
# pixels on every screen.
layer = dict(cell=2, left=27, top=28, to=108)
out = root / "look/src/main/res/drawable"
(out / "ic_duck.xml").write_text(vector(108, 108, paths(bust, paint=colours, **layer)))
(out / "ic_duck_flat.xml").write_text(vector(108, 108, paths(bust, paint=white, **layer)))
# The status bar shows 24, and only how opaque each part is.
(out / "ic_note.xml").write_text(vector(24, 27, paths(face, 1, 0, 5.5, None, white)))
# The splash screen: a square of 288 of which a circle of 192 is seen.
(root / "app/src/main/res/drawable/splash_duck.xml").write_text(vector(288, 288, paths(face, 5, 76.5, 104, None, colours)))
