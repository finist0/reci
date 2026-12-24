// "Размер шрифта" scales the whole text of a card by size / 42 (tests/font-size.json,
// web/tests/font-size.test.mjs), and the headword keeps the size of the setting itself; the rest
// of the app keeps its sizes. Each text is measured as the browser lays it out. A larger text
// setting or a zoom of the browser leaves fewer CSS pixels on the screen, so a narrow viewport
// stands for them, as in layout.test.mjs.
// Usage: node --test web/tests/ui/font-size.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { openSettings } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";
import { DONT_KNOW, KNOWN } from "../../v218/store.js";

const fixture = JSON.parse(readFileSync(new URL("../../../tests/font-size.json", import.meta.url), "utf-8"));
const scale = size => Math.min(Math.max(size, fixture.min), fixture.max) / fixture.default;

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, width = 390, height = 844) {
    const page = await launch();
    t.after(() => page.close());
    await page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 2, mobile: true });
    await page.open(server.url);
    await page.waitFor("document.fonts.ready.then(() => !!document.querySelector('.card-body'))");
    return page;
}

async function setSize(page, size) {
    await page.eval(`import('./v218/store.js').then(S => S.setPref("wordSize", ${size}))`);
    await page.waitFor(`document.documentElement.style.getPropertyValue('--word-size') === '${size}px'`);
}

// Every element of the card body (of `root`) with text of its own: what it says, its classes, its
// font size and line height in CSS pixels, and whether it is the headword or the stage line.
const texts = (page, root = ".card-body") => page.eval(`[...document.querySelectorAll(${JSON.stringify(root + " *")})]
    .filter(e => [...e.childNodes].some(n => n.nodeType === 3 && n.textContent.trim()))
    .map(e => {
        const s = getComputedStyle(e);
        return { text: e.textContent.trim().slice(0, 30), cls: e.getAttribute("class") ?? e.tagName, size: parseFloat(s.fontSize),
            line: s.lineHeight === "normal" ? null : parseFloat(s.lineHeight),
            head: !!e.closest(".headword"), stage: !!e.closest(".stage"), fills: e.matches(".headword") && ${fills}(e) };
    })`);

// Whether the widest word of a headword takes its line but for the margin of head_room, measured
// in its font: what a headword shrunk for that word to fit comes to (tests/font-size.json, head).
const fills = `(e => {
    const s = getComputedStyle(e), c = document.createElement("canvas").getContext("2d");
    c.font = s.fontStyle + " " + s.fontWeight + " " + s.fontSize + " " + s.fontFamily;
    const widest = Math.max(...e.textContent.trim().split(/\\s+/).map(w => c.measureText(w).width));
    const room = e.clientWidth - parseFloat(s.paddingLeft) - parseFloat(s.paddingRight);
    return widest <= room && widest >= room * 0.95;
})`;

const near = (actual, expected, why) => assert.ok(Math.abs(actual - expected) <= 0.02 + expected * 0.001, `${why}: ${actual}, not ${expected}`);

// Every text of the card but the headword is its size at the default times the factor; the
// headword is the size of the setting, or smaller with its widest word taking its whole line; the
// stage line over the card keeps its size.
function assertScaled(base, now, size, where) {
    const k = scale(size);
    assert.deepEqual(now.map(e => e.text), base.map(e => e.text), `${where}: the texts`);
    assert.ok(base.length >= 8, `${where}: too few texts: ${base.length}`);
    for (const [i, was] of base.entries()) {
        const is = now[i], what = `${where}, «${was.text}» (${was.cls}) at ${size}`;
        if (was.head && is.fills && is.size < size) assert.ok(is.size >= size * fixture.head_shrink - 0.02, what);
        else if (was.head) near(is.size, size, what);
        else if (was.stage) near(is.size, was.size, what);
        else {
            near(is.size, was.size * k, what);
            if (was.line !== null) near(is.line, was.line * k, `${what}, its line`);
        }
    }
}

// The card of a word opened from the search, as a user finds it.
async function openFromSearch(page, word) {
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    await page.type(word);
    await page.waitFor(`[...document.querySelectorAll('.hits .row-word')].some(e => e.textContent === ${JSON.stringify(word)})`);
    await page.tap(".hits .row", word);
    await page.waitFor("document.querySelector('.screen.detail .card-body .headword')");
}

test("every text of the card but the headword follows the size", async t => {
    const page = await app(t);
    const base = await texts(page);
    for (const size of [fixture.min, 35, 56, fixture.max]) {
        await setSize(page, size);
        assertScaled(base, await texts(page), size, "the card");
    }
    // Back at the default the card is as it was.
    await setSize(page, fixture.default);
    assert.deepEqual(await texts(page), base);
});

test("at the default size the card keeps the sizes it had", async t => {
    const page = await app(t);
    await openFromSearch(page, "кућа");
    const sizes = await page.eval(`(() => {
        const size = sel => parseFloat(getComputedStyle(document.querySelector(".screen.detail " + sel)).fontSize);
        const box = sel => document.querySelector(".screen.detail " + sel).getBoundingClientRect().width;
        return { head: size(".headword"), meaning: size(".meaning"), example: size(".sr-text"), tr: size(".ru"), gram: size(".gram"),
            forms: size(".forms"), note: size(".bullet"), chip: size(".wchip"), label: size(".label"), speak: box(".speak"), say: box(".say-ex"), num: box(".num") };
    })()`);
    assert.deepEqual(sizes, { head: 42, meaning: 19, example: 17, tr: 14, gram: 14, forms: 14, note: 15, chip: 15, label: 11, speak: 38, say: 30, num: 22 });
    assert.equal(await page.eval("getComputedStyle(document.documentElement).getPropertyValue('--card-scale').trim()"), "1");
});

test("the meaning, an example, a note and the grammar grow on the screen, the headword keeps its size", async t => {
    const page = await app(t);
    await openFromSearch(page, "кућа");
    const boxes = () => page.eval(`(() => {
        const h = sel => document.querySelector(".screen.detail " + sel).getBoundingClientRect().height;
        const lines = sel => { const e = document.querySelector(".screen.detail " + sel); return Math.round(h(sel) / parseFloat(getComputedStyle(e).lineHeight)); };
        return { head: parseFloat(getComputedStyle(document.querySelector(".screen.detail .headword")).fontSize),
            meaning: [h(".meaning > span:last-child"), lines(".meaning > span:last-child")], example: [h(".sr-text"), lines(".sr-text")],
            tr: [h(".ru"), lines(".ru")], note: [h(".bullet"), lines(".bullet")], gram: [h(".gram > span"), 1], forms: [h(".forms"), 1],
            speak: document.querySelector(".screen.detail .speak").getBoundingClientRect().width,
            say: document.querySelector(".screen.detail .say-ex").getBoundingClientRect().width };
    })()`);
    const before = await boxes();
    await setSize(page, fixture.max);
    const after = await boxes();
    const k = scale(fixture.max);
    assert.equal(after.head, fixture.max);
    for (const part of ["meaning", "example", "tr", "note", "gram", "forms"]) {
        const [[h1, l1], [h2, l2]] = [before[part], after[part]];
        assert.ok(h2 >= h1 / l1 * l2 * k * 0.95, `${part}: ${h1} (${l1} lines) to ${h2} (${l2} lines)`);
    }
    near(after.speak, 38 * k, "the speaker of the word");
    near(after.say, 30 * k, "the speaker of an example");
    // The rest of the app keeps its sizes: the header of the card's screen and its answers.
    const rest = await page.eval(`[document.querySelector(".screen.detail .head .round"), document.querySelector(".screen.detail .mark")]
        .map(e => [e.getBoundingClientRect().height, getComputedStyle(e).fontSize])`);
    await setSize(page, fixture.default);
    assert.deepEqual(await page.eval(`[document.querySelector(".screen.detail .head .round"), document.querySelector(".screen.detail .mark")]
        .map(e => [e.getBoundingClientRect().height, getComputedStyle(e).fontSize])`), rest);
});

test("a card opened from the search follows the size", async t => {
    const page = await app(t);
    await setSize(page, fixture.max);
    await openFromSearch(page, "кућа");
    const now = await texts(page, ".screen.detail .card-body");
    await setSize(page, fixture.default);
    const base = await texts(page, ".screen.detail .card-body");
    assertScaled(base, now, fixture.max, "the card from the search");
});

test("a comparison shown as a card follows the size, its title too", async t => {
    const page = await app(t);
    await page.eval("import('./v218/repo.js').then(R => R.setCategories(['X:compare']))");
    await page.waitFor("document.querySelector('.card-body .article-title')");
    const base = await texts(page);
    await setSize(page, fixture.max);
    assertScaled(base, await texts(page), fixture.max, "the comparison");
});

test("the slider changes the card's factor as it moves", async t => {
    const page = await app(t);
    await openSettings(page, "learning");
    await page.eval(`(() => {
        const s = document.querySelector('[data-input="wordsize"]');
        s.value = 63;
        s.dispatchEvent(new Event("input", { bubbles: true }));
    })()`);
    assert.equal(await page.eval("document.documentElement.style.getPropertyValue('--card-scale')"), "1.5");
    assert.deepEqual(await page.eval(`(s => [s.min, s.max])(document.querySelector('[data-input="wordsize"]'))`), [String(fixture.min), String(fixture.max)]);
    // The settings themselves keep their sizes.
    assert.equal(await page.eval("getComputedStyle(document.querySelector('.setting-title')).fontSize"), "16px");
});

// The texts of a card as laid out, line by line: no two run over each other (a pixel of their
// edges aside), none sticks out of the card sideways, and the card scrolls rather than grows.
const LAYOUT = `(() => {
    const body = document.querySelector(".card-body"), scroll = body.closest(".card-scroll");
    const b = body.getBoundingClientRect(), s = scroll.getBoundingClientRect();
    const walker = document.createTreeWalker(body, NodeFilter.SHOW_TEXT);
    const lines = [];
    let node = 0;
    for (let n; (n = walker.nextNode());) {
        if (!n.textContent.trim()) continue;
        node++;
        const r = document.createRange();
        r.selectNodeContents(n);
        for (const q of r.getClientRects()) {
            if (q.width > 0.5 && q.height > 0.5) lines.push({ node, text: n.textContent.trim().slice(0, 20), l: q.left, r: q.right, t: q.top, b: q.bottom });
        }
    }
    const out = [];
    for (const q of lines) if (q.l < s.left - 1 || q.r > s.right + 1) out.push("«" + q.text + "» sticks out: " + q.l + ".." + q.r + " of " + s.left + ".." + s.right);
    // The boxes of the letters of two lines of a paragraph may touch where its line height is
    // less than the height of the font: over each other means by more than a third of a line.
    for (let i = 0; i < lines.length; i++) for (let j = i + 1; j < lines.length; j++) {
        const [p, q] = [lines[i], lines[j]];
        if (p.node === q.node) continue;
        const w = Math.min(p.r, q.r) - Math.max(p.l, q.l), h = Math.min(p.b, q.b) - Math.max(p.t, q.t);
        if (w > 1 && h > Math.min(p.b - p.t, q.b - q.t) / 3) out.push("«" + p.text + "» over «" + q.text + "»");
    }
    const overflow = [...body.querySelectorAll("*")].filter(e => e.scrollWidth > e.clientWidth + 1 && getComputedStyle(e).overflowX !== "visible")
        .map(e => "cut: " + (e.getAttribute("class") ?? e.tagName));
    return { lines: lines.length, out: out.concat(overflow), sideways: scroll.scrollWidth > scroll.clientWidth + 1,
        scrolls: scroll.scrollHeight > scroll.clientHeight + 1, card: s.height, body: b.height };
})()`;

for (const [width, height] of [[320, 568], [277, 492], [240, 427]]) {
    test(`at ${width}px the largest size lays the card out: nothing cut or over another, and it scrolls`, async t => {
        const page = await app(t, width, height);
        await setSize(page, fixture.max);
        for (let i = 0; i < 4; i++) {
            const r = await page.eval(LAYOUT);
            const where = `${width}x${height}, card ${i}`;
            assert.ok(r.lines > 10, `${where}: ${JSON.stringify(r)}`);
            assert.deepEqual(r.out, [], where);
            assert.equal(r.sideways, false, `${where}: the card scrolls sideways`);
            // Its end scrolls into view: the flag of the card. Scrolled at each look, as the card is
            // drawn anew once the lookup of its words is in.
            await page.waitFor(`(f => { const s = document.querySelector('.card-scroll'); s.scrollTop = s.scrollHeight;
                const r = f.getBoundingClientRect(), c = document.querySelector('.card-wrap').getBoundingClientRect();
                return r.bottom <= c.bottom + 1 && r.top >= c.top - 1; })(document.querySelector('[data-act="report"]'))`);
            const id = await page.eval("document.querySelector('.card-scroll').dataset.scroll");
            await page.tap('[data-act="next"]');
            await page.waitFor(`document.querySelector('.card-scroll')?.dataset.scroll !== ${JSON.stringify(id)}`);
        }
    });
}

for (const word of ["кућа", "захваљивати", "човек"]) {
    test(`the card of ${word}, with all its parts, lays out at the largest size on a narrow phone`, async t => {
        const page = await app(t, 277, 492);
        await setSize(page, fixture.max);
        await openFromSearch(page, word);
        const r = await page.eval(LAYOUT.replace('document.querySelector(".card-body")', 'document.querySelector(".screen.detail .card-body")'));
        assert.ok(r.lines > 20, `${word}: ${JSON.stringify(r)}`);
        assert.deepEqual(r.out, [], word);
        assert.equal(r.sideways, false, `${word}: the card scrolls sideways`);
        assert.ok(r.scrolls && r.body > r.card, `${word}: the card does not scroll: ${JSON.stringify(r)}`);
    });
}

// A word too wide for its line at the size makes the headword smaller, so that the word takes the
// line whole rather than leaves its last letters for the next one; a word that fits keeps the size.
test("the headword shrinks so that its widest word fits its line", async t => {
    const page = await app(t);
    await setSize(page, fixture.max);
    await openFromSearch(page, "телефон");
    const head = () => page.eval(`(() => {
        const e = document.querySelector(".screen.detail .headword"), s = getComputedStyle(e);
        return { size: parseFloat(s.fontSize), lines: Math.round(e.getBoundingClientRect().height / parseFloat(s.lineHeight)), fills: ${fills}(e) };
    })()`);
    const long = await head();
    assert.ok(long.size < fixture.max && long.size >= fixture.max * fixture.head_shrink, `size ${long.size}`);
    assert.equal(long.lines, 1);
    assert.ok(long.fills, "the word does not take its line");
    const short = await app(t);
    await setSize(short, fixture.max);
    await openFromSearch(short, "кућа");
    assert.deepEqual(await short.eval(`(() => {
        const e = document.querySelector(".screen.detail .headword"), s = getComputedStyle(e);
        return { size: parseFloat(s.fontSize), fills: ${fills}(e) };
    })()`), { size: fixture.max, fills: false });
});

// The card is drawn with the headword at full size, gets its scroll back, and only then shrinks
// the headword: the text the user reads must not move with it.
test("a scrolled card with a shrunk headword keeps its place when it is drawn anew", async t => {
    const page = await app(t, 390, 568);
    await setSize(page, fixture.max);
    await openFromSearch(page, "телефон");
    const place = () => page.eval(`(() => {
        const s = document.querySelector(".screen.detail .card-scroll"), box = s.getBoundingClientRect();
        const head = s.querySelector(".headword"), flag = s.querySelector('[data-act="report"]');
        return { top: s.scrollTop, flag: flag.getBoundingClientRect().top, more: s.parentElement.classList.contains("more"),
            shrunk: parseFloat(getComputedStyle(head).fontSize) < ${fixture.max}, gone: head.getBoundingClientRect().bottom < box.top };
    })()`);
    for (const where of ["past the headword", "at the end"]) {
        await page.eval(`(() => {
            const s = document.querySelector(".screen.detail .card-scroll");
            s.scrollTop = ${where === "at the end"} ? s.scrollHeight
                : s.scrollTop + s.querySelector(".headword").getBoundingClientRect().bottom - s.getBoundingClientRect().top + 20;
        })()`);
        await page.waitFor(`document.querySelector(".screen.detail .card-wrap").classList.contains("more") === ${where !== "at the end"}`);
        const before = await place();
        assert.ok(before.shrunk && before.gone, `${where}: ${JSON.stringify(before)}`);
        for (const answer of [DONT_KNOW, KNOWN]) {
            await page.eval('document.querySelector(".screen.detail").dataset.old = ""');
            await page.tap(`.mark[data-arg="${answer}"]`);
            await page.waitFor(`!!document.querySelector('.screen.detail:not([data-old]) .mark.on[data-arg="${answer}"]')`);
            const after = await place();
            assert.ok(Math.abs(after.top - before.top) <= 1 && Math.abs(after.flag - before.flag) <= 1 && after.more === before.more,
                `${where}, after the answer ${answer}: ${JSON.stringify(after)}, not ${JSON.stringify(before)}`);
        }
    }
});
