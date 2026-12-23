"""The second half of readme_shots.sh: brings the emulator's pictures into the sizes and frames of the documentation.

The frame is the plain one that scripts/app_media.py draws around the iPhone's pictures; the watch is round.
"""

import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from app_media import device, rounded, strip  # noqa: E402

SCREENS, MEDIA = ROOT / "docs" / "screens", ROOT / "docs" / "media"
PHONE = ("duck", "drive", "map", "talk", "flock", "care", "runs")


def fitted(picture: Path, width: int) -> Image.Image:
    image = Image.open(picture).convert("RGB")
    if image.width <= width:
        return image
    return image.resize((width, round(image.height * width / image.width)), Image.Resampling.LANCZOS)


def main(folder: Path) -> None:
    wanted = {name: (folder / f"{name}.png", 780) for name in PHONE}
    wanted |= {"tablet": (folder / "drive-tablet.png", 1600), "watch": (folder / "drive-watch.png", 454)}
    if missing := [str(file) for file, _ in wanted.values() if not file.exists()]:
        sys.exit(f"Not there: {', '.join(missing)}")
    # An emulator that was busy or asleep gives a picture of one colour.
    if blank := [
        name for name, (file, _) in wanted.items() if len(fitted(file, 64).getcolors(1 << 20)) < 8
    ]:
        sys.exit(f"Nothing to see, take them again: scripts/readme_shots.sh {','.join(blank)}")
    for name, (file, width) in wanted.items():
        image = fitted(file, width)
        if name == "watch":  # nothing outside the round glass
            image.putalpha(rounded(image.size, image.width // 2))
        image.save(SCREENS / f"android-{name}.png", optimize=True)

    fitted(SCREENS / "android-duck.png", 480).save(MEDIA / "android-app.webp", quality=84, method=6)
    # Less round than the iPhone: the emulator writes its clock close to the corner.
    phones = [
        (device(SCREENS / f"android-{name}.png", 356, 22, 11), y)
        for name, y in zip(("duck", "drive", "map", "talk"), (0, 44, 0, 44))
    ]
    strip(
        [*phones, (device(SCREENS / "android-watch.png", 232, 116, 15), 300)],
        MEDIA / "android-screens.webp",
    )
    print(f"{len(wanted)} pictures and 2 for the README")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
