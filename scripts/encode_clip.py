"""encode_clip.py: turns the frames frontend/tools/clips.mjs captured into a clip for the docs site.

The browser's screencast sends a JPEG whenever the page changes, each stamped with its time. This holds each frame
until the next one, at a steady 30 frames a second, crops and scales it, and writes three files to docs/media/clips/:
<name>.mp4 (H.264, which every browser plays), <name>.jpg (the poster, shown before it plays and under reduced
motion) and <name>.json (its size, length and description, which docs/hooks/motion.py reads).

    .venv/bin/python scripts/encode_clip.py <frames folder> <name> [--width 1600] [--about "what it shows"]
"""

import argparse
import json
from fractions import Fraction
from pathlib import Path

import av
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "docs" / "media" / "clips"
FPS = 30


def even(value: float) -> int:
    return max(2, int(round(value / 2)) * 2)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("folder", type=Path, help="frames.json and the JPEGs it lists")
    parser.add_argument("name", help="the clip's file name, without an extension")
    parser.add_argument("--width", type=int, default=1600, help="width of the clip in pixels")
    parser.add_argument("--about", default="", help="what the clip shows, for screen readers")
    parser.add_argument(
        "--poster", type=float, default=0, help="the moment, in seconds, used as the poster"
    )
    parser.add_argument(
        "--hold", type=float, default=1.2, help="seconds the last frame stays before it loops"
    )
    parser.add_argument("--crf", type=int, default=26, help="x264 quality: lower is sharper and larger")
    args = parser.parse_args()

    shot = json.loads((args.folder / "frames.json").read_text())
    frames = shot["frames"]
    view = shot["viewport"]
    crop = shot.get("crop") or [0, 0, view["width"], view["height"]]
    first = Image.open(args.folder / frames[0]["file"])
    scale = first.width / view["width"]
    box = tuple(round(v * scale) for v in (crop[0], crop[1], crop[0] + crop[2], crop[1] + crop[3]))
    width = even(min(args.width, box[2] - box[0]))
    height = even(width * (box[3] - box[1]) / (box[2] - box[0]))
    start = frames[0]["t"]
    seconds = frames[-1]["t"] - start + args.hold

    OUT.mkdir(parents=True, exist_ok=True)
    video = OUT / f"{args.name}.mp4"
    with av.open(str(video), "w", options={"movflags": "+faststart"}) as container:
        stream = container.add_stream("libx264", rate=FPS)
        stream.width, stream.height, stream.pix_fmt = width, height, "yuv420p"
        stream.time_base = Fraction(1, FPS)
        stream.options = {"crf": str(args.crf), "preset": "slow", "profile": "high", "g": str(FPS * 2)}
        shown, picture, poster = -1, None, None
        for n in range(round(seconds * FPS)):
            at = start + n / FPS
            latest = shown
            while latest + 1 < len(frames) and frames[latest + 1]["t"] <= at:
                latest += 1
            if latest != shown:
                shown = latest
                image = Image.open(args.folder / frames[shown]["file"]).convert("RGB")
                picture = image.crop(box).resize((width, height), Image.Resampling.LANCZOS)
            if poster is None and n / FPS >= args.poster:
                poster = picture.copy()
            frame = av.VideoFrame.from_image(picture)
            frame.pts = n
            container.mux(stream.encode(frame))
        container.mux(stream.encode())

    (poster or picture).save(OUT / f"{args.name}.jpg", quality=82, optimize=True, progressive=True)
    (OUT / f"{args.name}.json").write_text(
        json.dumps({"width": width, "height": height, "seconds": round(seconds, 2), "about": args.about})
        + "\n"
    )
    print(f"{args.name}: {width}x{height}, {seconds:.1f} s, {video.stat().st_size / 1e6:.2f} MB")


if __name__ == "__main__":
    main()
