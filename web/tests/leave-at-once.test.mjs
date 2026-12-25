// A card left in the moment it is answered: the answer of an own deck's word is saved after the step.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { mergePreview } from "../v225/import-library.js";

const read = name => readFileSync(new URL("../" + name, import.meta.url), "utf8");
const storage = new Map([["reci.prefs", JSON.stringify({ deck: "sr-ru" })]]);
globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, v), removeItem: k => storage.delete(k) };
globalThis.document = { addEventListener() {} };
globalThis.fetch = async url => ({ ok: true, json: async () => JSON.parse(read(url)), text: async () => read(url) });
const R = await import("../v225/repo.js");
const S = await import("../v225/store.js");

// An own deck of these words, learned alone, with its first card on the screen.
async function start(words) {
    const family = mergePreview({ id: "f", name: "F", learned: "sr", translation: "ru", cards: [], sections: [] },
        { cards: words.map((word, i) => ({ guid: "g" + i, notetypeId: "1", noteId: String(i), word, meaning: "x", sections: [{ id: "1", name: "F" }] })) });
    const state = { families: [family], progress: new Map(), selections: new Map(), revision: 1, writes: 0 };
    await R.load({
        snapshot: async choose => { choose?.(state.families); return structuredClone(state); },
        revision: async () => state.revision,
        select: async (l, t, ids) => { state.selections.set(JSON.stringify([l, t]), ids); },
        initializeSelection: async (l, t, ids) => ids,
        put: async (f, id, p) => { state.writes++; await new Promise(setImmediate); state.progress.set(id, p); },
    });
    await R.setCategories(family.sections.map(s => s.id), 0);
    R.step(1);
    // The words taken up with the first card are saved long before it is answered.
    while (state.progress.size < words.length) await new Promise(setImmediate);
    await R.markShown(R.current());
    state.writes = 0;
    return state;
}

test("the answer is saved once, the next word has none of its own", async () => {
    const state = await start(["воз", "кофер"]), w = R.current(), shown = S.prefs.cardCount;
    const saved = R.answer(w, S.DONT_KNOW);
    R.step(1);
    const next = R.current();
    assert.notEqual(next.key, w.key);
    assert.equal(await saved, true);
    assert.equal(state.writes, 1);
    assert.equal(state.progress.get(w.key).state, S.DONT_KNOW);
    assert.equal(state.progress.get(w.key).showAt, shown + 5, "counted from its own card, not from the next one");
    assert.deepEqual([R.answerOf(w), R.answerOf(next)], [S.DONT_KNOW, null]);
    R.step(-1);
    assert.deepEqual([R.current().key, R.answerOf(w)], [w.key, S.DONT_KNOW]);
});

test("the only word comes again as a card of its own and is answered anew", async () => {
    const state = await start(["воз"]), w = R.current();
    const saved = R.answer(w, S.KNOWN);
    R.step(1);
    assert.equal(R.current().key, w.key);
    assert.equal(await saved, true);
    assert.equal(R.answerOf(w), null);
    const first = state.progress.get(w.key);
    assert.equal(await R.answer(w, S.KNOWN), true);
    assert.deepEqual(R.shownProgress(w), first, "the second answer goes on from the first");
    assert.equal(R.answerOf(w), S.KNOWN);
});

test("the answer of a card that comes straight back is not kept for a reload", async () => {
    await start(["воз"]);
    const w = R.current();
    assert.equal(await R.answer(w, S.KNOWN), true);
    assert.equal(S.prefs.pendingAnswer.key, w.key);
    R.step(1);
    assert.equal(R.current().key, w.key);
    assert.equal(S.prefs.pendingAnswer, null);
});
