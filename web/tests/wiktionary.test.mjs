// Translations from Wiktionary over saved answers; node --test web/tests/wiktionary.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const W = await import("../v217/wiktionary.js");
const fx = JSON.parse(readFileSync(new URL("../../tests/school-lists-wiktionary.json", import.meta.url)));

test("the English edition gives the senses of the language learned, never a form of another word", () => {
    for (const c of fx.rest) assert.deepEqual(W.parseRest(c.response, c.learned), c.expect, c.title + " " + c.learned);
});

test("the Russian edition gives the numbered senses of the language's section", () => {
    for (const c of fx.wikitext) assert.deepEqual(W.parseWikitext(c.response, c.learned), c.expect, c.title + " " + c.learned);
});

test("a Serbian word in Cyrillic is asked in Latin letters too", () => {
    for (const [word, learned, titles] of fx.titles) assert.deepEqual(W.titles(word, learned), titles, word);
});

test("only the English and Russian editions are asked, for another language than their own", () => {
    for (const [learned, translation, host] of fx.sources) assert.equal(W.source(learned, translation)?.host ?? null, host, learned + "-" + translation);
});

const answer = (status, body) => ({status, ok:status >= 200 && status < 300, json:async () => body});

test("a word missing in one script is asked in the other, and only the words given are sent", async () => {
    const asked = [];
    const kuca = fx.wikitext.find(c => c.title === "kuća").response;
    const missing = fx.wikitext.find(c => c.title === "кућа").response;
    const get = async (url, init) => {
        asked.push(url);
        assert.equal(init.credentials, "omit");
        return answer(200, url.endsWith(encodeURIComponent("кућа")) ? missing : kuca);
    };
    const found = await W.lookUp("кућа", "sr", "ru", undefined, get);
    assert.deepEqual(asked.map(u => new URL(u).searchParams.get("page")), ["кућа", "kuća"]);
    assert.ok(asked.every(u => new URL(u).host === "ru.wiktionary.org"));
    assert.deepEqual(found, {...fx.wikitext.find(c => c.title === "kuća").expect, url:"https://ru.wiktionary.org/wiki/ku%C4%87a"});
});

test("a title the site lacks or cannot have is no failure, a busy site and a broken one are", async () => {
    for (const [learned, translation, status, body, outcome] of fx.failures) {
        let asked = 0;
        const found = W.lookUp("кућа", learned, translation, undefined, async () => { asked++; return answer(status, body); });
        if (outcome === "none") assert.equal(await found, null, `${translation} ${status}`);
        else await assert.rejects(found, {message:outcome}, `${translation} ${status} ${JSON.stringify(body)}`);
        assert.equal(asked, outcome === "none" ? 2 : 1, "a failure stops the lookup, a missing title does not");
    }
});

test("the English edition is asked under both spellings and gives the address of the article", async () => {
    const asked = [];
    assert.equal(await W.lookUp("кућа", "sr", "en", undefined, async url => { asked.push(url); return answer(404, {}); }), null);
    assert.deepEqual(asked, ["https://en.wiktionary.org/api/rest_v1/page/definition/%D0%BA%D1%83%D1%9B%D0%B0",
        "https://en.wiktionary.org/api/rest_v1/page/definition/ku%C4%87a"]);
    await assert.rejects(W.lookUp("kuća", "sr", "en", undefined, async () => { throw TypeError("offline"); }), /network/);
    const kuca = fx.rest.find(c => c.title === "kuća");
    assert.deepEqual(await W.lookUp("kuća", "sr", "en", undefined, async () => answer(200, kuca.response)),
        {...kuca.expect, url:"https://en.wiktionary.org/wiki/ku%C4%87a"});
});

test("a cancelled lookup stops with the cancellation, not as a network failure", async () => {
    const controller = new AbortController();
    controller.abort();
    const get = async (url, init) => { init.signal.throwIfAborted(); };
    await assert.rejects(W.lookUp("kuća", "sr", "en", controller.signal, get), e => e.name === "AbortError");
});
