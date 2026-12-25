import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {launch,serve} from "./chrome.mjs";

const fixture = JSON.parse(readFileSync(new URL("../../../tests/anki/markup.json",import.meta.url)));

async function app(t) {
    const server = await serve();
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    const cards = Object.entries(fixture.cards).map(([word,c],i) =>
        ({guid:"fmt-"+i,word,meaning:c.meaning,example:c.example,note:c.note,sections:[{id:"s",name:"Formatting"}]}));
    await page.eval(`(async cards => {
        const {ImportLibrary} = await import("./v225/import-library.js");
        const db = await ImportLibrary.open();
        try {
            await db.commit({id:"fmt",name:"Formatting",learned:"sr",translation:"en"},{cards},await db.revision());
            const [family] = (await db.snapshot()).families;
            await (await import("./v225/repo.js")).importChanged({...family,sections:family.sections.map(s => s.id)});
        } finally { db.channel?.close(); db.db.close(); }
    })(${JSON.stringify(cards)})`);
    await page.waitFor('document.querySelector("[data-imported-text] .headword")?.textContent === "kuća"');
    return page;
}

test("an imported card shows the bold, italic, lines and lists of its deck, and its links open the cards of the deck",async t => {
    const page = await app(t);
    const card = "document.querySelector('[data-imported-text]')";
    assert.deepEqual(await page.eval(`[...${card}.querySelectorAll(".meaning strong, .meaning em")].map(e => e.tagName + " " + e.textContent)`),
        ["STRONG house","EM home","STRONG building"]);
    assert.equal(await page.eval(`${card}.querySelector(".useful").innerText.replace(/^.*\\n/, "")`),fixture.cards["kuća"].plainNote);
    // The links are looked up after the card is drawn.
    await page.waitFor(`!!${card}.querySelector(".useful .ilink")`);
    // A link to a card of the deck reads as a link; one to a word without a card is text.
    assert.deepEqual(await page.eval(`[...${card}.querySelectorAll(".useful .ilink")].map(e => e.textContent)`),["stan","dom"]);
    assert.ok(!(await page.eval(`${card}.innerHTML`)).includes("\u0006"));
    // The headword of the card is no link from its own example.
    assert.equal(await page.eval(`${card}.querySelectorAll(".example .lw").length`),0);
    const stan = await page.eval("import('./v225/repo.js').then(R => R.words.find(w => w.cyr === 'stan').key)");
    await page.tap(`.useful .ilink[data-arg='${JSON.stringify([stan])}']`);
    await page.waitFor('[...document.querySelectorAll(".headword")].some(e => e.textContent === "stan")');
    assert.match(await page.eval('[...document.querySelectorAll(".useful")].at(-1).innerText'),/• one room\n• two rooms/);
    assert.deepEqual(await page.eval('[...[...document.querySelectorAll(".useful")].at(-1).querySelectorAll("em")].map(e => e.textContent)'),["rooms"]);
});

test("a word of an imported example opens the card of the deck it is the headword of",async t => {
    const page = await app(t);
    const dom = await page.eval("import('./v225/repo.js').then(R => R.words.find(w => w.cyr === 'dom').key)");
    await page.waitFor('!!document.querySelector(".useful .ilink")');
    await page.tap(`.useful .ilink[data-arg='${JSON.stringify([dom])}']`);
    await page.waitFor('[...document.querySelectorAll(".headword")].some(e => e.textContent === "dom")');
    const example = '[...document.querySelectorAll(".example")].at(-1)';
    assert.deepEqual(await page.eval(`[...${example}.querySelectorAll(".lw")].map(e => e.textContent)`),
        fixture.examples[0].opens.map(([word]) => word));
    // The card stores the studied word as "[dom]" and shows it highlighted, without the brackets.
    assert.equal(await page.eval(`${example}.innerText`),fixture.cards.dom.example.replace(/[[\]]/g,""));
    assert.deepEqual(await page.eval(`[...${example}.querySelectorAll(".hl")].map(e => e.textContent)`),["dom"]);
    const pas = await page.eval("import('./v225/repo.js').then(R => R.words.find(w => w.cyr === 'pas, psa').key)");
    await page.tap(`.example .lw[data-arg='${JSON.stringify([pas])}']`);
    await page.waitFor('[...document.querySelectorAll(".headword")].some(e => e.textContent === "pas, psa")');
    // A style that runs over two senses is closed in the first and opened again in the second.
    assert.deepEqual(await page.eval('[...document.querySelectorAll(".meaning")].slice(-3).map(e => [e.textContent, !!e.querySelector("strong")])'),
        [["1dog",false],["2hound",true],["3cur",true]]);
});
