"""Make the landing page's small copies of the apps' screens, docs/media/story/app/, from docs/screens.

python scripts/app_screens.py      run it again whenever one of those pictures changes
"""

from pathlib import Path

from PIL import Image

DOCS = Path(__file__).resolve().parents[1] / "docs"
SCREENS = [
    f"{platform}-{name}" for platform in ("ios", "android") for name in ("duck", "drive", "talk", "map")
] + ["ios-watch"]
WIDE = 620  # twice the width a phone's picture takes on the page


def main() -> None:
    out = DOCS / "media/story/app"
    out.mkdir(parents=True, exist_ok=True)
    for name in SCREENS:
        picture = Image.open(DOCS / f"screens/{name}.png").convert("RGB")
        if picture.width > WIDE:
            picture = picture.resize((WIDE, round(picture.height * WIDE / picture.width)), Image.LANCZOS)
        picture.save(out / f"{name}.webp", quality=82, method=6)
        print(name, picture.size)


if __name__ == "__main__":
    main()
