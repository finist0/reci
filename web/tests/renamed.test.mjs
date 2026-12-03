// tests/renamed.json against repo.js (RenamedTest.kt and RenamedTests.swift run it too), then the real deck.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/renamed.json"), "utf-8"));

// Saved before there were schedules: no ivl, ease or lapses, and the move must not add them.
const learned = { state: 3, fav: true, seen: 12, last: 1767225600000, due: 1768435200000, step: 1, phase: 3, streak: 0, showAt: 0 };
const scheduled = { ...learned, ivl: 25, ease: 290, lapses: 1 };
const intro = { state: 1, fav: false, seen: 1, last: 1767312000000, due: 0, step: 0, phase: 1, streak: 0, showAt: 0 };
const merged = { ...learned, seen: 13, last: 1767312000000 };

// An earlier version left both keys studied and a changed answer pending on the kept card.
const pending = { key: "инјекција", before: { ...intro, state: 0, phase: 0, last: 0 }, state: 1, learned: false };
const storage = new Map([
    ["reci.progress", JSON.stringify({ "ињекција": learned, "инјекција": intro })],
    ["reci.prefs", JSON.stringify({ deck: "sr-ru", currentKey: "инјекција", pendingAnswer: pending })],
]);
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
Object.defineProperty(globalThis, "navigator", { configurable: true, value: { language: "ru-RU", languages: ["ru-RU"] } });
globalThis.fetch = async url => {
    const text = readFileSync(resolve(WEB, url), "utf-8");
    return { ok: true, json: async () => JSON.parse(text), text: async () => text };
};

const R = await import("../js/repo.js");
const S = await import("../js/store.js");
await R.load();

function applied(cards, progress) {
    const { put, drop } = R.renamedMoves(cards, k => progress[k]);
    const got = { ...progress };
    for (const k of drop) delete got[k];
    for (const [k, p] of put) got[k] = p;
    return [got, [...put.keys(), ...drop].sort()];
}

for (const c of fixture.cases) {
    test(c.name, () => {
        const [got, forget] = applied(c.cards, c.progress);
        assert.deepEqual(got, c.expect);
        assert.deepEqual(forget, c.forget);
        assert.deepEqual(applied(c.cards, c.expect)[0], c.expect, "a second run changes nothing");
    });
}

test("the deck names the misspelt key in the card that took it over", () => {
    assert.equal(R.word("ињекција"), undefined);
    assert.deepEqual(R.word("инјекција").was, ["ињекција"]);
});

test("progress under a merged key reaches its card at start and is saved there", () => {
    assert.deepEqual(S.getProgress("инјекција"), merged);
    assert.equal(S.getProgress("ињекција"), undefined);
    const saved = S.exportData().progress;
    assert.deepEqual(saved["инјекција"], merged);
    assert.equal("ињекција" in saved, false);
    assert.equal(JSON.parse(storage.get("reci.progress"))["ињекција"], undefined);
});

test("a changed answer pending on the kept card cannot bring back its record before the move", () => {
    const w = R.word("инјекција");
    assert.equal(S.prefs.pendingAnswer, null);
    assert.equal(R.answerOf(w), null);
    assert.deepEqual(R.shownProgress(w), merged);
    R.answer(w, S.KNOWN);
    assert.equal(S.getProgress("инјекција").phase, R.LEARNED);
});

test("progress under a merged key reaches its card from a progress file", () => {
    const file = { app: "reci", format: 1, progress: { "ињекција": scheduled, "инјекција": intro, "кућа": intro } };
    assert.equal(R.importProgress(file), 3);
    assert.deepEqual(S.getProgress("инјекција"), { ...scheduled, seen: 13, last: 1767312000000 });
    assert.equal(S.getProgress("ињекција"), undefined);
    assert.deepEqual(S.getProgress("кућа"), intro);
});

test("the English deck of the same language takes the merged progress too", async () => {
    S.clearProgress();
    S.putProgress("ињекција", learned);
    await R.switchDeck("sr-en");
    assert.deepEqual(S.getProgress("инјекција"), learned);
    assert.equal(S.getProgress("ињекција"), undefined);
    await R.switchDeck("sr-ru");
});
