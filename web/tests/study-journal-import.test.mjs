// The journal of study days and imported cards, whose answers are saved some time after the tap.

import { test, beforeEach } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { mergePreview } from "../v225/import-library.js";

const storage = new Map([["reci.prefs", JSON.stringify({ deck: "sr-ru", uiLang: "ru" })]]);
globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, String(v)), removeItem: k => storage.delete(k) };
globalThis.fetch = async url => {
    const text = readFileSync(new URL("../" + url, import.meta.url), "utf-8");
    return { ok: true, json: async () => JSON.parse(text), text: async () => text };
};
const fixture = JSON.parse(readFileSync(new URL("../../tests/import-library.json", import.meta.url), "utf-8"));
const family = { ...mergePreview({ ...fixture, id: fixture.family, sections: [], cards: [] }, fixture), learned: "sr", translation: "ru" };
const state = { families: [family], revision: 1, progress: new Map(), selections: new Map() };
let failing = false, gate = null;
const library = {
    channel: {}, revision: async () => state.revision,
    snapshot: async choose => { choose(state.families); return structuredClone(state); },
    initializeSelection: async (a, b, ids) => { state.selections.set(JSON.stringify([a, b]), ids); return ids; },
    put: async (id, key, p) => { await gate; if (failing) throw Error("storage"); state.progress.set(key, p); },
    clearProgress: async () => { await gate; state.progress.clear(); },
};
const R = await import("../v225/repo.js");
const S = await import("../v225/store.js");
await R.load(library);

const FIRST = 20811;
const go = days => { R.clock.now = () => new Date(2026, 11, 24 + days, 12).getTime(); };
const own = () => R.words.find(w => w.family);
const shipped = () => R.words.find(w => !w.family && !R.isArticle(w));
// Holds the writes of the library until the call of what it returns.
const hold = () => { let open; gate = new Promise(resolve => { open = resolve; }); return () => { gate = null; open(); }; };

beforeEach(async () => {
    failing = false;
    await R.switchDeck("sr-ru");
    await R.resetAll();
    await S.prefsWritten();
    storage.delete("ru-sr.reci.studyDays");
    go(0);
});

test("the day of an own card is that of the tap, kept once the card is saved", async () => {
    const open = hold(), answered = R.answer(own(), 3);
    go(1);
    assert.equal(S.studied("sr"), null);
    open();
    await answered;
    assert.deepEqual(S.studied("sr"), { days: [FIRST], from: 0 });
});

test("an answer that could not be saved keeps no day", async () => {
    failing = true;
    assert.equal(await R.answer(own(), 3), false);
    assert.equal(S.studied("sr"), null);
});

test("an answer during a reset does not bring the old days back", async () => {
    await R.answer(shipped(), 1);
    go(3);
    const open = hold(), reset = R.resetAll(), answered = R.answer(own(), 3);
    open();
    await Promise.all([reset, answered]);
    assert.deepEqual(S.studied("sr"), { days: [FIRST + 3], from: 0 });
});

test("a reset right after the tap stands", async () => {
    const open = hold(), answered = R.answer(own(), 3), reset = R.resetAll();
    open();
    await Promise.all([answered, reset]);
    assert.equal(S.studied("sr"), null);
});

test("a journal begun while the card is being saved is added to", async () => {
    const open = hold(), answered = R.answer(own(), 3);
    await new Promise(setImmediate);
    go(-2);
    R.answer(shipped(), 1);
    go(0);
    open();
    await answered;
    assert.deepEqual(S.studied("sr"), { days: [FIRST - 2, FIRST], from: 0 });
});

test("a language changed while the card is being saved keeps its own days", async () => {
    storage.set("ru-sr.reci.studyDays", JSON.stringify({ studyDays: { ru: [FIRST - 1] }, studyDaysFrom: { ru: 0 } }));
    const card = own(), snapshot = library.snapshot;
    let open, answered;
    // The tap comes while the cards of the other language are being read.
    library.snapshot = async choose => {
        const next = await snapshot(choose);
        open = hold();
        answered = R.answer(card, 3);
        await new Promise(setImmediate);
        return next;
    };
    await R.switchDeck("ru-sr");
    library.snapshot = snapshot;
    open();
    await answered;
    assert.deepEqual(S.studied("ru"), { days: [FIRST - 1], from: 0 });
    assert.deepEqual(S.studied("sr", "sr-ru"), { days: [FIRST], from: 0 });
});

test("progress of an own deck tells of study before, one first look today does not", async () => {
    const card = own().key;
    const load = async p => { state.progress.set(card, p); state.revision++; await R.importChanged(); };
    const before = R.clock.now() - 86_400_000;
    await load({ ...S.emptyProgress, phase: 1, seen: 1, last: R.clock.now() });
    R.answer(shipped(), 1);
    assert.deepEqual(S.studied("sr"), { days: [FIRST], from: 0 });
    await R.resetAll();
    await load({ ...S.emptyProgress, phase: 1, seen: 2, last: R.clock.now() });
    R.answer(shipped(), 1);
    assert.deepEqual(S.studied("sr"), { days: [FIRST], from: FIRST });
    await R.resetAll();
    // An own deck of another language.
    state.families = [{ ...family, learned: "ru", translation: "sr" }];
    await load({ ...S.emptyProgress, seen: 1, last: before });
    R.answer(shipped(), 1);
    assert.deepEqual(S.studied("sr"), { days: [FIRST], from: FIRST });
    state.families = [family];
    await load(S.emptyProgress);
});

test("own decks that cannot be read count as study before", async t => {
    globalThis.indexedDB = { databases: async () => { throw Error("blocked"); } };
    t.after(() => { delete globalThis.indexedDB; });
    state.progress.clear();
    await R.resetAll();
    await R.load();
    R.answer(shipped(), 1);
    assert.deepEqual(S.studied("sr"), { days: [FIRST], from: FIRST });
    S.clearProgress();
    // The same without any own decks.
    globalThis.indexedDB = { databases: async () => [] };
    await R.load();
    R.answer(shipped(), 1);
    assert.deepEqual(S.studied("sr"), { days: [FIRST], from: 0 });
});
