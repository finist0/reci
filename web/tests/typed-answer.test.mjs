// The check of a typed word over the fixture all three ports run; node --test web/tests/typed-answer.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const A = await import("../v225/typed-answer.js");
const fx = JSON.parse(readFileSync(new URL("../../tests/typed-answer.json", import.meta.url), "utf-8"));

test("a typed word is checked against the word of the card", () => {
    for (const [lang, answer, typed, kind, hint, diff] of fx.check) {
        const v = A.check(typed, answer, lang);
        const what = `${lang} ${answer} <- ${typed}`;
        assert.deepEqual([v.kind, v.hint], [kind, hint], what);
        if (diff) assert.deepEqual(v.diff, diff, what);
    }
});

test("the word of another card with the same translation is not a mistake", () => {
    const { cards, of, check } = fx.synonyms;
    const others = key => A.synonyms(cards.find(c => c.key === key), cards);
    for (const [key, words] of of) assert.deepEqual(others(key), words, key);
    for (const [key, typed, kind, hint] of check) {
        const v = A.check(typed, key, "sr", () => others(key));
        assert.deepEqual([v.kind, v.hint], [kind, hint], `${key} <- ${typed}`);
        if (hint === A.SYNONYM) assert.deepEqual(v.diff, []);
    }
});

test("a near miss leaves the answer to the user", () => {
    for (const [kind, knows] of fx.knows) assert.equal(A.knows(kind), knows, kind);
});

test("only words of three words at most are typed", () => {
    for (const [lang, answer, pos, yes] of fx.typeable) assert.equal(A.typeable(answer, pos, lang), yes, answer);
});

test("the tiles build one way to write the answer, after its article", () => {
    for (const [lang, answer, given, text] of fx.whole) assert.deepEqual(A.whole(answer, lang), { given, text }, answer);
});
