import test from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {mapNotes, importedSenses, markedParts} from "../v223/anki/anki-text.js";
import {readAnki} from "../v223/anki/anki-reader.js";
import {items} from "../v223/search.js";

// Texts a stranger's deck may hold, long runs of one thing above all, as pairs of a string and how
// often it stands there. HostileDeckChecks.kt and HostileDeckTests.swift read the same ones.
const fixture = JSON.parse(readFileSync(new URL("../../tests/anki/hostile.json", import.meta.url), "utf8"));
const long = runs => runs.map(([s, n]) => s.repeat(n)).join("");
// Far over what these texts take in linear time, far under what they took before.
const within = (seconds, work) => {
    const start = performance.now();
    work();
    assert.ok(performance.now() - start < seconds * 1000, "took " + Math.round(performance.now() - start) + " ms");
};
const same = (got, want, of) => assert.ok(got === want, of + ": " + JSON.stringify(got.slice(0, 200)));

test("a saved meaning with a long run of spaces does not hold the start of the app", () => within(10, () => {
    for (const {text, senses} of fixture.stored) {
        const got = importedSenses(long(text)), of = JSON.stringify(text);
        assert.equal(got.length, senses.length, of);
        senses.forEach((want, i) => same(got[i].text, long(want), of));
    }
}));

test("the brackets of a saved example are read once", () => within(10, () => {
    for (const {text, parts, count} of fixture.marked) {
        const got = markedParts(long(text));
        assert.equal(got.length, count);
        parts.forEach(([want, marked], i) => { same(got[i][0], long(want), JSON.stringify(text)); assert.equal(got[i][1], marked); });
    }
}));

test("the search takes the headwords of a long translation", () => within(10, () => {
    for (const {text, items: want} of fixture.items) assert.deepEqual(items(long(text)), want.map(long));
}));

const noteOf = (...fields) => ({html: true, types: {t: {id: "t", name: "t", fields: ["Word", "Meaning", "Example", "Note"]}}, summary: {size: 1},
    scan: each => each({guid: "g", noteId: "1", notetypeId: "t", fields, sections: []})});
const mapping = {t: {word: 0, meaning: 1, example: 2, note: 3}};

test("a field of one repeated thing is converted at once", () => within(20, () => {
    for (const {text, ...want} of fixture.fields) {
        const s = long(text), [card] = mapNotes(noteOf("w", s, s, s), mapping).cards;
        for (const role of ["meaning", "example", "note"]) same(card[role], long(want[role]), role + " of " + JSON.stringify(text));
    }
}));

test("names that would fill the disk with the notes kept for a report are refused", async () => {
    // Two note types, each of them far below the limit alone.
    const deck = rows => new TextEncoder().encode("#separator:tab\n#notetype column:3\n#columns:w\t" + "n".repeat(65000) + "\tt\n" + "a\tb\tA\na\tb\tB\n".repeat(rows / 2));
    assert.equal((await readAnki("a.txt", deck(4000))).summary.size, 4000);
    await assert.rejects(readAnki("a.txt", deck(4200)), {code: "limit"});
});
