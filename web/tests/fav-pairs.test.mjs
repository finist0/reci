// tests/fav-pairs.json: what «Учить только их» in the favourites replaced, over language pairs and
// imported decks; FavPairsTest.kt and FavPairsTests.swift run it too.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { mergePreview } from "../v221/import-library.js";

const read = name => readFileSync(new URL(name, import.meta.url), "utf8");
const fixture = JSON.parse(read("../../tests/fav-pairs.json"));

const storage = new Map([["reci.prefs", JSON.stringify({ deck: "sr-ru" })]]);
globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, v), removeItem: k => storage.delete(k) };
globalThis.document = { addEventListener() {} };
globalThis.fetch = async url => ({ ok: true, json: async () => JSON.parse(read("../" + url)), text: async () => read("../" + url) });

// A library in memory; its study writes fail while failing is set.
function memoryLibrary() {
    const state = { families: [], progress: new Map(), selections: new Map(), revision: 1 };
    const db = {
        state, failing: false,
        snapshot: async choose => { choose?.(state.families); return structuredClone(state); },
        revision: async () => state.revision,
        select: async (l, t, ids) => {
            if (db.failing) throw Error("storage");
            state.selections.set(JSON.stringify([l, t]), ids);
        },
        selectPublication: async p => { await db.select(p.learned, p.translation, p.sections); },
        initializeSelection: async (l, t, ids) => { await db.select(l, t, ids); return ids; },
    };
    return db;
}

const R = await import("../v221/repo.js");
const S = await import("../v221/store.js");
await R.load();

test("the way back follows the pair and leaves out a deleted deck", async () => {
    const db = memoryLibrary();
    let library, section;
    const publish = async families => {
        db.state.families = families;
        db.state.revision++;
        if (library) await R.refreshLibrary(); else await R.load(library = db);
    };
    const travel = () => {
        const family = mergePreview({ id: "family" + db.state.revision, name: "Travel", learned: "sr", translation: "ru", cards: [], sections: [] },
            { cards: [{ guid: "g", notetypeId: "1", noteId: "1", word: "воз", meaning: "поезд", sections: [{ id: "1", name: "Travel" }] }] });
        section = family.sections[0].id;
        return family;
    };
    const steps = {
        choose: s => R.setCategories(s.ids.map(id => (id === "S" ? section : id)), 0),
        favOnly: () => R.learnFavOnly(),
        favOff: () => R.learnFavSaved(),
        pair: s => R.switchDeck(s.deck),
        restart: () => R.load(library),
        import: () => publish([travel()]),
        importLearn: async () => {
            const family = travel();
            await publish([family]);
            await R.importChanged({ id: family.id, learned: "sr", translation: "ru", sections: [section] });
        },
        delete: () => publish([]),
    };
    const names = ids => ids.map(id => (id === section ? "S" : id)).sort();
    for (const [i, s] of fixture.steps.entries()) {
        await steps[s.do](s);
        const at = `step ${i + 1} ${JSON.stringify(s)}`;
        if (s.learned) assert.deepEqual(names(R.categories()), s.learned, at);
        if (s.saved) assert.deepEqual(names(R.favSaved()), s.saved, at);
    }

    // A write the library refuses changes nothing, in either direction.
    await R.setCategories(["L4"], 0);
    db.failing = true;
    assert.equal(await R.learnFavOnly(), false);
    assert.deepEqual([R.categories(), R.favSaved()], [["L4"], []]);
    db.failing = false;
    await R.learnFavOnly();
    db.failing = true;
    assert.equal(await R.learnFavSaved(), false);
    assert.deepEqual([R.categories(), R.favSaved()], [["M:fav"], ["L4"]]);
    db.failing = false;

    // It stays out of a backup, and a restored one drops it.
    const saved = JSON.parse(storage.get("reci.prefs"));
    assert.deepEqual(saved["favBefore.ru"], ["L4"]);
    const file = S.scopedBackup("sr-ru");
    const kept = o => Object.keys(o).filter(k => k.includes("favBefore"));
    assert.deepEqual(kept(file.prefs), []);
    const restored = JSON.parse(S.scopeWrites([["sr-ru", file]]).at(-1)[1]);
    assert.deepEqual(kept(restored), []);
});
