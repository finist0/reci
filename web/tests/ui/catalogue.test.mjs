// The catalogue of Anki decks in «Мои колоды»: a deck added from it, one taken from its page by
// hand, a dead link and the two messages to the developer, against a fake server.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";
import { fileURLToPath } from "node:url";
import { launch, serve } from "./chrome.mjs";
import { openSettings } from "./settings-navigation.mjs";

const deckPath = fileURLToPath(new URL("../../../tests/anki/modern.apkg", import.meta.url));
const bytes = readFileSync(deckPath);
const raw = "https://raw.githubusercontent.com/ana/deck/0123456789abcdef0123456789abcdef01234567/words.apkg";
const about = { ru: "Слова по темам", sr: "Речи по темама", en: "Words by topic" };
const common = { learn: "sr", author: "Ana", kind: "vocabulary", about };
// The fields are the other way round than the app would guess: the catalogue decides.
const added = { ...common, id: "sr-ru-words", from: "ru", title: "Deck of Ana", licence: "CC BY 4.0", level: "A1", cards: 12,
    page: "https://github.com/ana/deck", file: raw, size: bytes.length, sha256: createHash("sha256").update(bytes).digest("hex"),
    fields: { word: "Back", meaning: "Front" } };
const byHand = { ...common, id: "sr-ru-hand", from: "ru", title: "Deck of Boris", licence: null, page: "https://ankiweb.net/shared/info/1" };
const release = { ...added, id: "sr-en-release", from: "en", title: "Deck of a release", file: "https://github.com/ana/deck/releases/download/v1/words.apkg" };
const list = JSON.stringify({ format: 1, decks: [release, added, byHand] });

const said = 'document.querySelector("dialog").innerText';
const row = id => `dialog [data-deck="${id}"]`;
const told = page => page.eval("JSON.parse(localStorage.getItem('reci.telemetry')).counts?.deaddecks ?? null");

// answer: the body of an async function of the page that answers for the deck's file.
async function app(t, { answer, telemetry, files = { "/dict/catalogue.json": list } } = {}) {
    const server = await serve({ files });
    t.after(() => server.close());
    const page = await launch(telemetry && { telemetry });
    t.after(() => page.close());
    await page.open(server.url);
    await page.eval(`(() => {
        const send = window.fetch;
        window.asked = [];
        window.fetch = async (url, options) => {
            if (new URL(url, location.href).origin === location.origin) return send(url, options);
            window.asked.push(String(url));
            ${answer ?? 'throw new TypeError("Failed to fetch");'}
        };
    })()`);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    return [page, server];
}
async function press(page, scope, text) {
    await page.waitFor(`[...document.querySelectorAll(${JSON.stringify(scope + " button")})].some(b => b.textContent === ${JSON.stringify(text)} && !b.matches(":disabled"))`);
    await page.tap(scope + " button:enabled", text);
}
async function open(page) {
    await press(page, "dialog", "Открыть каталог");
    await page.waitFor(`document.querySelector(${JSON.stringify(row("sr-ru-words"))}) && !document.querySelector("dialog fieldset").disabled`);
}
async function fill(page, title, value) {
    await page.eval(`(() => {
        const input = [...document.querySelectorAll("dialog label")].find(l => l.firstChild.textContent === ${JSON.stringify(title)}).control;
        input.value = ${JSON.stringify(value)};
        input.dispatchEvent(new Event("input", { bubbles: true }));
        input.dispatchEvent(new Event("change", { bubbles: true }));
    })()`);
}
const field = (page, title) => page.eval(`[...document.querySelectorAll("dialog label")].find(l => l.firstChild.textContent === ${JSON.stringify(title)}).control.value`);
async function message(server, page) {
    for (const end = Date.now() + 20000; !server.posts.some(p => p.kind === "feedback") && Date.now() < end;) await page.sleep(50);
    return server.posts.find(p => p.kind === "feedback").body;
}
const deck = `return new Response(Uint8Array.from(atob(${JSON.stringify(bytes.toString("base64"))}), c => c.charCodeAt(0)));`;

test("the catalogue opens on the pair of the course and shows what each deck is", async t => {
    const [page] = await app(t);
    await open(page);
    assert.deepEqual(await page.eval('[...document.querySelectorAll("dialog select option")].map(o => o.value + o.textContent.slice(-4))'),
        ["sr-ru (2)", "sr-en (1)"]);
    assert.deepEqual(await page.eval('[...document.querySelectorAll("dialog [data-deck]")].map(e => e.dataset.deck)'), ["sr-ru-words", "sr-ru-hand"]);
    const text = await page.eval(`document.querySelector(${JSON.stringify(row("sr-ru-words"))}).innerText`);
    assert.match(text, /Слова по темам/);
    assert.match(text, /Слова · A1 · Карточек: 12 · [\d,]+ МБ/);
    assert.match(text, /Автор: Ana · Лицензия: CC BY 4\.0/);
    // The deck of AnkiWeb and, in a browser, that of a release are taken by hand.
    const taken = async id => page.eval(`(() => { const r = document.querySelector(${JSON.stringify(row(id))}); return [
        [...r.querySelectorAll("button")].map(b => b.textContent), r.querySelector("a").href, !!r.querySelector("input[type=file]")]; })()`);
    assert.deepEqual(await taken("sr-ru-hand"), [["Сообщить о проблеме"], "https://ankiweb.net/shared/info/1", true]);
    assert.match(await page.eval(`document.querySelector(${JSON.stringify(row("sr-ru-hand"))}).innerText`), /Лицензия: не указана/);
    assert.deepEqual(await taken("sr-ru-words"), [["Скачать и добавить", "Сообщить о проблеме"], "https://github.com/ana/deck", false]);
    await fill(page, "Языки", "sr-en");
    await page.waitFor(`document.querySelector(${JSON.stringify(row("sr-en-release"))})`);
    assert.deepEqual(await taken("sr-en-release"), [["Сообщить о проблеме"], release.file, true]);
    assert.deepEqual(await page.eval("window.asked"), []);
});

test("a deck is added with the fields, the languages and the name of the catalogue", async t => {
    const [page] = await app(t, { answer: deck });
    await open(page);
    await press(page, row("sr-ru-words"), "Скачать и добавить");
    await page.waitFor(`${said}.includes("livre — كتاب")`);
    assert.deepEqual(await page.eval("window.asked"), [raw]);
    await press(page, "dialog", "Предпросмотр");
    await page.waitFor(`${said}.includes("Сохранить колоду")`);
    assert.equal(await field(page, "Название колоды"), "Deck of Ana");
    assert.match(await field(page, "Учу"), /· sr$/);
    assert.match(await field(page, "Перевод на"), /· ru$/);
    await press(page, "dialog", "Сохранить колоду");
    await page.waitFor(`${said}.includes("Изменения сохранены")`);
    await press(page, "dialog", "Мои колоды");
    await open(page);
    const has = id => page.eval(`document.querySelector(${JSON.stringify(row(id))}).innerText.includes("уже есть")`);
    assert.deepEqual([await has("sr-ru-words"), await has("sr-ru-hand")], [true, false]);
});

async function choose(page, id, path) {
    const root = (await page.send("DOM.getDocument")).root.nodeId;
    const { nodeId } = await page.send("DOM.querySelector", { nodeId: root, selector: row(id) + " input[type=file]" });
    await page.send("DOM.setFileInputFiles", { nodeId, files: [path] });
}

test("a file chosen for a deck of a release takes its name and fields only when it is that file", async t => {
    const [page] = await app(t);
    const other = fileURLToPath(new URL("../../../tests/anki/mixed-vocabulary.apkg", import.meta.url));
    for (const [path, sample, named] of [[deckPath, "livre — كتاب", true], [other, " — ", false]]) {
        await open(page);
        await fill(page, "Языки", "sr-en");
        await page.waitFor(`document.querySelector(${JSON.stringify(row("sr-en-release"))})`);
        await choose(page, "sr-en-release", path);
        await page.waitFor(`${said}.includes("Поменять поля местами") && ${said}.includes(${JSON.stringify(sample)})`);
        await press(page, "dialog", "Предпросмотр");
        await page.waitFor(`${said}.includes("Сохранить колоду")`);
        assert.equal(await field(page, "Название колоды") === release.title, named);
        assert.equal(await told(page), null);
        if (!named) return;
        await press(page, "dialog", "Сохранить колоду");
        await page.waitFor(`${said}.includes("Изменения сохранены")`);
        await press(page, "dialog", "Мои колоды");
    }
});

test("a deck of a page is added from the file chosen by hand", async t => {
    const [page] = await app(t);
    await open(page);
    await choose(page, "sr-ru-hand", deckPath);
    await press(page, "dialog", "Предпросмотр");
    await page.waitFor(`${said}.includes("Сохранить колоду")`);
    assert.equal(await field(page, "Название колоды"), "Deck of Boris");
    assert.deepEqual(await page.eval("window.asked"), []);
});

test("a dead link is told of by itself, without a message, and a message has the answer chosen", async t => {
    const [page, server] = await app(t, { answer: 'return new Response("404: Not Found", { status: 404 });' });
    await open(page);
    await press(page, row("sr-ru-words"), "Скачать и добавить");
    await page.waitFor(`${said}.includes("по ссылке больше нет")`);
    assert.match(await page.eval(said), /уйдут с анонимной статистикой/);
    assert.deepEqual(await told(page), { "sr-ru-words:404": 1 });
    await press(page, row("sr-ru-words"), "Скачать и добавить");
    await page.waitFor(`window.asked.length === 2 && ${said}.includes("по ссылке больше нет")`);
    assert.deepEqual(await told(page), { "sr-ru-words:404": 1 });
    assert.equal(server.posts.some(p => p.kind === "feedback"), false);
    await page.tap("dialog > div button", "Сообщить о проблеме");
    await page.waitFor(`${said}.includes("Проблема с колодой")`);
    assert.equal(await field(page, "Что не так?"), "dead");
    await fill(page, "Подробнее, если нужно", "Страница тоже пропала");
    await press(page, "dialog", "Отправить");
    const m = await message(server, page);
    assert.equal(m.kind, "app");
    assert.equal(m.text, "Каталог колод: проблема с колодой\nКолода: sr-ru-words, Deck of Ana\nЧто не так: Ссылка не работает\nСсылка: " + raw +
        "\n\nСтраница тоже пропала");
    assert.equal(m.email, undefined);
    await page.waitFor(`${said}.includes("Спасибо! Сообщение отправлено")`);
});

test("a file other than the one checked is not added", async t => {
    const [page] = await app(t, { answer: 'return new Response("another file");' });
    await open(page);
    await press(page, row("sr-ru-words"), "Скачать и добавить");
    await page.waitFor(`${said}.includes("изменился после нашей проверки")`);
    assert.deepEqual(await told(page), { "sr-ru-words:sum": 1 });
    assert.deepEqual(await page.eval('import("./v218/import-inbox.js").then(m => m.jobs())'), []);
});

test("without an answer, or with statistics off, nothing is told", async t => {
    const [page] = await app(t);
    await open(page);
    await press(page, row("sr-ru-words"), "Скачать и добавить");
    await page.waitFor(`${said}.includes("Не удалось скачать колоду")`);
    assert.equal(await told(page), null);
    assert.doesNotMatch(await page.eval(said), /анонимной статистикой/);
    const [off] = await app(t, { answer: 'return new Response("", { status: 404 });', telemetry: { noticeShown: true, noticeClosed: true, enabled: false } });
    await open(off);
    await press(off, row("sr-ru-words"), "Скачать и добавить");
    await off.waitFor(`${said}.includes("по ссылке больше нет")`);
    assert.equal(await told(off), null);
    assert.doesNotMatch(await off.eval(said), /анонимной статистикой/);
});

test("a problem is chosen before it is sent, and a wrong email is caught", async t => {
    const [page, server] = await app(t);
    await open(page);
    await press(page, row("sr-ru-hand"), "Сообщить о проблеме");
    await press(page, "dialog", "Отправить");
    await page.waitFor(`${said}.includes("Выберите, что не так")`);
    await fill(page, "Что не так?", "other");
    await fill(page, "Почта для ответа, если нужен ответ", "ana@");
    await press(page, "dialog", "Отправить");
    await page.waitFor(`${said}.includes("Проверьте адрес почты")`);
    assert.equal(server.posts.some(p => p.kind === "feedback"), false);
    await press(page, "dialog", "Назад к каталогу");
    await page.waitFor(`document.querySelector(${JSON.stringify(row("sr-ru-hand"))})`);
});

test("one's own deck is offered by the button alone", async t => {
    const [page, server] = await app(t);
    await open(page);
    await press(page, "dialog", "Предложить колоду");
    await press(page, "dialog", "Отправить");
    await page.waitFor(`${said}.includes("Введите прямую ссылку HTTPS")`);
    await fill(page, "Ссылка HTTPS", "https://github.com/me/deck");
    await fill(page, "Коротко о колоде", "Моя колода");
    await fill(page, "Почта для ответа, если нужен ответ", "ana@example.org");
    assert.equal(server.posts.some(p => p.kind === "feedback"), false);
    await press(page, "dialog", "Отправить");
    const m = await message(server, page);
    assert.deepEqual([m.kind, m.email, m.text], ["app", "ana@example.org",
        "Каталог колод: предложена колода\nСсылка: https://github.com/me/deck\nЯзыки: sr → ru\n\nМоя колода"]);
});

test("the list kept from before stands in for one that does not come", async t => {
    const files = { "/dict/catalogue.json": list };
    const [page] = await app(t, { files });
    await open(page);
    await press(page, "dialog", "Мои колоды");
    files["/dict/catalogue.json"] = JSON.stringify({ format: 2, decks: [] });
    await open(page);
    assert.match(await page.eval(said), /Показан тот, что загрузился раньше/);
    const [empty] = await app(t, { files });
    await press(empty, "dialog", "Открыть каталог");
    await empty.waitFor(`${said}.includes("Каталог не загрузился")`);
});
