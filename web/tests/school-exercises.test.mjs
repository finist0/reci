// The exercises over a word list; node --test web/tests/school-exercises.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const E = await import("../v216/school-exercises.js");
const { fold } = await import("../v216/search.js");
const fx = JSON.parse(readFileSync(new URL("../../tests/school-exercises.json", import.meta.url)));

test("the numbers of a seed are the same on every platform", () => {
    for (const [seed, values] of [[0, fx.random.seed0], [7, fx.random.seed7]]) {
        const next = E.random(seed);
        assert.deepEqual(values.map(() => next(fx.random.n)), values);
    }
});

test("a word parts into the cells of a grid, Serbian digraphs in one cell", () => {
    for (const [word, lang, cells] of fx.letters) assert.deepEqual(E.letters(word, lang), cells, word);
});

test("misspellings follow the slips of the language, then swaps, drops and doubles", () => {
    for (const [word, lang, list] of fx.misspellings) assert.deepEqual(E.misspellings(word, lang), list, word);
});

test("a seed makes the same questions as the fixture", () => {
    for (const set of fx.sets) for (const {seed, exercises} of set.seeds) for (const type of E.TYPES)
        assert.deepEqual(E.questions(type, set.rows, set.lang, seed, E.poolOf(set.pool, set.lang)), exercises[type], `${set.lang} ${seed} ${type}`);
});

// What must hold whatever the seed.
test("every question has one right option, all options told apart, and a walkable snake", () => {
    for (const set of fx.sets) {
        const pool = E.poolOf(set.pool, set.lang), known = new Set(pool.map(p => p[1]));
        const rows = new Map(set.rows.map(r => [r.key, r]));
        for (let seed = 1; seed <= 200; seed++) for (const type of E.TYPES) {
            const {items, skipped} = E.questions(type, set.rows, set.lang, seed, pool);
            assert.equal(items.length + skipped, set.rows.length);
            assert.equal(new Set(items.map(q => q.key)).size, items.length, "a row is asked once");
            for (const q of items) {
                const row = rows.get(q.key);
                if (type === "snake") {
                    assert.equal(q.cells.length, q.size * q.size);
                    assert.equal(q.path[0], q.start);
                    assert.equal(new Set(q.path).size, q.path.length);
                    assert.deepEqual(q.path.map(c => q.cells[c]), q.letters);
                    const chosen = [];
                    for (const cell of q.path) {
                        assert.ok(E.snakeStep(q, chosen, cell), `${q.key} ${seed}`);
                        chosen.push(cell);
                    }
                    assert.equal(E.snakeStep(q, chosen, q.path[0]), false, "a cell is taken once");
                    continue;
                }
                assert.ok(q.options.length >= 2 && q.options.length <= 4);
                const keys = q.options.map(o => type === "meaning" ? o.toLowerCase() : fold(o, set.lang));
                assert.equal(new Set(keys).size, q.options.length, `${type} ${q.key} ${seed}: ${q.options}`);
                const right = q.options[q.answer];
                if (type === "meaning") {
                    assert.ok(row.meanings.includes(right));
                    const own = new Set(row.meanings.map(m => m.toLowerCase()));
                    assert.ok(q.options.every((o, i) => i === q.answer || !own.has(o.toLowerCase())));
                } else if (type === "word") {
                    assert.equal(right, row.word);
                    const own = new Set(row.meanings.map(m => m.toLowerCase()));
                    for (const o of q.options) if (o !== right)
                        assert.ok(!set.rows.find(r => r.word === o).meanings.some(m => own.has(m.toLowerCase())), "no synonym as a wrong option");
                } else if (type === "spelling") {
                    assert.equal(right, row.word);
                    assert.equal(q.options.length, 4);
                    assert.ok(q.options.every((o, i) => i === q.answer || !known.has(fold(o, set.lang))), "a real word is no misspelling");
                } else {
                    assert.equal(q.options.length, 4);
                    assert.equal(q.sentence.toLowerCase().replace(right.toLowerCase(), "…"), q.prompt.toLowerCase());
                }
            }
        }
    }
});

test("a later sense of a word is asked too", () => {
    const set = fx.sets[0], molim = set.rows.find(r => r.key === "молим"), asked = new Set();
    for (let seed = 1; seed <= 100; seed++) {
        const q = E.questions("meaning", set.rows, set.lang, seed, E.poolOf(set.pool, set.lang)).items.find(x => x.key === "молим");
        asked.add(q.options[q.answer]);
    }
    assert.deepEqual([...asked].sort(), [...molim.meanings].sort());
});

test("a snake takes any path through the right letters, not only the one it was made with", () => {
    const q = {size:3, cells:["о", "к", "о", "к", "о", "x", "x", "x", "x"], start:0, letters:["о", "к", "о"]};
    assert.ok(E.snakeStep(q, [], 0));
    assert.equal(E.snakeStep(q, [], 2), false, "the marked cell first");
    assert.ok(E.snakeStep(q, [0], 3));
    assert.ok(E.snakeStep(q, [0, 3], 4));
    assert.equal(E.snakeStep(q, [0, 1], 3), false, "a diagonal is no neighbour");
    assert.equal(E.snakeStep(q, [0, 1], 5), false, "a wrong letter");
});
