"""Write a folder of PNG frames as one WebP with a clear background: a picture, or a loop when there are several.

python scripts/encode_loop.py <frames folder> <out.webp> <frames a second>     (frontend/tools/portraits.mjs)
"""

import sys
from pathlib import Path

from PIL import Image


def main() -> None:
    folder, out, fps = Path(sys.argv[1]), Path(sys.argv[2]), int(sys.argv[3])
    frames = [Image.open(path).convert("RGBA") for path in sorted(folder.glob("*.png"))]
    if len(frames) == 1:
        frames[0].save(out, quality=88, alpha_quality=90, method=6)
    else:
        frames[0].save(
            out,
            save_all=True,
            append_images=frames[1:],
            duration=round(1000 / fps),
            loop=0,
            quality=48,
            alpha_quality=60,
            method=4,
        )
        frames[-1].save(out.with_name(out.stem + "-still.webp"), quality=80, alpha_quality=60, method=6)
    print(f"{len(frames)} frames, {out.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
