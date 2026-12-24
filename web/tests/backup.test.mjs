// Loads tests/progress-sample.json, the file BackupTest.kt loads on Android, so a progress file
// saved by either version opens in the other.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const sample = JSON.parse(readFileSync(resolve(WEB, "../tests/progress-sample.json"), "utf-8"));

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const S = await import("../v221/store.js");

// Settings that belong to one device or one session are not carried over by Android.
const local = ["currentKey", "todayDate", "todayCount", "shuffleSeed"];
// The settings of the hints of 2.8, which went with the tours.
const hints = ["hintDone", "newKnownCount", "favHints", "favHintAt"];
const shared = Object.keys(sample.prefs).filter(k => !local.includes(k) && !hints.includes(k));

test("a progress file loads with every word and setting", () => {
    S.clearProgress();
    assert.equal(S.importData(structuredClone(sample)), Object.keys(sample.progress).length);
    for (const [key, p] of Object.entries(sample.progress)) assert.deepEqual(S.getProgress(key), p, key);
    for (const k of shared) assert.deepEqual(S.prefs[k], sample.prefs[k], k);
});

test("a saved file has the same fields as the sample", () => {
    S.importData(structuredClone(sample));
    const out = JSON.parse(JSON.stringify(S.exportData()));
    assert.equal(out.app, "reci");
    assert.equal(out.format, sample.format);
    assert.deepEqual(out.progress, sample.progress);
    for (const k of shared) assert.deepEqual(out.prefs[k], sample.prefs[k], k);
});

// A file of 2.8, of the iPhone app or of an older web has the settings of the hints: it loads all
// the same, and they are neither kept nor saved again.
test("a file with the hint settings of 2.8 still loads and leaves them out", () => {
    assert.ok("hintDone" in sample.prefs && "newKnownCount" in sample.prefs);
    const old = structuredClone(sample);
    Object.assign(old.prefs, { favHints: 2, favHintAt: 5 });
    assert.equal(S.importData(old), Object.keys(sample.progress).length);
    for (const k of hints) assert.equal(k in S.prefs, false, k);
    const out = JSON.parse(JSON.stringify(S.exportData()));
    for (const k of hints) assert.equal(k in out.prefs, false, k);
    assert.doesNotMatch(storage.get("reci.prefs") ?? "", /hintDone|newKnownCount|favHint/);
});

test("a file of another kind is refused and changes nothing", () => {
    S.importData(structuredClone(sample));
    assert.throws(() => S.importData({ hello: 1 }));
    assert.deepEqual(S.getProgress("да"), sample.progress["да"]);
});

// Schedules no step could give, so a field lost on the way does not come back derived from step.
const scheduled = JSON.parse(readFileSync(resolve(WEB, "../tests/progress-schedule.json"), "utf-8"));

test("the schedule of each word survives a progress file, the storage and a reload", () => {
    assert.equal(S.importData(structuredClone(scheduled)), Object.keys(scheduled.progress).length);
    for (const [key, p] of Object.entries(scheduled.progress)) assert.deepEqual(S.getProgress(key), p, key);
    // The records of the versions before stay as they were: no field added, no due moved.
    const stored = JSON.parse(storage.get("reci.progress"));
    const without = Object.entries(scheduled.progress).map(([key, { learnedAt, ...p }]) => [key, p]);
    assert.deepEqual(stored, Object.fromEntries(without));
    // Apart: a page of 2.17 does not know the field.
    assert.deepEqual(JSON.parse(storage.get("reci.learnedAt")), { "бити": 1766000000000, "да": 1765000000000 });
    S.setStores(id => id);
    for (const [key, p] of Object.entries(scheduled.progress)) assert.deepEqual(S.getProgress(key), p, key);
    const out = JSON.parse(JSON.stringify(S.exportData()));
    assert.deepEqual(out.progress, scheduled.progress);
});

test("a broken schedule field of a progress file counts as 0, the rest of the file loads", () => {
    const broken = JSON.parse(readFileSync(resolve(WEB, "../tests/progress-schedule-broken.json"), "utf-8"));
    assert.equal(S.importData(structuredClone(broken)), Object.keys(broken.progress).length);
    for (const [key, want] of Object.entries(broken.expected)) {
        const p = S.getProgress(key);
        for (const [k, v] of Object.entries(want)) assert.equal(p[k] ?? 0, v, `${k} of ${key}`);
        assert.equal(p.due, broken.progress[key].due, `due of ${key}`);
    }
});
