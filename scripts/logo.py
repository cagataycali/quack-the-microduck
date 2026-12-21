"""Draw the 8-bit Quack logo, lockup and icon from pixel maps.

The duck is the dashboard's own 3D MicroDuck, seen as the dashboard shows it. Its body was snapped from
a render of frontend/public/duck.bin onto a pixel grid and cleaned up; the head is drawn by hand over
the same render. Edit the maps here, never the SVGs, and run this again.

* docs/media/quack.svg: the whole duck beside QUACK, for the README and the docs home page.
* frontend/src/quack.svg: its head beside QUACK, for the dashboard's header and sign-in.
* docs/media/quack-icon.svg and frontend/public/favicon.svg: the head on a dark tile, 32 pixels
  square, for browser tabs, the phone app icons and the docs header.

The beak quacks and the lens glints, except for people who ask for reduced motion.

    python3 scripts/logo.py          # write the files
    python3 scripts/logo.py --check  # fail if they are not what this draws
"""

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LOGO = ["docs/media/quack.svg"]
LOCKUP = ["frontend/src/quack.svg"]
ICON = ["docs/media/quack-icon.svg", "frontend/public/favicon.svg"]

INK = "#1b1d2b"
COLOURS = {
    "o": INK,
    "w": "#fffaf0",  # shell, lit
    "C": "#f2e3c3",  # shell
    "c": "#cdb994",  # shell, shaded
    "h": "#ffc24d",  # orange, lit
    "y": "#ff9a0f",  # orange: the head's underside, beak, eye ring and feet
    "Y": "#d46a00",  # orange, shaded
    "g": "#33353a",  # face
    "G": "#25272b",  # face, under the shell's lip
    "k": "#121415",  # lens
    "x": "#ffffff",  # glint
    "e": "#5a5d63",  # servos, lit
    "D": "#3b3d42",  # servos
    "d": "#28292d",  # servos, shaded
}

# The head, lit from the top right like the dashboard's 3D view: shell, dark face, orange eye ring
# with its lens, and the orange underside that holds the beak.
RING = [
    "gghhhgg",
    "gyyyhhg",
    "yykkxhh",
    "Yykkkyh",
    "YYkkkyy",
    "gYYyyyg",
    "ggYYYgg",
]
HEAD = [
    "......." + "o" * 7 + "." * 13,
    "....." + "oo" + "w" * 7 + "oooo" + "." * 9,
    "...." + "o" + "w" * 13 + "oooo" + "." * 5,
    "..." + "o" + "w" * 18 + "oo" + "...",
    ".." + "o" + "C" + "w" * 10 + "G" * 8 + "ww" + "o" + "..",
    "." + "o" + "CCC" + "w" * 9 + "gg" + RING[0] + "g" + "C" + "o" + ".",
    "." + "o" + "CCCC" + "w" * 7 + "ggg" + RING[1] + "gg" + "C" + "o",
    "." + "o" + "CCCCC" + "w" * 5 + "gggg" + RING[2] + "gg" + "C" + "o",
    "o" + "C" * 11 + "w" + "ggg" + RING[3] + "gg" + "C" + "o",
    "o" + "y" + "C" * 10 + "w" + "ggg" + RING[4] + "gg" + "C" + "o",
    "." + "o" + "yyyy" + "C" * 6 + "gggg" + RING[5] + "gg" + "C" + "o",
    "." + "o" + "yyyy" + "C" * 6 + "gggg" + RING[6] + "g" + "hh" + "o",
    ".." + "oo" + "yyy" + "C" * 5 + "g" * 7 + "h" * 7 + "o",
    "...." + "o" + "yyyy" + "CCC" + "ggg" + "h" * 7 + "yyyy" + "o",
    "....." + "oo" + "YYyy" + "y" * 7 + "yyYY" + "oooo" + ".",
    "......." + "o" * 15 + ".....",
]
GLINT = (20, 7)
# The beak: the orange under the face, with its outline. It drops a pixel to quack.
JAW = {(x, y) for y in range(12, 16) for x in range(15, 27)}

# Below the head: neck servo, body, hips and legs, standing as the 3D duck stands. The head sits on
# it 7 pixels from the left, and its bottom outline is the body's first row.
HEAD_LEFT = 7
BODY = [
    "..............oDDyyyeeeoooooo.....",
    "..............odDeeeDDeo..........",
    "..............odDDDDDDeo..........",
    "..............odDDDDDeo...........",
    "...............odDDDDeo...........",
    "...............odddDDDeo..........",
    "...............owwwdDDeo..........",
    "............oooocCwdDDeo..........",
    "........oooowwwwCweDDDeo..........",
    ".......owwwwCCCCweDDDDeo..........",
    "......owCCCCCCCweddDDDDeo.........",
    "......ocCCCCCCCCwwwdDDDDeo........",
    "......ocCCCCCCCCCCwdDDDDeo........",
    "......ocCCCCCCCCCCwdDDdewo........",
    "......ocCCCCCCCCCweddewwwo........",
    "......ocCCCCCCCCCCwwwwCCwo........",
    ".......ocCCCCCCCCCCCCCCCwo........",
    "........occccCCCCCCCCccwo...oo....",
    "........oeeeecccccccweeeeoooeeo...",
    "........odDDDeeeeeeeeDDdeweeDDeo..",
    "........odDDdDDddddDDDewwCwdDDDeo.",
    ".....oooeDDewdewwwwdDewCCCwdDDDeo.",
    "...oowweDDDecwwCCCwdDecCCCwdDdeo..",
    "..owwCCwdDDDecCCCCwdDeccccwdewwo..",
    ".owCCCCwdDDDecCCccwdDDeeeeewwwo...",
    "owCCCCCwdDddeccweeeDDDDDDDecCwo...",
    "ocCCCCCwdeoodeeeDDDdDDDDDDDewo....",
    "ocCCCCweeo..odddddeodDDDDDDDeo....",
    ".ocCCCwdDeo..ooooooodDDDDDDeo.....",
    ".ocCCCwdDDeo.......odDDDdddeo.....",
    ".ocCCweDDDeo.......odDDeoooo......",
    "..ocCwdddDDeo.......odDDeeeeo.....",
    "..occweoodDeo.......odDDDDDeo.....",
    "...oooooeDDeo.......odDDDDDeo.....",
    ".....oeeDDDeo.......odDDDDDDeo....",
    ".....odDDDDDeo......odDdDDDDeo....",
    ".....oddDDDDDeo....ohdehdDDDDeo...",
    ".....ohhdDDDDeo....oYhhhddddeho...",
    ".....oYhdDDDDeho...oYYYyhhhhhyho..",
    "....ohyyhdDdehhoo.oeeeeYYYYYYYYho.",
    "....oYyyhdehhyyhho.oddDeeeeeeeeeo.",
    "....oYYYYhhyyyYYho..ooddddddddeo..",
    "....oheeeYYYYheeeo....ooooooooo...",
    ".....ooddeeeeeddeo................",
    ".......ooodddeooo.................",
    "..........oooo....................",
]
assert all(len(row) == 27 for row in HEAD) and all(len(row) == 7 for row in RING)
assert all(len(row) == len(BODY[0]) for row in BODY)

GLYPHS = {
    "Q": [".#####.", "##...##", "##...##", "##...##", "##.#.##", "##..##.", ".###.##"],
    "U": ["##...##", "##...##", "##...##", "##...##", "##...##", "##...##", ".#####."],
    "A": [".#####.", "##...##", "##...##", "#######", "##...##", "##...##", "##...##"],
    "C": [".#####.", "##...##", "##.....", "##.....", "##.....", "##...##", ".#####."],
    "K": ["##...##", "##..##.", "##.##..", "####...", "##.##..", "##..##.", "##...##"],
}
# One colour per row of a letter: light at the top, burnt at the foot, like an arcade title.
BANDS = ["#fff1a8", "#ffe066", "#ffd23f", "#ffc22e", "#ffad24", "#ff9419", "#f07a12"]
SHADOW = "#7a3412"
TILE = "#111813"  # the dashboard's dark page

STYLE = (
    "<style>"
    ".a{animation-duration:6s;animation-iteration-count:infinite;animation-timing-function:steps(1,end)}"
    ".jaw{animation-name:quack}"
    "@keyframes quack{0%,78%{transform:translateY(0)}79%,82%{transform:translateY(1px)}"
    "83%,86%{transform:translateY(0)}87%,90%{transform:translateY(1px)}91%,100%{transform:translateY(0)}}"
    ".glint{animation-name:glint}"
    "@keyframes glint{0%,30%{opacity:1}31%,36%{opacity:0}37%,100%{opacity:1}}"
    "@media (prefers-reduced-motion:reduce){.a{animation:none}}"
    "</style>"
)


def sprite(rows, at=(0, 0)):
    return {
        (at[0] + x, at[1] + y): ch for y, row in enumerate(rows) for x, ch in enumerate(row) if ch != "."
    }


def head(at=(0, 0)):
    """The head's pixels, its jaw and its glint, placed at `at`."""
    pixels = sprite(HEAD, at)
    jaw = {(at[0] + x, at[1] + y) for x, y in JAW} & pixels.keys()
    jaw = {p for p in jaw if pixels[p] in "hyYo"}
    return pixels, jaw, (at[0] + GLINT[0], at[1] + GLINT[1])


def duck():
    """The whole duck: the head on the body."""
    pixels, jaw, glint = head((HEAD_LEFT, 0))
    pixels = {p: ch for p, ch in pixels.items() if p[1] < len(HEAD) - 1}
    pixels |= sprite(BODY, (0, len(HEAD) - 1))
    jaw &= pixels.keys()
    jaw = {p for p in jaw if pixels[p] in "hyYo"}
    return pixels, jaw, glint


def word(text, at, scale):
    """QUACK in banded letters, `scale` pixels to a glyph pixel, outlined. Small letters fill their closed
    holes, which would read as specks; large ones keep them open."""
    fill, x0 = {}, at[0]
    for letter in text:
        for y, row in enumerate(GLYPHS[letter]):
            for x, on in enumerate(row):
                if on == "#":
                    for dy in range(scale):
                        for dx in range(scale):
                            fill[(x0 + x * scale + dx, at[1] + y * scale + dy)] = BANDS[y]
        x0 += (len(GLYPHS[letter][0]) + 2) * scale
    outline = {(x + dx, y + dy) for x, y in fill for dx in (-1, 0, 1) for dy in (-1, 0, 1)} - fill.keys()
    xs = [x for x, _ in outline]
    ys = [y for _, y in outline]
    box = {(x, y) for x in range(min(xs) - 1, max(xs) + 2) for y in range(min(ys) - 1, max(ys) + 2)}
    outside, todo = set(), [(min(xs) - 1, min(ys) - 1)]
    while todo:
        p = todo.pop()
        if p in outside or p in outline or p in fill or p not in box:
            continue
        outside.add(p)
        todo += [(p[0] + 1, p[1]), (p[0] - 1, p[1]), (p[0], p[1] + 1), (p[0], p[1] - 1)]
    if scale == 1:
        outline |= box - outside - fill.keys()
    letters = {p: INK for p in outline} | fill
    shadow = {(x + scale, y + scale): SHADOW for x, y in letters}
    return {p: c for p, c in shadow.items() if p not in letters} | letters


def word_size(text, scale):
    width = sum((len(GLYPHS[letter][0]) + 2) * scale for letter in text) - 2 * scale
    return width + 2 + scale, 7 * scale + 2 + scale


def paths(pixels):
    """One path per colour, each horizontal run of pixels one rectangle."""
    out, by_colour = [], {}
    for (x, y), colour in sorted(pixels.items(), key=lambda item: (item[0][1], item[0][0])):
        by_colour.setdefault(COLOURS.get(colour, colour), []).append((x, y))
    for colour, points in by_colour.items():
        runs = []
        for x, y in points:
            if runs and runs[-1][1] == y and runs[-1][0] + runs[-1][2] == x:
                runs[-1][2] += 1
            else:
                runs.append([x, y, 1])
        d = "".join(f"M{x} {y}h{n}v1h-{n}z" for x, y, n in runs)
        out.append(f'<path fill="{colour}" d="{d}"/>')
    return "".join(out)


def svg(width, height, title, pixels, jaw, glint, extra=None, back="", scale=2):
    """Static pixels, then the mouth the beak opens on, the beak and the glint."""
    mouth = {}
    for x in {x for x, _ in jaw}:
        mouth[(x, min(y for xx, y in jaw if xx == x))] = INK
    still = {p: c for p, c in pixels.items() if p not in jaw and p != glint}
    body = paths(extra or {}) + paths(mouth) + paths(still)
    body += f'<g class="a jaw">{paths({p: pixels[p] for p in jaw})}</g>'
    body += f'<g class="a glint">{paths({glint: "x"})}</g>'
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}" width="{width * scale}" '
        f'height="{height * scale}" shape-rendering="crispEdges" role="img" aria-label="{title}">'
        f"<title>{title}</title>{STYLE}{back}{body}</svg>\n"
    )


def logo():
    pixels, jaw, glint = duck()
    width, height = len(BODY[0]), len(HEAD) - 1 + len(BODY)
    text_w, text_h = word_size("QUACK", 3)
    at = (width + 4, (height - text_h) // 2)
    letters = word("QUACK", at, 3)
    return svg(at[0] + text_w, height, "Quack the MicroDuck", pixels, jaw, glint, extra=letters)


def lockup():
    pixels, jaw, glint = head()
    text_w, text_h = word_size("QUACK", 1)
    at = (len(HEAD[0]) + 3, (len(HEAD) - text_h) // 2)
    letters = word("QUACK", at, 1)
    return svg(at[0] + text_w, len(HEAD), "Quack", pixels, jaw, glint, extra=letters)


def icon():
    """The head, centred on a rounded dark tile."""
    size = 32
    pixels, jaw, glint = head(((size - len(HEAD[0])) // 2, (size - len(HEAD)) // 2))
    tile = (
        f'<rect width="{size}" height="{size}" rx="6" fill="{TILE}" shape-rendering="geometricPrecision"/>'
    )
    return svg(size, size, "Quack", pixels, jaw, glint, back=tile, scale=1)


def drawn():
    """Every file this script owns, with what it should hold."""
    made = {"logo": logo(), "lockup": lockup(), "icon": icon()}
    return (
        {name: made["logo"] for name in LOGO}
        | {name: made["lockup"] for name in LOCKUP}
        | {name: made["icon"] for name in ICON}
    )


def main():
    stale = []
    for name, svg_text in drawn().items():
        path = ROOT / name
        if "--check" not in sys.argv[1:]:
            path.write_text(svg_text)
        elif not path.exists() or path.read_text() != svg_text:
            stale.append(name)
    if stale:
        sys.exit(f"Out of date, run python3 scripts/logo.py: {', '.join(stale)}")


if __name__ == "__main__":
    main()
