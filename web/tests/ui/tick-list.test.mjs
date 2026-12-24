// The tick of a word in a list, which learns the word or sends it back, in a phone-sized
// headless Chrome.
// Usage: node --test web/tests/ui/tick-list.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t) {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

// Two words with a translation line from the end of the dictionary, so that none of them is the
// card on screen, given the progress `setup` makes of them.
const twoWords = (page, setup) => page.eval(`Promise.all([import('./v220/repo.js'), import('./v220/store.js')]).then(([R, S]) => {
    const ws = R.words.filter(w => !R.isArticle(w) && w.pos !== "phrase" && w.meanings.length).slice(-2);
    ws.forEach(w => (${setup})(R, S, w));
    return ws.map(w => w.key);
})`);

// A list of the marks or of a section is opened by a hold on its chip in «Что учим».
async function openList(page, id, title) {
    await page.tap('[data-act="categories"]');
    await page.longPress(`[data-act="toggle"][data-arg="${id}"]`);
    await page.waitFor(`document.querySelector('.screen.list')?.querySelector('.head h1').textContent.startsWith(${JSON.stringify(title)})`);
}

const q = key => JSON.stringify(`.row-tick[data-arg="${key}"]`);
const checked = (page, key) => page.eval(`document.querySelector(${q(key)})?.getAttribute("aria-checked") ?? null`);
const tick = (page, key) => page.tap(`.row-tick[data-arg="${key}"]`);
const hasRow = (page, key) => page.eval(`!!document.querySelector('.row[data-arg="${key}"]')`);
const progress = (page, key) => page.eval(`import('./v220/repo.js').then(R => R.progress(R.word(${JSON.stringify(key)})))`);
const heading = page => page.eval("document.querySelector('.screen .head h1').textContent");
const back = page => page.tap('[data-act="back"]');

async function titleIs(page, text) {
    await page.waitFor(`document.querySelector('.screen .head h1')?.textContent === ${JSON.stringify(text)}`);
    assert.equal(await heading(page), text);
}

test("every word of a list has a grey tick of its own, apart from its row, big enough for a finger", async t => {
    const page = await app(t);
    await page.tap('[data-act="categories"]');
    await page.tap('[data-act="list"][data-arg="L1"]');
    await page.waitFor("document.querySelector('.screen.list .mark-row')");
    const ticks = await page.eval(`[...document.querySelectorAll('.screen.list .mark-row')].slice(0, 5).map(r => {
        const el = r.querySelector('.row-tick'), b = el.getBoundingClientRect();
        return { w: b.width, h: b.height, role: el.getAttribute('role'), checked: el.getAttribute('aria-checked'),
            label: el.getAttribute('aria-label'), word: r.querySelector('.row-word').textContent, inRow: !!el.closest('.row') };
    })`);
    assert.equal(ticks.length, 5);
    for (const s of ticks) {
        assert.ok(s.w >= 48 && s.h >= 48, `tick of ${s.word} is ${s.w}x${s.h}`);
        assert.equal(s.role, "checkbox");
        assert.equal(s.checked, "false");
        assert.equal(s.label, `Выучено: ${s.word}`, "a screen reader hears which word the tick is of");
        assert.ok(!s.inRow, "the tick is no part of the button that opens the word");
    }
    assert.deepEqual(page.errors, []);
});

test("a grey tick learns the word as a long press does, and the row stays in «Не знаю» until it is opened again", async t => {
    const page = await app(t);
    const [a, b] = await twoWords(page, "(R, S, w) => R.answer(w, S.DONT_KNOW)");
    await openList(page, "M:dontknow", "Не знаю");
    await titleIs(page, "Не знаю · 2");
    // The dot of «Не знаю» stands before the tick.
    const order = await page.eval(`(() => { const r = document.querySelector('.row[data-arg="${a}"]').closest('.mark-row');
        const dot = r.querySelector('.dot').getBoundingClientRect(), tick = r.querySelector('.row-tick').getBoundingClientRect();
        return dot.right <= tick.left; })()`);
    assert.ok(order, "the dot is left of the tick");
    assert.equal(await checked(page, a), "false");
    const before = await progress(page, a);

    await tick(page, a);
    await titleIs(page, "Не знаю · 1");
    assert.equal(await checked(page, a), "true");
    assert.ok(await hasRow(page, a), "the row stays");
    const p = await progress(page, a);
    assert.deepEqual([p.phase, p.state, p.ivl], [3, 3, 21]);
    assert.equal(await checked(page, b), "false");

    // A tap again takes it back: the row is still there to undo a slip, and the word is the one
    // it was, «Не знаю» with its dot.
    await tick(page, a);
    await titleIs(page, "Не знаю · 2");
    assert.equal(await checked(page, a), "false");
    assert.deepEqual(await progress(page, a), before);
    assert.ok(await page.eval(`!!document.querySelector('.row[data-arg="${a}"] .dot')`), "the dot is back");

    await tick(page, a);
    await titleIs(page, "Не знаю · 1");
    await back(page);
    await page.longPress('[data-act="toggle"][data-arg="M:dontknow"]');
    await titleIs(page, "Не знаю · 1");
    assert.ok(!(await hasRow(page, a)), "the learnt word left the list");
    assert.ok(await hasRow(page, b));
    assert.deepEqual(page.errors, []);
});

test("a green tick sends the word back to recall, and the row stays in «Знаю» until it is opened again", async t => {
    const page = await app(t);
    const [a, b] = await twoWords(page, "(R, S, w) => R.setLearned(w, true)");
    await openList(page, "M:known", "Знаю");
    await titleIs(page, "Знаю · 2");
    assert.equal(await checked(page, a), "true");
    const green = await page.eval(`getComputedStyle(document.querySelector(${q(a)})).color`);

    await tick(page, b);
    await titleIs(page, "Знаю · 1");
    assert.equal(await checked(page, b), "false");
    assert.ok(await hasRow(page, b), "the row stays");
    assert.notEqual(await page.eval(`getComputedStyle(document.querySelector(${q(b)})).color`), green, "the tick is grey");
    const p = await progress(page, b);
    assert.deepEqual([p.phase, p.streak, p.state, p.due], [2, 0, 0, 0], "recalled again from no «Знаю», not a new word");

    await back(page);
    await page.longPress('[data-act="toggle"][data-arg="M:known"]');
    await titleIs(page, "Знаю · 1");
    assert.ok(!(await hasRow(page, b)));
    assert.equal(await checked(page, a), "true");
    assert.deepEqual(page.errors, []);
});

test("a second tap takes a slip back after a card opened from the list too", async t => {
    const page = await app(t);
    const [a, b] = await twoWords(page, "(R, S, w) => R.setLearned(w, true)");
    // Five days on: a word learned anew would get its check three weeks from then, not where it was.
    await page.eval("import('./v220/repo.js').then(R => { const now = R.clock.now; R.clock.now = () => now() + 5 * 864e5; })");
    await openList(page, "M:known", "Знаю");
    const before = await progress(page, b);
    await tick(page, b);
    await titleIs(page, "Знаю · 1");
    await page.tap(`.row[data-arg="${b}"]`);
    await page.waitFor("document.querySelector('.screen .card-wrap.detail')");
    await back(page);
    await titleIs(page, "Знаю · 1");
    await tick(page, b);
    await titleIs(page, "Знаю · 2");
    assert.equal(await checked(page, b), "true");
    assert.deepEqual(await progress(page, b), before, "the record from before the slip, its check where it was");
    assert.equal(await checked(page, a), "true");
    assert.deepEqual(page.errors, []);
});

test("the keyboard stays on a tick it toggles", async t => {
    const page = await app(t);
    const [, b] = await twoWords(page, "(R, S, w) => R.setLearned(w, true)");
    await openList(page, "M:known", "Знаю");
    const focused = () => page.eval("document.activeElement?.matches('.row-tick') ? document.activeElement.dataset.arg : null");
    await page.eval(`document.querySelector(${q(b)}).focus()`);
    await page.enter();
    await titleIs(page, "Знаю · 1");
    assert.equal(await checked(page, b), "false");
    assert.equal(await focused(), b);
    await page.enter();
    await titleIs(page, "Знаю · 2");
    assert.equal(await checked(page, b), "true");
    assert.equal(await focused(), b);
});

test("a tick on the card on screen drops its answer: a changed answer starts from the tick", async t => {
    const page = await app(t);
    const key = await page.eval("import('./v220/repo.js').then(R => R.current().key)");
    await page.tap(".star");
    await page.tap(`[data-act="mark"][data-arg="3"]`);
    assert.equal((await progress(page, key)).phase, 2);
    await page.longPress(".star");
    await titleIs(page, "Избранное · 1");
    await tick(page, key);
    await page.waitFor(`document.querySelector(${q(key)})?.getAttribute("aria-checked") === "true"`);
    await back(page);
    await page.waitFor("document.querySelector('.marks')");
    assert.equal(await page.eval("import('./v220/repo.js').then(R => R.current().key)"), key);
    assert.equal(await page.eval("document.querySelectorAll('.marks .mark.on').length"), 0, "no answer is shown as chosen");
    await page.tap(`[data-act="mark"][data-arg="1"]`);
    const p = await progress(page, key);
    assert.deepEqual([p.phase, p.state, p.lapses], [2, 1, 1], "a failed check of the learnt word, not the answer the card was shown with");
});

test("a second tap on the tick of the card on screen gives the card its answer back", async t => {
    const page = await app(t);
    const key = await page.eval("import('./v220/repo.js').then(R => R.current().key)");
    await page.tap(".star");
    await page.tap(`[data-act="mark"][data-arg="3"]`);
    const before = await progress(page, key);
    await page.longPress(".star");
    await titleIs(page, "Избранное · 1");
    await tick(page, key);
    await page.waitFor(`document.querySelector(${q(key)})?.getAttribute("aria-checked") === "true"`);
    await tick(page, key);
    await page.waitFor(`document.querySelector(${q(key)})?.getAttribute("aria-checked") === "false"`);
    assert.deepEqual(await progress(page, key), before);
    await back(page);
    await page.waitFor("document.querySelector('.marks')");
    assert.deepEqual(await page.eval("[...document.querySelectorAll('.marks .mark.on')].map(m => m.dataset.arg)"), ["3"],
        "«Знаю» is shown as chosen again");
    assert.deepEqual(page.errors, []);
});

test("an article has no tick and no mark, hidden or not, in a list and in the reference", async t => {
    const page = await app(t);
    // A comparison and a note hidden by «Не показывать», which makes them «learnt».
    const hidden = await page.eval(`import('./v220/repo.js').then(R => ["compare", "note"].map(pos => {
        const w = R.words.find(w => w.pos === pos);
        R.answer(w, 3);
        return w.key;
    }))`);
    assert.deepEqual(await Promise.all(hidden.map(async k => (await progress(page, k)).phase)), [3, 3]);
    const marks = "document.querySelectorAll('.screen .row-tick, .screen .dot, .screen [aria-label=\"Выучено\"]').length";
    const articleRows = sel => page.eval(`[...document.querySelectorAll('${sel}')].filter(r => ${JSON.stringify(hidden)}.includes(r.dataset.arg)).length`);
    await openList(page, "X:compare", "Похожие слова");
    await page.waitFor("document.querySelector('.screen.list .row')");
    assert.equal(await articleRows(".screen.list .row"), 1);
    assert.equal(await page.eval(marks), 0);
    await back(page);
    // In «Знаю» the hidden articles are listed, still with no tick.
    await page.longPress('[data-act="toggle"][data-arg="M:known"]');
    await titleIs(page, "Знаю · 2");
    assert.equal(await articleRows(".screen.list .row"), 2);
    assert.equal(await page.eval(marks), 0);
    await back(page);
    await back(page);
    await page.tap('[data-act="ref"]');
    for (const tab of ["Похожие", "Заметки"]) {
        await page.tap('[data-act="tab"]', tab);
        await page.waitFor("document.querySelector('.tile')");
        assert.equal(await articleRows(".tile"), 1, tab);
        assert.equal(await page.eval(marks), 0, tab);
    }
});

test("a phrase of the reference has a tick that learns it, and its tile still opens it", async t => {
    const page = await app(t);
    await page.tap('[data-act="ref"]');
    await page.tap('[data-act="tab"]', "Выражения");
    await page.tap('[data-input="grammar"]');
    await page.type("мачка ти");
    const key = await page.eval("document.querySelector('.tile-row .row-tick').dataset.arg");
    assert.equal(await page.eval("document.querySelector('.tile-row .row-tick').getAttribute('aria-label')"), "Выучено: мачка ти је појела језик");
    assert.equal(await checked(page, key), "false");
    await tick(page, key);
    await page.waitFor(`document.querySelector(${q(key)})?.getAttribute("aria-checked") === "true"`);
    assert.equal((await progress(page, key)).phase, 3);
    await page.tap(".tile");
    await page.waitFor("/Что такое, кошка язык съела\\?/.test(document.getElementById('app').innerText)");
    assert.deepEqual(page.errors, []);
});
