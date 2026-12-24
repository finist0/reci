// The word index of a deck, over tests/word-index.json, which WordIndexTest.kt and the ReciCore
// tests run too, and the indexes the app carries. Usage: node --test web/tests/word-index.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { execFileSync } from "node:child_process";

// The labels in data.js are translated, which reaches the settings in the browser storage.
globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const read = path => JSON.parse(readFileSync(resolve(ROOT, path), "utf-8"));
const X = await import("../v221/word-index.js");
const L = await import("../v221/lemmas.js");
const { parse } = await import("../v221/repo.js");

const fixture = read("tests/word-index.json");
const forms = read("app/app/src/main/assets/forms.json");
const decks = read("app/app/src/main/assets/decks.json");

// The table of a case as table(w) takes it.
const tableOf = c => c.table && X.readTable(Object.entries(c.table).map(([k, v]) => `${k}\t${v.join(" ")}`).join("\n"), c.deck.target);

test("the cards of each case make its index", () => {
    for (const c of fixture.cases) {
        const cards = c.cards.map(w => parse(w, c.deck));
        const ix = X.build(c.deck, cards, c.deck.target === "sr" ? forms : null, tableOf(c));
        assert.equal(X.write(ix), c.index, c.deck.id);
    }
});

test("an index read from its file gives the cards of each word", () => {
    for (const c of fixture.cases) {
        const ix = X.read(c.index, c.deck);
        assert.equal(X.write(ix), c.index, "written back as read");
        const by = X.lookup(ix);
        for (const [words, self, want] of c.lookups) {
            assert.deepEqual(Object.fromEntries(X.resolve(ix, by, words, self)), want, `${c.deck.id}: ${words} on ${self}`);
        }
    }
});

test("a file of another version, language or deck is not read", () => {
    const c = fixture.cases[0];
    assert.equal(X.read(c.index.replace(/^reci-index \d+/, "reci-index 0"), c.deck), null);
    assert.equal(X.read(c.index, { ...c.deck, id: "xx-yy" }), null);
    assert.equal(X.read(c.index, fixture.cases[1].deck), null);
});

// The decks that teach the same language share a file: the first deck whole, how the second
// differs from it (a card left out, another for a key, cards of its own at the start and after a
// card), and each deck reads its own index from it.
test("the decks of a language share a file", () => {
    const { decks: ds, cards, file } = fixture.shared;
    const ixs = ds.map((d, i) => X.build(d, cards[i].map(w => parse(w, d)), forms, null));
    assert.equal(X.writeAll(ixs), file);
    ds.forEach((d, i) => assert.deepEqual(X.read(file, d), ixs[i], d.id));
    assert.equal(X.read(file, { ...ds[0], id: "sr-xx" }), null);
});

// Without the forms made for the cards, the index finds the cards the lookup on the device finds
// (Lemmas.resolve), in the same order: it only moves that lookup to the build.
test("without the forms made, the index finds what Lemmas finds", () => {
    for (const c of fixture.cases) {
        const cards = c.cards.map(w => parse(w, c.deck));
        const data = c.deck.target === "sr" ? forms.nouns : null;
        const ix = X.build(c.deck, cards, data && { nouns: data }, null);
        const by = X.lookup(ix);
        const lem = L.prepare(cards, c.deck.target, data);
        for (const [words, self] of c.lookups) {
            assert.deepEqual(X.resolve(ix, by, words, self), L.resolve(lem, words, self), `${c.deck.id}: ${words}`);
        }
    }
});

// The app carries an index per language learned, made by data/scripts/build_index.mjs: a change
// of the cards without it would leave the taps on the old forms.
test("the index of each deck the app carries is what the build makes", () => {
    execFileSync(process.execPath, [resolve(ROOT, "data/scripts/build_index.mjs"), "--check"], { stdio: "inherit" });
    for (const d of decks) assert.ok(X.read(readFileSync(resolve(ROOT, `app/app/src/main/assets/index-${d.target}.txt`), "utf-8"), d), d.id);
});

// A word derived from a noun of a deck opens the card of the noun when it has none of its own:
// "дьявольский" on a card opens "дьявол". tests/word-index.json "carried".
test("a derived word opens the card of its noun in the index the app carries", () => {
    for (const l of fixture.carried.lookups) {
        const d = decks.find(x => x.id === l.deck);
        const ix = X.read(readFileSync(resolve(ROOT, `app/app/src/main/assets/index-${d.target}.txt`), "utf-8"), d);
        assert.deepEqual(Object.fromEntries(X.resolve(ix, X.lookup(ix), l.words)), l.want, l.deck);
    }
});
