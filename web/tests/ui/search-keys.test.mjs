// The letters of the search a phone keyboard lacks: they slide in from the right and away again,
// the results making room below them, and the search opens as it was left. The counterpart of SearchKeysTest.kt.
// Usage: node --test web/tests/ui/search-keys.test.mjs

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

const toggle = page => page.eval(`(() => { const b = document.querySelector('[data-act="keys"]');
    return b && { label: b.getAttribute("aria-label"), expanded: b.getAttribute("aria-expanded") }; })()`);

// The letters at rest: out at full height, or gone to the right with no height left.
const shown = `(k => getComputedStyle(k).visibility === 'visible' && k.getBoundingClientRect().left === 0
    && k.parentElement.getBoundingClientRect().height === k.scrollHeight)(document.querySelector('[data-keys]'))`;
const hidden = `(k => getComputedStyle(k).visibility === 'hidden'
    && k.parentElement.getBoundingClientRect().height === 0)(document.querySelector('[data-keys]'))`;

// The chips and the icon never move; the first result moves down by the height of the letters.
const layout = `(() => {
    const box = el => { const r = el.getBoundingClientRect(); return [r.left, r.top, r.width, r.height]; };
    return { fixed: [...document.querySelectorAll('.tabs .chip, .keys-toggle')].map(box),
        row: document.querySelector('.row').getBoundingClientRect().top,
        keys: document.querySelector('[data-keys-wrap]').getBoundingClientRect().height };
})()`;

// The first result whole on the screen, and the one a tap on its middle finds.
const firstResultFree = `(() => {
    const row = document.querySelector('.row'), r = row.getBoundingClientRect();
    const keys = document.querySelector('[data-keys-wrap]')?.getBoundingClientRect().bottom ?? 0;
    const list = document.querySelector('[data-scroll=search]').getBoundingClientRect();
    return r.top >= keys && r.top >= list.top && r.bottom <= list.bottom
        && document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2)?.closest('.row') === row;
})()`;

const field = page => page.eval(`(f => ({ value: f.value, at: f.selectionStart, focused: document.activeElement === f }))(document.querySelector('[data-input=search]'))`);

test("the letters slide away to the right and back, the results making room below them", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.type("ку");
    await page.waitFor(shown);
    assert.deepEqual(await toggle(page), { label: "Скрыть буквы", expanded: "true" });
    const out = await page.eval(layout);
    // One row: the Cyrillic one, of the letters typed, whole and no more.
    const rows = await page.eval("[...document.querySelectorAll('[data-keys] .letters')].map(r => [r.dataset.alphabet, r.getBoundingClientRect().height])");
    assert.deepEqual(rows.map(([a]) => a), ["cyr"]);
    assert.ok(out.keys > rows[0][1] && out.keys < 2 * rows[0][1], `the letters take ${out.keys}px, a row ${rows[0][1]}px`);
    assert.ok(await page.eval(firstResultFree), "the first result is clear of the letters");
    await page.eval("document.querySelector('[data-input=search]').setSelectionRange(1, 1)");
    // A press on the icon keeps the focus where it is, so a phone keeps its keyboard up.
    assert.ok(await page.eval(`(() => {
        const ev = new PointerEvent("pointerdown", { bubbles: true, cancelable: true });
        document.querySelector('[data-act="keys"]').dispatchEvent(ev);
        return ev.defaultPrevented;
    })()`));

    // Halfway the results are on their way up; the chips and the icon have not moved. The
    // transitions are stopped at 100ms of their 200ms, then let finish.
    const half = await page.eval(`(() => {
        document.querySelector('[data-act="keys"]').click();
        const moves = document.getAnimations();
        if (!moves.length) return null;
        for (const a of moves) { a.pause(); a.currentTime = 100; }
        const at = ${layout};
        for (const a of moves) a.finish();
        return at;
    })()`);
    assert.ok(half, "the letters move");
    assert.deepEqual(half.fixed, out.fixed);
    assert.ok(half.row < out.row && half.row > out.row - out.keys, `the results glide: ${half.row}`);
    await page.waitFor(hidden);
    const away = await page.eval(layout);
    assert.deepEqual(away.fixed, out.fixed);
    assert.equal(away.row, out.row - out.keys, "the results move up by the height of the letters");
    assert.ok(await page.eval(firstResultFree));
    assert.deepEqual(await toggle(page), { label: "Показать буквы", expanded: "false" });
    assert.deepEqual(await field(page), { value: "ку", at: 1, focused: true });
    assert.ok(await page.eval("document.documentElement.scrollWidth <= innerWidth"), "the hidden letters do not widen the page");
    // Hidden, no letter takes the focus or a tap.
    assert.equal(await page.eval(`[...document.querySelectorAll('.letter')].filter(b => { b.focus(); return document.activeElement === b; }).length`), 0);
    await page.eval("document.querySelector('[data-input=search]').focus()");

    await page.tap('[data-act="keys"]');
    await page.waitFor(shown);
    assert.deepEqual(await page.eval(layout), out);
    assert.deepEqual(await toggle(page), { label: "Скрыть буквы", expanded: "true" });
    await page.eval("document.querySelector('[data-input=search]').setSelectionRange(1, 1)");
    await page.tap('[data-act="letter"][data-arg="ћ"]');
    assert.deepEqual(await field(page), { value: "кћу", at: 2, focused: true });
    assert.deepEqual(page.errors, []);
});

test("the first result opens with the letters out and with them hidden", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.type("кућа");
    await page.waitFor(shown);
    assert.ok(await page.eval(firstResultFree));
    await page.tap(".row");
    await page.waitFor("document.querySelector('.detail')");
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('[data-act=\"keys\"]')");
    await page.tap('[data-act="keys"]');
    await page.waitFor(hidden);
    assert.ok(await page.eval(firstResultFree));
    await page.tap(".row");
    await page.waitFor("document.querySelector('.detail')");
});

// The letters over scrolled results: where they stand, whether they are set off, how many rows lie
// under them, what a tap beside them finds and whether the last row is whole below them.
const over = `(() => {
    const list = document.querySelector('[data-scroll=search]'), wrap = document.querySelector('[data-keys-wrap]');
    const k = wrap.getBoundingClientRect();
    const rows = [...document.querySelectorAll('.row')].map(r => r.getBoundingClientRect());
    const last = rows[rows.length - 1];
    return { top: k.top, height: k.height, line: getComputedStyle(wrap).boxShadow !== "none",
        under: rows.filter(r => r.top < k.bottom - 1 && r.bottom > k.top + 1).length,
        beside: document.elementFromPoint(k.left + 4, k.top + k.height / 2)?.closest('.row') === null,
        last: last.bottom <= list.getBoundingClientRect().bottom + 1 && last.top >= k.bottom };
})()`;

test("the letters stay over the results that scroll under them, and every result can be reached", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.type("к");
    await page.waitFor(`${shown} && document.querySelectorAll('.row').length > 30`);
    const rest = await page.eval(over);
    assert.equal(rest.under, 0, "at the top of the list nothing is under the letters");
    assert.equal(rest.line, false);

    const scroll = to => page.eval(`(l => (l.scrollTop = ${to}))(document.querySelector('[data-scroll=search]'))`);
    await scroll(300);
    await page.waitFor("document.querySelector('[data-scroll=search]').classList.contains('scrolled')");
    const scrolled = await page.eval(over);
    assert.equal(scrolled.top, rest.top, "the letters stay where they were");
    assert.equal(scrolled.height, rest.height);
    assert.ok(scrolled.under > 0, "results pass under the letters");
    assert.ok(scrolled.line, "the letters are set off from them");
    assert.ok(scrolled.beside, "a tap beside the letters finds no result under them");
    await scroll("l.scrollHeight");
    assert.ok((await page.eval(over)).last, "the last result comes out whole below the letters");
    // A letter goes in from over the results, and the new ones start at the top.
    await page.tap('[data-act="letter"][data-arg="ћ"]');
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "кћ");
    assert.equal(await page.eval("document.querySelector('[data-scroll=search]').scrollTop"), 0);

    // Hidden while scrolled, they leave no room and no line behind.
    await page.eval("(i => { i.value = 'к'; i.dispatchEvent(new Event('input', { bubbles: true })); })(document.querySelector('[data-input=search]'))");
    await scroll(300);
    await page.tap('[data-act="keys"]');
    await page.waitFor(hidden);
    assert.equal((await page.eval(over)).line, false);
    assert.deepEqual(page.errors, []);
});

test("a fresh install opens the search both ways, the letters out", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.waitFor(shown);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('[role=radio][aria-checked=true]')].map(c => c.textContent.trim())"), ["sr ⇄ ru"]);
    assert.equal(await page.eval("document.querySelectorAll('[data-keys] .letter').length"), 11);
});

test("the search opens as it was left, after a reload too", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.tap('[data-act="keys"]');
    await page.waitFor(hidden);
    await page.tap('[data-act="back"]');
    await openSearch(page);
    assert.ok(await page.eval(hidden), "hidden on the way back");
    assert.equal((await toggle(page)).label, "Показать буквы");
    await page.reload();
    await openSearch(page);
    assert.ok(await page.eval(hidden), "hidden after a reload");

    await page.tap('[data-act="dir"][data-arg="ru"]');
    assert.equal(await toggle(page), null, "no letters while Russian is looked for");
    assert.equal(await page.eval("document.querySelectorAll('.letter').length"), 0);
    await page.reload();
    await openSearch(page);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('[role=radio][aria-checked=true]')].map(c => c.textContent.trim())"), ["ru → sr"]);
    assert.equal(await page.eval("document.querySelector('[data-input=search]').placeholder"), "слово по-русски");
    // «Перевод»: the Serbian card is found by its translation.
    await page.tap('[data-act="intext"]');
    await page.eval("document.querySelector('[data-input=search]').focus()");
    await page.type("кошка");
    assert.ok((await page.eval("[...document.querySelectorAll('.row-word')].map(e => e.textContent)")).includes("мачка"));

    // Russian in between leaves the letters as they were.
    await page.tap('[data-act="dir"][data-arg=""]');
    assert.ok(await page.eval(hidden));
    await page.tap('[data-act="keys"]');
    await page.waitFor(shown);
    await page.reload();
    await openSearch(page);
    assert.ok(await page.eval(shown), "out again after a reload");
    const saved = JSON.parse(await page.eval("localStorage.getItem('reci.prefs')"));
    assert.equal(saved.searchKeys, true);
    assert.equal(saved.searchDir, "");
});

// The icon: a 44px target whose 36px circle ends 14px from the edge, beside the chips, and the
// one a tap on its middle finds.
const icon = page => page.eval(`(() => {
    const b = document.querySelector('[data-act="keys"]'), r = b.getBoundingClientRect(), s = getComputedStyle(b);
    const chips = document.querySelector('.search-tabs .tabs').getBoundingClientRect();
    return { right: r.right, width: r.width, height: r.height, ring: [s.paddingLeft, s.backgroundClip],
        clear: r.left >= chips.right,
        hit: document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2)?.closest('[data-act="keys"]') === b };
})()`);

async function iconWhole(page, width) {
    assert.deepEqual(await icon(page), { right: width - 10, width: 44, height: 44, ring: ["4px", "content-box"], clear: true, hit: true });
}

test("on a narrow phone the icon stays at the edge and the rows still scroll", async t => {
    const page = await app(t);
    await page.send("Emulation.setDeviceMetricsOverride", { width: 320, height: 640, deviceScaleFactor: 2, mobile: true });
    await openSearch(page);
    await page.waitFor(shown);
    await iconWhole(page, 320);
    await page.tap('[data-act="keys"]');
    await page.waitFor(hidden);
    assert.ok(await page.eval("document.documentElement.scrollWidth <= innerWidth"));
    await page.tap('[data-act="keys"]');
    await page.waitFor(shown);
    const row = "document.querySelector('.letters')";
    assert.ok(await page.eval(`${row}.scrollWidth > ${row}.clientWidth`), "the Cyrillic row is wider than the phone");
    await page.tap('[data-act="letter"][data-arg="џ"]');
    assert.ok(await page.eval(`${row}.scrollLeft > 0`), "the row scrolled to its last letter");
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "џ");
});

// A larger text setting leaves fewer CSS pixels: 246 is a 320px phone with the text at 130%.
for (const width of [280, 246]) {
    test(`at ${width}px the chips scroll and the icon stays whole`, async t => {
        const page = await app(t);
        await page.send("Emulation.setDeviceMetricsOverride", { width, height: 600, deviceScaleFactor: 2, mobile: true });
        await openSearch(page);
        await page.waitFor(shown);
        await iconWhole(page, width);
        assert.ok(await page.eval("document.documentElement.scrollWidth <= innerWidth"), "the page does not scroll sideways");
        // The chips do not fit: the last one is reached by scrolling them, and back.
        const chips = "document.querySelector('.search-tabs .tabs')";
        assert.ok(await page.eval(`${chips}.scrollWidth > ${chips}.clientWidth`), "the chips are wider than their row");
        await page.point('[data-act="dir"][data-arg="ru"]');
        assert.ok(await page.eval(`${chips}.scrollLeft > 0`), "the chips scrolled to the last one");
        await page.tap('[data-act="dir"][data-arg="ru"]');
        assert.deepEqual(await page.eval("[...document.querySelectorAll('[role=radio][aria-checked=true]')].map(c => c.textContent.trim())"), ["ru → sr"]);
        await page.tap('[data-act="dir"][data-arg=""]');
        await iconWhole(page, width);
    });
}

test("from the keyboard the icon keeps the focus and tells whether the letters are out", async t => {
    const page = await app(t);
    await openSearch(page);
    await page.waitFor(shown);
    await page.eval(`(window.keysButton = document.querySelector('[data-act="keys"]')).focus()`);
    await page.enter();
    await page.waitFor(hidden);
    assert.ok(await page.eval("document.activeElement === window.keysButton && window.keysButton.isConnected"), "the focus stays on the icon");
    assert.deepEqual(await toggle(page), { label: "Показать буквы", expanded: "false" });
    await page.enter();
    await page.waitFor(shown);
    assert.ok(await page.eval("document.activeElement === window.keysButton"), "the focus stays on the icon");
    assert.deepEqual(await toggle(page), { label: "Скрыть буквы", expanded: "true" });
    assert.deepEqual(page.errors, []);
});

test("with reduced motion the letters go and come back at once", async t => {
    const page = await app(t);
    await page.send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-reduced-motion", value: "reduce" }] });
    await openSearch(page);
    await page.waitFor(shown);
    for (const state of [hidden, shown]) {
        assert.ok(await page.eval(`(() => {
            document.querySelector('[data-act="keys"]').click();
            return document.getAnimations().length === 0 && ${state};
        })()`));
    }
});

test("a deck learning Russian has a row of its letters, which stays whatever is typed", async t => {
    const search = async storage => {
        const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ uiLang: "ru", ...storage }) } });
        await openSearch(page);
        return page;
    };
    const rows = page => page.eval("[...document.querySelectorAll('[data-keys] .letters')].map(r => r.querySelector('.alphabet').textContent)");
    assert.deepEqual(await rows(await search({ deck: "sr-ru" })), ["ћирилица", "latinica"]);
    const page = await search({ deck: "ru-sr" });
    assert.deepEqual(await rows(page), ["кириллица"]);
    // Latin letters find the Russian word; the row stays, though they are of another alphabet.
    await page.type("jabloko");
    await page.waitFor("[...document.querySelectorAll('.row-word')].some(w => w.textContent.normalize('NFD').replace(/\\p{M}/gu, '') === 'яблоко')");
    assert.deepEqual(await rows(page), ["кириллица"]);
    await page.tap('[data-act="clear"]', "");
    await page.tap('[data-act="letter"][data-arg="я"]');
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "я");
    assert.deepEqual(await rows(page), ["кириллица"]);
    // A Russian query is of the language learned, a Serbian one is not: no letters for it.
    await page.tap('[data-act="dir"][data-arg="sr"]');
    assert.equal(await toggle(page), null);
    assert.deepEqual(page.errors, []);
});

// A phone: a finger, a narrow screen, and a visual viewport the test makes as high as it likes.
async function phone(t, prefs = {}) {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ uiLang: "ru", ...prefs }) } });
    await page.send("Emulation.setDeviceMetricsOverride", { width: 360, height: 740, deviceScaleFactor: 2, mobile: true });
    await page.send("Emulation.setTouchEmulationEnabled", { enabled: true });
    await page.waitFor("matchMedia('(pointer: coarse)').matches");
    await page.eval(`(() => { let high = 740;
        Object.defineProperty(visualViewport, "height", { configurable: true, get: () => high });
        window.viewport = h => { high = h; visualViewport.dispatchEvent(new Event("resize")); };
        viewport(740); })()`);
    return page;
}

const ime = page => page.eval("JSON.parse(localStorage.getItem('reci.prefs')).searchIme");
const focused = "document.activeElement?.dataset?.input === 'search'";

test("the keyboard put away in the search stays away the next time, until it is called again", async t => {
    const page = await phone(t);
    await openSearch(page);
    await page.eval("viewport(420)");
    // Android leaves the focus in the field as the keyboard goes.
    await page.eval("viewport(740)");
    await page.waitFor("JSON.parse(localStorage.getItem('reci.prefs')).searchIme === false");
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.card')");
    await page.tap('[data-act="search"]');
    await page.waitFor("document.querySelector('[data-input=search]')");
    assert.equal(await page.eval(focused), false, "the search opens without the keyboard");
    // A letter goes in and calls no keyboard; the icon does.
    await page.tap('[data-act="letter"][data-arg="ћ"]');
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "ћ");
    assert.equal(await page.eval(focused), false);
    await page.tap('[data-act="keys"]');
    await page.waitFor(focused);
    assert.equal(await ime(page), true);
    await page.tap('[data-act="back"]');
    await openSearch(page);
    assert.deepEqual(page.errors, []);
});

test("a chip or «Ещё» tapped with the keyboard up leaves it up, and it counts as not put away", async t => {
    const page = await phone(t);
    await openSearch(page);
    for (const chip of ['[data-act="dir"][data-arg="ru"]', '[data-act="kind"][data-arg="words"]', '[data-act="intext"]']) {
        await page.eval("viewport(420)");
        await page.tap(chip);
        assert.equal(await page.eval(focused), true, chip);
    }
    // The button for more results goes from the screen at its tap, and the focus with it.
    await page.tap('[data-act="dir"][data-arg=""]');
    await page.tap('[data-act="kind"][data-arg="words"]');
    await page.type("п");
    await page.waitFor("document.querySelector('[data-act=more]')");
    const rows = await page.eval("document.querySelectorAll('.hits .row').length");
    await page.tap('[data-act="more"]');
    await page.waitFor(`document.querySelectorAll('.hits .row').length > ${rows}`);
    assert.equal(await page.eval(focused), true, "more");
    assert.notEqual(await ime(page), false);
    assert.deepEqual(page.errors, []);
});

test("the keyboard gone with the search left for a card is not one put away", async t => {
    const page = await phone(t);
    await openSearch(page);
    await page.eval("viewport(420)");
    await page.type("кућа");
    await page.tap(".row");
    await page.waitFor("document.querySelector('.detail')");
    await page.eval("viewport(740)");
    await page.tap('[data-act="back"]');
    await page.waitFor(focused);
    assert.notEqual(await ime(page), false);
});

test("with a mouse the search takes the focus whatever a phone remembered", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ uiLang: "ru", searchIme: false }) } });
    // Every page of the tests is a phone at first.
    await page.send("Emulation.setDeviceMetricsOverride", { width: 390, height: 844, deviceScaleFactor: 2, mobile: false });
    await page.send("Emulation.setTouchEmulationEnabled", { enabled: false });
    await page.waitFor("!matchMedia('(pointer: coarse)').matches");
    await page.eval(`document.querySelector('[data-act="search"]').click()`);
    await page.waitFor(focused);
    assert.deepEqual(page.errors, []);
});
