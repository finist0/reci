// The browser storage refusing a write: store.js must say so instead of dropping it silently.

import { test } from "node:test";
import assert from "node:assert/strict";

const storage = new Map();
// Keys whose writes fail, as a full or blocked storage fails them.
const full = new Set();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => {
        if (full.has(k)) throw new DOMException("quota", "QuotaExceededError");
        storage.set(k, String(v));
    },
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const S = await import("../js/store.js");
let changes = 0;
S.onChange(() => changes++);

test("a refused write of the progress is reported until a write of it succeeds", () => {
    assert.equal(S.unsaved(), false);
    full.add("reci.progress");
    S.putProgress("да", { ...S.emptyProgress, seen: 1 });
    // Saving the file flushes the pending write first.
    S.exportData();
    assert.equal(S.unsaved(), true);
    assert.equal(storage.has("reci.progress"), false);

    // The settings still save, which does not make the progress saved.
    const before = changes;
    S.setPref("cardCount", 5);
    assert.equal(storage.has("reci.prefs"), true);
    assert.equal(S.unsaved(), true);
    assert.equal(changes, before + 1, "only the setting changed");

    full.clear();
    S.putProgress("да", { ...S.emptyProgress, seen: 2 });
    S.exportData();
    assert.equal(S.unsaved(), false);
    assert.equal(JSON.parse(storage.get("reci.progress")).да.seen, 2);
});

test("a refused write of the settings is reported too, and the page is told at once", () => {
    full.add("reci.prefs");
    const before = changes;
    S.setPref("cardCount", 6);
    assert.equal(S.unsaved(), true);
    assert.ok(changes > before);
    full.clear();
    S.setPref("cardCount", 7);
    assert.equal(S.unsaved(), false);
});
