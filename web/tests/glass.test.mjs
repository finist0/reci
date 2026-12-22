// The rule of "Матовость стекла" against tests/glass.json, which the tests of the Android and
// iPhone apps read too: the range, the default and the largest radius of the frosting, and how the
// setting is kept, saved to a progress file and loaded back.
// Usage: node --test web/tests/glass.test.mjs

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
const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/glass.json"), "utf-8"));
const sample = JSON.parse(readFileSync(resolve(WEB, "../tests/progress-sample.json"), "utf-8"));

// The rule as the fixture words it, written out apart from the code.
const mid = (fixture.min + fixture.max) / 2;
const px = v => (v <= mid ? (v / mid) ** fixture.curve * fixture.middleRadius
    : fixture.middleRadius + ((v - mid) / (fixture.max - mid)) ** fixture.curve * (fixture.maxRadius - fixture.middleRadius));

test("the range and the default are the shared ones", () => {
    assert.equal(fixture.key, "glassBlur");
    assert.equal(S.GLASS.default, fixture.default);
    assert.equal(S.GLASS.min, fixture.min);
    assert.equal(S.GLASS.max, fixture.max);
    assert.equal(S.GLASS.maxRadius, fixture.maxRadius);
    assert.equal(S.GLASS.middleRadius, fixture.middleRadius);
    assert.equal(S.GLASS.curve, fixture.curve);
});

test("a fresh install has the default and its radius", () => {
    assert.equal(S.prefs[fixture.key], fixture.default);
    assert.equal(S.glassRadius(S.prefs[fixture.key]), px(fixture.default));
    assert.equal(S.glassFilter(fixture.default), `blur(${+px(fixture.default).toFixed(2)}px) saturate(1.1)`);
});

test("the radius grows with the setting from 0 through the middle one to the largest", () => {
    assert.equal(S.glassRadius(fixture.min), 0);
    assert.equal(S.glassRadius(mid), fixture.middleRadius);
    assert.equal(S.glassRadius(fixture.max), fixture.maxRadius);
    for (let v = fixture.min + 1; v <= fixture.max; v++) {
        assert.ok(S.glassRadius(v) > S.glassRadius(v - 1), `the radius of ${v} is no larger`);
        assert.ok(Math.abs(S.glassRadius(v) - px(v)) < 1e-9, `${v}: ${S.glassRadius(v)}`);
    }
});

test("a value outside the range is clamped, and one that is no number is the default", () => {
    assert.equal(S.glassRadius(fixture.min - 30), 0);
    assert.equal(S.glassRadius(fixture.max + 30), fixture.maxRadius);
    assert.equal(S.glassRadius(String(fixture.max + 1)), fixture.maxRadius);
    assert.equal(S.glassRadius("20"), S.glassRadius(20));
    assert.equal(S.glassRadius(20.4), S.glassRadius(20));
    for (const v of [undefined, null, "", " ", "much", NaN, Infinity, -Infinity, {}]) {
        assert.equal(S.glassRadius(v), px(fixture.default), String(v));
    }
});

test("0 turns the blur off, any other value blurs", () => {
    assert.equal(S.glassFilter(fixture.min), "none");
    assert.equal(S.glassFilter(-5), "none");
    for (const v of [fixture.min + 1, 10, 50, fixture.max]) assert.match(S.glassFilter(v), /^blur\([\d.]+px\) saturate\(1\.1\)$/, String(v));
    assert.equal(S.glassFilter(fixture.max), `blur(${fixture.maxRadius}px) saturate(1.1)`);
});

test("the setting is stored with the others and read back", () => {
    S.setPref(fixture.key, 80);
    assert.equal(S.prefs[fixture.key], 80);
    assert.equal(JSON.parse(storage.get("reci.study.prefs"))[fixture.key], 80);
    S.setPref(fixture.key, 0);
    assert.equal(S.prefs[fixture.key], 0, "0 is a setting, not an absent one");
    assert.equal(S.glassFilter(S.prefs[fixture.key]), "none");
});

test("the setting survives the progress file", () => {
    S.setPref(fixture.key, 73);
    const file = JSON.parse(JSON.stringify(S.exportData()));
    assert.equal(file.prefs[fixture.key], 73);
    S.setPref(fixture.key, fixture.default);
    S.importData(file);
    assert.equal(S.prefs[fixture.key], 73);
    // 0 comes back as 0, not as the default.
    S.setPref(fixture.key, 0);
    const off = JSON.parse(JSON.stringify(S.exportData()));
    S.setPref(fixture.key, 90);
    S.importData(off);
    assert.equal(S.prefs[fixture.key], 0);
});

test("a file without the setting gives the default, one with a broken value is clamped when used", () => {
    S.setPref(fixture.key, 10);
    S.importData(structuredClone(sample));
    assert.equal(fixture.key in sample.prefs, false, "the sample is a file of a version before the setting");
    assert.equal(S.prefs[fixture.key], fixture.default);
    const broken = structuredClone(sample);
    broken.prefs[fixture.key] = 400;
    S.importData(broken);
    assert.equal(S.glassRadius(S.prefs[fixture.key]), fixture.maxRadius);
    broken.prefs[fixture.key] = "much";
    S.importData(broken);
    assert.equal(S.glassRadius(S.prefs[fixture.key]), px(fixture.default));
});
