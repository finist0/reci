import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { readAnki } from "../v222/anki/anki-reader.js";
import { mapNotes, cleanField, suggestMapping, suggestType, Summary, importedSenses, senseLine, markedParts, plainExample, rawNote, rawLimit } from "../v222/anki/anki-text.js";

const fixture = name => readFileSync(new URL("../../tests/anki/" + name, import.meta.url));
// The readers stream notes; these tests look at them as a list.
const notesOf = source => { const list = []; source.scan(n => list.push(n)); return list; };
const listSource = ({ notes, ...source }) => {
    const summary = new Summary();
    for (const n of notes) summary.add(n);
    return { ...source, summary, scan: each => notes.forEach(each) };
};
test("a German grammar export selects its question, rule and bilingual example", async () => {
    const source = await readAnki("german-card.tsv",fixture("german-card.tsv"));
    const {cards} = mapNotes(source);
    assert.equal(cards.length, 1);
    const [card] = cards;
    assert.equal(card.word, "Welche Form passt hier zum deutschen Satz?");
    assert.equal(card.meaning, "1. first sense; second sense; 3. final sense");
    assert.equal(card.example, "Dem Kind");
    assert.equal(card.exampleTranslation, "To the child");
    assert.equal(card.note, "Dative case");
});
const expected = JSON.parse(fixture("expected.json"));
const sqlite = { wasmBinary: readFileSync(new URL("../v222/vendor/anki/sql-wasm-browser.wasm", import.meta.url)) };
for (const name of expected.packages) test(name, async () => {
    const source = await readAnki(name, fixture(name), { sqlite });
    const type = Object.values(source.types).find(t => t.name === "Vocabulary");
    assert.deepEqual(notesOf(source).find(n => n.guid === "recija").fields, ["<b>ねこ</b>", "кошка", "ねこがいます。", ""]);
    assert.equal(source.hints[type.id].Front, "ja");
    assert.ok(source.readingFields[type.id].has("Front"));
    assert.deepEqual(type.fields, ["Front", "Back", "Example", "Comment"]);
    const { cards, skipped } = mapNotes(source, { [type.id]: { word: 0, meaning: 1, example: 2 } });
    assert.equal(cards.length, Object.keys(expected.cardsByGuid).length);
    for (const { guid, noteId, notetypeId, sections, ...fields } of cards) {
        assert.match(noteId, /^\d+$/);
        assert.ok(source.types[notetypeId]);
        assert.deepEqual({ ...fields, sections: sections.map(s => s.name) }, expected.cardsByGuid[guid]);
    }
    assert.deepEqual(skipped, expected.skipped);
});
for (const [name, fields] of Object.entries(expected.text)) test(name, async () => {
    assert.deepEqual(notesOf(await readAnki(name, fixture(name))).map(n => n.fields), fields);
});
for (const [name, error] of Object.entries(expected.errors)) test(name, async () => {
    await assert.rejects(readAnki(name, fixture(name), { sqlite }), { name: "AnkiError", code: error });
});
test("Anki text directives exclude metadata", async () => {
    const source = await readAnki("anki-notes.txt", fixture("anki-notes.txt"));
    assert.equal(source.html, true);
    assert.deepEqual(notesOf(source).find(n => n.guid === "recija").fields, ["<b>ねこ</b>", "кошка", "ねこがいます。", "", ""]);
});

test("offline language guesses and abstentions", async () => {
    const { AnkiLanguages } = await import("../v222/anki/anki-language.js");
    const profiles = JSON.parse(readFileSync(new URL("../../app/app/src/main/assets/anki-languages.json", import.meta.url)));
    const detector = new AnkiLanguages(profiles);
    for (const file of ["languages.json", "held-out.json", "reviewer-vocabulary.json"]) {
        for (const { language, values, tag, confidence, hint, title } of JSON.parse(fixture(file))) {
            const actual = detector.guess(values, hint, title);
            if (actual.confidence === "likely") assert.equal(actual.tag, language, values.join(" "));
            assert.deepEqual(actual, { tag, confidence }, values.join(" "));
        }
    }
});

test("a possible guess among close languages of one script gives way to the course", async () => {
    const { AnkiLanguages, Sample } = await import("../v222/anki/anki-language.js");
    const detector = new AnkiLanguages(JSON.parse(readFileSync(new URL("../../app/app/src/main/assets/anki-languages.json", import.meta.url))));
    for (const { name, words, meanings, course, title, learnedHint, translationHint, learned, translation } of JSON.parse(fixture("course-languages.json"))) {
        const sample = new Sample();
        const sections = title ? [{ id: "s", name: title }] : [];
        words.forEach((word, i) => sample.add({ sections, word, meaning: meanings[i] }));
        assert.deepEqual(detector.pair(sample, { course, learnedHint, translationHint }), { learned, translation }, name);
    }
});

test("field roles and inert text follow the shared cases", () => {
    const f = JSON.parse(fixture("mapping.json"));
    assert.deepEqual(suggestMapping(f.fields), f.mapping);
    for (const {fields,rows,...roles} of [...f.roleCases,...JSON.parse(fixture("german-review.json")).roleCases]) assert.deepEqual(suggestMapping(fields,rows[0],rows),roles);
    for (const row of f.clean) assert.equal(cleanField(row.input, row.html), row.expected);
    for (const { raw, filtered, word } of f.mappingCases) {
        const type = { id: "A", name: "A", fields: ["word", "meaning"] };
        const source = listSource({ html: true, types: { A: type }, readingFields: { A: new Set(filtered ? ["word"] : []) },
            notes: [{ notetypeId: "A", fields: [raw, "meaning"], sections: [] }] });
        const counts = [];
        const preview = mapNotes(source,{}, {},(done,total) => counts.push([done,total]));
        assert.deepEqual(counts,[[1,1]]);
        assert.equal(preview.cards[0]?.word ?? null, word);
        assert.equal(preview.skipped.cloze, word === null ? 1 : 0);
    }
    assert.throws(() => cleanField("語".repeat(22000), false), /limit/);
});

test("mapping determines learned and translation languages independently", async () => {
    const { AnkiLanguages, Sample, Hints } = await import("../v222/anki/anki-language.js");
    const detector = new AnkiLanguages(JSON.parse(readFileSync(new URL("../../app/app/src/main/assets/anki-languages.json", import.meta.url))));
    // The review's guess: one pass feeds the sample and the field hints.
    const forType = (source, mapping = suggestType(source, source.types.Text), section) => {
        const sample = new Sample(), hints = new Hints(source, { Text: mapping });
        const select = n => section === undefined || n.sections.some(s => s.id === section) ? n : null;
        mapNotes(source, { Text: mapping }, {}, null, { select, keep: false, each: (n, card) => {
            hints.add(n);
            if (card) sample.add(card);
        } });
        return detector.pair(sample, { learnedHint: hints.learned, translationHint: hints.translation });
    };
    const source = await readAnki("pair.tsv", fixture("pair.tsv"), { header: true });
    const forward = forType(source, { word: 1, meaning: 0 }), reverse = forType(source, { word: 0, meaning: 1 });
    assert.deepEqual([forward.learned.tag, forward.translation.tag], ["en", "fr"]);
    assert.deepEqual([reverse.learned.tag, reverse.translation.tag], ["fr", "en"]);
    assert.throws(() => new AnkiLanguages({}).guess(notesOf(source).map(n => n.fields[0])), { code: "invalidMapping" });

    const serbian = await readAnki("serbian-dictionary.tsv",fixture("serbian-dictionary.tsv"));
    assert.deepEqual(forType(serbian).learned,{tag:"sr",confidence:"possible"});
    const bilingual = await readAnki("column-hints.tsv", fixture("column-hints.tsv"));
    const section = notesOf(bilingual)[0].sections[0].id;
    for (const filtered of [false, true]) {
        bilingual.readingFields = { Text: new Set(filtered ? ["Front"] : []) };
        const pair = forType(bilingual, undefined, section);
        assert.deepEqual(pair.learned, { tag: "zh", confidence: "possible" });
        assert.deepEqual(pair.translation, { tag: "ru", confidence: "possible" });
    }
    bilingual.hints = { Text: { Front: "ja" } };
    assert.deepEqual(forType(bilingual).learned, { tag: "ja", confidence: "possible" });
});

test("stable source keys and private text survive discovery", async () => {
    const src = await readAnki("stable-ids.apkg", fixture("stable-ids.apkg"), { sqlite });
    const n = notesOf(src).find(n => n.guid === "recija"), id = "9007199254740993";
    assert.equal(n.noteId, id);
    assert.equal(n.notetypeId, id);
    assert.deepEqual(n.sections, [{ id, name: "Original" }]);
    assert.equal(notesOf(src).find(n => n.guid === "reciar").fields[0], "bad\uFFFD");
    assert.equal(notesOf(src).find(n => n.guid === "reciar").sections[0].name, "Reader::Arabic");
    assert.equal(Object.values(src.types).filter(t => t.name === "Vocabulary").length, 2);
    const interior = await readAnki("interior.apkg", fixture("interior.apkg"), { sqlite });
    assert.equal(notesOf(interior).find(n => n.guid === "reciar").fields[0], "COLLATE unicase");
});

test("the public reader forwards text overrides and enforces smaller budgets", async () => {
    const opts = await readAnki("override.txt", fixture("override.txt"), { separator: ";", html: true });
    assert.equal(mapNotes(opts).cards[0].word, "cat");
    assert.equal(notesOf(opts)[0].fields.length, 2);
    assert.deepEqual(mapNotes(opts, { Text: null }).cards, []);
    assert.throws(() => mapNotes(opts, { Text: { word: -1, meaning: 0 } }), /invalidMapping/);
    const emptyGuid = await readAnki("empty-guid.tsv", fixture("empty-guid.tsv"));
    assert.equal(notesOf(emptyGuid)[0].guid, null);
    for (const limits of [{ cards: 0 }, { cleanBytes: 2 }])
        assert.throws(() => mapNotes(opts, {}, limits), /limit/);
    for (const limits of [{ input: 12 }, { collection: 4096 }, { notes: 1 }])
        await assert.rejects(readAnki("modern.apkg", fixture("modern.apkg"), { sqlite, limits }), { message: "limit" });
});

test("mixed vocabulary keeps normal notes and maps meaning and examples ahead of metadata",async () => {
    const name = "mixed-vocabulary.apkg";
    const {cards,skipped} = mapNotes(await readAnki(name,fixture(name),{sqlite}));
    assert.equal(skipped.oversized,2);
    assert.equal(cards.length,3);
    const mesa = cards.find(c => c.word === "mesa");
    assert.deepEqual([mesa.meaning,mesa.example,mesa.exampleTranslation],["桌子","Una [mesa].","一张桌子。"]);
    assert.equal(cards.find(c => c.word === "table").meaning,"桌子");
});

test("manual language tags reject repeated variants and extension singletons",async () => {
    const {canonicalTag,storageTag} = await import("../v222/import-review.js");
    for (const tag of ["de-1901-1901","sl-rozaj-Rozaj","en-a-foo-A-bar"])
        assert.throws(() => canonicalTag(tag),/invalidLanguage/);
    assert.equal(canonicalTag("en-x-foo-foo"),"en-x-foo-foo");
    assert.equal(storageTag("de-1901-1901"),"de-1901-1901");
    const {separate} = await import("../v222/import-review.js");
    assert.equal(separate({direction:"same",partial:true},{learned:"de-1901-1901",translation:"en"},"de","en"),true);
});

test("examples mark the studied word as built-in cards do and escape the deck's own brackets", async () => {
    const {importedExamples} = await import("../v222/repo.js");
    const {cards} = mapNotes(await readAnki("example-marks.tsv", fixture("example-marks.tsv")));
    const want = JSON.parse(fixture("example-marks.json")).cards;
    assert.deepEqual(cards.map(c => c.word), Object.keys(want));
    for (const c of cards)
        assert.deepEqual(importedExamples(c.example, c.exampleTranslation).map(e => [e.text, e.tr]), want[c.word].examples, c.word);
    // The escaped brackets show as they are; only the mark is highlighted.
    const reka = want.reka.examples[0][0];
    assert.deepEqual(markedParts(reka), [["Reka", true], [" [1] teče \\ brzo.", false]]);
    assert.equal(plainExample(reka), "Reka [1] teče \\ brzo.");
    // Furigana in brackets stays text; the word before it is no whole word inside a Japanese line.
    assert.deepEqual(markedParts(want["移行"].examples[1][0]), [["システムの移行[いこう]。", false]]);
    // Built-in examples read as before: an unclosed bracket is text.
    assert.deepEqual(markedParts("[Ja] sam [tu"), [["Ja", true], [" sam [tu", false]]);
    assert.deepEqual(markedParts("a]b [c[d] e"), [["a]b ", false], ["c[d", true], [" e", false]]);
    // A text deck without HTML marks only its starred words; a translation keeps its marks as text.
    const note = Buffer.from("molim\tplease\t<b>Hvala</b> *molim*\t*please*\n");
    const map = { Text: { word: 0, meaning: 1, example: 2, exampleTranslation: 3 } };
    const [text] = mapNotes(await readAnki("marks.tsv", note, {html: false}), map).cards;
    assert.deepEqual([text.example, text.exampleTranslation], ["<b>Hvala</b> [molim]", "*please*"]);
});

test("a report keeps the note as the deck holds it, without control characters, its start and end when long", () => {
    assert.equal(rawNote(["Front", "Back"], ["zar\u001f", "<b>surely</b>\n\u0001x"]), "Front: zar\nBack: <b>surely</b>\nx");
    assert.equal(rawNote(["Front"], ["a", "b"]), "Front: a\n2: b");
    const long = rawNote(["Back"], ["<pre>gloss</pre>" + "w".repeat(40000) + "<ol><li>*Zar* ne?</li></ol>"]);
    assert.equal(long.length, rawLimit);
    assert.ok(long.startsWith("Back: <pre>gloss</pre>") && long.endsWith("<ol><li>*Zar* ne?</li></ol>") && long.includes("w\n\u2026\nw"));
    // No half of a surrogate pair at either cut.
    const emoji = rawNote(["F"], ["x".repeat(12284) + "\u{1F600}".repeat(4000)]);
    assert.ok(emoji.length <= rawLimit && !/[\ud800-\udbff](?![\udc00-\udfff])|(?<![\ud800-\udbff])[\udc00-\udfff]/.test(emoji));
});

test("a deck's own U+0001 marks no structure of a meaning", async () => {
    const want = JSON.parse(fixture("control-mark.json"));
    const {cards, skipped} = mapNotes(await readAnki("control-mark.tsv", fixture("control-mark.tsv")));
    assert.deepEqual(Object.fromEntries(cards.map(c => [c.word, c.meaning])), want.cards);
    assert.equal(skipped.emptyRequired, want.emptyRequired);
});

test("a Wiktionary dictionary export keeps its glosses as senses and its usage lines as examples", async () => {
    const {importedExamples} = await import("../v222/repo.js");
    // The second deck hides markup in comments and hidden elements; none of it may count. The
    // third marks its examples badly: no mark may spill into the next example.
    for (const name of ["serbian-wiktionary", "dictionary-hidden", "dictionary-marks"]) {
        const {cards} = mapNotes(await readAnki(name + ".tsv", fixture(name + ".tsv")));
        const want = JSON.parse(fixture(name + ".json")).cards;
        assert.deepEqual(cards.map(c => c.word), Object.keys(want));
        for (const c of cards) {
            assert.equal(c.meaning, want[c.word].stored, c.word);
            assert.deepEqual(importedSenses(c.meaning), want[c.word].meaning.map(s => ({label: "", note: "", ...s})), c.word);
            assert.deepEqual(importedExamples(c.example, c.exampleTranslation).map(e => [e.text, e.tr]), want[c.word].examples, c.word);
        }
    }
    const [vrel] = mapNotes(await readAnki("serbian-wiktionary.tsv", fixture("serbian-wiktionary.tsv"))).cards;
    assert.equal(senseLine(vrel.meaning), "surely?, isn't that so; truly; lantern");
    // The translation guess reads the glosses, not the Serbian notes.
    const {Sample} = await import("../v222/anki/anki-language.js");
    const sample = new Sample();
    sample.add(vrel);
    assert.deepEqual(sample.meanings, ["surely?, isn't that so\ntruly\nlantern"]);
    // Without the reader's marks a part of speech or a Cyrillic line is a sense like any other.
    const [plainDeck] = mapNotes(await readAnki("serbian-dictionary.tsv", fixture("serbian-dictionary.tsv"))).cards;
    assert.deepEqual(importedSenses(plainDeck.meaning), ["water", "noun", "liquid", "вода"].map(text => ({text, label: "", note: ""})));
    assert.deepEqual(importedExamples("one\ntwo", "a single translation"), [{text:"one\ntwo", tr:"a single translation"}]);
    assert.equal(mapNotes({...await readAnki("serbian-wiktionary.tsv", fixture("serbian-wiktionary.tsv")), html:false}).cards[0].example, undefined);
    const code = "Loop: <pre>for <b>x</b> in items</pre> runs once per item";
    const [plain] = mapNotes(await readAnki("code.tsv", Buffer.from("#html:true\nloop\t" + code + "\n"))).cards;
    assert.deepEqual([plain.meaning, plain.example], [cleanField(code, true), undefined]);
    // A rule and bold code in <pre> make no dictionary export without an underlined headword.
    const ruled = "What prints?<hr><pre>for x in xs:\n    <b>print</b>(x)</pre>";
    const [quiz] = mapNotes(await readAnki("code.tsv", Buffer.from("#html:true\nquiz\t\"" + ruled + "\"\n"))).cards;
    assert.deepEqual([quiz.meaning, quiz.example], [cleanField(ruled, true), undefined]);
});
