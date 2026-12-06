// The search core over the shared fixtures and the decks the app carries; node --test web/tests/search.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

// The labels in data.js are translated, which reaches the settings in the browser storage.
globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const json = path => JSON.parse(readFileSync(resolve(WEB, path), "utf-8"));
const S = await import("../js/search.js");
const { parse } = await import("../js/repo.js");

const text = json("../tests/search-text.json");
const fx = json("../tests/search-decks.json");

test("text folds to the strict and the loose key", () => {
    for (const [lang, input, strict, loose] of text.fold) {
        assert.equal(S.fold(input, lang), strict, `${lang} ${input}`);
        assert.equal(S.loose(strict), loose, `${lang} ${input}`);
    }
});

test("a query in plain Latin letters is looked up loosely", () => {
    for (const [query, plain] of text.plain) assert.equal(S.isPlain(query), plain, query);
});

test("a translation parts into headwords", () => {
    for (const [meaning, items] of text.items) assert.deepEqual(S.items(meaning), items, meaning);
});

test("a field matches whole, by its start or by the start of a word", () => {
    for (const [field, query, title, txt] of text.tiers) {
        assert.equal(S.titleTier(field, query), title, `${field} / ${query}`);
        assert.equal(S.textTier(field, query), txt, `${field} / ${query}`);
    }
});

test("the direction a user left, an older choice of translations too", () => {
    for (const [stored, legacy, target, native, dir] of text.dir) assert.equal(S.effectiveDir(stored, legacy, target, native), dir, JSON.stringify([stored, legacy, target, native]));
});

test("the types left out, unknown names passed over and all of them none", () => {
    for (const [stored, off] of text.off) assert.deepEqual(S.offTypes(stored), off, stored);
});

test("the text folds in slices as well as at once", () => {
    const d = fx.decks[0];
    const words = fx.words[d.id].map(x => parse(x, d));
    const sliced = S.index(d, words, fx.grammar[d.id]);
    let slices = 0;
    while (!S.prepareText(sliced, 0)) slices++;
    assert.ok(slices > 0, "a slice of no time stops early");
    const whole = S.index(d, words, fx.grammar[d.id]);
    for (const q of ["дом", "ćirilica", "кућ"]) assert.deepEqual(S.run([sliced], { learn: "sr", inText: true }, q), S.run([whole], { learn: "sr", inText: true }, q), q);
});

test("plain Latin finds both words of a pair by frequency, a word typed as written finds only itself", () => {
    const d = fx.decks[0];
    assert.ok(text.pairs.length > 30);
    for (const [key, a, b] of text.pairs) {
        assert.notEqual(S.fold(a, "sr"), S.fold(b, "sr"), `${a} ${b}`);
        assert.equal(S.loose(S.fold(a, "sr")), key);
        assert.equal(S.loose(S.fold(b, "sr")), key);
        const ix = S.index(d, [parse({ key: a, cyr: a, pos: "noun", rank: 1 }, d), parse({ key: b, cyr: b, pos: "noun", rank: 2 }, d)]);
        const hits = q => S.run([ix], { learn: "sr" }, q).filter(s => s.lang === "sr").flatMap(s => s.hits);
        assert.deepEqual(hits(key), [`sr-ru:${a}`, `sr-ru:${b}`], key);
        assert.deepEqual(hits(a), [`sr-ru:${a}`], a);
        assert.deepEqual(hits(b), [`sr-ru:${b}`], b);
        // In Latin letters with marks, as strict as in Cyrillic.
        for (const w of [a, b]) if (!S.isPlain(S.fold(w, "sr"))) assert.deepEqual(hits(S.fold(w, "sr")), [`sr-ru:${w}`], w);
    }
});

const indexes = Object.fromEntries(fx.decks.map(d => [d.id, S.index(d, fx.words[d.id].map(x => parse(x, d)), fx.grammar[d.id] ?? [])]));

test("the search cases over the small decks", () => {
    const { cases } = json("../tests/search.json");
    assert.ok(cases.length > 30);
    for (const c of cases) {
        const got = S.run(c.decks.map(id => indexes[id]), c.settings, c.query).map(s => [s.lang, s.type, s.total, s.hits]);
        assert.deepEqual(got, c.expect, c.name);
    }
});

// The decks the app carries: the data change, so no exact order, only what must hold.
const Decks = json("../app/app/src/main/assets/decks.json");
function real(id) {
    const d = Decks.find(x => x.id === id);
    const words = json("../app/app/src/main/assets/" + d.words).map(x => parse(x, d));
    const topics = d.grammar ? json("../app/app/src/main/assets/" + d.grammar) : [];
    return S.index(d, words, topics);
}

test("the fast folding gives the keys of the plain steps for every field of the decks the app carries", async () => {
    const D = await import("../js/data.js");
    const plain = (text, lang) => {
        const s = D.copied(text).normalize("NFC").toLowerCase().replaceAll("ё", "е").replace(/[[\]{}]/g, "")
            .replace(/[^\p{L}\p{Nd}\p{M}]+/gu, " ").trim();
        return lang === "sr" ? D.toLatin(s) : s;
    };
    let n = 0;
    const seen = new Set();
    for (const d of Decks) {
        const fields = json("../app/app/src/main/assets/" + d.words).flatMap(x =>
            [x.cyr, x.note ?? "", ...(x.meanings ?? []), ...(x.examples ?? []).flatMap(e => Object.values(e))]);
        if (d.grammar) fields.push(...JSON.stringify(json("../app/app/src/main/assets/" + d.grammar)).match(/"(?:[^"\\]|\\.)*"/g).map(x => JSON.parse(x)));
        for (const text of fields) {
            for (const lang of [d.target, d.native]) {
                if (seen.has(lang + text)) continue;
                seen.add(lang + text);
                n++;
                if (S.fold(text, lang) !== plain(text, lang)) assert.fail(`${lang} ${JSON.stringify(text)}`);
            }
        }
    }
    assert.ok(n > 300000, `${n} fields`);
});

test("the decks the app carries", () => {
    let t = performance.now();
    const srRu = real("sr-ru");
    const ruSr = real("ru-sr");
    const srEn = real("sr-en");
    console.log(`index of three decks: ${Math.round(performance.now() - t)} ms`);
    const first = (ixs, q, settings = {}) => S.run(ixs, { learn: "sr", ...settings }, q).find(s => s.lang === "sr" && s.type === "words")?.hits ?? [];
    for (const q of ["kuca", "kuća", "кућа", "KUĆA"]) assert.equal(first([srRu], q)[0], "sr-ru:кућа", q);
    const sto = first([srRu], "sto");
    assert.ok(sto.indexOf("sr-ru:што") >= 0 && sto.indexOf("sr-ru:што") < sto.indexOf("sr-ru:сто"), "што before сто");
    assert.ok(!first([srRu], "сто").includes("sr-ru:што"), "Cyrillic сто is strict");
    const dom = S.run([srRu, ruSr], { learn: "sr" }, "дом");
    assert.deepEqual([...new Set(dom.map(s => s.lang))], ["sr", "ru"], "дом in both languages");
    assert.ok(dom.find(s => s.lang === "ru" && s.type === "words").hits.includes("ru-sr:дом"));
    assert.ok(S.run([srEn], { learn: "sr", dir: "en", inText: true }, "to be")[0].hits.includes("sr-en:бити"), "an English query finds by the translations");
    assert.ok(!S.run([srEn], { learn: "sr", dir: "en" }, "to be").some(s => s.type === "words"), "and only with «Перевод»");
    assert.ok(!dom.find(s => s.lang === "ru" && s.type === "words").hits.includes("sr-ru:кућа"), "without «Перевод» a card is found by its own headword only");
    t = performance.now();
    const all = S.run([srRu, ruSr], { learn: "sr", inText: true }, "дом");
    console.log(`first search in the text of two decks, folding it: ${Math.round(performance.now() - t)} ms`);
    t = performance.now();
    S.run([srRu, ruSr], { learn: "sr", inText: true }, "кућ");
    console.log(`next search in the text: ${Math.round(performance.now() - t)} ms`);
    const total = s => s.reduce((n, x) => n + x.total, 0);
    assert.ok(total(all) > total(dom), "the text finds more");
});

test("a search in slices finds what one at once does, the card that ends a slice too", () => {
    const ix = real("sr-ru");
    S.prepareText(ix, Infinity);
    // A clock that moves on at each look: a slice of a step and a half looks at it twice, after
    // 256 cards and after 512, and ends with the 512th card.
    const now = performance.now;
    let tick = 0;
    performance.now = () => ++tick;
    try {
        const edge = ix.docs[511].titles[0].strict;
        for (const q of [edge, "дом"]) {
            for (const inText of [false, true]) {
                const settings = { learn: "sr", inText };
                const search = S.start([ix], settings, q);
                let slices = 1;
                while (!search.step(1.5)) slices++;
                assert.ok(slices > 10, `${slices} slices`);
                const whole = S.run([ix], settings, q);
                assert.ok(whole.length > 0, q);
                assert.deepEqual(search.sections(), whole, `${q} ${inText}`);
            }
        }
    } finally {
        performance.now = now;
    }
});
