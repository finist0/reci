import test from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {mapNotes, importedSenses, senseLine, cleanField, richField} from "../v223/anki/anki-text.js";
import {plainText, listed, textRuns, textWords, ImportedIndex} from "../v223/anki/anki-markup.js";
import {Comparison} from "../v223/import-review.js";
import {mergePreview} from "../v223/import-library.js";
import {fold} from "../v223/search.js";

const fixture = JSON.parse(readFileSync(new URL("../../tests/anki/markup.json", import.meta.url), "utf8"));
const roles = ["word", "meaning", "example", "exampleTranslation", "note"];
const mapping = {t: Object.fromEntries(roles.map((role, i) => [role, fixture.mapping[i]]).filter(([, i]) => i !== null))};
const deckOf = notes => ({types: {t: {id: "t", name: "t", fields: fixture.fields}}, html: true, summary: {size: notes.length},
    scan: each => notes.forEach(n => each({guid: n.guid, noteId: n.id, notetypeId: "t", fields: n.fields, sections: [{id: "s", name: "Deck"}]}))});
const source = deckOf(fixture.notes);

const convert = () => mapNotes(source, mapping).cards;

test("an imported card keeps bold, italic, line breaks, lists and links to its deck, and drops the rest", () => {
    const cards = convert();
    assert.deepEqual(cards.map(c => c.word), Object.keys(fixture.cards));
    for (const c of cards) {
        const want = fixture.cards[c.word];
        assert.equal(c.meaning, want.meaning, c.word);
        assert.equal(c.note, want.note, c.word);
        assert.equal(c.example ?? "", want.example, c.word);
        const senses = importedSenses(c.meaning);
        assert.deepEqual(senses.map(s => s.text), want.senses, c.word);
        assert.deepEqual(senses.map(s => plainText(s.text)), want.meanings, c.word);
        assert.equal(senseLine(c.meaning), want.meanings.join("; "), c.word);
        assert.equal(plainText(c.note), want.plainNote, c.word);
        assert.equal(listed(c.note), want.shownNote, c.word);
    }
});

test("the same deck read again leaves every card unchanged, a note it holds twice included", () => {
    // stan links to a note after it: the first pass over the deck already knows its headword.
    const names = {t: fixture.mapping.map(i => i === null ? null : fixture.fields[i])};
    const family = {...mergePreview({id: "F", name: "Deck", learned: "sr", translation: "en", sections: [], cards: []}, {cards: convert()}), mapping: names};
    const comparison = new Comparison(family, names);
    const twice = deckOf([...fixture.notes, fixture.notes.find(n => n.id === fixture.repeated)]);
    mapNotes(twice, mapping, {}, null, {keep: false, each: (_, card) => comparison.add(card)});
    const {direction, added, changed, unchanged} = comparison.result();
    assert.deepEqual({direction, added, changed, unchanged}, {direction: "same", added: 0, changed: 0, unchanged: fixture.notes.length});
});

test("the formatting of a text does not change the direction a stored deck teaches", () => {
    const {cases} = fixture.updates;
    const deck = rows => ({types: {t: {id: "t", name: "t", fields: ["1", "2"]}}, html: true, summary: {size: rows.length},
        scan: each => rows.forEach(([guid, ...fields]) => each({guid, noteId: null, notetypeId: "t", fields, sections: [{id: "s", name: "Deck"}]}))});
    const columns = {t: {word: 0, meaning: 1}};
    for (const c of cases) {
        const stored = c.stored ?? fixture.updates.stored, [before, next] = c.names ?? [["Front", "Back"], ["Word", "Meaning"]];
        // The stored texts are those of the fixture, not as this version reads them.
        const cards = mapNotes(deck(stored), columns).cards.map((card, i) => ({...card, word: stored[i][1], meaning: stored[i][2]}));
        const family = {...mergePreview({id: "F", name: "Deck", learned: "sr", translation: "en", sections: [], cards: []}, {cards}),
            mapping: {t: before}};
        const comparison = new Comparison(family, {t: next});
        mapNotes(deck(stored.map(([guid], i) => [guid, c.front[i], c.back[i]])), columns, {}, null, {each: (_, card) => comparison.add(card)});
        const result = comparison.result();
        assert.equal(result.direction, c.direction, JSON.stringify(c));
        if (c.counts) assert.deepEqual([result.added, result.changed, result.unchanged], c.counts);
    }
});

test("a field without formatting is stored as before, and one without a note id stays plain", () => {
    // The reader's own control characters never come in from a deck, not even as references.
    assert.equal(richField("a\u0002b&#6;c&#x1f;d\u0010e<b>f</b>"), "abcde\u0002f\u0003");
    const plain = ["kuća", "a, b; c", "one<br>two&nbsp;three", "<div>x</div>\n\n<p>  y  </p>", " [x] {y} "];
    for (const s of plain) assert.equal(richField(s), cleanField(s, true), s);
    // The text identity of notes without ids must not change (import-review.js identity).
    const anonymous = fixture.notes.find(n => n.id === null);
    assert.equal(fixture.cards[anonymous.fields[0]].meaning, cleanField(anonymous.fields[1], true));
    assert.equal(fixture.cards[anonymous.fields[0]].note, cleanField(anonymous.fields[3], true));
    // The examples keep none of these marks: their bold is the studied word, marked as "[x]".
    for (const c of convert()) assert.equal(plainText(c.example ?? ""), c.example ?? "");
});

test("a stored text with the control characters of its deck is read", () => {
    for (const {text, senses} of fixture.stored) assert.deepEqual(importedSenses(text).map(s => s.text), senses, JSON.stringify(text));
});

test("a line of a card splits into its runs of text, style and link", () => {
    for (const {line, runs} of fixture.runs) {
        assert.deepEqual(textRuns(line).map(r => ({text: r.text, ...(r.bold ? {bold: true} : {}), ...(r.italic ? {italic: true} : {}),
            ...(r.link !== null ? {link: r.link} : {})})), runs, JSON.stringify(line));
    }
});

test("a link or a word of an example opens the card of the same deck it is the headword of", () => {
    const words = Object.keys(fixture.cards).map(w => ({key: "I:" + w, cyr: w, family: "F"}))
        .concat(fixture.otherDeck.map(w => ({key: "I:G-" + w, cyr: w, family: "G"})));
    const index = new ImportedIndex(words, "sr", fold);
    // A step out of time leaves the rest for the next one.
    assert.equal(index.step(-1), false);
    assert.equal(index.open("F", "stan", "I:kuća"), null);
    assert.equal(index.step(Infinity), true);
    for (const o of fixture.open) assert.equal(index.open(o.family, o.word, o.self), o.opens, JSON.stringify(o));
    for (const e of fixture.examples) {
        assert.deepEqual(textWords(e.text).map(t => [t.word, index.open("F", t.word, e.self)]).filter(p => p[1]), e.opens, e.text);
    }
    for (const e of fixture.words) assert.deepEqual(textWords(e.text).map(t => t.word), e.words);
});
