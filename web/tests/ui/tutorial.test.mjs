// UI tests of the in-app help (Settings -> How to use): what it shows for the web, this deck and
// these settings. Its links to the tours and «Показать туры заново» are in tours.test.mjs.
// Usage: node --test web/tests/ui/tutorial.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { openSettings } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, opts = {}) {
    const page = await launch(opts);
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

const helpText = page => page.eval("document.querySelector('.screen.howto')?.textContent ?? ''");

async function openHelp(page) {
    await openSettings(page);
    await page.tap('[data-act="howto"]');
    await page.waitFor("document.querySelector('.screen.howto .help-card')");
}

// The page as it looks, to be looked at, when SHOTS names a directory.
async function shot(page, name) {
    if (!process.env.SHOTS) return;
    const { data } = await page.send("Page.captureScreenshot", { format: "png" });
    writeFileSync(join(process.env.SHOTS, `help-web-${name}.png`), Buffer.from(data, "base64"));
}

test("the help is the first row of the settings and keeps to the web and the deck", async t => {
    const page = await app(t);
    await openSettings(page);
    // The row above it belongs to the card with the progress.
    assert.deepEqual(await page.eval("[...document.querySelectorAll('.screen.settings .setting')].slice(0, 2).map(row => row.dataset.arg || row.dataset.act)"), ["progress", "howto"]);
    await page.tap('[data-act="howto"]');
    await page.waitFor("document.querySelector('.screen.howto .help-card')");
    const text = await helpText(page);
    assert.match(text, /Карточка/);
    assert.match(text, /Удерживайте «Знаю» — слово сразу станет выученным/);
    assert.match(text, /Shift\+F10/);
    assert.match(text, /очистка данных сайта/);
    assert.match(text, /«§» — правило в справочнике/);
    assert.match(text, /Нажмите на любое слово примера/);
    // Android and the iPhone have their own lines; the web has no lock screen. It has the tours.
    assert.doesNotMatch(text, /Поверх других окон|Card Wallpaper|Экран блокировки|«Скопировать»/);
    assert.match(text, /Как работают туры\?/);
    assert.match(text, /Показать туры заново/);
    // Nothing obvious.
    assert.doesNotMatch(text, /«‹»|ответ на них можно поменять/);
    assert.deepEqual(page.errors, []);
});

// Each question a card: the question a heading that names the card, its answer under it; the
// sections are headings over their cards.
test("the help is questions on cards in sections", async t => {
    const page = await app(t);
    await openHelp(page);
    const cards = await page.eval(`[...document.querySelectorAll('.screen.howto .help-card')].map(c => ({
        q: c.querySelector('h3.help-q')?.textContent ?? '',
        named: document.getElementById(c.getAttribute('aria-labelledby')) === c.querySelector('h3'),
        answers: c.querySelectorAll('p.help-a').length,
        bg: getComputedStyle(c).backgroundColor,
        radius: parseFloat(getComputedStyle(c).borderTopLeftRadius),
    }))`);
    assert.ok(cards.length >= 20, `${cards.length} cards`);
    for (const c of cards) {
        assert.match(c.q, /\?$/);
        assert.ok(c.named, c.q);
        assert.ok(c.answers >= 1, c.q);
        assert.ok(c.radius > 0, c.q);
        assert.notEqual(c.bg, "rgba(0, 0, 0, 0)", c.q);
    }
    // A gap between two cards.
    const gap = await page.eval(`(() => { const [a, b] = document.querySelectorAll('.screen.howto .help-card');
        return b.getBoundingClientRect().top - a.getBoundingClientRect().bottom; })()`);
    assert.ok(gap >= 6, `gap ${gap}`);
    const sections = await page.eval("[...document.querySelectorAll('.screen.howto h2.help-title')].map(h => h.textContent)");
    assert.ok(sections.includes("Карточка") && sections.includes("Поиск"), sections.join());
    assert.ok(!sections.includes("Экран блокировки"));
    await shot(page, "top");
    await page.eval("document.querySelector('.screen.howto .scroll').scrollTop = 1400");
    await shot(page, "middle");
    assert.deepEqual(page.errors, []);
});

test("without the answer buttons the help drops what they do", async t => {
    const page = await app(t);
    await page.eval("import('./v219/store.js').then(S => S.setPref('useMarks', false))");
    await openHelp(page);
    const text = await helpText(page);
    assert.match(text, /Каждая пятая карточка/);
    assert.doesNotMatch(text, /Три «Знаю» подряд|Удерживайте «Знаю»|«Не показывать»/);
});

test("without the checks of learned words the help says nothing of them", async t => {
    const page = await app(t);
    await page.eval("import('./v219/store.js').then(S => S.setPref('reviewKnown', false))");
    await openHelp(page);
    const text = await helpText(page);
    assert.match(text, /Удерживайте «Знаю» — слово сразу станет выученным/);
    assert.doesNotMatch(text, /через три недели|[Нн]а проверке/);
});

test("the help of ru-sr names the rules, and the phrases only when it has some", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ deck: "ru-sr", uiLang: "ru" }) } });
    await openHelp(page);
    const phrases = await page.eval("import('./v219/repo.js').then(R => R.words.some(w => w.pos === 'phrase'))");
    const card = await page.eval("[...document.querySelectorAll('.help-card')].find(c => c.textContent.includes('Что есть в справочнике?')).textContent");
    assert.match(card, /Правила грамматики\./);
    assert.match(card, /Разборы похожих слов и заметки\./);
    assert.equal(/Выражения\./.test(card), phrases);
});

test("the help of a deck without a grammar reference leaves the rules out", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.eval("document.querySelector('[data-menu=target]').value = 'ru'; document.querySelector('[data-menu=target]').dispatchEvent(new Event('change', { bubbles: true }))");
    await page.waitFor("import('./v219/decks.js').then(D => D.current().target === 'ru')");
    // ru-sr has a reference; ru-en, sharing its progress, still has none.
    await page.eval("document.querySelector('[data-menu=native]').value = 'en'; document.querySelector('[data-menu=native]').dispatchEvent(new Event('change', { bubbles: true }))");
    await page.waitFor("import('./v219/decks.js').then(D => D.current().id === 'ru-en')");
    await page.tap('[data-act="howto"]');
    await page.waitFor("document.querySelector('.screen.howto .help-card')");
    const text = await helpText(page);
    assert.doesNotMatch(text, /«§»|латиницей|Правила грамматики/);
    assert.match(text, /«склонение» в строке грамматики — таблица всех форм слова/);
    assert.match(text, /«≈» — чем похожие слова отличаются/);
    assert.match(text, /Разборы похожих слов и заметки/);
});
