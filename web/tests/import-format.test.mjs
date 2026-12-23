import test from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {mapNotes} from "../v218/anki/anki-text.js";

const fixture = JSON.parse(readFileSync(new URL("../../tests/anki/markup.json", import.meta.url), "utf8"));
const roles = ["word", "meaning", "example", "exampleTranslation", "note"];
const mapping = {t: Object.fromEntries(roles.map((role, i) => [role, fixture.mapping[i]]).filter(([, i]) => i !== null))};
const source = {types: {t: {id: "t", name: "t", fields: fixture.fields}}, html: true, summary: {size: fixture.notes.length},
    scan: each => fixture.notes.forEach(n => each({guid: n.guid, noteId: n.id, notetypeId: "t", fields: n.fields, sections: [{id: "s", name: "Deck"}]}))};

const convert = () => mapNotes(source, mapping).cards;

test("search, lists and the lock screen get the plain text of an imported card, the card its marks", async () => {
    const {mergePreview} = await import("../v218/import-library.js");
    const cards = convert().map(c => ({...c, notetypeId: "t", sections: [{id: "s", name: "Deck"}]}));
    const family = mergePreview({id: "fmt", name: "Formatting", learned: "sr", translation: "en", sections: [], cards: []}, {cards});
    const state = {families: [family], revision: 1, progress: new Map(), selections: new Map()};
    const storage = new Map([["reci.prefs", JSON.stringify({deck: "sr-en", categories: ["L2"]})]]);
    globalThis.localStorage = {getItem: key => storage.get(key), setItem: (key, v) => storage.set(key, v)};
    globalThis.fetch = async url => {
        const text = readFileSync(new URL("../" + url, import.meta.url), "utf8");
        return {json: async () => JSON.parse(text), text: async () => text};
    };
    const db = {
        channel: {}, revision: async () => state.revision,
        snapshot: async choose => { choose(state.families); return structuredClone(state); },
        initializeSelection: async (a, b, ids) => { state.selections.set(JSON.stringify([a, b]), ids); return ids; },
        put: async () => {}, selectPublication: async p => { state.selections.set(JSON.stringify([p.learned, p.translation]), p.sections); }
    };
    const R = await import("../v218/repo.js");
    await R.load(db);
    await R.importChanged({...family, sections: family.sections.map(s => s.id)});
    for (const [word, want] of Object.entries(fixture.cards)) {
        const w = R.words.find(x => x.family === "fmt" && x.cyr === word);
        assert.deepEqual(w.meanings, want.meanings, word);
        assert.equal(w.note, want.plainNote, word);
        assert.equal(w.richNote, want.note, word);
        assert.deepEqual(w.senses.map(s => s.text), want.senses, word);
    }
    // The words that open cards are looked up after the card is drawn, not while it is.
    let index;
    await new Promise(done => { index = R.importedLookup(done); });
    assert.equal(index, null);
    const key = word => R.words.find(x => x.family === "fmt" && x.cyr === word).key;
    assert.equal(R.importedLookup().open("fmt", "stan", key("kuća")), key("stan"));
});
