// The tables of forms of an adjective and a verb: the way to them from the card, what they show
// and where they lead.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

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
    await page.waitFor("document.querySelector('.forms-screen .forms-table')");
}

const text = page => page.eval("document.querySelector('.forms-screen').innerText");
// The cells of a row of an adjective, as [colspan, text].
const adjRow = (page, num, cases) => page.eval(`[...document.querySelectorAll('.adj-table')[${num === "sg" ? 0 : 1}]
    .querySelectorAll('tr[data-cases="${cases}"] td')].map(e => [+e.getAttribute("colspan"), e.innerText.replace(/\\s+/g, " ").trim()])`);
// The persons of a section of a verb, row by row: the pronouns of a person, its column, then the
// forms as seen, "он / она / оно | је радио / радила / радило"; a person without a pronoun is its
// forms alone.
const verbRows = (page, id) => page.eval(`[...document.querySelectorAll('[data-section="${id}"] tr')]
    .map(r => [...r.querySelectorAll('td')].map(e => {
        const prons = [...e.querySelectorAll('.pron')].map(p => p.innerText.trim());
        const forms = [...e.querySelectorAll('b')].map(b => b.innerText.replace(/\\s+/g, " ").trim()).join(" / ");
        return prons.length ? prons.join(" / ") + " | " + forms : forms;
    }))`);
const note = (page, id) => page.eval(`document.querySelector('[data-section="${id}"] .forms-note')?.textContent ?? null`);
const tableLinks = page => page.eval("[...document.querySelectorAll('.forms-screen .links .link')].map(e => e.textContent)");

test("an adjective's grammar line leads to its table instead of the topic links", async t => {
    const page = await app(t);
    await card(page, "нов");
    assert.equal(await page.eval("document.querySelector('.gram .forms-link').textContent"), "формы ›");
    assert.equal(await page.eval("document.querySelector('.links')"), null, "no § links under an adjective with a table");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.adj-table')");
    assert.match(await text(page), /нов\s+град је нов\s+краткая форма/);
    assert.match(await text(page), /нови\s+нови град\s+полная форма/);
});

test("an adjective's table shows the forms that repeat once, and the accusative of a living being", async t => {
    const page = await app(t);
    await forms(page, "нов");
    assert.deepEqual(await adjRow(page, "sg", "nom"), [[1, "нови"], [1, "ново"], [1, "нова"]]);
    assert.deepEqual(await adjRow(page, "sg", "gen"), [[2, "новог / новога"], [1, "нове"]]);
    assert.deepEqual(await adjRow(page, "sg", "dat loc"), [[2, "новом / новоме"], [1, "новој"]]);
    assert.deepEqual(await adjRow(page, "sg", "acc"), [[1, "нови (град) новог / новога (брата)"], [1, "ново"], [1, "нову"]]);
    assert.deepEqual(await adjRow(page, "pl", "gen"), [[3, "нових"]]);
    assert.deepEqual(await adjRow(page, "pl", "dat ins loc"), [[3, "новим"]]);
    assert.equal(await page.eval("document.querySelector('tr[data-cases~=\"voc\"]')"), null, "the vocative is the nominative");
    assert.equal(await page.eval("document.querySelector('.adj-table tr[data-cases=\"gen\"] td').getAttribute('aria-label')"),
        "м. р., ср. р.: новог / новога");
});

test("an adjective's table agrees with a noun of each gender and shows the comparison and the adverb", async t => {
    const page = await app(t);
    await forms(page, "нов");
    assert.match(await text(page), /нови град · ново село · нова кућа\s*нови градови · нова села · нове куће/);
    assert.equal(await page.eval("document.querySelector('[data-part=comp]').textContent"), "новији — најновији");
    assert.equal(await page.eval("document.querySelector('[data-part=adverb]').textContent"), "ново — новије — најновије");
    const links = await tableLinks(page);
    assert.deepEqual(links.map(l => l.slice(0, 2)), ["§ ", "§ "]);
    await page.tap(".forms-screen .links .link", links[1]);
    await page.waitFor("document.querySelector('.screen.topic')");
});

test("an adjective only definite has no short form and no comparison", async t => {
    const page = await app(t);
    await forms(page, "енглески");
    assert.doesNotMatch(await text(page), /краткая форма/);
    assert.equal(await page.eval("document.querySelector('[data-part=comp]')"), null);
    assert.equal(await page.eval("document.querySelector('[data-part=adverb]').textContent"), "енглески");
});

test("a possessive adjective has no long form, no comparison and no adverb", async t => {
    const page = await app(t);
    await forms(page, "мамин");
    assert.doesNotMatch(await text(page), /полная форма/);
    assert.equal(await page.eval("document.querySelector('[data-part=adverb]')"), null);
    assert.equal((await tableLinks(page)).length, 1, "only the declension, no comparison");
});

test("an adjective without a table keeps its topic links", async t => {
    const page = await app(t);
    await card(page, "кул");
    assert.equal(await page.eval("document.querySelector('.forms-link')"), null);
    assert.ok(await page.eval("document.querySelectorAll('.links .link').length > 0"));
});

test("a verb's grammar line keeps its aspect and leads to its table", async t => {
    const page = await app(t);
    await card(page, "радити");
    assert.equal(await page.eval("document.querySelector('.gram .forms-link').textContent"), "спряжение ›");
    assert.equal(await page.eval("document.querySelectorAll('.gram .link').length"), 2, "the aspect and the forms");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('[data-section=present]')");
    assert.deepEqual(await verbRows(page, "present"), [["ја | радим", "ми | радимо"], ["ти | радиш", "ви | радите"], ["он / она / оно | ради", "они / оне / она | раде"]]);
    assert.deepEqual((await verbRows(page, "perfect"))[0], ["ја | сам радио / радила"], "the auxiliary right after the pronoun");
    assert.equal(await note(page, "future"), "ја ћу радити = радићу");
    // Its three persons told by their pronouns in brackets, which it is said without.
    assert.deepEqual(await verbRows(page, "imperative"), [["(ти) | ради"], ["(ми) | радимо"], ["(ви) | радите"]]);
    assert.deepEqual((await verbRows(page, "future"))[0], ["радићу", "радићемо"], "a future in -ћу has no pronoun before it");
    assert.equal(await note(page, "imperative"), "не ради, немој радити");
    assert.deepEqual(await verbRows(page, "adverb"), [["радећи"]]);
    assert.equal(await page.eval("document.querySelector('[data-section=aorist]')"), null, "no aorist of an imperfective");
    assert.equal((await tableLinks(page)).length, 5, "present, perfect, future, conditional, imperative");
});

// The forms of every section start on one line, after one column of pronouns; он, она, оно each
// have their own line and their own form of the perfect, the auxiliary seen once; one form for
// the three stands across their middle. A screen reader reads each person as one line.
test("the forms of a verb stand under one another", async t => {
    const page = await app(t);
    await forms(page, "радити");
    assert.deepEqual((await verbRows(page, "perfect"))[2], ["он / она / оно | је радио / радила / радило"]);
    const o = await page.eval(`(() => {
        const box = e => e.getBoundingClientRect();
        const form = (id, row, text) => [...[...document.querySelectorAll('[data-section="' + id + '"] tr')][row]
            .querySelectorAll('b')].find(b => b.innerText.trim() === text);
        const lefts = [["present", 0, "радим"], ["present", 1, "радиш"], ["present", 2, "ради"], ["perfect", 0, "сам радио / радила"],
            ["perfect", 2, "је радио"], ["perfect", 3, "смо радили / радиле"]].map(([id, row, text]) => [text, box(form(id, row, text)).left]);
        const third = document.querySelectorAll('[data-section="perfect"] tr')[2].querySelector('td');
        const prons = [...third.querySelectorAll('.pron')].map(box), forms = [...third.querySelectorAll('b')].map(box);
        const across = document.querySelectorAll('[data-section="present"] tr')[2].querySelector('td');
        const mid = r => (r.top + r.bottom) / 2;
        return { lefts, label: third.getAttribute('aria-label'),
            ghosts: [...third.querySelectorAll('.lead')].map(l => getComputedStyle(l).visibility),
            onItsLine: prons.map((p, i) => mid(p) > forms[i].top && mid(p) < forms[i].bottom),
            down: prons.every((p, i) => i === 0 || p.top >= prons[i - 1].bottom - 1),
            across: mid(box(across.querySelector('b'))) - mid(box(across.querySelector('.prons'))),
            width: getComputedStyle(document.querySelector('.forms-screen')).getPropertyValue('--pron-w'),
            cut: [...document.querySelectorAll('.verb-table .pron')].filter(p => p.scrollWidth > p.clientWidth).map(p => p.textContent) };
    })()`);
    const start = o.lefts[0][1];
    for (const [text, left] of o.lefts) assert.ok(Math.abs(left - start) < 1, `${text}: ${left}, not ${start}`);
    assert.match(o.width, /^\d+px$/);
    assert.deepEqual(o.cut, [], "every pronoun fits its column");
    assert.equal(o.label, "он / она / оно је радио / радила / радило");
    assert.deepEqual(o.ghosts, ["visible", "hidden", "hidden"]);
    assert.deepEqual(o.onItsLine, [true, true, true]);
    assert.ok(o.down, "one pronoun under the other");
    assert.ok(Math.abs(o.across) < 1.5, `across the middle: ${o.across}`);
});

test("a perfective verb's present is said after да, and its aorist is folded", async t => {
    const page = await app(t);
    await forms(page, "урадити");
    assert.equal(await note(page, "present"), "да урадим, ако урадим");
    assert.equal(await page.eval("document.querySelector('[data-section=adverb]')"), null, "no adverb of a perfective");
    assert.equal(await page.eval("document.querySelector('details[data-section=aorist]').open"), false);
    assert.equal(await page.eval("document.querySelector('details[data-section=aorist] .verb-table').checkVisibility()"), false);
    await page.tap("details[data-section=aorist] summary");
    assert.deepEqual((await verbRows(page, "aorist"))[0], ["ја | урадих", "ми | урадисмо"]);
});

test("a reflexive verb has се after the pronoun, and after the form where there is none", async t => {
    const page = await app(t);
    await forms(page, "смејати се");
    assert.deepEqual((await verbRows(page, "present"))[0], ["ја | се смејем", "ми | се смејемо"]);
    assert.deepEqual((await verbRows(page, "perfect"))[0], ["ја | сам се смејао / смејала"]);
    assert.deepEqual((await verbRows(page, "perfect"))[2], ["он / она / оно | се смејао / смејала / смејало"]);
    assert.deepEqual((await verbRows(page, "future"))[0], ["смејаћу се", "смејаћемо се"]);
    assert.equal(await note(page, "future"), "ја ћу се смејати = смејаћу се");
    assert.deepEqual((await verbRows(page, "imperative"))[0], ["(ти) | смеј се"]);
    assert.equal(await note(page, "imperative"), "не смеј се, немој се смејати");
});

test("бити links its topics from its table and shows its other presents", async t => {
    const page = await app(t);
    await card(page, "бити");
    assert.equal(await page.eval("document.querySelector('.links')"), null, "no § links on the card of бити");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('[data-section=present]')");
    assert.match(await text(page), /неправильный глагол/);
    assert.deepEqual((await verbRows(page, "present"))[0], ["ја | сам / јесам", "ми | смо / јесмо"]);
    assert.deepEqual((await verbRows(page, "presPf"))[0], ["ја | будем", "ми | будемо"]);
    assert.deepEqual((await verbRows(page, "neg"))[0], ["ја | нисам", "ми | нисмо"]);
    const link = await page.eval("document.querySelector('[data-section=presPf] + .links')?.textContent ?? ''");
    assert.match(link, /^§ .*бити/i, "the topic of бити after its presents");
});

test("a verb only of the 3rd person has those persons and no imperative", async t => {
    const page = await app(t);
    await forms(page, "болети");
    assert.deepEqual(await verbRows(page, "present"), [["он / она / оно | боли", "они / оне / она | боле"]]);
    assert.equal(await page.eval("document.querySelector('[data-section=imperative]')"), null);
    assert.equal(await note(page, "future"), null);
});

const latin = { storage: { "reci.prefs": JSON.stringify({ deck: "sr-ru", latinFirst: true }) } };

test("a verb's table follows the Latin setting", async t => {
    const page = await app(t, latin);
    await forms(page, "радити", "raditi");
    assert.deepEqual((await verbRows(page, "present"))[0], ["ja | radim", "mi | radimo"]);
});

test("an adjective's table follows the Latin setting", async t => {
    const page = await app(t, latin);
    await forms(page, "нов", "nov");
    assert.deepEqual(await adjRow(page, "sg", "gen"), [[2, "novog / novoga"], [1, "nove"]]);
});

test("the English deck has the tables with English names", async t => {
    const page = await app(t, { lang: "de-DE" });
    assert.equal(await page.eval("import('./v216/decks.js').then(D => D.current().id)"), "sr-en");
    await card(page, "радити");
    assert.equal(await page.eval("document.querySelector('.gram .forms-link').textContent"), "conjugation ›");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('[data-section=present]')");
    assert.match(await text(page), /present tense/i);
    assert.deepEqual((await verbRows(page, "present"))[0], ["ја | радим", "ми | радимо"]);
});

for (const word of ["енглески", "одрећи се"]) {
    test(`the table of ${word} fits a narrow phone without a sideways scroll`, async t => {
        const page = await app(t);
        await page.send("Emulation.setDeviceMetricsOverride", { width: 320, height: 640, deviceScaleFactor: 2, mobile: true });
        await forms(page, word);
        await page.eval("document.querySelectorAll('details').forEach(d => (d.open = true))");
        assert.ok(await page.eval("(s => s.scrollWidth <= s.clientWidth)(document.querySelector('.forms-screen .scroll'))"));
        assert.ok(await page.eval("[...document.querySelectorAll('.forms-screen .g-table')].every(g => g.scrollWidth <= g.clientWidth)"));
    });
}
