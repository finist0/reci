// The table of forms of a noun: the way to it from the card, what it shows and where it leads.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";

const DECKS = JSON.parse(readFileSync(new URL("../../../app/app/src/main/assets/decks.json", import.meta.url), "utf-8"));

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, opts) {
    const page = await launch(opts);
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

// The card of a word, found by the search; its row shows it as `shown` (in Latin, say).
async function card(page, word, shown = word) {
    await page.tap('[data-act="search"]');
    await page.type(word);
    await page.tap(".row-word", shown);
    await page.waitFor("document.querySelector('.headword')");
}

async function forms(page, word, shown = word) {
    await card(page, word, shown);
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.forms-table')");
}

// A row of the table: the case name and question, then the singular and the plural.
const row = (page, c) => page.eval(`[...document.querySelectorAll('tr[data-case="${c}"] td')].map(e => e.textContent)`);
const hasRow = (page, c) => page.eval(`!!document.querySelector('tr[data-case="${c}"]')`);
const text = page => page.eval("document.getElementById('app').innerText");

test("a noun's grammar line leads to its own table instead of the topic links", async t => {
    const page = await app(t);
    await card(page, "вожња");
    assert.equal(await page.eval("document.querySelector('.gram .forms-link').textContent"), "склонение ›");
    assert.equal(await page.eval("document.querySelector('.links')"), null, "no § links under a noun with a table");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.forms-table')");
    assert.deepEqual(await row(page, "gen"), ["без нове вожње", "без нових вожњи"]);
    assert.equal(await hasRow(page, "voc"), false, "a lifeless noun has no vocative");
    assert.match(await text(page), /Счёт\n1\s*вожња\n2–4\s*вожње\n5\+\s*вожњи/i);
});

test("the links under the table open the topics of the reference", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    const links = await page.eval("[...document.querySelectorAll('.forms-screen .links .link')].map(e => e.textContent)");
    assert.equal(links.length, 3);
    assert.ok(links.every(l => l.startsWith("§ ")), links.join());
    await page.tap(".forms-screen .links .link", links[0]);
    await page.waitFor("document.querySelector('.screen.topic')");
});

test("an irregular word says what is special and a living being has a vocative", async t => {
    const page = await app(t);
    await forms(page, "брат");
    assert.match(await text(page), /особое склонение: мн\. ч\. браћа/);
    assert.deepEqual(await row(page, "voc"), ["нови брате", "нова браћо"]);
    assert.deepEqual(await row(page, "acc"), ["видим новог брата", "видим нову браћу"]);
    assert.deepEqual(await row(page, "ins"), ["са новим братом", "са новом браћом"]);
});

test("a masculine in -а agrees as a feminine in the plural and counts with двојица", async t => {
    const page = await app(t);
    await forms(page, "судија");
    assert.deepEqual(await row(page, "nom"), ["нови судија", "нове судије"]);
    assert.match(await text(page), /2 \/ 3 \/ 4\s*двојица \/ тројица \/ четворица судија/);
});

test("the noun stands out from the words around it and a thing takes no са", async t => {
    const page = await app(t);
    await forms(page, "кућа");
    assert.deepEqual(await row(page, "ins"), ["новом кућом", "новим кућама"]);
    assert.deepEqual(await page.eval(`[...document.querySelectorAll('tr[data-case="gen"] .form-noun')].map(e => e.textContent)`), ["куће", "кућа"]);
});

test("a collective plural says so and has no counting", async t => {
    const page = await app(t);
    await forms(page, "магаре");
    assert.match(await text(page), /мн\. ч\. \(собир\.\)/);
    assert.deepEqual(await row(page, "gen"), ["без новог магарета", "без нове магаради"]);
    assert.doesNotMatch(await text(page), /Счёт/i);
});

test("a lifeless noun people are called by keeps its vocative", async t => {
    const page = await app(t);
    await forms(page, "душа");
    assert.deepEqual(await row(page, "voc"), ["нова душо", "нове душе"]);
});

test("the table follows the Latin setting", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ deck: "sr-ru", latinFirst: true }) } });
    await forms(page, "кућа", "kuća");
    assert.deepEqual(await row(page, "loc"), ["u novoj kući", "u novim kućama"]);
});

test("a noun without a table keeps its topic links", async t => {
    const page = await app(t);
    await card(page, "сафари");
    assert.equal(await page.eval("document.querySelector('.forms-link')"), null);
    assert.ok(await page.eval("document.querySelectorAll('.links .link').length > 0"));
});

test("the English deck has the table, and links from it exactly when it has a reference", async t => {
    const page = await app(t, { lang: "de-DE" });
    assert.equal(await page.eval("import('./js/decks.js').then(D => D.current().id)"), "sr-en");
    await forms(page, "кућа");
    assert.deepEqual(await row(page, "gen"), ["без нове куће", "без нових кућа"]);
    // Whichever decks have a reference: the test holds before and after sr-en gets one.
    const withReference = await page.eval("import('./js/repo.js').then(R => R.topics.length > 0)");
    assert.equal(withReference, !!DECKS.find(d => d.id === "sr-en").grammar);
    assert.equal(await page.eval("document.querySelectorAll('.forms-screen .links .link').length > 0"), withReference);
});

test("a deck without a reference has the table but no links under it", async t => {
    const bare = await serve({ files: { "/app/app/src/main/assets/decks.json":
        JSON.stringify(DECKS.map(d => (d.id === "sr-en" ? { ...d, grammar: "" } : d))) } });
    t.after(() => bare.close());
    const page = await launch({ lang: "de-DE" });
    t.after(() => page.close());
    await page.open(bare.url);
    await forms(page, "кућа");
    assert.deepEqual(await row(page, "gen"), ["без нове куће", "без нових кућа"]);
    assert.equal(await page.eval("document.querySelector('.forms-screen .links')"), null);
});
