// A tap on a word of the language learned on a card opens the card of its base form, one of the
// user's language (a meaning, the translation of an example, a note) its card in the deck of
// that language; a speaker before each example says it, and a tap on the example itself says
// nothing. The lookup itself is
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
const HEADWORD = "import('./v223/data.js').then(D => D.copied(document.querySelector('.headword')?.textContent ?? ''))";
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

// The card of a word opened from the list of starred cards, not from the search: the search
// keeps the deck of the other language loaded for itself.
async function starredCard(page, word) {
    await page.eval(`import('./v223/repo.js').then(R => R.toggleFav(R.word(${JSON.stringify(word)})))`);
    await page.longPress(".star");
    await page.waitFor("/Избранное · 1(?!\\d)/.test(document.body.innerText)");
    await page.tap(".row-word");
    await page.waitFor("document.querySelector('.headword')");
    await page.waitFor("document.querySelector('.lw')");
}

async function onCard(page, word) {
    await page.waitFor(`${HEADWORD}.then(h => h === ${JSON.stringify(word)})`, 10000).catch(async () => assert.equal(await headword(page), word));
}

// A real touch on `word` inside the first element matching `sel` that has it, as a finger gives it:
// the word need not be an element of its own.
// `block`: where the word is scrolled to on the screen, as scrollIntoView takes it.
async function tapWord(page, sel, word, hold = 0, block = "center") {
    // Text scrolled into view may take a font of its own only then, and move: it is measured once
    // the fonts are in.
    const p = await page.eval(`(async () => {
        for (const el of document.querySelectorAll(${JSON.stringify(sel)})) {
            const walk = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
            for (let n; (n = walk.nextNode());) {
                const i = n.data.search(new RegExp("(?<![\\\\p{L}\\\\p{M}])" + ${JSON.stringify(word.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"))} + "(?![\\\\p{L}\\\\p{M}])", "u"));
                if (i < 0) continue;
                n.parentElement.scrollIntoView({ block: ${JSON.stringify(block)} });
                await new Promise(f => requestAnimationFrame(() => requestAnimationFrame(f)));
                await document.fonts.ready;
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
    await page.touch(p, hold);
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

test("a tap on the headword of the card or on a word without a card does nothing", async t => {
    const page = await app(t);
    await card(page, "велики");
    const words = await links(page, ".example");
    assert.ok(!words.includes("твог"), "«твог» is a link");
    assert.ok(!(await page.eval("[...document.querySelectorAll('.example .hl')].some(e => e.closest('.lw'))")), "the headword is a link");
    await tapWord(page, ".example .sr-text", "твог");
    await tapWord(page, ".example .hl", await page.eval("document.querySelector('.example .hl').textContent"));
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
    const items = await page.eval("import('./v223/data.js').then(D => [...document.querySelectorAll('.card-choice [role=menuitem] b')].map(e => D.copied(e.textContent)))");
    assert.deepEqual(items, ["имати", "немати"]);
    assert.equal(await headword(page), "време");
    await page.tap(".card-choice [role=menuitem]:nth-child(2)");
    await onCard(page, "немати");
});

// A word low on the screen offers its cards over it: under it the screen cut them off. A list
// too long for the room scrolls, and its scroll does not close it.
test("a word low on the screen offers its cards whole in the window", async t => {
    const page = await app(t);
    await card(page, "време");
    // A short window, for the card to scroll the word down to its bottom.
    await page.send("Emulation.setDeviceMetricsOverride", { width: 390, height: 480, deviceScaleFactor: 2, mobile: true });
    await page.waitFor("innerHeight === 480");
    await tapWord(page, ".example .sr-text", "Немам", 0, "end");
    await page.waitFor("document.querySelector('.card-choice')");
    const at = await page.eval(`(() => {
        const word = [...document.querySelectorAll('.lw')].find(e => e.textContent.includes("Немам")).getBoundingClientRect();
        const menu = document.querySelector('.card-choice').getBoundingClientRect();
        const items = [...document.querySelectorAll('.card-choice [role=menuitem]')].map(e => e.getBoundingClientRect());
        return { word: word.top, menu: menu.bottom, h: innerHeight, whole: items.every(r => r.top >= 0 && r.bottom <= innerHeight) };
    })()`);
    assert.ok(at.word > at.h * 0.7, `the word is not low on the screen: ${JSON.stringify(at)}`);
    assert.ok(at.whole, `a card offered is cut off: ${JSON.stringify(at)}`);
    assert.ok(at.menu <= at.word, `the cards are not over the word: ${JSON.stringify(at)}`);
    // Too little room on either side: the list fits the room and scrolls.
    await page.send("Emulation.setDeviceMetricsOverride", { width: 390, height: 180, deviceScaleFactor: 2, mobile: true });
    await page.waitFor("innerHeight === 180");
    await tapWord(page, ".example .sr-text", "Немам", 0, "end");
    await page.waitFor("document.querySelector('.card-choice')");
    const box = await page.eval(`(() => {
        const m = document.querySelector('.card-choice');
        const r = m.getBoundingClientRect();
        return { top: r.top, bottom: r.bottom, h: innerHeight, scrolls: m.scrollHeight > m.clientHeight };
    })()`);
    assert.ok(box.top >= 0 && box.bottom <= box.h, `the list runs past the window: ${JSON.stringify(box)}`);
    assert.ok(box.scrolls, `the list does not scroll: ${JSON.stringify(box)}`);
    await page.eval("(m => { m.scrollTop = m.scrollHeight; m.dispatchEvent(new Event('scroll')); })(document.querySelector('.card-choice'))");
    assert.ok(await page.stays("document.querySelector('.card-choice')", 100), "a scroll of the list closed it");
    assert.equal(await page.eval("document.querySelector('.card-choice').scrollTop > 0"), true);
});

test("a tap elsewhere closes the cards a word offers", async t => {
    const page = await app(t);
    await card(page, "време");
    await tapWord(page, ".example .sr-text", "Немам");
    await page.waitFor("document.querySelector('.card-choice')");
    await tapWord(page, ".label", "Примеры");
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
    await page.waitFor("getSelection().toString().length > 1");
    assert.ok(await page.stays(`${HEADWORD}.then(h => h === "велики")`, 300), "the end of a selection opened a card");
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

test("a Serbian word of a note opens its card, a Russian one its card in the Russian deck", async t => {
    const page = await app(t);
    await card(page, "велики");
    const words = await links(page, ".useful");
    assert.ok(words.includes("Јелен"), words.join());
    assert.ok(!words.includes("форма"), "a Russian word is a link of the deck learned");
    await tapWord(page, ".useful", "Јелен");
    await onCard(page, "јелен");
});

// The cards of ru-sr: whether it is held, and how many times they were fetched.
const held = page => page.eval("import('./v223/repo.js').then(R => !!R.heldDeck('ru-sr') || R.loadingDeck('ru-sr'))");
// Nothing a tap that opens nothing could bring: the deck of ru-sr held or on its way, a choice.
const NOTHING_COMES = "import('./v223/repo.js').then(R => !R.heldDeck('ru-sr') && !R.loadingDeck('ru-sr') && !document.querySelector('.card-choice'))";

const fetches = (page, file = "words-ru-sr.json") => page.eval(`performance.getEntriesByType('resource').filter(r => r.name.endsWith('/${file}')).length`);

test("a Russian word of a note opens its card in the Russian deck for a look, and the deck goes with the card", async t => {
    const page = await app(t);
    await starredCard(page, "велики");
    assert.equal(await held(page), false, "the Russian deck is loaded before the tap");
    await tapWord(page, ".useful", "форма");
    await onCard(page, "форма");
    assert.equal(await page.eval("document.querySelector('.screen.detail .head h1')?.textContent"), "ru → sr");
    assert.equal(await page.eval("!!document.querySelector('.marks, .star')"), false, "answers or a star on a card only looked at");
    assert.equal(await fetches(page), 1);
    assert.equal(await held(page), true);
    await page.tap('[data-act="back"]');
    await onCard(page, "велики");
    assert.equal(await held(page), false, "the Russian deck is kept after its card");
    assert.deepEqual(await spoken(page), []);
    assert.deepEqual(page.errors, []);
});

// «выделенном», a participle, is the form of no card: the index of ru-sr has it not, and the deck
// is not even fetched.
test("a Russian word without a card does nothing, and no deck is loaded", async t => {
    const page = await app(t);
    await starredCard(page, "велики");
    await page.waitFor("Promise.all([import('./v223/repo.js'),import('./v223/decks.js')]).then(([R,D]) => !!R.wordIndex(D.all.find(d => d.id === 'ru-sr')))", 60000);
    await tapWord(page, ".useful", "выделенном");
    assert.ok(await page.stays(`Promise.all([${NOTHING_COMES}, ${HEADWORD}]).then(([none, h]) => none && h === "велики")`, 1000), "something came of the tap");
    assert.equal(await fetches(page), 0, "the deck was fetched");
    assert.deepEqual(page.errors, []);
});

// «стоит» is a form of стоить and of стоять, the headword of neither.
test("a Russian form of two cards offers both, and the one picked opens for a look", async t => {
    const page = await app(t);
    await starredCard(page, "велики");
    await tapWord(page, ".useful", "стоит");
    await page.waitFor("document.querySelector('.card-choice')");
    const offered = await page.eval("import('./v223/data.js').then(D => [...document.querySelectorAll('.card-choice [role=menuitem] b')].map(b => D.copied(b.textContent)))");
    assert.deepEqual(offered, ["стоить", "стоять"]);
    assert.equal(await headword(page), "велики");
    assert.equal(await held(page), true, "the deck is let go while its cards are offered");
    // Closed by a tap elsewhere, the choice lets the deck go; offered again, it holds it again.
    await tapWord(page, ".label", "Примеры");
    assert.equal(await page.eval("document.querySelector('.card-choice')"), null);
    await page.waitFor("import('./v223/repo.js').then(R => !R.heldDeck('ru-sr') && !R.loadingDeck('ru-sr'))");
    await tapWord(page, ".useful", "стоит");
    await page.waitFor("document.querySelector('.card-choice')");
    await page.tap(".card-choice [role=menuitem]:nth-child(2)");
    await onCard(page, "стоять");
    assert.equal(await page.eval("document.querySelector('.screen.detail .head h1')?.textContent"), "ru → sr");
    assert.equal(await fetches(page), 2, "the deck let go is fetched again");
    await page.tap('[data-act="back"]');
    await onCard(page, "велики");
    assert.equal(await held(page), false);
});

// «уже» is a card of ru-sr and a form of узкий: the card of the headword opens, nothing is offered.
test("a Russian headword opens its card, not the cards it is a form of", async t => {
    const page = await app(t);
    await starredCard(page, "велики");
    await tapWord(page, ".useful", "уже");
    await onCard(page, "уже");
    assert.equal(await page.eval("document.querySelector('.screen.detail .head h1')?.textContent"), "ru → sr");
    assert.equal(await page.eval("document.querySelector('.card-choice')"), null);
    assert.deepEqual(page.errors, []);
});

// Two Russian words tapped in quick succession, before the deck is in: the last one decides. A
// second tap on the word whose cards are offered offers them again from the deck still held.
test("of two quick taps on Russian words the last decides, and a second tap keeps the deck", async t => {
    const page = await app(t);
    await starredCard(page, "велики");
    // The card is drawn again once the words of the deck learned are looked up, which takes an
    // offered choice and its deck away: that comes first.
    await page.waitFor("import('./v223/repo.js').then(R => !!R.lemmaLookup())", 60000);
    // Clicks on the words where they are: a scroll closes the choice, as it should. The words are
    // brought into view once, first, and the choice comes under them on the screen.
    const fw = w => `[...document.querySelectorAll('.useful .fw')].find(e => e.textContent === ${JSON.stringify(w)})`;
    await page.eval(`(${fw("стоит")}).scrollIntoView({ block: "center" }), new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r)))`);
    const click = (...words) => page.eval(words.map(w => `(${fw(w)}).click()`).join(";"));
    await click("форма", "стоит");
    await page.waitFor("document.querySelector('.card-choice')");
    assert.equal(await headword(page), "велики", "the first tap opened its card");
    await click("стоит");
    await page.waitFor("document.querySelector('.card-choice')");
    assert.equal(await held(page), true, "the deck is let go while its cards are offered");
    await page.tap(".card-choice [role=menuitem]:nth-child(2)");
    await onCard(page, "стоять");
    assert.equal(await fetches(page), 1, "the deck was fetched again");
    await page.tap('[data-act="back"]');
    await onCard(page, "велики");
    assert.equal(await held(page), false);
    assert.deepEqual(page.errors, []);
});

test("an English word of a card opens nothing: no deck teaches English", async t => {
    const page = await app(t, { deck: "sr-en" });
    await starredCard(page, "велики");
    await tapWord(page, ".useful", "form");
    assert.ok(await page.stays(`${HEADWORD}.then(h => h === "велики")`, 500), "an English word opened a card");
    assert.equal(await page.eval("document.querySelector('.useful .fw')"), null, "an English word waits for a tap");
    assert.equal(await page.eval("performance.getEntriesByType('resource').filter(r => /words-ru-/.test(r.name)).length"), 0);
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
    const word = await page.eval("import('./v223/data.js').then(D => [...document.querySelectorAll('.example .hl')].find(e => e.closest('.lw') && D.copied(e.textContent) === 'уговор')?.textContent ?? null)");
    assert.ok(word, "the word compared is no link");
    await tapWord(page, ".example .hl", word);
    await onCard(page, "уговор");
});

// --- The translation of a word under «Ещё по теме»: its words are those of a note ---

const header = page => page.eval("document.querySelector('.screen.detail .head h1')?.textContent ?? null");

// The words of a phrase in its examples are its parts: each opens its own card.
test("the words of a phrase open their cards", async t => {
    const page = await app(t);
    await starredCard(page, "phr:слабо те чујем");
    assert.ok((await links(page, ".example")).includes("те"), "«те» is no link");
    await tapWord(page, ".example .sr-text", "те");
    await onCard(page, "ти");
});

// The translations of the examples and the meanings are in Russian: their words open their cards
// in the Russian deck, for a look, as those of a note do, and say nothing.
test("a Russian word of the translation of an example opens its card in the Russian deck", async t => {
    const page = await app(t);
    await starredCard(page, "захваљивати");
    await tapWord(page, ".example .ru", "Благодарю");
    await onCard(page, "благодарить");
    assert.equal(await header(page), "ru → sr");
    assert.deepEqual(await spoken(page), []);
    assert.deepEqual(page.errors, []);
});

test("a Russian word of a meaning opens its card in the Russian deck", async t => {
    const page = await app(t);
    await starredCard(page, "phr:слабо те чујем");
    await tapWord(page, ".meaning", "плохо");
    await onCard(page, "плохо");
    assert.equal(await header(page), "ru → sr");
    assert.deepEqual(page.errors, []);
});



// прљав: «прља́вштина › — грязь». The translation opens the Russian card «грязь» for a look, not
// the Serbian прљавштина, and back is прљав; the Serbian word still opens its own card.
test("the translation of a related word opens its card in the Russian deck, the word its own", async t => {
    const page = await app(t);
    await starredCard(page, "прљав");
    assert.equal(await held(page), false, "the Russian deck is loaded before the tap");
    await tapWord(page, ".related", "грязь");
    await onCard(page, "грязь");
    assert.equal(await header(page), "ru → sr");
    assert.equal(await page.eval("!!document.querySelector('.marks, .star')"), false, "answers or a star on a card only looked at");
    await page.tap('[data-act="back"]');
    await onCard(page, "прљав");
    assert.equal(await held(page), false, "the Russian deck is kept after its card");
    await page.tap(".related .linkword");
    await onCard(page, "прљавштина");
    assert.notEqual(await header(page), "ru → sr");
    assert.deepEqual(await spoken(page), []);
    assert.deepEqual(page.errors, []);
});

// «испачкать» of упрљати has no card in ru-sr, and упрљати none in sr-ru: a tap on the
// translation neither opens nor says anything, as a Russian word of a note without a card.
test("a word of a translation without a card does nothing, and no deck is loaded", async t => {
    const page = await app(t);
    await starredCard(page, "прљав");
    await page.waitFor("Promise.all([import('./v223/repo.js'),import('./v223/decks.js')]).then(([R,D]) => !!R.wordIndex(D.all.find(d => d.id === 'ru-sr')))", 60000);
    await tapWord(page, ".related", "испачкать");
    assert.ok(await page.stays(`Promise.all([${NOTHING_COMES}, ${HEADWORD}]).then(([none, h]) => none && h === "прљав")`, 1000), "something came of the tap");
    assert.equal(await fetches(page), 0, "the deck was fetched");
    assert.equal(await headword(page), "прљав");
    assert.deepEqual(await spoken(page), [], "the tap went to the word of the row");
    assert.equal(await page.eval("document.querySelector('.card-choice')"), null);
    // The dash between them is no part of the word either.
    await page.tap(".related .dash");
    await page.stays(`${HEADWORD}.then(h => h === "прљав") && !window.spoken?.length`, 300);
    assert.equal(await headword(page), "прљав");
    assert.deepEqual(await spoken(page), []);
});

// The mirror: on грязный of ru-sr the translation «блато, прљавштина» is Serbian, and each of its
// words opens its card of sr-ru.
test("on a Russian card each Serbian word of a translation opens its Serbian card", async t => {
    const page = await app(t, { deck: "ru-sr" });
    await starredCard(page, "грязный");
    await tapWord(page, ".related", "прљавштина");
    await onCard(page, "прљавштина");
    assert.equal(await header(page), "sr → ru");
    await page.tap('[data-act="back"]');
    await onCard(page, "грязный");
    await tapWord(page, ".related", "блато");
    await onCard(page, "блато");
    assert.equal(await header(page), "sr → ru");
});

test("an English translation of a related word opens nothing: no deck teaches English", async t => {
    const page = await app(t, { deck: "sr-en" });
    await starredCard(page, "прљав");
    assert.equal(await page.eval("document.querySelector('.related .fw')"), null, "an English word waits for a tap");
    await tapWord(page, ".related", "dirt");
    await page.stays(`${HEADWORD}.then(h => h === "прљав")`, 500);
    assert.equal(await headword(page), "прљав");
    assert.equal(await page.eval("performance.getEntriesByType('resource').filter(r => /words-ru-/.test(r.name)).length"), 0);
});

// On a card only looked at, a Russian word opens its card of ru-sr, for a look too, and a Serbian
// word its card of sr-ru, the deck learned, with its answers: on «грязь» «Машина» of an example
// and «прљав» of the translation of a related word.
test("on a card only looked at each word opens its card in the deck of its language", async t => {
    const page = await app(t);
    await starredCard(page, "прљав");
    await tapWord(page, ".related", "грязь");
    await onCard(page, "грязь");
    await page.waitFor("document.querySelector('.example .lw')");
    await tapWord(page, ".example .sr-text", "Машина");
    await onCard(page, "машина");
    assert.equal(await header(page), "ru → sr");
    assert.equal(await page.eval("!!document.querySelector('.marks, .star')"), false, "answers or a star on a card only looked at");
    await page.tap('[data-act="back"]');
    await onCard(page, "грязь");
    await tapWord(page, ".related", "прљав");
    await onCard(page, "прљав");
    assert.notEqual(await header(page), "ru → sr");
    assert.equal(await page.eval("!!document.querySelector('.marks')"), true, "no answers on a card of the deck learned");
    await page.tap('[data-act="back"]');
    await onCard(page, "грязь");
    await page.tap('[data-act="back"]');
    await onCard(page, "прљав");
    assert.equal(await held(page), false, "the Russian deck is kept after its card");
    assert.deepEqual(await spoken(page), []);
    assert.deepEqual(page.errors, []);
});

// «стоит» on «грязь» is a form of стоить and of стоять of ru-sr: both are offered, and the one
// picked opens for a look.
test("on a card only looked at a word of two cards offers those of its deck", async t => {
    const page = await app(t);
    await starredCard(page, "прљав");
    await tapWord(page, ".related", "грязь");
    await onCard(page, "грязь");
    await page.waitFor("document.querySelector('.example .lw')");
    await tapWord(page, ".example .sr-text", "стоит");
    await page.waitFor("document.querySelector('.card-choice')");
    const offered = await page.eval("import('./v223/data.js').then(D => [...document.querySelectorAll('.card-choice b')].map(b => D.copied(b.textContent)))");
    assert.ok(offered.includes("стоить") && offered.includes("стоять"), offered.join());
    await page.tap(".card-choice button", "стоя");
    await onCard(page, "стоять");
    assert.equal(await header(page), "ru → sr");
    assert.deepEqual(page.errors, []);
});

// --- A word that moves under the finger ---

const examplesMoved = page => page.eval("document.querySelector('.examples').insertAdjacentHTML('beforebegin', '<div style=\"height:120px\"></div>')");

// Where the first word of the examples of «време» with several cards stands, brought into view.
async function wordOfSeveral(page) {
    await card(page, "време");
    return page.eval(`(async () => {
        const el = [...document.querySelectorAll(".example .lw")].find(e => e.textContent === "Немам");
        el.scrollIntoView({ block: "center" });
        await new Promise(f => requestAnimationFrame(() => requestAnimationFrame(f)));
        const r = el.getBoundingClientRect();
        return { x: r.x + r.width / 2, y: r.y + r.height / 2 };
    })()`);
}

const touchAt = (page, type, points, timestamp) => page.send("Input.dispatchTouchEvent", { type, touchPoints: points, timestamp });

test("a word that moves under the finger offers its cards, and the click after it does not close them", async t => {
    const page = await app(t);
    const at = await wordOfSeveral(page), start = Date.now() / 1000;
    await page.eval("window.reciClicked = false");
    await touchAt(page, "touchStart", [at], start);
    await examplesMoved(page);
    await touchAt(page, "touchEnd", [], start + 0.1);
    await page.waitFor("window.reciClicked");
    await page.waitFor("document.querySelector('.card-choice')");
    assert.ok(await page.stays("document.querySelector('.card-choice')", 300), "the click closed the cards offered");
    await page.tap(".card-choice [role=menuitem]:nth-child(2)");
    await onCard(page, "немати");
    assert.deepEqual(page.errors, []);
});

test("a word pressed with the mouse opens its cards though it moved", async t => {
    const page = await app(t);
    const at = await wordOfSeveral(page);
    const mouse = type => page.send("Input.dispatchMouseEvent", { type, ...at, button: "left", clickCount: 1 });
    await mouse("mousePressed");
    await examplesMoved(page);
    await mouse("mouseReleased");
    await page.waitFor("document.querySelector('.card-choice')");
    assert.ok(await page.stays("document.querySelector('.card-choice')", 300), "the click closed the cards offered");
});

test("a drag over a word that moves scrolls the card and opens nothing", async t => {
    const page = await app(t);
    const at = await wordOfSeveral(page), start = Date.now() / 1000;
    // Room to scroll, whatever the length of the card.
    await page.eval("document.querySelector('.card-scroll').insertAdjacentHTML('beforeend', '<div style=\"height:2000px\"></div>')");
    const scroll = () => page.eval("document.querySelector('.card-scroll').scrollTop");
    const from = await scroll();
    await touchAt(page, "touchStart", [at], start);
    await examplesMoved(page);
    for (let i = 1; i <= 6; i++) await touchAt(page, "touchMove", [{ x: at.x, y: at.y - i * 20 }], start + i * 0.03);
    await touchAt(page, "touchEnd", [], start + 0.25);
    await page.waitFor(`document.querySelector('.card-scroll').scrollTop > ${from + 50}`);
    assert.ok(await page.stays(`!document.querySelector('.card-choice') && ${HEADWORD}.then(h => h === "време")`, 500), "the drag was taken for a tap");
});

test("a drag of the mouse over a word that moves selects and opens nothing", async t => {
    const page = await app(t);
    const at = await wordOfSeveral(page);
    const mouse = (type, dx) => page.send("Input.dispatchMouseEvent", { type, x: at.x + dx, y: at.y, button: "left", buttons: 1, clickCount: 1 });
    await mouse("mousePressed", 0);
    for (let dx = 10; dx <= 60; dx += 10) await mouse("mouseMoved", dx);
    await examplesMoved(page);
    await mouse("mouseReleased", 60);
    await page.waitFor("getSelection().toString().length > 0");
    assert.ok(await page.stays(`!document.querySelector('.card-choice') && ${HEADWORD}.then(h => h === "време")`, 500), "the selection was taken for a tap");
});
