// The journal of study days, tests/study-journal.json and more: what writes it, what clears it, and its way through a backup.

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
const S = await import("../v225/store.js");
const R = await import("../v225/repo.js");
const B = await import("../v225/anki/library-backup.js");
const { journalAfter } = await import("../v225/study-stats.js");
const cases = JSON.parse(readFileSync(new URL("../../tests/study-journal.json", import.meta.url), "utf-8"));
await R.load();

// Noon of 24 December 2026 and the days after it.
const FIRST = 20811;
const go = days => { R.clock.now = () => new Date(2026, 11, 24 + days, 12).getTime(); };
const words = R.words.filter(w => !R.isArticle(w));
const saved = (key = "reci.studyDays") => JSON.parse(storage.get(key) ?? "{}");
const journal = (days, from = 0) => ({ studyDays: { sr: days }, studyDaysFrom: { sr: from } });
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

for (const c of cases.writing) test("journal: " + c.name, t => {
    const zone = process.env.TZ;
    t.after(() => { if (zone === undefined) delete process.env.TZ; else process.env.TZ = zone; });
    process.env.TZ = c.zone;
    const words = c.words.map(w => ({ p: { ...S.emptyProgress, ...w.p }, article: ["compare", "note"].includes(w.pos) }));
    const got = c.answers.reduce((j, now) => journalAfter(j, words, now, c.others), c.before && { days: c.before.studyDays, from: c.before.studyDaysFrom });
    assert.deepEqual({ studyDays: got.days, studyDaysFrom: got.from }, c.after);
});

test("the days of the records stay in the journal when their cards come again", () => {
    fresh();
    S.putProgress(words[1].key, { ...S.emptyProgress, seen: 1, last: new Date(2026, 11, 23, 12).getTime() });
    R.answer(words[0], 1);
    assert.deepEqual(saved(), journal([FIRST - 1, FIRST], FIRST));
    S.putProgress(words[1].key, { ...S.emptyProgress, seen: 2, last: R.clock.now() });
    assert.deepEqual([R.progressDays().row, R.progressDays().atLeast], [2, true]);
});

test("a tick in a list keeps no day", () => {
    fresh();
    R.setLearned(words[0], true);
    assert.deepEqual(saved(), {});
});

test("another language only looked at leaves a new learner's journal whole", async () => {
    fresh();
    await R.switchDeck("ru-sr");
    R.step(1);
    R.markShown(R.current());
    await R.switchDeck("sr-ru");
    assert.ok(Object.values(JSON.parse(storage.get("ru-sr.reci.progress"))).some(p => p.seen === 1));
    R.answer(words[0], 1);
    assert.deepEqual(saved(), journal([FIRST]));
    storage.delete("ru-sr.reci.progress");
});

test("a broken journal is read as none, and an answer mends it", () => {
    for (const c of cases.backups.filter(c => !c.valid)) {
        fresh();
        storage.set("reci.studyDays", JSON.stringify(c.file));
        assert.equal(S.studied("sr"), null, c.name);
        assert.equal(R.progressDays().row, 0, c.name);
        assert.equal(B.scopedBackup("sr-ru").studyDays, undefined, c.name);
        R.answer(words[0], 1);
        assert.deepEqual(saved(), journal([FIRST]), c.name);
    }
});

test("a day the browser refused is shown, goes to the file and is written with the progress", t => {
    fresh();
    const { setItem } = localStorage;
    t.after(() => { localStorage.setItem = setItem; });
    localStorage.setItem = () => { throw Error("quota"); };
    R.answer(words[0], 1);
    assert.deepEqual(saved(), {});
    assert.equal(S.unsaved(), true);
    assert.equal(R.progressDays().row, 1);
    assert.deepEqual(S.unsavedBackup().studyDays, { sr: [FIRST] });
    localStorage.setItem = setItem;
    S.saveProgress();
    S.setPref("cardCount", 1);
    assert.deepEqual(saved(), journal([FIRST]));
    assert.equal(S.unsaved(), false);
});

test("each language has a journal of its own, and a reset clears that one alone", async () => {
    fresh();
    R.answer(words[0], 1);
    await R.switchDeck("ru-sr");
    assert.deepEqual(S.studied("ru"), null);
    go(1);
    R.answer(R.words.find(w => !R.isArticle(w)), 1);
    // The answer in the other language tells of study before: some days may be missing.
    assert.deepEqual(saved("ru-sr.reci.studyDays"), { studyDays: { ru: [FIRST + 1] }, studyDaysFrom: { ru: FIRST + 1 } });
    R.resetAll();
    assert.deepEqual(S.studied("ru"), null);
    await R.switchDeck("sr-ru");
    assert.deepEqual(S.studied("sr"), { days: [FIRST], from: 0 });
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
    assert.deepEqual(S.studied("sr"), { days: [FIRST, FIRST + 1], from: 0 });
    const { studyDays, studyDaysFrom, ...old } = file;
    B.validateScope(old);
    restore([["sr-ru", old]]);
    assert.deepEqual(S.studied("sr"), null);
});

for (const c of cases.backups) test(`a backup, ${c.name}: ${c.valid ? "taken" : "refused"}`, () => {
    const read = () => B.validateScope({ app: "reci", format: 1, prefs: {}, progress: {}, ...c.file });
    if (c.valid) read(); else assert.throws(read, /invalidBackup/);
});

test("a page that a restore has overtaken leaves the restored journal alone", () => {
    restore([["sr-ru", { ...journal([FIRST]), prefs: {}, progress: {} }]]);
    S.clearProgress();
    assert.deepEqual(saved(), journal([FIRST]));
});
