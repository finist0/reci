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
const S = await import("../v218/search.js");
const { parse } = await import("../v218/repo.js");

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

test("each deck is searched along with its mirror, else with the deck of the same translations", () => {
    const { decks, cases } = text.paired;
    for (const [id, paired] of cases) assert.equal(S.pairedDeck(decks.find(d => d.id === id), decks)?.id ?? null, paired, id);
    // The decks the app carries.
    const all = json("../app/app/src/main/assets/decks.json");
    for (const d of all) {
        const p = S.pairedDeck(d, all);
        assert.ok(p, d.id);
        assert.notEqual(p.target, d.target, d.id);
        assert.equal(S.pairedDeck(p, all).id, d.id, `${d.id} and ${p.id} go together`);
    }
});

test("a direction looks in the deck of that direction, either in the pair and the deck searched along", () => {
    const { decks } = text.paired;
    for (const [pair, dir, ids] of text.searched) assert.deepEqual(S.searchedDecks(decks.find(d => d.id === pair), dir, decks).map(d => d.id), ids, `${pair} ${dir}`);
});

test("the pair searched, the deck learned when none or one no longer listed is stored", () => {
    const { decks } = text.paired;
    for (const [stored, learned, pair] of text.pair) assert.equal(S.searchPair(stored, decks.find(d => d.id === learned), decks).id, pair, `${stored} ${learned}`);
});

// The text with ⟦ ⟧ around the spans of marks().
const marked = (text, spans) => {
    let out = "", at = 0;
    for (const [s, e] of spans) {
        out += text.slice(at, s) + "⟦" + text.slice(s, e) + "⟧";
        at = e;
    }
    return out + text.slice(at);
};

test("what was searched is marked in a text as the search folds it", () => {
    assert.ok(text.marks.length > 30);
    for (const [input, query, langs, dir, head, expect] of text.marks) {
        const spans = S.marks(input, query, langs, head, dir);
        // The braces of the parts in the other language are not shown.
        assert.equal(marked(input.replace(/\{([^}]*)\}/g, "$1"), spans), expect, JSON.stringify([input, query, langs, dir, head]));
        for (let i = 1; i < spans.length; i++) assert.ok(spans[i - 1][1] < spans[i][0], "apart and in order");
    }
});

test("each word a search finds in a field is marked in it, and none it does not find", () => {
    // A field of the small decks found by a query of the cases, in a direction or both, is marked
    // by it, at the start of a word; one it is not found in is not. One letter finds a headword
    // only, and marks only it.
    for (const d of fx.decks.slice(0, 2)) {
        for (const w of fx.words[d.id].map(x => parse(x, d))) {
            const both = [d.native, d.target];
            // The meanings of a comparison or a note are no text of it the search looks in.
            const meanings = w.pos === "compare" || w.pos === "note" ? [] : w.meanings;
            const fields = [[w.cyr, w.pos === "note" ? both : [d.target], true], ...meanings.map(m => [m, both, false]),
                ...w.examples.flatMap(e => [[e.text, [d.target], false], [e.tr, both, false]]), [w.note, both, false]];
            for (const q of ["kuc", "кућ", "дом", "sam", "ко", "к", "k", "д", "doma", "cizm", "malc", "малч", "ti", "šč", "eto"]) {
                for (const dir of ["", d.target, d.native]) {
                    const found = S.run([S.index(d, [w])], { learn: d.target, dir, inText: true }, q).length > 0;
                    const marked = fields.filter(([f, langs, head]) => S.marks(f, q, langs, head, dir, d.target).length > 0);
                    assert.equal(marked.length > 0, found, `${w.key} / ${q} / ${dir}`);
                    if ([...q].length === 1) assert.ok(marked.every(([, , head]) => head), `${w.key} / ${q}: the headword only`);
                }
            }
        }
    }
});

test("the search letters show the alphabet of the last letter typed, else of the keyboard", () => {
    for (const [layout, query, last, expect] of text.keys) assert.equal(S.keyAlphabet(layout, query, last ?? ""), expect, JSON.stringify([layout, query, last]));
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

// The decks of a case: listed, or those the screen looks in for its pair and direction.
const caseDecks = c => (c.pair ? S.searchedDecks(fx.decks.find(d => d.id === c.pair), c.settings.dir, fx.decks).map(d => d.id) : c.decks);

test("the search cases over the small decks", () => {
    const { cases } = json("../tests/search.json");
    assert.ok(cases.length > 30);
    for (const c of cases) {
        const got = S.run(caseDecks(c).map(id => indexes[id]), c.settings, c.query).map(s => [s.lang, s.type, s.total, s.hits]);
        assert.deepEqual(got, c.expect, c.name);
    }
});

const ru = json("../tests/search-ru.json");

test("Russian typed on a Serbian keyboard: the soft key of a field and the Russian key of a query", () => {
    for (const [field, soft] of ru.soft) assert.equal(S.ruSoft(field), soft, field);
    for (const [query, key] of ru.query) assert.equal(S.ruQuery(query), key, query);
});

test("Russian typed on a Serbian keyboard: the search cases", () => {
    for (const c of ru.cases) {
        const got = S.run(c.decks.map(id => indexes[id]), c.settings, c.query).map(s => [s.lang, s.type, s.total, s.hits]);
        assert.deepEqual(got, c.expect, c.name);
    }
});

test("the search cases over the cards of imported decks, Serbian by our forms, others by stems or as written", async () => {
    const WI = await import("../v218/word-index.js");
    const { importedExamples } = await import("../v218/repo.js");
    const { importedSenses } = await import("../v218/anki/anki-text.js");
    const im = json("../tests/search-imported.json");
    const wix = WI.read(im.index, im.listed);
    const by = WI.lookup(wix);
    const forms = k => WI.forms(wix, by, k);
    // The cards as projectImports in repo.js makes them.
    const indexes = {};
    for (const d of im.decks) indexes[d.id] = S.index(d, im.cards[d.id].map(c => {
        const senses = importedSenses(c.meaning);
        return {...parse({key:c.id, cyr:c.word, meanings:senses.map(x => x.text), senses, level:-1, topic:"", pos:"imported", note:c.note}, d),
            family:"f", learned:d.target, translation:c.translation, sections:[], examples:importedExamples(c.example, c.gloss)};
    }), [], forms, await S.stemmer(d.target));
    assert.ok(im.cases.length > 20);
    for (const c of im.cases) {
        const got = S.run([indexes[c.deck]], c.settings, c.query).map(s => [s.lang, s.type, s.total, s.hits]);
        assert.deepEqual(got, c.expect, c.name);
    }
});

test("an Ijekavian spelling finds the Ekavian card after what is as typed", async () => {
    const { ijekavian } = await import("../v218/ijekavian.js");
    const ij = json("../tests/ijekavian.json");
    const find = ijekavian(ij.list.join("\n"));
    const [sr, ruDeck] = ["sr-ru", "ru-sr"].map(id => fx.decks.find(d => d.id === id));
    const of = { "sr-ru": S.index(sr, ij.words.map(x => parse(x, sr))), "ru-sr": S.index(ruDeck, ij.mirror.map(x => parse(x, ruDeck))) };
    assert.ok(ij.cases.length > 20);
    for (const c of ij.cases) {
        const got = S.run([of[c.deck ?? "sr-ru"]], { ...c.settings, ijekavian: find }, c.query).map(s => [s.lang, s.type, s.total, s.hits]);
        assert.deepEqual(got, c.expect, c.name);
    }
    // The lines of the fixture are those of the list the app carries.
    const shipped = new Set(readFileSync(new URL("../../app/app/src/main/assets/ijekavian.txt", import.meta.url), "utf-8").split("\n"));
    for (const line of ij.list) assert.ok(shipped.has(line), line);
    // Words paired with another word, or spelled the same in Ijekavian, are not in it.
    const all = ijekavian([...shipped].join("\n"));
    for (const [query, word, plain] of [["rijeci", "reći", true], ["vidio", "video igra"], ["sijedjeti", "sedeti"], ["vjedro", "vedro"], ["svijeta", "sveta trojica"]])
        assert.ok(!all(query, !!plain)?.has(word), `${query}: ${word}`);
    // A card of its own, and each word of a phrase.
    for (const [query, word] of [["namještati", "nameštati"], ["pomjeriti naprijed", "pomeriti napred"], ["bezmjerno voljeti", "bezmerno voleti"]])
        assert.ok(all(query, false)?.has(word), `${query}: ${word}`);
});

test("a key of an imported card loosens to what a keyboard without its marks types", () => {
    const { loosen } = json("../tests/search-imported.json");
    assert.ok(loosen.length > 10);
    for (const [key, want] of loosen) assert.equal(S.loosen(key), want, key);
});

test("the stemmers give the stems of the shared fixture", async () => {
    const { stems } = json("../tests/search-imported.json");
    const langs = [...new Set(stems.map(x => x[0]))];
    assert.equal(langs.length, 12);
    for (const lang of langs) {
        const stem = (await S.stemmer(lang))();
        for (const [l, word, want] of stems) if (l === lang) assert.equal(stem(word), want, `${lang} ${word}`);
    }
    assert.equal(await S.stemmer("pl"), null);
    assert.equal(await S.stemmer("sr"), null);
});

test("an imported deck of 5000 cards is indexed with stems in time", async () => {
    const d = { id: "pair.de.ru", target: "de", native: "ru" };
    const nouns = ["Haus", "Baum", "Straße", "Kind", "Tisch", "Stuhl", "Mädchen", "Bücher"];
    const words = Array.from({ length: 5000 }, (_, i) => ({...parse({key:"k" + i, cyr:(i % 3 ? "das " : "") + nouns[i % 8] + (i % 5 ? "" : "es"),
        meanings:["слово " + i], level:-1, topic:"", pos:"imported", note:""}, d), family:"f", learned:"de", translation:"ru", examples:[]}));
    const stemmer = await S.stemmer("de");
    let t = performance.now();
    S.index(d, words);
    const plain = performance.now() - t;
    t = performance.now();
    const ix = S.index(d, words, [], undefined, stemmer);
    const stemmed = performance.now() - t;
    console.log(`index of 5000 imported cards: ${plain.toFixed(0)} ms as written, ${stemmed.toFixed(0)} ms with stems`);
    t = performance.now();
    assert.equal(S.run([ix], { learn: "de" }, "Häuser")[0].total, 625);
    console.log(`a search in them: ${(performance.now() - t).toFixed(0)} ms`);
});

test("Russian typed on a Serbian keyboard is marked where the search finds it", () => {
    for (const [input, query, langs, dir, head, learn, expect] of ru.marks) {
        assert.equal(marked(input.replace(/\{([^}]*)\}/g, "$1"), S.marks(input, query, langs, head, dir, learn)), expect, JSON.stringify([input, query, langs, dir, head, learn]));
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
    const D = await import("../v218/data.js");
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

test("an imported example is found by its text, without the marks of the studied word", () => {
    const d = { id: "sr-en", target: "sr", native: "en" };
    const w = { key: "I:1", family: "f", learned: "sr", translation: "en", cyr: "vrel", meanings: ["surely"], rank: 0, note: "",
        examples: [{ text: "[Vrel] je \\[1\\] pala", tr: "Surely it fell" }] };
    for (const q of ["vrel je [1] pala", "je [1]"])
        assert.equal(S.run([S.index(d, [w])], { learn: "sr", dir: "", inText: true }, q).length, 1, q);
});
