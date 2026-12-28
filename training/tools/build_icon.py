"""Cut the launcher icon from Stefan's picture.

    python3 tools/build_icon.py picture.png

An adaptive icon is 108 units across, of which a launcher shows the middle 72 through a shape of
its own choosing. So the picture fills those 72, and its rounded corners and the rim outside are
grown from its nearest colours: nobody sees them except while an icon wobbles, and then a black
corner would show.
"""

from __future__ import annotations

import sys
from pathlib import Path

import cv2
import numpy as np

RES = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "res"
DENSITIES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}


def inside(picture: np.ndarray) -> np.ndarray:
    """What is picture and what is the empty corner around it, found from the corners inward."""
    if picture.shape[2] == 4 and picture[..., 3].min() < 128:
        return (picture[..., 3] > 250).astype(np.uint8)
    flood = picture[..., :3].copy()
    mask = np.zeros((flood.shape[0] + 2, flood.shape[1] + 2), np.uint8)
    h, w = flood.shape[:2]
    for corner in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
        cv2.floodFill(flood, mask, corner, 0, (12,) * 3, (12,) * 3, 4 | cv2.FLOODFILL_MASK_ONLY)
    return 1 - mask[1:-1, 1:-1]


def main() -> int:
    picture = cv2.imread(sys.argv[1], cv2.IMREAD_UNCHANGED)
    keep = inside(picture)
    rows, columns = np.where(keep.any(1))[0], np.where(keep.any(0))[0]
    box = slice(rows[0], rows[-1] + 1), slice(columns[0], columns[-1] + 1)
    # A few pixels in, past the edge that was blended with the black.
    keep = cv2.erode(keep[box], np.ones((9, 9), np.uint8), borderValue=0)
    side = 1296
    art = cv2.resize(picture[box][..., :3], (side, side), interpolation=cv2.INTER_AREA)
    keep = cv2.resize(keep, (side, side), interpolation=cv2.INTER_NEAREST)

    rim = side // 4
    art = cv2.copyMakeBorder(art, rim, rim, rim, rim, cv2.BORDER_CONSTANT)
    keep = cv2.copyMakeBorder(keep, rim, rim, rim, rim, cv2.BORDER_CONSTANT)
    _, labels = cv2.distanceTransformWithLabels(
        1 - keep, cv2.DIST_L2, 5, labelType=cv2.DIST_LABEL_PIXEL)
    colour = np.zeros((labels.max() + 1, 3), np.uint8)
    colour[labels[keep == 1]] = art[keep == 1]
    grown = cv2.GaussianBlur(colour[labels], (0, 0), 14)
    soft = cv2.GaussianBlur(keep.astype(np.float32), (0, 0), 2)[..., None]
    whole = np.where(keep[..., None] == 1, art, grown)
    whole = (whole * soft + grown * (1 - soft)).astype(np.uint8)

    for density, size in DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(exist_ok=True)
        small = cv2.resize(whole, (size, size), interpolation=cv2.INTER_AREA)
        cv2.imwrite(str(folder / "ic_launcher_picture.webp"), small, [cv2.IMWRITE_WEBP_QUALITY, 92])
    return 0


if __name__ == "__main__":
    sys.exit(main())
