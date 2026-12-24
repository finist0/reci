// Where the tips of a step of a tour go, on any screen and with any font size: the main tip with
// the buttons, a tip for each target with an arrow to the ring around it. No tip covers another
// tip, a ring or an arrow, and no arrow crosses another or runs over a tip or a ring.
//
// A port of data/TourLayout.kt, step for step: tests/tour-layout.json checks both (and the
// iPhone app's, to come). A pure function in CSS pixels, with the sizes of the texts asked
// through `tip` and `main`. What does not fit on one screen is split: targets go to further
// screens of the step, and a target whose tip fits nowhere has its text told in the main tip,
// with the arrow from there.

// From the edges of the safe area.
export const MARGIN = 16;
// The ring around a target, outside it.
export const RING = 6;
// Between a tip and the ring of its target: room for the arrow.
export const GAP = 24;
// Between any two things placed.
export const SPACE = 8;
// The main tip on a wide screen keeps a reading width.
export const MAIN_MAX = 480;
// A tip beside its target takes at most this share of the width.
export const SIDE = 0.6;
export const MIN_ARROW = 16;
// The largest corner radius of a ring as drawn: an arrow ends on the straight part of its edge.
export const CORNER = 22;
// How far the middle of a finished arrow leaves the straight line: a share of its length, at
// most a few pixels.
const BEND = 0.06;
const BULGE = 5;
const STEP = 8;
const SEGMENTS = 12;
// The widths of a tip under or over its target, as shares of the inner width.
const WIDTHS = [0.8, 0.6, 1];
// The places tried for each tip, and the arrows an attempt may try in all.
const TRIES = 4;
const BUDGET = 20000;
const EPS = 0.5;

const clamp = (v, lo, hi) => Math.min(Math.max(v, lo), hi);

export class Box {
    constructor(l, t, r, b) {
        this.l = l;
        this.t = t;
        this.r = r;
        this.b = b;
    }
    get w() { return this.r - this.l; }
    get h() { return this.b - this.t; }
    get cx() { return (this.l + this.r) / 2; }
    get cy() { return (this.t + this.b) / 2; }
    grow(d) { return new Box(this.l - d, this.t - d, this.r + d, this.b + d); }
    meets(o, gap = 0) { return this.l < o.r + gap && o.l < this.r + gap && this.t < o.b + gap && o.t < this.b + gap; }
    within(o) { return this.l >= o.l - EPS && this.t >= o.t - EPS && this.r <= o.r + EPS && this.b <= o.b + EPS; }
}

export const pt = (x, y) => ({ x, y });

// A quadratic curve from a tip to the ring of its target.
export class Arrow {
    constructor(from, via, to) {
        this.from = from;
        this.via = via;
        this.to = to;
    }
    at(s) {
        const u = 1 - s, { from, via, to } = this;
        return pt(u * u * from.x + 2 * u * s * via.x + s * s * to.x, u * u * from.y + 2 * u * s * via.y + s * s * to.y);
    }
    get points() {
        this._points ??= Array.from({ length: SEGMENTS + 1 }, (_, i) => this.at(i / SEGMENTS));
        return this._points;
    }
    get segments() {
        this._segs ??= this.points.slice(1).map((q, i) => [this.points[i], q]);
        return this._segs;
    }
    get length() {
        return this.segments.reduce((n, [a, b]) => n + Math.hypot(b.x - a.x, b.y - a.y), 0);
    }
}

// The screen and its safe area: what the bars and the cutouts leave.
export const area = (w, h, { top = 0, bottom = 0, left = 0, right = 0 } = {}) =>
    ({ w, h, top, bottom, left, right, safe: new Box(left, top, w - right, h - bottom) });

// One screen of a step: its targets (indices of the anchors), the ring, the tip and the arrow of
// each, and the main tip. A target told in the main tip has no tip of its own, and its arrow
// starts at the main tip. `scroll`: the main tip is shorter than its text, which scrolls.
const placement = (targets, rings, tips, arrows, main, merged = [], scroll = false) => ({ targets, rings, tips, arrows, main, merged, scroll });

// The first item a generator yields that passes `f`, or null.
function first(gen, f = () => true) {
    for (const x of gen) if (f(x)) return x;
    return null;
}

// Items by value, in the order they first come.
const distinct = (xs, key = x => x) => xs.filter((x, i) => xs.findIndex(y => key(y) === key(x)) === i);

// The screens of a step. `tip(i, maxWidth)`: the size {w, h} of the tip of anchor i, at most that
// wide; `main(maxWidth, merged)`: the size of the main tip with the texts of the targets merged
// into it. `lone`: the step has no text of its own, so its only tip is best told in the main tip.
export function place(ar, anchors, tip, main, lone = false) {
    const p = new Planner(ar, anchors, tip, main);
    return screens(p, anchors, lone).map(s => p.tidy(s));
}

function screens(p, anchors, lone) {
    const order = anchors.map((_, i) => i).sort((a, b) => anchors[a].t - anchors[b].t || anchors[a].l - anchors[b].l);
    if (lone && order.length === 1) return [p.merged(order[0])];
    const all = p.attempt(order);
    if (all) return [all];
    // One target told in the main tip, the lowest first: the main tip sits low.
    for (const i of [...order].reverse()) {
        const one = p.attempt(order, i);
        if (one) return [one];
    }
    // Split: as many targets on a screen as fit, in their order.
    const out = [];
    let group = [];
    let last = null;
    for (const i of order) {
        const more = p.attempt([...group, i]);
        if (more) {
            group = [...group, i];
            last = more;
            continue;
        }
        if (last) out.push(last);
        const single = p.attempt([i]);
        if (single) {
            group = [i];
            last = single;
        } else {
            out.push(p.merged(i));
            group = [];
            last = null;
        }
    }
    if (last) out.push(last);
    return out;
}

class Planner {
    constructor(ar, anchors, tip, main) {
        this.area = ar;
        this.anchors = anchors;
        this.tip = tip;
        this.main = main;
        const s = ar.safe;
        this.inner = new Box(s.l + MARGIN, s.t + MARGIN, s.r - MARGIN, s.b - MARGIN);
        this.mainWidth = Math.min(this.inner.w, MAIN_MAX);
        // How many arrows an attempt may try before it gives up: a screen too small for the step
        // is split without a long search.
        this.budget = 0;
    }

    // The ring around a target, narrower where another target is near: two rings never meet.
    ring(i) {
        const a = this.anchors[i];
        let near = Number.MAX_VALUE;
        this.anchors.forEach((o, j) => {
            if (j !== i) near = Math.min(near, Math.max(Math.max(o.l - a.r, a.l - o.r), Math.max(o.t - a.b, a.t - o.b)));
        });
        return a.grow(clamp(near / 2 - 1, -4, RING));
    }

    // A row of targets over the middle of the screen, as the buttons of a top bar: the tips in a
    // column under them, the leftmost target's at the top, each tip short of the next target, so
    // that the arrows of the targets further right pass beside the tips above.
    stack(targets) {
        if (targets.length < 2) return null;
        const { inner } = this;
        const rings = targets.map(i => this.ring(i));
        const mid = (inner.t + inner.b) / 2;
        if (rings.some(r => r.b > mid) || Math.max(...rings.map(r => r.t)) >= Math.min(...rings.map(r => r.b))) return null;
        const order = targets.map((_, i) => i).sort((a, b) => rings[a].cx - rings[b].cx);
        const ms = this.main(this.mainWidth, []);
        const tips = targets.map(() => null);
        const arrows = targets.map(() => null);
        let y = Math.max(...rings.map(r => r.b)) + GAP;
        for (let k = 0; k < order.length; k++) {
            const n = order[k];
            const ring = rings[n];
            const cap = k + 1 < order.length ? rings[order[k + 1]].l - SPACE - inner.l : inner.w;
            if (cap < 120) return null;
            const s = this.tip(targets[n], Math.max(Math.min(cap, inner.w * WIDTHS[0]), Math.min(cap, 160)));
            const b = new Box(inner.l, y, inner.l + s.w, y + s.h);
            const placed = tips.filter(Boolean);
            const a = first(this.arrowsFor(b, ring), a => this.clear(a, b, ring, [...rings.filter(r => r !== ring), ...placed], arrows.filter(Boolean)));
            if (!a) return null;
            tips[n] = b;
            arrows[n] = a;
            y = b.b + SPACE;
        }
        const mainBox = first(this.slide(ms, inner.b - ms.h, y + SPACE, -STEP));
        if (!mainBox) return null;
        if (arrows.some(a => crosses(a, mainBox))) return null;
        // A tip placed later may still lie across the arrow of one above it, as when the row is
        // far from the edge the tips start at: then the stack is no way.
        const p = placement(targets, rings, tips, arrows, mainBox);
        return problems(this.area, p).length ? null : p;
    }

    // All the targets on one screen; `merge`, one of them, told in the main tip.
    attempt(targets, merge = null) {
        if (merge === null) {
            const s = this.stack(targets);
            if (s) return s;
        }
        const rings = targets.map(i => this.ring(i));
        const m = merge === null ? -1 : targets.indexOf(merge);
        const ms = this.main(this.mainWidth, merge === null ? [] : [merge]);
        this.budget = BUDGET;
        let mainArrow = null;
        const mainBox = first(this.slide(ms, this.inner.b - ms.h, this.inner.t, -STEP), b => {
            if (rings.some((r, k) => r.meets(b, k === m ? GAP - EPS : SPACE))) return false;
            if (m < 0) return true;
            mainArrow = first(this.arrowsFor(b, rings[m]), a => this.clear(a, b, rings[m], rings.filter((_, k) => k !== m), []));
            return mainArrow !== null;
        });
        if (!mainBox) return null;
        const tips = targets.map(() => null);
        const arrows = targets.map(() => null);
        if (m >= 0) arrows[m] = mainArrow;
        // Each tip in its first places that fit, nearest first; a later tip that fits nowhere
        // moves an earlier one to its next place.
        const next = n => {
            if (n === targets.length) return true;
            if (n === m) return next(n + 1);
            const ring = rings[n];
            const others = rings.filter((_, k) => k !== n);
            let tried = 0;
            for (const family of this.families(targets[n], ring)) {
                if (this.budget <= 0) return false;
                const placed = tips.filter(Boolean);
                const drawn = arrows.filter(Boolean);
                let hit = null;
                for (const b of family) {
                    const a = this.fit(b, ring, rings, others, mainBox, placed, drawn);
                    if (a) {
                        hit = [b, a];
                        break;
                    }
                }
                if (!hit) continue;
                [tips[n], arrows[n]] = hit;
                if (next(n + 1)) return true;
                tips[n] = null;
                arrows[n] = null;
                if (++tried === TRIES) break;
            }
            return false;
        };
        if (!next(0)) return null;
        return placement(targets, rings, tips, arrows, mainBox, merge === null ? [] : [merge]);
    }

    // The arrow of a tip at b, if the tip fits there among what is placed.
    fit(b, ring, rings, others, mainBox, tips, arrows) {
        if (rings.some(r => r.meets(b, r === ring ? GAP - EPS : SPACE))) return null;
        if (b.meets(mainBox, SPACE) || tips.some(t => t.meets(b, SPACE))) return null;
        if (arrows.some(a => crosses(a, b.grow(SPACE / 2)))) return null;
        return first(this.arrowsFor(b, ring), a => this.budget-- > 0 && this.clear(a, b, ring, [...others, ...tips, mainBox], arrows));
    }

    // The last way: the text of the target in the main tip, which fits in the band away from the
    // target and scrolls when it is longer.
    merged(i) {
        const { inner } = this;
        const ring = this.ring(i);
        const ms = this.main(this.mainWidth, [i]);
        const above = new Box(inner.l, inner.t, inner.r, ring.t - GAP);
        const below = new Box(inner.l, ring.b + GAP, inner.r, inner.b);
        // Nearest the bottom first, as the main tip of any other step.
        for (const b of this.slide(ms, inner.b - ms.h, inner.t, -STEP)) {
            if (b.meets(ring, GAP - EPS)) continue;
            const a = first(this.arrowsFor(b, ring), a => this.clear(a, b, ring, [], []));
            if (a) return placement([i], [ring], [null], [a], b, [i]);
        }
        const band = above.h >= below.h ? above : below;
        const h = Math.min(ms.h, Math.max(band.h, 48));
        const y = band === above ? band.b - h : band.t;
        const x = inner.cx - ms.w / 2;
        const b = new Box(x, y, x + ms.w, y + h);
        const a = first(this.arrowsFor(b, ring), a => this.clear(a, b, ring, [], [])) ?? straight(b, ring);
        return placement([i], [ring], [null], [a], b, [i], ms.h > h + EPS);
    }

    // Boxes of a size centred across the inner area, from y0 to y1 by dy.
    *slide(s, y0, y1, dy) {
        const x = this.inner.cx - s.w / 2;
        for (let y = y0; dy < 0 ? y >= y1 - EPS : y <= y1 + EPS; y += dy) yield new Box(x, y, x + s.w, y + s.h);
    }

    // The places for the tip of anchor i, in families that differ in more than a few pixels:
    // under or over the target, whichever side has more room first, then beside it, then the
    // other way; in each, a few widths and alignments, and the places nearest the target first.
    *families(i, ring) {
        const { inner } = this;
        const upper = ring.cy < (inner.t + inner.b) / 2;
        const ways = [upper, !upper];
        for (let k = 0; k < 2; k++) {
            const down = ways[k];
            if (k === 1) for (const left of [true, false]) yield this.beside(i, ring, left);
            const sizes = distinct(WIDTHS.map(f => this.tip(i, inner.w * f)), s => `${s.w},${s.h}`);
            for (const s of sizes) {
                const xs = distinct([ring.cx - s.w / 2, inner.l, inner.r - s.w].map(x => clamp(x, inner.l, Math.max(inner.l, inner.r - s.w))));
                for (const x of xs) {
                    yield (function* () {
                        if (down) {
                            for (let y = ring.b + GAP; y + s.h <= inner.b + EPS; y += STEP) yield new Box(x, y, x + s.w, y + s.h);
                        } else {
                            for (let y = ring.t - GAP - s.h; y >= inner.t - EPS; y -= STEP) yield new Box(x, y, x + s.w, y + s.h);
                        }
                    })();
                }
            }
        }
    }

    *beside(i, ring, left) {
        const { inner } = this;
        const room = left ? ring.l - GAP - inner.l : inner.r - ring.r - GAP;
        const maxW = Math.min(room, inner.w * SIDE);
        if (maxW < 96) return;
        const s = this.tip(i, maxW);
        if (s.h > inner.h) return;
        const x = left ? ring.l - GAP - s.w : ring.r + GAP;
        const y0 = clamp(ring.cy - s.h / 2, inner.t, inner.b - s.h);
        yield new Box(x, y0, x + s.w, y0 + s.h);
        for (let d = STEP; y0 - d >= inner.t - EPS || y0 + d + s.h <= inner.b + EPS; d += STEP) {
            if (y0 + d + s.h <= inner.b + EPS) yield new Box(x, y0 + d, x + s.w, y0 + d + s.h);
            if (y0 - d >= inner.t - EPS) yield new Box(x, y0 - d, x + s.w, y0 - d + s.h);
        }
    }

    // Arrows from a tip to the ring, the gentle bends first.
    *arrowsFor(b, ring) {
        let ends = [];
        if (b.t >= ring.b) {
            ends = [...pairs(b.l, b.r, ring.l, ring.r, ring.cx).map(([f, t]) => [pt(f, b.t), pt(t, ring.b)]),
                ...sideways(b, ring, b.t + Math.min(18, b.h / 2), ring.b)];
        } else if (b.b <= ring.t) {
            ends = [...pairs(b.l, b.r, ring.l, ring.r, ring.cx).map(([f, t]) => [pt(f, b.b), pt(t, ring.t)]),
                ...sideways(b, ring, b.b - Math.min(18, b.h / 2), ring.t)];
        } else if (b.r <= ring.l) {
            ends = pairs(b.t, b.b, ring.t, ring.b, ring.cy).map(([f, t]) => [pt(b.r, f), pt(ring.l, t)]);
        } else if (b.l >= ring.r) {
            ends = pairs(b.t, b.b, ring.t, ring.b, ring.cy).map(([f, t]) => [pt(b.l, f), pt(ring.r, t)]);
        }
        for (const [from, to] of ends) {
            for (const k of [0.2, -0.2, 0]) {
                const mx = (from.x + to.x) / 2, my = (from.y + to.y) / 2;
                const dx = to.x - from.x, dy = to.y - from.y;
                yield new Arrow(from, pt(mx - dy * k, my + dx * k), to);
            }
        }
    }

    // A screen as it is drawn: a lone tip told in the main tip goes next to its target, under it
    // or else over it; each arrow goes nearly straight between the edges that face each other,
    // where it is clear. The search above keeps its bends for the ways only they find.
    tidy(placed) {
        const { inner } = this;
        const p = { ...placed, arrows: placed.arrows.slice() };
        let docked = false;
        if (p.rings.length === 1 && !p.tips[0]) {
            const ring = p.rings[0], m = p.main;
            const y = [ring.b + GAP, ring.t - GAP - m.h].find(y => y >= inner.t - EPS && y + m.h <= inner.b + EPS);
            if (y !== undefined) {
                p.main = new Box(m.l, y, m.r, y + m.h);
                docked = true;
            }
        }
        for (const [n, ring] of p.rings.entries()) {
            const own = p.tips[n] ?? p.main;
            const others = [...p.tips.filter((b, k) => b && k !== n), ...(p.tips[n] ? [p.main] : []), ...p.rings.filter((_, k) => k !== n)];
            const a = first(direct(own, ring), a => this.clear(a, own, ring, others, p.arrows.filter((_, k) => k !== n)));
            if (a) p.arrows[n] = a;
            // The arrow from where the main tip was does not reach it here.
            else if (docked) return placed;
        }
        return p;
    }

    clear(a, own, ring, boxes, arrows) {
        if (a.length < MIN_ARROW) return false;
        const { w, h } = this.area;
        if (a.points.some(p => p.x < 0 || p.x > w || p.y < 0 || p.y > h)) return false;
        return problem(a, own, ring, boxes.map(x => x.grow(2)), arrows) === null;
    }
}

// From the side of a tip under or over a ring that lies beyond that side: past the tips stacked
// above it, as in a column of tips under a row of buttons.
function sideways(b, ring, y, ry) {
    const ri = Math.min(8, ring.w / 2);
    if (ring.cx > b.r) return [[pt(b.r, y), pt(clamp(ring.cx, ring.l + ri, ring.r - ri), ry)]];
    if (ring.cx < b.l) return [[pt(b.l, y), pt(clamp(ring.cx, ring.l + ri, ring.r - ri), ry)]];
    return [];
}

// Where an arrow leaves the edge [a0, a1] of a tip and meets the edge [r0, r1] of a ring, along
// one axis: towards the middle of the ring, then near the ends of the tip's edge.
function pairs(a0, a1, r0, r1, rc) {
    const inset = Math.min(18, (a1 - a0) / 2);
    const ri = Math.min(8, (r1 - r0) / 2);
    const starts = distinct([clamp(rc, a0 + inset, a1 - inset), a0 + inset, a1 - inset]);
    return starts.flatMap(f => distinct([clamp(f, r0 + ri, r1 - ri), rc]).map(t => [f, t]));
}

// Arrows from a tip to the edge of the ring that faces it, past the rounded corners of the ring:
// the shortest first, each bent a little to either side, then straight.
function direct(b, ring) {
    const inset = Math.min(CORNER, ring.w / 2, ring.h / 2);
    // Along one axis: from the edge [a0, a1] of the tip, at the middle of the ring or near either
    // end, to the nearest point of the flat part of the ring's edge [r0, r1].
    const along = (a0, a1, r0, r1, rc) => {
        const end = Math.min(16, (a1 - a0) / 2);
        return distinct([clamp(rc, a0 + end, a1 - end), a0 + end, a1 - end]).map(f => [f, clamp(f, r0 + inset, r1 - inset)]);
    };
    const ends = [];
    if (b.b <= ring.t || b.t >= ring.b) {
        const over = b.b <= ring.t, y = over ? b.b : b.t, ry = over ? ring.t : ring.b;
        for (const [f, t] of along(b.l, b.r, ring.l, ring.r, ring.cx)) ends.push([pt(f, y), pt(t, ry)]);
        // Past the tips stacked above it, from the side that the ring lies beyond.
        if (ring.cx > b.r || ring.cx < b.l) {
            const sy = over ? b.b - Math.min(16, b.h / 2) : b.t + Math.min(16, b.h / 2);
            ends.push([pt(ring.cx > b.r ? b.r : b.l, sy), pt(clamp(ring.cx, ring.l + inset, ring.r - inset), ry)]);
        }
    }
    if (b.r <= ring.l || b.l >= ring.r) {
        const left = b.r <= ring.l, x = left ? b.r : b.l, rx = left ? ring.l : ring.r;
        for (const [f, t] of along(b.t, b.b, ring.t, ring.b, ring.cy)) ends.push([pt(x, f), pt(rx, t)]);
    }
    const length = ([f, t]) => Math.hypot(t.x - f.x, t.y - f.y);
    return ends.sort((a, b) => length(a) - length(b)).flatMap(([f, t]) => {
        const k = Math.min(BEND, BULGE / length([f, t]));
        const mx = (f.x + t.x) / 2, my = (f.y + t.y) / 2, dx = t.x - f.x, dy = t.y - f.y;
        return [2 * k, -2 * k, 0].map(c => new Arrow(f, pt(mx - dy * c, my + dx * c), t));
    });
}

function straight(b, ring) {
    const from = pt(clamp(ring.cx, b.l, b.r), b.b <= ring.t ? b.b : b.t);
    const to = pt(ring.cx, b.b <= ring.t ? ring.t : ring.b);
    return new Arrow(from, pt((from.x + to.x) / 2, (from.y + to.y) / 2), to);
}

// What is wrong with an arrow from `own` to `ring` among the other boxes and arrows, if anything.
function problem(a, own, ring, boxes, arrows) {
    const segs = a.segments;
    for (let k = 0; k < segs.length; k++) {
        const [p, q] = segs[k];
        if (k > 0 && cuts(p, q, own)) return "runs over its own tip";
        if (k < segs.length - 1 && cuts(p, q, ring)) return "runs over its own ring";
        if (boxes.some(x => cuts(p, q, x))) return "runs over a tip or a ring";
    }
    for (const o of arrows) {
        if (segs.some(([p, q]) => o.segments.some(([c, d]) => intersect(p, q, c, d)))) return "crosses another arrow";
    }
    return null;
}

const crosses = (a, b) => a.segments.some(([p, q]) => cuts(p, q, b));

// Whether the segment p-q runs through the inside of the box (touching an edge does not count).
export function cuts(p, q, b) {
    const r = b.grow(-EPS);
    if (r.w <= 0 || r.h <= 0) return false;
    let t0 = 0, t1 = 1;
    const dx = q.x - p.x, dy = q.y - p.y;
    for (const [pp, qq] of [[-dx, p.x - r.l], [dx, r.r - p.x], [-dy, p.y - r.t], [dy, r.b - p.y]]) {
        if (Math.abs(pp) < 1e-6) {
            if (qq < 0) return false;
        } else {
            const t = qq / pp;
            if (pp < 0) {
                if (t > t1) return false;
                if (t > t0) t0 = t;
            } else {
                if (t < t0) return false;
                if (t < t1) t1 = t;
            }
        }
    }
    return t0 < t1;
}

function intersect(a, b, c, d) {
    const cross = (o, p, q) => (p.x - o.x) * (q.y - o.y) - (p.y - o.y) * (q.x - o.x);
    const d1 = cross(c, d, a), d2 = cross(c, d, b), d3 = cross(a, b, c), d4 = cross(a, b, d);
    return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0));
}

// What breaks the rules in a placement, for the tests and for a check on a real screen: a tip
// outside the safe area, two things over each other, an arrow over a tip, a ring or another
// arrow, a target without an arrow.
export function problems(ar, p) {
    const out = [];
    const safe = ar.safe;
    const tips = p.tips.filter(Boolean);
    if (!p.main.within(safe)) out.push("main tip outside the safe area");
    p.tips.forEach((b, n) => b && !b.within(safe) && out.push(`tip ${p.targets[n]} outside the safe area`));
    const boxes = [...tips, p.main];
    for (let i = 0; i < boxes.length; i++) for (let j = i + 1; j < boxes.length; j++) if (boxes[i].meets(boxes[j])) out.push("tips over each other");
    for (const b of boxes) for (const r of p.rings) if (b.meets(r)) out.push("a tip over a ring");
    if (p.arrows.length !== p.targets.length) out.push("a target without an arrow");
    p.arrows.forEach((a, n) => {
        const own = p.tips[n] ?? p.main;
        const ring = p.rings[n];
        const others = [...boxes.filter(b => b !== own), ...p.rings.filter((_, k) => k !== n)];
        const what = problem(a, own, ring, others, p.arrows.slice(n + 1));
        if (what) out.push(`arrow to ${p.targets[n]}: ${what}`);
        if (a.length < MIN_ARROW) out.push(`arrow to ${p.targets[n]} too short`);
    });
    return out;
}
