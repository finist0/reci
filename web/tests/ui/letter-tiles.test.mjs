import { openSettings, settingsBack } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

// «Буквами на экране» on the card. Which tiles come is the matter of web/tests/letter-tiles.test.mjs.

let server;
before(async () => (server = await serve()));
after(() => server.close());

const WORD = "пробудити", KNOWN = 3, DONT_KNOW = 1;
const has = (page, sel) => page.eval(`!!document.querySelector(${JSON.stringify(sel)})`);
const answer = page => page.eval("import('./v226/repo.js').then(R => R.answerOf(R.current()))");
const key = page => page.eval("import('./v226/repo.js').then(R => R.current().key)");
const built = page => page.eval("document.querySelector('.built')?.textContent ?? null");
const tiles = page => page.eval("[...document.querySelectorAll('.letter-tiles .letter-tile')].map(e => ({ id: e.dataset.arg, text: e.textContent }))");

async function app(t, prefs = {}, size) {
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ currentKey: WORD, cardMode: 1, categories: ["L3"], answerWays: "tiles", ...prefs }) } });
    t.after(() => page.close());
    if (size) await page.send("Emulation.setDeviceMetricsOverride", { width: size[0], height: size[1], deviceScaleFactor: 2, mobile: true });
    await page.open(server.url);
    await page.waitFor("document.querySelector('.letter-tiles')");
    return page;
}

// A tile that has just come takes no tap for a moment (FRESH_MS). It fades in meanwhile, but not
// with less motion asked for, so its age counts, from the first look that finds it.
const still = page => page.waitFor(`(() => {
    const now = performance.now(), seen = window.tilesSeen ??= {};
    return [...document.querySelectorAll('.letter-tiles .letter-tile[data-arg]')].map(e => now - (seen[e.dataset.arg] ??= now) >= 300).every(Boolean) &&
        [...document.querySelectorAll('.letter-tile')].every(e => !e.getAnimations().length);
})()`);

async function take(page, right, word = WORD) {
    await still(page);
    const rest = word.slice((await built(page)).length);
    const x = (await tiles(page)).find(x => x.text && rest.startsWith(x.text) === right);
    assert.ok(x, `${right} for ${rest}`);
    await page.tap(`.letter-tile[data-arg="${x.id}"]`);
    return x;
}

async function finish(page, word = WORD) {
    for (let i = 0; i < word.length && await has(page, ".letter-tiles"); i++) {
        const before = await built(page);
        await take(page, true, word);
        await page.waitFor(`(document.querySelector('.built')?.textContent ?? null) !== ${JSON.stringify(before)}`);
        if (await built(page) === word) await page.waitFor("document.querySelector('.verdict')");
    }
}

test("the setting changes how the card on screen is answered", async t => {
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ currentKey: WORD, cardMode: 1, categories: ["L3"], answerWays: "typing" }) } });
    t.after(() => page.close());
    await page.open(server.url);
    await page.waitFor(`document.querySelector('[data-input="typed"]')`);
    const chosen = () => page.eval("document.querySelector('[data-act=answering].on').textContent");
    await openSettings(page, "learning");
    assert.equal(await chosen(), "С клавиатуры");
    await page.tap('[data-act="answering"]', "Буквами");
    await page.tap('[data-act="answering"]', "С клавиатуры");
    assert.equal(await chosen(), "Буквами на экране");
    await settingsBack(page);
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.letter-tiles')");
    assert.equal(await has(page, '[data-input="typed"]'), false);
    assert.equal(await has(page, ".marks"), false);
    await openSettings(page, "learning");
    await page.tap('[data-act="answering"]', "Кнопками");
    await page.tap('[data-act="answering"]', "Буквами");
    await settingsBack(page);
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.reveal[data-act=reveal]')");
    assert.equal(await has(page, ".letter-tiles"), false);
});

test("the word built without a mistake is «Знаю», and only the tile taken changes under the finger", async t => {
    const page = await app(t);
    const before = await tiles(page), x = await take(page, true);
    await page.waitFor("document.querySelector('.built').textContent !== ''");
    const after = await tiles(page), changed = after.filter((y, i) => y.id !== before[i].id).length;
    assert.ok(!after.some(y => y.id === x.id));
    assert.ok(changed >= 1 && changed <= 2, String(changed));
    await finish(page);
    await page.waitFor("document.querySelector('.verdict.right') && document.querySelector('.mark.on')");
    assert.equal(await answer(page), KNOWN);
    assert.equal(await has(page, ".letter-tiles"), false);
    await page.enter();
    await page.waitFor(`import('./v226/repo.js').then(R => R.current().key !== ${JSON.stringify(WORD)})`);
});

test("«Дальше» tapped twice while the last letter flies keeps one answer and goes on by one word", async t => {
    const page = await app(t);
    const count = () => page.eval("import('./v226/store.js').then(S => S.prefs.cardCount)"), before = await count();
    await page.eval(`void new MutationObserver((_, o) => {
        if (document.querySelector("[data-built]")?.textContent !== "${WORD}") return;
        o.disconnect();
        const next = document.querySelector('[data-act="next"]');
        next.click();
        next.click();
    }).observe(document.querySelector("[data-built]"), { childList: true })`);
    while (await key(page) === WORD) {
        const line = await built(page);
        await take(page, true);
        await page.waitFor(`(document.querySelector('.built')?.textContent ?? null) !== ${JSON.stringify(line)}`);
    }
    const now = await key(page);
    assert.equal(await count(), before + 1);
    assert.equal(await page.eval(`import('./v226/repo.js').then(R => R.answerOf(R.word("${WORD}")))`), KNOWN);
    assert.ok(await page.stays(`import('./v226/repo.js').then(R => R.current().key === ${JSON.stringify(now)} && !document.querySelector(".verdict"))`, 800));
    assert.deepEqual(page.errors, []);
});

// The tiles in the air, as [letters, how long the flight is, the opacity along it].
const FLIGHTS = `[...document.querySelectorAll(".letter-tile.flying")].map(e => {
    const { effect } = e.getAnimations()[0];
    return [e.textContent, effect.getTiming().duration, effect.getKeyframes().map(k => [k.computedOffset, Number(k.opacity)])];
})`;

test("a letter flies in sight, and the next one is taken with others still in the air", async t => {
    const page = await app(t);
    // Taps of one moment, on the tiles that stood there from the start: one that has just come takes none.
    const [line, flights] = await page.eval(`(() => {
        const old = [...document.querySelectorAll(".letter-tiles .letter-tile")].map(e => e.dataset.arg), built = () => document.querySelector(".built").textContent;
        for (let next; (next = [...document.querySelectorAll(".letter-tiles .letter-tile")].find(e => old.includes(e.dataset.arg) &&
            ${JSON.stringify(WORD)}.startsWith(built() + e.textContent)));) next.click();
        return [built(), ${FLIGHTS}];
    })()`);
    assert.ok(flights.length >= 2, `${line}: ${flights.length}`);
    assert.equal(flights.map(([text]) => text).join(""), line);
    for (const [, ms, seen] of flights) assert.deepEqual([ms, seen], [400, [[0, 1], [0.8, 1], [1, 0.3]]]);
    await page.waitFor("!document.querySelector('.letter-tile.flying')");
    await finish(page);
    await page.waitFor("document.querySelector('.verdict.right')");
});

test("less motion asked for: no letter flies and the card opens at once", async t => {
    const page = await app(t);
    await page.send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-reduced-motion", value: "reduce" }] });
    await take(page, true);
    assert.deepEqual(await page.eval(FLIGHTS), []);
    // The time the last letter is waited for, as the page asks for it.
    await page.eval(`window.waits = [], (set => { window.setTimeout = (run, ms, ...rest) => { window.waits.push(ms); return set(run, ms, ...rest); }; })(window.setTimeout), null`);
    await finish(page);
    await page.waitFor("document.querySelector('.verdict.right')");
    assert.equal(await page.eval("window.waits.includes(400)"), false);
});

test("one wrong tile leaves the answer to the user", async t => {
    const page = await app(t, { useMarks: false });
    const x = await take(page, false);
    await page.waitFor("document.querySelector('.letter-tile.tried')");
    assert.equal(await built(page), "");
    // The same tile again is no second mistake.
    await still(page);
    await page.tap(`.letter-tile[data-arg="${x.id}"]`);
    await finish(page);
    await page.waitFor("document.querySelector('.verdict.near')");
    assert.equal(await page.eval("document.querySelector('.compared del').textContent"), x.text);
    assert.equal(await answer(page), null);
    await page.tap(".mark", "Знаю");
    assert.equal(await answer(page), KNOWN);
});

test("two wrong tiles and «Не помню» are «Не знаю»", async t => {
    const page = await app(t);
    await take(page, false);
    await still(page);
    const wrong = await page.eval(`[...document.querySelectorAll('.letter-tiles .letter-tile:not(.tried)')].find(e => !${JSON.stringify(WORD)}.startsWith(e.textContent)).dataset.arg`);
    await page.tap(`.letter-tile[data-arg="${wrong}"]`);
    await finish(page);
    await page.waitFor("document.querySelector('.verdict.wrong') && document.querySelector('.mark.on')");
    assert.equal(await answer(page), DONT_KNOW);

    const other = await app(t);
    await other.tap('[data-act="giveup"]');
    await other.waitFor("document.querySelector('.headword') && document.querySelector('.mark.on')");
    assert.equal(await answer(other), DONT_KNOW);
    assert.equal(await has(other, ".verdict"), false);
});

test("the tiles are the same after another screen, a redraw and a reload", async t => {
    const page = await app(t);
    const first = await tiles(page);
    await page.reload();
    await page.waitFor("document.querySelector('.letter-tiles')");
    assert.deepEqual(await tiles(page), first);
    await take(page, true);
    await page.waitFor("document.querySelector('.built').textContent !== ''");
    const [line, row] = [await built(page), await tiles(page)];
    await page.tap(".star");
    await page.waitFor("document.querySelector('.star.on')");
    await openSettings(page);
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.letter-tiles')");
    assert.deepEqual([await built(page), await tiles(page)], [line, row]);
});

test("a keyboard takes tiles by their letters and numbers", async t => {
    const page = await app(t);
    const press = async letter => {
        for (const type of ["keyDown", "keyUp"]) await page.send("Input.dispatchKeyEvent", { type, key: letter, text: type === "keyDown" ? letter : undefined });
    };
    // By its number, whatever is on the tile.
    const place = (await tiles(page)).findIndex(x => WORD.startsWith(x.text));
    await press(String(place + 1));
    await page.waitFor("document.querySelector('.built').textContent !== ''");
    // By its letters, a pause after them where another tile goes on from there.
    while (await has(page, ".letter-tiles") && await built(page) !== WORD) {
        const line = await built(page), x = (await tiles(page)).find(x => x.text && WORD.slice(line.length).startsWith(x.text));
        for (const letter of x.text) await press(letter);
        await page.waitFor(`document.querySelector('.built')?.textContent !== ${JSON.stringify(line)}`);
    }
    await page.waitFor("document.querySelector('.verdict.right')");
    assert.equal(await answer(page), KNOWN);
});

test("a tile keeps the focus of the keyboard in its place", async t => {
    const page = await app(t);
    const place = (await tiles(page)).findIndex(x => WORD.startsWith(x.text));
    await page.eval(`document.querySelectorAll('.letter-tiles .letter-tile')[${place}].focus()`);
    await page.enter();
    await page.waitFor("document.querySelector('.built').textContent !== ''");
    assert.equal(await page.eval(`document.activeElement === document.querySelectorAll('.letter-tiles .letter-tile')[${place}]`), true);
    assert.equal(await page.eval("document.querySelector('.letter-tiles').getAttribute('role')"), "group");
});

test("a screen reader hears ч and ћ apart", async t => {
    const page = await app(t, { currentKey: "кућа", categories: ["L1"] });
    for (const line of ["к", "ку"]) {
        await take(page, true, "кућа");
        await page.waitFor(`document.querySelector('.built').textContent === "${line}"`);
    }
    const names = await page.eval("Object.fromEntries([...document.querySelectorAll('.letter-tiles .letter-tile')].map(e => [e.textContent, e.getAttribute('aria-label')]))");
    assert.equal(names["ћ"], "ћ, мягкое ћ");
    if (names["ч"]) assert.equal(names["ч"], "ч, твёрдое ч");
});

test("the tiles are large and in sight on a small phone, in large letters and lying down", async t => {
    for (const [size, prefs, count, rows] of [[[320, 568], {}, 6, 2], [[360, 740], {}, 9, 3], [[390, 844], {}, 9, 3], [[390, 844], { wordSize: 72 }, 6, 2],
        [[1024, 768], { theme: 1 }, 8, 2], [[740, 360], {}, 6, 1]]) {
        const page = await app(t, prefs, size);
        const what = `${size} ${JSON.stringify(prefs)}`;
        const boxes = await page.eval(`[...document.querySelectorAll('.letter-tiles .letter-tile')].map(e => {
            const r = e.getBoundingClientRect(); return { h: r.height, w: r.width, top: r.top, bottom: r.bottom, cut: e.scrollWidth > e.clientWidth }; })`);
        assert.equal(boxes.length, count, what);
        assert.equal(new Set(boxes.map(b => b.top)).size, rows, what);
        for (const b of boxes) {
            assert.ok(b.h >= 56 && b.w >= 56, `${what}: ${b.w}x${b.h}`);
            assert.ok(b.top >= 0 && b.bottom <= size[1], `${what}: ${b.top}..${b.bottom}`);
            assert.equal(b.cut, false, what);
        }
        // The word so far and the translation are read above the tiles, without scrolling.
        const shown = await page.eval(`['.card-scroll', '.built', '.meanings'].map(s => {
            const r = document.querySelector(s).getBoundingClientRect(); return [r.top, r.bottom]; })`);
        for (const [top, bottom] of shown.slice(1)) assert.ok(top >= shown[0][0] && bottom <= shown[0][1], `${what}: ${JSON.stringify(shown)}`);
        await page.close();
    }
});

test("Latin letters and a phrase", async t => {
    const page = await app(t, { latinFirst: true });
    assert.match(await page.eval("document.querySelector('.letter-tiles').textContent"), /^[a-zčćšžđ]+$/);
    await finish(page, "probuditi");
    await page.waitFor("document.querySelector('.verdict.right')");
    const phrase = await page.eval("import('./v226/repo.js').then(R => R.words.find(w => w.pos === 'phrase').key)");
    await page.eval(`import('./v226/store.js').then(S => S.setPrefs({ currentKey: ${JSON.stringify(phrase)} }))`);
    await page.waitFor("document.querySelector('.reveal[data-act=reveal]')");
    assert.equal(await has(page, ".letter-tiles"), false);
});
