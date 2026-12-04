// UI tests of the in-app tutorial: its state on the device, the help page, the hints and the tour.
// Usage: node --test web/tests/ui/tutorial.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { serve, launch } from "./chrome.mjs";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../../..");
const words = JSON.parse(readFileSync(resolve(ROOT, "app/app/src/main/assets/words.json"), "utf-8"));

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, opts = {}) {
    const page = await launch({ tutorial: true, ...opts });
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

// The progress of an earlier user: `n` words shown, the first of them learned.
const progress = n => JSON.stringify(Object.fromEntries(words.slice(0, n).map((w, i) =>
    [w.key, { state: i === 0 ? 3 : 0, fav: false, seen: 1, last: 1, due: 0, step: 0, phase: 1, streak: 0, showAt: 0 }])));

const state = page => page.eval("(() => { const v = localStorage.getItem('reci.tutorial'); return v && v !== 'off' ? JSON.parse(v) : v; })()");
const settled = page => page.waitFor("(() => { const v = localStorage.getItem('reci.tutorial'); return v && v !== 'off' && JSON.parse(v).exp !== null; })()");

test("other UI tests see no tutorial: its state is off", async t => {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    assert.equal(await state(page), "off");
});

test("a first start begins the tutorial of a new user", async t => {
    const page = await app(t);
    await settled(page);
    const s = await state(page);
    assert.equal(s.exp, false);
    assert.equal(s.left, 2);
    assert.deepEqual(s.done, []);
    assert.deepEqual(page.errors, []);
});

test("an earlier user with progress gets one invitation and only the hints of new things", async t => {
    const page = await app(t, { storage: { "reci.progress": progress(25) } });
    await settled(page);
    const s = await state(page);
    assert.equal(s.exp, true);
    assert.equal(s.left, 1);
    assert.deepEqual([...s.done].sort(), ["article", "check", "links"]);
});

test("an earlier user with little progress is new to the tutorial", async t => {
    const page = await app(t, { storage: { "reci.progress": progress(5) } });
    await settled(page);
    assert.equal((await state(page)).exp, false);
});

test("a file with progress loaded on a new device makes a user who knows the app", async t => {
    const page = await app(t);
    await settled(page);
    const dir = mkdtempSync(join(tmpdir(), "reci-export-"));
    t.after(() => rmSync(dir, { recursive: true, force: true }));
    const file = join(dir, "progress.json");
    writeFileSync(file, JSON.stringify({ app: "reci", format: 1, prefs: {}, progress: JSON.parse(progress(30)) }));
    await page.tap('[data-act="settings"]');
    await page.eval("document.querySelector('[data-input=importfile]').id = 'importfile'");
    const { root } = await page.send("DOM.getDocument");
    const { nodeId } = await page.send("DOM.querySelector", { nodeId: root.nodeId, selector: "#importfile" });
    await page.send("DOM.setFileInputFiles", { nodeId, files: [file] });
    await page.waitFor("/Загружен прогресс/.test(document.getElementById('app').innerText)");
    const s = await state(page);
    assert.equal(s.exp, true);
    assert.equal(s.left, 1);
    // The settings of the file are not the tutorial's: its state stays on the device.
    assert.ok(s.done.includes("article"));
});

// --- Settings → How to use ---

const helpText = page => page.eval("document.querySelector('.screen.howto')?.textContent ?? ''");

async function openHelp(page) {
    await page.tap('[data-act="settings"]');
    await page.tap('[data-act="howto"]');
    await page.waitFor("document.querySelector('.screen.howto .help-line')");
}

test("the help is the first row of the settings and keeps to the web and the deck", async t => {
    const page = await app(t);
    await page.tap('[data-act="settings"]');
    assert.equal(await page.eval("document.querySelector('.screen.settings .setting')?.dataset.act"), "howto");
    await page.tap('[data-act="howto"]');
    await page.waitFor("document.querySelector('.screen.howto .help-line')");
    const text = await helpText(page);
    assert.match(text, /Ответы и расписание/);
    assert.match(text, /Удерживайте «Знаю», если слово уже знакомо/);
    assert.match(text, /Shift\+F10/);
    assert.match(text, /Прогресс хранится в этом браузере/);
    assert.match(text, /«§» — правило в справочнике/);
    // Android and the iPhone have their own lines; the web has no lock screen.
    assert.doesNotMatch(text, /Поверх других окон|Card Wallpaper|Экран блокировки/);
    // "Show" is read with its line.
    assert.match(await page.eval("document.getElementById(document.querySelector('.help-show').getAttribute('aria-describedby'))?.textContent ?? ''"),
        /Удерживайте «Знаю»/);
    assert.deepEqual(page.errors, []);
});

test("without the answer buttons the help drops what they do", async t => {
    const page = await app(t);
    await page.eval("import('./js/store.js').then(S => S.setPref('useMarks', false))");
    await openHelp(page);
    const text = await helpText(page);
    assert.match(text, /Каждая пятая карточка/);
    assert.doesNotMatch(text, /трёх «Знаю» подряд|Удерживайте «Знаю»|«Не показывать»/);
});

test("without the checks of learned words the help says nothing of them", async t => {
    const page = await app(t);
    await page.eval("import('./js/store.js').then(S => S.setPref('reviewKnown', false))");
    await openHelp(page);
    const text = await helpText(page);
    assert.match(text, /Удерживайте «Знаю», если слово уже знакомо/);
    assert.doesNotMatch(text, /через три недели|[Нн]а проверке/);
});

test("the help of a deck without a grammar reference leaves the rules out", async t => {
    const page = await app(t);
    await page.tap('[data-act="settings"]');
    await page.eval("document.querySelector('[data-menu=target]').value = 'ru'; document.querySelector('[data-menu=target]').dispatchEvent(new Event('change', { bubbles: true }))");
    await page.waitFor("import('./js/decks.js').then(D => D.current().target === 'ru')");
    await page.tap('[data-act="howto"]');
    await page.waitFor("document.querySelector('.screen.howto .help-line')");
    const text = await helpText(page);
    assert.doesNotMatch(text, /«§»|склонение|латиницей/);
    assert.match(text, /«≈» — разбор похожих слов/);
});

test("Show opens the screen the line speaks of", async t => {
    const page = await app(t);
    await openHelp(page);
    await page.tap('[data-show="screen:categories"]');
    await page.waitFor("document.querySelector('.screen.categories')");
    await page.eval("history.back()");
    await page.waitFor("document.querySelector('.screen.howto')");
    await page.tap('[data-show="screen:search"]');
    await page.waitFor("document.querySelector('.screen.search')");
});

test("Show the hints again brings back every hint and keeps the invitation", async t => {
    const page = await app(t);
    await settled(page);
    await page.eval(`(async () => {
        const S = await import('./js/store.js');
        S.setPrefs({ hintDone: true, newKnownCount: 30, favHints: 2, favHintAt: 5 });
        const T = await import('./js/tutorial.js');
        T.save(T.toured(T.closed(T.load(), "article")));
    })()`);
    await openHelp(page);
    await page.tap('[data-act="showhints"]');
    assert.match(await helpText(page), /Подсказки снова будут показываться/);
    const prefs = await page.eval("import('./js/store.js').then(S => [S.prefs.hintDone, S.prefs.newKnownCount, S.prefs.favHints])");
    assert.deepEqual(prefs, [false, 0, 0]);
    const s = await state(page);
    assert.deepEqual(s.done, []);
    assert.equal(s.left, 0);
});

test("the help and its button work without a tutorial state", async t => {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    await openHelp(page);
    await page.tap('[data-act="showhints"]');
    assert.equal(await state(page), "off");
    assert.deepEqual(page.errors, []);
});

// --- The hints at a first meeting ---

// A newcomer's state with the hints named spent: one hint a day, and the one a test waits for
// must be the first.
const newcomer = (...spent) => JSON.stringify({ start: 0, exp: false, left: 0, at: 0, done: spent, shown: {}, hday: -1, hcard: -1 });

const hint = (page, id) => page.eval(`!!document.querySelector('[data-hint="${id}"]')`);

async function nextUntil(page, expr, n = 12) {
    for (let i = 0; i < n && !(await page.eval(expr)); i++) await page.tap('[data-act="next"]');
    assert.ok(await page.eval(expr), `not within ${n} cards: ${expr}`);
}

const article = "import('./js/repo.js').then(R => R.isArticle(R.current()))";

test("an article brings its hint, read out; a closed hint stays away", async t => {
    const page = await app(t, { storage: { "reci.tutorial": newcomer("links", "check") } });
    await page.waitFor("document.querySelector('.card-wrap')");
    await page.sleep(300);
    await nextUntil(page, article);
    await page.waitFor(`document.querySelector('[data-hint="article"]')`);
    assert.match(await page.eval("document.querySelector('[data-announcer]').textContent"), /Статью читают/);
    await page.tap('[data-act="hintoff"]');
    assert.equal(await hint(page, "article"), false);
    assert.ok((await state(page)).done.includes("article"));
});

test("without the answer buttons an article brings no hint and spends no day", async t => {
    // The hint speaks of "Don't show", one of the answer buttons.
    const page = await app(t, { storage: { "reci.tutorial": newcomer("links", "check"), "reci.prefs": JSON.stringify({ useMarks: false }) } });
    await page.waitFor("document.querySelector('.card-wrap')");
    await page.sleep(300);
    await nextUntil(page, article);
    await page.sleep(300);
    assert.equal(await hint(page, "article"), false);
    assert.equal((await state(page)).hday, -1);
});

test("the first card with a link brings its hint and the next one none", async t => {
    const page = await app(t, { storage: { "reci.tutorial": newcomer("article", "check") } });
    await page.waitFor("document.querySelector('.card-wrap')");
    await page.sleep(300);
    await nextUntil(page, `!!document.querySelector('[data-hint="links"]')`);
    assert.ok(await page.eval("import('./js/repo.js').then(R => R.linksOut(R.current()))"));
    await page.tap('[data-act="next"]');
    assert.equal(await hint(page, "links"), false);
});

test("without a tutorial state no hint comes", async t => {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    await nextUntil(page, article);
    await page.sleep(300);
    assert.equal(await page.eval("!!document.querySelector('.tut-hint')"), false);
});

test("an updated user is told about the new search only", async t => {
    // An update from a version with the news seen already: the news would hold the hints.
    const page = await app(t, { storage: { "reci.progress": progress(25), "reci.whatsNewSeen": "999" } });
    await settled(page);
    await page.tap('[data-act="search"]');
    await page.waitFor(`document.querySelector('[data-hint="search"]')`);
    await page.tap('[data-act="hintoff"]');
    assert.equal(await hint(page, "search"), false);
});

test("the news of an update keep the hints away at that start", async t => {
    const news = await serve({ files: {
        "/app/app/build.gradle.kts": 'versionName = "9.9"\n',
        "/app/app/src/main/assets/whatsnew.json": JSON.stringify([{ version: "9.9", items: [{ text: "Новое в 9.9" }] }]),
    } });
    t.after(() => news.close());
    const page = await launch({ tutorial: true, storage: { "reci.whatsNewSeen": "9.8", "reci.tutorial": newcomer("links", "check") } });
    t.after(() => page.close());
    await page.open(news.url);
    await page.waitFor("document.querySelector('.news')");
    await page.tap(".news button", "Понятно");
    await nextUntil(page, article);
    await page.sleep(300);
    assert.equal(await hint(page, "article"), false);
});
