#!/usr/bin/env python3
"""Turn the six winter pictures (art/winter/winter-*.png, 720x1560) into the WebP files the apps ship.

The pictures carry a thin light outline of a phone screen about 8 px in from every edge, with
rounded corners and a dim fringe outside it; on the card screen it showed as a frame. The script
cuts 14 px off every side of every picture, which takes the straight parts of the outline away
and leaves all six of one size. The four corners outside the rounded outline are then painted
over from the picture next to them, so each picture stays a full rectangle: the screen of a
phone rounds its corners itself, and the screen of a tablet has none. winter-frost has no
outline and is only cut.
Usage: python3 art/winter/to_webp.py OUT_DIR [--lossless]
"""
import os
import sys

sys.dont_write_bytecode = True
import numpy as np  # noqa: E402
from PIL import Image  # noqa: E402
from scipy import ndimage  # noqa: E402

NAMES = ["snow", "flurries", "fir", "frost", "drifts", "aurora"]
HERE = os.path.dirname(os.path.abspath(__file__))
CUT = 14       # px cut from each side
RADIUS = 56    # of the outline's corners, measured from the cut edges
MARGIN = 4     # the outline itself, inside the arc
SOFTEN = 8     # blur of the painted corners
BLEND = 6      # px over which they blend into the picture


def corner_hole(w, h):
    """True outside the rounded corners of the outline."""
    y, x = np.mgrid[0:h, 0:w].astype(np.float64) + 0.5
    cx = np.clip(x, RADIUS, w - RADIUS)
    cy = np.clip(y, RADIUS, h - RADIUS)
    return np.hypot(x - cx, y - cy) > RADIUS - MARGIN


def convert(src, dst, framed, lossless):
    im = Image.open(src).convert("RGBA")
    im = im.crop((CUT, CUT, im.width - CUT, im.height - CUT))
    px = np.array(im).astype(np.float64)
    if framed:
        hole = corner_hole(im.width, im.height)
        _, (iy, ix) = ndimage.distance_transform_edt(hole, return_indices=True)
        nearest = px[iy, ix]
        soft = np.stack([ndimage.gaussian_filter(nearest[:, :, c], SOFTEN) for c in range(4)], -1)
        inside = ndimage.distance_transform_edt(~hole)
        weight = np.where(hole, 1.0, np.clip(1 - inside / BLEND, 0, 1))[:, :, None]
        px = weight * soft + (1 - weight) * px
    out = Image.fromarray(np.clip(np.round(px), 0, 255).astype(np.uint8), "RGBA")
    if lossless:
        out.save(dst, "WEBP", lossless=True, quality=100, method=6)
    else:
        out.save(dst, "WEBP", quality=82, alpha_quality=85, method=6)


if __name__ == "__main__":
    out_dir = sys.argv[1]
    lossless = "--lossless" in sys.argv[2:]
    os.makedirs(out_dir, exist_ok=True)
    for name in NAMES:
        convert(os.path.join(HERE, f"winter-{name}.png"), os.path.join(out_dir, f"winter-{name}.webp"),
                name != "frost", lossless)
