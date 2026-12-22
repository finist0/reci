// UI tests of the web app in a phone-sized headless Chrome.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { confirmPreview, openSettings, enterSection, settingsBack } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { writeFileSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

// A fresh browser profile per test: no progress, no settings, no cache.
async function app(t) {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

const currentKey = page => page.eval("import('./v216/repo.js').then(R => R.current()?.key)");
const deckCount = page => page.eval("document.querySelector('.deck-count').textContent");
const known = async page => Number((await deckCount(page)).split("/")[0]);

test("opens on the most frequent word of the default levels", async t => {
    const page = await app(t);
    const expected = await page.eval("import('./v216/repo.js').then(R => R.words.find(w => w.level === 3 || w.level === 4).key)");
    assert.equal(await currentKey(page), expected);
    assert.equal(await page.eval("document.title"), "НЕРодная речь");
    assert.deepEqual(page.errors, []);
});

test("search keeps the keyboard focus and finds by Latin spelling and, with «Перевод», by translation", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    await page.type("kuć");
    assert.equal(await page.eval("document.activeElement?.dataset?.input"), "search");
    assert.ok((await page.eval("[...document.querySelectorAll('.row-word')].map(e => e.textContent)")).includes("кућа"));
    await page.tap('[data-act="intext"]');
    await page.tap('[data-act="dir"][data-arg="ru"]');
    await page.eval("(() => { const i = document.querySelector('[data-input=search]'); i.focus(); i.select(); })()");
    await page.type("дом");
    const words = await page.eval("[...document.querySelectorAll('.row-word')].map(e => e.textContent)");
    assert.ok(words.includes("кућа"), `no кућа among ${words.slice(0, 5)}`);
});

test("a verb's aspect is linked from its grammar line, with no row of links under it", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.type("погинути");
    await page.tap(".row-word", "погинути");
    await page.waitFor("document.querySelector('.gram .link')");
    assert.equal(await page.eval("document.querySelector('.gram .link').textContent"), "§ Вид глагола");
    assert.equal(await page.eval("document.querySelector('.links')"), null);
    assert.doesNotMatch(await page.text(), /Настоящее время/);
    await page.tap(".gram .link");
    await page.waitFor("/Виды те же, что в русском/.test(document.getElementById('app').innerText)");
});

test("the reference lists the phrases with their meaning", async t => {
    const page = await app(t);
    await page.tap('[data-act="ref"]');
    await page.tap('[data-act="tab"]', "Выражения");
    await page.tap('[data-input="grammar"]');
    await page.type("мачка ти");
    const tiles = await page.eval("[...document.querySelectorAll('.tile')].map(e => e.innerText)");
    assert.deepEqual(tiles, ["мачка ти је појела језик\nКошка язык съела? (почему молчишь?)"]);
    await page.tap(".tile");
    await page.waitFor("/Что такое, кошка язык съела\\?/.test(document.getElementById('app').innerText)");
});

test("search offers the Serbian letters a keyboard lacks, typed where the cursor is", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    const rows = await page.eval("[...document.querySelectorAll('.letters')].map(r => r.querySelector('.alphabet').textContent + ':' + [...r.querySelectorAll('.letter')].map(e => e.textContent).join(''))");
    assert.deepEqual(rows, ["ћирилица:ђјљњћџ", "latinica:čćđšž"]);
    await page.type("куа");
    await page.eval("document.querySelector('[data-input=search]').setSelectionRange(2, 2)");
    // A press on a letter keeps the focus where it is, so a phone keeps its keyboard up.
    assert.ok(await page.eval(`(() => {
        const ev = new PointerEvent("pointerdown", { bubbles: true, cancelable: true });
        document.querySelector('[data-act="letter"]').dispatchEvent(ev);
        return ev.defaultPrevented;
    })()`));
    await page.tap('[data-act="letter"][data-arg="ћ"]');
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "кућа");
    assert.equal(await page.eval("document.activeElement?.dataset?.input"), "search");
    assert.ok((await page.eval("[...document.querySelectorAll('.row-word')].map(e => e.textContent)")).includes("кућа"));
    await page.tap('[data-act="dir"][data-arg="ru"]');
    assert.equal(await page.eval("document.querySelectorAll('.letter').length"), 0);
});

test("on a narrow phone the letter rows scroll, not the page", async t => {
    const page = await app(t);
    await page.send("Emulation.setDeviceMetricsOverride", { width: 320, height: 640, deviceScaleFactor: 2, mobile: true });
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    const row = "document.querySelector('.letters')";
    assert.ok(await page.eval(`${row}.scrollWidth > ${row}.clientWidth`), "the Cyrillic row is wider than the phone");
    assert.ok(await page.eval("document.documentElement.scrollWidth <= innerWidth"), "the page does not scroll sideways");
    await page.tap('[data-act="letter"][data-arg="џ"]');
    assert.ok(await page.eval(`${row}.scrollLeft > 0`), "the row scrolled to its last letter");
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "џ");
});

test("progress survives a reload and a file export and import", async t => {
    const page = await app(t);
    await page.longPress(".mark", "Знаю");
    await page.reload();
    assert.equal(await known(page), 1);

    const dir = mkdtempSync(join(tmpdir(), "reci-export-"));
    t.after(() => rmSync(dir, { recursive: true, force: true }));
    const file = join(dir, "progress.json");
    writeFileSync(file, await page.eval("import('./v216/store.js').then(S => JSON.stringify(S.exportData()))"));

    await openSettings(page, "data");
    await page.tap('[data-act="reset"]');
    await page.tap('[data-act="doreset"]');
    await settingsBack(page);
    assert.match(await page.text(), /\n0\s*\nиз \d+ слов знаю/);

    await enterSection(page, "data");
    await page.eval("document.querySelector('[data-input=importfile]').id = 'importfile'");
    const { root } = await page.send("DOM.getDocument");
    const { nodeId } = await page.send("DOM.querySelector", { nodeId: root.nodeId, selector: "#importfile" });
    await page.send("DOM.setFileInputFiles", { nodeId, files: [file] });
    await page.waitFor("/Загружен прогресс/.test(document.getElementById('app').innerText)");
    await settingsBack(page);
    assert.match(await page.text(), /\n1\s*\nиз \d+ слов знаю/);
});

test("a reload does not count the card on screen again", async t => {
    const page = await app(t);
    const shown = () => page.eval("import('./v216/repo.js').then(R => [R.current().key, R.progress(R.current()).seen, R.todayCount()])");
    const before = await shown();
    await page.reload();
    assert.deepEqual(await shown(), before);
});

test("an answer survives a reload and can still be changed", async t => {
    const page = await app(t);
    await page.tap(".mark", "Знаю");
    await page.reload();
    assert.equal(await page.eval("document.querySelector('.mark.on')?.textContent.trim()"), "Знаю");
    await page.tap(".mark", "Не знаю");
    assert.equal(await page.eval("import('./v216/repo.js').then(R => R.progress(R.current()).phase)"), 1);
});

test("a learnt word is ticked in a list", async t => {
    const page = await app(t);
    await page.eval(`import('./v216/repo.js').then(R => { const w = R.current(); R.toggleFav(w); R.answer(w, 3, true); })`);
    await page.longPress(".star");
    await page.waitFor("/Избранное · 1/.test(document.body.innerText)");
    const word = await page.eval("document.querySelector('.list .row-word').textContent");
    assert.equal(await page.eval("document.querySelector('.list .row-tick')?.getAttribute('aria-label')"), `Выучено: ${word}`);
    assert.equal(await page.eval("document.querySelector('.list .row-tick').getAttribute('aria-checked')"), "true");
    assert.ok(await page.eval("!!document.querySelector('.list .row-tick svg')"));
    assert.ok(!(await page.eval("!!document.querySelector('.list .dot')")), "no dot for a learnt word");
});

test("article cards ask whether to show them again", async t => {
    const page = await app(t);
    for (let i = 0; i < 6 && !(await page.eval("!!document.querySelector('.article-title')")); i++) {
        await page.tap('[data-act="next"]');
    }
    const buttons = await page.eval("[...document.querySelectorAll('.mark')].map(e => e.textContent.trim())");
    assert.deepEqual(buttons, ["Перечитать позже", "Не показывать"]);
    assert.equal(await page.eval("document.querySelectorAll('.mark[data-long]').length"), 0);
});

test("a dark theme recolours the page", async t => {
    const page = await app(t);
    await openSettings(page, "themes");
    await page.tap('[data-act="theme"]', "Ноћ");
    await confirmPreview(page);
    assert.equal(await page.eval("getComputedStyle(document.documentElement).getPropertyValue('--bg').trim()"), "#14161B");
    assert.equal(await page.eval("document.querySelector('meta[name=theme-color]').content"), "#14161B");
});

test("the app starts offline from the service worker cache", async t => {
    const page = await app(t);
    await page.waitFor("navigator.serviceWorker.controller || false", 30000).catch(async () => {
        await page.reload();
        await page.waitFor("navigator.serviceWorker.controller", 30000);
    });
    await page.waitFor("caches.match(new URL('v216/anki/library-backup.js',location.href))", 30000);
    await page.offline(true);
    await page.reload();
    assert.ok(await page.eval("!!document.querySelector('.headword, .article-title')"));
});
