// An installed 2.15 PWA hands its progress to 2.16 in place. Usage: node --test web/tests/upgrade.test.mjs

import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";

const storage = new Map();
let quota = Infinity;
const bytes = () => [...storage].reduce((n,[k,v]) => n + 2 * (k.length + v.length),0);
globalThis.localStorage = {
    getItem:k => storage.get(k) ?? null,
    setItem(k,v) {
        const before = storage.get(k);
        storage.set(k,String(v));
        if (bytes() <= quota) return;
        if (before === undefined) storage.delete(k); else storage.set(k,before);
        throw new DOMException("quota","QuotaExceededError");
    },
    removeItem:k => storage.delete(k)
};
globalThis.document = {addEventListener() {},visibilityState:"visible"};

const html = readFileSync(new URL("../index.html",import.meta.url),"utf8");
const script = html.match(/<script type="module">([\s\S]*?)<\/script>/)[1].replace("await import(module)","load(module)");
const AsyncFunction = (async () => {}).constructor;

// Runs the inline entry of index.html against a browser state.
async function enter({url = "https://example.org/web/",controller = null,registration = null,graph = null}) {
    const seen = {loaded:null,replaced:null,reloads:0,message:null,url:null,events:{}};
    const navigator = {serviceWorker:{
        get controller() { return controller; },
        getRegistration:async () => registration,
        addEventListener:(name,fn) => { seen.events[name] = fn; }
    }};
    const fetch = async () => {
        if (graph === "offline") throw TypeError("offline");
        return graph ? new Response(graph) : new Response("",{status:404});
    };
    const location = {href:url,replace:u => { seen.replaced = String(u); },reload:() => { seen.reloads++; }};
    const doc = {querySelector:() => ({set textContent(v) { seen.message = v; }})};
    const history = {state:null,replaceState:(s,t,u) => { seen.url = String(u); }};
    await new AsyncFunction("navigator","location","fetch","document","history","load",script)(
        navigator,location,fetch,doc,history,module => { seen.loaded = module; });
    seen.switchTo = async (worker,answer) => { controller = worker; graph = answer; await seen.events.controllerchange(); };
    return seen;
}

test("a fresh install starts the new graph directly",async () => {
    const page = await enter({});
    assert.equal(page.loaded,"./v223/app.js");
    assert.equal(page.replaced,null);
});

test("a forced refresh beside a released worker re-enters its scope instead of starting 2.16",async () => {
    const released = {scriptURL:"https://example.org/web/sw.js"};
    const first = await enter({registration:{active:released}});
    assert.equal(first.loaded,null);
    assert.equal(first.replaced,"https://example.org/web/?controlled=1");
    const again = await enter({url:first.replaced,registration:{active:released}});
    assert.equal(again.loaded,null);
    assert.equal(again.replaced,null,"one reload only");
    assert.match(again.message,/Закройте вкладки/);
    for (const graph of [null,"offline"]) {
        const reloaded = await enter({url:first.replaced,controller:released,registration:{active:released},graph});
        assert.equal(reloaded.loaded,"./js/app.js");
        assert.equal(reloaded.url,"https://example.org/web/");
    }
    const current = await enter({controller:released,registration:{active:released},graph:"v223"});
    assert.equal(current.loaded,"./v223/app.js");
});

test("a fresh page leaves a released worker that claims it",async () => {
    const page = await enter({});
    await page.switchTo({},"v223");
    assert.equal(page.reloads,0);
    await page.switchTo({},null);
    assert.equal(page.reloads,1);
});

test("answers on both sides of the handover share one progress record",async () => {
    storage.clear();
    quota = Infinity;
    storage.set("reci.progress",JSON.stringify({"вода":{state:1,seen:2}}));
    const released = await import("../js/store.js?released-tab");
    released.putProgress("вода",{...released.emptyProgress,state:3,seen:3});
    released.exportData();
    const current = await import("../v223/store.js?after-handover");
    assert.equal(current.getProgress("вода").state,3);
    current.putProgress("бити",{...current.emptyProgress,fav:true});
    current.exportData();
    const reopened = await import("../v223/store.js?reopened");
    assert.equal(reopened.getProgress("вода").state,3);
    assert.equal(reopened.getProgress("бити").fav,true);
    const legacy = await import("../js/store.js?legacy-reader");
    assert.equal(legacy.getProgress("бити").fav,true,"the released graph reads the same record");
    assert.deepEqual([...storage.keys()].filter(k => k.includes("progress")),["reci.progress"]);
});

test("a released tab that saves a record keeps the star of each translation",async () => {
    storage.clear();
    quota = Infinity;
    const current = await import("../v223/store.js?stars-before");
    current.putProgress("бити",current.withStar(current.emptyProgress,"en",true));
    current.exportData();
    const released = await import("../js/store.js?stars-released");
    released.putProgress("бити",{...released.getProgress("бити"),seen:4});
    released.exportData();
    const reopened = await import("../v223/store.js?stars-after");
    assert.deepEqual(reopened.getProgress("бити").favs,{en:true});
    assert.equal(reopened.getProgress("бити").seen,4);
});

test("a history that fits the quota once can still save a change",async () => {
    storage.clear();
    quota = Infinity;
    const history = {};
    for (let i = 0; i < 4000; i++) history["слово"+i] = {state:2,seen:5,last:20261201,due:20261230,step:2,phase:1,streak:3,ivl:12,ease:2500};
    storage.set("reci.progress",JSON.stringify(history));
    storage.set("reci.prefs","{}");
    quota = Math.ceil(bytes() * 1.5);
    const current = await import("../v223/store.js?near-quota");
    current.putProgress("слово7",{...current.getProgress("слово7"),fav:true});
    current.exportData();
    assert.equal(current.unsaved(),false);
    const reopened = await import("../v223/store.js?near-quota-reopened");
    assert.equal(reopened.getProgress("слово7").fav,true);
});

test("a page of 2.17 left open still saves the library, and a word it unticks has no day",async () => {
    storage.clear();
    quota = Infinity;
    const current = await import("../v223/store.js?dates-before");
    const word = {...current.emptyProgress,state:3,phase:3,ivl:7,due:1767830000000,learnedAt:1767225200000};
    current.putProgress("вода",word);
    current.putProgress("кућа",word);
    current.exportData();
    globalThis.indexedDB = {databases:async () => []};
    const {exportLibrary,readLibrary} = await import("../v217/anki/library-backup.js");
    const saved = await readLibrary(await exportLibrary());
    assert.equal(saved.scopes.get("sr-ru").progress["вода"].ivl,7);
    const records = JSON.parse(storage.get("reci.progress"));
    storage.set("reci.progress",JSON.stringify({...records,"вода":word}));
    await assert.rejects(exportLibrary(),"2.17 refuses a date inside the record");
    storage.set("reci.progress",JSON.stringify(records));

    const released = await import("../v217/store.js?dates-released");
    released.putProgress("вода",{...released.getProgress("вода"),state:0,phase:2,ivl:0,due:0});
    released.exportData();
    const reopened = await import("../v223/store.js?dates-after");
    assert.equal(reopened.getProgress("вода").learnedAt,undefined);
    assert.equal(reopened.getProgress("кућа").learnedAt,1767225200000);
});
