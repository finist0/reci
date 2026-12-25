// The languages the menus of "My decks" offer (v225/languages.js).

import { test } from "node:test";
import assert from "node:assert/strict";
import { languageNames, nameOf } from "../v225/languages.js";
import { canonicalTag } from "../v225/import-review.js";

const LOCALES = ["ru", "en", "sr", "sr-Latn"];

test("every code is one the library keeps, and none stands for another", () => {
    const tags = languageNames("en").map(([tag]) => tag);
    assert.equal(new Set(tags).size, tags.length);
    for (const tag of tags) assert.deepEqual([canonicalTag(tag), Intl.getCanonicalLocales(tag)[0]], [tag, tag]);
});

test("the languages go by their names, each name once, in every language of the interface", () => {
    for (const locale of LOCALES) {
        const all = languageNames(locale), tags = all.map(([tag]) => tag), names = all.map(([, name]) => name);
        for (const tag of ["sr", "ru", "de", "cu", "ab", "grc", "yue", "haw", "fil", "arz"]) assert.ok(tags.includes(tag), `${locale}: ${tag}`);
        assert.equal(new Set(names).size, names.length, locale);
        assert.deepEqual(names, [...names].sort(new Intl.Collator(locale).compare), locale);
        assert.ok(names.every(Boolean), locale);
    }
});

test("a language has its name also where the browser has none", t => {
    t.mock.method(Intl, "DisplayNames", function () { throw new RangeError("no data"); });
    assert.deepEqual(LOCALES.map(l => nameOf("grc", l)), ["древнегреческий", "Ancient Greek", "старогрчки", "starogrčki"]);
    assert.equal(nameOf("fr", "fr"), "français");
    // Without a Russian name the English one stands in.
    assert.equal(nameOf("arz", "ru"), "Egyptian Arabic");
    assert.equal(nameOf("x-own", "ru"), "x-own");
});

test("a tag with a country keeps the name the browser gives it", () => {
    assert.equal(nameOf("pt-BR", "en"), "Brazilian Portuguese");
});
