// UI tests of the web app in a phone-sized headless Chrome.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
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

const currentKey = page => page.eval("import('./js/repo.js').then(R => R.current()?.key)");
const deckCount = page => page.eval("document.querySelector('.deck-count').textContent");
const known = async page => Number((await deckCount(page)).split("/")[0]);

test("opens on the most frequent word of the default levels", async t => {
    const page = await app(t);
    const expected = await page.eval("import('./js/repo.js').then(R => R.words.find(w => w.level === 3 || w.level === 4).key)");
    assert.equal(await currentKey(page), expected);
    assert.equal(await page.eval("document.title"), "НЕРодная речь");
    assert.deepEqual(page.errors, []);
});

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
    await page.eval("import('./js/repo.js').then(R => { const later = Date.now() + 22 * 864e5; R.clock.now = () => later })");
    for (let i = 0; i < 8 && (await currentKey(page)) !== first; i++) await page.tap('[data-act="next"]');
    assert.equal(await currentKey(page), first);
    await page.longPress(".mark", "Знаю");
    assert.match(await page.eval("document.querySelector('.toast')?.textContent ?? ''"), /Проверка пройдена/);
    assert.equal(await page.eval(`import('./js/repo.js').then(R => R.progress(R.word(${JSON.stringify(first)})).step)`), 1);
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

test("search keeps the keyboard focus and finds by Latin spelling and, with «Перевод», by translation", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    await page.type("kuć");
    assert.equal(await page.eval("document.activeElement?.dataset?.input"), "search");
    assert.ok((await page.eval("[...document.querySelectorAll('.row-word')].map(e => e.textContent)")).includes("кућа"));
    await page.tap('[data-act="intext"]');
    await page.tap('[data-act="dir"][data-arg="ru"]');
    await page.eval("(() => { const i = document.querySelector('[data-input=search]'); i.focus(); i.select(); })()");
    await page.type("дом");
    const words = await page.eval("[...document.querySelectorAll('.row-word')].map(e => e.textContent)");
    assert.ok(words.includes("кућа"), `no кућа among ${words.slice(0, 5)}`);
});

test("a verb's aspect is linked from its grammar line, with no row of links under it", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.type("погинути");
    await page.tap(".row-word", "погинути");
    await page.waitFor("document.querySelector('.gram .link')");
    assert.equal(await page.eval("document.querySelector('.gram .link').textContent"), "§ Вид глагола");
    assert.equal(await page.eval("document.querySelector('.links')"), null);
    assert.doesNotMatch(await page.text(), /Настоящее время/);
    await page.tap(".gram .link");
    await page.waitFor("/Виды те же, что в русском/.test(document.getElementById('app').innerText)");
});

test("the reference lists the phrases with their meaning", async t => {
    const page = await app(t);
    await page.tap('[data-act="ref"]');
    await page.tap('[data-act="tab"]', "Выражения");
    await page.tap('[data-input="grammar"]');
    await page.type("мачка ти");
    const tiles = await page.eval("[...document.querySelectorAll('.tile')].map(e => e.innerText)");
    assert.deepEqual(tiles, ["мачка ти је појела језик\nКошка язык съела? (почему молчишь?)"]);
    await page.tap(".tile");
    await page.waitFor("/Что такое, кошка язык съела\\?/.test(document.getElementById('app').innerText)");
});

test("search offers the Serbian letters a keyboard lacks, typed where the cursor is", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    const rows = await page.eval("[...document.querySelectorAll('.letters')].map(r => r.querySelector('.alphabet').textContent + ':' + [...r.querySelectorAll('.letter')].map(e => e.textContent).join(''))");
    assert.deepEqual(rows, ["ћирилица:ђјљњћџ", "latinica:čćđšž"]);
    await page.type("куа");
    await page.eval("document.querySelector('[data-input=search]').setSelectionRange(2, 2)");
    // A press on a letter keeps the focus where it is, so a phone keeps its keyboard up.
    assert.ok(await page.eval(`(() => {
        const ev = new PointerEvent("pointerdown", { bubbles: true, cancelable: true });
        document.querySelector('[data-act="letter"]').dispatchEvent(ev);
        return ev.defaultPrevented;
    })()`));
    await page.tap('[data-act="letter"][data-arg="ћ"]');
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "кућа");
    assert.equal(await page.eval("document.activeElement?.dataset?.input"), "search");
    assert.ok((await page.eval("[...document.querySelectorAll('.row-word')].map(e => e.textContent)")).includes("кућа"));
    await page.tap('[data-act="dir"][data-arg="ru"]');
    assert.equal(await page.eval("document.querySelectorAll('.letter').length"), 0);
});

test("on a narrow phone the letter rows scroll, not the page", async t => {
    const page = await app(t);
    await page.send("Emulation.setDeviceMetricsOverride", { width: 320, height: 640, deviceScaleFactor: 2, mobile: true });
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    const row = "document.querySelector('.letters')";
    assert.ok(await page.eval(`${row}.scrollWidth > ${row}.clientWidth`), "the Cyrillic row is wider than the phone");
    assert.ok(await page.eval("document.documentElement.scrollWidth <= innerWidth"), "the page does not scroll sideways");
    await page.tap('[data-act="letter"][data-arg="џ"]');
    assert.ok(await page.eval(`${row}.scrollLeft > 0`), "the row scrolled to its last letter");
    assert.equal(await page.eval("document.querySelector('[data-input=search]').value"), "џ");
});

test("with full accentuation a tap on the word opens the article on the marks", async t => {
    const page = await app(t);
    assert.equal(await page.eval("document.querySelector('button.headword')"), null, "no key with the stress place only");
    await page.tap('[data-act="settings"]');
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

test("progress survives a reload and a file export and import", async t => {
    const page = await app(t);
    await page.longPress(".mark", "Знаю");
    await page.reload();
    assert.equal(await known(page), 1);

    const dir = mkdtempSync(join(tmpdir(), "reci-export-"));
    t.after(() => rmSync(dir, { recursive: true, force: true }));
    const file = join(dir, "progress.json");
    writeFileSync(file, await page.eval("import('./js/store.js').then(S => JSON.stringify(S.exportData()))"));

    await page.tap('[data-act="settings"]');
    await page.tap('[data-act="reset"]');
    await page.tap('[data-act="doreset"]');
    assert.match(await page.text(), /\n0\s*\nиз \d+ слов знаю/);

    await page.eval("document.querySelector('[data-input=importfile]').id = 'importfile'");
    const { root } = await page.send("DOM.getDocument");
    const { nodeId } = await page.send("DOM.querySelector", { nodeId: root.nodeId, selector: "#importfile" });
    await page.send("DOM.setFileInputFiles", { nodeId, files: [file] });
    await page.waitFor("/Загружен прогресс/.test(document.getElementById('app').innerText)");
    assert.match(await page.text(), /\n1\s*\nиз \d+ слов знаю/);
});

test("a reload does not count the card on screen again", async t => {
    const page = await app(t);
    const shown = () => page.eval("import('./js/repo.js').then(R => [R.current().key, R.progress(R.current()).seen, R.todayCount()])");
    const before = await shown();
    await page.reload();
    assert.deepEqual(await shown(), before);
});

test("an answer survives a reload and can still be changed", async t => {
    const page = await app(t);
    await page.tap(".mark", "Знаю");
    await page.reload();
    assert.equal(await page.eval("document.querySelector('.mark.on')?.textContent.trim()"), "Знаю");
    await page.tap(".mark", "Не знаю");
    assert.equal(await page.eval("import('./js/repo.js').then(R => R.progress(R.current()).phase)"), 1);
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
    assert.deepEqual(await page.eval("import('./js/store.js').then(S => S.prefs.categories)"), ["M:fav"]);
    assert.equal(await currentKey(page), word);
    await page.tap(".star");
    await page.longPress(".star");
    await page.waitFor("/Избранное · 0/.test(document.body.innerText)");
    assert.ok(!(await page.eval("!!document.querySelector('.learn-fav')")), "nothing to learn in an empty list");
});

// The page is busy for a while once after the start, when it looks up the words of the cards:
// a press is handled late then, and a finger lifted meanwhile comes right after it, before the
// timer of the hold, as a browser handles input before timers.
// The tests below make that busy moment themselves, so they wait for the real one to pass first:
// the word indexes of the deck learned and of the other one read. Read during a test, they would
// hold up its timers too, in an order the test does not set.
const settled = page => page.waitFor(`import('./js/repo.js').then(R =>
    !!R.wordIndex({ id: 'sr-ru', target: 'sr' }) && !!R.wordIndex({ id: 'ru-sr', target: 'ru' }))`, 60000);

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

test("a learnt word is ticked in a list", async t => {
    const page = await app(t);
    await page.eval(`import('./js/repo.js').then(R => { const w = R.current(); R.toggleFav(w); R.answer(w, 3, true); })`);
    await page.longPress(".star");
    await page.waitFor("/Избранное · 1/.test(document.body.innerText)");
    const word = await page.eval("document.querySelector('.list .row-word').textContent");
    assert.equal(await page.eval("document.querySelector('.list .row-tick')?.getAttribute('aria-label')"), `Выучено: ${word}`);
    assert.equal(await page.eval("document.querySelector('.list .row-tick').getAttribute('aria-checked')"), "true");
    assert.ok(await page.eval("!!document.querySelector('.list .row-tick svg')"));
    assert.ok(!(await page.eval("!!document.querySelector('.list .dot')")), "no dot for a learnt word");
});

test("article cards ask whether to show them again", async t => {
    const page = await app(t);
    for (let i = 0; i < 6 && !(await page.eval("!!document.querySelector('.article-title')")); i++) {
        await page.tap('[data-act="next"]');
    }
    const buttons = await page.eval("[...document.querySelectorAll('.mark')].map(e => e.textContent.trim())");
    assert.deepEqual(buttons, ["Перечитать позже", "Не показывать"]);
    assert.equal(await page.eval("document.querySelectorAll('.mark[data-long]').length"), 0);
});

test("a dark theme recolours the page", async t => {
    const page = await app(t);
    await page.tap('[data-act="settings"]');
    await page.tap('[data-act="theme"]', "Ноћ");
    assert.equal(await page.eval("getComputedStyle(document.documentElement).getPropertyValue('--bg').trim()"), "#14161B");
    assert.equal(await page.eval("document.querySelector('meta[name=theme-color]').content"), "#14161B");
});

test("the app starts offline from the service worker cache", async t => {
    const page = await app(t);
    await page.waitFor("navigator.serviceWorker.controller || false", 30000).catch(async () => {
        await page.reload();
        await page.waitFor("navigator.serviceWorker.controller", 30000);
    });
    await page.waitFor("caches.open('reci').then(c => c.keys()).then(k => k.length >= 15)", 30000);
    await page.offline(true);
    await page.reload();
    assert.ok(await page.eval("!!document.querySelector('.headword, .article-title')"));
});
