// Runs tests/study-stats.json, the numbers of «Мой прогресс», against web/v223/study-stats.js;
// StudyStatsTest.kt and StudyStatsTests.swift run the same cases.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const learned = { state: 3, phase: 3, ivl: 7, due: 1767830000000 };
const storage = new Map([["reci.prefs", JSON.stringify({ deck: "sr-ru", uiLang: "ru" })], ["reci.progress", JSON.stringify({ "вода": learned })]]);
globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, String(v)), removeItem: k => storage.delete(k) };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
globalThis.fetch = async url => {
    const text = readFileSync(new URL("../" + url, import.meta.url), "utf-8");
    return { ok: true, json: async () => JSON.parse(text), text: async () => text };
};
const { studyStats, studyDays } = await import("../v223/study-stats.js");
const { emptyProgress } = await import("../v223/store.js");
const { learnedBars, dayWeeks } = await import("../v223/progress-view.js");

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
    const R = await import("../v223/repo.js");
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

// Noon of a Friday, by the clock of the device.
const noon = new Date(2026, 11, 25, 12).getTime();
const at = (back, hour = 12) => new Date(2026, 11, 25 - back, hour).getTime();
const known = learnedAt => ({ p: { ...emptyProgress, state: 3, phase: 3, ivl: 7, learnedAt } });
const shown = last => ({ p: { ...emptyProgress, last } });

test("the words learned are counted by day and by month", () => {
    const got = studyDays([known(at(0, 0)), known(at(1, 23)), known(at(6)), known(at(7)), known(at(29)), known(at(30)), known(at(-1)),
        { ...known(at(1)), article: true }, { p: { ...known(at(1)).p, state: 1 } }], noon);
    assert.deepEqual(got.learned[0], [1, 0, 0, 0, 0, 1, 1]);
    assert.equal(got.learned[1].reduce((a, b) => a + b), 5);
    assert.deepEqual([got.learned[1][0], got.learned[1][22]], [1, 1]);
    // 25 and 26 November are 30 and 29 days ago.
    assert.deepEqual(got.learned[2].slice(-2), [2, 4]);
});

test("the days in a row go on until a whole day is missed", () => {
    const row = (...back) => studyDays(back.map(b => shown(at(b))), noon).row;
    assert.equal(row(0, 1, 2, 4), 3);
    assert.equal(row(1, 2), 2);
    assert.equal(row(2, 3), 0);
    assert.equal(row(), 0);
    assert.equal(row(-1), 0);
});

test("a day counts by a card shown or a word learned, an article shown too", () => {
    const got = studyDays([known(at(1)), { ...shown(at(0)), article: true }], noon);
    assert.equal(got.row, 2);
    assert.equal(got.weeks.length, 35);
    // The last week ends on the Sunday after the Friday.
    assert.deepEqual(got.weeks.slice(-7).map(d => d.on), [false, false, false, true, true, false, false]);
    assert.equal(studyDays([], noon).last, null);
});

test("the pictures tell their days in words", () => {
    const { learned: counts, today, weeks } = studyDays([known(at(1)), known(at(1)), known(at(0))], noon);
    assert.match(learnedBars(counts[0], 0, today), /aria-label="24 декабря: 2; 25 декабря: 1"/);
    assert.match(learnedBars(counts[2], 2, today), /aria-label="декабрь 2026[^"]*: 3"/);
    assert.match(learnedBars(studyDays([], noon).learned[1], 1, today), /aria-label="За это время слов нет"/);
    assert.match(dayWeeks(weeks, today), /aria-label="24 декабря, 25 декабря"/);
});
