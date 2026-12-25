// Every setting of the web app, changed through the settings screen and checked on the card.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { readFileSync } from "node:fs";
import { openSettings, enterSection, settingsBack } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, options) {
    const page = await launch(options);
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

const current = page => page.eval("import('./v225/repo.js').then(R => { const w = R.current(); return w && { key: w.key, cyr: w.cyr, acc: w.acc, level: w.level, pos: w.pos }; })");
const prefs = page => page.eval("import('./v225/store.js').then(S => ({ ...S.prefs }))");
const has = (page, sel) => page.eval(`!!document.querySelector(${JSON.stringify(sel)})`);
const textOf = (page, sel) => page.eval(`document.querySelector(${JSON.stringify(sel)})?.textContent.trim() ?? null`);

async function settings(page, section, ...taps) {
    await openSettings(page, section);
    for (const sel of taps) await page.tap(sel);
    if (section) await settingsBack(page);
    await page.tap('[data-act="back"]');
}

test("What to learn: one level in alphabetical order", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="categories"]');
    for (const id of ["L3", "L4", "X:phrase", "X:compare", "X:note", "L1"]) await page.tap(`[data-act="toggle"][data-arg="${id}"]`);
    await page.tap('[data-act="order"][data-arg="2"]');
    await page.tap('[data-act="learn"]');
    assert.match(await page.text(), /A1 · Начальный · По алфавиту/);
    await page.tap('[data-act="back"]');
    const w = await current(page);
    assert.equal(w.level, 1);
    const first = await page.eval(`import('./v225/repo.js').then(R => {
        const coll = new Intl.Collator("sr");
        return R.words.filter(w => w.level === 1 && w.pos !== "phrase").map(w => w.cyr).sort(coll.compare)[0];
    })`);
    assert.equal(w.cyr, first);
});

test("What to learn: with nothing left the card says so and offers a choice", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="categories"]');
    for (const id of ["L3", "L4", "X:phrase", "X:compare", "X:note", "M:fav"]) await page.tap(`[data-act="toggle"][data-arg="${id}"]`);
    await page.tap('[data-act="learn"]');
    await page.tap('[data-act="back"]');
    assert.match(await page.text(), /Здесь пока пусто/);
    await page.tap(".primary", "Выбрать слова");
    assert.match(await page.text(), /Что учим/);
});

test("a hidden word keeps its Serbian forms out of the translations", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ currentKey: "пробудити", cardMode: 1 }) } });
    await page.waitFor("document.querySelector('.reveal')");
    const shown = await page.eval("document.querySelector('.meanings').innerText");
    assert.match(shown, /проснуться \(…\)/);
    assert.doesNotMatch(shown, /пробудити/);
    await page.tap(".reveal", "Показать слово");
    assert.match(await page.eval("document.querySelector('.meanings').innerText"), /проснуться \(пробудити се\)/);
});

test("Cards: translation only hides the word, word only covers the translation", async t => {
    const page = await app(t);
    await settings(page, "learning", '[data-act="cardmode"][data-arg="1"]');
    assert.equal(await has(page, ".headword"), false);
    await page.tap(".reveal", "Показать слово");
    assert.equal(await has(page, ".headword"), true);

    await settings(page, "learning", '[data-act="cardmode"][data-arg="2"]');
    assert.equal(await has(page, ".headword"), true);
    await page.tap(".cover", "Показать перевод");
    assert.equal(await has(page, ".cover"), false);

    await settings(page, "learning", '[data-act="cardmode"][data-arg="0"]');
    assert.equal(await has(page, ".headword"), true);
    assert.equal(await has(page, ".cover"), false);
    await page.tap('[data-act="next"]');
    assert.equal(await has(page, ".headword"), true);
});

test("a covered translation is out of reach of a screen reader until it is uncovered", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ currentKey: "кућа", cardMode: 2 }) } });
    await page.waitFor("document.querySelector('.cover')");
    const inert = sel => page.eval(`!!document.querySelector(${JSON.stringify(sel)}).closest("[inert]")`);
    assert.equal(await inert(".meanings"), true);
    assert.equal(await inert(".cover"), false, "the button cannot be pressed");
    await page.eval("document.querySelector('.cover').focus()");
    await page.enter();
    await page.waitFor("!document.querySelector('.cover')");
    assert.equal(await inert(".meanings"), false);
    assert.match(await page.eval("document.activeElement.innerText"), /дом\s+2\s+здание/, "the focus is not on the translation");
});

test("Words at a time: the cards cycle through that many words", async t => {
    const page = await app(t);
    await settings(page, "learning", '[data-act="activesize"][data-arg="0"]');
    const seen = new Set();
    for (let i = 0; i < 30; i++) {
        const w = await current(page);
        if (w.pos !== "compare" && w.pos !== "note") seen.add(w.key);
        await page.tap('[data-act="next"]');
    }
    assert.equal(seen.size, 10);
});

test("Know / Don't know buttons can be hidden", async t => {
    const page = await app(t);
    assert.equal(await has(page, ".marks"), true);
    await settings(page, "learning", '[data-act="usemarks"]');
    assert.equal(await has(page, ".marks"), false);
    await settings(page, "learning", '[data-act="usemarks"]');
    assert.equal(await has(page, ".marks"), true);
});

test("Check learned words can be turned off", async t => {
    const page = await app(t);
    await settings(page, "learning", '[data-act="reviewknown"]');
    assert.equal((await prefs(page)).reviewKnown, false);
    await page.reload();
    assert.equal((await prefs(page)).reviewKnown, false);
});

test("Alphabet and the second script line", async t => {
    const page = await app(t);
    const cyrillic = /[Ѐ-ӿ]/;
    assert.match(await textOf(page, ".headword"), cyrillic);
    assert.doesNotMatch(await textOf(page, ".secondary"), cyrillic);

    await settings(page, null, '[data-act="alphabet"][data-arg="1"]');
    assert.doesNotMatch(await textOf(page, ".headword"), cyrillic);
    assert.match(await textOf(page, ".secondary"), cyrillic);

    await settings(page, null, '[data-act="bothscripts"]');
    assert.equal(await has(page, ".secondary"), false);
});

test("The key of the marks is offered and can be turned off with full accentuation only", async t => {
    const page = await app(t);
    const withMarks = w => w.acc && !["compare", "note"].includes(w.pos);
    for (let i = 0; i < 20 && !withMarks(await current(page)); i++) await page.tap('[data-act="next"]');
    assert.ok(withMarks(await current(page)), "no word with stress marks in the first cards");
    const key = '[data-act="accentkey"]';
    // The headword is a button only when it opens the key.
    const tapHeadword = async () => {
        if (!(await has(page, "button.headword"))) return false;
        await page.tap("button.headword");
        await page.waitFor("/кажется сдвинутым на следующий слог/.test(document.getElementById('app').innerText)");
        await page.tap('[data-act="back"]');
        return true;
    };
    await openSettings(page);
    assert.equal(await has(page, key), false, "no switch with the stressed syllable only");
    await page.tap('[data-act="accents"][data-arg="2"]');
    assert.equal(await has(page, key), false, "no switch without marks");
    await page.tap('[data-act="accents"][data-arg="0"]');
    assert.ok(await has(page, key));
    await page.tap('[data-act="back"]');
    assert.ok(await tapHeadword(), "the key is on by default");

    await settings(page, null, key);
    assert.equal((await prefs(page)).accentKey, false);
    assert.equal(await tapHeadword(), false, "the key is off");
    assert.equal(await has(page, ".legend"), false, "no short key either");
    await settings(page, null, key);
    assert.ok(await tapHeadword());

    await settings(page, null, '[data-act="accents"][data-arg="1"]');
    assert.equal(await tapHeadword(), false, "no key with the stressed syllable only");
});

test("Stress marks: full, the stressed vowel only, none", async t => {
    const page = await app(t);
    for (let i = 0; i < 20 && !(await current(page)).acc; i++) await page.tap('[data-act="next"]');
    const w = await current(page);
    assert.ok(w.acc, "no word with stress marks in the first cards");
    const marks = /[̀-ͯ]/g;

    await settings(page, null, '[data-act="accents"][data-arg="0"]');
    assert.equal(await textOf(page, ".headword"), w.acc);
    await settings(page, null, '[data-act="accents"][data-arg="1"]');
    const one = await textOf(page, ".headword");
    assert.equal(one.match(marks)?.length, 1);
    assert.equal(one.replace(marks, ""), w.cyr);
    await settings(page, null, '[data-act="accents"][data-arg="2"]');
    assert.equal(await textOf(page, ".headword"), w.cyr);
});

test("Examples follow the stress setting", async t => {
    const page = await app(t);
    const marked = "import('./v225/repo.js').then(R => R.current().examples.map(e => e.text).find(s => /[̀-ͯ]/.test(s)) ?? null)";
    for (let i = 0; i < 20 && !(await page.eval(marked)); i++) await page.tap('[data-act="next"]');
    const sr = await page.eval(marked);
    assert.ok(sr, "no example with stress marks in the first cards");
    const shown = () => page.eval(`[...document.querySelectorAll(".example .sr-text")].map(e => e.textContent.trim())`);
    const marks = /[̀-ͯ]/g;

    await settings(page, null, '[data-act="accents"][data-arg="0"]');
    assert.ok((await shown()).includes(sr.replace(/[[\]]/g, "")));
    await settings(page, null, '[data-act="accents"][data-arg="2"]');
    const none = sr.normalize("NFD").replace(/[[\]̀-ͯ]/g, "").normalize("NFC");
    assert.ok((await shown()).includes(none));
    await settings(page, null, '[data-act="accents"][data-arg="1"]');
    const one = (await shown()).find(s => s.normalize("NFD").replace(marks, "").normalize("NFC") === none);
    assert.ok(one && [...one.normalize("NFD").matchAll(marks)].every(m => m[0] === "\u0301"), one);
});

test("Schools open from the card and from the settings", async t => {
    const page = await app(t);
    const ad = "Здесь могла быть реклама вашей школы сербского языка";
    await page.tap('.flag.schools');
    assert.equal(await textOf(page, ".schools-empty"), ad);
    await page.tap('[data-act="back"]');
    assert.equal(await has(page, ".schools-empty"), false);
    await openSettings(page, "about");
    await page.tap('.setting[data-act="schools"]');
    assert.equal(await textOf(page, ".schools-empty"), ad);
});

test("Font size changes the headword", async t => {
    const page = await app(t);
    await openSettings(page, "learning");
    await page.eval(`(() => {
        const s = document.querySelector('[data-input="wordsize"]');
        s.value = 60;
        s.dispatchEvent(new Event("input", { bubbles: true }));
        s.dispatchEvent(new Event("change", { bubbles: true }));
    })()`);
    assert.match(await page.text(), /Размер шрифта: 60/);
    await settingsBack(page);
    await page.tap('[data-act="back"]');
    assert.equal(await page.eval("getComputedStyle(document.querySelector('.headword')).fontSize"), "60px");
    assert.equal((await prefs(page)).wordSize, 60);
});

test("Say the word at once speaks a new word but not a word to recall", async t => {
    const page = await app(t);
    await page.eval("window.spoken = []; speechSynthesis.speak = u => window.spoken.push(u.text)");
    const spoken = () => page.eval("window.spoken");

    await page.tap('[data-act="next"]');
    assert.deepEqual(await spoken(), []);

    await settings(page, null, '[data-act="autospeak"]');
    await page.tap('[data-act="next"]');
    const w = await current(page);
    assert.ok(w.pos !== "compare" && w.pos !== "note");
    assert.deepEqual(await spoken(), [w.cyr]);

    await settings(page, "learning", '[data-act="cardmode"][data-arg="1"]');
    await page.tap('[data-act="next"]');
    assert.equal((await spoken()).length, 1);

    await openSettings(page);
    await page.tap('[data-act="testvoice"]');
    assert.equal((await spoken()).at(-1), "Добар дан");
});

test("Hidden articles are counted and shown again", async t => {
    const page = await app(t);
    for (let i = 0; i < 6 && !(await has(page, ".article-title")); i++) await page.tap('[data-act="next"]');
    const pos = (await current(page)).pos;
    await page.tap(".mark", "Не показывать");
    const row = pos === "compare" ? "Снова показывать разборы" : "Снова показывать заметки";

    await openSettings(page, "data");
    await page.tap(".setting", row);
    await page.waitFor("document.querySelector('.modal')");
    await page.tap(".dialog-buttons button", "Отмена");
    assert.match(await page.text(), new RegExp(`${row}\\s*Скрыто: 1`));

    await page.tap(".setting", row);
    await page.tap(".dialog-buttons button", "Показывать");
    assert.match(await page.text(), new RegExp(`${row}\\s*Скрытых нет`));
});

test("Back closes the dialog over a page of the settings, and then goes one page up", async t => {
    const page = await app(t);
    const dialogs = () => page.eval("document.querySelectorAll('.modal').length");
    const back = async (open, title, depth) => {
        await page.eval("history.back()");
        await page.waitFor(`document.querySelectorAll('.modal').length === ${open} && document.querySelector('h1').textContent === ${JSON.stringify(title)} && history.state.depth === ${depth}`);
    };
    await openSettings(page);
    await page.tap('[data-act="write"]');
    assert.equal(await dialogs(), 1);
    await back(0, "Настройки", 2);
    await enterSection(page, "feedback");
    await page.tap('[data-act="whatsent"]');
    await page.tap('[data-act="forgetask"]');
    assert.equal(await dialogs(), 2);
    await back(1, "Обратная связь", 3);
    await back(0, "Обратная связь", 3);
    await back(0, "Настройки", 2);
    await enterSection(page, "data");
    await page.tap('[data-act="reset"]');
    assert.equal(await dialogs(), 1);
    await back(0, "Данные и прогресс", 3);
    await page.eval("history.back()");
    await page.waitFor("history.state.depth === 2");
    await page.eval("history.back()");
    await page.waitFor("document.querySelector('.screen.card')");
    assert.deepEqual(page.errors, []);
});

test("a reload deep in the settings leaves no step of Back without an effect", async t => {
    const page = await app(t);
    await openSettings(page, "learning");
    assert.equal(await page.eval("history.state.depth"), 3);
    await page.reload();
    await page.waitFor("document.querySelector('.screen.card') && history.state.depth === 1");
    await openSettings(page);
    await page.eval("history.back()");
    await page.waitFor("document.querySelector('.screen.card') && history.state.depth === 1");
    assert.deepEqual(page.errors, []);
});

for (const deck of ["sr-ru", "ru-sr", "ru-en"]) {
test("ordered settings rows: " + deck, async t => {
    const serbian = deck === "sr-ru";
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({
        uiLang: "ru", deck, themeMode: serbian ? "winter-fir" : "auto", theme: 6, accentMode: deck === "ru-en" ? 1 : 0, glassBlur: 32, glassDim: 70,
    }) } });
    if (!serbian) {
        await page.send("Page.addScriptToEvaluateOnNewDocument", { source: "Object.defineProperty(navigator, 'standalone', {value:true})" });
        await page.reload();
    }
    const before = await prefs(page);
    const fixture = JSON.parse(readFileSync(new URL("../../../tests/settings-layout.json", import.meta.url)));
    await openSettings(page);
    for (const action of ["activesize", "reset", "stats"]) {
        assert.equal(await has(page, `[data-act="${action}"]`), false, action);
    }
    const links = await page.eval(`Object.fromEntries([...document.querySelectorAll('[data-act=settingspage]')]
        .map(row => [row.querySelector('.setting-title').textContent, row.dataset.arg]))`);
    for (const [screen, entries] of Object.entries(fixture)) {
        if (screen === "Помочь автору") continue;
        const context = new Set(serbian ? ["browser", "hasSerbian", "learningSerbian", "fullSerbianAccents", "selectedWinterPage"] : deck === "ru-sr" ? ["hasSerbian"] : []);
        const expected = state => entries.flatMap(row => typeof row === "string" ? [row] :
            (!row.platforms || row.platforms.includes("web")) && (!row.when || state.has(row.when)) ? [row.title] : []);
        if (!expected(context).length) {
            assert.ok(!links[screen], screen);
            continue;
        }
        if (screen !== "Настройки") await enterSection(page, links[screen]);
        assert.equal(await textOf(page, "h1"), screen);
        async function assertRows(state) {
            const shown = await page.eval(`(() => {
                const scroll = document.querySelector(".screen.settings .scroll");
                const pager = scroll.querySelector(".theme-pager");
                const visible = pager?.children[Math.round(pager.scrollLeft / pager.clientWidth)];
                return [...scroll.querySelectorAll("[data-row]")].filter(row => {
                    const slide = row.closest(".theme-page");
                    return row.getClientRects().length && (!slide || slide === visible);
                }).map(row => row.dataset.row);
            })()`);
            assert.deepEqual(shown, expected(state), screen);
        }
        await assertRows(context);
        if (screen === "Тема" && serbian) {
            await page.tap('[data-act="edittheme"]');
            await assertRows(new Set([...context, "editorOpen"]));
            const tile = '[data-act="theme"][data-arg="0"]';
            await page.tap(tile);
            await page.waitFor("((p) => Math.abs(p.scrollLeft - p.clientWidth) < 2)(document.querySelector('.theme-pager'))");
            assert.equal(await page.eval("document.querySelector('[data-act=theme][data-arg=\"0\"]').getAttribute('aria-pressed')"), "false");
            assert.equal(await page.eval("document.querySelector('[data-act=wintertheme][aria-pressed=true]').dataset.arg"), "winter-fir");
            await page.waitFor("document.querySelector('[data-announcer]').textContent === 'Кајмак, 2 / 15'");
            await assertRows(new Set([...context].filter(key => key !== "selectedWinterPage")));
        }
        if (screen === "Обратная связь") {
            await page.tap('[data-act="help"]');
            const actions = await page.eval("Array.from(document.querySelectorAll('.modal .setting-title'), row => row.textContent)");
            assert.deepEqual(actions, fixture["Помочь автору"].map(row => row.title ?? row));
            await page.tap('[data-act="closeform"]');
        }
        if (screen !== "Настройки") {
            await settingsBack(page);
            assert.equal(await textOf(page, "h1"), "Настройки");
        }
    }
    assert.deepEqual(await prefs(page), before);
    await page.tap('[data-act="shareapp"]');
    await page.waitFor("document.querySelector('.share-grid')");
    await settingsBack(page);
});
}

test("My progress tells the numbers in words and opens a hard word", async t => {
    const DAY = 86400000, now = Date.now();
    const word = { state: 3, seen: 5, phase: 3 };
    // Progress without a version seen brings up the news, which would cover the card.
    const page = await app(t, { storage: { "reci.whatsNewSeen": "99", "reci.progress": JSON.stringify({
        "вода": { ...word, ivl: 7, due: now + 7 * DAY },
        "кућа": { ...word, ivl: 65, step: 2, due: now - DAY },
        "да": { state: 1, phase: 2, ivl: 7, lapses: 4 },
    }) } });
    await openSettings(page, "progress");
    const rows = await page.eval(`Object.fromEntries([...document.querySelectorAll(".setting[data-row]")]
        .map(row => [row.dataset.row, row.querySelector(".setting-value")?.textContent ?? row.innerText]))`);
    assert.equal(rows["Выучено"], "2");
    assert.equal(rows["Из них знаю прочно"], "1");
    assert.equal(rows["Раньше"], "0");
    assert.equal(rows["Дата неизвестна"], "1");
    assert.match(rows["Всего за 30 дней"], /^не меньше \d+$/);
    assert.match(rows.hard, /да[\s\S]*не вспомнили: 4/);
    const total = "document.querySelector('.day-total .pc-known').textContent", bars = "document.querySelectorAll('.day-bar').length";
    assert.deepEqual(await page.eval(`[${total}, ${bars}]`), ["1", 30]);
    await page.tap('[data-act="period"][data-arg="0"]');
    await page.waitFor(`${bars} === 7`);
    assert.equal(await page.eval(total), "1");
    assert.equal(rows["Дней подряд"], "не меньше 1");
    assert.equal(await page.eval("document.querySelectorAll('.day-cell.on.today').length"), 1);
    await page.tap('[data-row="hard"]');
    await page.waitFor("document.querySelector('.headword')");
    assert.match(await textOf(page, ".headword"), /да/);
    assert.deepEqual(page.errors, []);
});
