// The first start asks which language to learn and the language of the translations.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { fileURLToPath } from "node:url";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, opts) {
    const page = await launch({ intro: true, ...opts });
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

const has = (page, sel) => page.eval(`!!document.querySelector(${JSON.stringify(sel)})`);
const deck = page => page.eval("import('./v225/decks.js').then(D => D.current().id)");
const on = (page, sel) => page.eval(`[...document.querySelectorAll(${JSON.stringify(sel + ".on")})].map(b => b.dataset.code)`);
const codes = (page, sel) => page.eval(`[...document.querySelectorAll(${JSON.stringify(sel)})].map(b => b.dataset.code)`);

test("a first visit chooses the languages, preset by the browser's, before the cards", async t => {
    const page = await app(t, { lang: "en-US" });
    assert.ok(await has(page, ".screen.pair"));
    assert.ok(!(await has(page, ".card-wrap")), "no cards behind the choice");
    assert.deepEqual(await on(page, ".pair-option"), ["sr"]);
    assert.deepEqual(await on(page, ".pair-chip"), ["en"]);

    await page.tap('.pair-option[data-code="ru"]');
    assert.deepEqual(await codes(page, ".pair-chip"), ["sr", "en"], "Russian is translated into Serbian or English");
    assert.deepEqual(await on(page, ".pair-chip"), ["en"], "the translations stay where a deck has them");
    await page.tap('.pair-option[data-code="sr"]');
    await page.tap('.pair-chip[data-code="ru"]');
    assert.deepEqual(await on(page, ".pair-ui"), ["en"], "the translations leave the interface alone");
    await page.tap('.pair-ui[data-code="sr"]');
    assert.equal(await page.eval("document.querySelector('[data-act=pairstart]').textContent.trim()"), "Почни");
    await page.tap('[data-act="pairstart"]');
    await page.waitFor("document.querySelector('.card-wrap')");
    assert.equal(await deck(page), "sr-ru", "the cards come once the pair chosen is in");
    assert.equal(await page.eval("localStorage.getItem('reci.intro')"), "done");

    await page.reload();
    assert.ok(!(await has(page, ".screen.pair")), "asked once");
    assert.equal(await deck(page), "sr-ru");
});

const said = 'document.querySelector("dialog")?.innerText ?? ""';
async function press(page, text) {
    await page.waitFor(`[...document.querySelectorAll("dialog button:enabled")].some(b => b.textContent === ${JSON.stringify(text)})`);
    await page.tap("dialog button:enabled", text);
}
async function openImport(page) {
    await page.tap('[data-act="importdeck"]');
    await press(page, "Загрузить колоду из файла");
    await page.waitFor("document.querySelector('dialog fieldset:enabled input[type=file]')");
}

test("another language is learned from a deck: the way to the import and back leaves the choice open", async t => {
    const page = await app(t);
    assert.match(await page.eval("document.querySelector('.screen.pair').innerText"), /Можно импортировать колоду Anki для любого языка/);
    await page.tap('.pair-option[data-code="ru"]');
    await openImport(page);
    await page.escape();
    await page.waitFor(`(${said}).includes("Выбрать колоду из готового каталога")`);
    assert.doesNotMatch(await page.eval(said), /Создать новый список/, "a list would be of a pair nobody chose");
    await page.escape();
    await page.waitFor("!document.querySelector('dialog') && document.querySelector('.screen.pair')");
    assert.deepEqual(await on(page, ".pair-option"), ["ru"], "the choice begun stays");
    assert.equal(await page.eval("localStorage.getItem('reci.intro')"), "pair");
    await page.tap('[data-act="pairstart"]');
    await page.waitFor("document.querySelector('.card-wrap')");
});

test("a deck of a language the app does not have is studied at once, and the choice does not come again", async t => {
    const page = await app(t, { tours: true });
    await openImport(page);
    const root = (await page.send("DOM.getDocument")).root.nodeId;
    const { nodeId } = await page.send("DOM.querySelector", { nodeId: root, selector: "dialog input[type=file]" });
    await page.send("DOM.setFileInputFiles", { nodeId, files: [fileURLToPath(new URL("../../../tests/anki/modern.apkg", import.meta.url))] });
    await press(page, "Предпросмотр");
    await page.waitFor(`(${said}).includes("Сохранить и учить")`);
    assert.doesNotMatch(await page.eval(said), /Сохранить колоду/);
    assert.ok(!(await has(page, ".tour-layer")), "no tour over the import");
    for (const [title, value] of [["Учу", "fi"], ["Перевод на", "ru"]]) await page.eval(`(() => {
        const input = [...document.querySelectorAll("dialog label")].find(l => l.firstChild.textContent === ${JSON.stringify(title)}).control;
        input.value = ${JSON.stringify(value)};
        input.dispatchEvent(new Event("input", { bubbles: true }));
    })()`);
    await press(page, "Сохранить и учить");
    await page.waitFor("!document.querySelector('dialog') && document.querySelector('.card-wrap')");
    assert.equal(await deck(page), "pair.fi.ru");
    assert.equal(await page.eval("localStorage.getItem('reci.intro')"), "done");
    await page.reload();
    assert.ok(!(await has(page, ".screen.pair")));
    assert.equal(await deck(page), "pair.fi.ru");
});

test("the way to the import fits a small screen", async t => {
    const page = await app(t);
    await page.send("Emulation.setDeviceMetricsOverride", { width: 320, height: 568, deviceScaleFactor: 2, mobile: true });
    const box = await page.eval(`(() => {
        const b = document.querySelector(".pair-import");
        b.scrollIntoView({ block: "nearest" });
        const r = b.getBoundingClientRect(), start = document.querySelector("[data-act=pairstart]").getBoundingClientRect();
        return { left: r.left, right: r.right, bottom: r.bottom, height: r.height, start: start.top, wide: document.documentElement.scrollWidth };
    })()`);
    assert.ok(box.left >= 0 && box.right <= 320 && box.wide <= 320 && box.height >= 44, JSON.stringify(box));
    assert.ok(box.bottom <= box.start, "above the start button");
});

test("start keeps the guess as it is", async t => {
    const page = await app(t, { lang: "sr-RS" });
    assert.deepEqual(await on(page, ".pair-option"), ["ru"]);
    await page.tap('[data-act="pairstart"]');
    await page.waitFor("document.querySelector('.card-wrap')");
    assert.equal(await deck(page), "ru-sr");
});

test("a pair whose cards fail to load keeps the choice on screen", async t => {
    const broken = await serve({ files: { "/app/app/src/main/assets/words-ru-en.json": "not json" } });
    t.after(() => broken.close());
    const page = await launch({ intro: true, lang: "en-US" });
    t.after(() => page.close());
    await page.open(broken.url);
    await page.tap('.pair-option[data-code="ru"]');
    await page.tap('[data-act="pairstart"]');
    await page.waitFor("document.querySelector('.toast')");
    assert.ok(await has(page, ".screen.pair"));
    assert.equal(await page.eval("localStorage.getItem('reci.intro')"), "pair", "still to be asked");
    assert.equal(await page.eval("document.querySelector('[data-act=\"pairstart\"]').disabled"), false, "and open to another try");
});

test("earlier users are not asked", async t => {
    const progress = await app(t, { storage: { "reci.progress": JSON.stringify({ x: { state: 3 } }) } });
    assert.ok(!(await has(progress, ".screen.pair")), "a user with progress");
    const chosen = await app(t, { storage: { "reci.prefs": JSON.stringify({ deck: "sr-en" }) } });
    assert.ok(!(await has(chosen, ".screen.pair")), "a user with a deck");
    assert.equal(await deck(chosen), "sr-en");
});
