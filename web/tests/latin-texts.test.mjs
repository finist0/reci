// Serbian texts of the interface in Latin script by tests/latin-texts.json, as LatinTextsTest.kt
// and ReciCore's TextTests.
// Usage: node --test web/tests/latin-texts.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");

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

const R = await import("../v223/repo.js");
const Decks = await import("../v223/decks.js");
const { textToLatin } = await import("../v223/data.js");
const { prefs } = await import("../v223/store.js");
const S = await import("../v223/share.js");
await R.load();
prefs.latinFirst = true;
Decks.i18n.override = "sr";

const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/latin-texts.json"), "utf-8"));

test("a Russian word of a Serbian text stays as written", () => {
    for (const c of fixture.texts) {
        assert.equal(textToLatin(c.in), c.out);
        assert.equal(Decks.tOf({ sr: c.in }), c.out);
    }
    for (const c of fixture.keys) assert.equal(Decks.t(c.ru), c.latin);
    assert.match(S.shareText(), /^НЕРодная речь — srpske reči/);
});

// A letter only Russian has is never left inside a word in Latin.
test("no text of the app has a word in two scripts", () => {
    const ui = JSON.parse(readFileSync(resolve(WEB, "../app/app/src/main/assets/ui.json"), "utf-8"));
    for (const [ru, texts] of Object.entries(ui)) {
        if (texts.sr) assert.doesNotMatch(Decks.t(ru), /[a-z][ёйщъыьэюя]|[ёйщъыьэюя][a-z]/i);
    }
});
