// Runs tests/study-stats.json, the numbers of «Мой прогресс», against web/v218/study-stats.js;
// StudyStatsTest.kt and StudyStatsTests.swift run the same cases.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const learned = { state: 3, phase: 3, ivl: 7, due: 1767830000000 };
const storage = new Map([["reci.prefs", JSON.stringify({ deck: "sr-ru" })], ["reci.progress", JSON.stringify({ "вода": learned })]]);
globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, String(v)), removeItem: k => storage.delete(k) };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
globalThis.fetch = async url => {
    const text = readFileSync(new URL("../" + url, import.meta.url), "utf-8");
    return { ok: true, json: async () => JSON.parse(text), text: async () => text };
};
const { studyStats } = await import("../v218/study-stats.js");
const { emptyProgress } = await import("../v218/store.js");

const cases = JSON.parse(readFileSync(new URL("../../tests/study-stats.json", import.meta.url), "utf-8"));

for (const c of cases) {
    test(c.name, t => {
        const zone = process.env.TZ;
        t.after(() => { if (zone === undefined) delete process.env.TZ; else process.env.TZ = zone; });
        process.env.TZ = c.zone;
        const words = c.words.filter(w => !w.pos || w.pos === "phrase")
            .map(w => ({ word: w.key, p: { ...emptyProgress, ...w.p }, chosen: w.chosen ?? true }));
        const got = studyStats(words, c.now, c.reviewKnown);
        assert.deepEqual({ ...got, hard: got.hard.map(h => h.word) }, c.expect);
    });
}

test("a record without the count of its checks still tells its day", () => {
    const now = 1767830000000, p = { state: 3, phase: 3, ivl: 7, due: now + 7 * 86400000 };
    const got = studyStats([{ word: "вода", p, chosen: true }], now, true);
    assert.deepEqual([got.recent, got.undated], [1, 0]);
});

test("the words of another language are not counted, imported ones of the pair are", async () => {
    const R = await import("../v218/repo.js");
    const card = { id: "I:1", fields: ["Zug", "поезд", "", "", ""], sections: ["S:1"], ordinal: 0, source: "g:1" };
    const family = { id: "f", name: "Reise", learned: "sr", translation: "ru", created: 1, sections: [{ id: "S:1", name: "Reise" }], cards: [card] };
    const state = { families: [family], progress: new Map([["I:1", { ...emptyProgress, ...learned }]]), selections: new Map(), revision: 1 };
    const db = { channel: {}, revision: async () => 1, snapshot: async choose => { choose?.(state.families); return structuredClone(state); },
        initializeSelection: async (l, t, ids) => ids };
    await R.load(db);
    assert.equal(R.progressStats().known, 2);
    await R.switchDeck("sr-en");
    assert.equal(R.progressStats().known, 1);
    await R.switchDeck("ru-sr");
    assert.equal(R.progressStats().known, 0);
});
