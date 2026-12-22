import { openSettings } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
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

test("with full accentuation a tap on the word opens the article on the marks", async t => {
    const page = await app(t);
    assert.equal(await page.eval("document.querySelector('button.headword')"), null, "no key with the stress place only");
    await openSettings(page);
    await page.tap('[data-act="accents"][data-arg="0"]');
    await page.tap('[data-act="back"]');
    await page.tap("button.headword");
    await page.waitFor("/кажется сдвинутым на следующий слог/.test(document.getElementById('app').innerText)");
    assert.equal(await page.eval("!!document.querySelector('.legend')"), false, "no key on the way");
});

test("without the reference a tap on the word shows a short key", async t => {
    // sr-en with no reference, whether or not decks.json gives it one.
    const decks = JSON.parse(readFileSync(new URL("../../../app/app/src/main/assets/decks.json", import.meta.url), "utf-8"))
        .map(d => (d.id === "sr-en" ? { ...d, grammar: "" } : d));
    const bare = await serve({ files: { "/app/app/src/main/assets/decks.json": JSON.stringify(decks) } });
    t.after(() => bare.close());
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ deck: "sr-en", uiLang: "ru", accentMode: 0 }) } });
    t.after(() => page.close());
    await page.open(bare.url);
    for (let i = 0; i < 20 && !(await page.eval("!!document.querySelector('button.headword')")); i++) await page.tap('[data-act="next"]');
    await page.tap("button.headword");
    assert.match(await page.text(), /Знаки ударения/);
    assert.match(await page.text(), /долгий безударный гласный/);
    const [dialog, ok] = await page.eval(`[".dialog", '[data-act="closelegend"]'].map(sel => {
        const r = document.querySelector(sel).getBoundingClientRect();
        return r.left + r.width / 2;
    })`);
    assert.ok(Math.abs(dialog - ok) < 1, "the button is centred");
    assert.equal(await page.eval("document.querySelectorAll('.dialog-buttons button').length"), 1);
    await page.tap('[data-act="closelegend"]');
    assert.equal(await page.eval("!!document.querySelector('.legend')"), false);
});

test("words with a card of their own read as links, the others as sounds", async t => {
    const page = await app(t);
    await page.tap('[data-act="ref"]');
    await page.tap('[data-act="tab"]', "Заметки");
    await page.tap('[data-input="grammar"]');
    await page.type("кошек");
    await page.tap(".tile", "Как называют кошек");
    await page.waitFor("document.querySelector('.related')");
    const rows = await page.eval(`[...document.querySelectorAll('.related .rel')].map(r => {
        const b = r.querySelector('b');
        return [b.textContent.normalize('NFD').replace(/\\p{M}/gu, '').trim(), b.classList.contains('linkword'), !!r.querySelector('.say-icon'), getComputedStyle(b).color];
    })`);
    const cat = rows.find(r => r[0].startsWith("мачка")), kittens = rows.find(r => r[0].startsWith("мачићи"));
    assert.deepEqual(cat.slice(0, 3), ["мачка ›", true, false]);
    assert.deepEqual(kittens.slice(0, 3), ["мачићи", false, true]);
    assert.notEqual(cat[3], kittens[3], "a link has the link colour");
    await page.tap(".rel .linkword");
    await page.waitFor("!document.querySelector('.article-title') && !!document.querySelector('.headword')");
});

test("a copied word leaves its stress marks behind", async t => {
    const page = await app(t);
    const [shown, copied] = await page.eval(`(() => {
        const word = document.querySelector('.headword');
        const range = document.createRange();
        range.selectNodeContents(word);
        getSelection().removeAllRanges();
        getSelection().addRange(range);
        // What a copy from the browser's menu fires; a test cannot reach the real clipboard.
        const data = new DataTransfer();
        word.dispatchEvent(new ClipboardEvent("copy", { clipboardData: data, bubbles: true, cancelable: true }));
        return [getSelection().toString(), data.getData("text/plain")];
    })()`);
    assert.notEqual(shown.normalize("NFD"), shown.normalize("NFD").replace(/\p{Mn}/gu, ""), `«${shown}» shows a mark`);
    assert.equal(copied, shown.normalize("NFD").replace(/[\u0300\u0301\u0304\u030f\u0311]/g, "").normalize("NFC"));
});

test("the text of a link or an example can be selected without acting on it", async t => {
    const page = await app(t);
    const selectable = sel => page.eval(`getComputedStyle(document.querySelector('.card-body ${sel}')).userSelect`);
    assert.equal(await selectable(".example"), "text");
    await page.tap('[data-act="ref"]');
    await page.tap('[data-act="tab"]', "Заметки");
    await page.tap('[data-input="grammar"]');
    await page.type("кошек");
    await page.tap(".tile", "Как называют кошек");
    await page.waitFor("document.querySelector('.related')");
    assert.equal(await selectable(".rel"), "text");
    assert.equal(await selectable(".relword"), "text");
    // The card is drawn again once the words of the deck are looked up, which takes a selection
    // away: that comes first.
    await page.waitFor("document.querySelector('.card-body .lw')", 60000);
    // A drag with the mouse over a text of the row, as a desktop user selects: the word, which is
    // a button, and its translation, whose words are links of their own.
    const row = "[...document.querySelectorAll('.rel')].find(e => e.querySelector('.linkword'))";
    const boxOf = node => page.eval(`(() => { const range = document.createRange();
        range.selectNodeContents(${node});
        const r = range.getClientRects()[0]; return { x: r.right - 2, y: r.top + r.height / 2, from: r.left + 2 }; })()`);
    const mouse = (type, x, y) => page.send("Input.dispatchMouseEvent", { type, x, y, button: "left", buttons: type === "mouseReleased" ? 0 : 1, clickCount: 1 });
    for (const node of [`${row}.querySelector('.linkword')`, `${row}.lastChild`]) {
        const box = await boxOf(node);
        await page.eval("getSelection().removeAllRanges()");
        await mouse("mousePressed", box.from, box.y);
        await mouse("mouseMoved", (box.from + box.x) / 2, box.y);
        await mouse("mouseMoved", box.x, box.y);
        await mouse("mouseReleased", box.x, box.y);
        await page.waitFor("getSelection().toString().length > 0", 2000).catch(() => {});
        assert.ok((await page.eval("getSelection().toString()")).length > 0, `nothing selected in ${node}`);
        assert.ok(await page.eval("!!document.querySelector('.article-title')"), `the selection in ${node} opened a card`);
    }
    // A click on the word, selected, still acts.
    const word = await boxOf(`${row}.querySelector('.linkword')`);
    await page.eval(`(r => getSelection().selectAllChildren(r))(${row}.querySelector('.linkword'))`);
    await mouse("mousePressed", (word.from + word.x) / 2, word.y);
    await mouse("mouseReleased", (word.from + word.x) / 2, word.y);
    await page.waitFor("!document.querySelector('.article-title') && !!document.querySelector('.headword')");
});

test("a comparison keeps the speaker on the line of its word", async t => {
    const page = await app(t);
    await page.tap('[data-act="ref"]');
    await page.tap('[data-act="tab"]', "Похожие");
    await page.waitFor("document.querySelector('.tile')");
    // The first comparison with a word that has no card of its own.
    const found = await page.eval(`(async () => {
        for (let i = 0; i < document.querySelectorAll('.tile').length; i++) {
            document.querySelectorAll('.tile')[i].click();
            await new Promise(r => setTimeout(r, 150));
            if (document.querySelector('.item .say-icon')) return true;
            history.back();
            await new Promise(r => setTimeout(r, 150));
        }
        return false;
    })()`);
    assert.ok(found, "no comparison lists a word without a card");
    const [word, speaker] = await page.eval(`(() => {
        const icon = document.querySelector('.item .say-icon');
        return [icon.closest('b').getBoundingClientRect(), icon.getBoundingClientRect()].map(r => ({ top: r.top, bottom: r.bottom }));
    })()`);
    assert.ok(speaker.top >= word.top && speaker.bottom <= word.bottom + 1, JSON.stringify({ word, speaker }));
});

test("a note that only lists words goes from its title straight to the words", async t => {
    const page = await app(t);
    await page.tap('[data-act="ref"]');
    await page.tap('[data-act="tab"]', "Заметки");
    await page.tap('[data-input="grammar"]');
    await page.type("спортзал");
    await page.tap(".tile", "В спортзале");
    await page.waitFor("document.querySelector('.related')");
    const after = await page.eval(`(() => { const e = document.querySelector('.article-title').nextElementSibling;
        return [e.className, e.textContent]; })()`);
    assert.deepEqual(after, ["label", "Слова"]);
    assert.equal(await page.eval("document.querySelectorAll('.article-text').length"), 0);
    assert.equal(await page.eval("document.querySelectorAll('.related .rel').length"), 16);
});

test("the heading of a note's words keeps clear of its text, as on Android", async t => {
    const page = await app(t);
    await page.tap('[data-act="ref"]');
    await page.tap('[data-act="tab"]', "Заметки");
    await page.tap('[data-input="grammar"]');
    await page.type("кошек");
    await page.tap(".tile", "Как называют кошек");
    await page.waitFor("document.querySelector('.related')");
    const gap = await page.eval(`(() => { const text = document.querySelector('.article-text'), label = text.nextElementSibling;
        return [label.textContent, label.getBoundingClientRect().top - text.getBoundingClientRect().bottom]; })()`);
    assert.equal(gap[0], "Слова");
    assert.ok(Math.abs(gap[1] - 16) < 1, `the heading is ${gap[1]} px under the text`);
});

test("a word's own card does not link to itself", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.type("нарочито");
    await page.tap(".row-word", "нарочито");
    await page.waitFor("document.querySelector('.wchip')");
    const chips = await page.eval(`[...document.querySelectorAll('.wchip')].map(c =>
        [c.textContent.normalize('NFD').replace(/\\p{M}/gu, '').trim(), !!c.querySelector('.linkword'), !!c.querySelector('.say-icon')])`);
    assert.deepEqual(chips.find(c => c[0].startsWith("нарочито")), ["нарочито", false, true]);
});

test("grammar tables never break a word", async t => {
    const page = await app(t);
    await page.tap('[data-act="ref"]');
    await page.tap(".tile", "Падежи: обзор");
    await page.waitFor("document.querySelector('.g-table td')");
    const broken = await page.eval(`(() => {
        const out = [];
        for (const td of document.querySelectorAll('.g-table td, .g-table th')) {
            const walker = document.createTreeWalker(td, NodeFilter.SHOW_TEXT);
            for (let n; (n = walker.nextNode());) {
                for (const m of n.textContent.matchAll(/\\S+/g)) {
                    const r = document.createRange();
                    r.setStart(n, m.index);
                    r.setEnd(n, m.index + m[0].length);
                    const lines = new Set([...r.getClientRects()].map(x => Math.round(x.top)));
                    if (lines.size > 1) out.push(m[0]);
                }
            }
        }
        return out;
    })()`);
    assert.deepEqual(broken, []);
});
