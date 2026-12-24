// The word of a card drawn through a field of letters;
// node --test web/tests/letter-snake.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const S = await import("../v219/letter-snake.js");
const L = await import("../v219/letter-tiles.js");
const A = await import("../v219/typed-answer.js");

const read = path => JSON.parse(readFileSync(new URL(path, import.meta.url), "utf-8"));
const fx = read("../../tests/letter-snake.json"), pools = read("../../tests/letter-tiles.json").decks;
const ASSETS = "../../app/app/src/main/assets/";
const decks = read(ASSETS + "decks.json");

const begin = ({ seed, deck, ...o }) => S.start(deck ? { ...o, pool: pools[deck].map(([word]) => word) } : o, seed);
const middle = (s, c) => [c % s.cols + 0.5, Math.floor(c / s.cols) + 0.5];
const drag = (s, points) => points.slice(1).reduce((line, p) => S.follow(s, line, ...p), S.press(s, ...points[0]));
const tap = (s, cell) => S.lift(s, S.pressCell(s, cell));
const beside = (s, a, b) => Math.abs(a % s.cols - b % s.cols) + Math.abs(Math.floor(a / s.cols) - Math.floor(b / s.cols)) === 1;

// A field given by hand: the word is found by the letters from the marked cell on.
const field = (word, cols, rows, cells, start = 0) => ({ ...S.fromField({ letters: [...word], cells: [...cells], size: cols, path: [], start }, "sr"), rows });

test("a seed and the strokes give the same field and the same line", () => {
    for (const c of fx.cases) {
        let s = begin(c.start);
        if (c.none) {
            assert.equal(s, null, c.start.answer);
            continue;
        }
        assert.deepEqual([s.cols, s.rows, s.cells, s.laid], [c.cols, c.rows, c.cells, c.laid], c.start.answer);
        for (const [points, line, how, kept, built] of c.strokes) {
            const drawn = drag(s, points), [next, was] = S.lift(s, drawn);
            assert.deepEqual([drawn.trail, was, next.trail, S.built(next)], [line, how, kept, built], c.start.answer);
            s = next;
        }
        assert.ok(S.done(s), c.start.answer);
        const v = S.verdict(s);
        assert.deepEqual([v.kind, v.hint, v.diff], c.verdict, c.start.answer);
    }
});

for (const d of decks) {
    test(`the words of the deck ${d.id} lie in their fields`, () => {
        const words = read(ASSETS + d.words).filter(w => A.typeable(w.cyr, w.pos, d.target));
        const pool = words.filter((_, i) => i % 40 === 0).map(w => w.cyr);
        // Every seventh, or the test would take minutes.
        words.filter((_, i) => i % 7 === 0).forEach((w, i) => {
            const rows = [5, 4, 3][i % 3], o = { answer: w.cyr, lang: d.target, native: d.native, meanings: w.meanings, latin: d.target === "sr" && i % 2 === 1, pool, rows };
            let s = S.start(o, L.seedOf(w.key));
            if (!s) return void assert.ok(w.cyr.replace(/[^\p{L}]/gu, "").length < 4 || rows === 3, w.cyr);
            assert.ok(s.cols <= 5 && s.rows <= rows && s.cells.length === s.cols * s.rows && s.cells.every(Boolean), w.cyr);
            assert.ok(s.cells.length - s.laid.length >= 4, `${w.cyr}: wrong letters`);
            for (const [k, c] of s.laid.entries()) if (k) assert.ok(beside(s, c, s.laid[k - 1]), w.cyr);
            assert.equal(s.first, s.laid[0], w.cyr);
            // No wrong cell goes on with the word, so a line of right letters is never led away.
            const at = k => (k ? s.ends[k - 1] : 0);
            s.cells.forEach((text, c) => {
                if (s.laid.includes(c)) return;
                s.laid.forEach((p, k) => k + 1 < s.laid.length && beside(s, p, c) && assert.equal(L.fits({ ...s, at: at(k + 1) }, text), false, `${w.cyr}: ${text}`));
            });
            const line = drag(s, s.laid.map(c => middle(s, c)));
            assert.deepEqual(line.trail, s.laid, w.cyr);
            [s] = S.lift(s, line);
            assert.ok(S.done(s) && S.verdict(s).kind === A.RIGHT, w.cyr);
            assert.equal(A.check(S.built(s), w.cyr, d.target).kind, A.RIGHT, `${w.cyr} -> ${S.built(s)}`);
        });
    });
}

test("words with nothing to lay out get no field", () => {
    // With its first letter given, a word of three leaves nothing to look for.
    assert.equal(S.start({ answer: "сат", lang: "sr" }, 1), null);
    assert.equal(S.start({ answer: "ねこ", lang: "ja", pool: ["ねこ", "みず"] }, 1), null);
    assert.equal(S.start({ answer: "достопримечательность", lang: "ru", rows: 3, longest: 1 }, 1), null);
});

test("lj, nj and dž take one cell", () => {
    const s = S.start({ answer: "љубав", lang: "sr", latin: true }, 3);
    assert.deepEqual(s.laid.map(c => s.cells[c]), ["lj", "u", "b", "a", "v"]);
});

test("the right beginning stays, the first wrong letter goes with all after it", () => {
    const base = field("кућа", 3, 3, "хкеоучећа", 1);
    // к у and then о, which is not in the word.
    let [s, how] = S.lift(base, drag(base, [1, 4, 3].map(c => middle(base, c))));
    assert.deepEqual([how, s.trail, S.built(s), s.tried, s.slips], ["wrong", [1, 4], "ку", [3], [{ at: 2, text: "о" }]]);
    assert.equal(A.knows(S.verdict(s).kind), null);
    // The same letter at the same place is one mistake still.
    [s, how] = tap(s, 3);
    assert.deepEqual([how, s.slips.length, s.trail], ["again", 1, [1, 4]]);
    [s, how] = tap(s, 5);
    assert.deepEqual([how, s.slips.length], ["wrong", 2]);
    assert.equal(A.knows(S.verdict(s).kind), false);
    // A line begun elsewhere takes nothing from the beginning found, and is no mistake.
    [s, how] = tap(s, 8);
    assert.deepEqual([how, s.slips.length, s.trail], ["elsewhere", 2, [1, 4]]);
});

test("back over a cell takes the last off, a tap on the last does too, on an earlier one cuts there", () => {
    const base = field("кућа", 3, 3, "куоаћчеха"), at = cells => cells.map(c => middle(base, c));
    assert.deepEqual(drag(base, at([0, 1, 2, 1])).trail, [0, 1]);
    assert.deepEqual(drag(base, at([0, 1, 0])).trail, [0]);
    const [s] = S.lift(base, drag(base, at([0, 1])));
    assert.deepEqual(tap(s, 1)[0].trail, [0]);
    assert.deepEqual(tap(tap(s, 1)[0], 0)[0].trail, []);
    assert.deepEqual(tap(s, 0)[0].trail, [0]);
    assert.equal(tap(s, 0)[0].slips.length, 0);
    // Down on the last cell and on: no cell is lost.
    assert.deepEqual(S.lift(s, drag(s, at([1, 2])))[1], "wrong");
});

test("a finger takes the cells it goes through, not those it only touches", () => {
    const s = field("кућа", 3, 3, "куоачћеха");
    // One long move is all the cells on its way.
    assert.deepEqual(drag(s, [[0.5, 0.5], [2.5, 0.5]]).trail, [0, 1, 2]);
    // Along the edge of the next row.
    assert.deepEqual(drag(s, [[0.5, 0.8], [2.5, 0.8]]).trail, [0, 1, 2]);
    assert.deepEqual(drag(s, [[0.5, 0.5], [0.95, 0.5], [0.95, 1.1], [0.5, 1.5]]).trail, [0, 3]);
    // A corner cut on one side of it takes the cell of that side; straight through the corner none.
    assert.deepEqual(drag(s, [[0.5, 0.5], [1.2, 0.8], [1.5, 1.5]]).trail, [0, 1, 4]);
    assert.deepEqual(drag(s, [[0.5, 0.5], [0.8, 1.2], [1.5, 1.5]]).trail, [0, 3, 4]);
    assert.deepEqual(drag(s, [[0.5, 0.5], [1.5, 1.5]]).trail, [0]);
    // Out of the field and back into a neighbour.
    assert.deepEqual(drag(s, [[0.5, 0.5], [0.5, -2], [1.5, -2], [1.5, 0.5]]).trail, [0, 1]);
    assert.equal(S.press(s, -0.1, 1), null);
    // A cell is taken once.
    assert.deepEqual(drag(s, [0, 1, 4, 3, 0].map(c => middle(s, c))).trail, [0, 1, 4, 3]);
});

test("a right beginning that leads nowhere is no trap", () => {
    // м, а and the wrong м: no а beside it is left, so no letter there can be a mistake.
    let s = field("мама", 3, 3, "имаатмсми", 1), how;
    [s, how] = S.lift(s, drag(s, [1, 2, 5, 8].map(c => middle(s, c))));
    assert.deepEqual([how, s.trail, s.slips], ["again", [1, 2, 5], []]);
    // The last letter off, the same field goes on counting.
    [s] = tap(s, 5);
    assert.deepEqual([s.trail, S.built(s)], [[1, 2], "ма"]);
});

test("any way through the right letters is the word", () => {
    const s = field("око", 3, 3, "окоокохха", 3), [after, how] = S.lift(s, drag(s, [3, 4, 1].map(c => middle(s, c))));
    assert.deepEqual([how, S.done(after)], ["wrong", false]);
    const [right] = S.lift(s, drag(s, [3, 4, 5].map(c => middle(s, c))));
    assert.ok(S.done(right));
    // The word is there before the finger is lifted.
    assert.ok(S.complete(s, [3, 4, 5]) && !S.complete(s, [3, 4]));
});

test("a marked start is the only one", () => {
    const s = field("око", 3, 3, "окоокхххх");
    assert.deepEqual(tap(s, 2), [s, "elsewhere"]);
    assert.deepEqual(S.lift(s, drag(s, [2, 1, 0].map(c => middle(s, c)))), [s, "elsewhere"]);
    assert.equal(tap(s, 0)[1], "right");
});

test("the word of another card with this translation is no mistake", () => {
    const s = { ...field("кућа", 3, 3, "кућосаеха"), also: [{ flat: "кос", starts: [0, 1, 2, 3] }] };
    assert.deepEqual(S.lift(s, drag(s, [0, 3, 4].map(c => middle(s, c)))), [s, "again"]);
});

test("letters of a keyboard draw the line", () => {
    let s = { ...field("кућа", 3, 3, "куоаћчеах"), laid: [0, 1, 4, 3] };
    assert.equal(S.type(s, "", "а").take, null);
    for (const letter of ["k", "у", "ć", "a"]) {
        const r = S.type(s, "", letter);
        assert.ok(r.take, letter);
        [s] = S.lift(s, r.take);
    }
    assert.ok(S.done(s) && !s.slips.length);
    // A wrong letter beside the line is a mistake, one that is nowhere near is nothing.
    s = { ...field("кућа", 3, 3, "куоаћчеах"), laid: [0, 1, 4, 3] };
    [s] = S.lift(s, S.type(s, "", "к").take);
    assert.equal(S.type(s, "", "е").take, null);
    assert.equal(S.lift(s, S.type(s, "", "а").take)[1], "wrong");
});
