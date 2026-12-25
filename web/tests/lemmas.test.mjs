// The words a tap opens a card by, over tests/lemmas.json, which LemmasTest.kt runs too, and the
// decks the app carries. Usage: node --test web/tests/lemmas.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

// The labels in data.js are translated, which reaches the settings in the browser storage.
globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const read = path => JSON.parse(readFileSync(resolve(ROOT, path), "utf-8"));
const L = await import("../v223/lemmas.js");
const { parse } = await import("../v223/repo.js");
const { nounForms, CASES } = await import("../v223/forms.js");
const { fold } = await import("../v223/search.js");

const fixture = read("tests/lemmas.json");
const decks = read("app/app/src/main/assets/decks.json");
const forms = read("app/app/src/main/assets/forms.json").nouns;

const loaded = new Map();
function deck(id) {
    if (!loaded.has(id)) {
        const d = decks.find(x => x.id === id);
        const words = read("app/app/src/main/assets/" + d.words).map(x => parse(x, d));
        const data = d.target === "sr" ? forms : null;
        loaded.set(id, { d, words, data, lem: L.prepare(words, d.target, data) });
    }
    return loaded.get(id);
}

test("the forms field lists the forms of the word itself", () => {
    for (const [field, pos, want] of fixture.listed) assert.deepEqual(L.listed(field, pos), want, field);
});

test("a text gives its words of the language learned", () => {
    for (const c of fixture.pieces) {
        const d = decks.find(x => x.id === c.deck);
        const ps = L.pieces(c.text, c.own, d.target, d.native);
        assert.equal(ps.map(p => p.text).join(""), c.text.replace(/[[\]{}]/g, ""), "the pieces make up the text: " + c.text);
        assert.deepEqual(ps.filter(p => p.learned).map(p => p.text), c.learned, c.text);
        assert.deepEqual(ps.filter(p => p.word && p.head).map(p => p.text), c.head, c.text);
        assert.deepEqual(ps.filter(p => p.foreign).map(p => p.text), c.foreign, c.text);
    }
});

test("a word of the user's language opens a card of the other deck", () => {
    for (const c of fixture.otherDeck) {
        const all = c.decks.map(id => decks.find(x => x.id === id));
        assert.equal(L.otherDeck(decks.find(x => x.id === c.deck), all)?.id ?? null, c.other, `${c.deck} among ${c.decks}`);
    }
});

test("a word opens the cards of the fixture", () => {
    for (const c of fixture.lookup) {
        const { d, lem } = deck(c.deck);
        const found = L.resolve(lem, Object.keys(c.words), c.self);
        for (const [word, want] of Object.entries(c.words)) {
            assert.deepEqual(found.get(L.lookupKey(word, d.target)) ?? [], want, `${c.name}: ${word}`);
        }
    }
});

test("each word is looked up the same alone and among others", () => {
    const { lem } = deck("sr-ru");
    const all = L.resolve(lem, ["кућама", "пса", "смо", "око"]);
    for (const w of ["кућама", "пса", "смо", "око"]) {
        assert.deepEqual(L.resolve(lem, [w]).get(L.lookupKey(w, "sr")), all.get(L.lookupKey(w, "sr")), w);
    }
});

// The lookup looks into the cards near the words only, and keeps the forms far from their
// headword aside; this is what it stands for: every form of every card in one map.
function fullIndex(words, target, data) {
    const exact = new Map(), derived = new Map();
    const put = (m, k, w) => {
        if (!m.has(k)) m.set(k, new Set());
        m.get(k).add(w.key);
    };
    for (const w of words) {
        if (!(w.level > 0 || w.pos === "phrase")) continue;
        const h = fold(w.cyr, target);
        put(exact, h, w);
        if (w.pos === "phrase") continue;
        const fs = new Set();
        if (target === "sr" && w.pos === "noun") {
            const p = nounForms(w, data);
            if (p) for (const r of [p.sg, p.pl]) if (r) for (const c of CASES) for (const f of r[c]) fs.add(fold(f, target));
        }
        for (const f of L.listed(w.forms, w.pos)) fs.add(fold(f, target));
        for (const e of w.examples) for (const m of e.text.matchAll(/\[([^\]]*)\]/g)) if (/^[\p{L}\p{M}]+(?:-[\p{L}\p{M}]+)*$/u.test(m[1].trim())) fs.add(fold(m[1], target));
        const se = /^(\S+) \(?се\)?$/.exec(w.cyr);
        if (se) fs.add(fold(se[1], target));
        fs.delete(h);
        fs.delete("");
        for (const f of fs) put(derived, f, w);
    }
    return { exact, derived };
}

for (const id of ["sr-ru", "ru-sr"]) {
    test(`the lookup of every word of the examples finds what all forms in one map find (${id})`, () => {
        const { d, words, data, lem } = deck(id);
        const full = fullIndex(words, d.target, data);
        const rank = new Map(words.map(w => [w.key, w]));
        // Every 40th card, so that the test stays quick; the words of its examples and notes.
        for (let i = 0; i < words.length; i += 40) {
            const w = words[i];
            const texts = [...w.examples.map(e => [e.text, true]), ...[w.note, ...w.tips].filter(Boolean).map(s => [s, false])];
            const ws = new Set(texts.flatMap(([t, own]) => L.pieces(t, own, d.target, d.native).filter(p => p.learned).map(p => p.text)));
            const found = L.resolve(lem, ws, w.key);
            for (const s of ws) {
                const k = L.lookupKey(s, d.target);
                const keys = new Set([...(full.exact.get(k) ?? []), ...(full.derived.get(k) ?? [])]);
                const shown = full.exact.get(k)?.size ? full.exact.get(k) : keys;
                const want = keys.has(w.key) ? [] : [...shown].sort((a, b) => rank.get(a).rank - rank.get(b).rank || (a < b ? -1 : 1));
                assert.deepEqual(found.get(k) ?? [], want, `${w.key}: ${s}`);
            }
        }
    });
}

// The page makes the lookup in slices between its other tasks (repo.js lemmaLookup).
test("the lookup made in slices is the one made in one go, and a slice stops in time", () => {
    const { d, words, data, lem } = deck("sr-ru");
    const p = L.preparing(words, d.target, data);
    assert.equal(p.step(0), false, "a slice of no time goes no further than a few cards");
    let slices = 1;
    while (!p.step(2)) slices++;
    assert.ok(slices > 10, `${slices} slices`);
    const got = p.result();
    const heads = x => x.heads.map(e => `${e.h} ${e.w.key}`);
    const sets = m => [...m].map(([k, v]) => `${k}: ${[...v].map(w => w.key).join(" ")}`);
    assert.deepEqual(heads(got), heads(lem));
    assert.deepEqual(sets(got.far), sets(lem.far));
    assert.deepEqual([...got.short].map(([k, v]) => `${k}: ${v.map(e => e.w.key).join(" ")}`),
        [...lem.short].map(([k, v]) => `${k}: ${v.map(e => e.w.key).join(" ")}`));
    assert.deepEqual(L.resolve(got, ["кућама", "смо", "пса"]), L.resolve(lem, ["кућама", "смо", "пса"]));
});

test("a dictionary without the forms data still finds headwords", () => {
    const { words } = deck("sr-ru");
    const lem = L.prepare(words, "sr", null);
    assert.deepEqual(L.resolve(lem, ["кућа"]).get(L.lookupKey("кућа", "sr")), ["кућа"]);
    assert.deepEqual(L.resolve(lem, ["смо"]).get(L.lookupKey("смо", "sr")), ["бити"]);
});
