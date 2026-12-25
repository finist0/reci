// How the card fits small and ordinary phone screens, and where its star and flag sit.
// A larger text setting in a browser leaves fewer CSS pixels on the screen, so a small viewport
// stands for it too.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { openSettings } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, width, height) {
    const page = await launch();
    t.after(() => page.close());
    await page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 2, mobile: true });
    await page.open(server.url);
    await page.waitFor("document.fonts.ready.then(() => true)");
    return page;
}

async function articles(page) {
    await page.eval("import('./v224/repo.js').then(R => R.setCategories(['X:compare']))");
    await page.waitFor("document.querySelector('.mark[data-brief]')");
}

const currentKey = page => page.eval("import('./v224/repo.js').then(R => R.current()?.key)");

const rect = (page, sel) => page.eval(`(() => {
    const r = document.querySelector(${JSON.stringify(sel)}).getBoundingClientRect();
    return { left: r.left, right: r.right, top: r.top, bottom: r.bottom };
})()`);

const shown = (page, sel) => page.eval(`(() => {
    const e = document.querySelector(${JSON.stringify(sel)});
    return !!e && e.getClientRects().length > 0;
})()`);

// Inside the visible part of the card, not scrolled out of it.
const inCard = async (page, sel) => {
    const [c, r] = [await rect(page, ".card-wrap"), await rect(page, sel)];
    return r.top >= c.top - 1 && r.bottom <= c.bottom + 1;
};

const sameRow = (a, b) => a.top < b.bottom && b.top < a.bottom;

test("a small screen with large text keeps the top bar icons and the level title", async t => {
    // 360 CSS pixels with the text at 130%.
    const page = await app(t, 277, 492);
    const width = await page.eval("innerWidth");
    for (const act of ["search", "ref", "settings"]) {
        assert.ok((await rect(page, `[data-act="${act}"]`)).right <= width, `${act} sticks out of the screen`);
    }
    assert.equal(await shown(page, ".deck-count"), false);
    assert.equal(await page.eval("(e => e.scrollWidth <= e.clientWidth)(document.querySelector('.deck-title'))"), true);
    await openSettings(page);
    assert.ok(await shown(page, ".screen.settings"));
});

test("a short screen puts the answers and the arrows in one row", async t => {
    const page = await app(t, 320, 568);
    const know = await rect(page, ".mark[data-long]");
    assert.ok(sameRow(know, await rect(page, '[data-act="next"]')));
    assert.ok(sameRow(know, await rect(page, '[data-act="prev"]')));
    assert.equal(await shown(page, ".next-label"), false);
    assert.equal(await page.eval(`document.querySelector('[data-act="next"]').getAttribute("aria-label")`), "Дальше");
    const first = await currentKey(page);
    await page.tap('[data-act="next"]');
    assert.notEqual(await currentKey(page), first);
});

test("article buttons take short labels when the full ones do not fit", async t => {
    const page = await app(t, 320, 568);
    await articles(page);
    const labels = await page.eval(`[...document.querySelectorAll(".mark")].map(e => [e.getAttribute("aria-label"), getComputedStyle(e, "::after").content])`);
    assert.deepEqual(labels, [["Перечитать позже", '"Позже"'], ["Не показывать", '"Скрыть"']]);
    assert.equal(await shown(page, ".mark-text"), false);
    const first = await currentKey(page);
    await page.tap(".mark", "Не показывать");
    await page.tap('[data-act="next"]');
    assert.notEqual(await currentKey(page), first);
});

test("an ordinary screen keeps two rows, the count and the full labels", async t => {
    const page = await app(t, 390, 844);
    assert.ok(await shown(page, ".next-label"));
    assert.ok(!sameRow(await rect(page, ".mark"), await rect(page, '[data-act="next"]')));
    assert.ok(await shown(page, ".deck-count"));
    await articles(page);
    assert.deepEqual(await page.eval(`[...document.querySelectorAll(".mark")].map(e => e.innerText.trim())`),
        ["Перечитать позже", "Не показывать"]);
});

test("a long card shows the flag only at its end, and the star scrolls away", async t => {
    const page = await app(t, 320, 568);
    assert.ok(await inCard(page, ".star"));
    assert.equal(await inCard(page, '[data-act="report"]'), false);
    assert.equal(await inCard(page, '[data-act="schools"]'), false);
    assert.ok(await page.eval("document.querySelector('.card-wrap').classList.contains('more')"), "no fade over the cut text");
    await page.eval("(e => { e.scrollTop = e.scrollHeight; })(document.querySelector('.card-scroll'))");
    await page.waitFor("!document.querySelector('.card-wrap').classList.contains('more')");
    assert.ok(await inCard(page, '[data-act="report"]'));
    assert.equal(await inCard(page, ".star"), false);
    await page.tap('[data-act="report"]');
    assert.ok(await shown(page, ".dialog.form"));
});

test("a long card is not styled as the More button of the search", async t => {
    const page = await app(t, 320, 568);
    const style = () => page.eval(`(s => [s.display, s.color, s.fontWeight, s.margin, s.padding])(getComputedStyle(document.querySelector('.card-wrap')))`);
    assert.ok(await page.eval("document.querySelector('.card-wrap').classList.contains('more')"));
    const long = await style();
    await page.eval("(e => { e.scrollTop = e.scrollHeight; })(document.querySelector('.card-scroll'))");
    await page.waitFor("!document.querySelector('.card-wrap').classList.contains('more')");
    assert.deepEqual(long, await style());
});

test("a short card keeps the flag and the school button in its bottom corner", async t => {
    const page = await app(t, 390, 1600);
    const [card, flag] = [await rect(page, ".card-wrap"), await rect(page, '[data-act="report"]')];
    assert.ok(card.bottom - flag.bottom < 16 && card.right - flag.right < 16, "the flag is not in the corner");
    assert.ok(await inCard(page, '[data-act="schools"]'));
    assert.equal(await page.eval("document.querySelector('.card-wrap').classList.contains('more')"), false);
});

for (const [width, height] of [[320, 568], [280, 600]]) {
    test(`at ${width}px the search field ends inside the screen, with its margin`, async t => {
        const page = await app(t, width, height);
        await page.tap('[data-act="search"]');
        await page.waitFor("document.activeElement?.dataset?.input === 'search'");
        const field = await rect(page, ".searchbar .field");
        const back = await rect(page, ".searchbar .round");
        assert.equal(field.right, width - 14, `the field ends at ${field.right}`);
        assert.ok(field.left > back.right, "the field keeps clear of the back button");
        assert.ok(await page.eval("document.documentElement.scrollWidth <= innerWidth"), "the page does not scroll sideways");
    });
}

// After a long gender mark the chip of the forms goes to the next line whole, on the phone of the
// report and on a narrow screen with large text, as in CardLayoutTest.kt.
for (const [width, height] of [[411, 891], [277, 492]]) {
    for (const word of ["хлад", "злоупотреба"]) {
        test(`at ${width}px the chip of the forms after the gender mark of ${word} keeps to one line`, async t => {
            const page = await app(t, width, height);
            await page.tap('[data-act="search"]');
            await page.type(word);
            await page.eval(`[...document.querySelectorAll(".row-word")].find(e => e.textContent.replace(/\\p{M}/gu, "") === ${JSON.stringify(word)}).click()`);
            await page.waitFor("document.querySelector('.forms-link')");
            const [chip, gram] = [await rect(page, ".forms-link"), await rect(page, ".gram")];
            assert.ok(chip.right - chip.left > chip.bottom - chip.top && chip.right <= gram.right + 1, `a squeezed chip: ${JSON.stringify(chip)}`);
            const lines = await page.eval(`(r => (r.selectNodeContents(document.querySelector(".forms-link")), new Set([...r.getClientRects()].map(b => Math.round(b.top))).size))(document.createRange())`);
            assert.equal(lines, 1, "the chip breaks");
        });
    }
}

// The speaker of the word keeps to the top of the grammar beside it, right under the word:
// centred on the grammar and the forms of захваљивати, several lines on a narrow screen, it
// stood far below the word it says.
test("the speaker of the word keeps to the top of its grammar", async t => {
    const page = await app(t, 277, 600);
    await page.tap('[data-act="search"]');
    await page.type("захваљивати");
    await page.tap(".row-word", "захваљивати");
    await page.waitFor("document.querySelector('.gramrow .speak')");
    const [speaker, grammar] = [await rect(page, ".gramrow .speak"), await rect(page, ".gramrow > div")];
    assert.ok(grammar.bottom - grammar.top > speaker.bottom - speaker.top + 8, `the grammar is no taller than the speaker: ${JSON.stringify(grammar)}`);
    assert.ok(Math.abs(speaker.top - grammar.top) <= 1, `the speaker ${JSON.stringify(speaker)}, the grammar ${JSON.stringify(grammar)}`);
});
