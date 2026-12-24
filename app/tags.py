"""What each AprilTag stands for. The numbers, names and sizes are those of the printable MicroDuck objects at
https://cagataycali.github.io/microduck-objects/. The size is the edge of the black square, for the distance."""

from typing import NamedTuple


class Tag(NamedTuple):
    name: str
    about: str
    size_m: float


def series(first, size_mm, about, *names):
    return {number: Tag(name, about, size_mm / 1000) for number, name in enumerate(names, first)}


TAGS = {
    **series(
        *(100, 60, "a plate on the floor that names a place"),
        *("Home station", "Pick station", "Drop station", "Charge station"),
    ),
    **series(110, 56, "an upright sign that marks a spot", *(f"Waypoint {n}" for n in range(1, 7))),
    **series(116, 56, "a goal post", "Goal A left", "Goal A right", "Goal B left", "Goal B right"),
    **series(120, 14.4, "a small cube to pick up", *(f"Block {n}" for n in range(120, 124))),
    **series(124, 14.4, "a small round thing to pick up", "Disc 124", "Disc 125"),
    **series(126, 14.4, "a long thing to pick up", "Bar 126", "Bar 127"),
    **series(130, 32, "a low tray for what was picked up", "Nest 1", "Nest 2"),
    **series(140, 40, "on top of a duck's head", *(f"Crown tag {n}" for n in range(1, 5))),
    **series(144, 28.8, "on the back of a duck's battery", *(f"Back tag {n}" for n in range(1, 5))),
    **series(
        *(150, 22.4, "a label tied to a thing that gets lost"),
        *("Keys", "Remote", "Glasses", "Phone", "Toy", "Socks"),
    ),
    **series(
        *(160, 52, "a floor tile with this word on it, one step of a route"),
        *("Tile Go", "Tile Stop", "Tile Left", "Tile Right", "Tile Back", "Tile Spin", "Tile Sit"),
        "Tile Quack",
    ),
    **series(
        *(170, 54.4, "a plaque that names this place in the home"),
        *("Kitchen", "Sofa", "Bed", "Desk", "Door", "Window", "Table", "Bath"),
    ),
    **series(180, 44, "on a board that measures the camera", *(f"Tag grid {n}" for n in range(1, 7))),
    **series(190, 32, "a bay where a beak tool lies", "Tool bay 1", "Tool bay 2"),
    **series(192, 28.8, "on the T that is pushed onto its outline", "Push T"),
    **series(193, 40, "the outline where the T belongs", "Push T outline"),
    **series(
        *(194, 40, "a corner of the sock lane, the plate where a sock is picked up"),
        *("Lane near left", "Lane near right", "Lane far left", "Lane far right"),
    ),
    **series(198, 56, "the sign on the basket for socks", "Sock basket"),
    **series(
        *(199, 28.8, "on the T that is pushed onto its outline"),
        *("Push T bar left", "Push T bar right", "Push T stem"),
    ),
}
