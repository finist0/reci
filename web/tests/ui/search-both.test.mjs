// The search over the deck learned and the deck of the two languages the other way round, the
// marks of what was searched on the card it opens, and the look of the search screen: no tick on
// a chip, one alphabet of letters. The counterpart of SearchBothTest.kt.
// Usage: node --test web/tests/ui/search-both.test.mjs

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, options) {
    const page = await launch(options);
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

async function openSearch(page) {
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
}

async function type(page, text) {
    await page.type(text);
    await page.waitFor("document.querySelector('[data-live]').textContent !== ''");
}

// The sections and their rows: [heading without its count, [[word, deck tag or ""]]].
const sections = page => page.eval(`[...document.querySelectorAll('.hits')].map(s => [s.querySelector('h2').textContent.replace(/ · \\d+$/, ''),
    [...s.querySelectorAll('.row')].map(r => [r.querySelector('.row-word').textContent, r.querySelector('.row-deck')?.textContent ?? ''])])`);

// The texts marked as found on the screen.
const found = page => page.eval("[...document.querySelectorAll('mark.found')].map(m => m.textContent)");

// How many times the cards of ru-sr were fetched.
const fetches = page => page.eval("performance.getEntriesByType('resource').filter(r => r.name.endsWith('/words-ru-sr.json')).length");

test("both ways, a Russian word finds the card of the Russian deck, which opens for a look only", async t => {
    const page = await app(t);
    await openSearch(page);
    await type(page, "помощь");
    await page.waitFor(`[...document.querySelectorAll('.row-deck')].some(d => d.textContent === 'ru → sr')`);
    const s = await sections(page);
    // The query is Russian: the sections of Russian only, under the names of their types.
    const ru = s.find(([h]) => h === "Слова и выражения");
    assert.ok(ru, JSON.stringify(s));
    assert.deepEqual(ru[1][0], ["помощь", "ru → sr"], "the Russian card, with its deck after it");
    assert.ok(!s.some(([, rows]) => rows.some(([w]) => w === "помоћ")), "no Serbian card by its translation without «Перевод»");
    // The card of the other deck: its word, no answers, no star; the deck learned stays.
    await page.tap(".row", "помощь");
    await page.waitFor("document.querySelector('.screen.detail .headword')");
    const card = await page.eval(`({ word: document.querySelector('.headword').textContent, title: document.querySelector('.head h1').textContent,
        marks: !!document.querySelector('.marks'), star: !!document.querySelector('.star') })`);
    assert.deepEqual(card, { word: "по́мощь", title: "ru → sr", marks: false, star: false });
    assert.equal(await page.eval("JSON.parse(localStorage.getItem('reci.prefs')).deck"), "sr-ru", "the deck learned stays");
    // What was searched, marked in the headword and in the examples, where it stands in [ ].
    assert.equal(await page.eval("document.querySelector('.headword mark.found')?.textContent"), "по́мощь");
    assert.ok((await found(page)).every(m => m === "по́мощь"), JSON.stringify(await found(page)));
    await page.tap('[data-act="back"]');
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.card')");
    assert.match(await page.eval("document.querySelector('.screen.card .headword')?.textContent ?? ''"), /\p{Script=Cyrillic}/u);
    assert.deepEqual(page.errors, []);
});

test("an Ijekavian spelling finds the Ekavian card, also in a search opened again before the list is in", async t => {
    let release;
    const list = new Promise(ok => (release = ok));
    const slow = await serve({ intercept(req, res) {
        if (!req.url.endsWith("/ijekavian.txt")) return false;
        list.then(() => res.writeHead(200, { "content-type": "text/plain" }).end(readFileSync(new URL("../../../app/app/src/main/assets/ijekavian.txt", import.meta.url))));
        return true;
    } });
    t.after(() => (release(), slow.close()));
    const page = await launch();
    t.after(() => page.close());
    await page.open(slow.url);
    await openSearch(page);
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.card')");
    await openSearch(page);
    await page.type("vrijeme");
    assert.equal(await page.eval("document.querySelectorAll('.hits .row').length"), 0, "the list is not in");
    release();
    await page.waitFor("[...document.querySelectorAll('.row-word')].some(w => w.textContent === 'време')");
    assert.equal((await sections(page))[0][1][0][0], "време");
    assert.deepEqual(page.errors, []);
});

// testTheResultsKeepTheirPlaceAsTheOtherDeckComesIn of SearchBothUITests.swift is its counterpart.
test("the results keep their place as the other deck comes in", async t => {
    let release;
    const cards = new Promise(ok => (release = ok));
    const slow = await serve({ intercept(req, res) {
        if (!new URL(req.url, "http://x").pathname.endsWith("/words-ru-sr.json")) return false;
        cards.then(() => res.writeHead(200, { "content-type": "application/json" }).end(readFileSync(new URL("../../../app/app/src/main/assets/words-ru-sr.json", import.meta.url))));
        return true;
    } });
    t.after(() => (release(), slow.close()));
    const page = await launch();
    t.after(() => page.close());
    await page.open(slow.url);
    await openSearch(page);
    await page.tap('[data-act="intext"]');
    await page.eval("document.querySelector('[data-input=search]').focus()");
    await page.type("дом");
    // Found by its text; the other deck has headwords that go above it.
    const row = "[...document.querySelectorAll('.row')].find(r => r.querySelector('.row-word').textContent === 'производ')";
    await page.waitFor(`!!${row}`);
    // Where the row stands at each drawing of the results, and how many are above it.
    const before = await page.eval(`(() => {
        const at = () => { const r = ${row}; return r ? [r.getBoundingClientRect().top, [...document.querySelectorAll(".row")].indexOf(r)] : null; };
        ${row}.scrollIntoView({ block: "start" });
        window.places = [];
        new MutationObserver(() => places.push(at())).observe(document.querySelector("[data-results]"), { childList: true });
        return at();
    })()`);
    const list = "document.querySelector('[data-scroll=search]')";
    assert.ok(await page.eval(`${list}.scrollTop`) > 0, "the row is far down");
    assert.equal(await page.eval("document.querySelectorAll('.row-deck').length"), 0, "the other deck is on its way");
    release();
    await page.waitFor("document.querySelector('.row-deck') && document.querySelector('[data-live]').textContent !== ''");
    const places = await page.eval("places");
    assert.ok(places.length >= 2 && places.every(p => p && Math.abs(p[0] - before[0]) <= 1), JSON.stringify([before, places]));
    assert.ok(places.at(-1)[1] > before[1], "rows came in above it");
    // Another query starts at the top.
    await page.eval("document.querySelector('[data-input=search]').focus()");
    await page.type("а");
    assert.equal(await page.eval(`${list}.scrollTop`), 0);
    assert.deepEqual(page.errors, []);
});

test("the direction of the deck learned looks in it alone, the other one in both", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.tap('[data-act="intext"]');
    await page.eval("document.querySelector('[data-input=search]').focus()");
    // The Russian card is found by its Serbian translation while both directions are searched.
    await type(page, "помоћ");
    const foreign = "[...document.querySelectorAll('.row-deck')].length";
    await page.waitFor(`${foreign} > 0`);
    await page.tap('[data-act="dir"][data-arg="sr"]');
    await page.waitFor(`${foreign} === 0 && document.querySelector('[data-live]').textContent !== ''`);
    assert.ok((await sections(page)).some(([, rows]) => rows.some(([w]) => w === "помоћ")));
    // Russian to Serbian: the card of the dictionary of that direction, and the user's own by
    // its translation.
    await page.tap('[data-act="dir"][data-arg="ru"]');
    await page.tap('[data-act="clear"]', "");
    await page.tap('[data-input="search"]');
    await type(page, "помощь");
    await page.waitFor(`${foreign} > 0 && [...document.querySelectorAll('.row-word')].some(w => w.textContent === 'помоћ')`);
    assert.deepEqual((await sections(page))[0][1][0], ["помощь", "ru → sr"]);
    assert.deepEqual(page.errors, []);
});

test("another pair of languages is searched without changing the deck learned, and remembered", async t => {
    const page = await app(t);
    await openSearch(page);
    const pick = id => page.choose("searchpair", id);
    const state = () => page.eval(`({ chosen: document.querySelector('[data-menu=searchpair]').getAttribute("aria-label"), dirs: [...document.querySelectorAll('[data-act=dir]')].map(c => c.textContent.trim()),
        letters: [...document.querySelectorAll('.alphabet')].map(a => a.textContent) })`);
    let s = await state();
    assert.deepEqual((await page.menuOptions("searchpair")).map(([id]) => id).sort(), ["ru-en", "ru-sr", "sr-en", "sr-ru"]);
    assert.equal(s.chosen, "Словарь поиска: Сербский → Русский", "the deck learned");
    await pick("ru-en");
    await page.waitFor("document.querySelector('.pair-chip.on')");
    s = await state();
    assert.deepEqual(s.dirs, ["ru ⇄ en", "ru → en", "en → ru"]);
    assert.deepEqual(s.letters, ["кириллица"]);
    // Its own direction looks in that deck alone; a card of it is only looked at.
    await page.tap('[data-act="dir"][data-arg="ru"]');
    await page.tap('[data-input="search"]');
    await type(page, "помощь");
    await page.waitFor("document.querySelectorAll('.row-deck').length > 0");
    assert.ok((await sections(page)).every(([, rows]) => rows.every(([, deck]) => deck === "ru → en")), "that deck alone");
    await page.tap(".row", "помощь");
    await page.waitFor("document.querySelector('.screen.detail .headword mark.found')");
    assert.equal(await page.eval("document.querySelector('.head h1').textContent"), "ru → en");
    assert.equal(await page.eval("!!document.querySelector('.marks, .star')"), false, "no answers and no star");
    assert.equal(await page.eval("JSON.parse(localStorage.getItem('reci.prefs')).deck"), "sr-ru", "the deck learned stays");
    await page.reload();
    await openSearch(page);
    assert.equal((await state()).chosen, "Словарь поиска: Русский → Английский", "remembered");
    // The deck learned is no choice of a pair: the search follows it again.
    await pick("sr-ru");
    await page.waitFor("document.querySelector('.pair-chip:not(.on)')");
    assert.equal(await page.eval("JSON.parse(localStorage.getItem('reci.prefs')).searchPair"), null);
    assert.deepEqual(page.errors, []);
});

test("a card imported for the pair picked is found and opened for a look only", async t => {
    const page = await app(t);
    await page.eval(`(async () => {
        const { ImportLibrary } = await import("./v224/import-library.js");
        const db = await ImportLibrary.open();
        const sections = [{ id: "s", name: "Mine" }];
        const cards = [{ guid: "s", word: "šljokica", meaning: "a sequin", example: "Haljina i resica.", sections }, { guid: "r", word: "resica", meaning: "a tassel", sections }];
        for (const translation of ["en", "de"]) await db.commit({ name: "Mine", learned: "sr", translation }, { cards }, await db.revision());
        db.channel?.close();
        db.db.close();
    })()`);
    await page.reload();
    await openSearch(page);
    await page.choose("searchpair", "sr-en");
    await page.waitFor("document.querySelector('.pair-chip.on')");
    await page.tap('[data-input="search"]');
    await type(page, "шљокица");
    await page.waitFor("[...document.querySelectorAll('.row-word')].some(w => w.textContent === 'šljokica')");
    const rows = (await sections(page)).flatMap(([, r]) => r).filter(([w]) => w === "šljokica");
    assert.deepEqual(rows, [["šljokica", "sr → en"]], "the card of the pair picked alone");
    await page.tap(".row", "šljokica");
    await page.waitFor("document.querySelector('.screen.detail .headword')");
    assert.equal(await page.eval("document.querySelector('.head h1').textContent"), "sr → en");
    assert.match(await page.eval("document.querySelector('.screen.detail .meanings').textContent"), /a sequin/);
    assert.equal(await page.eval("!!document.querySelector('.marks, .star')"), false, "no answers and no star");
    // A word of its example opens the card of its own deck, for a look too.
    await page.waitFor("document.querySelector('.example .lw')");
    await page.tap(".example .lw", "resica");
    await page.waitFor("document.querySelector('.screen.detail .headword')?.textContent === 'resica'");
    assert.equal(await page.eval("document.querySelector('.head h1').textContent"), "sr → en");
    assert.equal(await page.eval("JSON.parse(localStorage.getItem('reci.prefs')).deck"), "sr-ru", "the deck learned stays");
    assert.deepEqual(page.errors, []);
});

test("a card of the other deck is reported as a card of that deck", async t => {
    server.posts.length = 0;
    const page = await app(t);
    await openSearch(page);
    await type(page, "помощь");
    await page.waitFor(`[...document.querySelectorAll('.row-deck')].length > 0`);
    await page.tap(".row", "помощь");
    await page.tap('[data-act="report"]');
    await page.tap('[data-act="problem"][data-arg="translation"]');
    await page.tap('[data-input="reporttext"]');
    await page.type("перевод неполный");
    await page.tap('[data-act="sendreport"]');
    for (const end = Date.now() + 20000; !server.posts.some(p => p.kind === "feedback") && Date.now() < end;) await page.sleep(50);
    const m = server.posts.find(p => p.kind === "feedback")?.body;
    assert.ok(m, "the report is sent");
    assert.deepEqual([m.card.key, m.card.deck, m.env.deck], ["помощь", "ru-sr", "sr-ru"], "the card of ru-sr, sent from sr-ru");
    assert.deepEqual(page.errors, []);
});

test("the deck searched along is loaded for the search and let go when it is left", async t => {
    const page = await app(t);
    assert.equal(await fetches(page), 0, "not loaded before the search");
    await openSearch(page);
    await page.waitFor(`performance.getEntriesByType('resource').some(r => r.name.endsWith('/words-ru-sr.json'))`);
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.card')");
    await openSearch(page);
    await page.waitFor(`performance.getEntriesByType('resource').filter(r => r.name.endsWith('/words-ru-sr.json')).length === 2`);
    // A card of the deck learned opened from the search keeps it; the search is still on the way back.
    await type(page, "помощь");
    await page.waitFor(`[...document.querySelectorAll('.row-deck')].length > 0`);
    await page.tap(".row", "помоћ");
    await page.tap('[data-act="back"]');
    await page.waitFor(`[...document.querySelectorAll('.row-deck')].length > 0`);
    assert.equal(await fetches(page), 2);
    assert.deepEqual(page.errors, []);
});

test("a Serbian card opened from the search marks what was searched, as the search folds it", async t => {
    const page = await app(t);
    await openSearch(page);
    // In Latin letters without the marks of Serbian: the headword and the start of each word
    // of its examples in either alphabet.
    await type(page, "kuc");
    await page.tap('[data-act="intext"]');
    await page.waitFor(`document.querySelector('[data-live]').textContent !== '' && [...document.querySelectorAll('.row-word')].some(w => w.textContent === 'кућа')`);
    await page.tap(".row", "кућа");
    await page.waitFor("document.querySelector('.screen.detail .headword')");
    const marks = await found(page);
    assert.ok(marks.length >= 2, JSON.stringify(marks));
    // kuc is looked up loosely: ć and č are both c.
    for (const m of marks) assert.match(m.normalize("NFD").replace(/\p{M}/gu, "").normalize("NFC").toLowerCase(), /^(ку[ћч]|ku[cćč])$/, JSON.stringify(marks));
    assert.match(await page.eval("document.querySelector('.headword mark.found')?.textContent"), /^ку\p{M}ћ$/u, "the stress mark within the mark");
    assert.deepEqual(page.errors, []);
});

test("one letter marks only the headword; a translation found is marked in the translations", async t => {
    const page = await app(t);
    await openSearch(page);
    await type(page, "к");
    await page.tap(".row", "к");
    await page.waitFor("document.querySelector('.screen.detail .headword')");
    // The headword, or the words a comparison compares: what one letter finds.
    const one = await page.eval("[...document.querySelectorAll('mark.found')].map(m => m.closest('[data-head]') ? 'head' : 'text')");
    assert.ok(one.length > 0 && one.every(x => x === "head"), JSON.stringify(one));
    await page.tap('[data-act="back"]');
    await page.tap('[data-act="clear"]', "");
    await type(page, "дом");
    await page.tap('[data-act="intext"]');
    await page.waitFor(`[...document.querySelectorAll('.row-word')].some(w => w.textContent === 'кућа')`);
    await page.tap(".row", "кућа");
    await page.waitFor("document.querySelector('.screen.detail .headword')");
    assert.ok((await page.eval("[...document.querySelectorAll('.meanings-box mark.found')].map(m => m.textContent)")).includes("дом"));
    assert.deepEqual(page.errors, []);
});

test("the marks fall on the texts of a card, never on its labels, its grammar line or its links", async t => {
    const page = await app(t);
    await openSearch(page);
    const chrome = ".label, .useful-title, .gram, .forms, .links, .secondary, .stage, .head";
    // «Прим» starts the label «Примеры» of a card with examples.
    await type(page, "прим");
    await page.tap(".row", "прим");
    await page.waitFor("document.querySelector('.screen.detail .headword mark.found')");
    assert.ok(await page.eval("[...document.querySelectorAll('.label')].some(l => /^прим/i.test(l.textContent))"), "a label that starts so");
    assert.deepEqual(await page.eval(`[...document.querySelectorAll('mark.found')].filter(m => m.closest(${JSON.stringify(chrome)})).map(m => m.textContent)`), []);
    // The grammar line and the links of the noun падеж name it too.
    await page.tap('[data-act="back"]');
    await page.tap('[data-act="clear"]', "");
    await type(page, "падеж");
    await page.tap(".row", "падеж");
    await page.waitFor("document.querySelector('.screen.detail .headword mark.found')");
    const named = await page.eval(`[...document.querySelectorAll(${JSON.stringify(chrome)})].filter(el => /падеж/i.test(el.textContent)).map(el => el.className)`);
    assert.ok(named.length > 0, "a label or a link that has it");
    assert.deepEqual(await page.eval(`[...document.querySelectorAll('mark.found')].filter(m => m.closest(${JSON.stringify(chrome)})).map(m => m.textContent)`), []);
    assert.deepEqual(page.errors, []);
});

// The language of the text each mark is in.
const markLangs = page => page.eval("[...document.querySelectorAll('mark.found')].map(m => m.closest('[data-l]')?.dataset.l)");

test("a card marks what was searched only in the language and the direction searched", async t => {
    const page = await app(t);
    await openSearch(page);
    // Plain Latin finds Serbian only: the Russian домашний of домаћи folds as Latin when read as
    // Serbian, and is not marked.
    await type(page, "doma");
    await page.tap('[data-act="intext"]');
    await page.waitFor(`[...document.querySelectorAll('.row-word')].some(w => w.textContent.startsWith('дома'))`);
    await page.tap(".row", "дома");
    await page.waitFor("document.querySelector('.screen.detail .headword mark.found')");
    let langs = await markLangs(page);
    assert.ok(langs.length > 0 && langs.every(l => l === "sr"), JSON.stringify(langs));
    await page.tap('[data-act="back"]');
    // Russian only: the Serbian card found by its translation is marked in the translation and
    // the Russian lines, not in its headword or the Serbian lines.
    await page.tap('[data-act="dir"][data-arg="ru"]');
    await page.tap('[data-act="clear"]', "");
    await page.tap('[data-input="search"]');
    await type(page, "дом");
    await page.waitFor(`[...document.querySelectorAll('.row-word')].some(w => w.textContent === 'кућа')`);
    await page.tap(".row-word", "кућа");
    await page.waitFor("document.querySelector('.screen.detail .meanings mark.found')");
    langs = await markLangs(page);
    assert.ok(langs.every(l => l === "ru"), JSON.stringify(langs));
    assert.equal(await page.eval("document.querySelector('.headword mark.found')"), null);
    assert.deepEqual(page.errors, []);
});

// The marks of each row: [word, those of its headword with their language, those of its
// translation with theirs].
const rowMarks = page => page.eval(`[...document.querySelectorAll('.hits .row')].map(r => [r.querySelector('.row-word').textContent,
    [...r.querySelectorAll('.row-word mark.found')].map(m => m.textContent + ":" + m.closest('[data-l]')?.dataset.l),
    [...r.querySelectorAll('.row-sub mark.found')].map(m => m.textContent + ":" + m.closest('[data-l]')?.dataset.l)])`);

test("the rows found mark what is typed, as the cards do, in the language and the direction searched", async t => {
    const page = await app(t);
    await openSearch(page);
    // Both ways: the Serbian дом and the Russian дом of ru-sr by their headwords; a headword is
    // marked by the start of each of its words.
    await type(page, "дом");
    await page.waitFor(`[...document.querySelectorAll('.row-deck')].some(d => d.textContent === 'ru → sr')`);
    let rows = await rowMarks(page);
    const sr = rows.find(([w]) => w === "дом");
    assert.deepEqual(sr?.[1], ["дом:sr"], JSON.stringify(rows));
    const ru = await page.eval(`[...document.querySelectorAll('.hits .row')].filter(r => r.querySelector('.row-deck')?.textContent === 'ru → sr')
        .map(r => [...r.querySelectorAll('.row-word mark.found')].map(m => m.textContent + ":" + m.closest('[data-l]')?.dataset.l))`);
    assert.ok(ru.length > 0 && ru.every(marks => marks.length > 0 && marks.every(m => /^дом:ru$/.test(m.normalize("NFD").replace(/\p{M}/gu, "")))), JSON.stringify(ru));
    // Russian only, with «Перевод»: the Serbian кућа, found by its translation, is marked there,
    // not in its headword.
    await page.tap('[data-act="dir"][data-arg="ru"]');
    await page.tap('[data-act="intext"]');
    await page.tap('[data-act="clear"]', "");
    await page.tap('[data-input="search"]');
    await type(page, "дом");
    await page.waitFor(`[...document.querySelectorAll('.row-word')].some(w => w.textContent === 'кућа')`);
    rows = await rowMarks(page);
    const house = rows.find(([w]) => w === "кућа");
    assert.deepEqual(house?.[1], [], JSON.stringify(house));
    assert.ok(house[2].length > 0 && house[2].every(m => m === "дом:ru"), JSON.stringify(house));
    // A section of the reference by its title, as the topic marks it once opened.
    await page.tap('[data-act="clear"]', "");
    await page.tap('[data-input="search"]');
    await type(page, "падеж");
    await page.waitFor(`[...document.querySelectorAll('.row-word')].some(w => w.textContent === 'Падежи: обзор')`);
    assert.deepEqual((await rowMarks(page)).find(([w]) => w === "Падежи: обзор")?.[1], ["Падеж:ru"]);
    await page.tap('[data-act="clear"]', "");
    await page.tap('[data-input="search"]');
    await type(page, "дом");
    await page.waitFor(`[...document.querySelectorAll('.row-word')].some(w => w.textContent === 'кућа')`);
    // The marks stay as the rows are drawn again: one letter more.
    await page.type("а");
    await page.waitFor(`[...document.querySelectorAll('.hits .row-word mark.found, .hits .row-sub mark.found')].every(m => /^дома/i.test(m.textContent.normalize("NFD").replace(/\\p{M}/gu, "")))`);
    assert.deepEqual(page.errors, []);
});

test("a topic opened from the search marks its title and the cells of its tables", async t => {
    const page = await app(t);
    await openSearch(page);
    await type(page, "падеж");
    await page.tap(".row", "Падежи: обзор");
    await page.waitFor("document.querySelector('.screen.topic h1 mark.found')");
    assert.equal(await page.eval("document.querySelector('.screen.topic h1 mark.found').textContent"), "Падеж");
    await page.tap('[data-act="back"]');
    // A Serbian word of a table, typed plain, with «Перевод».
    await page.tap('[data-act="intext"]');
    await page.tap('[data-act="clear"]', "");
    await type(page, "srbij");
    await page.waitFor(`[...document.querySelectorAll('.row')].some(r => r.textContent.includes('Падежи: обзор'))`);
    await page.tap(".row", "Падежи: обзор");
    await page.waitFor("document.querySelector('.screen.topic td mark.found')");
    assert.match(await page.eval("document.querySelector('.screen.topic td mark.found').textContent"), /^(Србиј|Srbij)$/);
    assert.equal(await page.eval("document.querySelector('.screen.topic h1 mark.found')"), null);
    assert.deepEqual(page.errors, []);
});

test("nothing found is not told while the cards of the deck searched along are on their way", async t => {
    const page = await app(t);
    // The cards of ru-sr come only when the test lets them.
    await page.eval(`(() => { const f = window.fetch; window.fetch = (u, ...a) => (String(u).endsWith("/words-ru-sr.json")
        ? new Promise(ok => (window.letRuIn = () => ok(f(u, ...a)))) : f(u, ...a)); })()`);
    await openSearch(page);
    await page.waitFor("typeof window.letRuIn === 'function'");
    // Only the deck searched along has the Russian word.
    await page.type("помощь");
    assert.ok(await page.stays("document.querySelector('[data-live]').textContent === ''", 2000), "told before the cards came");
    await page.eval("window.letRuIn()");
    await page.waitFor("document.querySelector('[data-live]').textContent !== ''");
    assert.match(await page.eval("document.querySelector('[data-live]').textContent"), /^Найдено: \d+$/);
    assert.ok(await page.eval("[...document.querySelectorAll('.row-deck')].length > 0"));
    assert.deepEqual(page.errors, []);
});

test("a card of the other deck in the dark theme: its marks on its colours", async t => {
    const page = await app(t);
    // Авто, the theme of a new browser, follows the system.
    await page.send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-color-scheme", value: "dark" }] });
    await page.waitFor("document.documentElement.style.colorScheme === 'dark'");
    await openSearch(page);
    await type(page, "помощь");
    await page.waitFor(`[...document.querySelectorAll('.row-deck')].length > 0`);
    await page.tap(".row", "помощь");
    await page.waitFor("document.querySelector('.screen.detail .headword mark.found')");
    const look = await page.eval(`(() => { const m = getComputedStyle(document.querySelector('.headword mark.found')), h = getComputedStyle(document.querySelector('.headword')),
        bg = getComputedStyle(document.body).backgroundColor;
        return { scheme: document.documentElement.style.colorScheme, mark: m.backgroundColor, color: m.color === h.color, page: bg }; })()`);
    assert.equal(look.scheme, "dark");
    assert.ok(look.color, "the word keeps its colour in the mark");
    assert.notEqual(look.mark, look.page, JSON.stringify(look));
    assert.notEqual(look.mark, "rgba(0, 0, 0, 0)", JSON.stringify(look));
    assert.deepEqual(page.errors, []);
});

test("a card opened from elsewhere marks nothing", async t => {
    const page = await app(t);
    await page.waitFor("document.querySelector('.screen.card .headword')");
    assert.deepEqual(await found(page), []);
    await openSearch(page);
    await type(page, "кућ");
    await page.tap(".row", "кућа");
    await page.waitFor("document.querySelectorAll('mark.found').length > 0");
    // A card it links to (its synonym дом) is no longer the one searched.
    await page.tap('.card-body [data-act=word][data-arg="дом"]');
    await page.waitFor("document.querySelector('.screen.detail .headword')?.textContent.startsWith('до')");
    assert.deepEqual(await found(page), []);
    assert.deepEqual(page.errors, []);
});

test("no chip of the search has a tick, «Перевод» on or off", async t => {
    const page = await app(t);
    await openSearch(page);
    const ticks = () => page.eval("[...document.querySelectorAll('.search-tabs .chip, .search-kinds .chip')].filter(c => c.querySelector('svg:not(.arrow svg), .ic')).length");
    assert.equal(await ticks(), 0);
    await page.tap('[data-act="intext"]');
    assert.equal(await page.eval("document.querySelector('[data-act=intext]').getAttribute('aria-pressed')"), "true");
    assert.equal(await ticks(), 0);
    // It looks as the chip of a type does: the same padding either way.
    const pad = await page.eval("[...document.querySelectorAll('.search-kinds .chip')].map(c => getComputedStyle(c).paddingLeft + ' ' + getComputedStyle(c).gap)");
    assert.equal(new Set(pad).size, 1, JSON.stringify(pad));
    assert.deepEqual(page.errors, []);
});

test("the letters show the alphabet of the last letter typed, both before any", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ searchKeys: true }) } });
    await openSearch(page);
    const rows = () => page.eval("[...document.querySelectorAll('[data-keys] .alphabet')].map(a => a.textContent)");
    assert.deepEqual(await rows(), ["ћирилица", "latinica"]);
    await page.type("k");
    assert.deepEqual(await rows(), ["latinica"]);
    await page.type("у");
    assert.deepEqual(await rows(), ["ћирилица"]);
    // A letter of the row keeps it; an empty field keeps the row it had.
    await page.tap(".letter", "ћ");
    assert.deepEqual(await rows(), ["ћирилица"]);
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "kућ");
    await page.tap('[data-act="clear"]', "");
    assert.deepEqual(await rows(), ["ћирилица"]);
    // The letters stand on a card of their own, with its shadow whole within the screen.
    const card = await page.eval(`(() => { const c = document.querySelector('.keys-card'), s = getComputedStyle(c), w = c.closest('[data-keys-wrap]').getBoundingClientRect(), r = c.getBoundingClientRect();
        return { radius: s.borderRadius, shadow: s.boxShadow !== 'none', room: w.bottom - r.bottom >= 6 && r.left - w.left >= 6 }; })()`);
    assert.deepEqual(card, { radius: "16px", shadow: true, room: true });
    assert.deepEqual(page.errors, []);
});
