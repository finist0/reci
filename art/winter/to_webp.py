#!/usr/bin/env python3
"""Turn the six winter pictures (art/winter/winter-*.png) into the WebP files the apps ship.

The pictures are opaque scenes the size of a phone screen; the apps draw one under the card
screen, cropped to fill it. Lossy WebP keeps them a fraction of the size of the PNG files;
pass --lossless for files that are exactly the PNG pictures.
Usage: python3 art/winter/to_webp.py OUT_DIR [--lossless]
"""
import os
import sys

sys.dont_write_bytecode = True
from PIL import Image  # noqa: E402

NAMES = ["snow", "flurries", "fir", "frost", "drifts", "aurora"]
HERE = os.path.dirname(os.path.abspath(__file__))


def convert(src, dst, lossless):
    im = Image.open(src).convert("RGB")
    if lossless:
        im.save(dst, "WEBP", lossless=True, quality=100, method=6)
    else:
        im.save(dst, "WEBP", quality=90, method=6)


if __name__ == "__main__":
    out_dir = sys.argv[1]
    os.makedirs(out_dir, exist_ok=True)
    for name in NAMES:
        convert(os.path.join(HERE, f"winter-{name}.png"), os.path.join(out_dir, f"winter-{name}.webp"),
                "--lossless" in sys.argv[2:])
