// The search screen on the deck learned; node --test web/tests/ui/search.test.mjs

import { openSettings } from "./settings-navigation.mjs";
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

async function openSearch(page) {
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
}

// What the screen shows: the headings of the sections, the chips and the live region.
const screen = page => page.eval(`(() => ({
    sections: [...document.querySelectorAll('.hits h2')].map(h => h.textContent.trim()),
    dir: [...document.querySelectorAll('[role=radio]')].map(b => [b.textContent.trim(), b.getAttribute('aria-checked'), b.getAttribute('aria-label')]),
    kinds: [...document.querySelectorAll('.search-kinds [aria-pressed]')].map(b => [b.textContent.trim(), b.getAttribute('aria-pressed')]),
    live: document.querySelector('[data-live]').textContent,
    hint: document.querySelector('[data-input=search]').placeholder,
    letters: !!document.querySelector('[data-act="keys"]'),
    rows: document.querySelectorAll('.hits .row').length,
}))()`);

const saved = page => page.eval("JSON.parse(localStorage.getItem('reci.study.prefs'))");
const titles = page => page.eval("[...document.querySelectorAll('.hits .row-word')].map(e => e.textContent)");

async function type(page, text) {
    await page.type(text);
    await page.waitFor("document.querySelector('[data-live]').textContent !== ''");
}

test("a fresh install looks both ways, in every type, in the headwords", async t => {
    const page = await app(t);
    await openSearch(page);
    const s0 = await screen(page);
    assert.deepEqual(s0.dir, [["sr ⇄ ru", "true", "sr ⇄ ru, Оба направления"], ["sr → ru", "false", "sr → ru, Сербский → Русский"],
        ["ru → sr", "false", "ru → sr, Русский → Сербский"]]);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('[role=radio]')].map(b => b.tabIndex)"), [0, -1, -1], "one Tab stop");
    assert.deepEqual(s0.kinds, [["Слова и выражения", "true"], ["Похожие слова", "true"], ["Статьи", "true"], ["Перевод", "false"]]);
    assert.equal(await page.eval("document.querySelector('[role=radiogroup]').getAttribute('aria-label')"), "Направление поиска");
    assert.equal(s0.live, "", "nothing to tell before a query");
    assert.equal(s0.letters, true);
    await type(page, "дом");
    // The Russian deck is searched along, once its cards are in.
    await page.waitFor("document.querySelector('.row-deck')");
    const s = await screen(page);
    assert.deepEqual(s.sections.map(x => x.replace(/ · \d+$/, "")), ["Сербский · Слова и выражения", "Сербский · Похожие слова",
        "Русский · Слова и выражения", "Русский · Похожие слова", "Русский · Статьи"]);
    assert.match(s.live, /^Найдено: \d+$/);
    let words = await titles(page);
    assert.equal(words[0], "дом", "the Serbian word first");
    assert.ok(!words.includes("кућа"), "a card is found by its own headword, not by its translation");
    // «Перевод» adds the cards translated so, at once, before the text.
    await page.tap('[data-act="intext"]');
    words = await titles(page);
    assert.ok(words.includes("кућа"), "and the cards translated as дом");
    // What is typed is marked in the rows as on the cards: in a headword by its start, and кућа,
    // found by its translation, there and not in its headword.
    const marks = await page.eval(`[...document.querySelectorAll('.hits .row')].map(r => [r.querySelector('.row-word').textContent,
        r.querySelectorAll('.row-word mark.found').length, r.querySelectorAll('.row-sub mark.found').length])`);
    assert.deepEqual(marks.find(([w]) => w === "дом")?.[1], 1, "the start of дом marked");
    assert.deepEqual(marks.find(([w]) => w === "кућа")?.slice(1, 2), [0], "nothing marked in the headword кућа");
    assert.ok(marks.find(([w]) => w === "кућа")[2] > 0, "its translation marked");
    assert.deepEqual(page.errors, []);
});

test("one direction: the sections of its language only, its hint, no letters for Russian", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.tap('[data-act="dir"][data-arg="ru"]');
    let s = await screen(page);
    assert.deepEqual(s.dir.map(d => d[1]), ["false", "false", "true"]);
    assert.equal(s.letters, false, "no Serbian letters for a Russian query");
    assert.equal(s.hint, "слово по-русски");
    assert.equal(await page.eval("document.activeElement?.getAttribute('data-arg')"), "ru", "the focus stays on the chip");
    await page.eval("document.querySelector('[data-input=search]').focus()");
    await type(page, "дом");
    s = await screen(page);
    assert.ok(s.sections.length > 0);
    assert.ok(s.sections.every(x => !x.includes("Сербский") && !x.includes("Русский")), "one language: no language in the headings");
    assert.equal((await saved(page)).searchDir, "ru");
    await page.reload();
    await openSearch(page);
    assert.deepEqual((await screen(page)).dir.map(d => d[1]), ["false", "false", "true"], "kept after a reload");
    await page.tap('[data-act="dir"][data-arg="sr"]');
    s = await screen(page);
    assert.equal(s.letters, true);
    assert.equal(s.hint, "реч, reč");
});

test("the types can be left out, and with all of them out every one is in", async t => {
    const page = await app(t);
    await openSearch(page);
    await type(page, "дом");
    await page.tap('[data-act="kind"][data-arg="words"]');
    let s = await screen(page);
    assert.deepEqual(s.kinds.map(k => k[1]), ["false", "true", "true", "false"]);
    assert.ok(s.sections.every(x => !x.includes("Слова и выражения")), s.sections.join("; "));
    assert.equal((await saved(page)).searchOff, "words");
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "дом", "the query stays");
    await page.tap('[data-act="kind"][data-arg="compare"]');
    await page.tap('[data-act="kind"][data-arg="articles"]');
    s = await screen(page);
    assert.deepEqual(s.kinds.map(k => k[1]), ["true", "true", "true", "false"], "nothing to look in is no search");
    assert.ok(s.sections.some(x => x.includes("Слова и выражения")));
    await page.reload();
    await openSearch(page);
    assert.deepEqual((await screen(page)).kinds.map(k => k[1]), ["true", "true", "true", "false"]);
});

test("the switch of the text finds a word in examples and notes too, without holding up the typing", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.tap('[data-act="intext"]');
    assert.equal((await screen(page)).kinds[3][1], "true");
    assert.equal((await saved(page)).searchInText, true);
    // The cards of the deck searched along are in, and the words of the cards looked up, before
    // the letter: those come once after the start, in slices of their own, and are not the
    // search measured here.
    await page.waitFor("import('./v216/repo.js').then(R => !!R.heldDeck('ru-sr') && !!R.lemmaLookup())", 60000);
    // A slow phone: the text takes longer than a pause in typing. What the screen tells and the
    // tasks longer than 50 ms are noted from here on.
    await page.send("Emulation.setCPUThrottlingRate", { rate: 4 });
    await page.eval(`window.told = []; window.long = [];
        new MutationObserver(() => told.push(document.querySelector('[data-live]').textContent))
            .observe(document.querySelector('[data-live]'), { childList: true, characterData: true, subtree: true });
        new PerformanceObserver(l => long.push(...l.getEntries().map(e => [e.startTime, e.duration]))).observe({ type: "longtask" }); true`);
    // The headwords come with the letter typed, before the text.
    const [heads, since] = await page.eval(`(() => { const input = document.querySelector('[data-input=search]');
        input.value = "подоконник"; input.dispatchEvent(new Event("input", { bubbles: true }));
        return [[...document.querySelectorAll('.hits h2')].map(h => h.textContent.replace(/ · \\d+$/, "")), performance.now()]; })()`);
    assert.deepEqual(heads, ["Слова и выражения"]);
    await page.waitFor("[...document.querySelectorAll('.hits h2')].some(h => h.textContent.startsWith('Статьи'))", 60000);
    const s = await screen(page);
    assert.deepEqual(s.sections.map(x => x.replace(/ · \d+$/, "")), ["Слова и выражения", "Статьи"]);
    const total = s.sections.reduce((n, x) => n + Number(x.match(/(\d+)$/)[1]), 0);
    await page.waitFor("document.querySelector('[data-live]').textContent !== ''");
    // The text is folded and searched in slices: no task after the letter takes as long as the
    // first search with the text would at once: the folding of the text and the search in both
    // decks, the best of three on the same slowed CPU. A loaded machine stretches both.
    const tasks = (await page.eval("long")).filter(([start]) => start > since).map(([, ms]) => Math.round(ms));
    const whole = await page.eval(`(async () => {
        const [SC, R, Decks] = await Promise.all(["search", "repo", "decks"].map(m => import(\`./v216/\${m}.js\`)));
        const paired = R.heldDeck("ru-sr");
        const settings = { learn: Decks.current().target, inText: true };
        let best = Infinity;
        for (let i = 0; i < 3; i++) {
            const all = [SC.index(Decks.current(), R.words, R.topics), SC.index(paired.deck, paired.words)];
            const t = performance.now();
            all.forEach(ix => SC.prepareText(ix, Infinity));
            SC.run(all, settings, "подоконник");
            best = Math.min(best, performance.now() - t);
        }
        return Math.round(best);
    })()`);
    assert.ok(tasks.every(ms => ms < whole), `tasks of ${tasks.join(", ")} ms after the letter, the whole search ${whole} ms`);
    // The count of the headwords alone is never told: only the one with the text.
    assert.deepEqual((await page.eval("told")).filter(Boolean), [`Найдено: ${total}`]);
});

test("a section shows fifty rows, and More shows a hundred more", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.tap('[data-act="dir"][data-arg="sr"]');
    await page.eval("document.querySelector('[data-input=search]').focus()");
    await type(page, "к");
    const first = await page.eval("document.querySelectorAll('.hits')[0].querySelectorAll('.row').length");
    assert.equal(first, 50);
    const total = await page.eval("Number(document.querySelector('.hits h2').textContent.match(/(\\d+)$/)[1])");
    assert.ok(total > 150, `${total} words`);
    assert.equal(await page.eval("document.querySelector('.hits .more').textContent.trim()"), `Ещё ${total - 50}`);
    await page.tap(".hits .more");
    assert.equal(await page.eval("document.querySelectorAll('.hits')[0].querySelectorAll('.row').length"), 150);
    // Another type and back: the sections start again from their first rows.
    await page.tap('[data-act="kind"][data-arg="compare"]');
    await page.tap('[data-act="kind"][data-arg="compare"]');
    assert.equal(await page.eval("document.querySelectorAll('.hits')[0].querySelectorAll('.row').length"), 50);
});

test("a screen reader hears when nothing is found", async t => {
    const page = await app(t);
    await openSearch(page);
    await type(page, "qqqq");
    const s = await screen(page);
    assert.equal(s.live, "Ничего не найдено");
    assert.deepEqual(s.sections, []);
    assert.equal(await page.eval("document.querySelector('[data-live]').getAttribute('aria-live')"), "polite");
});

test("a section of the reference opens from the search", async t => {
    const page = await app(t);
    await openSearch(page);
    await type(page, "падеж");
    await page.tap(".hits .row", "Падеж");
    await page.waitFor("document.querySelector('.topic')");
});

test("a choice of translations by an older version reads as the Russian direction", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ searchByMeaning: true, uiLang: "ru" }) } });
    await openSearch(page);
    assert.deepEqual((await screen(page)).dir.map(d => d[1]), ["false", "false", "true"]);
    await page.tap('[data-act="dir"][data-arg=""]');
    assert.deepEqual((await screen(page)).dir.map(d => d[1]), ["true", "false", "false"], "a choice made now wins");
    assert.equal((await saved(page)).searchDir, "");
});

test("typing stays silent: the count is told once it pauses", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.eval(`window.told = [];
        new MutationObserver(() => told.push(document.querySelector('[data-live]').textContent))
            .observe(document.querySelector('[data-live]'), { childList: true, characterData: true, subtree: true }); true`);
    for (const letter of ["д", "о", "м"]) {
        await page.type(letter);
        assert.equal(await page.eval("document.querySelector('[data-live]').textContent"), "", `silent after ${letter}`);
    }
    await page.eval("window.typed = performance.now()");
    await page.waitFor("document.querySelector('[data-live]').textContent.startsWith('Найдено: ')");
    // Each letter puts the count off: it is told once, a pause after the last one.
    await page.waitFor("performance.now() - typed > 1500");
    assert.equal((await page.eval("told")).filter(Boolean).length, 1, "told once");
});

test("arrows move the choice of direction, as in a radio group", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.eval("document.querySelector('[role=radio][aria-checked=true]').focus()");
    for (const type of ["keyDown", "keyUp"]) await page.send("Input.dispatchKeyEvent", { type, key: "ArrowRight", code: "ArrowRight", windowsVirtualKeyCode: 39 });
    await page.waitFor("document.activeElement?.getAttribute('aria-checked') === 'true' && document.activeElement.dataset.arg === 'sr' && JSON.parse(localStorage.getItem('reci.study.prefs')).searchDir === 'sr'");
    assert.equal((await saved(page)).searchDir, "sr");
    for (const type of ["keyDown", "keyUp"]) await page.send("Input.dispatchKeyEvent", { type, key: "ArrowLeft", code: "ArrowLeft", windowsVirtualKeyCode: 37 });
    await page.waitFor("document.activeElement?.getAttribute('aria-checked') === 'true' && document.activeElement.dataset.arg === '' && JSON.parse(localStorage.getItem('reci.study.prefs')).searchDir === ''");
    assert.equal((await saved(page)).searchDir, "");
    // Round from the first chip to the last one and back.
    for (const type of ["keyDown", "keyUp"]) await page.send("Input.dispatchKeyEvent", { type, key: "ArrowLeft", code: "ArrowLeft", windowsVirtualKeyCode: 37 });
    await page.waitFor("document.activeElement?.getAttribute('aria-checked') === 'true' && document.activeElement.dataset.arg === 'ru'");
    for (const type of ["keyDown", "keyUp"]) await page.send("Input.dispatchKeyEvent", { type, key: "ArrowRight", code: "ArrowRight", windowsVirtualKeyCode: 39 });
    await page.waitFor("document.activeElement?.getAttribute('aria-checked') === 'true' && document.activeElement.dataset.arg === '' && JSON.parse(localStorage.getItem('reci.study.prefs')).searchDir === ''");
    assert.equal((await saved(page)).searchDir, "");
});

test("a search in the text started for an older query never shows over a newer one", async t => {
    const page = await app(t);
    const keys = () => page.eval("[...document.querySelectorAll('[data-results] [data-act=detail]')].map(e => e.dataset.arg)");
    await openSearch(page);
    await page.tap('[data-act="intext"]');
    await page.eval("document.querySelector('[data-input=search]').focus()");
    // A slow phone, so that the text of the deck is folded in slices for a while.
    await page.send("Emulation.setCPUThrottlingRate", { rate: 4 });
    await page.type("подоконник");
    // The headwords are found at once, and the query goes before the text is through. Every card
    // shown from here on is noted.
    const older = await keys();
    assert.ok(older.length > 0);
    await page.eval(`window.shown = new Set(); new MutationObserver(() => {
        for (const e of document.querySelectorAll('[data-results] [data-act=detail]')) shown.add(e.dataset.arg);
    }).observe(document.getElementById("app"), { childList: true, subtree: true }); true`);
    await page.tap(".field-clear");
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "");
    assert.deepEqual((await screen(page)).sections, [], "no sections of the older query");
    // A newer query, through once the count with its text is told. An older search left going
    // takes its slices in turn with it, and would have shown by then.
    await page.type("кућа");
    await page.waitFor("document.querySelector('[data-live]').textContent !== ''", 60000);
    const newer = await keys();
    assert.ok(newer.includes("кућа"), "the cards of the newer query on the screen");
    const stale = older.filter(k => !newer.includes(k));
    assert.ok(stale.length > 0, "the older query found cards the newer one does not");
    assert.deepEqual(await page.eval(`${JSON.stringify(stale)}.filter(k => shown.has(k))`), [], "no cards of the older query");
});

// The index is made once the screen is up: a query typed before it is ready is searched then.
test("the search screen comes up before its index, and what is typed meanwhile is searched once it is made", async t => {
    const page = await app(t);
    const before = await page.eval(`new Promise(ok => {
        new MutationObserver((_, o) => {
            const input = document.querySelector('[data-input=search]');
            if (!input) return;
            o.disconnect();
            input.value = "дом";
            input.dispatchEvent(new Event("input", { bubbles: true }));
            ok(document.querySelectorAll('.hits').length);
        }).observe(document.getElementById("app"), { childList: true, subtree: true });
        document.querySelector('[data-act="search"]').click();
    })`);
    assert.equal(before, 0, "no hits on the screen as it comes up");
    await page.waitFor("document.querySelector('[data-live]').textContent.startsWith('Найдено: ')");
    assert.equal((await titles(page))[0], "дом");
});

test("after a change of the deck the search looks in the cards of the new one", async t => {
    const page = await app(t);
    const keys = () => page.eval("[...document.querySelectorAll('[data-results] [data-act=detail]')].map(e => e.dataset.arg)");
    await openSearch(page);
    // «Перевод»: a Russian query finds the Serbian card by its translation.
    await page.tap('[data-act="intext"]');
    await page.eval("document.querySelector('[data-input=search]').focus()");
    await type(page, "хотеть");
    assert.ok((await keys()).includes("хтети"));
    await page.tap('[data-act="back"]');
    await openSettings(page);
    await page.eval(`(() => { const s = document.querySelector('[data-menu="target"]'); s.value = "ru";
        s.dispatchEvent(new Event("change", { bubbles: true })) })()`);
    await page.waitFor(`import('./v216/decks.js').then(D => D.current().id === "ru-sr")`);
    await page.tap('[data-act="back"]');
    await openSearch(page);
    await type(page, "хотеть");
    const now = await keys();
    assert.ok(now.includes("хотеть"), "the Russian card of the new deck");
    assert.ok(!now.includes("хтети"), "none of the deck before");
    assert.deepEqual(page.errors, []);
});

// The web brings no patch of the dictionary yet: here the cards come in again with one more,
// the reference staying the very same, as after a patch on the phones.
test("a patch of the dictionary while the search is open: the search looks in the new cards", async t => {
    const page = await app(t);
    await openSearch(page);
    await type(page, "закрпа");
    assert.equal((await screen(page)).live, "Ничего не найдено");
    const sameReference = await page.eval(`(async () => {
        const R = await import('./v216/repo.js');
        const topics = R.topics;
        const json = Response.prototype.json;
        Response.prototype.json = async function () {
            const v = await json.call(this);
            if (this.url.endsWith("/grammar.json")) return topics;
            if (this.url.endsWith("/words.json")) v.push({ key: "закрпа", cyr: "закрпа", pos: "noun", level: 1, rank: 99999, meanings: ["заплатка"] });
            return v;
        };
        try {
            await R.load();
        } finally {
            Response.prototype.json = json;
        }
        return R.topics === topics && R.word("закрпа") !== undefined;
    })()`);
    assert.ok(sameReference, "new cards, the same reference");
    // A choice of direction draws the screen again, and it searches once more.
    await page.tap('[data-act="dir"][data-arg="sr"]');
    await page.waitFor("document.querySelector('[data-live]').textContent !== ''");
    assert.equal((await screen(page)).live, "Найдено: 1");
    assert.deepEqual(await titles(page), ["закрпа"]);
    assert.deepEqual(page.errors, []);
});

// The middle of the ink of a direction chip, in CSS pixels from its top: of the letters before
// its arrow and of the arrow, from a picture of the screen. A pixel is ink where it differs from
// the background of the chip beside the text.
async function arrowInk(page, i) {
    const box = await page.eval(`(() => { const c = document.querySelectorAll('[role=radio]')[${i}], r = c.getBoundingClientRect(),
        a = c.querySelector('.arrow').getBoundingClientRect(), pad = parseFloat(getComputedStyle(c).paddingLeft);
        return { x: r.x, y: r.y, w: r.width, h: r.height, pad, a0: a.x - r.x, a1: a.right - r.x }; })()`);
    const { data } = await page.send("Page.captureScreenshot", { format: "png", clip: { x: box.x, y: box.y, width: box.w, height: box.h, scale: 1 } });
    return page.eval(`(async () => {
        const img = new Image();
        img.src = "data:image/png;base64,${data}";
        await img.decode();
        const c = document.createElement("canvas");
        c.width = img.width;
        c.height = img.height;
        const g = c.getContext("2d");
        g.drawImage(img, 0, 0);
        const k = img.width / ${box.w}, px = g.getImageData(0, 0, img.width, img.height).data;
        const at = (x, y) => px.slice((y * img.width + x) * 4, (y * img.width + x) * 4 + 3);
        const bg = at(Math.round(${box.pad / 2} * k), Math.round(img.height / 2));
        const middle = (x0, x1) => {
            let top = Infinity, bottom = -1;
            for (let x = Math.round(x0 * k); x < Math.round(x1 * k); x++) {
                for (let y = 0; y < img.height; y++) {
                    const p = at(x, y);
                    if (Math.abs(p[0] - bg[0]) + Math.abs(p[1] - bg[1]) + Math.abs(p[2] - bg[2]) > 120) {
                        top = Math.min(top, y);
                        bottom = Math.max(bottom, y);
                    }
                }
            }
            return (top + bottom) / 2 / k;
        };
        return { letters: middle(${box.pad}, ${box.a0}), arrow: middle(${box.a0}, ${box.a1}) };
    })()`);
}

test("the arrow of each direction stands at the middle of the letters around it", async t => {
    const page = await app(t);
    await openSearch(page);
    for (const i of [0, 1, 2]) {
        const ink = await arrowInk(page, i);
        assert.ok(Math.abs(ink.arrow - ink.letters) <= 0.75, `chip ${i}: the arrow at ${ink.arrow}, the letters at ${ink.letters}`);
    }
    assert.deepEqual(page.errors, []);
});
