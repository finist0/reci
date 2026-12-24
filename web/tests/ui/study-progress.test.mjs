import { openSettings, enterSection, settingsBack } from "./settings-navigation.mjs";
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

const deckCount = page => page.eval("document.querySelector('.deck-count').textContent");
const known = async page => Number((await deckCount(page)).split("/")[0]);

test("progress survives a reload and a file export and import", async t => {
    const page = await app(t);
    await page.longPress(".mark", "Знаю");
    await page.reload();
    assert.equal(await known(page), 1);

    const dir = mkdtempSync(join(tmpdir(), "reci-export-"));
    t.after(() => rmSync(dir, { recursive: true, force: true }));
    const file = join(dir, "progress.json");
    writeFileSync(file, await page.eval("import('./v219/store.js').then(S => JSON.stringify(S.exportData()))"));

    await openSettings(page, "data");
    await page.tap('[data-act="reset"]');
    await page.tap('[data-act="doreset"]');
    await settingsBack(page);
    assert.match(await page.text(), /\n0\s*\nиз \d+ слов знаю/);

    await enterSection(page, "data");
    await page.eval("document.querySelector('[data-input=importfile]').id = 'importfile'");
    const { root } = await page.send("DOM.getDocument");
    const { nodeId } = await page.send("DOM.querySelector", { nodeId: root.nodeId, selector: "#importfile" });
    await page.eval('window.confirm = message => { sessionStorage.setItem("restorePrompt", message); return true; }');
    await page.send("DOM.setFileInputFiles", { nodeId, files: [file] });
    await page.waitFor('sessionStorage.getItem("restorePrompt")?.includes("Заменит прогресс") && document.querySelector(".headword, .article-title")');
    await openSettings(page);
    assert.match(await page.text(), /\n1\s*\nиз \d+ слов знаю/);
});

test("a reload does not count the card on screen again", async t => {
    const page = await app(t);
    const shown = () => page.eval("import('./v219/repo.js').then(R => [R.current().key, R.progress(R.current()).seen, R.todayCount()])");
    // A reload while the showing is still being saved counts it once more, by design.
    await page.eval("import('./v219/store.js').then(S => S.prefsWritten())");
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
    assert.equal(await page.eval("import('./v219/repo.js').then(R => R.progress(R.current()).phase)"), 1);
});

test("a learnt word is ticked in a list", async t => {
    const page = await app(t);
    await page.eval(`import('./v219/repo.js').then(R => { const w = R.current(); R.toggleFav(w); R.answer(w, 3, true); })`);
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
