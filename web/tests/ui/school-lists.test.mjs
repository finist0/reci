import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {launch,serve} from "./chrome.mjs";
import {openSettings} from "./settings-navigation.mjs";

const dialog = "dialog.import-dialog";
async function app(t) {
    const server = await serve();
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}
async function button(page,text) {
    await page.waitFor(`[...document.querySelectorAll("dialog button")].some(b => b.textContent === ${JSON.stringify(text)} && !b.matches(":disabled"))`);
    await page.tap(dialog+" button",text);
}
const type = (page,selector,text) => page.eval(`(() => {
    const el = ${selector};
    el.value = ${JSON.stringify(text)};
    el.dispatchEvent(new Event("input",{bubbles:true}));
})()`);
const labelled = title => `[...document.querySelectorAll("dialog[open] label")].find(l => l.firstChild.textContent === ${JSON.stringify(title)}).control`;
const status = page => page.eval('document.querySelector("dialog [role=status]").textContent');
const rows = page => page.eval(`[...document.querySelectorAll("dialog .list-row")].map(r => [r.querySelector("label").firstChild.textContent,r.querySelector("input").value,r.querySelector("small")?.textContent ?? ""])`);

test("a list made from pasted words and the favourites is saved as a private deck of the pair",async t => {
    const page = await app(t);
    await page.eval(`import("./v216/repo.js").then(R => R.toggleFav(R.word("молим")))`);
    await page.waitFor(`import("./v216/repo.js").then(R => R.progress(R.word("молим")).fav)`);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать список");
    await type(page,labelled("Название списка"),"К пятнице");
    await type(page,'document.querySelector("dialog textarea")',"kuća, molim\nnepoznato – neznano\nnepoznato drugo");
    await button(page,"Добавить слова");
    await page.waitFor('document.querySelectorAll("dialog .list-row").length === 4');
    assert.equal(await page.eval('document.querySelector("dialog textarea").value'),"");
    await button(page,"Добавить избранное");
    assert.deepEqual(await rows(page),[
        ["кућа","дом; здание","Из словаря"],
        ["молим","пожалуйста (в ответ на «хвала»); прошу; что? (переспрос)","Из словаря"],
        ["nepoznato","neznano","Свой перевод"],
        ["nepoznato drugo","",""]]);

    await button(page,"Сохранить список");
    assert.equal(await status(page),"Впишите перевод или уберите слова без перевода");
    await type(page,labelled("nepoznato drugo"),"  ");
    await page.eval(`[...document.querySelectorAll("dialog .list-row")].at(-1).querySelector("button").click()`);
    await page.waitFor('document.querySelectorAll("dialog .list-row").length === 3');
    await type(page,labelled("кућа"),"дом;  кућа-здание");
    await button(page,"Сохранить список");
    await page.waitFor(`[...document.querySelectorAll("dialog button")].some(b => b.textContent === "К пятнице · sr → ru")`);
    assert.equal(await status(page),"Изменения сохранены");

    const saved = await page.eval(`import("./v216/import-library.js").then(async ({ImportLibrary}) => {
        const db = await ImportLibrary.open(indexedDB,false);
        const s = await db.snapshot();
        db.channel?.close(); db.db.close();
        const f = s.families[0];
        return [s.families.length,f.name,f.learned,f.translation,f.sections.map(x => x.name),
            f.cards.map(c => [c.source.slice(0,2),...c.fields.slice(0,2)])];
    })`);
    assert.deepEqual(saved,[1,"К пятнице","sr","ru",["К пятнице"],[
        ["g:","кућа","дом; кућа-здание"],
        ["g:","молим","пожалуйста (в ответ на «хвала»); прошу; что? (переспрос)"],
        ["g:","nepoznato","neznano"]]]);
    await page.waitFor(`import("./v216/repo.js").then(R => R.importedSections.some(([,name]) => name === "К пятнице"))`);
});

test("a list keeps its name and words when it cannot be saved yet",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать список");
    await button(page,"Сохранить список");
    assert.equal(await status(page),"Введите название списка");
    await type(page,labelled("Название списка"),"Пусто");
    await button(page,"Сохранить список");
    assert.equal(await status(page),"Добавьте в список хотя бы одно слово");
    await button(page,"Добавить избранное");
    assert.equal(await status(page),"В избранном нет слов для этой пары языков");
    await type(page,'document.querySelector("dialog textarea")',"ђак");
    await button(page,"Добавить слова");
    await button(page,"Мои колоды");
    await button(page,"Создать список");
    assert.equal(await page.eval(`${labelled("Название списка")}.value`),"Пусто");
    assert.deepEqual(await rows(page),[["ђак","школьник; ученик","Из словаря"]]);
});

test("Wiktionary is asked only for the confirmed words without a translation",async t => {
    const page = await app(t);
    const fx = JSON.parse(readFileSync(new URL("../../../tests/school-lists-wiktionary.json",import.meta.url)));
    const answers = {pospanko:fx.wikitext.find(c => c.title === "ljubav").response,nepoznato:fx.wikitext.find(c => c.title === "кућа").response};
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать список");
    await type(page,labelled("Название списка"),"Вики");
    await type(page,'document.querySelector("dialog textarea")',"кућа, pospanko, nepoznato");
    await button(page,"Добавить слова");
    assert.match(await page.eval('document.querySelector("dialog").innerText'),/по кнопке они будут отправлены на ru\.wiktionary\.org/);
    await page.eval(`(() => {
        const answers = ${JSON.stringify(answers)};
        window.asked = []; window.confirmed = [];
        window.confirm = text => { window.confirmed.push(text); return window.confirmed.length > 1; };
        window.fetch = async (url,init) => {
            window.asked.push([url,init.credentials]);
            return new Response(JSON.stringify(answers[new URL(url).searchParams.get("page")]),{status:200});
        };
    })()`);
    await button(page,"Найти в Викисловаре: 2");
    assert.deepEqual(await page.eval("window.asked"),[],"a declined confirmation sends nothing");
    await button(page,"Найти в Викисловаре: 2");
    await page.waitFor('document.querySelector("dialog [role=status]").textContent.includes("1 из 2")');
    assert.equal(await page.eval("window.confirmed[1]"),"Отправить эти слова на ru.wiktionary.org?\n\npospanko\nnepoznato");
    assert.deepEqual(await page.eval("window.asked.map(([url,credentials]) => [new URL(url).host,new URL(url).searchParams.get('page'),credentials])"),
        [["ru.wiktionary.org","pospanko","omit"],["ru.wiktionary.org","nepoznato","omit"]]);
    assert.deepEqual(await rows(page),[["кућа","дом; здание","Из словаря"],["pospanko","любовь","Викисловарь"],["nepoznato","",""]]);
    await page.eval(`[...document.querySelectorAll("dialog .list-row")].at(-1).querySelector("button").click()`);
    await button(page,"Сохранить список");
    await page.waitFor(`[...document.querySelectorAll("dialog button")].some(b => b.textContent === "Вики · sr → ru")`);
    const card = await page.eval(`import("./v216/import-library.js").then(async ({ImportLibrary}) => {
        const db = await ImportLibrary.open(indexedDB,false);
        const s = await db.snapshot();
        db.channel?.close(); db.db.close();
        return s.families[0].cards[1].fields;
    })`);
    assert.deepEqual(card,["pospanko","любовь","","","Wiktionary (CC BY-SA 4.0): https://ru.wiktionary.org/wiki/ljubav"]);
});

test("a list in columns hides a side, shows one row on a tap and opens the full card on a hold",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать список");
    await type(page,labelled("Название списка"),"Столбик");
    await type(page,'document.querySelector("dialog textarea")',"kuća\nmolim\npospanko – соня");
    await button(page,"Добавить слова");
    await button(page,"Сохранить список");
    await button(page,"Учить столбиком");
    await page.waitFor('!document.querySelector("dialog") && document.querySelector(".screen.columns .col-row")');
    const cells = () => page.eval(`[...document.querySelectorAll(".col-row")].map(r => [r.querySelector(".col-word").textContent,r.querySelector(".col-meaning").textContent])`);
    const molim = "пожалуйста (в ответ на «хвала»); прошу; что? (переспрос)";
    assert.deepEqual(await cells(),[["кућа","дом; здание"],["молим",molim],["pospanko","соня"]]);
    await page.tap('[data-act="colhide"]',"Скрыть переводы");
    assert.deepEqual(await cells(),[["кућа",""],["молим",""],["pospanko",""]]);
    await page.tap(".col-row","pospanko");
    assert.deepEqual(await cells(),[["кућа",""],["молим",""],["pospanko","соня"]]);
    await page.tap('[data-act="colhide"]',"Скрыть слова");
    assert.deepEqual(await cells(),[["","дом; здание"],["",molim],["","соня"]],"another side starts hidden again");
    await page.tap('[data-act="colshuffle"]');
    const shuffled = await cells();
    assert.deepEqual([...shuffled].sort(),[["","дом; здание"],["",molim],["","соня"]].sort());

    await page.longPress(".col-row","дом; здание");
    await page.waitFor('document.querySelector(".screen.detail")');
    assert.match(await page.eval('document.querySelector(".screen.detail").innerText'),/идем кући/,"the dictionary's card of the headword");
    await page.tap('[data-act="back"]');
    await page.waitFor('document.querySelector(".screen.columns")');
    assert.deepEqual(await cells(),shuffled,"the order and the hidden side stay");
    await page.longPress(".col-row","соня");
    await page.waitFor('document.querySelector(".screen.detail")');
    assert.match(await page.eval('document.querySelector(".screen.detail").innerText'),/pospanko/);
});
