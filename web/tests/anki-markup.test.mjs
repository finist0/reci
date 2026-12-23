import test from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {mapNotes, importedSenses, senseLine, cleanField, richField, NoteLinks} from "../v216/anki/anki-text.js";
import {plainText, listed, textRuns, textWords, ImportedIndex} from "../v216/anki/anki-markup.js";
import {Comparison} from "../v216/import-review.js";
import {mergePreview} from "../v216/import-library.js";
import {fold} from "../v216/search.js";

const fixture = JSON.parse(readFileSync(new URL("../../tests/anki/markup.json", import.meta.url), "utf8"));
const roles = ["word", "meaning", "example", "exampleTranslation", "note"];
const mapping = {t: Object.fromEntries(roles.map((role, i) => [role, fixture.mapping[i]]).filter(([, i]) => i !== null))};
const source = {types: {t: {id: "t", name: "t", fields: fixture.fields}}, html: true, summary: {size: fixture.notes.length},
    scan: each => fixture.notes.forEach(n => each({guid: n.guid, noteId: n.id, notetypeId: "t", fields: n.fields, sections: [{id: "s", name: "Deck"}]}))};

// The review pass and the import share the links, as import-worker.js runs them.
function convert() {
    const links = new NoteLinks();
    mapNotes(source, mapping, {}, null, {keep: false, links});
    return mapNotes(source, mapping, {}, null, {links}).cards;
}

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

test("a link to a note by its id finds the note before or after it only once both passes ran", () => {
    const first = mapNotes(source, mapping, {}, null, {links: new NoteLinks()}).cards;
    // In a single pass a note met before its target keeps the title, or nothing without one.
    assert.equal(plainText(first.find(c => c.word === "stan").note), "one room\ntwo rooms\nNext to dom and .");
    assert.equal(convert().find(c => c.word === "stan").note, fixture.cards.stan.note);
});

test("the formatting of a text does not change the direction a stored deck teaches", () => {
    const {stored, cases} = fixture.updates;
    const deck = rows => ({types: {t: {id: "t", name: "t", fields: ["1", "2"]}}, html: true, summary: {size: rows.length},
        scan: each => rows.forEach(([guid, ...fields]) => each({guid, noteId: null, notetypeId: "t", fields, sections: [{id: "s", name: "Deck"}]}))});
    const columns = {t: {word: 0, meaning: 1}};
    const family = {...mergePreview({id: "F", name: "Deck", learned: "sr", translation: "en", sections: [], cards: []}, mapNotes(deck(stored), columns)),
        mapping: {t: ["Front", "Back"]}};
    for (const c of cases) {
        const comparison = new Comparison(family, {t: ["Word", "Meaning"]});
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
    for (const o of fixture.open) assert.equal(index.open(o.family, o.word, o.self), o.opens, JSON.stringify(o));
    for (const e of fixture.examples) {
        assert.deepEqual(textWords(e.text).map(t => [t.word, index.open("F", t.word, e.self)]).filter(p => p[1]), e.opens, e.text);
    }
    for (const e of fixture.words) assert.deepEqual(textWords(e.text).map(t => t.word), e.words);
});
