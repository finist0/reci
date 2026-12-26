import { openSettings, settingsBack } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

// «Змейкой из букв» on the card. What a line takes is the matter of web/tests/letter-snake.test.mjs,
// the same field in the exercises that of school-lists.test.mjs.

let server;
before(async () => (server = await serve()));
after(() => server.close());

const WORD = "пробудити", KNOWN = 3, DONT_KNOW = 1;
const has = (page, sel) => page.eval(`!!document.querySelector(${JSON.stringify(sel)})`);
const answer = page => page.eval("import('./v226/repo.js').then(R => R.answerOf(R.current()))");
const built = page => page.eval("document.querySelector('.built > span')?.textContent ?? null");
const cells = page => page.eval("[...document.querySelectorAll('.letter-snake .letter-tile')].map(e => e.textContent)");
const line = page => page.eval("[...document.querySelectorAll('.letter-snake .on')].length");
const cell = i => `.letter-snake .letter-tile[data-arg="${i}"]`;

// A cell takes the finger before the browser makes a click of it.
const tap = (page, c) => page.draw([cell(c)]);

async function app(t, prefs = {}, size) {
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ currentKey: WORD, cardMode: 1, categories: ["L3"], answerWays: "snake", ...prefs }) } });
    t.after(() => page.close());
    if (size) await page.send("Emulation.setDeviceMetricsOverride", { width: size[0], height: size[1], deviceScaleFactor: 2, mobile: true });
    await page.open(server.url);
    await page.waitFor("document.querySelector('.letter-snake')");
    return page;
}

// The cells of the word in their order.
async function way(page, word = WORD) {
    const all = await cells(page), cols = await page.eval("Number(document.querySelector('.letter-snake').style.getPropertyValue('--cols'))");
    const beside = c => [c - cols, c + 1, c + cols, c - 1].filter(d => d >= 0 && d < all.length && Math.abs(c % cols - d % cols) + Math.abs(Math.floor(c / cols) - Math.floor(d / cols)) === 1);
    const start = await page.eval("Number(document.querySelector('.letter-snake .start').dataset.arg)");
    const from = (trail, rest) => {
        if (!rest) return trail;
        for (const c of trail.length ? beside(trail.at(-1)) : [start]) {
            const found = !trail.includes(c) && rest.startsWith(all[c]) && from([...trail, c], rest.slice(all[c].length));
            if (found) return found;
        }
        return null;
    };
    const trail = from([], word);
    assert.ok(trail, `${word} in ${all}`);
    return { trail, wrong: c => beside(c).find(d => !trail.includes(d)), all };
}

test("the word is drawn with one line, and is «Знаю» without a lift of the finger", async t => {
    const page = await app(t), { trail } = await way(page);
    assert.match(await page.eval("document.querySelector('.built').textContent"), /Проведите по буквам/);
    assert.equal(await page.eval("document.querySelector('.letter-tile.start').ariaLabel"), "п, Начало слова");
    assert.equal(await has(page, ".marks"), false);
    await page.draw(trail.slice(0, 3).map(cell), { lift: false });
    await page.waitFor("document.querySelector('.built > span').textContent === 'про'");
    assert.equal(await line(page), 3);
    // Nothing is counted while the finger is down; it goes on after a lift.
    await page.lift();
    await page.draw(trail.slice(2).map(cell), { lift: false });
    await page.waitFor("document.querySelector('.verdict.right') && document.querySelector('.mark.on')");
    await page.lift();
    assert.equal(await answer(page), KNOWN);
    assert.equal(await page.eval("import('./v226/repo.js').then(R => R.current().key)"), WORD, "the line turns no card");
});

test("a chosen cell and a finished one have an edge in every theme, the marked one too", async t => {
    for (const theme of [{ theme: 0, themeMode: "palette" }, { theme: 6, themeMode: "palette" }, { themeMode: "winter-fir" }]) {
        const page = await app(t, theme), { trail } = await way(page), what = JSON.stringify(theme);
        const [chosen, finished] = await page.eval(`["button", "known"].map(name => {
            const probe = document.body.appendChild(document.createElement("i"));
            probe.style.color = "var(--" + name + "-edge)";
            const color = getComputedStyle(probe).color;
            probe.remove();
            return color;
        })`);
        const edges = () => page.eval("[...document.querySelectorAll('.letter-snake .on')].map(e => getComputedStyle(e).boxShadow)");
        await page.draw(trail.slice(0, 3).map(cell));
        await page.waitFor("document.querySelectorAll('.letter-snake .on').length === 3");
        for (const shadow of await edges()) assert.ok(shadow.includes(chosen) && shadow.includes("1.5px inset"), `${what}: ${shadow}`);
        // Read by the page itself, before the card opens.
        await page.eval(`window.done = new Promise(ok => new MutationObserver((_, o) => {
            if (!document.querySelector(".letter-snake.done")) return;
            o.disconnect();
            ok([...document.querySelectorAll(".letter-snake .on")].map(e => getComputedStyle(e).boxShadow));
        }).observe(document.querySelector(".letter-snake"), { attributes: true })), null`);
        await page.draw(trail.slice(2).map(cell));
        const green = await page.eval("window.done");
        assert.equal(green.length, trail.length, what);
        for (const shadow of green) assert.ok(shadow.includes(finished) && shadow.includes("1.5px inset"), `${what}: ${shadow}`);
    }
});

test("a line that starts beside the marked letter takes nothing and is no mistake", async t => {
    const page = await app(t), { trail } = await way(page);
    await page.draw([trail[2], trail[1], trail[0]].map(cell));
    assert.equal(await built(page), "");
    assert.equal(await has(page, ".letter-tile.tried, .letter-tile.missed, .letter-tile.on"), false);
    await page.draw(trail.map(cell));
    await page.waitFor("document.querySelector('.verdict.right')");
});

test("back over a cell and a tap on the last one take it off", async t => {
    const page = await app(t), { trail } = await way(page);
    await page.draw([trail[0], trail[1], trail[2], trail[1]].map(cell));
    await page.waitFor("document.querySelector('.built > span').textContent === 'пр'");
    await tap(page, trail[1]);
    assert.equal(await built(page), "п");
    await tap(page, trail[1]);
    assert.equal(await built(page), "пр");
    assert.equal(await has(page, ".letter-tile.tried"), false);
});

test("one wrong letter leaves the answer to the user, the right beginning stays", async t => {
    const page = await app(t, { useMarks: false }), { trail, wrong, all } = await way(page);
    const k = trail.findIndex(c => wrong(c) !== undefined), bad = wrong(trail[k]);
    await page.draw([...trail.slice(0, k + 1), bad].map(cell));
    await page.waitFor("document.querySelector('.letter-tile.tried')");
    assert.equal(await built(page), WORD.slice(0, k + 1));
    // The same letter again is no second mistake.
    await tap(page, bad);
    for (const c of trail.slice(k + 1)) await tap(page, c);
    await page.waitFor("document.querySelector('.verdict.near')");
    assert.equal(await page.eval("document.querySelector('.compared del').textContent"), all[bad]);
    assert.equal(await answer(page), null);
    await page.tap(".mark", "Знаю");
    assert.equal(await answer(page), KNOWN);
});

test("two mistakes and «Не помню» are «Не знаю»", async t => {
    const page = await app(t), { trail, wrong } = await way(page);
    const [a, b] = trail.map((_, k) => k).filter(k => k < trail.length - 1 && wrong(trail[k]) !== undefined);
    await page.draw([...trail.slice(0, a + 1), wrong(trail[a])].map(cell));
    await page.draw([...trail.slice(a, b + 1), wrong(trail[b])].map(cell));
    await page.draw(trail.slice(b).map(cell));
    await page.waitFor("document.querySelector('.verdict.wrong') && document.querySelector('.mark.on')");
    assert.equal(await answer(page), DONT_KNOW);

    const second = await app(t);
    await second.tap('[data-act="giveup"]');
    await second.waitFor("document.querySelector('.headword') && document.querySelector('.mark.on')");
    assert.equal(await answer(second), DONT_KNOW);
    assert.equal(await has(second, ".verdict"), false);
});

test("a finger the system takes away makes no mistake, a redraw leaves it its line", async t => {
    const page = await app(t), { trail } = await way(page);
    const bad = (await cells(page)).findIndex((_, c) => !trail.includes(c));
    await page.draw([cell(bad)], { lift: false });
    await page.waitFor("document.querySelector('.letter-snake .on')");
    await page.send("Input.dispatchTouchEvent", { type: "touchCancel", touchPoints: [] });
    await page.waitFor("!document.querySelector('.letter-snake .on')");
    assert.equal(await has(page, ".letter-tile.tried"), false);
    await page.draw(trail.slice(0, 2).map(cell), { lift: false });
    await page.eval("import('./v226/store.js').then(S => S.setPref('accentMode', 0))");
    await page.waitFor("document.querySelectorAll('.letter-snake .on').length === 2");
    const p = await page.point(cell(trail[2]));
    await page.send("Input.dispatchTouchEvent", { type: "touchMove", touchPoints: [p] });
    await page.waitFor("document.querySelectorAll('.letter-snake .on').length === 3");
    await page.lift();
    assert.equal(await built(page), "про");
});

test("a mouse draws too", async t => {
    const page = await app(t), { trail } = await way(page);
    const mouse = async (type, c) => page.send("Input.dispatchMouseEvent", { type, ...await page.point(cell(c)), button: "left", buttons: type === "mouseReleased" ? 0 : 1, clickCount: 1 });
    await mouse("mousePressed", trail[0]);
    for (const c of trail.slice(1, 4)) await mouse("mouseMoved", c);
    await mouse("mouseReleased", trail[3]);
    await page.waitFor("document.querySelector('.built > span').textContent === 'проб'");
    // A click is one stroke, not a stroke and a tap.
    await mouse("mousePressed", trail[4]);
    await mouse("mouseReleased", trail[4]);
    await page.waitFor("document.querySelector('.built > span').textContent === 'пробу'");
    assert.ok(await page.stays("document.querySelector('.built > span').textContent === 'пробу'", 300));
});

test("the field and the line are the same after another screen, the field after a reload", async t => {
    const page = await app(t), first = await cells(page), { trail } = await way(page);
    await page.draw(trail.slice(0, 3).map(cell));
    await openSettings(page);
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.letter-snake')");
    assert.deepEqual([await cells(page), await built(page), await line(page)], [first, "про", 3]);
    await page.reload();
    await page.waitFor("document.querySelector('.letter-snake')");
    assert.deepEqual(await cells(page), first);
});

test("a word drawn just before another screen opens is answered", async t => {
    const page = await app(t), { trail } = await way(page);
    await page.eval(`void new MutationObserver((_, o) => {
        if (!document.querySelector(".letter-snake.done")) return;
        o.disconnect();
        document.querySelector('[data-act="search"]').click();
    }).observe(document.querySelector(".letter-snake"), { attributes: true })`);
    await page.draw(trail.map(cell));
    await page.waitFor("!document.querySelector('.letter-snake')");
    await page.waitFor(`import('./v226/repo.js').then(R => R.answerOf(R.current()) === ${KNOWN})`);
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.verdict.right') && document.querySelector('.mark.on')");
});

test("a whole line is held for a while, and «Не помню» pressed meanwhile opens the card with its answer", async t => {
    for (const act of [null, "giveup"]) {
        const page = await app(t), { trail } = await way(page);
        await page.eval(`window.waits = [], (set => { window.setTimeout = (run, ms, ...rest) => { window.waits.push(ms); return set(run, ms, ...rest); }; })(window.setTimeout),
            void new MutationObserver((_, o) => {
                if (!document.querySelector(".letter-snake.done")) return;
                o.disconnect();
                ${act ? `document.querySelector('[data-act="${act}"]').click();` : ""}
            }).observe(document.querySelector(".letter-snake"), { attributes: true })`);
        await page.draw(trail.map(cell));
        await page.waitFor("document.querySelector('.verdict.right') && document.querySelector('.mark.on')");
        assert.equal(await answer(page), KNOWN, String(act));
        assert.equal(await page.eval("import('./v226/repo.js').then(R => R.current().key)"), WORD, String(act));
        assert.ok(await page.eval("window.waits.includes(800)"));
    }
});

// Runs in the page at the moment the word is whole and still green.
const inGreen = (page, run) => page.eval(`void new MutationObserver((_, o) => {
    if (!document.querySelector(".letter-snake.done")) return;
    o.disconnect();
    ${run}
}).observe(document.querySelector(".letter-snake"), { attributes: true })`);
const state = page => page.eval(`import('./v226/repo.js').then(async R => {
    const { prefs } = await import('./v226/store.js');
    return { key: R.current().key, turned: prefs.cardCount, answer: R.answerOf(R.word("${WORD}")), known: (await import('./v226/telemetry.js')).state.counts.answers?.know ?? 0 };
})`);

test("«Дальше» and Enter while the word is green keep one answer and go on, a double tap no further", async t => {
    const click = `document.querySelector('[data-act="next"]').click();`;
    const enter = `document.activeElement.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true, cancelable: true }));`;
    for (const act of [click, enter]) {
        const page = await app(t), { trail } = await way(page), before = await state(page);
        await inGreen(page, act + act);
        await page.draw(trail.map(cell));
        await page.waitFor(`import('./v226/repo.js').then(R => R.current().key !== "${WORD}")`);
        const after = await state(page);
        assert.deepEqual([after.turned, after.answer], [before.turned + 1, KNOWN], act);
        // The time of the green goes by and brings nothing.
        assert.ok(await page.stays(`import('./v226/repo.js').then(R => R.current().key === ${JSON.stringify(after.key)} && !document.querySelector(".verdict"))`, 1200));
        const later = await state(page);
        assert.deepEqual(later, after);
        assert.equal(later.known - before.known, 1);
        await page.tap('[data-act="prev"]');
        await page.waitFor("document.querySelector('.mark.on')");
        assert.equal((await state(page)).key, WORD);
        assert.deepEqual(page.errors, []);
    }
});

test("after a near miss «Дальше» in the green opens the card, which waits to be graded", async t => {
    const page = await app(t), { trail, wrong } = await way(page);
    const k = trail.findIndex(c => wrong(c) !== undefined);
    await page.draw([...trail.slice(0, k + 1), wrong(trail[k])].map(cell));
    await page.waitFor("document.querySelector('.letter-tile.tried')");
    await inGreen(page, `document.querySelector('[data-act="next"]').click(); document.querySelector('[data-act="next"]').click();`);
    await page.draw(trail.slice(k).map(cell));
    await page.waitFor("document.querySelector('.verdict.near')");
    assert.deepEqual([(await state(page)).key, await answer(page)], [WORD, null]);
});

test("the arrow to the word before in the green keeps the answer, and with no word before opens the card", async t => {
    const page = await app(t), { trail } = await way(page);
    await inGreen(page, `document.querySelector('[data-act="prev"]').click();`);
    await page.draw(trail.map(cell));
    await page.waitFor("document.querySelector('.verdict.right') && document.querySelector('.mark.on')");
    assert.deepEqual([(await state(page)).key, await answer(page)], [WORD, KNOWN]);
});

test("the keyboard draws by letters, and by the arrows and Enter", async t => {
    const page = await app(t), { trail } = await way(page);
    const press = async (key, text) => {
        for (const type of ["keyDown", "keyUp"]) await page.send("Input.dispatchKeyEvent", { type, key, text: type === "keyDown" ? text : undefined });
    };
    for (const letter of "пр") await press(letter, letter);
    await page.waitFor("document.querySelector('.built > span').textContent === 'пр'");
    await page.eval(`document.querySelector('.letter-snake [tabindex="0"]').focus()`);
    const cols = await page.eval("Number(document.querySelector('.letter-snake').style.getPropertyValue('--cols'))");
    const focus = () => page.eval("Number(document.activeElement.dataset.arg)");
    const at = await focus(), by = trail[2] - at;
    await press({ [-1]: "ArrowLeft", 1: "ArrowRight", [cols]: "ArrowDown", [-cols]: "ArrowUp" }[by]);
    assert.equal(await focus(), trail[2]);
    await page.enter();
    await page.waitFor("document.querySelector('.built > span').textContent === 'про'");
    assert.equal(await focus(), trail[2], "the focus stays");
    assert.equal(await page.eval("document.activeElement.getAttribute('aria-pressed')"), "true");
    for (const letter of "будити") await press(letter, letter);
    await page.waitFor("document.querySelector('.verdict.right')");
    assert.equal(await answer(page), KNOWN);
});

test("a letter typed before the word is finished by Enter takes nothing more", async t => {
    const word = "експлодирати";
    let page, trail, all, last;
    // Three rows lay it in pieces, cut anew at every showing.
    for (let cardCount = 0; cardCount < 12; cardCount++) {
        page = await app(t, { currentKey: word, cardCount }, [568, 320]);
        ({ trail, all } = await way(page, word));
        last = trail.at(-1);
        if ([...all[last]].length > 1) break;
        await page.close();
    }
    assert.ok([...all[last]].length > 1, "its last cell waits for a second letter");
    await page.draw(trail.slice(0, -1).map(cell));
    await page.waitFor(`document.querySelector('.built > span').textContent === ${JSON.stringify(word.slice(0, -all[last].length))}`);
    await page.eval(`document.querySelector(${JSON.stringify(cell(last))}).focus()`);
    const text = all[last][0];
    for (const type of ["keyDown", "keyUp"]) await page.send("Input.dispatchKeyEvent", { type, key: text, text: type === "keyDown" ? text : undefined });
    await page.enter();
    // The card opens later than the letter would have been looked for.
    await page.waitFor("document.querySelector('.verdict.right')");
    assert.equal(await answer(page), KNOWN);
    assert.deepEqual(page.errors, []);
});

test("a phrase lies in the field with its spaces, drawn by the line and by the keyboard", async t => {
    const page = await app(t);
    const phrases = await page.eval("import('./v226/repo.js').then(R => R.words.filter(w => w.pos === 'phrase' && /^[^ ]+ [^ ]+$/.test(w.cyr) && !/[,.!?…]/.test(w.cyr) && w.cyr.length < 12).slice(0, 2).map(w => w.cyr))");
    // A card answered once would come back answered.
    for (const [i, phrase] of phrases.entries()) {
        const keyboard = i === 1;
        await page.eval(`import('./v226/repo.js').then(async R => (await import('./v226/store.js')).setPrefs({ cardCount: ${keyboard ? 9 : 8}, currentKey: R.words.find(w => w.cyr === ${JSON.stringify(phrase)}).key }))`);
        await page.waitFor("[...document.querySelectorAll('.letter-snake .letter-tile')].some(e => e.textContent === ' ') && document.querySelector('.built > span').textContent === ''");
        const { trail, all } = await way(page, phrase.toLowerCase()), space = trail.find(c => all[c] === " ");
        assert.equal(all.filter(x => x === " ").length, 1, "a space is never a wrong cell");
        assert.equal(await page.eval(`document.querySelector(${JSON.stringify(cell(space))}).ariaLabel`), "Пробел");
        const box = await page.eval(`(() => { const r = document.querySelector(${JSON.stringify(cell(space) + " .open-box")}).getBoundingClientRect(); return [r.width, r.height]; })()`);
        assert.ok(box[0] >= 10 && box[1] >= 4, `the space is seen: ${box}`);
        if (keyboard) {
            await page.eval("document.activeElement.blur()");
            for (const x of phrase.toLowerCase()) for (const type of ["keyDown", "keyUp"]) await page.send("Input.dispatchKeyEvent", { type, key: x, text: type === "keyDown" ? x : undefined });
        } else await page.draw(trail.map(cell));
        await page.waitFor("document.querySelector('.verdict.right')");
    }
    assert.deepEqual(page.errors, []);
});

test("the ways that are on come in turn, and a card keeps its way", async t => {
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ currentKey: WORD, cardMode: 1, categories: ["L3"] }) } });
    t.after(() => page.close());
    await page.open(server.url);
    await openSettings(page, "learning");
    const plates = () => page.eval("[...document.querySelectorAll('[data-act=answering]')].map(e => e.ariaPressed)");
    assert.deepEqual(await plates(), ["true", "false", "false", "false"]);
    assert.equal(await page.eval("document.querySelector('[data-act=answering]').ariaDisabled"), "true");
    await page.eval("document.querySelector('[data-act=answering]').click()");
    assert.deepEqual(await plates(), ["true", "false", "false", "false"], "the last one stays on");
    await page.tap('[data-act="answering"]', "Буквами");
    await page.tap('[data-act="answering"]', "Змейкой");
    assert.deepEqual(await plates(), ["true", "true", "true", "false"]);
    assert.match(await page.eval("document.body.innerText"), /по очереди/);
    const how = () => page.eval("document.querySelector('.letter-snake') ? 'snake' : document.querySelector('.letter-tiles') ? 'tiles' : 'buttons'");
    const show = async n => {
        await page.eval(`import('./v226/store.js').then(S => S.setPrefs({ cardCount: ${n}, currentKey: ${JSON.stringify(WORD)} }))`);
        await page.waitFor("document.querySelector('.reveal, .letter-tiles, .letter-snake')");
    };
    await settingsBack(page);
    await page.tap('[data-act="back"]');
    const seen = [];
    for (const n of [21, 22, 23, 24, 25, 26]) {
        await show(n);
        seen.push(await how());
    }
    assert.equal(new Set(seen.slice(0, 3)).size, 3, String(seen));
    assert.equal(new Set(seen.slice(3)).size, 3, String(seen));
    await page.open(server.url);
    await page.waitFor("document.querySelector('.reveal, .letter-tiles, .letter-snake')");
    assert.equal(await how(), seen[5], "a reload keeps the way");
    assert.deepEqual(page.errors, []);
});

test("the setting is one of four, and a word of three letters gets the tiles", async t => {
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ currentKey: WORD, cardMode: 1, categories: ["L3"], answerWays: "tiles" }) } });
    t.after(() => page.close());
    await page.open(server.url);
    await page.waitFor("document.querySelector('.letter-tiles')");
    await openSettings(page, "learning");
    assert.equal(await page.eval("document.querySelectorAll('[data-act=answering]').length"), 4);
    await page.tap('[data-act="answering"]', "Змейкой");
    await page.tap('[data-act="answering"]', "Буквами");
    assert.equal(await page.eval("document.querySelector('[data-act=answering].on').textContent"), "Змейкой из букв");
    await settingsBack(page);
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.letter-snake')");
    assert.equal(await has(page, ".letter-tiles"), false);
    const short = await page.eval("Promise.all([import('./v226/repo.js'), import('./v226/typed-answer.js')]).then(([R, T]) => R.words.find(w => w.cyr.length === 3 && T.typeable(w.cyr, w.pos, 'sr')).key)");
    await page.eval(`import('./v226/store.js').then(S => S.setPrefs({ currentKey: ${JSON.stringify(short)} }))`);
    await page.waitFor("document.querySelector('.letter-tiles')");
});

test("the field is in sight whole on a small phone, in large letters, lying down and on a tablet", async t => {
    for (const [size, prefs] of [[[320, 568], {}], [[360, 640], {}], [[390, 844], {}], [[390, 844], { wordSize: 72 }], [[1024, 768], { theme: 1 }], [[740, 360], {}], [[568, 320], {}]]) {
        const page = await app(t, prefs, size), what = `${size} ${JSON.stringify(prefs)}`;
        const boxes = await page.eval(`[...document.querySelectorAll('.letter-snake .letter-tile')].map(e => {
            const r = e.getBoundingClientRect(); return { w: r.width, h: r.height, left: r.left, right: r.right, top: r.top, bottom: r.bottom, cut: e.scrollWidth > e.clientWidth }; })`);
        for (const b of boxes) {
            assert.ok(b.w >= 40 && Math.abs(b.w - b.h) < 1, `${what}: ${b.w}x${b.h}`);
            // Clear of the edges, where a phone takes a drag for the way back.
            assert.ok(b.left >= 24 && b.right <= size[0] - 14 && b.top >= 0 && b.bottom <= size[1], `${what}: ${JSON.stringify(b)}`);
            assert.equal(b.cut, false, what);
        }
        const shown = await page.eval(`['.card-scroll', '.built', '.meanings', '.next'].map(s => {
            const r = document.querySelector(s).getBoundingClientRect(); return [r.top, r.bottom]; })`);
        for (const [top, bottom] of shown.slice(1, 3)) assert.ok(top >= shown[0][0] && bottom <= shown[0][1], `${what}: ${JSON.stringify(shown)}`);
        assert.ok(shown[3][1] <= size[1], `${what}: «Дальше»`);
        await page.close();
    }
});
