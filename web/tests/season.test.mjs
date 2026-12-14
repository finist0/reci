// The seasonal look by tests/seasons.json, which SeasonTest.kt and ReciCore's SeasonTests run
// too, and the shapes it draws.
// Usage: node --test web/tests/season.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import * as S from "../js/season.js";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/seasons.json"), "utf-8"));

test("each date of the fixture gets its season", () => {
    for (const [date, season] of fixture.dates) {
        const [y, m, d] = date.split("-").map(Number);
        assert.equal(S.seasonOf(y, m, d), season, date);
    }
});

test("today is the fake date when one is set, and the setting off shows no season", t => {
    t.after(() => delete globalThis.reciToday);
    for (const [date, season] of fixture.dates) {
        globalThis.reciToday = date;
        const [year, month, day] = date.split("-").map(Number);
        assert.deepEqual(S.today(), { year, month, day });
        assert.equal(S.current(true), season, date);
        assert.equal(S.current(false), "", date);
    }
});

test("the tab shows the icon of the season", () => {
    assert.equal(S.iconFile(""), "icon-192.png");
    assert.equal(S.iconFile("snow"), "icon-192-snow.png");
    assert.equal(S.iconFile("garland"), "icon-192-garland.png");
    for (const f of ["icon-192.png", "icon-192-snow.png", "icon-192-garland.png"]) readFileSync(resolve(WEB, f));
});

const numbers = d => d.match(/-?\d+(\.\d+)?/g).map(Number);
const points = d => {
    const n = numbers(d);
    return n.flatMap((v, i) => (i % 2 ? [] : [[v, n[i + 1]]]));
};

// The drift keeps to its band: from its top down to 9px onto the card, and within the card.
test("the drift stays over the edge and no deeper than 9px on the card", () => {
    for (const w of [292, 332, 384, 532]) {
        for (const above of [3, 6, 9, 12]) {
            for (const [x, y] of points(S.driftPath(w, above))) {
                assert.ok(x >= 0 && x <= w, `x ${x} of ${w}`);
                assert.ok(y >= 0 && y <= above + 9, `y ${y} with ${above} above`);
            }
        }
    }
});

// With a garland the drift has no drips: it comes down to PINNED at its ends and at the points
// where the wire hangs, and stays above that everywhere else.
test("the drift of the garland days holds the wire at its pins", () => {
    for (const w of [292, 332, 384, 532]) {
        const pins = S.garlandPins(w);
        assert.equal(pins[0], 24);
        assert.ok(Math.abs(pins.at(-1) - (w - 62)) < 1e-9, `${pins.at(-1)} of ${w}`);
        for (const above of [3, 6, 9, 12]) {
            const d = S.driftPath(w, above, pins);
            for (const [x, y] of points(d)) {
                assert.ok(x >= 0 && x <= w, `x ${x} of ${w}`);
                assert.ok(y >= 0 && y <= above + 2 * S.PINNED - 3.5, `y ${y} with ${above} above`);
            }
            // Each pin is the middle of a lump whose lowest point is PINNED under the edge.
            for (const p of pins) {
                const m = d.match(new RegExp(`Q ${p.toFixed(1)} ([\\d.]+) ${(p - 4).toFixed(1)} ([\\d.]+)`));
                assert.ok(m, `no lump at ${p} of ${w}`);
                assert.equal((Number(m[2]) + Number(m[1])) / 2 - above, S.PINNED);
            }
        }
    }
});

// A pile of snow lies on its surface from end to end, keeps to its box, is thicker to the left
// and differs from pile to pile.
test("a pile of snow lies on its edge, thicker to the left", () => {
    for (const [w, h] of [[30, 4], [70, 6], [120, 8], [200, 9]]) {
        for (const seed of [3, 5, 9, 13]) {
            const { edge, fill } = S.capPath(w, h, seed);
            const pts = points(edge);
            assert.deepEqual(pts[0], [0, h]);
            assert.deepEqual(pts.at(-1), [w, h]);
            assert.ok(fill.startsWith(edge) && fill.endsWith(" Z"));
            for (const [x, y] of pts) assert.ok(x >= 0 && x <= w && y >= 0 && y <= h, `${x},${y} in ${w}x${h}`);
            const deep = (from, to) => pts.filter(([x]) => x >= from && x <= to).reduce((a, [, y]) => a + h - y, 0);
            assert.ok(deep(0, w / 2) > deep(w / 2, w), `${w}x${h} seed ${seed}: ${edge}`);
        }
    }
    assert.notEqual(S.capPath(120, 8, 3).edge, S.capPath(120, 8, 5).edge);
});

test("the snowflakes keep to their size", () => {
    for (const s of [4, 6, 9]) {
        for (const [x, y] of points(S.flakePath(50, 6, s))) assert.ok(Math.abs(x - 50) <= s / 2 + 0.05 && Math.abs(y - 6) <= s / 2 + 0.05, `${x},${y}`);
    }
});
