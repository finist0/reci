// The exercises over a word list; node --test web/tests/school-exercises.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const E = await import("../v226/school-exercises.js");
const Snake = await import("../v226/letter-snake.js");
const { fold } = await import("../v226/search.js");
const fx = JSON.parse(readFileSync(new URL("../../tests/school-exercises.json", import.meta.url)));

test("the numbers of a seed are the same on every platform", () => {
    for (const [seed, values] of [[0, fx.random.seed0], [7, fx.random.seed7]]) {
        const next = E.random(seed);
        assert.deepEqual(values.map(() => next(fx.random.n)), values);
    }
});

test("a word or a phrase parts into the cells of a grid, Serbian digraphs in one cell", () => {
    for (const [word, lang, cells] of fx.letters) assert.deepEqual(E.letters(word, lang), cells, word);
});

test("the field grows with the word and lies where the screen is low", () => {
    for (const {high, longest, fields} of fx.fields) {
        assert.equal(E.longestWord(high), longest);
        for (const [n, cols, rows] of fields) assert.deepEqual(E.fieldFor(n, high), cols ? {cols, rows} : null, `${n} cells, ${high} rows`);
    }
});

test("a phrase is drawn with its spaces, in the field the screen has room for", () => {
    for (const {word, lang, high, seed, question} of fx.snakes) {
        const deck = E.deckOf([{key:"k", word, meanings:["x"], example:"", exampleTr:""}], lang, E.poolOf([], lang, "ru"));
        assert.deepEqual(E.pass(deck, "snake", seed, undefined, high).next(), question, word);
        assert.equal(question.cells.filter(c => c === " " || c === "-").length, question.letters.filter(c => c === " " || c === "-").length, `${word}: no wrong space`);
    }
});

test("misspellings follow the slips of the language, then swaps, drops and doubles", () => {
    for (const [word, lang, list] of fx.misspellings) assert.deepEqual([...E.misspellings(word, lang)], list, word);
});

const deckOf = set => E.deckOf(set.rows, set.lang, E.poolOf(set.pool, set.lang, set.translation));
function questions(deck, type, seed, only) {
    const pass = E.pass(deck, type, seed, only);
    return {items:Array.from({length:pass.total}, () => pass.next()), skipped:deck.rows.length - pass.total};
}

test("a sense is compared by its parts without remarks", () => {
    for (const [text, lang, parts] of fx.parts) assert.deepEqual(E.senseParts(text, lang), parts, text);
});

test("a seed makes the same questions as the fixture", () => {
    for (const set of fx.sets) for (const {seed, exercises} of set.seeds) for (const type of E.TYPES)
        assert.deepEqual(questions(deckOf(set), type, seed), exercises[type], `${set.lang} ${seed} ${type}`);
});

test("the mistakes are asked again without the other words", () => {
    const deck = deckOf(fx.sets[0]), only = new Set(["кућа", "џеп"]);
    for (const type of E.TYPES) assert.deepEqual(questions(deck, type, 5, only).items.map(q => q.key).sort(), ["кућа", "џеп"], type);
});

function noSynonym(q, row, senses, translation) {
    const own = new Set(row.meanings.flatMap(m => E.senseParts(m, translation)));
    q.options.forEach((o, i) => {
        if (i !== q.answer) assert.ok(![...senses(o)].some(p => own.has(p)), `${q.type} ${q.key}: ${o} would be right too`);
    });
}

// What must hold whatever the seed.
test("every question has one right option, all options told apart, and a walkable snake", () => {
    for (const set of fx.sets) {
        const deck = deckOf(set), known = new Set(deck.pool.byKey.keys());
        // What a word means, over all its cards in the list and the dictionary.
        const meant = new Map(), learn = (word, meanings) => {
            const key = fold(word, set.lang);
            meant.set(key, new Set([...meant.get(key) ?? [], ...meanings.flatMap(m => E.senseParts(m, set.translation))]));
        };
        for (const [word, meanings] of set.pool) learn(word, meanings);
        for (const r of set.rows) {
            learn(r.word, r.meanings);
            const form = r.example.match(/(?<!\\)\[(.*?)(?<!\\)\]/)?.[1];
            if (form && fold(form, set.lang) !== fold(r.word, set.lang)) learn(form, r.meanings);
        }
        const senses = word => meant.get(fold(word, set.lang));
        const rows = new Map(set.rows.map(r => [r.key, r]));
        for (let seed = 1; seed <= 200; seed++) for (const type of E.TYPES) {
            const {items, skipped} = questions(deck, type, seed);
            assert.equal(items.length + skipped, set.rows.length);
            assert.equal(new Set(items.map(q => q.key)).size, items.length, "a row is asked once");
            for (const q of items) {
                const row = rows.get(q.key);
                if (type === "snake") {
                    assert.equal(q.cells.length, q.cols * q.rows);
                    assert.equal(q.path[0], q.start);
                    assert.equal(new Set(q.path).size, q.path.length);
                    assert.deepEqual(q.path.map(c => q.cells[c]), q.letters);
                    let s = Snake.fromField(q, set.lang);
                    for (const cell of q.path) [s] = Snake.lift(s, Snake.pressCell(s, cell));
                    assert.ok(Snake.done(s) && !s.slips.length, `${q.key} ${seed}`);
                    continue;
                }
                assert.ok(q.options.length >= 2 && q.options.length <= 4);
                const keys = q.options.map(o => type === "meaning" ? o.toLowerCase() : fold(o, set.lang));
                assert.equal(new Set(keys).size, q.options.length, `${type} ${q.key} ${seed}: ${q.options}`);
                const right = q.options[q.answer];
                if (type === "meaning") {
                    assert.ok(row.meanings.includes(right));
                    const own = senses(row.word);
                    assert.ok(q.options.every((o, i) => i === q.answer || !E.senseParts(o, set.translation).some(p => own.has(p))), `${q.key} ${seed}: ${q.options}`);
                } else if (type === "word") {
                    assert.equal(right, row.word);
                    noSynonym(q, row, senses, set.translation);
                } else if (type === "spelling") {
                    assert.equal(right, row.word);
                    assert.equal(q.options.length, 4);
                    assert.ok(q.options.every((o, i) => i === q.answer || !known.has(fold(o, set.lang))), "a real word is no misspelling");
                } else {
                    assert.equal(q.options.length, 4);
                    assert.ok(q.translation, "the translation tells which of the fitting words is meant");
                    noSynonym(q, row, senses, set.translation);
                    assert.equal(q.sentence.toLowerCase().replace(right.toLowerCase(), "…"), q.prompt.toLowerCase());
                }
            }
        }
    }
});

test("a later sense of a word is asked too", () => {
    const set = fx.sets[0], molim = set.rows.find(r => r.key === "молим"), asked = new Set();
    for (let seed = 1; seed <= 100; seed++) {
        const q = questions(deckOf(set), "meaning", seed).items.find(x => x.key === "молим");
        asked.add(q.options[q.answer]);
    }
    assert.deepEqual([...asked].sort(), [...molim.meanings].sort());
});

// A deck of made-up words, each with an example; meanings gives the senses of the word i of n.
function largeDeck(n, meanings) {
    const syllables = ["ba", "ce", "di", "fo", "gu", "ka", "le", "mi", "no", "pu"];
    const name = i => [...String(i).padStart(5, "0")].map(d => syllables[d]).join("");
    return Array.from({length:n}, (_, i) => ({key:"k" + i, word:name(i), meanings:meanings(i, n),
        example:`Ovo je [${name(i)}a] ovde.`, exampleTr:"Это " + i}));
}

const ownSense = i => ["смысл " + i, "значение " + i];

// The steps a piece of work takes, seen in the calls it makes to strings, lists, sets and maps; a
// set made of a list adds its items one by one.
function steps(work) {
    const spied = [[String.prototype, "toLowerCase"], [String.prototype, "normalize"], [String.prototype, Symbol.iterator], [String.prototype, "slice"],
        [Set.prototype, "has"], [Set.prototype, "add"], [Map.prototype, "get"], [Map.prototype, "has"], [Array.prototype, "push"], [Array.prototype, "flat"], [Array.prototype, "findIndex"]];
    const real = spied.map(([proto, name]) => proto[name]);
    let count = 0;
    spied.forEach(([proto, name], i) => { proto[name] = function (...args) {
        const result = Reflect.apply(real[i], this, args);
        count += name === "flat" ? result.length : name === "findIndex" ? (result < 0 ? this.length : result + 1) : 1;
        return result;
    }; });
    try { work(); } finally { spied.forEach(([proto, name], i) => { proto[name] = real[i]; }); }
    return count;
}

test("the list of exercises of a large deck takes work in step with its size", () => {
    const pool = E.poolOf(fx.sets[0].pool, "sr", "ru");
    const decks = {
        "a sense of its own":ownSense,
        // The part of speech was taken for the translation.
        "one sense for all":() => ["сущ."],
        // The grammar stands with the translation, the nouns first.
        "a few senses for most":(i, n) => [`смысл ${i}, ${i < 0.9 * n ? "сущ., м. р." : "глагол, несов."}`],
    };
    for (const [name, meanings] of Object.entries(decks)) {
        const none = name === "one sense for all" ? ["meaning", "word", "blank"] : [];
        const open = n => steps(() => {
            const deck = E.deckOf(largeDeck(n, meanings), "sr", pool);
            for (const type of E.TYPES) assert.equal(E.asked(deck, type).length, none.includes(type) ? 0 : n, `${name}: ${type}`);
        });
        const small = open(500), large = open(4000);
        assert.ok(large < 9 * small, `${name}: ${small} steps for 500 cards, ${large} for 4000`);
    }
});

test("a question of a large deck is made when it is asked", () => {
    const deck = E.deckOf(largeDeck(4000, ownSense), "sr", E.poolOf([], "sr", "ru"));
    for (const type of E.TYPES) {
        const pass = E.pass(deck, type, 3);
        assert.equal(pass.total, 4000);
        const taken = steps(() => { for (let i = 0; i < 10; i++) pass.next(); });
        assert.ok(taken < 10 * 4000, `${type}: ${taken} steps for ten questions`);
    }
});
