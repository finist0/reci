// A tap on a word of the language learned on a card opens the card of its base form; a speaker
// before each example says it, and a tap on the example itself says nothing. The lookup itself is
// web/tests/lemmas.test.mjs's.
// Usage: node --test web/tests/ui/tap-word.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, prefs) {
    const page = await launch(prefs ? { storage: { "reci.prefs": JSON.stringify(prefs) } } : {});
    t.after(() => page.close());
    await page.open(server.url);
    await page.eval("window.spoken = []; speechSynthesis.speak = u => window.spoken.push(u.text)");
    return page;
}

// The headword on screen without its stress marks.
const HEADWORD = "import('./js/data.js').then(D => D.copied(document.querySelector('.headword')?.textContent ?? ''))";
const headword = page => page.eval(HEADWORD);
const spoken = page => page.eval("window.spoken");

// The card of a word, found by the search; its row shows it as `shown` (in Latin, say).
async function card(page, word, shown = word) {
    await page.tap('[data-act="search"]');
    await page.type(word);
    await page.tap(".row-word", shown);
    await page.waitFor("document.querySelector('.headword')");
    // The words become links once the dictionary is looked into, in an idle moment.
    await page.waitFor("document.querySelector('.lw')");
}

async function onCard(page, word) {
    await page.waitFor(`${HEADWORD}.then(h => h === ${JSON.stringify(word)})`, 10000).catch(async () => assert.equal(await headword(page), word));
}

// A real touch on `word` inside the first element matching `sel` that has it, as a finger gives it:
// the word need not be an element of its own.
async function tapWord(page, sel, word, hold = 0) {
    const p = await page.eval(`(() => {
        for (const el of document.querySelectorAll(${JSON.stringify(sel)})) {
            const walk = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
            for (let n; (n = walk.nextNode());) {
                const i = n.data.search(new RegExp("(?<![\\\\p{L}\\\\p{M}])" + ${JSON.stringify(word.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"))} + "(?![\\\\p{L}\\\\p{M}])", "u"));
                if (i < 0) continue;
                n.parentElement.scrollIntoView({ block: "center" });
                const r = document.createRange();
                r.setStart(n, i);
                r.setEnd(n, i + ${word.length});
                const b = r.getBoundingClientRect();
                return { x: b.x + b.width / 2, y: b.y + b.height / 2 };
            }
        }
        return null;
    })()`);
    assert.ok(p, `no «${word}» in ${sel}`);
    await page.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [p] });
    await page.sleep(hold || 40);
    await page.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
    await page.sleep(300);
}

const links = (page, sel) => page.eval(`[...document.querySelectorAll(${JSON.stringify(sel + " .lw")})].map(e => e.textContent)`);

test("a tap on a word of an example opens the card of its base form, and says nothing", async t => {
    const page = await app(t);
    await card(page, "велики");
    assert.ok((await links(page, ".example")).includes("кућу"), "«кућу» is no link");
    await tapWord(page, ".example .sr-text", "кућу");
    await onCard(page, "кућа");
    assert.deepEqual(await spoken(page), []);
});

test("a tap on the headword of the card, on a word without a card or on a translation does nothing", async t => {
    const page = await app(t);
    await card(page, "велики");
    const words = await links(page, ".example");
    assert.ok(!words.includes("твог"), "«твог» is a link");
    assert.ok(!(await page.eval("[...document.querySelectorAll('.example .hl')].some(e => e.closest('.lw'))")), "the headword is a link");
    await tapWord(page, ".example .sr-text", "твог");
    await tapWord(page, ".example .hl", await page.eval("document.querySelector('.example .hl').textContent"));
    await tapWord(page, ".example .ru", "большой");
    assert.equal(await headword(page), "велики");
    assert.deepEqual(await spoken(page), []);
    assert.equal(await page.eval("document.querySelector('.card-choice')"), null);
});

test("the speaker before each example says it", async t => {
    const page = await app(t);
    await card(page, "велики");
    const n = await page.eval("document.querySelectorAll('.example').length");
    assert.equal(await page.eval("document.querySelectorAll('.example > .say-ex[aria-label=\"Произнести пример\"]').length"), n);
    const want = await page.eval(`[...document.querySelectorAll('.example')].map(e => e.querySelector('.say-ex').dataset.arg)`);
    for (let i = 0; i < n; i++) await page.tap(`.example:nth-child(${i + 1}) .say-ex`);
    assert.deepEqual(await spoken(page), want);
    assert.ok(want.every(s => !/[[\]̀-ͯ]/.test(s)), "an example said with its marks: " + want);
    assert.equal(await headword(page), "велики");
});

test("a word with several cards offers them under it, the most frequent first", async t => {
    const page = await app(t);
    await card(page, "време");
    await tapWord(page, ".example .sr-text", "Немам");
    await page.waitFor("document.querySelector('.card-choice')");
    const items = await page.eval("import('./js/data.js').then(D => [...document.querySelectorAll('.card-choice [role=menuitem] b')].map(e => D.copied(e.textContent)))");
    assert.deepEqual(items, ["имати", "немати"]);
    assert.equal(await headword(page), "време");
    await page.tap(".card-choice [role=menuitem]:nth-child(2)");
    await onCard(page, "немати");
});

test("a tap elsewhere closes the cards a word offers", async t => {
    const page = await app(t);
    await card(page, "време");
    await tapWord(page, ".example .sr-text", "Немам");
    await page.waitFor("document.querySelector('.card-choice')");
    await tapWord(page, ".meanings", await page.eval("document.querySelector('.meaning span:last-child').textContent.split(/[ ,]/)[0]"));
    assert.equal(await page.eval("document.querySelector('.card-choice')"), null);
    assert.equal(await headword(page), "време");
});

test("the keyboard reaches a word and opens it with Enter", async t => {
    const page = await app(t);
    await card(page, "велики");
    const attrs = await page.eval("[...document.querySelectorAll('.example .lw')].every(e => e.getAttribute('role') === 'link' && e.tabIndex === 0)");
    assert.ok(attrs, "a link without its role or the keyboard");
    await page.eval("[...document.querySelectorAll('.example .lw')].find(e => e.textContent === 'кућу').focus()");
    await page.enter();
    await onCard(page, "кућа");
});

test("a selection over a word opens nothing", async t => {
    const page = await app(t);
    await card(page, "велики");
    const box = await page.eval(`(() => { const el = [...document.querySelectorAll('.example .lw')].find(e => e.textContent === 'кућу');
        el.scrollIntoView({ block: "center" }); const r = el.getBoundingClientRect();
        return { from: r.left + 1, to: r.right - 1, y: r.top + r.height / 2 }; })()`);
    const mouse = (type, x) => page.send("Input.dispatchMouseEvent", { type, x, y: box.y, button: "left", buttons: type === "mouseReleased" ? 0 : 1, clickCount: 1 });
    await mouse("mousePressed", box.from);
    await mouse("mouseMoved", (box.from + box.to) / 2);
    await mouse("mouseMoved", box.to);
    await mouse("mouseReleased", box.to);
    await page.sleep(300);
    assert.ok((await page.eval("getSelection().toString()")).length > 1, "nothing selected");
    assert.equal(await headword(page), "велики");
    // The word is back in the keyboard's order after the drag.
    assert.equal(await page.eval("[...document.querySelectorAll('.example .lw')].find(e => e.textContent === 'кућу').tabIndex"), 0);
    // What a copy takes: the words, not the speaker.
    const copied = await page.eval(`(() => {
        const ex = document.querySelector('.example');
        const range = document.createRange();
        range.selectNodeContents(ex);
        getSelection().removeAllRanges();
        getSelection().addRange(range);
        return getSelection().toString();
    })()`);
    assert.ok(copied.includes("кућу"), copied);
    assert.ok(!copied.includes("Произнести"), copied);
});

test("a Serbian word of a note opens its card, a Russian one nothing", async t => {
    const page = await app(t);
    await card(page, "велики");
    const words = await links(page, ".useful");
    assert.ok(words.includes("Јелен"), words.join());
    assert.ok(!words.includes("форма"), "a Russian word is a link");
    await tapWord(page, ".useful", "форма");
    assert.equal(await headword(page), "велики");
    await tapWord(page, ".useful", "Јелен");
    await onCard(page, "јелен");
});

test("in Latin letters a word opens its card", async t => {
    const page = await app(t, { deck: "sr-ru", latinFirst: true });
    await card(page, "велики", "veliki");
    await tapWord(page, ".example .sr-text", "kuću");
    await onCard(page, "kuća");
});

test("an article opens the cards of the words it compares", async t => {
    const page = await app(t);
    await card(page, "уговор");
    await page.tap(".link.cmp");
    await page.waitFor("document.querySelector('.article-title') && document.querySelector('.example .lw')");
    const word = await page.eval("import('./js/data.js').then(D => [...document.querySelectorAll('.example .hl')].find(e => e.closest('.lw') && D.copied(e.textContent) === 'уговор')?.textContent ?? null)");
    assert.ok(word, "the word compared is no link");
    await tapWord(page, ".example .hl", word);
    await onCard(page, "уговор");
});
