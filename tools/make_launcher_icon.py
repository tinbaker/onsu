"""Generate launcher icons for onsu! from a single square artwork file.

The source art is a circular sticker sitting on a white square. Launcher icons
need three different shapes, so this script derives all of them from one file:

* legacy square icon   -> sticker inscribed in the square, corners filled with a
                          radial smear of the sticker edge (no white, no seam)
* legacy round icon    -> sticker with transparent corners
* adaptive foreground  -> 108dp canvas, sticker at ~74% so the launcher mask
                          never clips the lettering

Run:  python tools/make_launcher_icon.py <source> <res-dir>
"""

import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

# Density buckets used by res/mipmap-*.
DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

WORK = 1024          # internal working resolution
ADAPTIVE_CANVAS = 432  # 108dp at xxxhdpi
ADAPTIVE_RATIO = 0.68  # sticker diameter / canvas (fits inside the 72dp mask)


def load_square(source: Path) -> Image.Image:
    img = Image.open(source).convert("RGB")
    arr = np.asarray(img)
    # Everything that is not the white backdrop belongs to the sticker.
    non_white = arr.min(axis=2) < 240
    rows = np.where(non_white.any(axis=1))[0]
    cols = np.where(non_white.any(axis=0))[0]
    top, bottom = int(rows[0]), int(rows[-1])
    left, right = int(cols[0]), int(cols[-1])

    side = max(bottom - top + 1, right - left + 1)
    cx = (left + right + 1) / 2.0
    cy = (top + bottom + 1) / 2.0
    box = (round(cx - side / 2), round(cy - side / 2),
           round(cx + side / 2), round(cy + side / 2))
    return img.crop(box).resize((WORK, WORK), Image.LANCZOS)


def circle_mask(size: int, supersample: int = 4) -> Image.Image:
    big = Image.new("L", (size * supersample, size * supersample), 0)
    ImageDraw.Draw(big).ellipse(
        (0, 0, size * supersample - 1, size * supersample - 1), fill=255
    )
    return big.resize((size, size), Image.LANCZOS)


def smear_corners(arr: np.ndarray) -> np.ndarray:
    """Extend the outermost ring of the sticker outwards, radially.

    Filling the square corners with a flat colour leaves a visible seam where
    the sticker edge is teal or pink; sampling the edge itself keeps the
    gradient continuous.
    """
    size = arr.shape[0]
    centre = (size - 1) / 2.0
    yy, xx = np.mgrid[0:size, 0:size]
    dx = xx - centre
    dy = yy - centre
    radius = np.hypot(dx, dy)
    angle = np.arctan2(dy, dx)

    # Average a thin band just inside the edge so the smear does not inherit
    # single-pixel JPEG noise from the outline.
    samples = []
    for r in np.linspace(0.93, 0.995, 14):
        sx = np.clip(np.rint(centre + r * size / 2 * np.cos(angle)), 0, size - 1).astype(int)
        sy = np.clip(np.rint(centre + r * size / 2 * np.sin(angle)), 0, size - 1).astype(int)
        samples.append(arr[sy, sx])
    smear = np.mean(samples, axis=0)
    smear = np.asarray(
        Image.fromarray(smear.astype(np.uint8)).filter(ImageFilter.GaussianBlur(18))
    )

    inside = radius <= (size / 2 - 1)
    return np.where(inside[..., None], arr, smear)


def save_webp(img: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, "WEBP", lossless=False, quality=92, method=6)


def main() -> None:
    source = Path(sys.argv[1])
    res = Path(sys.argv[2])

    art = load_square(source)
    arr = np.asarray(art)
    mask = circle_mask(WORK)
    mask_arr = np.asarray(mask).astype(np.float32) / 255.0

    # Square icon: opaque, corners smeared.
    square = Image.fromarray(smear_corners(arr)).convert("RGB")

    # Round icon: same art, transparent outside the circle.
    round_icon = Image.new("RGBA", (WORK, WORK), (0, 0, 0, 0))
    round_icon.paste(art, (0, 0), mask)

    for density, px in DENSITIES.items():
        save_webp(square.resize((px, px), Image.LANCZOS),
                  res / f"mipmap-{density}" / "ic_launcher.webp")
        save_webp(round_icon.resize((px, px), Image.LANCZOS),
                  res / f"mipmap-{density}" / "ic_launcher_round.webp")

    # Adaptive foreground: transparent 108dp canvas, sticker centred.
    sticker_px = round(ADAPTIVE_CANVAS * ADAPTIVE_RATIO)
    foreground = Image.new("RGBA", (ADAPTIVE_CANVAS, ADAPTIVE_CANVAS), (0, 0, 0, 0))
    offset = (ADAPTIVE_CANVAS - sticker_px) // 2
    foreground.paste(
        round_icon.resize((sticker_px, sticker_px), Image.LANCZOS), (offset, offset)
    )
    out = res / "drawable-nodpi" / "ic_launcher_foreground.webp"
    out.parent.mkdir(parents=True, exist_ok=True)
    save_webp(foreground, out)

    # Preview sheet so the shapes can be checked by eye.
    preview = Image.new("RGB", (720, 260), (18, 18, 22))
    preview.paste(square.resize((192, 192), Image.LANCZOS), (24, 34))
    preview.paste(round_icon.resize((192, 192), Image.LANCZOS), (264, 34), 
                  round_icon.resize((192, 192), Image.LANCZOS))
    tile = Image.new("RGB", (192, 192), (44, 29, 70))
    tile.paste(foreground.resize((192, 192), Image.LANCZOS), (0, 0),
               foreground.resize((192, 192), Image.LANCZOS))
    preview.paste(tile, (504, 34))
    preview_dir = res.parents[3] / "build"
    preview_dir.mkdir(parents=True, exist_ok=True)
    preview.save(preview_dir / "icon_preview.png")
    print("wrote icons to", res)


if __name__ == "__main__":
    main()
