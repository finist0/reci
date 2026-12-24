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

async function app(t,prepare = () => {}) {
    const server = await serve();
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.send("Page.addScriptToEvaluateOnNewDocument",{source:voices});
    await prepare(page);
    await page.open(server.url);
    return page;
}

const voicesCome = list => `window.fakeVoices = ${JSON.stringify(list.map(v => ({voiceURI:v.name,...v})))}; speechSynthesis.dispatchEvent(new Event("voiceschanged"))`;
const setVoices = (page,list) => page.eval(voicesCome(list));
const speaker = "[data-imported-text] .speak";
const head = 'document.querySelector("[data-imported-text] .headword")?.textContent';

async function importGerman(page) {
    await page.waitFor('document.querySelector(".meanings-box .meaning")');
    const cards = ["Haus","Baum"].map((word,i) => ({guid:word,noteId:String(i),word,meaning:"house tree".split(" ")[i],sections:[{id:"a",name:"German"}]}));
    await page.eval(`(async cards => {
        const {ImportLibrary} = await import("./v220/import-library.js");
        const db = await ImportLibrary.open();
        try {
            await db.commit({id:"course",name:"German",learned:"de",translation:"en"},{cards},await db.revision());
            const f = (await db.snapshot()).families.find(f => f.id === "course");
            await (await import("./v220/repo.js")).importChanged({...f,sections:f.sections.map(s => s.id)});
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

    await setVoices(page,[{name:"de-net",lang:"de-DE",localService:false},{name:"de-loc",lang:"de-DE",localService:true}]);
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
    await page.eval('(async () => (await import("./v220/store.js")).setPref("autoSpeak",true))()');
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
        const {ImportLibrary} = await import("./v220/import-library.js");
        const db = await ImportLibrary.open();
        try {
            await db.commit({id:"course",name:"Serbian",learned:"sr",translation:"en"},
                {cards:[{guid:"kuca",word:"kuća",meaning:"house",sections:[{id:"s",name:"Serbian"}]}]},await db.revision());
            const [family] = (await db.snapshot()).families;
            await (await import("./v220/repo.js")).importChanged({...family,sections:family.sections.map(s => s.id)});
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

// Browsers on Android call every voice local, so none of them says the text of an imported deck.
test("in a browser on Android an imported card has no speaker and is not said",async t => {
    const page = await app(t,async page => {
        const {userAgent} = await page.send("Browser.getVersion");
        await page.send("Emulation.setUserAgentOverride",{userAgent:userAgent.replace(/\([^)]*\)/,"(Linux; Android 10; K)"),acceptLanguage:"ru-RU"});
    });
    await importGerman(page);
    await setVoices(page,[{name:"German Germany",lang:"de_DE",localService:true}]);
    assert.equal(await page.eval(`!!document.querySelector(${JSON.stringify(speaker)})`),false);
    await page.eval('(async () => (await import("./v220/store.js")).setPref("autoSpeak",true))()');
    const before = await page.eval(head);
    await page.tap('[data-act="next"]');
    await page.waitFor(`${head} !== ${JSON.stringify(before)}`);
    await openSettings(page);
    assert.match(await page.eval('document.getElementById("app").innerText'),/В этом браузере слова импортированных колод не произносятся/);
    await page.tap('[data-act="testvoice"]');
    assert.deepEqual(await page.eval("window.spoken"),[]);
});

// The voices come while the page reads its first file: nothing is there to draw yet.
test("the voices of the browser may come before the cards are loaded",async t => {
    const page = await app(t,page => page.send("Page.addScriptToEvaluateOnNewDocument",{source:`{
        const load = window.fetch;
        window.fetch = async (...args) => {
            if (!window.voicesCame) {
                window.voicesCame = true;
                speechSynthesis.dispatchEvent(new Event("voiceschanged"));
                await new Promise(done => setTimeout(done));
            }
            return load(...args);
        };
    }`}));
    await page.waitFor('document.querySelector(".meanings-box .meaning")');
    assert.equal(await page.eval("window.voicesCame"),true);
    assert.deepEqual(page.errors,[]);
});

// The nodes stay the same ones, so that a press or a selection on them lives on.
test("voices that come late change only the speaker of an imported card",async t => {
    const page = await app(t);
    const german = [{name:"de-loc",lang:"de-DE",localService:true}];
    // Whether the node is the same after the event. In one turn, as what else draws the card, such
    // as a word index that comes in, may come between two.
    const keeps = (selector,list) => page.eval(`(async () => {
        const before = document.querySelector(${JSON.stringify(selector)});
        ${voicesCome(list)};
        await null;
        return !!before && before === document.querySelector(${JSON.stringify(selector)});
    })()`);
    await page.waitFor('document.querySelector(".meanings-box .meaning")');
    assert.equal(await keeps(".card-scroll",german),true);
    await setVoices(page,[]);

    await importGerman(page);
    assert.equal(await keeps("[data-imported-text] .headword",german),true);
    assert.equal(await page.eval(`document.querySelectorAll(${JSON.stringify(speaker)}).length`),1);
    assert.equal(await keeps(speaker,[...german,{name:"fr-loc",lang:"fr-FR",localService:true}]),true);
    await page.tap(speaker);
    assert.deepEqual(await page.eval("window.spoken.at(-1)"),[await page.eval(head),"de-loc"]);
    await setVoices(page,[]);
    assert.equal(await page.eval(`!!document.querySelector(${JSON.stringify(speaker)})`),false);
});

// The showing is saved some time after the card is drawn. In one turn, so that the card is looked at
// before the save ends; refreshLibrary waits for it.
test("the saved showing of an imported card does not draw it anew",async t => {
    const page = await app(t);
    await importGerman(page);
    const [counted,same,shown,settings] = await page.eval(`(async () => {
        const R = await import("./v220/repo.js");
        await R.refreshLibrary();
        const before = R.todayCount(), word = () => document.querySelector("[data-imported-text] .headword");
        document.querySelector('[data-act="next"]').click();
        await null;
        const drawn = word();
        await R.refreshLibrary();
        const same = !!drawn && drawn === word(), counted = R.todayCount() - before;
        // The settings count the cards of the day, and are drawn anew.
        document.querySelector('[data-act="next"]').click();
        await null;
        document.querySelector('[data-act="settings"]').click();
        await R.refreshLibrary();
        await null;
        return [counted,same,R.todayCount(),document.getElementById("app").innerText];
    })()`);
    assert.equal(counted,1);
    assert.equal(same,true);
    assert.match(settings,new RegExp("(^|\\D)" + shown + " сегодня"));
});
