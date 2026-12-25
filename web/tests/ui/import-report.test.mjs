// A card of an imported deck: its studied word highlighted, and its report with what the app knows
// of the deck prefilled, against a fake server.

import { test } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

async function app(t) {
    const server = await serve();
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    return [page, server];
}

const raw = "Front: zar\nBack: <b>surely</b> [1]";

// One card in a family "Dictionary" from a link, its note kept as the reader keeps it.
async function seed(page, guid = "zar") {
    await page.eval(`(async (raw, guid) => {
        const {ImportLibrary} = await import("./v223/import-library.js");
        const {deflateSync} = await import("./v223/vendor/anki/fflate.mjs");
        const db = await ImportLibrary.open();
        try {
            const note = {type:"Basic",fields:["Front","Back",null,null,null],raw:deflateSync(new TextEncoder().encode(raw))};
            const card = {guid,word:"zar",meaning:"surely",example:"[Zar] ne \\\\[1\\\\]?",exampleTranslation:"Isn't it?",report:note,
                sections:[{id:"s",name:"Dictionary"}]};
            await db.commit({id:"course",name:"Dictionary",learned:"sr",translation:"en",origin:"https://example.org/deck.apkg"},
                {cards:[card]},await db.revision());
            const [family] = (await db.snapshot()).families;
            await (await import("./v223/repo.js")).importChanged({...family,sections:family.sections.map(s => s.id)});
        } finally { db.channel?.close(); db.db.close(); }
    })(${JSON.stringify(raw)}, ${JSON.stringify(guid)})`);
    await page.waitFor('document.querySelector("[data-imported-text] .headword")?.textContent === "zar"');
}

const sent = page => page.eval('document.querySelector("[data-report-sent]").textContent');
const field = (page, name) => page.eval(`document.querySelector('[data-input="${name}"]').value`);

test("an imported example shows its marked word highlighted and its own brackets as text", async t => {
    const [page] = await app(t);
    await seed(page);
    assert.equal(await page.eval('document.querySelector(".example .sr-text").textContent'), "Zar ne [1]?");
    assert.equal(await page.eval('document.querySelector(".example .sr-text .hl").textContent'), "Zar");
});

test("a card of an imported deck is reported with its source prefilled, each part to edit or leave out", async t => {
    const [page, server] = await app(t);
    await seed(page);
    await page.tap('[data-act="report"]');
    await page.waitFor('document.querySelector("[data-report-sent]") && document.querySelector(".picture-thumb")');
    assert.deepEqual(await page.eval("[...document.querySelectorAll('[data-act=problem]')].map(b => b.dataset.arg)"),
        ["parse", "translation", "example", "other"]);
    assert.equal(await field(page, "reportdeck"), "Dictionary");
    assert.equal(await field(page, "reportsource"), "https://example.org/deck.apkg");
    assert.equal(await field(page, "reporttype"), "Basic · Слово: Front, Перевод: Back");
    assert.equal(await page.eval('document.querySelector("[data-act=reportraw]").getAttribute("aria-checked")'), "true");
    assert.match(await page.eval('document.querySelector("[data-act=reportraw]").textContent'), /Приложить исходную запись \(1 КБ\)/);
    assert.equal(await sent(page), "Вместе с сообщением уйдёт: снимок карточки, название колоды, откуда колода, тип записи и поля, " +
        "исходная запись, слово карточки и её ключ в колоде, версия приложения, устройство и настройки.");
    assert.doesNotMatch(await page.text(), /не отправляются/);
    await page.tap('[data-act="reportrawopen"]');
    await page.waitFor('document.querySelector(".raw-note")');
    assert.equal(await page.eval('document.querySelector(".raw-note").textContent'), raw);
    await page.tap('[data-act="reportraw"]');
    await page.waitFor('document.querySelector("[data-act=reportraw]").getAttribute("aria-checked") === "false"');
    assert.doesNotMatch(await sent(page), /исходная запись/);
    await page.eval(`(() => {
        const input = document.querySelector('[data-input="reportsource"]');
        input.value = "";
        input.dispatchEvent(new Event("input", {bubbles: true}));
    })()`);
    assert.doesNotMatch(await sent(page), /откуда колода/);
    await page.tap('[data-act="unattach"]');
    await page.waitFor('!document.querySelector(".picture-thumb")');
    assert.doesNotMatch(await sent(page), /снимок/);
    await page.tap('[data-act="reportraw"]');
    await page.tap('[data-act="problem"][data-arg="parse"]');
    await page.tap('[data-act="sendreport"]');
    for (const end = Date.now() + 20000; !server.posts.some(p => p.kind === "feedback") && Date.now() < end;) await page.sleep(50);
    const m = server.posts.find(p => p.kind === "feedback").body;
    assert.deepEqual([m.kind, m.text, m.image], ["card", undefined, undefined]);
    assert.deepEqual(m.card, { key: "g:zar", word: "zar", problem: "parse",
        imported: { deck: "Dictionary", type: "Basic · Слово: Front, Перевод: Back", raw } });
});

test("a report sends the card's snapshot unless removed", async t => {
    const [page, server] = await app(t);
    await seed(page, null);
    await page.tap('[data-act="report"]');
    await page.waitFor('document.querySelector(".picture-thumb")');
    // Without ids in the deck, the key of the card is the start of its text.
    assert.match(await sent(page), /слово карточки и начало её текста/);
    await page.tap('[data-act="problem"][data-arg="example"]');
    await page.tap('[data-act="sendreport"]');
    for (const end = Date.now() + 20000; !server.posts.some(p => p.kind === "feedback") && Date.now() < end;) await page.sleep(50);
    const m = server.posts.find(p => p.kind === "feedback").body;
    assert.equal(m.image.type, "image/jpeg");
    assert.equal(m.card.imported.source, "https://example.org/deck.apkg");
    assert.ok(m.card.key.startsWith('t:["zar","surely"'), m.card.key);
});

test("the notes of a family go with it, and a library of the first version opens with its data", async t => {
    const [page] = await app(t);
    const result = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./v223/import-library.js");
        const name = "notes-fixture";
        const old = await new Promise((ok, fail) => {
            const req = indexedDB.open(name, 1);
            req.onupgradeneeded = () => {
                for (const s of ["families", "cards", "sections", "progress", "selections", "metadata"]) {
                    const store = req.result.createObjectStore(s);
                    if (s === "cards" || s === "sections") store.createIndex("family", "family");
                }
            };
            req.onsuccess = () => ok(req.result);
            req.onerror = () => fail(req.error);
        });
        old.close();
        const db = await ImportLibrary.open({open: (n, version) => indexedDB.open(name, version)}, false);
        const id = await db.commit({name: "D", learned: "sr", translation: "en", origin: "deck.apkg"},
            {cards: [{guid: "a", word: "a", meaning: "b", sections: [{id: "s", name: "S"}], report: {type: "T", fields: [], raw: new Uint8Array([3, 0])}}]},
            await db.revision());
        const card = (await db.snapshot()).families[0].cards[0].id;
        const report = await db.report(card);
        const count = () => db.transaction("readonly", s => new Promise(ok => { const r = s.notes.count(); r.onsuccess = () => ok(r.result); }));
        const before = await count();
        await db.delete(id, await db.revision());
        return [report.key, report.deck, report.origin, report.note.type, report.note.raw, before, await count(), await db.report(card)];
    })()`);
    assert.deepEqual(result, ["g:a", "D", "deck.apkg", "T", "", 2, 0, null]);
});
