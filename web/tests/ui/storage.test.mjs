// The card screen when the browser refuses to store the progress.

import { openSettings } from "./settings-navigation.mjs";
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

    // A tap saves the progress to a file, as Настройки → Данные и прогресс → «Сохранить прогресс в файл» does.
    await page.eval(`(() => {
        window.saved = null;
        Object.defineProperty(navigator,"canShare",{value:() => false,configurable:true});
        URL.createObjectURL = f => { window.saved = f.name; window.rescued = f.text().then(JSON.parse); return "blob:x"; };
        HTMLAnchorElement.prototype.click = function () {};
    })()`);
    await page.tap(".tip.warn");
    await page.waitFor("window.saved");
    assert.ok(await page.eval("rescued.then(f => Object.values(f.progress).some(p => p.phase === 2))"));
    assert.match(await page.eval("window.saved ?? ''"), /^reci-progress-.*\.json$/);

    await page.eval("Storage.prototype.setItem = window.realSetItem");
    await page.tap('[data-act="next"]');
    await page.waitFor("!document.querySelector('.tip.warn')");
    // The answer given while writes failed is stored now: the word moved on to recall.
    assert.ok(await page.eval("Object.values(JSON.parse(localStorage.getItem('reci.study.progress'))).some(p => p.phase === 2)"));
    assert.deepEqual(page.errors, []);
});

const deck = page => page.eval("import('./v216/decks.js').then(D => D.current().id)");
const chooseTarget = (page, value) => page.eval(`(() => { const s = document.querySelector('[data-menu="target"]');
    s.value = ${JSON.stringify(value)}; s.dispatchEvent(new Event("change", { bubbles: true })) })()`);

test("leaving the language learned while the progress is unsaved offers to save it first", async t => {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    await page.eval(`(() => {
        Storage.prototype.setItem = () => { throw new DOMException("quota", "QuotaExceededError"); };
        window.saved = null;
        Object.defineProperty(navigator,"canShare",{value:() => false,configurable:true});
        URL.createObjectURL = f => { window.saved = f.name; window.rescued = f.text().then(JSON.parse); return "blob:x"; };
        HTMLAnchorElement.prototype.click = function () {};
    })()`);
    await page.tap(".mark", "Знаю");
    await openSettings(page);
    const first = await deck(page);

    // The other deck of Serbian shares the progress: no question.
    await page.eval(`(() => { const s = document.querySelector('[data-menu="native"]');
        s.value = [...s.options].map(o => o.value).find(v => v !== s.value); s.dispatchEvent(new Event("change", { bubbles: true })) })()`);
    await page.waitFor(`import('./v216/decks.js').then(D => D.current().id !== "${first}")`);
    assert.equal(await page.eval("!!document.querySelector('[data-act=\"switchsave\"]')"), false);

    await chooseTarget(page, "ru");
    await page.waitFor("document.querySelector('[data-act=\"switchsave\"]')");
    await page.tap('[data-act="cancel"]');
    assert.equal((await deck(page)).split("-")[0], "sr");
    assert.equal(await page.eval("window.saved"), null);

    await chooseTarget(page, "ru");
    await page.waitFor("document.querySelector('[data-act=\"switchsave\"]')");
    await page.eval(`(() => {
        Object.defineProperty(navigator,"canShare",{value:() => true, configurable:true});
        navigator.share = ({files}) => new Promise((resolve,reject) => {
            window.shared = files[0];
            window.finishShare = resolve;
            window.failShare = name => reject(new DOMException("refused",name));
        });
    })()`);
    await page.tap('[data-act="switchsave"]');
    await page.waitFor("window.shared");
    assert.equal((await deck(page)).split("-")[0],"sr");
    await page.eval('window.failShare("AbortError")');
    assert.equal((await deck(page)).split("-")[0],"sr");
    assert.ok(await page.eval('shared.text().then(JSON.parse).then(f => Object.values(f.progress).some(p => p.phase === 2))'));
    await page.eval("window.shared = null");
    await page.tap('[data-act="switchsave"]');
    await page.waitFor("window.shared");
    await page.eval('window.failShare("NotAllowedError")');
    assert.equal((await deck(page)).split("-")[0],"sr");
    await page.eval("window.shared = null");
    await page.tap('[data-act="switchsave"]');
    await page.waitFor("window.shared");
    await page.eval("window.finishShare()");
    await page.waitFor("import('./v216/decks.js').then(D => D.current().target === 'ru')");
    assert.deepEqual(page.errors, []);
});
