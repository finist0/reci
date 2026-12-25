// The reference of a deck on screen in its languages. Usage: node --test web/tests/ui/reference.test.mjs

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";

const ASSETS = "/app/app/src/main/assets/";
const DECKS = JSON.parse(readFileSync(new URL(`../../..${ASSETS}decks.json`, import.meta.url), "utf-8"));

// Russian for Serbs: the deck's own language is Serbian, Russian is in braces.
const RU_SR = [
    { id: "aspect", group: "Глагол {глаго́л}", title: "Вид глагола {чита́ть}", blocks: [
        { type: "p", text: "Руско {сло́во} значи „реч“. **Пажња:** {кни́г|а}" },
        { type: "ex", ru: "Я [чита́ю] кни́гу.", sr: "Ја читам књигу." },
        { type: "ex", ru: "Только по-русски.", en: "Russian only." },
        { type: "table", head: ["Облик", "Пример"], rows: [["{я}", "{чита́ю}"]] },
    ] },
    { id: "motion", group: "Глагол {глаго́л}", title: "Глаголи кретања", blocks: [{ type: "p", text: "Глаголи {идти́} и {ходи́ть}." }] },
    { id: "cases", group: "Именице", title: "Падежи", blocks: [{ type: "p", text: "Шест падежа." }] },
];

// Serbian for English speakers.
const SR_EN = [
    { id: "alphabet", group: "Basics", title: "The alphabet", blocks: [{ type: "table", head: ["Cyrillic", "Latin"], rows: [["Ђ ђ", "{Ђ ђ}"]] }] },
    { id: "stress", group: "Basics", title: "Stress", blocks: [
        { type: "p", text: "Marks: {ку̏ћа}, {ру̑ка̄}." },
        { type: "ex", sr: "[Ку̏ћа] је ту.", en: "The house is here." },
    ] },
    { id: "cases", group: "Nouns", title: "Nouns: the cases", blocks: [
        { type: "p", text: "The genitive: {ку̏ћ|е}." },
        { type: "ex", sr: "Видим [бра̏та].", en: "I see my brother.", ru: "Вижу брата." },
    ] },
    { id: "noun-m", group: "Nouns", title: "Masculine nouns", blocks: [] },
    { id: "noun-f-a", group: "Nouns", title: "Feminine nouns in -a", blocks: [] },
    { id: "prepositions", group: "Nouns", title: "Prepositions", blocks: [] },
];

// decks.json with the grammar files given by deck id ("" for none), and those files served.
function decksWith(grammar, files = {}) {
    const decks = DECKS.map(d => (d.id in grammar ? { ...d, grammar: grammar[d.id] } : d));
    const served = { [ASSETS + "decks.json"]: JSON.stringify(decks) };
    for (const [name, topics] of Object.entries(files)) served[ASSETS + name] = JSON.stringify(topics);
    return served;
}

let server;
before(async () => (server = await serve({ files: decksWith({ "ru-sr": "grammar-ru-test.json", "sr-en": "grammar-en-test.json" },
    { "grammar-ru-test.json": RU_SR, "grammar-en-test.json": SR_EN }) })));
after(() => server.close());

async function app(t, prefs, srv = server) {
    const page = await launch({ storage: { "reci.prefs": JSON.stringify(prefs) } });
    t.after(() => page.close());
    await page.open(srv.url);
    return page;
}

const texts = (page, sel) => page.eval(`[...document.querySelectorAll(${JSON.stringify(sel)})].map(e => e.textContent)`);
const textOf = (page, sel) => page.eval(`document.querySelector(${JSON.stringify(sel)})?.textContent ?? null`);
const has = (page, sel) => page.eval(`!!document.querySelector(${JSON.stringify(sel)})`);

async function reference(page) {
    await page.tap('[data-act="ref"]');
    await page.waitFor("document.querySelector('.screen.grammar')");
}

async function topic(page, title) {
    await page.tap(".tile", title);
    await page.waitFor("document.querySelector('.screen.topic')");
}

// What the examples say when tapped.
const listen = page => page.eval("window.spoken = []; speechSynthesis.speak = u => window.spoken.push(u.text)");

test("a reference for Serbs reads Serbian in Latin letters and Russian as written", async t => {
    const page = await app(t, { deck: "ru-sr", uiLang: "ru", latinFirst: true });
    await reference(page);
    assert.ok(await has(page, '[data-act="tab"][data-arg="0"].on'), "the grammar tab, open");
    assert.deepEqual(await texts(page, ".group"), ["Glagol глаго́л", "Imenice"]);
    assert.deepEqual(await texts(page, ".tile"), ["Vid glagola чита́ть", "Glagoli kretanja", "Padeži"]);

    await topic(page, "Vid glagola");
    assert.equal(await textOf(page, "h1"), "Vid glagola чита́ть");
    assert.equal(await textOf(page, ".g-p"), "Rusko сло́во znači „reč“. Pažnja: кни́га");
    assert.deepEqual(await texts(page, ".g-p .sr"), ["сло́во", "кни́г"]);
    assert.deepEqual(await texts(page, ".g-p .ending"), ["а"]);
    assert.deepEqual(await texts(page, ".g-p b"), ["Pažnja:"]);
    assert.deepEqual(await texts(page, ".g-table td"), ["я", "чита́ю"]);
    assert.deepEqual(await texts(page, ".g-table th"), ["Oblik", "Primer"]);

    // The Russian line first, highlighted, the Serbian one under it; none for another deck's field.
    assert.deepEqual(await texts(page, ".g-ex .sr-text"), ["Я чита́ю кни́гу.", "Только по-русски."]);
    assert.deepEqual(await texts(page, ".g-ex .hl"), ["чита́ю"]);
    assert.deepEqual(await texts(page, ".g-ex .ru"), ["Ja čitam knjigu."]);
    await listen(page);
    await page.tap(".g-ex", "Я чита");
    assert.deepEqual(await page.eval("window.spoken"), ["Я читаю книгу."]);

    assert.equal(await textOf(page, ".next-topic"), "Дальше: Glagoli kretanja ›");
    await page.tap(".next-topic");
    await page.waitFor("document.querySelector('h1')?.textContent === 'Glagoli kretanja'");
    // Back is the topic before, and then the reference.
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.next-topic')?.textContent === 'Дальше: Glagoli kretanja ›'");
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.grammar')");
    await topic(page, "Vid glagola");
    await page.tap(".next-topic");
    await page.waitFor("document.querySelector('h1')?.textContent === 'Glagoli kretanja'");
    assert.equal(await textOf(page, ".g-p"), "Glagoli идти́ i ходи́ть.");
    assert.deepEqual(page.errors, []);
});

test("a topic found by the search shows its title and group in Latin letters", async t => {
    const page = await app(t, { deck: "ru-sr", uiLang: "ru", latinFirst: true });
    await page.tap('[data-act="search"]');
    await page.type("padezi");
    await page.waitFor("document.querySelector('.row[data-act=ref]')");
    assert.deepEqual(await texts(page, ".row[data-act=ref] .row-word"), ["Padeži"]);
    assert.deepEqual(await texts(page, ".row[data-act=ref] .row-sub"), ["Imenice"]);
});

test("in Cyrillic with no stress marks a reference for Serbs shows none in Russian either", async t => {
    const page = await app(t, { deck: "ru-sr", uiLang: "sr", latinFirst: false, accentMode: 2 });
    await reference(page);
    assert.deepEqual(await texts(page, ".group"), ["Глагол глагол", "Именице"]);
    assert.deepEqual(await texts(page, ".tile"), ["Вид глагола читать", "Глаголи кретања", "Падежи"]);
    await topic(page, "Вид глагола");
    assert.equal(await textOf(page, ".g-p"), "Руско слово значи „реч“. Пажња: книга");
    assert.deepEqual(await texts(page, ".g-ex .sr-text"), ["Я читаю книгу.", "Только по-русски."]);
    assert.deepEqual(await texts(page, ".g-ex .ru"), ["Ја читам књигу."]);
    assert.equal(await textOf(page, ".next-topic"), "Даље: Глаголи кретања ›");
});

test("a reference for English speakers: Serbian in braces in Latin, the letter table as written", async t => {
    const page = await app(t, { deck: "sr-en", uiLang: "en", latinFirst: true, accentMode: 2 });
    await reference(page);
    assert.equal((await textOf(page, '[data-act="tab"][data-arg="0"].on'))?.trim(), "Grammar");
    assert.deepEqual(await texts(page, ".group"), ["Basics", "Nouns"]);

    await topic(page, "The alphabet");
    assert.deepEqual(await texts(page, ".g-table td"), ["Ђ ђ", "Đ đ"]);
    assert.equal(await textOf(page, ".next-topic"), "Next: Stress ›");

    await page.tap(".next-topic");
    await page.waitFor("document.querySelector('h1')?.textContent === 'Stress'");
    // The topic on stress keeps its marks whatever the setting.
    assert.deepEqual(await texts(page, ".g-p .sr"), ["kȕća", "rȗkā"]);
    assert.deepEqual(await texts(page, ".g-ex .sr-text"), ["Kȕća je tu."]);
    assert.deepEqual(await texts(page, ".g-ex .ru"), ["The house is here."]);

    await page.tap(".next-topic");
    await page.waitFor("document.querySelector('h1')?.textContent === 'Nouns: the cases'");
    assert.deepEqual(await texts(page, ".g-p .sr"), ["kuć"]);
    assert.deepEqual(await texts(page, ".g-p .ending"), ["e"]);
    assert.deepEqual(await texts(page, ".g-ex .sr-text"), ["Vidim brata."]);
    assert.deepEqual(await texts(page, ".g-ex .hl"), ["brata"]);
    assert.deepEqual(await texts(page, ".g-ex .ru"), ["I see my brother."], "the English line, not the Russian one");
    // Read out in Serbian as written, with no marks.
    await listen(page);
    await page.tap(".g-ex");
    assert.deepEqual(await page.eval("window.spoken"), ["Видим брата."]);
    assert.deepEqual(page.errors, []);
});

// The card of a word, found by the search; its row shows it as `shown`.
async function card(page, word, shown = word) {
    await page.tap('[data-act="search"]');
    await page.type(word);
    await page.tap(".row-word", shown);
    await page.waitFor("document.querySelector('.headword')");
}

test("a card of an English deck with a reference links its topics by their titles", async t => {
    const page = await app(t, { deck: "sr-en", uiLang: "en" });
    await card(page, "сафари");
    assert.deepEqual(await texts(page, ".links .link"), ["§ Masculine nouns", "§ Prepositions"]);
    await page.tap(".links .link", "Masculine");
    await page.waitFor("document.querySelector('h1')?.textContent === 'Masculine nouns'");

    for (let i = 0; i < 3; i++) await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.card')");
    await card(page, "кућа");
    assert.deepEqual((await texts(page, ".links .link")).filter(l => l.startsWith("§")), [], "a noun with a table links from the table");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.forms-table')");
    assert.deepEqual(await texts(page, ".forms-screen .links .link"), ["§ Feminine nouns in -a", "§ Nouns: the cases", "§ Prepositions"]);
    assert.deepEqual(page.errors, []);
});

test("a reference that did not load gives no grammar tab and no links", async t => {
    // A file that is not there, as when the reference was never cached and the network is gone.
    const missing = await serve({ files: decksWith({ "sr-en": "grammar-missing.json" }) });
    t.after(() => missing.close());
    const page = await app(t, { deck: "sr-en", uiLang: "en" }, missing);
    await reference(page);
    assert.equal(await has(page, '[data-act="tab"][data-arg="0"]'), false);
    assert.ok(await has(page, '[data-act="tab"][data-arg="1"].on'));
    await page.tap('[data-act="back"]');
    await card(page, "сафари");
    assert.equal(await page.eval("document.querySelector('.links')"), null);
});

test("a topic the deck's reference lacks opens the index instead", async t => {
    const page = await app(t, { deck: "sr-ru", uiLang: "ru" });
    await reference(page);
    await topic(page, "Глагол бити");
    // The deck changes under the open topic, as after a switch.
    await page.eval(`Promise.all([import('./v224/repo.js'), import('./v224/store.js')])
        .then(([R, S]) => R.switchDeck("ru-sr").then(() => S.setPref("wordSize", S.prefs.wordSize)))`);
    await page.waitFor("document.querySelector('.screen.grammar')");
    assert.equal(await has(page, ".screen.topic"), false);
    assert.ok(await has(page, '[data-act="tab"][data-arg="0"].on'));
    assert.deepEqual(await texts(page, ".tile"), ["Вид глагола чита́ть", "Глаголи кретања", "Падежи"]);
    await topic(page, "Падежи");
    assert.equal(await textOf(page, ".g-p"), "Шест падежа.");
    assert.deepEqual(page.errors, []);
});

test("the Serbian deck's reference: braces in Latin, Russian as written, marks only on stress", async t => {
    const page = await app(t, { deck: "sr-ru", uiLang: "ru", latinFirst: true, accentMode: 2 });
    await reference(page);
    await topic(page, "Падежи: обзор");
    const words = await texts(page, ".g-table .sr");
    assert.ok(words.includes("ko? šta?"), words.join());
    assert.ok(words.every(w => !/[̀-̄̏̑]/.test(w.replace(/[ćĆ]/g, "").normalize("NFD"))), "no stress marks");
    assert.match(await textOf(page, ".g-p"), /падеж/);
    assert.match(await textOf(page, ".g-ex .sr-text"), /^[^Ѐ-ӿ]+$/, "the example in Latin");
    assert.match(await textOf(page, ".g-ex .ru"), /[Ѐ-ӿ]/, "its translation in Cyrillic");

    await page.tap('[data-act="back"]');
    await topic(page, "Ударение и долгота");
    assert.ok((await texts(page, ".g-table .sr")).includes("kȕća"), "the topic on stress keeps its marks");
});

test("a plural-only noun links the cases, not the masculine declension", async t => {
    const page = await app(t, { deck: "sr-ru", uiLang: "ru" });
    await card(page, "наводници");
    assert.equal(await has(page, ".forms-link"), false);
    assert.deepEqual(await texts(page, ".links .link"), ["§ Падежи: обзор", "§ Предлоги и падежи"]);
});

test("the index of the reference scrolls to its last topic inside a small screen", async t => {
    const page = await app(t, { deck: "sr-ru", uiLang: "ru" });
    await page.send("Emulation.setDeviceMetricsOverride", { width: 320, height: 568, deviceScaleFactor: 2, mobile: true });
    await reference(page);
    const box = await page.eval(`(() => {
        const list = document.querySelector("[data-results]"), before = list.getBoundingClientRect().bottom;
        list.scrollTop = list.scrollHeight;
        return { before, moved: list.scrollTop, last: [...list.querySelectorAll(".tile")].at(-1).getBoundingClientRect().bottom, height: innerHeight };
    })()`);
    assert.ok(box.before <= box.height && box.moved > 0 && box.last <= box.height, JSON.stringify(box));
});
