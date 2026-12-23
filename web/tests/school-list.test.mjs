// Word lists for a lesson over the shared fixture; node --test web/tests/school-list.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const L = await import("../v216/school-list.js");
const { parse } = await import("../v216/repo.js");
const { mergePreview } = await import("../v216/import-library.js");
const { importedSenses } = await import("../v216/anki/anki-text.js");

const fx = JSON.parse(readFileSync(new URL("../../tests/school-lists.json", import.meta.url)));
const deck = fx.deck;
const words = fx.words.map(x => parse(x, deck));
const index = L.dictionaryIndex(words, deck.target);
const flat = r => [r.word, r.meanings, r.example, r.exampleTr, r.origin];
const rowsOf = text => L.rowsOf(L.splitWords(text, deck.target), index, deck.target);

test("a pasted text parts into words, a dash or a tab gives a word its translation", () => {
    for (const [lang, text, entries] of fx.split)
        assert.deepEqual(L.splitWords(text, lang).map(e => [e.word, e.meanings]), entries, JSON.stringify(text));
});

test("a word takes the first cards of our dictionary with its headword, a typed translation wins", () => {
    for (const c of fx.rows) assert.deepEqual(rowsOf(c.text).map(flat), c.rows, c.text);
});

test("the starred cards become rows, those of another pair only when this pair has the word", () => {
    const byKey = new Map(words.map(w => [w.key, w]));
    const favourites = fx.favourites.items.map(item => {
        if (item.private) {
            const p = item.private;
            return {...parse({key:"I:" + p.cyr, cyr:p.cyr, meanings:p.meanings, pos:"imported", level:-1}, deck),
                family:"F", learned:p.learned, translation:p.translation, examples:[{text:p.example, tr:p.exampleTr}]};
        }
        const w = byKey.get(item.key) ?? parse({key:"other:" + item.cyr, cyr:item.cyr, meanings:item.meanings}, deck);
        return item.alternate ? {...w, alternateTranslation:item.alternate} : w;
    });
    const {rows, skipped} = L.favouriteRows(favourites, index, fx.favourites.pair, deck.target);
    assert.deepEqual(rows.map(flat), fx.favourites.expect);
    assert.equal(skipped, fx.favourites.skipped);
});

test("rows added to a draft skip the words it has", () => {
    const merged = L.merge(rowsOf(fx.merge.draft), rowsOf(fx.merge.added), deck.target);
    assert.deepEqual(merged.map(r => r.word), fx.merge.words);
});

test("a translation typed into a row parts its senses by semicolons", () => {
    const row = rowsOf("nepoznato")[0];
    for (const [text, meanings, origin] of fx.retyped) {
        const next = L.retyped(row, text);
        assert.deepEqual([next.meanings, next.origin], [meanings, origin], text);
        assert.equal(next.word, row.word);
    }
    assert.equal(L.needsTranslation([row, L.retyped(row, "x")]), 1);
});

test("a saved list is a deck of one section whose cards keep their identity when a row changes", () => {
    let n = 0;
    const preview = L.previewOf(rowsOf(fx.preview.text), fx.preview.name, () => String(++n));
    assert.deepEqual(preview.cards.map(c => [c.guid, c.word, c.meaning, c.example, c.exampleTranslation, c.note]), fx.preview.cards);
    assert.ok(preview.cards.every(c => c.sections.length === 1 && c.sections[0].name === fx.preview.name));
    const family = mergePreview({cards:[], sections:[]}, preview);
    assert.equal(family.sections.length, 1);
    assert.deepEqual(family.cards.map(c => c.source), fx.preview.cards.map(c => "g:" + c[0]));
    assert.deepEqual(importedSenses(family.cards[1].fields[1]).map(s => s.text), ["neznano", "nikako"]);
    const edited = mergePreview(family, {cards:[{...preview.cards[1], meaning:"neznano"}]});
    assert.equal(edited.cards[1].id, family.cards[1].id);
    assert.equal(edited.cards[1].fields[1], "neznano");
});

test("a deck in columns shows each card's senses and opens the dictionary's card of its headword", () => {
    const family = {cards:fx.columns.cards.map(([id, word, meaning]) => ({id, fields:[word, meaning, "", "", ""]}))};
    const rows = L.columnRows(family, text => importedSenses(text).map(s => s.text));
    assert.deepEqual(rows.map(r => [r.key, r.word, r.meanings, L.cardKey(r, index, deck.target)]), fx.columns.rows);
});

test("a shuffle moves every row once", () => {
    const numbers = [...fx.shuffle.random];
    assert.deepEqual(L.shuffled(fx.shuffle.order, () => numbers.shift()), fx.shuffle.expect);
    assert.deepEqual(fx.shuffle.order, [0, 1, 2, 3]);
});
