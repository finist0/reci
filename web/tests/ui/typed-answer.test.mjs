import { openSettings, settingsBack } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

// «Как отвечать: С клавиатуры» on the card. What passes for the word is the matter of
// web/tests/typed-answer.test.mjs.

let server;
before(async () => (server = await serve()));
after(() => server.close());

const FIELD = '[data-input="typed"]';
const has = (page, sel) => page.eval(`!!document.querySelector(${JSON.stringify(sel)})`);
const answer = page => page.eval("import('./v226/repo.js').then(R => R.answerOf(R.current()))");
const key = page => page.eval("import('./v226/repo.js').then(R => R.current().key)");
const KNOWN = 3, DONT_KNOW = 1;

// A card that hides its word, asked by typing.
async function app(t, prefs = {}) {
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ currentKey: "пробудити", cardMode: 1, categories: ["L3"], answerWays: "typing", ...prefs }) } });
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

async function type(page, text) {
    await page.tap(FIELD);
    await page.waitFor(`document.activeElement?.matches('${FIELD}')`);
    await page.type(text);
}

test("the setting is off, and turns the button into a field", async t => {
    const page = await app(t, { answerWays: undefined });
    assert.equal(await has(page, FIELD), false);
    await page.waitFor("document.querySelector('.reveal[data-act=reveal]') && document.querySelector('.marks')");

    await openSettings(page, "learning");
    await page.tap('[data-act="answering"]', "С клавиатуры");
    await page.tap('[data-act="answering"]', "Кнопками");
    await settingsBack(page);
    await page.tap('[data-act="back"]');
    await page.waitFor(`document.querySelector('${FIELD}')`);
    assert.equal(await has(page, "[data-act=reveal]"), false);
    assert.equal(await has(page, ".marks"), false);
    // Back from another screen the keyboard stays down.
    assert.equal(await page.eval(`document.activeElement?.matches('${FIELD}')`), false);
});

test("Enter checks the word and answers, Enter again turns the card and the field has the focus", async t => {
    const page = await app(t);
    await type(page, "probuditi");
    await page.enter();
    await page.waitFor("document.querySelector('.verdict.right')");
    assert.equal(await key(page), "пробудити");
    assert.equal(await answer(page), KNOWN);
    assert.equal(await has(page, ".headword"), true);
    assert.equal(await has(page, ".compared"), false);
    assert.match(await page.eval("document.querySelector('.mark.on').textContent"), /Знаю/);
    await page.enter();
    await page.waitFor(`document.activeElement?.matches('${FIELD}')`);
    assert.notEqual(await key(page), "пробудити");
    assert.equal(await has(page, ".verdict"), false);
    assert.equal(await page.eval(`document.querySelector('${FIELD}').value`), "");
});

test("another word is «Не знаю», and the user may change it", async t => {
    const page = await app(t);
    await type(page, "море");
    await page.tap('[data-act="check"]');
    await page.waitFor("document.querySelector('.verdict.wrong .compared')");
    assert.equal(await answer(page), DONT_KNOW);
    await page.tap(".mark", "Знаю");
    assert.equal(await answer(page), KNOWN);
});

test("a near miss waits for the buttons, also where they are turned off", async t => {
    const page = await app(t, { useMarks: false });
    await type(page, "пробудтии");
    await page.enter();
    await page.waitFor("document.querySelector('.verdict.near')");
    assert.equal(await answer(page), null);
    assert.equal(await has(page, ".mark.on"), false);
    // Nothing is answered yet, so Enter does not turn the card.
    await page.enter();
    assert.equal(await key(page), "пробудити");
    await page.tap(".mark", "Не знаю");
    assert.equal(await answer(page), DONT_KNOW);
});

test("the word of another card with the same translation waits for the buttons", async t => {
    const page = await app(t, { currentKey: "пријатељ" });
    await type(page, "другар");
    await page.enter();
    await page.waitFor("document.querySelector('.verdict.near')");
    assert.equal(await page.eval("document.querySelector('.verdict b').textContent"), "Тоже верно, но на этой карточке другое слово");
    assert.equal(await has(page, ".compared"), false);
    assert.equal(await has(page, ".headword"), true);
    assert.equal(await answer(page), null);
    await page.tap(".mark", "Знаю");
    assert.equal(await answer(page), KNOWN);
});

test("the Enter that ends a composition does not check the word", async t => {
    const page = await app(t);
    await type(page, "пробу");
    // As Safari sends it: the composition is over, and only the code tells.
    await page.eval(`document.querySelector('${FIELD}').dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", keyCode: 229, bubbles: true }))`);
    assert.equal(await answer(page), null);
    assert.equal(await has(page, ".verdict"), false);
    assert.equal(await has(page, FIELD), true);
    await page.enter();
    await page.waitFor("document.querySelector('.verdict')");
});

test("«Не помню» shows the word as «Не знаю»", async t => {
    const page = await app(t);
    await page.tap('[data-act="giveup"]');
    await page.waitFor("document.querySelector('.headword')");
    assert.equal(await answer(page), DONT_KNOW);
    assert.equal(await has(page, ".verdict"), false);
});

test("what is typed stays when the screen is drawn again", async t => {
    const page = await app(t);
    await type(page, "пробу");
    await page.tap(".star");
    await page.waitFor("document.querySelector('.star.on')");
    assert.equal(await page.eval(`document.querySelector('${FIELD}').value`), "пробу");
    assert.equal(await page.eval(`document.querySelector('${FIELD}').lang`), "sr");
});

test("a shown word and a phrase keep their cards", async t => {
    const page = await app(t, { cardMode: 0 });
    assert.equal(await has(page, FIELD), false);
    assert.equal(await has(page, ".headword"), true);
    const phrase = await page.eval("import('./v226/repo.js').then(R => R.words.find(w => w.pos === 'phrase').key)");
    await page.eval(`import('./v226/store.js').then(S => S.setPrefs({ cardMode: 1, currentKey: ${JSON.stringify(phrase)} }))`);
    await page.waitFor("document.querySelector('.reveal[data-act=reveal]')");
    assert.equal(await has(page, FIELD), false);
});
