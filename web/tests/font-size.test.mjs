// The rule of "Размер шрифта" against tests/font-size.json, which FontSizeTest.kt and ReciCore's
// FontSizeTests check too: the range and the default of the slider, and the factor of the text of
// a card other than its headword.
// Usage: node --test web/tests/font-size.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const S = await import("../v223/store.js");
const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/font-size.json"), "utf-8"));

test("the range and the default are the shared ones", () => {
    assert.equal(S.WORD_SIZE.default, fixture.default);
    assert.equal(S.WORD_SIZE.min, fixture.min);
    assert.equal(S.WORD_SIZE.max, fixture.max);
    assert.equal(S.WORD_SIZE.phrase, fixture.phrase);
});

test("a fresh install has the default size and the factor 1 exactly", () => {
    assert.equal(S.prefs.wordSize, fixture.default);
    assert.equal(S.cardScale(S.prefs.wordSize), 1);
});

test("the card text scales as the fixture says", () => {
    assert.ok(fixture.scale.length >= 10, "no cases");
    for (const [size, factor] of fixture.scale) {
        assert.ok(Math.abs(S.cardScale(size) - factor) < 0.00006, `size ${size}: ${S.cardScale(size)}, not ${factor}`);
    }
});

test("the factor grows with the size and stops at the ends of the range", () => {
    const all = [];
    for (let s = fixture.min; s <= fixture.max; s++) all.push(S.cardScale(s));
    for (let i = 1; i < all.length; i++) assert.ok(all[i] > all[i - 1], `the factor of ${fixture.min + i} is no larger`);
    assert.equal(S.cardScale(fixture.min - 10), S.cardScale(fixture.min));
    assert.equal(S.cardScale(fixture.max + 10), S.cardScale(fixture.max));
});

// A backup or an old version may leave a size in another form: a text of a number counts as
// that number, anything else as the default.
test("a size that is no number gives the factor of the default", () => {
    assert.equal(S.cardScale("56"), S.cardScale(56));
    for (const v of [undefined, null, "", "big", NaN, Infinity]) {
        const k = S.cardScale(v);
        assert.ok(Number.isFinite(k) && k >= S.cardScale(fixture.min) && k <= S.cardScale(fixture.max), `${v}: ${k}`);
    }
    assert.equal(S.cardScale(undefined), 1);
    assert.equal(S.cardScale("big"), 1);
});

test("a size set and read back keeps its factor", () => {
    S.setPref("wordSize", 63);
    assert.equal(S.cardScale(S.prefs.wordSize), 1.5);
    S.setPref("wordSize", fixture.default);
});

test("the headword shrinks so its widest word fits, as the fixture says", () => {
    assert.equal(S.HEAD_SHRINK, fixture.head_shrink);
    assert.equal(S.HEAD_ROOM, fixture.head_room);
    assert.ok(fixture.head.length >= 5, "no cases");
    for (const [size, widest, room, want] of fixture.head) {
        const got = S.headSize(size, widest, room);
        assert.ok(Math.abs(got - want) < 0.00006, `${size}, ${widest} on ${room}: ${got}, not ${want}`);
    }
});
