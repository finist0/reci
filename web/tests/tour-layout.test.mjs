// The tips of a tour never cover each other, a target or an arrow, on the screens and font scales
// of tests/tour-layout.json, with the sizes of the texts by its model: the cases TourLayoutTest.kt
// runs on Android, run on the port in v216/tour-layout.js.
// Usage: node --test web/tests/tour-layout.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import * as L from "../v216/tour-layout.js";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const fixture = JSON.parse(readFileSync(resolve(ROOT, "tests/tour-layout.json"), "utf-8"));
const m = fixture.model;

// A block of text of n characters at a font scale, at most maxW wide with its padding.
const lines = (n, scale, maxW) => Math.ceil(n / Math.max(1, Math.floor((maxW - 2 * m.padH) / (m.charWidth * scale))));

const tip = (n, scale, maxW) => ({
    w: Math.min(maxW, n * m.charWidth * scale + 2 * m.padH),
    h: lines(n, scale, maxW) * m.lineHeight * scale + 2 * m.padV,
});

function main(texts, scale, maxW) {
    const blocks = texts.filter(n => n > 0);
    const text = blocks.reduce((s, n) => s + lines(n, scale, maxW) * m.lineHeight * scale, 0) +
        m.between * Math.max(0, blocks.length - 1) + (blocks.length ? m.between : 0);
    return { w: maxW, h: 2 * m.padV + text + m.buttons * scale };
}

const areaOf = c => L.area(c.area.w, c.area.h, { top: c.area.top ?? 0, bottom: c.area.bottom ?? 0 });

const place = c => L.place(
    areaOf(c),
    c.anchors.map(a => new L.Box(...a)),
    (i, w) => tip(c.tips[i], c.scale, w),
    (w, merged) => main([c.main, ...merged.map(i => c.tips[i])], c.scale, w),
    c.lone,
);

const placed = new Map(fixture.cases.map(c => [c.name, place(c)]));

test("nothing is over anything else on any screen", () => {
    for (const c of fixture.cases) {
        placed.get(c.name).forEach((p, n) => assert.deepEqual(L.problems(areaOf(c), p), [], `${c.name}, screen ${n + 1}`));
    }
});

test("every target is shown once in its order", () => {
    for (const c of fixture.cases) {
        const all = placed.get(c.name).flatMap(p => p.targets);
        assert.equal(all.length, c.anchors.length, c.name);
        assert.deepEqual([...new Set(all)].sort((a, b) => a - b), c.anchors.map((_, i) => i), c.name);
    }
});

test("an ordinary phone shows each step on one screen", () => {
    const ordinary = fixture.cases.filter(c => c.oneScreen);
    assert.ok(ordinary.length >= 12, "the fixture has ordinary phones");
    for (const c of ordinary) assert.equal(placed.get(c.name).length, 1, c.name);
});

test("a lone tip is told in the main tip", () => {
    for (const c of fixture.cases.filter(c => c.lone)) assert.deepEqual(placed.get(c.name).map(p => p.merged), [[0]], c.name);
});

// The largest font on the smallest phone still shows every target, some of them on further
// screens or in the main tip.
test("the largest font on the smallest phone splits the step", () => {
    assert.ok(placed.get("320x568 x2 card 1").length > 1);
});

test("a segment runs through a box only inside it", () => {
    const b = new L.Box(10, 10, 20, 20);
    assert.ok(L.cuts(L.pt(0, 15), L.pt(30, 15), b));
    assert.ok(!L.cuts(L.pt(0, 10), L.pt(30, 10), b));
    assert.ok(!L.cuts(L.pt(0, 0), L.pt(9, 30), b));
});

// A tip after a skip off the card has no target: the main tip alone, at the bottom.
test("a step with no target is the main tip alone", () => {
    const ar = L.area(360, 640, { top: 24, bottom: 24 });
    const [p, ...more] = L.place(ar, [], () => ({ w: 0, h: 0 }), w => ({ w, h: 100 }));
    assert.deepEqual(more, []);
    assert.deepEqual(p.targets, []);
    assert.deepEqual(L.problems(ar, p), []);
    assert.equal(p.main.b, 640 - 24 - L.MARGIN);
});
