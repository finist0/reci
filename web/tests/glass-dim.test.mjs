// The rule of "Затемнение карточки" against tests/glass-dim.json, which the tests of the Android
// and iPhone apps read too: the range, the default and the middle of the shading of the winter card,
// the alpha of a tint at each value, and how the setting is kept and saved to a progress file.
// Usage: node --test web/tests/glass-dim.test.mjs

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

const S = await import("../v216/store.js");
const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/glass-dim.json"), "utf-8"));
const sample = JSON.parse(readFileSync(resolve(WEB, "../tests/progress-sample.json"), "utf-8"));

// The rule as the fixture words it, written out apart from the code.
const mid = (fixture.min + fixture.max) / 2;
const rule = (a, v) => (v <= mid ? (a * fixture.middle * v) / mid : a * fixture.middle * (1 - (v - mid) / (fixture.max - mid)) + (v - mid) / (fixture.max - mid));
// The alphas of the tints in style.css.
const TINTS = [0.4, 0.56, 0.68, 0.75, 0.8, 0.84, 0.86, 0.88, 0.9];
// The alpha a tint drawn with alpha a gets under the setting, as style.css makes it of the two
// numbers ui.js sets from glassDim.
const dimmed = (a, value) => {
    const { mul, add } = S.glassDim(value);
    return Math.min(1, a * mul + add);
};

test("the range, the default and the middle are the shared ones", () => {
    assert.equal(fixture.key, "glassDim");
    assert.equal(S.GLASS_DIM.default, fixture.default);
    assert.equal(S.GLASS_DIM.min, fixture.min);
    assert.equal(S.GLASS_DIM.max, fixture.max);
    assert.equal(S.GLASS_DIM.middle, fixture.middle);
});

test("a fresh install has the default, and the middle keeps its share of every tint", () => {
    assert.equal(S.prefs[fixture.key], fixture.default);
    assert.deepEqual(S.glassDim(mid), { mul: fixture.middle, add: 0 });
    for (const a of TINTS) assert.ok(Math.abs(dimmed(a, mid) - a * fixture.middle) < 1e-5);
});

test("the alpha of a tint follows the rule at every value", () => {
    for (const a of TINTS) {
        for (let v = fixture.min; v <= fixture.max; v++) {
            assert.ok(Math.abs(dimmed(a, v) - rule(a, v)) < 1e-5, `a ${a}, v ${v}: ${dimmed(a, v)}, not ${rule(a, v)}`);
        }
    }
});

test("the ends are clear and full, and the tint grows at every step", () => {
    for (const a of TINTS) {
        assert.equal(dimmed(a, fixture.min), 0);
        assert.equal(dimmed(a, fixture.max), 1);
    }
    for (let v = fixture.min + 1; v <= fixture.max; v++) {
        for (const a of TINTS) assert.ok(dimmed(a, v) > dimmed(a, v - 1), `a ${a}: ${v} is no darker`);
    }
});

test("a value outside the range is clamped, and one that is no number is the default", () => {
    assert.deepEqual(S.glassDim(fixture.min - 30), S.glassDim(fixture.min));
    assert.deepEqual(S.glassDim(fixture.max + 30), S.glassDim(fixture.max));
    assert.deepEqual(S.glassDim("20"), S.glassDim(20));
    for (const v of [undefined, null, "", " ", "dark", NaN, Infinity, {}]) assert.deepEqual(S.glassDim(v), S.glassDim(fixture.default), String(v));
});

test("the setting is stored with the others, and 0 is a setting", () => {
    S.setPref(fixture.key, 80);
    assert.equal(JSON.parse(storage.get("reci.study.prefs"))[fixture.key], 80);
    S.setPref(fixture.key, 0);
    assert.equal(S.prefs[fixture.key], 0);
    assert.equal(S.glassDim(S.prefs[fixture.key]).mul, 0);
});

test("the setting survives the progress file, also at 0 and at the top", () => {
    for (const v of [73, fixture.min, fixture.max]) {
        S.setPref(fixture.key, v);
        const file = JSON.parse(JSON.stringify(S.exportData()));
        assert.equal(file.prefs[fixture.key], v);
        S.setPref(fixture.key, fixture.default);
        S.importData(file);
        assert.equal(S.prefs[fixture.key], v);
    }
});

test("a file without the setting gives the default, one with a broken value is clamped when used", () => {
    S.setPref(fixture.key, 10);
    S.importData(structuredClone(sample));
    assert.equal(fixture.key in sample.prefs, false);
    assert.equal(S.prefs[fixture.key], fixture.default);
    const broken = structuredClone(sample);
    broken.prefs[fixture.key] = 400;
    S.importData(broken);
    assert.equal(S.glassDim(S.prefs[fixture.key]).add, 1);
    broken.prefs[fixture.key] = "dark";
    S.importData(broken);
    assert.deepEqual(S.glassDim(S.prefs[fixture.key]), S.glassDim(fixture.default));
});
