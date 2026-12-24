// The stored tables of pronouns, numerals and Russian words: the way to them from the card, what they show and
// where they lead; an ordinal numeral is declined as an adjective.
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

// The rows of a section as [label, cells], a cell [colspan, text]; the label of a section with the
// three genders is the full name on the line above its forms.
const rows = (page, id) => page.eval(`[...document.querySelectorAll('[data-section="${id}"] tr[data-case]')].map(r => [
    (r.querySelector('th') ?? r.previousElementSibling.querySelector('th')).innerText.trim(),
    [...r.querySelectorAll('td')].map(e => [+e.getAttribute("colspan"), e.innerText.replace(/\\s+/g, " ").trim()]),
])`);
const tableLinks = page => page.eval("[...document.querySelectorAll('.forms-screen .links .link')].map(e => e.textContent)");

test("a personal pronoun's grammar line leads to its cases instead of the topic links", async t => {
    const page = await app(t);
    await card(page, "ја");
    assert.equal(await page.eval("document.querySelector('.gram .forms-link').textContent"), "склонение ›");
    assert.equal(await page.eval("document.querySelector('.links')"), null, "no § links under a pronoun with a table");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.stored-table')");
    assert.deepEqual(await rows(page, "cases"), [
        ["им.", [[1, "ја"]]], ["род.", [[1, "мене / ме"]]], ["дат.", [[1, "мени / ми"]]], ["вин.", [[1, "мене / ме"]]],
        ["твор.", [[1, "мном"]]], ["местн.", [[1, "мени"]]],
    ]);
    assert.equal(await page.eval("document.querySelector('.stored-table thead')"), null, "one number, no heads");
    assert.equal(await page.eval("document.querySelector('.stored-table tr[data-case=gen] th').getAttribute('aria-label')"), "родительный");
    assert.equal(await page.eval("document.querySelector('[data-note=clitics]').textContent"),
        "Краткие формы не ставят после предлога и в начале фразы: без мене, према њему");
    const links = await tableLinks(page);
    assert.equal(links.length, 2, "pronouns and clitics");
    await page.tap(".forms-screen .links .link", links[0]);
    await page.waitFor("document.querySelector('.screen.topic')");
});

test("a possessive pronoun shows its genders, the forms they share once, and the accusative of a living being", async t => {
    const page = await app(t);
    await forms(page, "мој");
    const sg = await rows(page, "sg");
    assert.deepEqual(sg[0], ["именительный", [[1, "мој"], [1, "моје"], [1, "моја"]]]);
    assert.deepEqual(sg[1], ["родительный", [[2, "мог / мога / мојег / мојега"], [1, "моје"]]]);
    assert.deepEqual(sg[3], ["винительный", [[1, "мој (град) мог / мога / мојег / мојега (брата)"], [1, "моје"], [1, "моју"]]]);
    assert.equal(sg.length, 6, "no vocative row");
    assert.deepEqual((await rows(page, "pl"))[1], ["родительный", [[3, "мојих"]]]);
    assert.match(await page.eval("document.querySelector('.forms-screen').innerText"), /Единственное число[\s\S]*Множественное число/i);
});

test("он shows the three genders of the singular with their clitics", async t => {
    const page = await app(t);
    await forms(page, "он");
    assert.deepEqual((await rows(page, "sg"))[3], ["винительный", [[2, "њега / га"], [1, "њу / је / ју"]]]);
    assert.equal(await page.eval("document.querySelectorAll('.forms-screen .label').length"), 0, "one section, no title");
});

test("оба shows only its plural, the masculine and the neuter as one", async t => {
    const page = await app(t);
    await forms(page, "оба");
    assert.deepEqual((await rows(page, "pl"))[1], ["родительный", [[2, "обају"], [1, "обеју"]]]);
    assert.equal(await page.eval("document.querySelector('[data-note=numerals] .sr-text').textContent"), "са оба брата");
});

// The forms that stand out of their cells.
const OUTSIDE = `[...document.querySelectorAll('.stored-table td')].flatMap(td => {
    const cell = td.getBoundingClientRect();
    return [...td.querySelectorAll('.nw')].filter(e => [...e.getClientRects()].some(r => r.left < cell.left || r.right > cell.right + 0.5)).map(e => e.textContent);
})`;

for (const width of [320, 390]) {
    for (const word of ["мој", "никакав", "његов"]) {
        test(`every form of ${word} stays in its cell on a screen of ${width} px`, async t => {
            const page = await app(t);
            await page.send("Emulation.setDeviceMetricsOverride", { width, height: 700, deviceScaleFactor: 2, mobile: true });
            await forms(page, word);
            assert.deepEqual(await page.eval(OUTSIDE), []);
            assert.ok(await page.eval("[...document.querySelectorAll('.stored-table')].every(g => g.scrollWidth <= g.clientWidth)"));
        });
    }
}

test("the table follows the Latin setting", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ deck: "sr-ru", latinFirst: true }) } });
    await forms(page, "ја", "ja");
    assert.deepEqual((await rows(page, "cases"))[1], ["род.", [[1, "mene / me"]]]);
});

test("an ordinal numeral has the table of an adjective", async t => {
    const page = await app(t);
    await forms(page, "трећи");
    await page.waitFor("document.querySelector('.adj-table')");
    assert.match(await page.eval("document.querySelector('.forms-screen').innerText"), /трећи град · треће село · трећа кућа/);
});

test("a numeral without forms has no way to a table", async t => {
    const page = await app(t);
    await card(page, "неколико");
    assert.equal(await page.eval("document.querySelector('.forms-link')"), null);
});

const russian = (t, prefs = {}) => app(t, { storage: { "reci.prefs": JSON.stringify({ deck: "ru-sr", ...prefs }) } });
// The card of a Russian word by its key, whatever the search shows it as.
async function russianCard(page, key) {
    await page.tap('[data-act="search"]');
    await page.type(key);
    await page.waitFor(`[...document.querySelectorAll(".row-word")].some(e => e.textContent.replace(/\u0301/g, "") === ${JSON.stringify(key)})`);
    const shown = await page.eval(`[...document.querySelectorAll(".row-word")].find(e => e.textContent.replace(/\u0301/g, "") === ${JSON.stringify(key)}).textContent`);
    await page.tap(".row-word", shown);
    await page.waitFor("document.querySelector('.forms-link')");
}

async function russianForms(page, key) {
    await russianCard(page, key);
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.stored-table')");
}

test("a Russian noun shows both numbers with their stress, a verb its persons", async t => {
    const page = await russian(t);
    await russianForms(page, "дом");
    const cases = await rows(page, "cases");
    assert.deepEqual(cases[1][1], [[1, "до\u0301ма"], [1, "домо\u0301в"]]);
    assert.equal(cases.length, 7, "with the second locative");
    await page.open(server.url);
    await russianForms(page, "читать");
    assert.deepEqual((await rows(page, "pres"))[2], ["он / она / оно", [[1, "чита\u0301ет"]]]);
    assert.deepEqual((await rows(page, "fut"))[0], ["я", [[1, "бу\u0301ду чита\u0301ть"]]]);
    assert.deepEqual(page.errors, []);
});

test("a Russian table has no stress marks where the setting hides them", async t => {
    const page = await russian(t, { accentMode: 2 });
    await russianForms(page, "дом");
    assert.deepEqual((await rows(page, "cases"))[1][1], [[1, "дома"], [1, "домов"]]);
});

for (const word of ["новый", "преподаватель", "читать", "два"]) {
    test(`every form of the Russian ${word} stays in its cell on a screen of 320 px`, async t => {
        const page = await russian(t);
        await page.send("Emulation.setDeviceMetricsOverride", { width: 320, height: 700, deviceScaleFactor: 2, mobile: true });
        await russianForms(page, word);
        assert.deepEqual(await page.eval(OUTSIDE), []);
        assert.ok(await page.eval("[...document.querySelectorAll('.stored-table')].every(g => g.scrollWidth <= g.clientWidth)"));
    });
}

// A page on the card of дом with the tables of the Russian words held back, and what lets them in:
// it answers the request and waits until the page has them.
async function held(t) {
    let release;
    const gate = new Promise(r => (release = r));
    const own = await serve({ intercept: (req, res) => {
        if (!req.url.endsWith("forms-ru.json") || req.held) return false;
        req.held = true;
        gate.then(() => own.handle(req, res));
        return true;
    } });
    t.after(() => own.close());
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ deck: "ru-sr" }) } });
    t.after(() => page.close());
    await page.open(own.url);
    await russianCard(page, "дом");
    return { page, release: () => (release(), page.eval("import('./v221/repo.js').then(R => R.loadTables())")) };
}

const finger = (page, type, at) => page.send("Input.dispatchTouchEvent", { type, touchPoints: at ? [at] : [] });
const PLACES = "JSON.stringify([...document.querySelectorAll('.screen *')].map(e => { const r = e.getBoundingClientRect(); return [e.className, r.x, r.y, r.width, r.height]; }))";

test("the tables come in under a finger on the card: nothing moves and the press counts", async t => {
    const { page, release } = await held(t);
    await finger(page, "touchStart", await page.point(".forms-link"));
    const before = await page.eval(PLACES);
    await release();
    assert.equal(await page.eval(PLACES), before);
    await finger(page, "touchEnd");
    await page.waitFor("document.querySelector('.stored-table')");
});

test("a table opened before the tables are in says so and comes in its place", async t => {
    const { page, release } = await held(t);
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.forms-wait')?.textContent === 'Таблица загружается…'");
    await finger(page, "touchStart", await page.point(".forms-screen [data-act=back]"));
    await release();
    await page.waitFor("document.querySelector('.stored-table')");
    assert.equal(await page.eval("document.querySelector('.forms-wait')"), null);
    assert.deepEqual((await rows(page, "cases"))[1][1], [[1, "до\u0301ма"], [1, "домо\u0301в"]]);
    await finger(page, "touchEnd");
    await page.waitFor("!document.querySelector('.forms-screen') && document.querySelector('.headword')");
    assert.deepEqual(page.errors, []);
});

test("a table that does not load says so and loads when opened again", async t => {
    let broken = true;
    const own = await serve({ intercept: (req, res) => {
        if (!broken || !req.url.endsWith("forms-ru.json")) return false;
        res.writeHead(503);
        res.end();
        return true;
    } });
    t.after(() => own.close());
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ deck: "ru-sr" }) } });
    t.after(() => page.close());
    await page.open(own.url);
    await russianCard(page, "дом");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.forms-wait')?.textContent.startsWith('Не удалось загрузить таблицу')");
    broken = false;
    await page.tap(".forms-screen [data-act=back]");
    await page.tap(".forms-link");
    await page.waitFor("document.querySelector('.stored-table')");
});
