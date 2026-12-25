// The stars of the list of starred cards in a phone-sized headless Chrome.
// Usage: node --test web/tests/ui/favourites.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

// Three starred words with a translation line, from the end of the dictionary so that none of
// them is the card on screen; the list is opened by a hold on the card's star.
async function favourites(t) {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    const keys = await page.eval(`import('./v225/repo.js').then(R => {
        const ws = R.words.filter(w => w.pos !== "note" && w.pos !== "compare" && w.meanings.length).slice(-3);
        ws.forEach(R.toggleFav);
        return ws.map(w => w.key);
    })`);
    await page.longPress(".star");
    await page.waitFor("/Избранное · 3/.test(document.body.innerText)");
    return { page, a: keys[0], b: keys[1], c: keys[2] };
}

const q = (sel, key) => JSON.stringify(`${sel}[data-arg="${key}"]`);
const title = page => page.eval("document.querySelector('.screen .head h1').textContent");
const pressed = (page, key) => page.eval(`document.querySelector(${q(".row-star", key)})?.getAttribute("aria-pressed") ?? null`);
const hasRow = (page, key) => page.eval(`!!document.querySelector(${q(".row", key)})`);
const fav = (page, key) => page.eval(`import('./v225/repo.js').then(R => R.starred(R.word(${JSON.stringify(key)})))`);
const icon = (page, key) => page.eval(`document.querySelector(${q(".row-star", key)}).innerHTML`);
const has = (page, sel) => page.eval(`!!document.querySelector(${JSON.stringify(sel)})`);
const star = (page, key) => page.tap(`.row-star[data-arg="${key}"]`);
const back = page => page.tap('[data-act="back"]');

async function countIs(page, n) {
    await page.waitFor(`/Избранное · ${n}(?!\\d)/.test(document.body.innerText)`);
    assert.match(await title(page), new RegExp(`Избранное · ${n}(?!\\d)`));
}

test("every row of the starred cards has a lit star of its own, big enough for a finger", async t => {
    const { page, a, b, c } = await favourites(t);
    for (const key of [a, b, c]) {
        assert.equal(await pressed(page, key), "true");
        const s = await page.eval(`(() => { const el = document.querySelector(${q(".row-star", key)}); const r = el.getBoundingClientRect();
            return { w: r.width, h: r.height, label: el.getAttribute("aria-label"), on: el.classList.contains("on"),
                word: el.closest(".fav-row").querySelector(".row-word").textContent,
                inRow: !!el.closest(".row") }; })()`);
        assert.ok(s.w >= 48 && s.h >= 48, `star of ${key} is ${s.w}x${s.h}`);
        assert.equal(s.label, `Избранное: ${s.word}`, "a screen reader hears which word the star is of");
        assert.ok(s.word.length > 0);
        assert.ok(s.on);
        assert.ok(!s.inRow, "the star is no part of the button that opens the word");
    }
    assert.ok(await has(page, ".learn-fav"));
    assert.deepEqual(page.errors, []);
});

test("an unstarred row stays with a hollow star and stars again", async t => {
    const { page, a, b, c } = await favourites(t);
    await star(page, b);
    assert.equal(await fav(page, b), false);
    assert.ok(await hasRow(page, b));
    assert.equal(await pressed(page, b), "false");
    assert.notEqual(await icon(page, b), await icon(page, a), "a hollow star, not the filled one");
    assert.ok(!(await page.eval(`document.querySelector(${q(".row-star", b)}).classList.contains("on")`)));
    assert.equal(await pressed(page, a), "true");
    assert.equal(await pressed(page, c), "true");
    await countIs(page, 2);

    await star(page, b);
    assert.equal(await fav(page, b), true);
    assert.equal(await pressed(page, b), "true");
    assert.equal(await icon(page, b), await icon(page, a));
    await countIs(page, 3);
});

test("the unstarred rows leave when the list is opened again", async t => {
    const { page, a, b, c } = await favourites(t);
    await star(page, b);
    await star(page, c);
    await star(page, c);
    await back(page);
    await page.longPress(".star");
    await countIs(page, 2);
    assert.ok(!(await hasRow(page, b)));
    assert.equal(await pressed(page, b), null);
    assert.equal(await pressed(page, a), "true");
    assert.equal(await pressed(page, c), "true");
});

test("a row tap still opens the word, and the way back keeps the hollow star", async t => {
    const { page, a, b } = await favourites(t);
    await star(page, b);
    await page.tap(`.row[data-arg="${a}"]`);
    await page.waitFor("!!document.querySelector('.screen.detail')");
    assert.equal(await fav(page, a), true, "opening a word does not unstar it");
    await back(page);
    await countIs(page, 2);
    assert.equal(await pressed(page, b), "false");

    await page.tap(`.row[data-arg="${b}"]`);
    await page.waitFor("!!document.querySelector('.screen.detail')");
    assert.equal(await fav(page, b), false);
});

test("with every star off the rows stay and there is nothing to learn", async t => {
    const { page, a, b, c } = await favourites(t);
    for (const key of [a, b, c]) await star(page, key);
    await countIs(page, 0);
    for (const key of [a, b, c]) {
        assert.ok(await hasRow(page, key));
        assert.equal(await pressed(page, key), "false");
    }
    assert.ok(!(await has(page, ".learn-fav")));

    await star(page, c);
    await countIs(page, 1);
    assert.ok(await has(page, ".learn-fav"));
});

test("Learn only these skips the word unstarred in the list", async t => {
    const { page, a, b, c } = await favourites(t);
    await star(page, b);
    await page.tap(".learn-fav");
    await page.waitFor("!!document.querySelector('.screen.card .star')");
    assert.deepEqual(await page.eval("import('./v225/store.js').then(S => S.prefs.categories)"), ["M:fav"]);
    const shown = await page.eval(`import('./v225/repo.js').then(R => {
        const seen = new Set();
        for (let i = 0; i < 6; i++) {
            seen.add(R.current()?.key);
            R.step(1);
        }
        return [...seen].sort();
    })`);
    assert.deepEqual(shown, [a, c].sort());
});

const learnt = page => page.eval("import('./v225/repo.js').then(R => R.categories())");
const learnButton = page => page.eval("document.querySelector('.learn-fav')?.textContent ?? null");
const onCard = page => page.waitFor("!!document.querySelector('.deck') && !document.querySelector('.learn-fav')");

test("Learn only these turns into the way back to the sections learned before, after a reload too", async t => {
    const { page } = await favourites(t);
    const before = await learnt(page);
    assert.equal(await learnButton(page), "Учить только их");
    await page.tap(".learn-fav");
    await onCard(page);
    assert.deepEqual(await learnt(page), ["M:fav"]);
    await page.open(server.url);
    await page.waitFor("!!document.querySelector('.star')");
    await page.longPress(".star");
    await countIs(page, 3);
    assert.equal(await learnButton(page), "Вернуть прежние слова");
    await page.tap(".learn-fav");
    await onCard(page);
    assert.deepEqual(await learnt(page), before);
    assert.deepEqual(page.errors, []);
});

test("the empty card screen offers the way back when no favourite is left", async t => {
    const { page, a, b, c } = await favourites(t);
    const before = await learnt(page);
    await page.tap(".learn-fav");
    await onCard(page);
    await page.eval(`import('./v225/repo.js').then(R => {
        for (const key of ${JSON.stringify([a, b, c])}) R.toggleFav(R.word(key));
        R.step(1);
    })`);
    await page.waitFor("!!document.querySelector('.empty')");
    await page.tap('.empty [data-act="favback"]');
    await page.waitFor("!!document.querySelector('.star')");
    assert.deepEqual(await learnt(page), before);
});

test("favourites chosen as the whole set by hand lead to the choice of sections", async t => {
    const { page } = await favourites(t);
    await page.eval("import('./v225/repo.js').then(R => R.setCategories(['M:fav'], 0))");
    await page.waitFor("document.querySelector('.learn-fav')?.textContent === 'Выбрать слова'");
    await page.tap(".learn-fav");
    await page.waitFor("!!document.querySelector('[data-act=\"learn\"]')");
});

test("the search of the list finds an unstarred row", async t => {
    const { page, a, b, c } = await favourites(t);
    await star(page, b);
    const plain = await page.eval(`import('./v225/repo.js').then(R => R.word(${JSON.stringify(b)}).cyr.replace(/[\\u0300-\\u036f]/g, ""))`);
    await page.tap('[data-input="list"]');
    await page.type(plain);
    assert.ok(await hasRow(page, b));
    assert.equal(await pressed(page, b), "false");
    assert.ok(!(await hasRow(page, a)), "the search leaves out the rows it does not match");
    assert.ok(!(await hasRow(page, c)));
});

test("a word unstarred outside the list keeps its row, one starred there joins it", async t => {
    const { page, b } = await favourites(t);
    const d = await page.eval(`import('./v225/repo.js').then(R => {
        R.toggleFav(R.word(${JSON.stringify(b)}));
        const d = R.words.find(w => w.pos !== "note" && w.pos !== "compare" && w.meanings.length);
        R.toggleFav(d);
        return d.key;
    })`);
    await countIs(page, 3);
    assert.ok(await hasRow(page, b));
    assert.equal(await pressed(page, b), "false");
    assert.equal(await pressed(page, d), "true");

    // Unstarred in the list, the word that joined keeps its row as well.
    await star(page, d);
    await countIs(page, 2);
    assert.ok(await hasRow(page, d));
    assert.equal(await pressed(page, d), "false");
});

test("the keyboard stays on a star it toggles", async t => {
    const { page, b } = await favourites(t);
    const focused = () => page.eval("document.activeElement?.matches('.row-star') ? document.activeElement.dataset.arg : null");
    await page.eval(`document.querySelector(${q(".row-star", b)}).focus()`);
    await page.enter();
    await countIs(page, 2);
    assert.equal(await pressed(page, b), "false");
    assert.equal(await focused(), b);
    await page.enter();
    await countIs(page, 3);
    assert.equal(await pressed(page, b), "true");
    assert.equal(await focused(), b);
});

const cardStar = page => page.eval(`(() => {
    const el = document.querySelector(".screen.detail .star");
    return el && { on: el.classList.contains("on"), label: el.getAttribute("aria-label"), icon: el.innerHTML };
})()`);

test("the page of a word has the star of the learning card, wherever it was opened", async t => {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    const learning = await page.eval("(e => ({ label: e.getAttribute('aria-label'), icon: e.innerHTML }))(document.querySelector('.screen.card .star'))");
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    await page.type("кућа");
    await page.waitFor(`document.querySelector('.row[data-arg="кућа"]')`);
    await page.tap('.row[data-arg="кућа"]');
    await page.waitFor("document.querySelector('.screen.detail')");
    assert.deepEqual(await cardStar(page), { on: false, ...learning });
    await page.tap(".screen.detail .star");
    await page.waitFor("document.querySelector('.screen.detail .star.on')");
    assert.equal(await fav(page, "кућа"), true);
    await back(page);
    await page.waitFor("document.querySelector('.screen.search')");
    await page.tap('.row[data-arg="кућа"]');
    await page.waitFor("document.querySelector('.screen.detail .star.on')");

    // A hold opens the favourites, as on the learning card.
    await page.longPress(".star");
    await countIs(page, 1);
    await page.tap('.row[data-arg="кућа"]');
    await page.waitFor("document.querySelector('.screen.detail .star.on')");
    await page.tap(".star");
    await page.waitFor("!document.querySelector('.screen.detail .star.on')");
    await back(page);
    await countIs(page, 0);
    assert.equal(await pressed(page, "кућа"), "false", "the row stays while the list is open");
    assert.deepEqual(page.errors, []);
});

test("the star leaves room for a long word and for the title of an article on a narrow screen", async t => {
    const { page } = await favourites(t);
    await page.send("Emulation.setDeviceMetricsOverride", { width: 320, height: 568, deviceScaleFactor: 1, mobile: true });
    const keys = await page.eval(`import('./v225/repo.js').then(async R => {
        const longest = ok => R.words.filter(ok).sort((a, b) => b.cyr.length - a.cyr.length)[0];
        const ws = [longest(w => !/\\s/.test(w.cyr) && !R.isArticle(w)), longest(w => w.pos === "phrase"), R.words.find(w => w.pos === "compare"), R.words.find(w => w.pos === "note")].filter(Boolean);
        for (const w of ws) if (!R.starred(w)) R.toggleFav(w);
        return ws.map(w => w.key);
    })`);
    assert.ok(keys.length >= 3);
    for (const key of keys) {
        await page.waitFor(`document.querySelector(${q(".row", key)})`);
        await page.tap(`.row[data-arg="${key}"]`);
        await page.waitFor("document.querySelector('.screen.detail .star.on')");
        const over = await page.eval(`(() => {
            const star = document.querySelector(".star").getBoundingClientRect(), range = document.createRange();
            range.selectNodeContents(document.querySelector("[data-head]"));
            return [...range.getClientRects()].some(r => r.right > star.left && r.left < star.right && r.bottom > star.top && r.top < star.bottom) || star.right > innerWidth;
        })()`);
        assert.equal(over, false, key);
        await back(page);
    }
    assert.deepEqual(page.errors, []);
});

const question = page => page.eval("document.querySelector('.modal .dialog-title')?.textContent ?? null");

test("the favourites are cleared from the end of the list after a question with their number", async t => {
    const { page, a, b, c } = await favourites(t);
    const progress = await page.eval(`Promise.all([import('./v225/repo.js'), import('./v225/store.js')]).then(([R, S]) => {
        R.setLearned(R.word(${JSON.stringify(a)}), true);
        S.putProgress(${JSON.stringify(b)}, { ...S.getProgress(${JSON.stringify(b)}), favs: { ru: true, en: true } });
        return R.progress(R.word(${JSON.stringify(a)})).state;
    })`);
    assert.ok(await page.eval("document.querySelector('[data-results]').lastElementChild.matches('.clear-fav')"));
    for (const close of [() => page.tap(".modal button", "Отмена"), () => page.eval("history.back()")]) {
        await page.tap(".clear-fav", "Очистить");
        await page.waitFor("document.querySelector('.modal')");
        assert.equal(await question(page), "Убрать из избранного 3 карточки?");
        await close();
        await page.waitFor("!document.querySelector('.modal')");
        await countIs(page, 3);
    }
    await page.tap(".clear-fav");
    await page.waitFor("document.querySelector('.modal')");
    await page.tap(".modal button", "Очистить");
    await countIs(page, 0);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('.row, .clear-fav, .learn-fav, .modal')].length"), 0);
    for (const key of [a, b, c]) assert.equal(await fav(page, key), false);
    const kept = await page.eval(`import('./v225/store.js').then(S => [S.getProgress(${JSON.stringify(a)}).state, S.getProgress(${JSON.stringify(b)}).favs])`);
    assert.deepEqual(kept, [progress, { ru: false, en: true }], "the progress and the star of the other pair stay");
    assert.deepEqual(page.errors, []);
});

test("with a search in the list only the words it shows are cleared", async t => {
    const { page, a, b, c } = await favourites(t);
    const word = await page.eval(`import('./v225/repo.js').then(R => R.word(${JSON.stringify(b)}).cyr)`);
    await page.eval(`(() => { const i = document.querySelector('[data-input="list"]'); i.value = ${JSON.stringify(word)}; i.dispatchEvent(new Event("input", { bubbles: true })); })()`);
    await page.waitFor("document.querySelectorAll('.row').length === 1");
    await page.tap(".clear-fav");
    await page.waitFor("document.querySelector('.modal')");
    assert.equal(await question(page), "Убрать из избранного 1 карточку?");
    await page.tap(".modal button", "Очистить");
    await countIs(page, 2);
    assert.deepEqual(await Promise.all([a, b, c].map(key => fav(page, key))), [true, false, true]);
    assert.ok(!(await has(page, ".clear-fav")));
});

test("cleared while they alone are learned, the favourites still lead back to the sections before", async t => {
    const { page } = await favourites(t);
    const before = await learnt(page);
    await page.tap(".learn-fav");
    await onCard(page);
    await page.longPress(".star");
    await countIs(page, 3);
    await page.tap(".clear-fav");
    await page.waitFor("document.querySelector('.modal')");
    await page.tap(".modal button", "Очистить");
    await countIs(page, 0);
    assert.equal(await learnButton(page), "Вернуть прежние слова");
    await back(page);
    await page.waitFor("document.querySelector('.screen.card .star:not(.on)')");
    await page.longPress(".star");
    await countIs(page, 0);
    await page.tap(".learn-fav");
    await onCard(page);
    assert.deepEqual(await learnt(page), before);
    assert.deepEqual(page.errors, []);
});

test("other word lists have no stars", async t => {
    const { page } = await favourites(t);
    await back(page);
    await page.tap('[data-act="categories"]');
    await page.tap('[data-act="list"]');
    await page.waitFor("!!document.querySelector('.screen.list .row')");
    assert.ok(!(await has(page, ".row-star")));
    assert.ok(!(await has(page, ".fav-row")));
});
