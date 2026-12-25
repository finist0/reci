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
const flagOf = id => row(id) + ' button[aria-label="Сообщить о проблеме"]';
const told = page => page.eval("JSON.parse(localStorage.getItem('reci.telemetry')).counts?.deaddecks ?? null");

// answer: the body of an async function of the page that answers for the deck's file.
async function app(t, { answer, telemetry, files = { "/dict/catalogue.json": list } } = {}) {
    const server = await serve({ files });
    t.after(() => server.close());
    const page = await launch(telemetry && { telemetry });
    t.after(() => page.close());
    await enter(page, server, answer);
    return [page, server];
}
async function enter(page, server, answer) {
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
}
async function press(page, scope, text) {
    await page.waitFor(`[...document.querySelectorAll(${JSON.stringify(scope + " button")})].some(b => b.textContent === ${JSON.stringify(text)} && !b.matches(":disabled"))`);
    await page.tap(scope + " button:enabled", text);
}
// The words stand on screen before the deck is read again, and the arrow does nothing until then.
const saved = page => page.waitFor(`document.querySelector("dialog fieldset:enabled") && document.querySelector("dialog header [role=status]").textContent === "Изменения сохранены"`);
// The way back to the first view, from one step below it.
async function toDecks(page) {
    await page.tap("dialog header button");
    await page.waitFor(`document.querySelector("dialog fieldset:enabled") && ${said}.includes("Загрузить колоду из файла")`);
}
async function open(page) {
    await press(page, "dialog", "Выбрать колоду из готового каталога");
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

const shown = page => page.eval('[...document.querySelectorAll("dialog [data-deck]")].map(e => e.dataset.deck)');

test("the catalogue opens with the decks of all languages and shows what each deck is", async t => {
    const [page] = await app(t);
    await open(page);
    assert.deepEqual(await page.menuOptions("Учу"), [["", "любой (3)"], ["sr", "сербский (3)"]]);
    assert.deepEqual(await page.menuOptions("Перевод на"), [["", "любой (3)"], ["en", "английский (1)"], ["ru", "русский (2)"]]);
    assert.deepEqual(await shown(page), ["sr-en-release", "sr-ru-words", "sr-ru-hand"]);
    const text = await page.eval(`document.querySelector(${JSON.stringify(row("sr-ru-words"))}).innerText`);
    assert.match(text, /сербский → русский/);
    assert.match(text, /Слова по темам/);
    assert.match(text, /Слова · A1 · Карточек: 12 · [\d,]+ МБ/);
    assert.match(text, /Автор: Ana · Лицензия: CC BY 4\.0/);
    // The deck of AnkiWeb and, in a browser, that of a release are taken by hand.
    const taken = async id => page.eval(`(() => { const r = document.querySelector(${JSON.stringify(row(id))}); return [
        [...r.querySelectorAll("button")].map(b => b.ariaLabel ?? b.textContent), [...r.querySelectorAll("a")].map(a => [a.ariaLabel ?? a.textContent, a.href, a.target]), !!r.querySelector("input[type=file]")]; })()`);
    assert.deepEqual(await taken("sr-ru-hand"), [["Сообщить о проблеме"],
        [["Страница колоды", byHand.page, "_blank"], ["Открыть страницу колоды", byHand.page, "_blank"]], true]);
    assert.match(await page.eval(`document.querySelector(${JSON.stringify(row("sr-ru-hand"))}).innerText`), /Лицензия: не указана/);
    assert.deepEqual(await taken("sr-ru-words"), [["Скачать и добавить", "Сообщить о проблеме"], [["Страница колоды", added.page, "_blank"]], false]);
    await page.choose("Перевод на", "en");
    await page.waitFor(`document.querySelector(${JSON.stringify(row("sr-en-release"))})`);
    assert.deepEqual(await taken("sr-en-release"), [["Сообщить о проблеме"],
        [["Страница колоды", release.page, "_blank"], ["Скачать файл", release.file, "_blank"]], true]);
    assert.deepEqual(await page.eval("window.asked"), []);
});

test("the two filters work together and one alone, and the decks go by the names of the languages", async t => {
    const deck = (id, learn, from) => ({ ...byHand, id, learn, from });
    const decks = [deck("ja", "ja", "en"), deck("fr-uk", "fr", "uk"), deck("fr-en", "fr", "en"), deck("es", "es", "en"), deck("sr", "sr", "ru"), deck("zh", "zh", "ru")];
    const [page] = await app(t, { files: { "/dict/catalogue.json": JSON.stringify({ format: 1, decks }) } });
    await press(page, "dialog", "Выбрать колоду из готового каталога");
    const pick = async (menu, value, want) => {
        await page.choose(menu, value);
        await page.waitFor(`document.querySelector('[data-menu="${menu}"]').value === "${value}"`);
        assert.deepEqual(await shown(page), want, `${menu}: ${value}`);
    };
    await page.waitFor(`document.querySelector(${JSON.stringify(row("sr"))})`);
    assert.deepEqual(await shown(page), ["es", "zh", "sr", "fr-en", "fr-uk", "ja"]);
    await pick("Перевод на", "ru", ["zh", "sr"]);
    assert.deepEqual((await page.menuOptions("Учу")).map(([, text]) => text), ["любой (2)", "китайский (1)", "сербский (1)"]);
    await pick("Перевод на", "", ["es", "zh", "sr", "fr-en", "fr-uk", "ja"]);
    await pick("Учу", "fr", ["fr-en", "fr-uk"]);
    assert.deepEqual((await page.menuOptions("Перевод на")).map(([, text]) => text), ["любой (2)", "английский (1)", "украинский (1)"]);
    await pick("Перевод на", "uk", ["fr-uk"]);
    await pick("Учу", "", ["fr-uk"]);
});

test("the two filters stand side by side, also on a narrow phone, and do not overlap", async t => {
    const [page] = await app(t);
    await open(page);
    for (const width of [320, 360, 390]) {
        await page.send("Emulation.setDeviceMetricsOverride", { width, height: 700, deviceScaleFactor: 1, mobile: true });
        const [learn, from, dialog] = await page.eval(`[...document.querySelectorAll(".import-filters .menu-field"), document.querySelector("dialog")]
            .map(e => e.getBoundingClientRect()).map(r => [r.left, r.top, r.right])`);
        assert.equal(learn[1], from[1], `one row at ${width}`);
        assert.ok(learn[2] < from[0] && from[2] <= dialog[2], `${width}: ${learn} ${from}`);
    }
    // A long name wraps inside its field, and the other field stays beside it.
    await page.send("Emulation.setDeviceMetricsOverride", { width: 320, height: 700, deviceScaleFactor: 1, mobile: true });
    await page.choose("Перевод на", "en");
    await page.waitFor(`document.querySelector('[data-menu="Перевод на"]').value === "en"`);
    const [learn, from, name] = await page.eval(`['[data-menu="Учу"]', '[data-menu="Перевод на"]', '[data-menu="Перевод на"] .menu-value']
        .map(s => document.querySelector(s).getBoundingClientRect()).map(r => [r.left, r.top, r.right, r.bottom])`);
    assert.ok(learn[2] < from[0] && learn[3] === from[3], `one row: ${learn} | ${from}`);
    assert.ok(name[0] >= from[0] && name[1] >= from[1] && name[2] <= from[2] && name[3] <= from[3], `${name} in ${from}`);
});

test("the page of a deck stands beside its title and the flag beside its main button, and the flag tells of that deck", async t => {
    const long = { ...added, id: "long", title: "Очень длинное название колоды с сербскими словами по темам для начинающих" };
    const [page] = await app(t, { files: { "/dict/catalogue.json": JSON.stringify({ format: 1, decks: [added, byHand, long] }) } });
    await open(page);
    // Also with a text twice as large.
    for (const [width, size] of [[320, ""], [390, ""], [320, "32px"]]) {
        await page.send("Emulation.setDeviceMetricsOverride", { width, height: 700, deviceScaleFactor: 1, mobile: true });
        await page.eval(`document.querySelector("dialog").style.fontSize = "${size}"`);
        for (const id of ["sr-ru-words", "sr-ru-hand", "long"]) {
            const lines = await page.eval(`[...document.querySelectorAll('${row(id)} .deck-line')].map(line => [...line.children].map(e => e.getBoundingClientRect()).map(r => [r.left, r.top, r.right, r.bottom]))`);
            assert.equal(lines.length, 2);
            for (const [main, icon] of lines) {
                const what = `${id} at ${width} ${size}: ${main} | ${icon}`;
                assert.ok(main[2] <= icon[0] && main[1] < icon[3] && icon[1] < main[3], what);
                assert.ok(icon[2] - icon[0] >= 44 && icon[3] - icon[1] >= 44 && icon[2] <= width, what);
            }
            assert.ok(lines[0][1][3] <= lines[1][1][1] && lines[0][1][0] === lines[1][1][0], `${id}: the page over the flag`);
        }
    }
    for (const deck of [byHand, long]) {
        await page.tap(flagOf(deck.id));
        await page.waitFor(`${said}.includes("Проблема с колодой") && ${said}.includes(${JSON.stringify(deck.title)})`);
        await page.tap("dialog header button");
    }
    assert.deepEqual(page.errors, []);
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
    assert.equal(await field(page, "Учу"), "sr");
    assert.equal(await field(page, "Перевод на"), "ru");
    await press(page, "dialog", "Сохранить колоду");
    await saved(page);
    await toDecks(page);
    await open(page);
    const has = id => page.eval(`document.querySelector(${JSON.stringify(row(id))}).innerText.includes("уже есть")`);
    assert.deepEqual([await has("sr-ru-words"), await has("sr-ru-hand")], [true, false]);
});

test("an import taken up after a reload is still of the deck of the catalogue", async t => {
    // Listed first with the same page as the deck of Boris: only the id tells the two apart.
    const twin = { ...byHand, id: "sr-en-hand", from: "en", title: "Deck of Vera" };
    const [page, server] = await app(t, { answer: deck, files: { "/dict/catalogue.json": JSON.stringify({ format: 1, decks: [twin, added, byHand] }) } });
    await open(page);
    for (const [id, title, start] of [["sr-ru-words", "Deck of Ana", () => press(page, row("sr-ru-words"), "Скачать и добавить")],
        ["sr-ru-hand", "Deck of Boris", () => choose(page, "sr-ru-hand", deckPath)]]) {
        await start();
        await page.waitFor(`${said}.includes("Поменять поля местами")`);
        await enter(page, server);
        await press(page, "dialog", "Продолжить");
        await page.waitFor(`${said}.includes(${JSON.stringify(id === "sr-ru-words" ? "livre — كتاب" : " — ")})`);
        await press(page, "dialog", "Предпросмотр");
        await page.waitFor(`${said}.includes("Сохранить колоду")`);
        assert.equal(await field(page, "Название колоды"), title);
        assert.equal(await field(page, "Учу"), "sr");
        assert.equal(await field(page, "Перевод на"), "ru");
        await press(page, "dialog", "Сохранить колоду");
        await saved(page);
        await toDecks(page);
        await open(page);
        assert.match(await page.eval(`document.querySelector(${JSON.stringify(row(id))}).innerText`), /уже есть/);
    }
});

test("a pasted link of a release or of a page is an ordinary one, as a page may not fetch it", async t => {
    const [page] = await app(t);
    await open(page);
    await toDecks(page);
    await press(page, "dialog", "Загрузить колоду из файла");
    for (const link of [release.file, byHand.page]) {
        await page.waitFor('document.querySelector("dialog fieldset:enabled input[type=url]")');
        await fill(page, "Ссылка HTTPS", link);
        await press(page, "dialog", "Скачать и проверить");
        await page.waitFor(`document.querySelector("dialog fieldset:enabled") && document.querySelector("dialog header [role=status]").innerText.includes("скачайте файл")`);
        assert.doesNotMatch(await page.eval(said), /Сообщить о проблеме|Проверьте интернет/);
    }
    assert.deepEqual(await page.eval("window.asked"), [release.file, byHand.page]);
});

test("a file or a link left by a download of the catalogue is checked like a new one", async t => {
    const [page, server] = await app(t);
    await open(page);
    // Left when the page is closed between the download and the check, and during the download.
    for (const left of [`file: new File(["another file"], "words.apkg"), origin: ${JSON.stringify(raw)}`, `link: ${JSON.stringify(raw)}`]) {
        await page.open(server.url);
        await page.eval(`import("./v225/import-inbox.js").then(m => m.stage({ ${left} }, false)).then(() => null)`);
        await enter(page, server, 'return new Response("another file");');
        if (left.startsWith("link")) await press(page, "dialog", "Продолжить");
        if (left.startsWith("link")) await press(page, "dialog", "Скачать и проверить");
        await page.waitFor(`${said}.includes("изменился после нашей проверки")`);
        assert.deepEqual(await page.eval('import("./v225/import-inbox.js").then(m => m.jobs())'), []);
    }
    assert.deepEqual(await told(page), { "sr-ru-words:sum": 1 });
});

async function choose(page, id, path) {
    const root = (await page.send("DOM.getDocument")).root.nodeId;
    const { nodeId } = await page.send("DOM.querySelector", { nodeId: root, selector: (id ? row(id) : "dialog fieldset > label") + " input[type=file]" });
    await page.send("DOM.setFileInputFiles", { nodeId, files: [path] });
}

test("a file chosen for a deck of a release takes its name and fields only when it is that file", async t => {
    const [page] = await app(t);
    const other = fileURLToPath(new URL("../../../tests/anki/mixed-vocabulary.apkg", import.meta.url));
    for (const [path, sample, named] of [[deckPath, "livre — كتاب", true], [other, " — ", false]]) {
        await open(page);
        await page.choose("Перевод на", "en");
        await page.waitFor(`document.querySelector(${JSON.stringify(row("sr-en-release"))})`);
        await choose(page, "sr-en-release", path);
        await page.waitFor(`${said}.includes("Поменять поля местами") && ${said}.includes(${JSON.stringify(sample)})`);
        await press(page, "dialog", "Предпросмотр");
        await page.waitFor(`${said}.includes("Сохранить колоду")`);
        assert.equal(await field(page, "Название колоды") === release.title, named);
        assert.equal(await told(page), null);
        if (!named) return;
        await press(page, "dialog", "Сохранить колоду");
        await saved(page);
        await toDecks(page);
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

test("the way to AnkiWeb stands over the filters, with the list or without it, and a file from there is of no deck listed", async t => {
    for (const files of [undefined, { "/dict/catalogue.json": "<html>" }]) {
        const [page] = await app(t, { files });
        await press(page, "dialog", "Выбрать колоду из готового каталога");
        await page.waitFor(`${said}.includes(${JSON.stringify(files ? "Каталог не загрузился" : "Deck of Boris")}) && document.querySelector("dialog fieldset:enabled")`);
        const [href, target, over] = await page.eval(`(() => {
            const a = [...document.querySelectorAll("dialog a")].find(a => a.textContent === "Открыть AnkiWeb");
            const menu = document.querySelector('[data-menu="Учу"]');
            return [a.href, a.target, menu && !!(a.compareDocumentPosition(menu) & Node.DOCUMENT_POSITION_FOLLOWING)];
        })()`);
        assert.deepEqual([href, target, over], ["https://ankiweb.net/shared/decks", "_blank", files ? null : true]);
        assert.match(await page.eval(said), /Ещё больше колод есть на сайте AnkiWeb/);
        await choose(page, null, deckPath);
        await press(page, "dialog", "Предпросмотр");
        await page.waitFor(`${said}.includes("Сохранить колоду")`);
        assert.doesNotMatch(await field(page, "Название колоды"), /^Deck of/);
        assert.deepEqual(await page.eval("window.asked"), []);
    }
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
    assert.equal(await page.eval('document.querySelector("dialog > div a").href'), added.page);
    assert.deepEqual(await told(page), { "sr-ru-words:sum": 1 });
    assert.deepEqual(await page.eval('import("./v225/import-inbox.js").then(m => m.jobs())'), []);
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
    await page.tap(flagOf("sr-ru-hand"));
    await press(page, "dialog", "Отправить");
    await page.waitFor(`${said}.includes("Выберите, что не так")`);
    await page.choose("Что не так?", "other");
    await fill(page, "Почта для ответа, если нужен ответ", "ana@");
    await press(page, "dialog", "Отправить");
    await page.waitFor(`${said}.includes("Проверьте адрес почты")`);
    assert.equal(server.posts.some(p => p.kind === "feedback"), false);
});

test("what was typed into a form of a message is lost only by a yes, an untouched one is left at once", async t => {
    const [page] = await app(t);
    await open(page);
    await page.eval("window.questions = []; window.confirm = text => { window.questions.push(text); return window.yes; }; null");
    const ways = { arrow: () => page.tap("dialog header button"), escape: () => page.escape(), browser: () => page.eval("history.back()") };
    const views = {
        "Предложить колоду": { open: () => press(page, "dialog", "Предложить колоду"), fill: [
            ["Ссылка HTTPS", "https://github.com/me/deck"], ["Коротко о колоде", "Моя"], ["Почта для ответа, если нужен ответ", "ana@example.org"], ["Учу", "de"]] },
        "Проблема с колодой": { open: () => page.tap(flagOf("sr-ru-hand")), fill: [["Подробнее, если нужно", "Не то"], ["Что не так?", "other"]] },
    };
    const left = () => page.waitFor(`document.querySelector(${JSON.stringify(row("sr-ru-hand"))})`);
    for (const [title, view] of Object.entries(views)) {
        const opened = async () => {
            await view.open();
            await page.waitFor(`document.querySelector("dialog fieldset:enabled h3")?.textContent === ${JSON.stringify(title)}`);
        };
        for (const back of Object.values(ways)) {
            await opened();
            await back();
            await left();
        }
        assert.deepEqual(await page.eval("window.questions"), [], title);
        for (const [name, value] of view.fill) {
            await opened();
            if (/^(Учу|Что)/.test(name)) await page.choose(name, value); else await fill(page, name, value);
            for (const [way, back] of Object.entries(ways)) {
                await page.eval("window.yes = false; null");
                await back();
                await page.waitFor("window.questions.length === 1");
                assert.deepEqual(await page.eval("window.questions.splice(0)"), ["Сообщение не отправлено. Закрыть без него?"], `${name}, ${way}`);
                assert.equal(await field(page, name), value, `${name}, ${way}`);
            }
            await page.eval("window.yes = true; null");
            await page.escape();
            await left();
            assert.equal(await page.eval("window.questions.splice(0).length"), 1);
        }
    }
    assert.deepEqual(page.errors, []);
});

test("one's own deck is offered by the button alone", async t => {
    const [page, server] = await app(t);
    await open(page);
    await press(page, "dialog", "Предложить колоду");
    await press(page, "dialog", "Отправить");
    await page.waitFor(`${said}.includes("Введите прямую ссылку HTTPS")`);
    await fill(page, "Ссылка HTTPS", "https://github.com/me/deck");
    const status = 'document.querySelector("dialog [role=status]").textContent', shownIn = title => page.eval(`document.querySelector('[data-menu="${title}"] .menu-value').textContent`);
    assert.deepEqual([await shownIn("Учу"), await shownIn("Перевод на")], ["Выберите язык", "Выберите язык"], "not the pair learned");
    await press(page, "dialog", "Отправить");
    await page.waitFor(`${status} === "Не указан язык: Учу, Перевод на"`);
    const first = (await page.menuOptions("Учу")).slice(0, 12).map(([tag]) => tag);
    assert.deepEqual([first[1], first.indexOf("other")], ["sr", 10], "after the languages met most");
    await page.choose("Перевод на", "de");
    // The way to name a language stays whatever is typed.
    await page.tap('[data-menu="Учу"]');
    for (const [text, none] of [["а", ""], ["ъъъ", "Ничего не найдено"]]) {
        const [last, seen, says] = await page.eval(`(() => {
            const line = document.querySelector(".menu-search"), rest = document.querySelector(".menu-rest");
            line.value = ${JSON.stringify(text)};
            line.dispatchEvent(new Event("input", { bubbles: true }));
            const at = rest.lastChild.getBoundingClientRect(), box = rest.getBoundingClientRect();
            return [rest.lastChild.dataset.value, at.top >= box.top && at.bottom <= box.bottom + 1, document.querySelector(".menu-none").textContent];
        })()`);
        assert.deepEqual([last, seen, says], ["other", true, none], text);
    }
    await page.tap('.drop-menu [data-value="other"]');
    await press(page, "dialog", "Отправить");
    await page.waitFor(`${status} === "Не указан язык: Учу"`);
    await fill(page, "Учу: какой язык?", " Старо \t славянский ");
    // Another choice on the other side leaves what is typed.
    await page.choose("Перевод на", "ru");
    assert.equal(await field(page, "Учу: какой язык?"), " Старо \t славянский ");
    await fill(page, "Коротко о колоде", "Моя колода");
    await fill(page, "Почта для ответа, если нужен ответ", "ana@example.org");
    assert.equal(server.posts.some(p => p.kind === "feedback"), false);
    await press(page, "dialog", "Отправить");
    const m = await message(server, page);
    assert.deepEqual([m.kind, m.email, m.text], ["app", "ana@example.org",
        "Каталог колод: предложена колода\nСсылка: https://github.com/me/deck\nЯзыки: Старо славянский → ru\n\nМоя колода"]);
});

const offers = page => page.eval('[...document.querySelectorAll("dialog button")].some(b => b.textContent === "Предложить эту колоду в каталог")');
async function chooseOwn(page) {
    await press(page, "dialog", "Загрузить колоду из файла");
    await page.waitFor("document.querySelector('dialog fieldset:enabled input[type=file]')");
    const root = (await page.send("DOM.getDocument")).root.nodeId;
    const { nodeId } = await page.send("DOM.querySelector", { nodeId: root, selector: "dialog input[type=file]" });
    await page.send("DOM.setFileInputFiles", { nodeId, files: [deckPath] });
    await press(page, "dialog", "Предпросмотр");
    await page.waitFor(`${said}.includes("Сохранить колоду")`);
    await fill(page, "Название колоды", "Mine");
    await page.choose("Учу", "fr");
    await page.choose("Перевод на", "ar");
    await press(page, "dialog", "Сохранить колоду");
    await saved(page);
}

test("a deck of one's own is offered for the catalogue after its import and later, by the button alone", async t => {
    const [page, server] = await app(t);
    await chooseOwn(page);
    await press(page, "dialog", "Предложить эту колоду в каталог");
    assert.equal(await field(page, "Учу"), "fr");
    assert.equal(await field(page, "Перевод на"), "ar");
    assert.equal(await field(page, "Ссылка HTTPS"), "", "a file has no link");
    await page.tap("dialog header button");
    await page.waitFor(`${said}.includes("Удалить колоду")`);
    await toDecks(page);
    await page.tap("dialog .deck-door", "Mine");
    await press(page, "dialog", "Предложить эту колоду в каталог");
    await fill(page, "Ссылка HTTPS", "https://github.com/me/deck");
    assert.equal(server.posts.some(p => p.kind === "feedback"), false);
    await press(page, "dialog", "Отправить");
    assert.equal((await message(server, page)).text, "Каталог колод: предложена колода\nСсылка: https://github.com/me/deck\nЯзыки: fr → ar");
    await page.waitFor(`${said}.includes("Спасибо! Сообщение отправлено") && ${said}.includes("Удалить колоду")`);
});

test("Back takes one step through every view of My decks: the arrow, Escape and the browser", async t => {
    const [page] = await app(t);
    await chooseOwn(page);
    const ways = { arrow: () => page.tap("dialog header button"), escape: () => page.escape(), browser: () => page.eval("history.back()") };
    const root = "Выбрать колоду из готового каталога";
    for (const [name, back] of Object.entries(ways)) {
        const step = async (view, depth) => {
            await back();
            await page.waitFor(`${said}.includes(${JSON.stringify(view)}) && document.querySelector("dialog fieldset:enabled") && history.state.depth === ${2 + depth}`)
                .catch(e => { throw new Error(`${name}, back to ${view}: ${e.message}`); });
        };
        const taken = async () => {
            await page.waitFor(`${said}.includes("Поменять поля местами")`);
            await press(page, "dialog", "Предпросмотр");
            await page.waitFor(`${said}.includes("Определено автоматически")`);
        };
        const noImport = async () => assert.deepEqual(await page.eval('import("./v225/import-inbox.js").then(m => m.jobs())'), []);
        // The deck just saved is on screen the first time.
        if (name === "arrow") await step(root, 1);

        await press(page, "dialog", root);
        await page.choose("Перевод на", "en");
        await page.waitFor(`document.querySelectorAll("dialog [data-deck]").length === 1`);
        await page.tap(flagOf("sr-en-release"));
        await page.waitFor(`${said}.includes("Проблема с колодой")`);
        await step("Каталог колод", 2);
        await choose(page, "sr-en-release", deckPath);
        await taken();
        await step("Поменять поля местами", 3);
        await step("Каталог колод", 2);
        assert.deepEqual(await shown(page), ["sr-en-release"], "at the same filters");
        await noImport();
        await step(root, 1);

        await page.tap("dialog .deck-door", "Mine");
        await page.waitFor(`${said}.includes("Удалить колоду")`);
        await press(page, "dialog", "Предложить эту колоду в каталог");
        await step("Удалить колоду", 2);
        await press(page, "dialog", "Добавить слова");
        await page.waitFor(`${said}.includes("Сохранить в колоду")`);
        await step("Удалить колоду", 2);
        await step(root, 1);

        await press(page, "dialog", "Создать новый список");
        await page.waitFor(`${said}.includes("Новый список")`);
        await step(root, 1);
        await press(page, "dialog", "Загрузить колоду из файла");
        await page.waitFor("document.querySelector('dialog fieldset:enabled input[type=file]')");
        await choose(page, null, deckPath);
        await taken();
        await step("Поменять поля местами", 3);
        await step("Ссылка HTTPS", 2);
        await noImport();
        await step(root, 1);

        await back();
        await page.waitFor("!document.querySelector('dialog') && document.querySelector('.screen.settings') && history.state.depth === 2");
        await page.tap('[data-act="importdeck"]');
        await page.waitFor(`${said}.includes(${JSON.stringify(root)}) && document.querySelector("dialog fieldset:enabled")`);
    }
    assert.deepEqual(page.errors, []);
});

test("a deck of the catalogue is not offered for it", async t => {
    const [page] = await app(t);
    await open(page);
    await choose(page, "sr-ru-hand", deckPath);
    await press(page, "dialog", "Предпросмотр");
    await press(page, "dialog", "Сохранить колоду");
    await saved(page);
    assert.equal(await offers(page), false);
    await toDecks(page);
    await page.tap("dialog .deck-door", "Deck of Boris");
    await page.waitFor(`${said}.includes("Удалить колоду")`);
    assert.equal(await offers(page), false);
    await toDecks(page);
    await open(page);
    assert.match(await page.eval(`document.querySelector(${JSON.stringify(row("sr-ru-hand"))}).innerText`), /уже есть/);
});

test("the list kept from before stands in for one that does not come", async t => {
    const files = { "/dict/catalogue.json": list };
    const [page] = await app(t, { files });
    await open(page);
    await toDecks(page);
    files["/dict/catalogue.json"] = JSON.stringify({ format: 2, decks: [] });
    await open(page);
    assert.match(await page.eval(said), /Показан тот, что загрузился раньше/);
    const [bare] = await app(t, { files: { "/dict/catalogue.json": JSON.stringify({ format: 1, decks: [] }) } });
    await press(bare, "dialog", "Выбрать колоду из готового каталога");
    await bare.waitFor(`${said}.includes("Ничего не найдено")`);
    const [empty] = await app(t, { files });
    await press(empty, "dialog", "Выбрать колоду из готового каталога");
    await empty.waitFor(`${said}.includes("Каталог не загрузился")`);
});
