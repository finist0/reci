// The journal of study days: what writes it, what clears it, and its way through a backup.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const storage = new Map([["reci.prefs", JSON.stringify({ deck: "sr-ru", uiLang: "ru" })]]);
globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, String(v)), removeItem: k => storage.delete(k) };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
globalThis.fetch = async url => {
    const text = readFileSync(new URL("../" + url, import.meta.url), "utf-8");
    return { ok: true, json: async () => JSON.parse(text), text: async () => text };
};
const S = await import("../v223/store.js");
const R = await import("../v223/repo.js");
const B = await import("../v223/anki/library-backup.js");
await R.load();

// Noon of 24 December 2026 and the days after it.
const FIRST = 20811;
const go = days => { R.clock.now = () => new Date(2026, 11, 24 + days, 12).getTime(); };
const words = R.words.filter(w => !R.isArticle(w));
const saved = (key = "reci.studyDays") => JSON.parse(storage.get(key) ?? "{}");
const journal = (days, from = days[0]) => ({ studyDays: { sr: days }, studyDaysFrom: { sr: from } });
// As import-library.js restores a backup; the app then loads its page anew.
const restore = scopes => { for (const [k, v] of S.scopeWrites(scopes)) storage.set(k, v); S.rereadBackup(); };
const fresh = () => { S.clearProgress(); R.restart(); go(0); };

test("a day is kept by an answer, not by a showing, and once", () => {
    fresh();
    R.markShown(words[0]);
    assert.deepEqual(saved(), {});
    R.answer(words[0], 1);
    R.answer(words[1], 3);
    assert.deepEqual(saved(), journal([FIRST]));
    go(2);
    R.answer(words[2], 3, true);
    assert.deepEqual(saved(), journal([FIRST, FIRST + 2]));
    assert.deepEqual([R.progressDays().row, R.progressDays().atLeast], [1, false]);
});

test("a changed answer leaves the day, an answer to an article counts", () => {
    fresh();
    R.answer(words[0], 3);
    R.answer(words[0], 1);
    assert.deepEqual(saved(), journal([FIRST]));
    go(1);
    R.answer(R.words.find(R.isArticle), 3);
    assert.deepEqual(saved(), journal([FIRST, FIRST + 1]));
});

test("a clock set back writes no day before the first one", () => {
    fresh();
    R.answer(words[0], 1);
    go(-3);
    R.answer(words[1], 1);
    assert.deepEqual(saved(), journal([FIRST]));
});

test("each language has a journal of its own, and a reset clears that one alone", async () => {
    fresh();
    R.answer(words[0], 1);
    await R.switchDeck("ru-sr");
    assert.deepEqual(S.studied("ru"), { days: [], from: undefined });
    go(1);
    R.answer(R.words.find(w => !R.isArticle(w)), 1);
    assert.deepEqual(saved("ru-sr.reci.studyDays"), { studyDays: { ru: [FIRST + 1] }, studyDaysFrom: { ru: FIRST + 1 } });
    R.resetAll();
    assert.deepEqual(S.studied("ru"), { days: [], from: undefined });
    await R.switchDeck("sr-ru");
    assert.deepEqual(S.studied("sr"), { days: [FIRST], from: FIRST });
});

test("the whole library carries the journal of each language", async t => {
    fresh();
    globalThis.indexedDB = { databases: async () => [] };
    t.after(() => { delete globalThis.indexedDB; });
    R.answer(words[0], 1);
    const { scopes } = await B.readLibrary(await B.exportLibrary());
    assert.deepEqual(scopes.get("sr-ru").studyDays, { sr: [FIRST] });
    assert.equal(scopes.get("ru-sr").studyDays, undefined);
});

test("a backup carries the journal, and one without it clears it", () => {
    fresh();
    R.answer(words[0], 1);
    go(1);
    R.answer(words[1], 1);
    const file = JSON.parse(JSON.stringify(B.scopedBackup("sr-ru")));
    assert.deepEqual([file.studyDays, file.studyDaysFrom], Object.values(journal([FIRST, FIRST + 1])));
    B.validateScope(file);
    S.clearProgress();
    restore([["sr-ru", file]]);
    assert.deepEqual(S.studied("sr"), { days: [FIRST, FIRST + 1], from: FIRST });
    const { studyDays, studyDaysFrom, ...old } = file;
    B.validateScope(old);
    restore([["sr-ru", old]]);
    assert.deepEqual(S.studied("sr"), { days: [], from: undefined });
});

test("a broken journal is refused", () => {
    const file = { app: "reci", format: 1, prefs: {}, progress: {} };
    B.validateScope({ ...file, ...journal([5, 6, 9], 3) });
    for (const bad of [journal([6, 5]), journal([5, 5]), journal([5.5]), journal([-1]), journal(["5"]), journal([]), journal([5], 6), journal([5], -1),
        { studyDays: { sr: [5] } }, { studyDaysFrom: { sr: 5 } }, { studyDays: { sr: [5], ru: [5] }, studyDaysFrom: { sr: 5, ru: 5 } },
        { studyDays: [5], studyDaysFrom: 5 }, { studyDays: {}, studyDaysFrom: {} }, { studyDays: { sr: [5] }, studyDaysFrom: { ru: 5 } }, { studyDays: null, studyDaysFrom: null }])
        assert.throws(() => B.validateScope({ ...file, ...bad }), /invalidBackup/, JSON.stringify(bad));
});
