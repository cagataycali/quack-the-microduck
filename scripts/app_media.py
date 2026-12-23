"""app_media.py: brings the iPhone app's pictures and films from ios/AppStore into the docs.

The app's own scripts take them from its demo flock. This copies the pictures (shots/docs/ios-*.png) to docs/screens/
and the films (film/docs/ios-*.mp4 with .jpg and .json) to docs/media/clips/, unchanged. GitHub does not play a video
from the repository, so it also turns ios-app.mp4 into the README's small loop, docs/media/ios-app.webp, and a still
for people who prefer less motion. Four screens and the watch side by side become docs/media/ios-screens.webp.

    .venv/bin/python scripts/app_media.py [folder]    the folder is ios/AppStore unless you name another
"""

import argparse
import shutil
from pathlib import Path

import av
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
MEDIA = ROOT / "docs" / "media"


def loop(video: Path, width: int = 240, fps: int = 12) -> None:
    frames, due = [], 0.0
    with av.open(str(video)) as film:
        for frame in film.decode(video=0):
            if frame.time >= due:
                height = round(frame.height * width / frame.width)
                frames.append(frame.to_image().resize((width, height)))
                due += 1 / fps
    frames[0].save(MEDIA / "ios-app-still.webp", quality=80)
    frames[0].save(
        MEDIA / "ios-app.webp",
        save_all=True,
        append_images=frames[1:],
        duration=round(1000 / fps),
        loop=0,
        quality=60,
        method=6,
    )


def rounded(size: tuple[int, int], radius: int) -> Image.Image:
    big = Image.new("L", (size[0] * 4, size[1] * 4), 0)
    ImageDraw.Draw(big).rounded_rectangle((0, 0, size[0] * 4 - 1, size[1] * 4 - 1), radius * 4, fill=255)
    return big.resize(size, Image.Resampling.LANCZOS)


def device(picture: Path, width: int, radius: int, rim: int) -> Image.Image:
    """The screen in a plain dark frame with a light edge, so that it stands out on a white and on a dark page."""
    screen = Image.open(picture).convert("RGB")
    screen = screen.resize((width, round(screen.height * width / screen.width)), Image.Resampling.LANCZOS)
    whole = (width + 2 * rim, screen.height + 2 * rim)
    body = Image.new("RGBA", whole, "#8b9790")
    inner = (whole[0] - 4, whole[1] - 4)
    body.paste(Image.new("RGB", inner, "#0d1411"), (2, 2), rounded(inner, radius + rim - 2))
    body.paste(screen, (rim, rim), rounded(screen.size, radius))
    body.putalpha(rounded(whole, radius + rim))
    return body


def strip(things: list[tuple[Image.Image, int]], target: Path) -> None:
    """Devices beside each other, each so many points lower than the first, with a soft shadow and nothing behind them."""
    gap, edge = 26, 34
    sheet = Image.new(
        "RGBA",
        (
            sum(t.width + gap for t, _ in things) - gap + 2 * edge,
            max(t.height + y for t, y in things) + 2 * edge,
        ),
        0,
    )
    x = edge
    for thing, y in things:
        shade = Image.new("L", sheet.size, 0)
        shade.paste(thing.getchannel("A").point(lambda a: a * 70 // 255), (x, edge + y + 10))
        shade = shade.filter(ImageFilter.GaussianBlur(12))
        shadow = Image.new("RGBA", sheet.size, (0, 0, 0, 0))
        shadow.putalpha(shade)
        sheet = Image.alpha_composite(sheet, shadow)
        sheet.alpha_composite(thing, (x, edge + y))
        x += thing.width + gap
    sheet.save(target, quality=88, method=6)


def screens() -> None:
    folder = ROOT / "docs" / "screens"
    things = [
        (device(folder / f"ios-{n}.png", 356, 50, 11), y)
        for n, y in zip(("duck", "drive", "map", "talk"), (0, 44, 0, 44))
    ]
    things.append((device(folder / "ios-watch.png", 232, 52, 15), 300))
    strip(things, MEDIA / "ios-screens.webp")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("folder", type=Path, nargs="?", default=ROOT / "ios" / "AppStore")
    folder = parser.parse_args().folder
    pictures = sorted((folder / "shots" / "docs").glob("ios-*.png"))
    films = sorted(
        p for p in (folder / "film" / "docs").glob("ios-*") if p.suffix in {".mp4", ".jpg", ".json"}
    )
    for source, target in [(pictures, ROOT / "docs" / "screens"), (films, MEDIA / "clips")]:
        for file in source:
            shutil.copyfile(file, target / file.name)
    screens()
    film = MEDIA / "clips" / "ios-app.mp4"
    if film.exists():
        loop(film)
    print(f"{len(pictures)} pictures and {len(films)} film files from {folder}")


if __name__ == "__main__":
    main()
