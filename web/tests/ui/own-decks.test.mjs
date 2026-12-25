// «Мои колоды»: its first view with three equal ways to add a deck, and the view of one's own deck,
// where the name, the languages and the words are changed in their places.
// Usage: node --test web/tests/ui/own-decks.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { launch, serve } from "./chrome.mjs";
import { openSettings } from "./settings-navigation.mjs";

const said = 'document.querySelector("dialog").innerText';
const ready = 'document.querySelector("dialog fieldset:enabled")';
const PLATES = ["Создать новый список", "Загрузить колоду из файла", "Выбрать колоду из готового каталога"];

// decks: {id, name, learned, translation, words: [[word, meaning]]}; the first word of each has progress.
async function app(t, decks = []) {
    const server = await serve();
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    if (decks.length) await page.eval(`(async decks => {
        const { ImportLibrary } = await import("./v225/import-library.js");
        const db = await ImportLibrary.open();
        for (const { words, ...deck } of decks) {
            const cards = words.map(([word, meaning], i) => ({ guid: "w" + i, word, meaning, sections: [{ id: "list", name: deck.name }] }));
            await db.commit(deck, { cards }, await db.revision());
            const first = (await db.snapshot()).families.find(f => f.id === deck.id).cards[0];
            await db.put(deck.id, first.id, { seen: 2, state: 1, fav: true });
        }
        db.channel?.close(); db.db.close();
    })(${JSON.stringify(decks)}).then(() => null)`);
    await page.reload();
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor(`${ready} && ${said}.includes("${PLATES[1]}")`);
    return page;
}
const list = { id: "list", name: "К пятнице", learned: "sr", translation: "ru", words: [["кућа", "дом; здание"], ["ђак", "ученик"], ["pospanko", "соня"]] };
const press = async (page, text) => {
    await page.waitFor(`[...document.querySelectorAll("dialog button:enabled:not([hidden])")].some(b => b.textContent === ${JSON.stringify(text)})`);
    await page.tap("dialog button:enabled:not([hidden])", text);
};
async function open(page, name) {
    await page.tap("dialog .deck-door", name);
    await page.waitFor(`document.querySelector("dialog fieldset:enabled h3.deck-name")?.textContent === ${JSON.stringify(name)}`);
}
const languages = async (page, learned, translation) => {
    await page.waitFor(`document.querySelector('dialog fieldset:enabled [data-menu="Учу"]')`);
    await page.choose("Учу", learned);
    await page.choose("Перевод на", translation);
};
const words = page => page.eval('[...document.querySelectorAll("dialog .deck-word")].map(b => [b.querySelector("b").textContent, b.querySelector("span").textContent])');
const fill = (page, title, text) => page.eval(`(() => {
    const input = [...document.querySelectorAll("dialog label")].find(l => l.firstChild.textContent === ${JSON.stringify(title)}).control;
    input.value = ${JSON.stringify(text)};
    input.dispatchEvent(new Event("input", { bubbles: true }));
})()`);
const library = page => page.eval(`(async () => {
    const db = await (await import("./v225/import-library.js")).ImportLibrary.open(indexedDB, false);
    const s = await db.snapshot();
    db.channel?.close(); db.db.close();
    return s.families.map(f => ({ name: f.name, pair: [f.learned, f.translation], sections: f.sections.map(x => x.name),
        cards: f.cards.map(c => [c.id, ...c.fields.slice(0, 2), s.progress.get(c.id)?.fav ?? false, s.progress.get(c.id)?.seen ?? 0]) }));
})()`);
const saved = page => page.waitFor(`${ready} && document.querySelector("dialog [role=status]").textContent === "Изменения сохранены"`);
const answer = (page, yes) => page.eval(`window.asked = []; window.confirm = text => { window.asked.push(text); return ${yes}; }; null`);
const boxes = (page, selector) => page.eval(`[...document.querySelectorAll(${JSON.stringify(selector)})].map(e => e.getBoundingClientRect()).map(r => [r.left, r.top, r.right, r.bottom])`);

test("the first view has one's own decks at the top and three equal ways to add one under them", async t => {
    const empty = await app(t);
    assert.match(await empty.eval(said), /Своих колод и списков пока нет/);
    const page = await app(t, [list, { ...list, id: "other", name: "Cours", learned: "fr", words: [["pain", "хлеб"]] }]);
    const doors = await page.eval('[...document.querySelectorAll("dialog .deck-door")].map(b => b.innerText.replace(/\\s+/g, " ").trim())');
    assert.deepEqual(doors, ["К пятнице сербский → русский · Карточек: 3", "Cours французский → русский · Карточек: 1", ...PLATES]);
    for (const [width, size] of [[390, ""], [320, ""], [320, "32px"]]) {
        await page.send("Emulation.setDeviceMetricsOverride", { width, height: 700, deviceScaleFactor: 1, mobile: true });
        await page.eval(`document.querySelector("dialog").style.fontSize = "${size}"`);
        const plates = (await boxes(page, "dialog .deck-door")).slice(-3);
        assert.ok(plates.every(([left, , right]) => left === plates[0][0] && right === plates[0][2] && right <= width), `${width} ${size}: ${plates}`);
        const heights = plates.map(([, top, , bottom]) => bottom - top);
        assert.ok(Math.max(...heights) - Math.min(...heights) < 1, `${width} ${size}: ${heights}`);
        assert.ok(await page.eval('document.querySelector("dialog").scrollWidth <= document.querySelector("dialog").clientWidth'), `${width} ${size}`);
    }
    for (const [plate, view] of [[PLATES[0], "Новый список"], [PLATES[1], "Ссылка HTTPS"], [PLATES[2], "Каталог колод"]]) {
        await press(page, plate);
        await page.waitFor(`${ready} && ${said}.includes("${view}")`);
        assert.doesNotMatch((await page.eval('[...document.querySelectorAll("dialog fieldset button")].map(b => b.textContent).join("\\n")')), /^(Назад|Мои колоды)/m, "the arrow alone goes back");
        await page.tap("dialog header button");
        await page.waitFor(`${ready} && ${said}.includes("${PLATES[1]}")`);
    }
    assert.deepEqual(page.errors, []);
});

test("a name is typed over in its place, and Escape gives it up", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    const pencil = 'dialog button[aria-label="Переименовать"]';
    await page.tap(pencil);
    await page.waitFor('document.activeElement?.matches("input.deck-name")');
    await page.type("Никак");
    await answer(page, true);
    await page.escape();
    await page.waitFor('document.querySelector("dialog h3.deck-name")?.textContent === "К пятнице"');
    await page.tap(pencil);
    await page.waitFor('document.activeElement?.matches("input.deck-name")');
    await page.type("К субботе");
    await page.enter();
    await saved(page);
    assert.equal(await page.eval('document.querySelector("dialog h3.deck-name").textContent'), "К субботе");
    const [deck] = await library(page);
    assert.deepEqual([deck.name, deck.sections], ["К субботе", ["К субботе"]]);
    await page.waitFor(`import("./v225/repo.js").then(R => R.importedSections.some(([, name]) => name === "К субботе"))`);
});

test("the two languages stand in one row and are changed at once, the same one on both sides trades places", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    for (const [width, size] of [[390, ""], [320, ""], [320, "32px"]]) {
        await page.send("Emulation.setDeviceMetricsOverride", { width, height: 700, deviceScaleFactor: 1, mobile: true });
        await page.eval(`document.querySelector("dialog").style.fontSize = "${size}"`);
        const [learned, translation] = await boxes(page, "dialog .import-filters .menu-field");
        assert.ok(learned[3] === translation[3] && learned[2] < translation[0] && translation[2] <= width, `${width} ${size}: ${learned} | ${translation}`);
        const [[, , right, bottom], [left, top]] = [(await boxes(page, "dialog .deck-name"))[0], (await boxes(page, "dialog .deck-name + button"))[0]];
        assert.ok(right <= left && top < bottom, `${width} ${size}: the pencil is beside the name`);
    }
    const options = await page.menuOptions("Учу");
    assert.deepEqual(options.slice(0, 2), [["sr", "сербский"], ["ru", "русский"]], "the present one first");
    assert.equal(new Set(options.map(([value]) => value)).size, options.length);
    await answer(page, false);
    await page.choose("Перевод на", "en");
    await saved(page);
    assert.deepEqual((await library(page))[0].pair, ["sr", "en"]);
    const [[, , , under]] = await boxes(page, "dialog header"), [[, top]] = await boxes(page, "dialog .import-filters .menu-field");
    assert.ok(top >= under, `what came of the change does not cover the field: ${top}, ${under}`);
    await page.choose("Учу", "en");
    await page.waitFor(`${ready} && document.querySelector('[data-menu="Учу"]').value === "en"`);
    const [deck] = await library(page);
    assert.deepEqual([deck.pair, deck.cards[0].slice(3)], [["en", "sr"], [true, 2]]);
    assert.deepEqual(await page.eval("window.asked"), []);
});

test("a word is corrected in its place and keeps its progress and star", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    assert.deepEqual(await words(page), list.words);
    const [before] = await library(page);
    await page.tap("dialog .deck-word", "кућа");
    await fill(page, "Слово", "ку̏ћа");
    await fill(page, "Перевод", "");
    await press(page, "Сохранить");
    await page.waitFor(`${ready} && ${said}.includes("Впишите и слово, и перевод")`);
    await fill(page, "Перевод", "дом");
    await press(page, "Сохранить");
    await saved(page);
    assert.deepEqual((await words(page))[0], ["ку̏ћа", "дом"]);
    const [after] = await library(page);
    assert.deepEqual(after.cards, [[before.cards[0][0], "ку̏ћа", "дом", true, 2], ...before.cards.slice(1)]);
    await page.waitFor(`import("./v225/repo.js").then(R => R.words.some(w => w.family && w.meanings[0] === "дом"))`);
});

test("a correction not saved is not lost by a step back or another word without a question", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    await page.tap("dialog .deck-word", "ђак");
    await fill(page, "Перевод", "школьник");
    await answer(page, false);
    const typed = () => page.eval('document.querySelector("dialog .deck-editor textarea").value');
    for (const away of [() => page.escape(), () => page.eval("history.back()"), () => page.tap("dialog header button"), () => page.tap("dialog .deck-word", "pospanko"), () => press(page, "Учить столбиком")]) {
        await away();
        await page.waitFor("window.asked.length === 1");
        assert.deepEqual(await page.eval("window.asked.splice(0)"), ["Исправление не сохранено. Закрыть без него?"]);
        assert.equal(await typed(), "школьник");
    }
    await answer(page, true);
    await press(page, "Отмена");
    await page.waitFor('!document.querySelector("dialog .deck-editor")');
    assert.deepEqual(await words(page), list.words);
});

test("clearing the favourites takes the star off a word of one's own deck too and keeps its progress", async t => {
    const page = await app(t, [list]);
    await page.eval(`import("./v225/repo.js").then(R => R.toggleFav(R.word("молим")))`);
    await page.tap("dialog header button");
    await page.waitFor('!document.querySelector("dialog")');
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.card .star')");
    await page.longPress(".star");
    await page.waitFor("/Избранное · 2/.test(document.querySelector('.head h1').textContent)");
    // Its own page has the star as well.
    await page.tap(".row", "кућа");
    await page.waitFor("document.querySelector('.screen.detail .star.on')");
    await page.tap('[data-act="back"]');
    await page.tap(".clear-fav");
    await page.waitFor("document.querySelector('.modal')");
    await page.tap(".modal button", "Очистить");
    await page.waitFor("/Избранное · 0/.test(document.querySelector('.head h1').textContent)");
    assert.deepEqual((await library(page))[0].cards.map(c => c.slice(3)), [[false, 2], [false, 0], [false, 0]]);
    assert.equal(await page.eval(`import("./v225/repo.js").then(R => R.starred(R.word("молим")))`), false);
    assert.deepEqual(page.errors, []);
});

test("a word is removed after a question that tells what goes with it, and the last one stays", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    await answer(page, true);
    const remove = async word => {
        await page.tap("dialog .deck-word", word);
        await press(page, "Убрать");
        await page.waitFor(ready);
        return page.eval("window.asked.splice(0)");
    };
    assert.deepEqual(await remove("ђак"), ["Убрать «ђак» из колоды?"]);
    await saved(page);
    assert.deepEqual(await remove("кућа"), ["Убрать «кућа» из колоды?\nПрогресс и звезда этого слова пропадут."]);
    await page.waitFor('document.querySelectorAll("dialog .deck-word").length === 1');
    assert.deepEqual(await remove("pospanko"), []);
    await page.waitFor(`${said}.includes("хотя бы одно слово")`);
    assert.deepEqual((await library(page))[0].cards.map(c => c.slice(1)), [["pospanko", "соня", false, 0]]);
});

test("words are added to a deck as to a new list, and one it has is not added twice", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    await press(page, "Добавить слова");
    await page.waitFor(`${said}.includes("Сохранить в колоду")`);
    await fill(page, "Слова", "kuća, molim\nneznano – незнакомое");
    await press(page, "Добавить слова");
    await page.waitFor(`${said}.includes("Уже есть в колоде: 1")`);
    // Left and opened again, the words not saved are still there.
    await page.escape();
    await page.waitFor(`${said}.includes("Удалить колоду")`);
    await press(page, "Добавить слова");
    assert.deepEqual(await page.eval('[...document.querySelectorAll("dialog .list-row label")].map(l => l.firstChild.textContent)'), ["молим", "neznano"]);
    await press(page, "Сохранить в колоду");
    await page.waitFor(`${ready} && ${said}.includes("Добавлено слов: 2")`);
    assert.deepEqual((await words(page)).map(([word]) => word), ["кућа", "ђак", "pospanko", "молим", "neznano"]);
    const [deck] = await library(page);
    assert.deepEqual([deck.cards.length, deck.cards[0].slice(3)], [5, [true, 2]]);
});

test("words without a translation are asked for, also when the deck has some of those typed", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    await press(page, "Добавить слова");
    await page.waitFor(`${said}.includes("Сохранить в колоду")`);
    await fill(page, "Слова", "кућа, neznano");
    await press(page, "Сохранить в колоду");
    await page.waitFor(`${said}.includes("Впишите перевод или уберите слова без перевода")`);
    await fill(page, "neznano", "незнакомое");
    await press(page, "Сохранить в колоду");
    await page.waitFor(`${ready} && ${said}.includes("Добавлено слов: 1")`);
    await press(page, "Добавить слова");
    await fill(page, "Слова", "кућа");
    await press(page, "Сохранить в колоду");
    await page.waitFor(`${said}.includes("Уже есть в колоде: 1")`);
    assert.equal((await library(page))[0].cards.length, 4);
});

const drop = (page, text = "pain\thleb") => page.eval(`(() => {
    const dataTransfer = new DataTransfer();
    dataTransfer.items.add(new File([${JSON.stringify(text)}], "words.tsv"));
    document.querySelector("dialog").dispatchEvent(new DragEvent("drop", { dataTransfer }));
})()`);

test("a file dropped on a correction not saved asks first", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    await page.tap("dialog .deck-word", "ђак");
    await fill(page, "Перевод", "школьник");
    await answer(page, false);
    await drop(page);
    assert.deepEqual(await page.eval("window.asked"), ["Исправление не сохранено. Закрыть без него?"]);
    assert.equal(await page.eval('document.querySelector("dialog .deck-editor textarea").value'), "школьник");
    await answer(page, true);
    await drop(page);
    await page.waitFor(`${said}.includes("Поменять поля местами")`);
});

test("a language not guessed is asked for, and one without a code of two letters can be chosen", async t => {
    const page = await app(t, [list]);
    // A letter of Macedonian, which is not guessed.
    await drop(page, "ќерка\tkći");
    await press(page, "Предпросмотр");
    await page.waitFor(`${ready} && document.querySelector('[data-menu="Учу"] .menu-value')?.textContent === "Выберите язык"`);
    assert.equal(await page.eval('document.querySelectorAll("dialog datalist, dialog select").length'), 0);
    await press(page, "Сохранить колоду");
    await page.waitFor(`${ready} && document.querySelector("dialog [role=status]").textContent.includes("Проверьте языки")`);
    await languages(page, "grc", "sr");
    await press(page, "Сохранить колоду");
    await saved(page);
    assert.equal(await page.eval(`document.querySelector('[data-menu="Учу"]').value`), "grc");
    assert.deepEqual((await library(page)).map(f => f.pair), [["sr", "ru"], ["grc", "sr"]]);
    assert.deepEqual(page.errors, []);
});

const found = page => page.eval('[...document.querySelectorAll(".drop-menu .menu-rest [role=option]")].map(o => o.dataset.value)');
const search = (page, text) => page.eval(`(() => {
    const line = document.querySelector(".drop-menu .menu-search");
    line.value = ${JSON.stringify(text)};
    line.dispatchEvent(new Event("input", { bubbles: true }));
})()`);
const openLanguages = async (page, name = "Учу") => {
    await page.tap(`[data-menu="${name}"]`);
    await page.waitFor('document.querySelector(".drop-menu .menu-search")');
};

test("a language is searched in its menu under the present one, by its name, its own name and its code", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    await openLanguages(page);
    assert.deepEqual(await page.eval('[...document.querySelector(".drop-menu").children].slice(0, 3).map(e => e.className)'), ["menu-head", "menu-search", "menu-rest"]);
    assert.equal(await page.eval('document.querySelector(".menu-head .menu-value").textContent'), "сербский");
    const all = await found(page);
    assert.ok(all.length > 400 && !all.includes("sr"), String(all.length));
    for (const [text, tag] of [["НЕМ", "de"], ["francais", "fr"], ["grc", "grc"], ["абхаз", "ab"]]) {
        await search(page, text);
        assert.equal((await found(page))[0], tag, text);
    }
    await search(page, "ъъъ");
    assert.deepEqual([await found(page), await page.eval('document.querySelector(".menu-none").textContent')], [[], "Ничего не найдено"]);
    await search(page, "");
    assert.deepEqual([await found(page), await page.eval('document.querySelector(".menu-none").offsetHeight')], [all, 0]);
    // The line stays while the list goes.
    const top = () => page.eval('document.querySelector(".menu-search").getBoundingClientRect().top');
    const before = await top();
    await page.eval('document.querySelector(".menu-rest").scrollTop = 4000');
    assert.equal(await top(), before);
    await search(page, "древнегр");
    await page.tap('.drop-menu [data-value="grc"]');
    await saved(page);
    assert.deepEqual((await library(page))[0].pair, ["grc", "ru"]);
    assert.deepEqual(page.errors, []);
});

test("the keyboard goes through a searched menu: letters into the line, arrows, Enter and Escape", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    const at = () => page.eval('(e => e.className === "menu-search" ? "line" : e.dataset.value ?? e.dataset.menu)(document.activeElement)');
    await openLanguages(page);
    await page.eval('document.querySelector(".menu-head").focus()');
    await page.key("ArrowDown", 40);
    assert.equal(await at(), "line");
    await page.key("ArrowDown", 40);
    assert.equal(await at(), "ru", "the first of the list");
    await page.key("ArrowUp", 38);
    assert.equal(await at(), "line");
    await page.type("итал");
    assert.equal((await found(page))[0], "it");
    await page.escape();
    assert.deepEqual([await at(), await page.eval('!!document.querySelector(".drop-menu") || !document.querySelector("dialog").open')], ["Учу", false]);
    await openLanguages(page);
    assert.ok((await found(page)).length > 400, "what was typed is forgotten");
    await page.eval('document.querySelector(".menu-search").focus()');
    await page.enter();
    assert.ok(await page.eval('!!document.querySelector(".drop-menu")'), "an empty line chooses nothing");
    // The present value is not in the list below, and the next best is not what was typed.
    await page.type("ъъъ");
    await page.enter();
    assert.ok(await page.eval('!!document.querySelector(".drop-menu")'), "nothing found chooses nothing");
    await search(page, "сербский");
    assert.notEqual((await found(page))[0], "sr");
    await page.enter();
    assert.deepEqual([await at(), await page.eval('!!document.querySelector(".drop-menu")')], ["Учу", false]);
    assert.deepEqual((await library(page))[0].pair, ["sr", "ru"]);
    await openLanguages(page);
    await page.eval('document.querySelector(".menu-search").focus()');
    await page.type("итал");
    await page.enter();
    await saved(page);
    assert.deepEqual((await library(page))[0].pair, ["it", "ru"]);
    assert.deepEqual(page.errors, []);
});

test("a searched menu keeps over the keyboard of a phone, and its text is not zoomed", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    await openLanguages(page);
    await page.eval(`(() => {
        const v = visualViewport;
        Object.defineProperty(v, "height", { configurable: true, get: () => 460 });
        v.dispatchEvent(new Event("resize"));
    })()`);
    const { bottom, height, field, line, size } = await page.eval(`(() => { const box = document.querySelector(".drop-menu").getBoundingClientRect();
        return { bottom: box.bottom, height: document.querySelector(".menu-rest").clientHeight, field: document.querySelector('[data-menu="Учу"]').getBoundingClientRect().top - box.top,
            line: document.querySelector(".menu-search").getBoundingClientRect().bottom, size: parseFloat(getComputedStyle(document.querySelector(".menu-search")).fontSize) }; })()`);
    assert.ok(bottom <= 460 && height >= 44 && line < 460, `${bottom} ${height} ${line}`);
    assert.ok(Math.abs(field) < 1, "still over its field");
    assert.ok(size >= 16);
});

test("Back leads to the decks when the open one was deleted in another tab during an import", async t => {
    const page = await app(t, [list]);
    await open(page, "К пятнице");
    await drop(page);
    await press(page, "Предпросмотр");
    await languages(page, "fr", "sr");
    await page.eval(`(async () => {
        const db = await (await import("./v225/import-library.js")).ImportLibrary.open();
        await db.delete("list", await db.revision());
        db.channel?.close(); db.db.close();
    })().then(() => null)`);
    await press(page, "Сохранить колоду");
    await page.waitFor(`${ready} && ${said}.includes("Колода изменилась")`);
    await page.tap("dialog header button");
    await page.waitFor(`${ready} && ${said}.includes("Своих колод и списков пока нет")`);
    assert.deepEqual(page.errors, []);
});

test("a long deck is drawn in portions, is searched, and stays in its place after a correction", async t => {
    const page = await app(t, [{ id: "long", name: "Cours", learned: "fr", translation: "ru", words: Array.from({ length: 3000 }, (_, i) => [`mot ${i}`, `слово ${i}`]) }]);
    await open(page, "Cours");
    const drawn = () => page.eval('document.querySelectorAll("dialog .deck-word").length');
    assert.equal(await drawn(), 50);
    await press(page, "Показать ещё: 50");
    assert.equal(await drawn(), 100);
    await page.tap("dialog .deck-word", "mot 90");
    const at = await page.eval('document.querySelector("dialog").scrollTop');
    await fill(page, "Перевод", "другое");
    await press(page, "Сохранить");
    await saved(page);
    assert.equal(await drawn(), 100);
    assert.ok(Math.abs(await page.eval('document.querySelector("dialog").scrollTop') - at) < 300, "not thrown to the top");
    assert.ok(await page.eval('document.activeElement.textContent.startsWith("mot 90")'));
    for (const [query, count] of [["MOT 299", 11], ["слово 2999", 1], ["другое", 1], ["нет такого", 0]]) {
        await fill(page, "Найти слово", query);
        assert.equal(await drawn(), count, query);
    }
    assert.match(await page.eval(said), /Ничего не найдено/);
});
