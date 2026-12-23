// The lookups repo.js makes in slices: that of the deck learned (lemmaLookup), without its word
// index, and that of a deck held (heldLemmas). Usage: node --test web/tests/lemma-slices.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const storage = new Map([["reci.prefs", JSON.stringify({ deck: "sr-ru" })]]);
globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, v), removeItem: k => storage.delete(k) };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
// No word index comes, so each lookup is made of the cards.
globalThis.fetch = async url => {
    if (/index-\w+\.txt$/.test(url)) return { ok: false };
    const data = readFileSync(new URL("../" + url, import.meta.url), "utf8");
    return { ok: true, json: async () => JSON.parse(data), text: async () => data };
};

const R = await import("../v217/repo.js");
const L = await import("../v217/lemmas.js");
const forms = JSON.parse(readFileSync(new URL("../../app/app/src/main/assets/forms.json", import.meta.url), "utf8")).nouns;
await R.load();

// Waits for ok() a turn of the event loop at a time, for two minutes at most. The slices run on a
// message channel that repo.js unrefs, which keeps no Node process alive: the turns of this wait do.
async function until(ok, what) {
    const end = Date.now() + 120_000;
    while (!ok() && Date.now() < end) await new Promise(r => setImmediate(r));
    assert.ok(ok(), what);
}

test("the lookup of the deck learned made in slices is the one made in one go", async () => {
    let called = false;
    while (!R.lemmaLookup(() => { called = true; })) await until(() => called, "the lookup never came");
    const got = R.lemmaLookup(), whole = L.prepare(R.words, "sr", forms);
    const asked = ["кућама", "смо", "пса", "лепе"];
    assert.deepEqual(got.resolve(asked), L.resolve(whole, asked));
});

test("the lookup of a deck held made in slices is the one made in one go", async () => {
    await new Promise(r => R.holdDeck("ru-sr", "test", r));
    try {
        const o = R.heldDeck("ru-sr");
        let got = null;
        R.heldLemmas(o, lem => { got = lem; });
        await until(() => got, "the lookup never came");
        const asked = ["грязи", "столом", "домами"];
        assert.deepEqual(got.resolve(asked), L.resolve(L.prepare(o.words, "ru", null), asked));
        assert.equal(o.lemThens, null);
    } finally {
        R.releaseDeck("ru-sr", "test");
    }
});

test("a deck let go stops the lookup of its cards, which nothing gets then", async () => {
    await new Promise(r => R.holdDeck("ru-sr", "test", r));
    const o = R.heldDeck("ru-sr");
    let got = null;
    R.heldLemmas(o, lem => { got = lem; });
    R.releaseDeck("ru-sr", "test");
    await until(() => o.lemThens === null, "the slices went on");
    assert.equal(got, null);
    assert.equal(o.lem, null);
});
