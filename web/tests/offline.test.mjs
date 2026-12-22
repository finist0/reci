// The offline copy has every module and reference, not the word lists. Usage: node --test web/tests/offline.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import {createHash} from "node:crypto";
import { dirname, resolve, relative } from "node:path";
import { fileURLToPath } from "node:url";
import { winterArtwork, winterThemes } from "../v216/theme.js";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const workerSource = enabled => readFileSync(resolve(WEB, enabled ? "sw-import.js" : "sw.js"), "utf-8");

// CORE as the service worker builds it, as paths relative to web/.
const core = (() => {
    const enabled = workerSource(true);
    const assets = JSON.parse(enabled.match(/const ASSETS = ("[^"]*");/)[1]);
    const list = new Function("ASSETS", `return ${enabled.match(/const CORE = (\[[\s\S]*?\]);/)[1]}`)(assets);
    return new Set(list.map(p => relative(WEB, resolve(WEB, p))));
})();

const modules = readdirSync(resolve(WEB, "v216"),{recursive:true}).filter(f => /\.m?js$/.test(f));

// The modules a module imports, statically or on first use (import("./x.js")).
const importsOf = file => {
    const src = readFileSync(resolve(WEB, "v216", file), "utf-8");
    return [...src.matchAll(/(?:\bfrom\s*|\bimport\s*\(\s*|\bimport\s+)["'](\.[^"']+)["']/g)].map(m => m[1]);
};

test("the published module bytes match their offline generation",() => {
    const recorded = JSON.parse(workerSource(true).match(/const integrity = (\{[\s\S]*?\});/)[1]);
    for (const path of [...core].filter(p => p.startsWith("v216/") || p === "index.html" || p === "style.css")) {
        const hash = createHash("sha256").update(readFileSync(resolve(WEB,path))).digest("base64");
        assert.equal(recorded[path],"sha256-"+hash,path);
    }
    assert.equal(recorded["./"],recorded["index.html"]);
});

test("the enabled worker includes the shipped dictionary", () => {
    assert.ok(core.has("index.html"));
    assert.ok(core.has("v216/app.js"));
    assert.ok(core.has("../app/app/src/main/assets/decks.json"));
});

test("every module of the app is cached", () => {
    assert.ok(modules.length > 10);
    for (const f of modules) assert.ok(core.has("v216/" + f), `v216/${f} is not in the enabled offline copy`);
});

test("every module imported is cached, also one loaded on first use", () => {
    const seen = new Set();
    for (const f of modules) {
        for (const spec of importsOf(f)) {
            const path = relative(WEB, resolve(WEB, "v216", dirname(f), spec));
            seen.add(path);
            assert.ok(core.has(path), `${path}, imported by v216/${f}, is not in the enabled offline copy`);
        }
    }
    assert.ok(seen.has("v216/grammar.js") && seen.has("v216/picture.js"), [...seen].join());
    const page = readFileSync(resolve(WEB, "index.html"), "utf-8");
    for (const m of page.matchAll(/<script[^>]*src="([^"]+)"/g)) assert.ok(core.has(m[1]), `${m[1]} of index.html is not in CORE`);
});

test("the reference of every deck that has one is cached", () => {
    const decks = JSON.parse(readFileSync(resolve(WEB, "../app/app/src/main/assets/decks.json"), "utf-8"));
    assert.ok(decks.some(d => d.grammar));
    for (const d of decks.filter(x => x.grammar)) {
        const path = "../app/app/src/main/assets/" + d.grammar;
        assert.ok(core.has(path), `${d.grammar} of ${d.id} is not in the enabled offline copy`);
    }
});

test("winter artwork is WebP and is cached on first use, not at install", () => {
    const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/winter-themes.json"), "utf-8"));
    assert.deepEqual(Object.keys(winterThemes), fixture.modes);
    for (const mode of fixture.modes) {
        const path = winterArtwork(mode);
        assert.ok(path.endsWith(".webp"), path);
        assert.ok(!core.has(path), `${path} must not be in the enabled offline copy`);
        const head = readFileSync(resolve(WEB, path)).subarray(0, 12);
        assert.equal(head.subarray(0, 4).toString("latin1"), "RIFF", path);
        assert.equal(head.subarray(8, 12).toString("latin1"), "WEBP", path);
    }
});

test("both registration URLs install the complete graph before activation", async () => {
    assert.match(workerSource(false), /importScripts\("\.\/sw-import.js"\)/);
    const handlers = {};
    let fail = true, activated = false;
    const worker = {location:new URL("https://example.org/web/sw.js"),
        addEventListener:(name,fn) => handlers[name] = fn,
        skipWaiting:() => { activated = true; }};
    const caches = {open:async name => {
        assert.notEqual(name,"reci");
        return {addAll:async files => {
            assert.ok(files.some(req => req.url.endsWith("/v216/anki/library-backup.js") && req.integrity.startsWith("sha256-")));
            if (fail) throw Error("incomplete");
        }};
    }};
    new Function("self","caches",workerSource(true))(worker,caches);
    const install = () => new Promise((ok,no) => handlers.install({waitUntil:p => p.then(ok,no)}));
    await assert.rejects(install(),/incomplete/);
    assert.equal(activated,false);
    fail = false;
    await install();
    assert.equal(activated,false,"an open released tab must finish before the new worker activates");
});

test("activation reloads the pages it claims from a released installation",async () => {
    for (const released of [true,false]) {
        const handlers = {}, location = new URL("https://example.org/web/sw.js"), navigated = [];
        let claimed = false;
        // The navigation waits for activation, so activation must not wait for it.
        const page = {url:"https://example.org/web/?controlled=1",navigate:url => { navigated.push(url); return new Promise(() => {}); }};
        const clients = {claim:async () => { claimed = true; },matchAll:async options => {
            assert.deepEqual(options,{type:"window"});
            return claimed ? [page] : [];
        }};
        const caches = {match:async (url,{cacheName}) =>
            released && cacheName === "reci" && url === "https://example.org/web/js/app.js" ? new Response("") : undefined};
        new Function("self","caches",workerSource(true))({location,clients,addEventListener:(name,fn) => handlers[name] = fn},caches);
        await new Promise((ok,no) => handlers.activate({waitUntil:p => p.then(ok,no)}));
        assert.deepEqual(navigated,released ? [page.url] : []);
    }
});

test("data-only publications refresh the installed dictionary, UI and build metadata",async () => {
    const handlers = {}, location = new URL("https://example.org/web/sw.js");
    const self = {location,addEventListener:(name,fn) => handlers[name] = fn};
    const records = new Map();
    const cache = {match:async url => new Response(records.get(url)),
        put:async (url,response) => records.set(url,await response.text())};
    let online = true;
    const fetch = async () => { if (!online) throw Error("offline"); return new Response("corrected"); };
    new Function("self","caches","fetch",workerSource(true))(self,{open:async () => cache},fetch);
    async function read(url) {
        let response, update;
        handlers.fetch({request:new Request(url),respondWith:p => { response = p; },waitUntil:p => { update = p; }});
        const text = await (await response).text();
        await update;
        return text;
    }
    for (const path of ["src/main/assets/words.json","src/main/assets/ui.json","build.gradle.kts"]) {
        const url = new URL("../app/app/"+path,location).href;
        records.set(url,"installed");
        online = true;
        assert.equal(await read(url),"installed");
        online = false;
        assert.equal(await read(url),"corrected");
        assert.equal(records.get(url),"corrected");
    }
});

test("a shared deck arriving at its job fragment opens the current shell, not a released page",async () => {
    const handlers = {}, location = new URL("https://example.org/web/sw.js");
    const shell = new URL("./",location).href;
    // A cache matches without the fragment, as the Cache API does.
    const cacheOf = page => ({match:async key => (typeof key === "string" ? key : key.url).split("#")[0] === shell ? new Response(page) : undefined, put:async () => {}});
    const caches = {open:async name => cacheOf(name === "reci" ? "released" : "current")};
    new Function("self","caches","fetch",workerSource(true))({location,addEventListener:(name,fn) => handlers[name] = fn},caches,async () => new Response("network"));
    let response;
    handlers.fetch({request:new Request(shell + "#import=job"),respondWith:p => { response = p; },waitUntil:() => {}});
    assert.equal(await (await response).text(),"current");
});
