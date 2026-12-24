// The mark of a noun whose translation has another gender, from tests/gender-hint.json, the
// cases the Android and iOS tests check too.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/gender-hint.json"), "utf-8"));

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
Object.defineProperty(globalThis, "navigator", { configurable: true, value: { language: "ru-RU", languages: ["ru-RU"] } });
globalThis.fetch = async url => {
    const text = readFileSync(resolve(WEB, url), "utf-8");
    return { ok: true, json: async () => JSON.parse(text), text: async () => text };
};

const R = await import("../v221/repo.js");
const S = await import("../v221/store.js");
const Decks = await import("../v221/decks.js");
const D = await import("../v221/data.js");
await R.load();

test("the mark names the gender of the translation in the language and the script of the reader", () => {
    for (const c of fixture.cases) {
        const deck = Decks.all.find(d => d.id === c.deck);
        Decks.i18n.override = c.ui;
        S.setPref("latinFirst", c.latin);
        try {
            assert.equal(Decks.viewAs(deck, () => D.genderHint(c.word)), c.hint, JSON.stringify(c));
        } finally {
            Decks.i18n.override = null;
            S.setPref("latinFirst", false);
        }
    }
});

test("the decks carry the gender of the translation where it differs", () => {
    for (const [id, cards] of Object.entries(fixture.cards)) {
        const deck = Decks.all.find(d => d.id === id);
        const words = new Map(JSON.parse(readFileSync(resolve(WEB, "../app/app/src/main/assets", deck.words), "utf-8")).map(w => [w.key, w]));
        for (const [key, mark] of Object.entries(cards))
            assert.deepEqual([words.get(key).ruGram ?? "", words.get(key).ruNoun ?? ""], mark, `${id} ${key}`);
    }
});
