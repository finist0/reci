// The card screen when the browser refuses to store the progress.

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

const warning = page => page.eval("document.querySelector('.tip.warn')?.textContent.trim() ?? ''");

test("a refused write shows a warning that saves the progress to a file; it goes once writes work", async t => {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    assert.equal(await warning(page), "");
    await page.eval(`(() => {
        window.realSetItem = Storage.prototype.setItem;
        Storage.prototype.setItem = () => { throw new DOMException("quota", "QuotaExceededError"); };
    })()`);
    await page.tap(".mark", "Знаю");
    assert.match(await warning(page), /Браузер не сохраняет прогресс/);
    // The statistics notice gives way to it.
    assert.equal(await page.eval("document.querySelectorAll('.tip.notice').length"), 0);

    // A tap saves the progress to a file, as Настройки → «Сохранить прогресс в файл» does.
    await page.eval(`(() => {
        window.saved = null;
        URL.createObjectURL = f => { window.saved = f.name; return "blob:x"; };
        HTMLAnchorElement.prototype.click = function () {};
    })()`);
    await page.tap(".tip.warn");
    assert.match(await page.eval("window.saved ?? ''"), /^reci-progress-.*\.json$/);

    await page.eval("Storage.prototype.setItem = window.realSetItem");
    await page.tap('[data-act="next"]');
    await page.waitFor("!document.querySelector('.tip.warn')");
    // The answer given while writes failed is stored now: the word moved on to recall.
    assert.ok(await page.eval("Object.values(JSON.parse(localStorage.getItem('reci.progress'))).some(p => p.phase === 2)"));
    assert.deepEqual(page.errors, []);
});
