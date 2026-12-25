// The search opens as it was left: the letters, the direction, the types of cards and the text.

import { test } from "node:test";
import assert from "node:assert/strict";

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const S = await import("../v224/store.js");
const saved = () => JSON.parse(storage.get("reci.prefs"));

let redraws = 0;
S.onChange(() => redraws++);

test("a fresh install shows the letters and looks for words", () => {
    assert.equal(S.prefs.searchKeys, true);
    assert.equal(S.prefs.searchByMeaning, false);
});

test("hiding the letters is stored at once and redraws nothing", () => {
    const before = redraws;
    S.keepPref("searchKeys", false);
    assert.equal(S.prefs.searchKeys, false);
    assert.equal(saved().searchKeys, false);
    assert.equal(redraws, before, "a redraw would stop the slide");
    S.keepPref("searchKeys", true);
    assert.equal(saved().searchKeys, true);
});

test("the choice of translations is stored and redraws the screen", () => {
    const before = redraws;
    S.setPref("searchByMeaning", true);
    assert.equal(saved().searchByMeaning, true);
    assert.equal(redraws, before + 1);
    S.setPref("searchByMeaning", false);
});

test("they travel in a progress file and come back from it", () => {
    assert.equal(S.prefs.searchIme, true, "the keyboard comes with the search");
    S.setPrefs({ searchKeys: false, searchByMeaning: true, searchIme: false });
    const out = JSON.parse(JSON.stringify(S.exportData()));
    assert.equal(out.prefs.searchKeys, false);
    assert.equal(out.prefs.searchByMeaning, true);
    assert.equal(out.prefs.searchIme, false);
    S.setPrefs({ searchKeys: true, searchByMeaning: false, searchIme: true });
    S.importData(out);
    assert.equal(S.prefs.searchKeys, false);
    assert.equal(S.prefs.searchIme, false);
    assert.equal(S.prefs.searchByMeaning, true);
});

test("the direction, the types and the switch of the text are stored, redraw and travel in a progress file", () => {
    assert.equal(S.prefs.searchDir, null, "not chosen yet");
    assert.equal(S.prefs.searchOff, "");
    assert.equal(S.prefs.searchInText, false);
    const before = redraws;
    S.setPref("searchDir", "ru");
    S.setPref("searchOff", "compare,articles");
    S.setPref("searchInText", true);
    assert.equal(redraws, before + 3);
    assert.deepEqual([saved().searchDir, saved().searchOff, saved().searchInText], ["ru", "compare,articles", true]);
    const out = JSON.parse(JSON.stringify(S.exportData()));
    assert.deepEqual([out.prefs.searchDir, out.prefs.searchOff, out.prefs.searchInText], ["ru", "compare,articles", true]);
    S.setPrefs({ searchDir: "", searchOff: "", searchInText: false });
    S.importData(out);
    assert.deepEqual([S.prefs.searchDir, S.prefs.searchOff, S.prefs.searchInText], ["ru", "compare,articles", true]);
    S.setPrefs({ searchDir: null, searchOff: "", searchInText: false });
});

test("the pair searched is stored and travels in a progress file", () => {
    assert.equal(S.prefs.searchPair, null, "the deck learned is searched");
    S.setPref("searchPair", "ru-en");
    assert.equal(saved().searchPair, "ru-en");
    const out = JSON.parse(JSON.stringify(S.exportData()));
    S.setPrefs({ searchPair: null });
    S.importData(out);
    assert.equal(S.prefs.searchPair, "ru-en");
});

test("a file of a version before them opens the search as a fresh install", () => {
    S.setPrefs({ searchKeys: false, searchByMeaning: true });
    S.importData({ app: "reci", format: 1, prefs: { latinFirst: true }, progress: {} });
    assert.equal(S.prefs.latinFirst, true);
    assert.equal(S.prefs.searchKeys, true);
    assert.equal(S.prefs.searchIme, true);
    assert.equal(S.prefs.searchPair, null);
    assert.equal(S.prefs.searchByMeaning, false);
    assert.equal(S.prefs.searchDir, null);
    assert.equal(S.prefs.searchOff, "");
    assert.equal(S.prefs.searchInText, false);
});
