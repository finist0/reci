// The cards imported for the pair of a deck not learned are searched with it, those of another
// pair never: tests/other-imports.json, shared with OtherDecksTest and ImportLibraryTests.
// Usage: node --test web/tests/other-imports.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { mergePreview } from "../v225/import-library.js";
import * as SC from "../v225/search.js";

const f = JSON.parse(readFileSync(new URL("../../tests/other-imports.json", import.meta.url)));

test("a deck held has the cards imported for its pair, and none of another", async () => {
    const storage = new Map([["reci.prefs", JSON.stringify({ deck: f.learned, categories: ["L1"] })]]);
    globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, v) };
    globalThis.document = { addEventListener() {} };
    globalThis.fetch = async url => {
        const data = readFileSync(new URL("../" + url, import.meta.url), "utf8");
        return { ok: true, json: async () => JSON.parse(data), text: async () => data };
    };
    const families = f.families.map((x, i) => mergePreview({ id: "f" + i, name: "D" + i, learned: x.learned, translation: x.translation, cards: [], sections: [] },
        { cards: x.cards.map(([word, meaning]) => ({ guid: word, word, meaning, sections: [{ id: "s", name: "D" + i }] })) }));
    // As the library reads it: the cards of the language chosen only.
    const snapshot = async choose => {
        const learned = choose(families);
        return structuredClone({ families: families.map(x => (x.learned === learned ? x : { ...x, cards: [], sections: [] })),
            progress: new Map(), selections: new Map(), revision: 1 });
    };
    const R = await import("../v225/repo.js");
    await R.load({ channel: {}, snapshot, revision: async () => 1, initializeSelection: async (l, t, ids) => ids, select: async () => {} });
    for (const id of new Set(f.cases.map(c => c.deck))) {
        await new Promise(resolve => R.holdDeck(id, "search", resolve));
        const o = R.heldDeck(id), ix = SC.index(o.deck, o.words, [], o.forms, o.stemmer);
        for (const c of f.cases.filter(x => x.deck === id)) {
            const hits = SC.run([ix], { learn: o.deck.target, dir: "", off: [], inText: c.inText }, c.query).flatMap(s => s.hits);
            const found = hits.map(h => o.byKey.get(h.slice(id.length + 1))).filter(w => w?.family).map(w => w.cyr);
            assert.deepEqual(found, c.words, `${id}: ${c.query}`);
        }
        R.releaseDeck(id, "search");
    }
});
