// UI tests of the web app in a phone-sized headless Chrome: presses and holds, the keyboard's
// stand-in for a hold, and the timers of a hold on a busy page. Apart from app.test.mjs so that
// neither file runs long enough on a slow runner to reach the time a file is given.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

// A fresh browser profile per test: no progress, no settings, no cache.
async function app(t) {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

const currentKey = page => page.eval("import('./v216/repo.js').then(R => R.current()?.key)");
const deckCount = page => page.eval("document.querySelector('.deck-count').textContent");
const known = async page => Number((await deckCount(page)).split("/")[0]);

test("a long press on Know shows a toast and moves on; back and Don't know undo it", async t => {
    const page = await app(t);
    const first = await currentKey(page);
    await page.longPress(".mark", "Знаю");
    assert.match(await page.eval("document.querySelector('.toast')?.textContent ?? ''"), /Слово отмечено выученным/);
    assert.notEqual(await currentKey(page), first);
    assert.equal(await known(page), 1);
    // The tap right after a long press must not be lost.
    await page.tap('[data-act="prev"]');
    assert.equal(await currentKey(page), first);
    assert.equal(await page.eval("document.querySelector('.mark.on')?.textContent.trim()"), "Знаю");
    await page.tap(".mark", "Не знаю");
    assert.equal(await known(page), 0);
    // The toast hides 2.5 s after the long press.
    await page.waitFor("!document.querySelector('.toast')", 5000);
});

test("a long press on a due check says the check passed", async t => {
    const page = await app(t);
    const first = await currentKey(page);
    await page.longPress(".mark", "Знаю");
    await page.eval("import('./v216/repo.js').then(R => { const later = Date.now() + 22 * 864e5; R.clock.now = () => later })");
    for (let i = 0; i < 8 && (await currentKey(page)) !== first; i++) await page.tap('[data-act="next"]');
    assert.equal(await currentKey(page), first);
    await page.longPress(".mark", "Знаю");
    assert.match(await page.eval("document.querySelector('.toast')?.textContent ?? ''"), /Проверка пройдена/);
    assert.equal(await page.eval(`import('./v216/repo.js').then(R => R.progress(R.word(${JSON.stringify(first)})).step)`), 1);
    assert.deepEqual(page.errors, []);
});

test("the tap after a long press is not lost when the browser sends no click", async t => {
    const page = await app(t);
    const first = await currentKey(page);
    // Chrome on Android ends a long press without a click; headless Chrome sends one.
    await page.eval(`(() => {
        const el = document.querySelector('.mark[data-long]');
        const r = el.getBoundingClientRect();
        const o = { bubbles: true, clientX: r.x + 5, clientY: r.y + 5, pointerId: 7, pointerType: "touch" };
        el.dispatchEvent(new PointerEvent("pointerdown", o));
        // The finger lifts from the button on screen: the card may have been drawn anew meanwhile.
        return new Promise(ok => setTimeout(() => { (el.isConnected ? el : document.querySelector('.mark[data-long]')).dispatchEvent(new PointerEvent("pointerup", o)); ok(); }, 700));
    })()`);
    assert.notEqual(await currentKey(page), first);
    await page.tap('[data-act="prev"]');
    assert.equal(await currentKey(page), first);
});

test("an answer can be changed with plain taps", async t => {
    const page = await app(t);
    await page.tap(".mark", "Знаю");
    assert.equal(await page.eval("document.querySelector('.mark.on')?.textContent.trim()"), "Знаю");
    await page.tap(".mark", "Не знаю");
    assert.equal(await page.eval("document.querySelector('.mark.on')?.textContent.trim()"), "Не знаю");
});

// The keyboard has no long press: the context-menu key (Shift+F10) on the button stands for it.
const contextMenu = (page, sel) => page.eval(`(() => {
    const el = document.querySelector(${JSON.stringify(sel)});
    el.focus();
    el.dispatchEvent(new MouseEvent("contextmenu", { bubbles: true, cancelable: true }));
})()`);
const announced = page => page.eval("document.querySelector('[data-announcer]')?.textContent ?? ''");

test("the context-menu key does what a hold does: Know learns the word, a chip opens its list", async t => {
    const page = await app(t);
    const first = await currentKey(page);
    await contextMenu(page, ".mark[data-long]");
    await page.waitFor("document.querySelector('.toast')");
    assert.notEqual(await currentKey(page), first);
    assert.equal(await known(page), 1);
    await page.tap('[data-act="categories"]');
    await contextMenu(page, '.chip[data-long="list"]');
    await page.waitFor("document.querySelector('.screen.list')");
    assert.deepEqual(page.errors, []);
});

test("a long touch that also brings a context menu acts once", async t => {
    const page = await app(t);
    const first = await currentKey(page);
    await page.eval(`(() => {
        const el = document.querySelector('.mark[data-long]');
        const r = el.getBoundingClientRect();
        const o = { bubbles: true, clientX: r.x + 5, clientY: r.y + 5, pointerId: 7, pointerType: "touch" };
        el.dispatchEvent(new PointerEvent("pointerdown", o));
        setTimeout(() => el.dispatchEvent(new MouseEvent("contextmenu", { bubbles: true, cancelable: true })), 500);
        // The finger lifts from the button on screen: the card may have been drawn anew meanwhile.
        return new Promise(ok => setTimeout(() => { (el.isConnected ? el : document.querySelector('.mark[data-long]')).dispatchEvent(new PointerEvent("pointerup", o)); ok(); }, 700));
    })()`);
    assert.equal(await known(page), 1);
    await page.tap('[data-act="prev"]');
    assert.equal(await currentKey(page), first);
});

// The tours tell of the hold now: a «Знаю» on a new word brings no hint.
test("toasts are read out by a screen reader, and Know brings no hint", async t => {
    const page = await app(t);
    assert.equal(await page.eval("document.querySelector('[data-announcer]').getAttribute('aria-live')"), "polite");
    await page.tap(".mark", "Знаю");
    await page.sleep(300);
    assert.equal(await page.eval("!!document.querySelector('.tip, .toast')"), false);
    assert.equal(await announced(page), "");
    await page.tap('[data-act="next"]');
    await page.longPress(".mark", "Знаю");
    await page.waitFor("document.querySelector('[data-announcer]').textContent === 'Слово отмечено выученным'");
    assert.equal(await announced(page), "Слово отмечено выученным");
});

// The star tells nothing of the favourites: the tours do.
test("a hold on any star opens the favourites, to be learnt on their own", async t => {
    const page = await app(t);
    const word = await currentKey(page);
    await page.tap(".star");
    assert.equal(await page.eval("!!document.querySelector('.toast')"), false);
    await page.longPress(".star");
    assert.match(await page.eval("document.querySelector('h1, .title')?.textContent ?? document.body.innerText"), /Избранное · 1/);
    await page.tap(".learn-fav");
    await page.waitFor("!!document.querySelector('.star')");
    assert.deepEqual(await page.eval("import('./v216/store.js').then(S => S.prefs.categories)"), ["M:fav"]);
    assert.equal(await currentKey(page), word);
    await page.tap(".star");
    await page.longPress(".star");
    await page.waitFor("/Избранное · 0/.test(document.body.innerText)");
    assert.equal(await page.eval("document.querySelector('.learn-fav')?.textContent"), "Вернуть прежние слова", "nothing to learn in an empty list, but the way back");
});

// The page is busy for a while once after the start, when it looks up the words of the cards:
// a press is handled late then, and a finger lifted meanwhile comes right after it, before the
// timer of the hold, as a browser handles input before timers.
// The tests below make that busy moment themselves, so they wait for the real one to pass first:
// the word indexes of the deck learned and of the other one read. Read during a test, they would
// hold up its timers too, in an order the test does not set.
const settled = page => page.waitFor(`Promise.all([import('./v216/repo.js'),import('./v216/decks.js')]).then(([R,D]) =>
    !!R.wordIndex(D.all.find(d => d.id === 'sr-ru')) && !!R.wordIndex(D.all.find(d => d.id === 'ru-sr')))`, 60000);

test("a hold handled late by a busy page is still a hold", async t => {
    const page = await app(t);
    await settled(page);
    await page.eval(`(() => {
        const el = document.querySelector('.star[data-long]');
        const r = el.getBoundingClientRect();
        const o = { bubbles: true, clientX: r.x + 5, clientY: r.y + 5, pointerId: 7, pointerType: "touch" };
        const down = new PointerEvent("pointerdown", o);
        const end = performance.now() + 600;
        while (performance.now() < end);
        const up = new PointerEvent("pointerup", o);
        el.dispatchEvent(down);
        el.dispatchEvent(up);
    })()`);
    await page.waitFor("/Избранное · 0/.test(document.body.innerText)", 3000);
    assert.deepEqual(page.errors, []);
});

// A finger that touched while the page was busy, and is still down: the hold comes when the
// finger has been down long enough, not that long after the page saw the touch.
test("a hold handled late by a busy page comes from the touch", async t => {
    const page = await app(t);
    await settled(page);
    const held = await page.eval(`(() => {
        const el = document.querySelector('.star[data-long]');
        const r = el.getBoundingClientRect();
        const o = { bubbles: true, clientX: r.x + 5, clientY: r.y + 5, pointerId: 7, pointerType: "touch" };
        const down = new PointerEvent("pointerdown", o);
        const end = performance.now() + 400;
        while (performance.now() < end);
        el.dispatchEvent(down);
        // The favourites, open by then, have no star: the finger lifts over them.
        const up = () => (el.isConnected ? el : document.getElementById("app")).dispatchEvent(new PointerEvent("pointerup", o));
        return new Promise(ok => setTimeout(() => {
            const shown = /Избранное · 0/.test(document.body.innerText);
            up();
            ok(shown);
        }, 350));
    })()`);
    assert.ok(held, "the favourites open while the finger is still down");
    assert.deepEqual(page.errors, []);
});

// The other way round: the timer of a hold falls due while the page is busy, the finger has
// lifted meanwhile, and the timer runs first.
test("a tap the page sees late is still a tap", async t => {
    const page = await app(t);
    await settled(page);
    const first = await currentKey(page);
    await page.eval(`(() => {
        const el = document.querySelector('.mark[data-long]');
        const r = el.getBoundingClientRect();
        const o = { bubbles: true, clientX: r.x + 5, clientY: r.y + 5, pointerId: 7, pointerType: "touch" };
        el.dispatchEvent(new PointerEvent("pointerdown", o));
        return new Promise(ok => setTimeout(() => {
            // The finger lifts 40 ms after it touched, the page is busy for long after, and the
            // lift comes after the timer of the hold, due before it.
            const up = new PointerEvent("pointerup", o);
            setTimeout(() => {
                (el.isConnected ? el : document.querySelector('.mark[data-long]')).dispatchEvent(up);
                document.querySelector('.mark[data-long]').click();
                ok();
            }, 520);
            const end = performance.now() + 700;
            while (performance.now() < end);
        }, 40));
    })()`);
    assert.equal(await currentKey(page), first, "a tap does not move on as a hold on Know does");
    assert.equal(await page.eval("document.querySelector('.mark.on')?.textContent.trim()"), "Знаю");
    assert.deepEqual(page.errors, []);
});

// A tap whose press the page sees just after the hold was due: the lift waits behind the press,
// and the timer of the hold, due at once, must not run before it.
test("a tap the page sees just after its hold was due is still a tap", async t => {
    const page = await app(t);
    await settled(page);
    const first = await currentKey(page);
    await page.eval(`(() => {
        const el = document.querySelector('.mark[data-long]');
        const r = el.getBoundingClientRect();
        const o = { bubbles: true, clientX: r.x + 5, clientY: r.y + 5, pointerId: 7, pointerType: "touch" };
        const down = new PointerEvent("pointerdown", o);
        const up = new PointerEvent("pointerup", o);
        while (performance.now() < down.timeStamp + 560);
        el.dispatchEvent(down);
        return new Promise(ok => setTimeout(() => {
            (el.isConnected ? el : document.querySelector('.mark[data-long]')).dispatchEvent(up);
            document.querySelector('.mark[data-long]').click();
            ok();
        }, 0));
    })()`);
    assert.equal(await currentKey(page), first, "a tap does not move on as a hold on Know does");
    assert.equal(await page.eval("document.querySelector('.mark.on')?.textContent.trim()"), "Знаю");
    assert.deepEqual(page.errors, []);
});

// Two fingers: one on the star, then another down elsewhere before the first lifts. The first
// press ends there, its timer too, and the star does not open the favourites.
test("a press elsewhere before the finger on the star lifts is no hold", async t => {
    const page = await app(t);
    await page.eval(`(() => {
        const el = document.querySelector('.star[data-long]');
        const r = el.getBoundingClientRect();
        const o = { bubbles: true, clientX: r.x + 5, clientY: r.y + 5, pointerType: "touch" };
        el.dispatchEvent(new PointerEvent("pointerdown", { ...o, pointerId: 7 }));
        return new Promise(ok => setTimeout(() => {
            const other = document.querySelector('.headword');
            other.dispatchEvent(new PointerEvent("pointerdown", { ...o, pointerId: 8 }));
            other.dispatchEvent(new PointerEvent("pointerup", { ...o, pointerId: 8 }));
            ok();
        }, 100));
    })()`);
    await page.sleep(1000);
    assert.ok(!(await page.eval("/Избранное · /.test(document.body.innerText)")), "the favourites did not open");
    assert.ok(await page.eval("!!document.querySelector('.screen.card .star')"), "the card stays");
    assert.deepEqual(page.errors, []);
});
