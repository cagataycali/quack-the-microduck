"""The duck's map for an agent: a picture with a labelled metre grid, and the same map as text with
coordinates, so a model can name an exact spot to walk to."""

import io
import math

from PIL import Image, ImageDraw, ImageFont

from .navigate import Grid

# The longest side of the picture, and of the text map, so both stay legible and small.
PICTURE, COLUMNS = 760, 64
PAPER, FLOOR, WALL, UNSEEN = (250, 250, 247), (255, 255, 255), (52, 52, 58), (214, 214, 210)
LINES, INK, DUCK, PLACE, PATH = (226, 226, 222), (70, 70, 78), (232, 140, 20), (40, 110, 220), (60, 170, 90)
SEEN = (190, 60, 150)
MARGIN = 46


def area(grid):
    """The part of the grid the duck has seen, with a little room around it."""
    seen = [(at % grid.width, at // grid.width) for at, c in enumerate(grid.cells) if c != "?"]
    if not seen:
        return 0, 0, grid.width, grid.height
    pad = max(2, round(0.3 / grid.res))
    cols, rows = [c for c, _ in seen], [r for _, r in seen]
    return min(cols) - pad, min(rows) - pad, max(cols) + pad + 1, max(rows) + pad + 1


def step_for(metres, wanted):
    """A round grid spacing that gives about `wanted` lines across `metres`."""
    for step in (0.1, 0.2, 0.25, 0.5, 1, 2, 5, 10):
        if metres / step <= wanted:
            return step
    return 20


def picture(answer, places=(), route=(), marks=()):
    """A PNG of the map: +y up, x to the right, metres on both axes. `marks` are things seen, as
    (label, x, y)."""
    grid = Grid(answer)
    left, low, right, high = area(grid)
    wide, tall = right - left, high - low
    scale = max(2, min(24, PICTURE // max(wide, tall, 1)))
    image = Image.new("RGB", (wide * scale + 2 * MARGIN, tall * scale + 2 * MARGIN), PAPER)
    draw = ImageDraw.Draw(image)
    font = ImageFont.load_default(size=13)

    def spot(x, y):
        return (
            MARGIN + ((x - grid.x0) / grid.res - left) * scale,
            MARGIN + (high - (y - grid.y0) / grid.res) * scale,
        )

    for row in range(low, high):
        for col in range(left, right):
            kind = grid.at(col, row)
            x, y = MARGIN + (col - left) * scale, MARGIN + (high - row - 1) * scale
            draw.rectangle(
                [x, y, x + scale - 1, y + scale - 1],
                fill=WALL if kind == "#" else FLOOR if kind == "." else UNSEEN,
            )
    x_low, y_low = grid.x0 + left * grid.res, grid.y0 + low * grid.res
    x_high, y_high = grid.x0 + right * grid.res, grid.y0 + high * grid.res
    step = step_for(max(x_high - x_low, y_high - y_low), 12)
    for k in range(math.ceil(x_low / step), math.floor(x_high / step) + 1):
        x = spot(k * step, 0)[0]
        draw.line([x, MARGIN, x, image.height - MARGIN], fill=LINES if k else INK, width=1)
        draw.text((x, image.height - MARGIN + 6), f"{k * step:g}", fill=INK, font=font, anchor="mt")
    for k in range(math.ceil(y_low / step), math.floor(y_high / step) + 1):
        y = spot(0, k * step)[1]
        draw.line([MARGIN, y, image.width - MARGIN, y], fill=LINES if k else INK, width=1)
        draw.text((MARGIN - 6, y), f"{k * step:g}", fill=INK, font=font, anchor="rm")
    draw.text((image.width / 2, image.height - 14), "x (m)", fill=INK, font=font, anchor="mm")
    draw.text((14, MARGIN - 16), "y (m)", fill=INK, font=font, anchor="lm")
    if len(route) > 1:
        draw.line([spot(x, y) for x, y in route], fill=PATH, width=3)
    for label, x, y in marks:
        cx, cy = spot(x, y)
        draw.regular_polygon((cx, cy, 6), 3, fill=SEEN)
        draw.text((cx + 8, cy + 8), label, fill=SEEN, font=font, anchor="lt")
    for place in places:
        cx, cy = spot(place["x"], place["y"])
        draw.ellipse([cx - 5, cy - 5, cx + 5, cy + 5], fill=PLACE)
        draw.text((cx + 8, cy - 8), place["name"], fill=PLACE, font=font, anchor="lb")
    pose = answer.get("pose")
    if pose:
        cx, cy = spot(pose["x"], pose["y"])
        yaw, size = pose["yaw"], max(10, 0.15 / grid.res * scale)
        tip = (cx + size * math.cos(yaw), cy - size * math.sin(yaw))
        back = [
            (cx + size * 0.6 * math.cos(yaw + a), cy - size * 0.6 * math.sin(yaw + a)) for a in (2.5, -2.5)
        ]
        draw.polygon([tip, back[0], (cx, cy), back[1]], fill=DUCK, outline=INK)
    out = io.BytesIO()
    image.save(out, "PNG", optimize=True)
    return out.getvalue()


def text(answer, places=()):
    """The map as characters, with the coordinates of every row and of every tenth column."""
    grid = Grid(answer)
    left, low, right, high = area(grid)
    k = max(1, math.ceil(max(right - left, high - low) / COLUMNS))
    size = grid.res * k
    cols = range(left, right, k)
    marks = {}
    for i, place in enumerate(places, 1):
        c, r = grid.cell(place["x"], place["y"])
        marks[((c - left) // k, (r - low) // k)] = str(i) if i < 10 else "*"
    pose = answer.get("pose")
    if pose:
        c, r = grid.cell(pose["x"], pose["y"])
        marks[((c - left) // k, (r - low) // k)] = "@"
    lines = []
    for r in reversed(range(low, high, k)):
        out = []
        for c in cols:
            block = [grid.at(c + i, r + j) for i in range(k) for j in range(k)]
            out.append(
                marks.get(((c - left) // k, (r - low) // k))
                or ("#" if "#" in block else "." if "." in block else " ")
            )
        y = grid.y0 + (r + k / 2) * grid.res
        lines.append(f"{y:+6.2f} |{''.join(out).rstrip()}")
    ruler = [" "] * len(cols)
    for i in range(0, len(cols), 10):
        label = f"{grid.x0 + (cols[i] + k / 2) * grid.res:.1f}"
        ruler[i : i + len(label)] = label
    head = (
        f"Each character is {size * 100:.0f} cm square. '#' wall or furniture, '.' floor the duck has seen "
        f"clear, ' ' not seen yet, '@' the duck"
        + (", digits the numbered places" if places else "")
        + ". The number left of each row is its y in metres; the ruler gives x in metres at every tenth column."
    )
    return "\n".join([head, *lines, "        " + "".join(ruler).rstrip()])
