#!/usr/bin/env python3
"""Izbushka on chicken legs saying "Ђ": the launcher icon of «НЕРодная речь».

Writes the adaptive-icon layers into the app resources and web/icon.svg for the web app, and
the same for the seasonal icons: snow in winter, snow with a garland at New Year.
Usage: python3 art/izba.py [--preview DIR]  (DIR gets SVG previews of the layers)
"""
import math
import os
import sys

sys.dont_write_bytecode = True
from svg2vd import svg2vd  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app/app/src/main/res/drawable")

ICON_BG = "#4F7F34"

CLASSIC = dict(
    outline="#2a1a10", log="#9a6234", logend="#dcaa6a", ring="#6b3f1f",
    roof="#b8322a", gable="#e8bd78", window="#ffd34d", trim="#fbf3e0",
    shutter="#3f7d4f", beam="#6b3f1f", leg="#f0a12b", feather="#f4e8d0",
    smoke="#b9c0c4", brick="#a3452f", dots="#fbf3e0", shadow="#000000",
    bubble="#fffdf6", letter="#b8322a",
)


def pal(**kw):
    p = dict(CLASSIC)
    p.update(kw)
    return p


def line(ink):
    # Outlines only: the monochrome layer is tinted by alpha, so fills must stay empty.
    p = {k: "none" for k in CLASSIC}
    p.update(outline=ink, leg=ink, smoke=ink, letter=ink)
    return p


def leg(path, p, w):
    return (f'<path d="{path}" fill="none" stroke="{p["outline"]}" stroke-width="{w + 4}" '
            f'stroke-linecap="round" stroke-linejoin="round"/>'
            f'<path d="{path}" fill="none" stroke="{p["leg"]}" stroke-width="{w}" '
            f'stroke-linecap="round" stroke-linejoin="round"/>')


def toes(x, y, d, p, w):
    s = f"M{x} {y} l{12*d} 5 M{x} {y} l{2*d} 9 M{x} {y} l{-9*d} 6 M{x} {y} l{-6*d} -3"
    return leg(s, p, w - 1.5)


def izba(p, detail=True, smoke=True, bubble=False, sw=2.2):
    o = p["outline"]
    g = []
    lw = 5.5 if detail else 7
    if p["shadow"] != "none":
        g.append(f'<ellipse cx="100" cy="190" rx="42" ry="4.5" fill="{p["shadow"]}" opacity="0.18"/>')
    g.append(leg("M88 140 L78 160 L89 181", p, lw))
    g.append(leg("M112 140 L122 160 L111 181", p, lw))
    g.append(toes(89, 181, -1, p, lw))
    g.append(toes(111, 181, 1, p, lw))
    for cx, cy, r in ((86, 141, 7), (100, 143, 8), (114, 141, 7)):
        g.append(f'<circle cx="{cx}" cy="{cy}" r="{r}" fill="{p["feather"]}" stroke="{o}" stroke-width="{sw}"/>')
    # chimney and smoke go first: the roof covers their base
    g.append(f'<rect x="124" y="36" width="13" height="30" fill="{p["brick"]}" stroke="{o}" stroke-width="{sw}"/>')
    if smoke:
        g.append(f'<path d="M131 30 c-7 -6 7 -10 0 -16 c-6 -5 5 -9 1 -14" fill="none" stroke="{p["smoke"]}" '
                 f'stroke-width="{4.5 if detail else 6}" stroke-linecap="round"/>')
    n = 5 if detail else 4
    h = 55 / n
    for i in range(n):
        y = 78 + i * h
        g.append(f'<rect x="52" y="{y:.1f}" width="96" height="{h:.1f}" rx="{h/2:.1f}" fill="{p["log"]}" '
                 f'stroke="{o}" stroke-width="{sw}"/>')
    for i in range(n):
        y = 78 + i * h + h / 2
        for x in (50, 150):
            g.append(f'<circle cx="{x}" cy="{y:.1f}" r="{h/2+0.6:.1f}" fill="{p["logend"]}" stroke="{o}" stroke-width="{sw}"/>')
            if detail:
                g.append(f'<circle cx="{x}" cy="{y:.1f}" r="{h/5:.1f}" fill="none" stroke="{p["ring"]}" stroke-width="1.4"/>')
    g.append(f'<rect x="46" y="133" width="108" height="8" rx="4" fill="{p["beam"]}" stroke="{o}" stroke-width="{sw}"/>')
    g.append(f'<polygon points="56,80 100,44 144,80" fill="{p["gable"]}" stroke="{o}" stroke-width="{sw}" stroke-linejoin="round"/>')
    g.append(f'<circle cx="100" cy="66" r="7" fill="{p["window"]}" stroke="{o}" stroke-width="{sw}"/>')
    if detail:
        g.append(f'<path d="M93 66 H107 M100 59 V73" stroke="{o}" stroke-width="1.6"/>')
    g.append(f'<polyline points="40,86 100,34 160,86" fill="none" stroke="{o}" stroke-width="{17 if detail else 19}" '
             f'stroke-linecap="round" stroke-linejoin="round"/>')
    if p["roof"] != "none":
        g.append(f'<polyline points="40,86 100,34 160,86" fill="none" stroke="{p["roof"]}" '
                 f'stroke-width="{12.5 if detail else 14}" stroke-linecap="round" stroke-linejoin="round"/>')
    g.append(f'<circle cx="100" cy="28" r="{5.5 if detail else 7}" fill="{p["window"]}" stroke="{o}" stroke-width="{sw}"/>')
    for x in (73, 115):
        g.append(f'<rect x="{x}" y="92" width="12" height="28" fill="{p["shutter"]}" stroke="{o}" stroke-width="{sw}"/>')
    g.append(f'<rect x="85" y="92" width="30" height="28" fill="{p["window"]}" stroke="{o}" stroke-width="{sw}"/>')
    g.append(f'<path d="M100 92 V120 M85 106 H115" fill="none" stroke="{o}" stroke-width="{2 if detail else 2.6}"/>')
    g.append(f'<path d="M80 92 L100 79 L120 92 Z" fill="{p["trim"]}" stroke="{o}" stroke-width="{sw}" stroke-linejoin="round"/>')
    g.append(f'<rect x="81" y="120" width="38" height="5" fill="{p["trim"]}" stroke="{o}" stroke-width="{sw}"/>')
    if bubble:
        g.append(f'<path d="M16 14 h48 a10 10 0 0 1 10 10 v20 a10 10 0 0 1 -10 10 h-14 l12 18 l-26 -18 h-20 '
                 f'a10 10 0 0 1 -10 -10 v-20 a10 10 0 0 1 10 -10 z" fill="{p["bubble"]}" stroke="{o}" '
                 f'stroke-width="{sw + 0.8}" stroke-linejoin="round"/>')
        # Serbian Dje: a T with a hook hanging off the stem
        g.append(f'<path d="M27 24 H55 M37 24 V47 M37 34 C45 29 55 31 53 41 L51 50" fill="none" stroke="{p["letter"]}" '
                 f'stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>')
    return "".join(g)


SNOW = "#f4f9ff"      # a cool white: tells the snow from the cream bubble and feathers
SNOW_SHADE = "#c9dbe8"
BULBS = ("#ff5a4f", "#ffd34d", "#5ab4ff", "#7be07b")


def snow_cap(ink):
    """A snow band on top of the roof with a scalloped lower edge, icicles, and snow on the
    chimney and the window sill."""
    apex, left, right = (100, 34), (40, 86), (160, 86)
    top, bot = [], []
    for a, b in ((left, apex), (apex, right)):
        dx, dy = b[0] - a[0], b[1] - a[1]
        ln = math.hypot(dx, dy)
        ux, uy = dx / ln, dy / ln
        nx, ny = uy, -ux
        if ny > 0:
            nx, ny = -nx, -ny
        for i in range(10):
            t = i / 9
            cx, cy = a[0] + ux * ln * t, a[1] + uy * ln * t
            top.append((cx + nx * 15, cy + ny * 15))
            wave = -2.0 + 4.5 * abs(math.sin(t * math.pi * 3))
            bot.append((cx + nx * wave, cy + ny * wave))
    d = ("M" + " L".join(f"{x:.1f} {y:.1f}" for x, y in top) + " L"
         + " L".join(f"{x:.1f} {y:.1f}" for x, y in reversed(bot)) + " Z")
    g = [f'<path d="{d}" fill="{SNOW}" stroke="{ink}" stroke-width="3.2" stroke-linejoin="round"/>']
    for x, y, h in ((58, 75, 11), (142, 75, 11), (80, 57, 8), (120, 57, 8)):
        g.append(f'<path d="M{x - 3.5} {y} L{x} {y + h} L{x + 3.5} {y}" fill="{SNOW}" stroke="{ink}" '
                 f'stroke-width="2.4" stroke-linejoin="round"/>')
    g.append(f'<rect x="120" y="29" width="21" height="9" rx="4.5" fill="{SNOW}" stroke="{ink}" stroke-width="3"/>')
    g.append(f'<rect x="79" y="117" width="42" height="7" rx="3.5" fill="{SNOW}" stroke="{ink}" stroke-width="2.6"/>')
    return "".join(g)


def ground(ink):
    # A snow bank from edge to edge: every mask cuts it, on purpose.
    return (f'<path d="M-120 300 L-120 186 C-40 176 20 172 72 178 C88 166 114 166 128 178 C170 172 230 176 300 186 '
            f'L300 300 Z" fill="{SNOW}" stroke="{ink}" stroke-width="3.2" stroke-linejoin="round"/>'
            f'<path d="M44 190 C56 182 68 182 78 186" fill="none" stroke="{SNOW_SHADE}" stroke-width="3" '
            f'stroke-linecap="round"/>')


def garland(ink, r=6.5):
    """Lights on a sagging wire along the eaves of both roof slopes, and two baubles hanging
    from the ends of the roof."""
    wire, bulbs = [], []
    for a, b in (((46, 94), (98, 50)), ((102, 50), (154, 94))):
        for i in range(3):
            x0, y0 = a[0] + (b[0] - a[0]) * i / 3, a[1] + (b[1] - a[1]) * i / 3
            x1, y1 = a[0] + (b[0] - a[0]) * (i + 1) / 3, a[1] + (b[1] - a[1]) * (i + 1) / 3
            mx, my = (x0 + x1) / 2, (y0 + y1) / 2 + 9
            wire.append(f"M{x0:.1f} {y0:.1f} Q{mx:.1f} {my + 5:.1f} {x1:.1f} {y1:.1f}")
            bulbs.append((mx, my + 2))
    g = [f'<path d="{" ".join(wire)}" fill="none" stroke="{ink}" stroke-width="2.2"/>']
    for i, (x, y) in enumerate(bulbs):
        g.append(f'<circle cx="{x:.1f}" cy="{y + r - 2:.1f}" r="{r}" fill="{BULBS[i % 4]}" stroke="{ink}" stroke-width="2.4"/>')
    for x, color in ((40, "#3c8fe0"), (160, "#ffd34d")):
        y, string, br = 88, 12, 10
        g.append(f'<path d="M{x} {y} V{y + string}" stroke="{ink}" stroke-width="2.2"/>'
                 f'<rect x="{x - 3.5}" y="{y + string - 2}" width="7" height="5" fill="#ffd34d" stroke="{ink}" stroke-width="2"/>'
                 f'<circle cx="{x}" cy="{y + string + br + 2}" r="{br}" fill="{color}" stroke="{ink}" stroke-width="2.8"/>'
                 f'<circle cx="{x - br * 0.35:.1f}" cy="{y + string + br * 0.65 + 2:.1f}" r="{br * 0.28:.1f}" '
                 f'fill="#ffffff" opacity="0.8"/>')
    return "".join(g)


def flake(x, y, r, w):
    s = []
    for k in range(6):
        a = math.pi / 3 * k + math.pi / 2
        s.append(f"M{x} {y} L{x + r * math.cos(a):.1f} {y - r * math.sin(a):.1f}")
        bx, by = x + r * 0.55 * math.cos(a), y - r * 0.55 * math.sin(a)
        for d in (-1, 1):
            ba = a + d * math.pi / 4
            s.append(f"M{bx:.1f} {by:.1f} L{bx + r * 0.38 * math.cos(ba):.1f} {by - r * 0.38 * math.sin(ba):.1f}")
    return f'<path d="{" ".join(s)}" fill="none" stroke="#ffffff" stroke-width="{w}" stroke-linecap="round"/>'


def flakes():
    # Three, large enough to read as snowflakes at 48 px, in the green corners and within the
    # safe zone of the adaptive icon (about 106 units around the centre of the drawing, 87,97).
    # Their lines are thin, as a snowflake's are: lines as thick as the outline made them heavy.
    return flake(158, 40, 17, 3.3) + flake(2, 116, 16, 3.3) + flake(22, 160, 12, 2.88)


def winter(p, garland_too=False, **kw):
    ink = p["outline"]
    q = dict(p, shadow="none")
    d = flakes() + ground(ink) + izba(q, **kw) + snow_cap(ink)
    return d + garland(ink) if garland_too else d


def layer(drawing, bg=None, s=0.31):
    # 108x108 adaptive canvas; the drawing's centre (87,97) goes to the canvas centre
    back = f'<rect width="108" height="108" fill="{bg}"/>' if bg else ""
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">{back}'
            f'<g transform="translate({54 - 87 * s:.2f} {54 - 97 * s:.2f}) scale({s})">{drawing}</g></svg>\n')


def write(path, text):
    with open(path, "w") as f:
        f.write(text)


ART = dict(detail=False, bubble=True, sw=3.2)


# The drawings by season: "" is the usual icon, the others the seasonal ones (Season.kt,
# web/js/season.js, ReciCore Season.swift).
def drawings():
    p = pal(outline="#1b2a12")
    return {"": izba(p, **ART), "snow": winter(p, **ART), "garland": winter(p, garland_too=True, **ART)}


def main():
    mono = izba(line("#000000"), **ART)
    for name, fg in drawings().items():
        suffix = f"_{name}" if name else ""
        dash = f"-{name}" if name else ""
        if "--preview" in sys.argv:
            out = sys.argv[sys.argv.index("--preview") + 1]
            os.makedirs(out, exist_ok=True)
            write(os.path.join(out, f"icon{dash}.svg"), layer(fg, ICON_BG))
        write(os.path.join(RES, f"ic_launcher_fg{suffix}.xml"), svg2vd(layer(fg)))
        # iOS only rounds the corners instead of cutting a circle, so the drawing can be larger.
        write(os.path.join(ROOT, f"web/icon{dash}.svg"), layer(fg, ICON_BG, s=0.42))
    if "--preview" in sys.argv:
        write(os.path.join(out, "icon-mono.svg"), layer(mono, "#ffffff"))
    # The seasonal icons keep the usual outline in the monochrome (themed) icon.
    write(os.path.join(RES, "ic_launcher_mono.xml"), svg2vd(layer(mono)))
    write(os.path.join(ROOT, "web/icon-maskable.svg"), layer(drawings()[""], ICON_BG))


if __name__ == "__main__":
    main()
