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
// The arrow of the dialog is a drawing.
async function back(page) {
    await page.waitFor('document.querySelector("dialog[open] header button:enabled")?.ariaLabel === "Назад"');
    await page.tap("dialog[open] header button");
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
// The view of a deck, with its name at the top.
const opened = (page,name) => page.waitFor(`document.querySelector("dialog h3.deck-name")?.textContent === ${JSON.stringify(name)} && !document.querySelector("dialog fieldset").disabled`);
const status = page => page.eval('document.querySelector("dialog [role=status]").textContent');
const rows = page => page.eval(`[...document.querySelectorAll("dialog .list-row")].map(r => [r.querySelector("label").firstChild.textContent,r.querySelector("input").value,r.querySelector("small")?.textContent ?? ""])`);

test("a list made from pasted words and the favourites is saved as a private deck of the pair",async t => {
    const page = await app(t);
    await page.eval(`import("./v226/repo.js").then(R => R.toggleFav(R.word("молим")))`);
    await page.waitFor(`import("./v226/repo.js").then(R => R.starred(R.word("молим")))`);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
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
    await opened(page,"К пятнице");
    assert.equal(await status(page),"Изменения сохранены");

    const saved = await page.eval(`import("./v226/import-library.js").then(async ({ImportLibrary}) => {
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
    await page.waitFor(`import("./v226/repo.js").then(R => R.importedSections.some(([,name]) => name === "К пятнице"))`);
});

test("words found in the search become a list by way of the favourites, which are then cleared for the next one",async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    for (const word of ["кућа","молим"]) {
        await page.waitFor("document.querySelector('.screen.search [data-input=search]')");
        await type(page,"document.querySelector('[data-input=search]')",word);
        await page.waitFor(`document.querySelector('.row[data-arg="${word}"]')`);
        await page.tap(`.row[data-arg="${word}"]`);
        await page.waitFor("document.querySelector('.screen.detail .star')");
        await page.tap(".screen.detail .star");
        await page.waitFor("document.querySelector('.screen.detail .star.on')");
        await page.tap('[data-act="back"]');
    }
    await page.waitFor("document.querySelector('.screen.search')");
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.card')");
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
    await type(page,labelled("Название списка"),"Урок 5");
    await button(page,"Добавить избранное");
    assert.deepEqual((await rows(page)).map(([word]) => word).sort(),["кућа","молим"]);
    await button(page,"Сохранить список");
    await opened(page,"Урок 5");
    await back(page);
    await page.waitFor('document.querySelector("dialog .deck-door")');
    await back(page);
    await page.waitFor('!document.querySelector("dialog") && document.querySelector(".screen.settings")');
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.card .star')");

    await page.longPress(".star");
    await page.waitFor("/Избранное · 2/.test(document.querySelector('.head h1').textContent)");
    await page.tap(".clear-fav");
    await page.waitFor("document.querySelector('.modal')");
    assert.equal(await page.eval("document.querySelector('.modal .dialog-title').textContent"),"Убрать из избранного 2 карточки?");
    await page.tap(".modal button","Очистить");
    await page.waitFor("/Избранное · 0/.test(document.querySelector('.head h1').textContent)");
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.card')");

    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog fieldset:enabled .deck-door")');
    await page.tap("dialog .deck-door","Урок 5");
    await opened(page,"Урок 5");
    assert.deepEqual((await page.eval('[...document.querySelectorAll("dialog .deck-word b")].map(b => b.textContent)')).sort(),["кућа","молим"]);
    await back(page);
    await button(page,"Создать новый список");
    await button(page,"Добавить избранное");
    assert.equal(await status(page),"В избранном нет слов для этой пары языков");
    assert.deepEqual(page.errors,[]);
});

test("a list keeps its name and words when it cannot be saved yet",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
    await button(page,"Сохранить список");
    assert.equal(await status(page),"Введите название списка");
    await type(page,labelled("Название списка"),"Пусто");
    await button(page,"Сохранить список");
    assert.equal(await status(page),"Добавьте в список хотя бы одно слово");
    await button(page,"Добавить избранное");
    assert.equal(await status(page),"В избранном нет слов для этой пары языков");
    await type(page,'document.querySelector("dialog textarea")',"ђак");
    await button(page,"Добавить слова");
    await back(page);
    await button(page,"Создать новый список");
    assert.equal(await page.eval(`${labelled("Название списка")}.value`),"Пусто");
    assert.deepEqual(await rows(page),[["ђак","школьник; ученик","Из словаря"]]);
});

test("Wiktionary is asked only for the confirmed words without a translation",async t => {
    const page = await app(t);
    const fx = JSON.parse(readFileSync(new URL("../../../tests/school-lists-wiktionary.json",import.meta.url)));
    const answers = {pospanko:fx.wikitext.find(c => c.title === "ljubav").response,nepoznato:fx.wikitext.find(c => c.title === "кућа").response};
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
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
    assert.deepEqual(await page.eval('JSON.parse(localStorage.getItem("reci.listDraft.sr_ru")).rows.map(r => r.meanings)'),
        [["дом","здание"],["любовь"],[]],"the found translations are kept at once");
    await page.eval(`[...document.querySelectorAll("dialog .list-row")].at(-1).querySelector("button").click()`);
    await button(page,"Сохранить список");
    await opened(page,"Вики");
    const card = await page.eval(`import("./v226/import-library.js").then(async ({ImportLibrary}) => {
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
    await button(page,"Создать новый список");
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

async function columnsOf(page,name,text) {
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
    await type(page,labelled("Название списка"),name);
    await type(page,'document.querySelector("dialog textarea")',text);
    await button(page,"Добавить слова");
    await button(page,"Сохранить список");
    await button(page,"Учить столбиком");
    await page.waitFor('!document.querySelector("dialog") && document.querySelector(".screen.columns .col-row")');
}

test("the exercises of a list count an answer once and repeat the mistakes",async t => {
    const page = await app(t);
    await columnsOf(page,"Задания","kuća, ćerka, džep, molim");
    await page.tap('[data-act="drills"]');
    await page.waitFor('document.querySelector(".screen.drills")');
    const kinds = await page.eval(`[...document.querySelectorAll(".screen.drills .row")].map(r => r.innerText.replace(/\\s+/g," "))`);
    assert.deepEqual(kinds,["Слово → перевод Вопросов: 4","Перевод → слово Вопросов: 4","Как пишется Вопросов: 4","Змейка из букв Вопросов: 4","Пропущенное слово Вопросов: 4"]);
    await page.tap('[data-act="drill"]',"Слово → перевод");
    const senses = {"кућа":["дом","здание"],"ћерка":["дочь"],"џеп":["карман"],"молим":["пожалуйста (в ответ на «хвала»)","прошу","что? (переспрос)"]};
    for (let i = 0; i < 4; i++) {
        await page.waitFor(`document.querySelector(".drill-count")?.textContent === "${i + 1} / 4"`);
        const [prompt,options] = await page.eval(`[document.querySelector(".drill-prompt").textContent,[...document.querySelectorAll(".drill-option")].map(o => o.textContent)]`);
        assert.equal(options.length,4);
        assert.equal(options.filter(o => senses[prompt].includes(o)).length,1,`one right option for ${prompt}: ${options}`);
        // The first word is answered wrong, the others right; a second tap changes nothing.
        const pick = i === 0 ? options.find(o => !senses[prompt].includes(o)) : options.find(o => senses[prompt].includes(o));
        await page.tap(".drill-option",pick);
        await page.tap(".drill-option",options.find(o => o !== pick));
        assert.equal(await page.eval('document.querySelector(".drill-verdict").textContent'),i === 0 ? "Ошибка" : "Верно");
        assert.equal(await page.eval('document.querySelectorAll(".drill-option.wrong").length'),i === 0 ? 1 : 0);
        await page.tap('[data-act="drillnext"]');
    }
    await page.waitFor('document.querySelector(".drill-prompt")?.textContent === "Правильно: 3 из 4"');
    await page.tap('[data-act="drillagain"]',"Повторить ошибки");
    await page.waitFor('document.querySelector(".drill-count")?.textContent === "1 / 1"');
});

test("a letter snake is walked from the marked cell through neighbours",async t => {
    const page = await app(t);
    await columnsOf(page,"Змейка","kuća, ćerka, džep");
    await page.tap('[data-act="drills"]');
    await page.tap('[data-act="drill"]',"Змейка из букв");
    const words = {"дом; здание":"кућа","дочь":"ћерка","карман":"џеп"};
    for (let i = 0; i < 3; i++) {
        await page.waitFor(`document.querySelector(".drill-count")?.textContent === "${i + 1} / 3"`);
        const word = await page.eval(`(${JSON.stringify(words)})[document.querySelector(".drill-prompt").textContent]`);
        const path = await page.eval(`(() => {
            const letters = [...${JSON.stringify(words)}[document.querySelector(".drill-prompt").textContent]];
            const cells = [...document.querySelectorAll(".letter-snake .letter-tile")], size = Number(document.querySelector(".letter-snake").style.getPropertyValue("--cols"));
            const walk = trail => {
                if (trail.length === letters.length) return trail;
                const at = trail.at(-1);
                for (const next of [at - size, at + 1, at + size, at - 1]) {
                    if (next < 0 || next >= cells.length || Math.abs(next % size - at % size) + Math.abs(Math.floor(next / size) - Math.floor(at / size)) !== 1) continue;
                    if (trail.includes(next) || cells[next].textContent !== letters[trail.length]) continue;
                    const done = walk([...trail, next]);
                    if (done) return done;
                }
                return null;
            };
            return walk([cells.findIndex(c => c.classList.contains("start"))]);
        })()`);
        assert.ok(path,"the word can be walked");
        assert.equal(await page.eval('document.querySelector(".letter-tile.start").ariaLabel'),(word[0] === "ћ" ? "ћ, мягкое ћ" : word[0] === "џ" ? "џ, твёрдое џ" : word[0]) + ", Начало слова");
        if (i === 0) {
            // Beside the marked cell nothing is taken; a wrong letter after a right one is a mistake.
            await page.draw([`.letter-tile[data-arg="${path[0] ? 0 : 1}"]`]);
            assert.equal(await page.eval('document.querySelectorAll(".letter-tile.tried, .letter-tile.on").length'),0);
            const [k, bad] = await page.eval(`(() => {
                const path = ${JSON.stringify(path)}, cells = [...document.querySelectorAll(".letter-snake .letter-tile")], size = Number(document.querySelector(".letter-snake").style.getPropertyValue("--cols"));
                for (let k = 0; k < path.length - 1; k++) for (const c of [path[k] - size, path[k] + 1, path[k] + size, path[k] - 1]) {
                    if (c >= 0 && c < cells.length && !path.includes(c) && Math.abs(c % size - path[k] % size) < 2 && cells[c].textContent !== cells[path[k + 1]].textContent) return [k, c];
                }
            })()`);
            await page.draw([...path.slice(0, k + 1), bad].map(c => `.letter-tile[data-arg="${c}"]`));
            assert.equal(await page.eval('document.querySelectorAll(".letter-tile.tried").length'),1);
            path.splice(0, k + 1);
        }
        // A tap on the last cell takes it off. Then by taps, and the next word by one line.
        if (i === 1) {
            await page.draw([`.letter-tile[data-arg="${path[0]}"]`]);
            assert.equal(await page.eval('document.querySelectorAll(".letter-tile.on").length'),1);
            await page.draw([`.letter-tile[data-arg="${path[0]}"]`]);
            assert.equal(await page.eval('document.querySelectorAll(".letter-tile.on").length'),0);
        }
        // At the moment the word is whole: the button is there and the field where it was. The last
        // question is left at that moment, by a double tap.
        await page.eval(`(() => {
            const field = document.querySelector(".letter-snake"), place = () => JSON.stringify(field.getBoundingClientRect()), was = place();
            window.whole = null;
            new MutationObserver((_, o) => {
                if (!field.matches(".done")) return;
                o.disconnect();
                const next = document.querySelector('[data-act="drillnext"]');
                window.whole = [!!next, field.isConnected && place() === was, document.activeElement === next, document.querySelectorAll(".drill-verdict").length];
                if (${i} === 2) { next.click(); next.click(); }
            }).observe(field, { attributes: true });
        })()`);
        if (i === 2) await page.draw(path.map(c => `.letter-tile[data-arg="${c}"]`));
        else for (const cell of path) await page.draw([`.letter-tile[data-arg="${cell}"]`]);
        await page.waitFor("window.whole");
        assert.deepEqual(await page.eval("window.whole"),[true,true,true,1]);
        if (i === 2) break;
        assert.equal(await page.eval('document.querySelector(".drill-verdict").textContent.trim()'),(i === 0 ? "Ошибка" : "Верно") + ": " + word);
        await page.tap('[data-act="drillnext"]');
    }
    await page.waitFor('document.querySelector(".drill-prompt")?.textContent === "Правильно: 2 из 3"');
});

test("a missing word is asked with the translation of its sentence",async t => {
    const page = await app(t);
    await columnsOf(page,"Пропуск","kuća, ćerka, džep, molim");
    await page.tap('[data-act="drills"]');
    await page.tap('[data-act="drill"]',"Пропущенное слово");
    const asked = {"Наш дом недалеко от моря.":"кућа","У них сын и две дочери.":"ћерке","Ключи у меня в кармане.":"џепу","- Спасибо за кофе! - Пожалуйста.":"молим"};
    for (let i = 0; i < 4; i++) {
        await page.waitFor(`document.querySelector(".drill-count")?.textContent === "${i + 1} / 4"`);
        const translation = await page.eval('document.querySelector(".drill-hint").textContent');
        assert.ok(asked[translation],`shown before the answer: ${translation}`);
        await page.tap(".drill-option",asked[translation]);
        assert.equal(await page.eval('document.querySelector(".drill-verdict").textContent.trim()'),"Верно");
        assert.equal(await page.eval('document.querySelector(".drill-hint").textContent'),translation);
        await page.tap('[data-act="drillnext"]');
    }
});

test("an unsaved list is not lost by Back or Escape, nor the words still in the box by Save",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
    await type(page,labelled("Название списка"),"Черновик");
    await type(page,'document.querySelector("dialog textarea")',"кућа");
    await button(page,"Добавить слова");
    await type(page,'document.querySelector("dialog textarea")',"pospanko – соня");
    await page.eval('window.confirmed = []; window.confirm = text => { window.confirmed.push(text); return false; }');
    const question = "Список не сохранён. Закрыть и потерять его?";
    for (const step of [() => back(page),() => page.escape(),() => page.eval("history.back()")]) {
        await step();
        await page.waitFor('document.querySelector("dialog").innerText.includes("Создать новый список")');
        assert.deepEqual(await page.eval("window.confirmed"),[],"the list waits in My decks");
        await step();
        await page.waitFor("window.confirmed.length");
        assert.deepEqual(await page.eval("window.confirmed.splice(0)"),[question]);
        await button(page,"Создать новый список");
        assert.deepEqual((await rows(page)).map(r => r[0]),["кућа"]);
    }
    assert.deepEqual((await rows(page)).map(r => r[0]),["кућа"]);
    assert.equal(await page.eval('document.querySelector("dialog textarea").value'),"pospanko – соня");
    const asked = await page.eval("window.confirmed.length");
    await button(page,"Сохранить список");
    await button(page,"Учить столбиком");
    await page.waitFor('!document.querySelector("dialog") && document.querySelector(".screen.columns .col-row")');
    assert.deepEqual(await page.eval('[...document.querySelectorAll(".col-word")].map(w => w.textContent)'),["кућа","pospanko"]);
    assert.equal(await page.eval("window.confirmed.length"),asked,"a saved list is left without a question");
});

test("an unsaved list outlives a reload of the page, a saved one does not come back",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
    await type(page,labelled("Название списка"),"Черновик");
    await type(page,'document.querySelector("dialog textarea")',"кућа");
    await button(page,"Добавить слова");
    await type(page,'document.querySelector("dialog textarea")',"pospanko – соня");
    const again = async () => {
        await page.reload();
        await openSettings(page);
        await page.tap('[data-act="importdeck"]');
        await button(page,"Создать новый список");
    };
    await again();
    assert.equal(await page.eval(labelled("Название списка") + ".value"),"Черновик");
    assert.deepEqual((await rows(page)).map(r => r[0]),["кућа"]);
    assert.equal(await page.eval('document.querySelector("dialog textarea").value'),"pospanko – соня");
    await button(page,"Сохранить список");
    await opened(page,"Черновик");
    await again();
    assert.deepEqual(await rows(page),[]);
});

test("a list is forgotten when its loss is confirmed",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
    await type(page,'document.querySelector("dialog textarea")',"кућа");
    await button(page,"Добавить слова");
    await page.eval('window.confirm = () => true');
    await back(page);
    await back(page);
    await page.waitFor('!document.querySelector("dialog")');
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
    assert.deepEqual(await rows(page),[]);
});

test("a list saved is said to be saved when the decks cannot be read after it",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Создать новый список");
    await type(page,labelled("Название списка"),"Сохранён");
    await type(page,'document.querySelector("dialog textarea")',"кућа");
    await button(page,"Добавить слова");
    await page.eval(`(() => {
        const real = IDBDatabase.prototype.transaction;
        let written = false;
        IDBDatabase.prototype.transaction = function (stores,mode,...rest) {
            if (written && mode !== "readwrite") throw new DOMException("closed","InvalidStateError");
            written ||= mode === "readwrite" && [stores].flat().includes("families");
            return real.call(this,stores,mode,...rest);
        };
        window.readAgain = () => { IDBDatabase.prototype.transaction = real; };
    })()`);
    await button(page,"Сохранить список");
    await page.waitFor('document.querySelector("dialog fieldset").textContent.includes("Изменения сохранены")');
    assert.equal(await status(page),"");
    await page.eval("window.readAgain()");
    await back(page);
    await page.waitFor(`[...document.querySelectorAll("dialog .deck-door b")].filter(b => b.textContent === "Сохранён").length === 1`);
});
