// The reference by tests/grammar-text.json and tests/grammar-links.json. Usage: node --test web/tests/grammar.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

// data.js translates its labels, which reaches the settings in the browser storage.
globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const G = await import("../v221/grammar.js");

const fixture = name => JSON.parse(readFileSync(new URL(`../../tests/${name}`, import.meta.url), "utf-8"));
const TEXT = fixture("grammar-text.json");
const LINKS = fixture("grammar-links.json");

// The fixture leaves b out where it is false.
const plain = segs => segs.map(s => ({ k: s.k, t: s.t, b: !!s.b }));
const args = c => [c.target, c.native, c.latin, c.accent, c.keep];

test("every text of the fixture splits into its segments", () => {
    assert.ok(TEXT.text.length > 20);
    for (const c of TEXT.text) assert.deepEqual(plain(G.segments(c.in, ...args(c))), plain(c.out), c.name);
});

test("every example of the fixture gives its two lines and what is read out", () => {
    assert.ok(TEXT.ex.length > 5);
    for (const c of TEXT.ex) {
        assert.deepEqual(G.exLines(c.block, ...args(c)), [c.first, c.second], c.name);
        assert.equal(G.say(c.block, c.target), c.say, c.name);
    }
});

test("every title of the fixture is plain text", () => {
    assert.ok(TEXT.title.length > 3);
    for (const c of TEXT.title) assert.equal(G.title(c.in, ...args(c)), c.out, c.name);
});

test("no segment is empty and each keeps the bold it is in", () => {
    for (const c of TEXT.text) for (const s of G.segments(c.in, ...args(c))) assert.ok(s.t.length > 0, c.name);
    assert.deepEqual(plain(G.segments("****{|}**", "sr", "ru", true, 0, false)), []);
    assert.deepEqual(plain(G.segments("**a{б|в}**г", "sr", "ru", false, 0, false)),
        [{ k: "p", t: "a", b: true }, { k: "t", t: "б", b: true }, { k: "e", t: "в", b: true }, { k: "p", t: "г", b: false }]);
});

test("only the first bar splits off the ending", () => {
    assert.deepEqual(plain(G.segments("{кућ|а|е}", "sr", "ru", false, 0, false)),
        [{ k: "t", t: "кућ", b: false }, { k: "e", t: "а|е", b: false }]);
});

test("Latin letters for the deck's own language only where it is Serbian", () => {
    const own = (target, native) => G.segments("реч {реч}", target, native, true, 0, false).map(s => s.t);
    assert.deepEqual(own("sr", "ru"), ["реч ", "reč"]);
    assert.deepEqual(own("sr", "en"), ["реч ", "reč"], "not the Serbian quoted in English, unlike a card");
    assert.deepEqual(own("ru", "sr"), ["reč ", "реч"]);
    assert.deepEqual(own("ru", "en"), ["реч ", "реч"]);
});

test("what an example reads out is never in Latin letters and has no marks", () => {
    const b = { type: "ex", sr: "[Ку̏ћа] је ту.", ru: "Дом здесь.", en: "The house is here." };
    assert.equal(G.say(b, "sr"), "Кућа је ту.");
    assert.equal(G.say(b, "ru"), "Дом здесь.");
    assert.equal(G.say({ type: "ex", ru: "Дом." }, "sr"), "", "no field of the language learned, nothing to say");
    assert.deepEqual(G.exLines({ type: "ex" }, "sr", "en", true, 0, false), ["", ""]);
});

test("the gender of every label of the fixture", () => {
    assert.ok(LINKS.gender.length > 10);
    for (const [gram, g] of LINKS.gender) assert.equal(G.gender(gram), g, gram);
});

test("a gender is told by the whole first word, not by its first letters", () => {
    for (const gram of ["свр.", "сврш.", "мест.", "жарг.", "num.", "fig."]) assert.equal(G.gender(gram), "", gram);
    assert.equal(G.gender(" м. р. "), "m");
    assert.equal(G.gender(undefined), "");
});

// The topics of the reference in a case: those listed, else every topic of its language.
const hasOf = c => {
    const ids = new Set(c.present ?? LINKS.topics[c.target] ?? []);
    return id => ids.has(id);
};

test("every case of the fixture links its topics", () => {
    assert.ok(LINKS.cases.length > 40);
    for (const c of LINKS.cases) {
        assert.deepEqual(G.links(c.target, c.word, c.table, hasOf(c)),
            { inline: c.inline, links: c.links, formsLinks: c.formsLinks }, c.name);
    }
});

test("with no topics at all no case links anything", () => {
    for (const c of LINKS.cases) {
        assert.deepEqual(G.links(c.target, c.word, c.table, () => false), { inline: null, links: [], formsLinks: [] }, c.name);
    }
});

test("every topic a rule links to is among the topics of its language", () => {
    for (const c of LINKS.cases) {
        const r = G.links(c.target, c.word, c.table, () => true);
        const known = LINKS.topics[c.target] ?? [];
        for (const id of [r.inline, ...r.links, ...r.formsLinks].filter(Boolean)) assert.ok(known.includes(id), `${c.name}: ${id}`);
    }
});

test("a plural-only noun of the Serbian deck goes to the cases, not to the masculine", () => {
    const all = () => true;
    for (const gram of ["мн.", "м. р. мн.", "ж. р. мн.", "pl.", "m. pl."]) {
        const r = G.links("sr", { key: "врата", cyr: "врата", pos: "noun", gram }, false, all);
        assert.deepEqual(r.links, ["cases", "prepositions"], gram);
        assert.deepEqual(r.formsLinks, ["cases", "prepositions"], gram);
    }
});

test("a language with no rules links nothing even with every topic", () => {
    for (const pos of ["noun", "verb", "prep", "pron", "adj", "num", "part"]) {
        assert.deepEqual(G.links("en", { key: "x", cyr: "x", pos, gram: "m." }, false, () => true),
            { inline: null, links: [], formsLinks: [] }, pos);
    }
});
