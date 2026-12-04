// Noun forms by tests/forms.json and tests/forms-deck.json, which FormsTest.kt and ReciCore's
// FormsTests run too, over every noun and adjective of both Serbian decks, and the word lists of
// assets/forms.json.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const { nounForms, nounTable, hints, adjForms, CASES } = await import("../js/forms.js");
const { deckLine, adjLine } = await import("./forms-deck.mjs");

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

const adjData = read("app/app/src/main/assets/forms.json").adjectives;
const adjRu = read("app/app/src/main/assets/words.json").filter(w => w.pos === "adj");
const adjEn = read("app/app/src/main/assets/words-sr-en.json").filter(w => w.pos === "adj");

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
