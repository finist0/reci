// The languages the menus of "My decks" offer and the search in them (v225/languages.js).

import { test } from "node:test";
import assert from "node:assert/strict";
import { findLanguages, languageNames, nameOf } from "../v225/languages.js";
import { canonicalTag } from "../v225/import-review.js";

const LOCALES = ["ru", "en", "sr", "sr-Latn"];
const find = (query, locale = "ru") => findLanguages(languageNames(locale), query, locale);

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

test("a language is found by its name, its own name and its code", () => {
    assert.equal(find("древнегр")[0], "grc");
    assert.equal(find("НЕМЕЦ")[0], "de");
    assert.equal(find("deutsch")[0], "de");
    assert.equal(find(" grc ")[0], "grc");
    assert.equal(find("греч").includes("grc"), true, "inside the name");
    assert.equal(find("de")[0], "de", "the code before the names");
    assert.deepEqual(find("ъъъ"), []);
});

test("marks over the letters do not count", () => {
    assert.equal(find("francais")[0], "fr");
    assert.equal(find("français")[0], "fr");
    assert.equal(find("кёльн")[0], "ksh");
    assert.equal(find("кельн")[0], "ksh");
});

test("in Serbian both scripts find a language, whichever the names are in", () => {
    for (const locale of ["sr", "sr-Latn"]) for (const query of ["немач", "nemač", "nemac"]) assert.ok(find(query, locale).includes("de"), `${locale} ${query}`);
});
