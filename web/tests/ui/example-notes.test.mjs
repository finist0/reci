// The "?" at an example that has a note: the note opens in its place on the card, a note that did
// not come says so and is asked for again, and an answer that comes late shows on no other card.
// The loader itself is web/tests/example-notes.test.mjs's.
// Usage: node --test web/tests/ui/example-notes.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { test } from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";
import { noteId, shardOf } from "../../v217/example-notes.js";

const words = JSON.parse(readFileSync(new URL("../../../app/app/src/main/assets/words.json", import.meta.url), "utf-8"));
const HEAD = "велики";
const examples = words.find(w => w.cyr === HEAD).examples.map(e => e.sr);
const NOTE = "«{Кућа}» женского рода.";
const DIR = "/dict/notes/sr-ru/";
const SHARD = `${DIR}${shardOf(HEAD)}.json`;

// The files of the site with a note on the first example of the card, under `text`.
function publish(files, text = NOTE) {
    const shard = JSON.stringify({ format: 1, notes: { [HEAD]: [{ sr: examples[0], note: text }] } });
    files[SHARD] = shard;
    files[DIR + "index.json"] = JSON.stringify({
        format: 1, shards: { [shardOf(HEAD)]: createHash("sha256").update(shard).digest("hex") }, ids: [noteId(HEAD, examples[0])],
    });
}

async function app(t, { prefs, files = {}, intercept } = {}) {
    if (!files[SHARD]) publish(files);
    const server = await serve({ files, intercept });
    t.after(() => server.close());
    const page = await launch(prefs ? { storage: { "reci.prefs": JSON.stringify(prefs) } } : {});
    t.after(() => page.close());
    await page.open(server.url);
    return { page, files };
}

async function card(page, word, shown = word) {
    await page.tap('[data-act="search"]');
    await page.type(word);
    await page.tap(".row-word", shown);
    await page.waitFor("document.querySelector('.headword') && document.querySelector('.lw')");
}

const ASK = ".example:nth-child(1) .ask-ex";
const asks = page => page.waitFor(`document.querySelector(${JSON.stringify(ASK)})`);
const note = page => page.eval("document.querySelector('.ex-note:not(:empty)')?.textContent ?? null");
const noteIs = (page, text) => page.waitFor(`document.querySelector('.ex-note:not(:empty)')?.textContent === ${JSON.stringify(text)}`)
    .catch(async () => assert.equal(await note(page), text));
const expanded = page => page.eval(`document.querySelector(${JSON.stringify(ASK)}).getAttribute("aria-expanded")`);

test("the «?» stands only at the example that has a note; a tap opens the note there, a second one closes it", async t => {
    const { page } = await app(t);
    await card(page, HEAD);
    await asks(page);
    assert.equal(await page.eval("document.querySelectorAll('.ask-ex').length"), 1);
    assert.equal(await page.eval(`document.querySelector(${JSON.stringify(ASK)}).getAttribute("aria-label")`), "Пояснение к примеру");
    assert.equal(await expanded(page), "false");
    assert.equal(await note(page), null);
    await page.tap(ASK);
    // The braces of the note mark its Serbian words and are not shown.
    await noteIs(page, "«Кућа» женского рода.");
    assert.equal(await expanded(page), "true");
    assert.equal(await page.eval("document.querySelector('.ex-note:not(:empty)').closest('.example') === document.querySelector('.example')"), true);
    await page.tap(ASK);
    await page.waitFor("!document.querySelector('.ex-note:not(:empty)')");
    assert.equal(await expanded(page), "false");
});

test("a Serbian word of a note opens its card, and the note is still open on the way back", async t => {
    const { page } = await app(t);
    await card(page, HEAD);
    await asks(page);
    await page.tap(ASK);
    await noteIs(page, "«Кућа» женского рода.");
    await page.waitFor("document.querySelector('.ex-note .lw')");
    await page.tap(".ex-note .lw");
    await page.waitFor("import('./v217/data.js').then(D => D.copied(document.querySelector('.headword')?.textContent ?? '') === 'кућа')");
    assert.equal(await note(page), null);
    await page.tap('[data-act="back"]');
    await asks(page);
    await noteIs(page, "«Кућа» женского рода.");
    assert.equal(await expanded(page), "true");
});

// A start without a deck is a first one, which picks the alphabet by the languages of the browser.
test("a note is in the script of the cards", async t => {
    const { page } = await app(t, { prefs: { deck: "sr-ru", latinFirst: true } });
    await card(page, HEAD, "veliki");
    await asks(page);
    await page.tap(ASK);
    await noteIs(page, "«Kuća» женского рода.");
});

test("a note that did not come says so, and the retry brings it", async t => {
    const files = {};
    publish(files);
    const shard = files[SHARD];
    const { page } = await app(t, { files: Object.assign(files, { [SHARD]: "not the shard" }) });
    await card(page, HEAD);
    await asks(page);
    await page.tap(ASK);
    await noteIs(page, "Не удалось загрузить пояснение Повторить");
    files[SHARD] = shard;
    await page.eval("document.querySelector('.retry-ex').focus()");
    await page.tap(".retry-ex");
    await noteIs(page, "«Кућа» женского рода.");
    // The button that had the focus is gone: it is on the «?» of the example.
    assert.equal(await page.eval("document.activeElement.className"), "ask-ex");
});

test("notes published anew while the page is open are read at the tap", async t => {
    const { page, files } = await app(t);
    await card(page, HEAD);
    await asks(page);
    publish(files, "Другое пояснение.");
    await page.tap(ASK);
    await noteIs(page, "Другое пояснение.");
});

test("the «?» of a note gone from the site goes at the tap", async t => {
    const { page, files } = await app(t);
    await card(page, HEAD);
    await asks(page);
    files[DIR + "index.json"] = JSON.stringify({ format: 1, shards: {}, ids: [] });
    files[SHARD] = "gone";
    await page.tap(ASK);
    await page.waitFor("!document.querySelector('.ask-ex')");
    assert.equal(await note(page), null);
});

test("an answer that comes while another card is open shows only on its own, on the way back", async t => {
    const held = [];
    const { page } = await app(t, {
        intercept: (req, res) => req.url.startsWith(SHARD) && held.push(res) > 0,
    });
    await card(page, HEAD);
    await asks(page);
    await page.tap(ASK);
    await noteIs(page, "…");
    await page.waitFor("document.querySelector('.example .lw')");
    await page.tap(".example .lw", "кућу");
    await page.waitFor("import('./v217/data.js').then(D => D.copied(document.querySelector('.headword')?.textContent ?? '') === 'кућа')");
    const files = {};
    publish(files);
    for (const res of held) {
        res.writeHead(200, { "content-type": "application/json" });
        res.end(files[SHARD]);
    }
    assert.ok(await page.stays("!document.querySelector('.ex-note:not(:empty), .ask-ex')", 1500));
    await page.tap('[data-act="back"]');
    await asks(page);
    await noteIs(page, "«Кућа» женского рода.");
});

for (const [name, prefs] of [["the largest text, dark", { wordSize: 72, themeMode: "palette", theme: 7 }], ["the smallest text, light", { wordSize: 28, themeMode: "palette", theme: 2 }]]) {
    test(`the «?» and the note stay inside the card: ${name}`, async t => {
        const { page } = await app(t, { prefs });
        await card(page, HEAD);
        await asks(page);
        await page.tap(ASK);
        await noteIs(page, "«Кућа» женского рода.");
        const outside = await page.eval(`(() => {
            const room = document.querySelector(".card-body").getBoundingClientRect();
            return [...document.querySelectorAll(".ask-ex, .ex-note:not(:empty), .example .sr-text")]
                .filter(e => { const b = e.getBoundingClientRect(); return b.left < room.left - 1 || b.right > room.right + 1; }).map(e => e.className);
        })()`);
        assert.deepEqual(outside, []);
        // The text is told from what is behind it.
        assert.notEqual(await page.eval("getComputedStyle(document.querySelector('.ex-note')).color"),
            await page.eval("getComputedStyle(document.querySelector('.ex-note')).backgroundColor"));
    });
}
