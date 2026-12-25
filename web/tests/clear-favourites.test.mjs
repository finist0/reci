// «Очистить» under the favourites against tests/pair-stars.json, with own decks in the list, with a
// library that refuses the write and with the favourites alone being learned.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { mergePreview } from "../v225/import-library.js";

const read = name => readFileSync(new URL("../" + name, import.meta.url), "utf8");
const { clear } = JSON.parse(read("../tests/pair-stars.json"));

const storage = new Map([["reci.prefs", JSON.stringify({ deck: "sr-ru" })]]);
const heard = [];
globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, v), removeItem: k => storage.delete(k) };
globalThis.document = { addEventListener() {} };
globalThis.addEventListener = (type, f) => type === "storage" && heard.push(f);
globalThis.fetch = async url => ({ ok: true, json: async () => JSON.parse(read(url)), text: async () => read(url) });

const family = mergePreview({ id: "f", name: "Travel", learned: "sr", translation: "ru", cards: [], sections: [] },
    { cards: ["воз", "кофер"].map((word, i) => ({ guid: "g" + i, notetypeId: "1", noteId: String(i), word, meaning: "x", sections: [{ id: "1", name: "Travel" }] })) });
const state = { families: [family], progress: new Map(), selections: new Map(), revision: 1 };
let refuse = false, writes = [];
const db = {
    snapshot: async choose => { choose?.(state.families); return structuredClone(state); },
    revision: async () => state.revision,
    select: async (l, t, ids) => { state.selections.set(JSON.stringify([l, t]), ids); },
    initializeSelection: async (l, t, ids) => { await db.select(l, t, ids); return ids; },
    clearStars: async ids => {
        if (refuse) throw Error("storage");
        writes.push(ids);
        for (const id of ids) state.progress.set(id, { ...state.progress.get(id), fav: false });
    },
};
const R = await import("../v225/repo.js");
const S = await import("../v225/store.js");
const [a, b] = family.cards.map(c => c.id);
const key = k => ({ "I:a": a, "I:b": b })[k] ?? k;
const own = cards => new Map(Object.entries(cards).map(([k, p]) => [key(k), p]));
const favourites = () => R.words.filter(R.starred).map(w => w.key);

async function start({ records = {}, cards = {}, native = "ru" }) {
    state.progress = own(cards);
    refuse = false;
    writes = [];
    await R.load(db);
    await R.switchDeck("sr-" + native);
    S.clearProgress();
    S.putRecords(Object.entries(records).map(([k, p]) => [k, { ...S.emptyProgress, ...p }]));
}

for (const c of clear) test("clear: " + c.name, async () => {
    await start(c);
    assert.equal(await R.clearFavs(c.listed.map(key)), true);
    for (const [k, p] of Object.entries(c.expect.records)) assert.deepEqual(S.getProgress(k), { ...S.emptyProgress, ...p }, k);
    for (const [k, p] of own(c.expect.cards ?? {})) {
        assert.deepEqual(state.progress.get(k), p);
        assert.deepEqual(R.progress(R.word(k)), { ...S.emptyProgress, ...p }, "on the screen as in the library");
    }
    assert.ok(writes.length <= 1, "the cards of the own decks go in one write");
    // Saved, and so found after a reload.
    S.saveProgress();
    for (const [k, p] of Object.entries(c.expect.records)) assert.deepEqual(JSON.parse(storage.get("reci.progress"))[k].favs, p.favs);
});

test("a library that refuses the write leaves every star", async () => {
    await start(clear[2]);
    refuse = true;
    const before = favourites();
    assert.equal(before.length, 2);
    assert.equal(await R.clearFavs(before), false);
    assert.deepEqual(favourites(), before);
    assert.equal(S.libraryWriteFailed, true);
});

test("with the favourites alone being learned the way back to the sections before them stays", async () => {
    await start(clear[2]);
    await R.setCategories(["L2"], 0);
    await R.learnFavOnly();
    R.step(1);
    const shown = R.current();
    assert.ok(favourites().includes(shown.key));
    await R.clearFavs(favourites());
    // The card on the screen stays until the next one, and then there is none.
    assert.equal(R.current(), shown);
    R.step(1);
    assert.equal(R.current(), null);
    assert.deepEqual(R.favSaved(), ["L2"]);
    await R.learnFavSaved();
    assert.deepEqual(R.categories(), ["L2"]);
    R.step(1);
    assert.equal(R.current().level, 2);
});

test("a tab opened before takes the cleared stars from the storage and does not write them back", async () => {
    await start(clear[3]);
    S.saveProgress();
    const theirs = JSON.parse(storage.get("reci.progress"));
    theirs["кућа"].favs.ru = false;
    storage.set("reci.progress", JSON.stringify(theirs));
    const tell = async k => { for (const f of heard) f({ key: k }); await new Promise(setImmediate); };
    // An answer not written yet is not lost to the other tab.
    R.setLearned(R.word("вода"), true);
    await tell("reci.progress");
    assert.equal(R.progress(R.word("вода")).state, S.KNOWN);
    S.saveProgress();
    storage.set("reci.progress", JSON.stringify(theirs));
    await tell("reci.progress.other");
    assert.ok(favourites().includes("кућа"));
    await tell("reci.progress");
    assert.deepEqual(favourites(), ["вода"]);
    R.toggleFav(R.word("вода"));
    S.saveProgress();
    assert.deepEqual(JSON.parse(storage.get("reci.progress"))["кућа"].favs, { ru: false });
});
