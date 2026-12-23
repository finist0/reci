import {test} from "node:test";
import assert from "node:assert/strict";
import {launch,serve} from "./chrome.mjs";
import {openSettings} from "./settings-navigation.mjs";

// The browser's voices are the test's: fakeVoices, set before a voiceschanged event. Speech
// only records the text and the name of the voice.
const voices = `window.fakeVoices = []; window.spoken = [];
    speechSynthesis.getVoices = () => window.fakeVoices;
    window.SpeechSynthesisUtterance = class { constructor(text) { this.text = text; } };
    speechSynthesis.speak = u => window.spoken.push([u.text, u.voice?.name ?? null]);`;

async function app(t) {
    const server = await serve();
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.send("Page.addScriptToEvaluateOnNewDocument",{source:voices});
    await page.open(server.url);
    return page;
}

const setVoices = (page,list) => page.eval(`window.fakeVoices = ${JSON.stringify(list)}; speechSynthesis.dispatchEvent(new Event("voiceschanged"))`);
const speaker = "[data-imported-text] .speak";
const head = 'document.querySelector("[data-imported-text] .headword")?.textContent';

async function importGerman(page) {
    await page.waitFor('document.querySelector(".meanings-box .meaning")');
    const cards = ["Haus","Baum"].map((word,i) => ({guid:word,noteId:String(i),word,meaning:"house tree".split(" ")[i],sections:[{id:"a",name:"German"}]}));
    await page.eval(`(async cards => {
        const {ImportLibrary} = await import("./v216/import-library.js");
        const db = await ImportLibrary.open();
        try {
            await db.commit({id:"course",name:"German",learned:"de",translation:"en"},{cards},await db.revision());
            const f = (await db.snapshot()).families.find(f => f.id === "course");
            await (await import("./v216/repo.js")).importChanged({...f,sections:f.sections.map(s => s.id)});
        } finally { db.channel?.close(); db.db.close(); }
    })(${JSON.stringify(cards)})`);
    await page.waitFor(head);
}

test("an imported card has a speaker only with a voice of the device for its language",async t => {
    const page = await app(t);
    await importGerman(page);
    assert.equal(await page.eval(`!!document.querySelector(${JSON.stringify(speaker)})`),false);
    await setVoices(page,[{name:"de-net",lang:"de-DE",localService:false},{name:"fr-loc",lang:"fr-FR",localService:true}]);
    assert.equal(await page.eval(`!!document.querySelector(${JSON.stringify(speaker)})`),false);
    await openSettings(page);
    assert.match(await page.eval('document.getElementById("app").innerText'),/Нет голоса этого языка на устройстве/);
    await page.tap('[data-act="back"]');

    await setVoices(page,[{name:"de-net",lang:"de-DE",localService:false},{name:"de-loc",lang:"de_DE",localService:true}]);
    await page.waitFor(`document.querySelector(${JSON.stringify(speaker)})`);
    await page.tap(speaker);
    assert.deepEqual(await page.eval("window.spoken.at(-1)"),[await page.eval(head),"de-loc"]);
    await openSettings(page);
    await page.tap('[data-act="testvoice"]');
    assert.deepEqual(await page.eval("window.spoken.at(-1)"),["Deutsch","de-loc"]);
});

test("an imported card speaks at once only with a voice of the device",async t => {
    const page = await app(t);
    await importGerman(page);
    await page.eval('(async () => (await import("./v216/store.js")).setPref("autoSpeak",true))()');
    await setVoices(page,[{name:"de-net",lang:"de-DE",localService:false}]);
    const before = await page.eval(head);
    await page.tap('[data-act="next"]');
    await page.waitFor(`${head} !== ${JSON.stringify(before)}`);
    assert.deepEqual(await page.eval("window.spoken"),[]);

    await setVoices(page,[{name:"de-loc",lang:"de-DE",localService:true}]);
    const shown = await page.eval(head);
    await page.tap('[data-act="next"]');
    await page.waitFor(`${head} !== ${JSON.stringify(shown)}`);
    assert.deepEqual(await page.eval("window.spoken"),[[await page.eval(head),"de-loc"]]);
});

// The shipped Serbian deck may speak in any voice; an imported Serbian card in it only in one of
// the device, here a Croatian one, which gets the Latin text.
test("an imported card of a shipped language needs a voice of the device too",async t => {
    const page = await app(t);
    await page.waitFor('document.querySelector(".meanings-box .meaning")');
    await page.eval(`(async () => {
        const {ImportLibrary} = await import("./v216/import-library.js");
        const db = await ImportLibrary.open();
        try {
            await db.commit({id:"course",name:"Serbian",learned:"sr",translation:"en"},
                {cards:[{guid:"kuca",word:"kuća",meaning:"house",sections:[{id:"s",name:"Serbian"}]}]},await db.revision());
            const [family] = (await db.snapshot()).families;
            await (await import("./v216/repo.js")).importChanged({...family,sections:family.sections.map(s => s.id)});
        } finally { db.channel?.close(); db.db.close(); }
    })()`);
    await page.waitFor(`${head} === "kuća"`);
    await setVoices(page,[{name:"sr-net",lang:"sr-RS",localService:false}]);
    assert.equal(await page.eval(`!!document.querySelector(${JSON.stringify(speaker)})`),false);
    await openSettings(page);
    await page.tap('[data-act="testvoice"]');
    assert.deepEqual(await page.eval("window.spoken.at(-1)"),["Добар дан","sr-net"]);
    await page.tap('[data-act="back"]');

    await setVoices(page,[{name:"sr-net",lang:"sr-RS",localService:false},{name:"hr-loc",lang:"hr-HR",localService:true}]);
    await page.waitFor(`document.querySelector(${JSON.stringify(speaker)})`);
    await page.tap(speaker);
    assert.deepEqual(await page.eval("window.spoken.at(-1)"),["kuća","hr-loc"]);
});
