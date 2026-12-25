// Noun, adjective and verb forms by tests/forms.json, tests/forms-adj.json, tests/forms-verbs.json
// and tests/forms-deck.json, which FormsTest.kt and ReciCore's FormsTests run too, over every noun,
// adjective and verb of both Serbian decks, and the word lists of assets/forms.json; the stored
// tables of pronouns and numerals by tests/forms-stored.json, those of Russian words by
// tests/forms-stored-ru.json.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const { nounForms, nounTable, hints, adjForms, adjHints, adjTable, verbForms, verbHints, verbCompound, verbTable, pronounTable, russianTable, CASES } = await import("../v223/forms.js");
const { deckLine, adjLine, verbLine } = await import("./forms-deck.mjs");

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const read = path => JSON.parse(readFileSync(resolve(ROOT, path), "utf-8"));
const fixture = read("tests/forms.json");
const data = read("app/app/src/main/assets/forms.json").nouns;
const ru = read("app/app/src/main/assets/words.json").filter(w => w.pos === "noun");
const en = read("app/app/src/main/assets/words-sr-en.json").filter(w => w.pos === "noun");

// A row as in the fixture; "-" stands for a case the noun has no form in (the vocative of a
// lifeless one).
const line = r => (r ? CASES.map(c => r[c].join("/") || "-").join(" ") : null);
// "двојица" marks the count of men named by a masculine in -а: двојица судија.
const counted = c => [c.one, c.few, c.many].join(" ") + (c.collective ? " (двојица)" : "");
const shown = p => p && {
    gender: p.gender, animate: p.animate, irregular: p.irregular, special: p.special, pluralCollective: p.pluralCollective,
    sg: line(p.sg), pl: line(p.pl),
    sgAdj: line(p.sgAdj), plAdj: line(p.plAdj), count: p.count && counted(p.count),
};

test("the forms field gives its stems in both decks' labels", () => {
    for (const [forms, want] of fixture.hints) assert.deepEqual({ ...hints(forms) }, want, forms);
});

test("each card of the fixture gets its paradigm", () => {
    for (const { card, expect } of fixture.nouns) {
        assert.deepEqual(shown(nounForms({ pos: "noun", ...card }, data)), expect, `${card.cyr} ${card.forms}`);
    }
});

// The words of a number in a row of the table as one phrase: без нове куће.
const phrase = x => (x ? [x.before, x.adj, x.noun].filter(Boolean).join(" ") : "-");

test("the table of a card shows each case with its question and the words before it", () => {
    for (const [card, rows] of fixture.tables) {
        const got = nounTable(nounForms({ pos: "noun", ...card }, data), data)
            .map(r => [r.case, r.question || "-", phrase(r.sg), phrase(r.pl)].join(" | "));
        assert.deepEqual(got, rows, card.cyr);
    }
});

test("every noun of the deck gets the forms tests/forms-deck.json keeps for it", () => {
    const want = read("tests/forms-deck.json").nouns;
    assert.deepEqual(Object.keys(want).sort(), ru.map(w => w.key).sort());
    assert.deepEqual(ru.filter(w => deckLine(nounForms(w, data)) !== want[w.key]).map(w => w.key), []);
});

test("every noun of the decks gets its forms in each number it has, or none", () => {
    for (const w of [...ru, ...en]) {
        const p = nounForms(w, data);
        if (!p) continue;
        assert.ok(p.sg || p.pl, w.cyr);
        for (const r of [p.sg, p.pl, p.sgAdj, p.plAdj].filter(Boolean)) {
            for (const c of CASES) {
                const none = c === "voc" && !w.anim && !data.vocAlways.includes(w.cyr);
                assert.ok(none ? !r[c].length : r[c].length && r[c].every(f => f), `${w.cyr} ${c}`);
            }
        }
    }
});

test("the English deck gets the same forms as the Russian one", () => {
    const byKey = new Map(ru.map(w => [w.key, w]));
    for (const w of en) assert.deepEqual(nounForms(w, data), nounForms(byKey.get(w.key), data), w.key);
});

test("the word lists name nouns of the deck and each changes their forms", () => {
    const nouns = new Map(ru.map(w => [w.cyr, w]));
    const without = (key, word) => ({
        ...data,
        [key]: Array.isArray(data[key]) ? data[key].filter(x => x !== word) : Object.fromEntries(Object.entries(data[key]).filter(([k]) => k !== word)),
    });
    for (const key of ["irregular", "cells", "fleeting", "noOv", "ov", "sgOnly", "vocIco", "sibAnimate", "notPersons", "vocAlways", "hardC"]) {
        for (const word of Array.isArray(data[key]) ? data[key] : Object.keys(data[key])) {
            const w = nouns.get(word);
            assert.ok(w, `${key}: ${word} is not a noun of the deck`);
            assert.ok(!(key === "cells" && data.irregular[word]), `${word} is both irregular and in cells`);
            assert.notDeepEqual(nounForms(w, without(key, word)), nounForms(w, data), `${key}: ${word} changes nothing`);
        }
    }
});

const adjFixture = read("tests/forms-adj.json");
const adjData = read("app/app/src/main/assets/forms.json").adjectives;
const wordsRu = read("app/app/src/main/assets/words.json");
const adjRu = wordsRu.filter(w => w.pos === "adj");
const adjEn = read("app/app/src/main/assets/words-sr-en.json").filter(w => w.pos === "adj");

test("the forms field of an adjective gives its forms in both decks' labels", () => {
    for (const [forms, want] of adjFixture.hints) assert.deepEqual(adjHints(forms), want, forms);
});

test("each adjective card of the fixture gets its forms", () => {
    for (const [card, want] of adjFixture.adjectives) {
        assert.equal(adjLine(adjForms({ pos: "adj", ...card }, adjData)), want, `${card.cyr} ${card.forms}`);
    }
});

test("every adjective of the deck gets the forms tests/forms-deck.json keeps for it", () => {
    const want = read("tests/forms-deck.json").adjectives;
    assert.deepEqual(Object.keys(want).sort(), adjRu.map(w => w.key).sort());
    assert.deepEqual(adjRu.filter(w => adjLine(adjForms(w, adjData)) !== want[w.key]).map(w => w.key), []);
});

test("every adjective of the decks gets a form in each cell, or no table", () => {
    for (const w of [...adjRu, ...adjEn]) {
        const a = adjForms(w, adjData);
        if (!a) continue;
        for (const r of [a.sg.m, a.sg.n, a.sg.f, a.pl.m, a.pl.n, a.pl.f]) {
            for (const c of CASES) assert.ok(r[c].length && r[c].every(f => f), `${w.cyr} ${c}`);
        }
        assert.ok(a.short || a.long, w.cyr);
        assert.equal(!a.comp, !a.sup, w.cyr);
    }
});

test("the English deck gets the same adjective forms as the Russian one", () => {
    const byKey = new Map(adjRu.map(w => [w.key, w]));
    for (const w of adjEn) assert.deepEqual(adjForms(w, adjData), adjForms(byKey.get(w.key), adjData), w.key);
});

// The form a card gives under one of the labels, "{сравн}. бољи" or "comp. бољи"; a comparative of
// another word, "{сравн}. от «добар»", is none.
const unmarked = s => s.normalize("NFD").replace(/\p{M}/gu, "").normalize("NFC");
const labelled = (forms, ...labels) => unmarked(forms ?? "").replace(/[{}]/g, "").split(";")
    .map(part => part.trim().match(/^(\p{L}+)\.\s*(\p{L}+)$/u)).find(m => m && labels.includes(m[1]))?.[2];

test("the comparative and the definite form a card gives are those the rules make", () => {
    for (const w of [...adjRu, ...adjEn]) {
        const a = adjForms(w, adjData), comp = labelled(w.forms, "сравн", "comp"), def = labelled(w.forms, "одр", "def");
        if (comp) assert.ok(a?.comp?.includes(comp), `${w.cyr}: ${comp} against ${a?.comp}`);
        if (def) assert.equal(a?.long, def, w.cyr);
    }
});

test("an adjective has the adverb its card names or the deck has a card for", () => {
    // само "only" is a word of its own, not the adverb of сам "alone".
    const own = new Set(["сам"]);
    const adverbs = new Set(wordsRu.filter(w => w.pos === "adv").map(w => unmarked(w.cyr)));
    for (const w of [...adjRu, ...adjEn]) {
        const a = adjForms(w, adjData), lemma = unmarked(w.cyr);
        if (!a || own.has(lemma)) continue;
        const named = labelled(w.forms, "нареч", "adv");
        if (named) assert.deepEqual(a.adverb, [named], lemma);
        const form = /(ски|чки|шки)$/.test(lemma) ? lemma : a.sg.n.nom[0];
        if (adverbs.has(form)) assert.deepEqual(a.adverb, [form], `${lemma}: the deck has ${form}`);
    }
});

test("the adjective lists name adjectives of the deck and each changes their forms", () => {
    const adjs = new Map(adjRu.map(w => [w.cyr, w]));
    const without = (key, word) => ({
        ...adjData,
        [key]: Array.isArray(adjData[key]) ? adjData[key].filter(x => x !== word) : Object.fromEntries(Object.entries(adjData[key]).filter(([k]) => k !== word)),
    });
    for (const key of ["comp", "noComp", "adverb", "noAdverb", "possessive", "short", "noTable"]) {
        for (const word of Array.isArray(adjData[key]) ? adjData[key] : Object.keys(adjData[key])) {
            const w = adjs.get(word);
            assert.ok(w, `${key}: ${word} is not an adjective of the deck`);
            assert.notDeepEqual(adjForms(w, without(key, word)), adjForms(w, adjData), `${key}: ${word} changes nothing`);
        }
    }
    for (const [word, [comp, source]] of Object.entries(adjData.comp)) {
        assert.ok(source && comp.split("/").every(c => c.endsWith("и")), `${word}: ${comp} ${source}`);
        assert.ok(!adjData.noComp.includes(word), `${word} is both compared and not`);
    }
});

const verbFixture = read("tests/forms-verbs.json");
const verbData = read("app/app/src/main/assets/forms.json").verbs;
const verbRu = wordsRu.filter(w => w.pos === "verb");
const verbEn = read("app/app/src/main/assets/words-sr-en.json").filter(w => w.pos === "verb");
const lemmaOf = w => unmarked(w.cyr).replace(/ се$/, "");

test("the forms field of a verb gives its stems in both decks' labels", () => {
    for (const [forms, want] of verbFixture.hints) assert.deepEqual(verbHints(forms), want, forms);
});

test("each verb card of the fixture gets its forms", () => {
    for (const [card, want] of verbFixture.verbs) {
        assert.equal(verbLine(verbForms({ pos: "verb", ...card }, verbData)), want, `${card.cyr} ${card.forms}`);
    }
});

test("the perfect and the conditional of a verb put the auxiliary and се in their places", () => {
    for (const [card, kind, want] of verbFixture.compound) {
        assert.deepEqual(verbCompound(verbForms({ pos: "verb", ...card }, verbData), kind, verbData), want, `${card.cyr} ${kind}`);
    }
});

test("every verb of the deck gets the forms tests/forms-deck.json keeps for it", () => {
    const want = read("tests/forms-deck.json").verbs;
    assert.deepEqual(Object.keys(want).sort(), verbRu.map(w => w.key).sort());
    assert.deepEqual(verbRu.filter(w => verbLine(verbForms(w, verbData)) !== want[w.key]).map(w => w.key), []);
});

test("every verb of the decks gets a form in each cell it has, or no table", () => {
    for (const w of [...verbRu, ...verbEn]) {
        const v = verbForms(w, verbData);
        if (!v) continue;
        const persons = v.third ? [2, 5] : [0, 1, 2, 3, 4, 5];
        for (const r of [v.pres, v.fut, v.aor].filter(Boolean)) {
            r.forEach((c, i) => assert.ok(persons.includes(i) ? c.every(f => f) : !c.length, `${w.cyr} ${i}`));
            assert.ok(r[2].length, w.cyr);
        }
        assert.ok(v.lp.every(c => c.length && c.every(f => f)), w.cyr);
        if (v.imp) assert.ok(v.imp.every(c => c.length && c.every(f => f)), w.cyr);
        assert.equal(!!v.aor, v.aspect !== "impf", w.cyr);
        assert.ok(!v.adv || v.aspect !== "pf", w.cyr);
        for (const kind of ["perfect", "conditional"]) {
            verbCompound(v, kind, verbData).forEach((c, i) => assert.ok(persons.includes(i) && v.pres[i].length ? c.length : !c.length, `${w.cyr} ${kind} ${i}`));
        }
    }
});

test("the English deck gets the same verb forms as the Russian one", () => {
    const byKey = new Map(verbRu.map(w => [w.key, w]));
    for (const w of verbEn) assert.deepEqual(verbForms(w, verbData), verbForms(byKey.get(w.key), verbData), w.key);
});

test("the l-participle and the present a verb card gives are those the rules make", () => {
    for (const w of [...verbRu, ...verbEn]) {
        const v = verbForms(w, verbData), h = verbHints(w.forms);
        if (!v || !h) continue;
        if (h.lp) assert.ok(v.lp.some(c => c.includes(h.lp)), `${w.cyr}: ${h.lp} against ${v.lp}`);
        if (h.sg1) assert.deepEqual([v.pres[0][0], v.pres[5][0]], [h.sg1, h.pl3], w.cyr);
    }
});

test("a verb of a ready table the rules make too gets the same forms from them", () => {
    // Where the table keeps what the referee chose over the rule: the two aorists of дати, no
    // imperative of смети, and the present of изволети, whose card gives the imperative instead.
    const differs = { дати: ["aor"], смети: ["imp", "impNeg"], изволети: null };
    for (const [inf, t] of Object.entries(verbData.irregular)) {
        if (t.mark !== false || differs[inf] === null) continue;
        const w = verbRu.find(x => lemmaOf(x) === inf);
        const without = { ...verbData, irregular: Object.fromEntries(Object.entries(verbData.irregular).filter(([k]) => k !== inf)) };
        const a = verbForms(w, verbData), b = verbForms(w, without);
        for (const k of Object.keys(a)) if (!(differs[inf] ?? []).includes(k)) assert.deepEqual(a[k], b[k], `${inf} ${k}`);
    }
});

test("the verb lists name verbs of the deck and each changes their forms", () => {
    const verbs = new Map(verbRu.map(w => [lemmaOf(w), w]));
    const without = (key, word) => ({
        ...verbData,
        [key]: Array.isArray(verbData[key]) ? verbData[key].filter(x => x !== word) : Object.fromEntries(Object.entries(verbData[key]).filter(([k]) => k !== word)),
    });
    for (const key of ["irregular", "prefixed", "neg", "imperative", "noImperative", "lp", "aor"]) {
        for (const word of Array.isArray(verbData[key]) ? verbData[key] : Object.keys(verbData[key])) {
            const w = verbs.get(word);
            assert.ok(w, `${key}: ${word} is not a verb of the deck`);
            // A table kept whole where the rules make the same (јести, рећи) is checked above.
            if (key === "irregular" && verbData.irregular[word].mark === false) continue;
            assert.notDeepEqual(verbForms(w, without(key, word)), verbForms(w, verbData), `${key}: ${word} changes nothing`);
        }
    }
    for (const key of ["imperative", "lp", "aor"]) {
        for (const [word, [forms, source]] of Object.entries(verbData[key])) assert.ok(forms && source, `${key}: ${word}`);
    }
    for (const [word, base] of Object.entries(verbData.prefixed)) assert.ok(word.endsWith(base) && verbData.irregular[base], word);
});

// The tables of an adjective and a verb as the fixtures keep them: a row of a number its cases and
// its cells, a cell the genders that share it and their forms, after ~ the masculine accusative for
// a living being; a section of a verb its id, topic, layout and persons, "-" for a person it lacks.
const adjTableLines = t => [
    ...["sg", "pl"].flatMap(n => t[n].map(r => `${n} ${r.cases.join(" ")} | ` + r.cells.map(c => `${c.genders.join("")} ${c.forms.join("/")}${c.living ? " ~ " + c.living.join("/") : ""}`).join(" | "))),
    "agree | " + t.agree.sg.map(p => p.join(" ")).join(", ") + " | " + t.agree.pl.map(p => p.join(" ")).join(", "),
];
const verbTableLines = s => s.map(x => `${x.id} ${x.topic ?? "-"} ${x.grid ? "grid" : "list"} | `
    + x.rows.map(r => (r ? (r.label ? r.label + ": " : "") + r.text : "-")).join(" | ") + (x.note ? " | " + x.note : ""));
const topicsSr = read("tests/grammar-links.json").topics.sr;

test("each adjective card of the fixture gets its table: merged cells and rows, the accusative of a living being, the agreement", () => {
    for (const [card, want] of adjFixture.tables) {
        assert.deepEqual(adjTableLines(adjTable(adjForms({ pos: "adj", ...card }, adjData), adjData)), want, card.cyr);
    }
});

test("each verb card of the fixture gets its table: pronouns, се in its place, the lines under the present, the future and the imperative", () => {
    for (const [card, want] of verbFixture.tables) {
        const v = verbForms({ pos: "verb", ...card }, verbData);
        assert.deepEqual(verbTableLines(verbTable(v, verbData, lemmaOf(card))), want, card.cyr);
    }
});

test("every adjective of the decks with forms gets a table that shows each case of each gender once", () => {
    for (const w of [...adjRu, ...adjEn]) {
        const a = adjForms(w, adjData);
        if (!a) continue;
        const t = adjTable(a, adjData);
        for (const n of ["sg", "pl"]) {
            assert.deepEqual(t[n].flatMap(r => r.cases).sort(), ["acc", "dat", "gen", "ins", "loc", "nom"], `${w.cyr} ${n}`);
            for (const r of t[n]) assert.deepEqual(r.cells.flatMap(c => c.genders), ["m", "n", "f"], `${w.cyr} ${n} ${r.cases}`);
        }
        assert.ok([...t.agree.sg, ...t.agree.pl].every(([adj, noun]) => adj && noun), w.cyr);
    }
});

test("every verb of the decks with forms gets a table with the present, the past, the future and the conditional", () => {
    for (const w of [...verbRu, ...verbEn]) {
        const v = verbForms(w, verbData);
        if (!v) continue;
        const sections = verbTable(v, verbData, lemmaOf(w));
        const ids = sections.map(s => s.id);
        for (const id of ["present", "perfect", "future", "conditional"]) assert.ok(ids.includes(id), `${w.cyr} ${id}`);
        assert.equal(ids.includes("imperative"), !!v.imp, w.cyr);
        assert.equal(ids.includes("aorist"), !!v.aor, w.cyr);
        for (const s of sections) {
            assert.ok(s.rows.some(r => r?.text), `${w.cyr} ${s.id}`);
            assert.ok(s.topic === null || topicsSr.includes(s.topic), `${w.cyr} ${s.topic}`);
            if (v.reflexive) assert.ok(s.rows.every(r => !r || /(^| )се( |$)/.test(r.text)), `${w.cyr} ${s.id}`);
        }
    }
});

const storedFixture = read("tests/forms-stored.json");
const allForms = read("app/app/src/main/assets/forms.json");
// A table as the fixture writes it: a line for a section, its id, title and heads, then a line for
// each row, its cells; a cell its lines, each the forms and the note, joined by " ~ ", and *n
// where it spans n columns.
const storedCell = c => (c.lines.length ? c.lines.map(l => l.text + (l.note ? " " + l.note : "")).join(" ~ ") : "-") + (c.span > 1 ? " *" + c.span : "");
const storedShown = (tb, labels = false) => ({
    table: tb && tb.sections.flatMap(s => [`${s.id} | ${s.title ?? "-"} | ${s.head.join(", ") || "-"}${labels ? ` | ${s.labels}` : ""}`, ...s.rows.map(r => `${r.label}: ${r.cells.map(storedCell).join(" | ")}`)]),
    note: tb?.note ? `${tb.note.id}: ${tb.note.example}` : null,
});

test("each pronoun and numeral card of the fixture gets its stored table and remark", () => {
    for (const c of storedFixture.tables) assert.deepEqual(storedShown(pronounTable(c.card, allForms)), { table: c.table, note: c.note }, c.card.cyr);
});

test("every stored table names a card of both Serbian decks and gives each case of a row once", () => {
    const en = read("app/app/src/main/assets/words-sr-en.json");
    const { stored } = allForms;
    for (const [part, pos] of [["pronouns", "pron"], ["numerals", "num"]]) {
        for (const [word, e] of Object.entries(stored[part])) {
            for (const deck of [wordsRu, en]) assert.ok(deck.some(w => w.pos === pos && w.cyr === word), `${part}: ${word} has no card`);
            const rows = Object.entries(e).filter(([k]) => k !== "note" && k !== "living");
            assert.ok(rows.length && rows.every(([, r]) => r.split(" ").length === CASES.length), `${word}: a row of seven cases`);
            assert.ok(!e.m === !e.n && !e.m === !e.f && !e.mPl === !e.nPl && !e.mPl === !e.fPl, `${word}: all three genders`);
            assert.ok(!e.living || e.m, `${word}: living without the masculine`);
            assert.ok(!e.note || stored.notes[e.note], `${word}: note ${e.note}`);
            const t = pronounTable({ cyr: word, pos }, allForms);
            assert.ok(t.sections.every(s => s.rows.length && s.rows.every(r => r.cells.reduce((n, c) => n + c.span, 0) === (s.head.length || 1))), word);
        }
    }
});

const russianFixture = read("tests/forms-stored-ru.json");
const russianForms = read("app/app/src/main/assets/forms-ru.json");
const wordsOfRussian = read("app/app/src/main/assets/words-ru-sr.json");

test("each Russian card of the fixture gets its stored table and remark", () => {
    for (const c of russianFixture.tables) assert.deepEqual(storedShown(russianTable(c.card, russianForms), true), { table: c.table, note: c.note }, c.card.key);
});

test("every Russian table names a card, fills its columns and has a label for each row", () => {
    const byKey = new Map(wordsOfRussian.map(w => [w.key, w]));
    for (const key of Object.keys(russianForms.words)) {
        assert.ok(byKey.has(key), `${key} has no card`);
        const { sections } = russianTable(byKey.get(key), russianForms);
        assert.ok(sections.length, key);
        for (const s of sections) {
            assert.ok(s.rows.length && s.rows.every(r => r.cells.reduce((n, c) => n + c.span, 0) === (s.head.length || 1)), `${key} ${s.id}`);
            assert.ok(s.rows.every(r => typeof r.label === "string") && new Set(s.rows.map(r => r.label)).size === s.rows.length, `${key} ${s.id}`);
        }
    }
});
