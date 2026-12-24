// The offline copy has every module and reference, not the word lists. Usage: node --test web/tests/offline.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import {createHash} from "node:crypto";
import { dirname, resolve, relative } from "node:path";
import { fileURLToPath } from "node:url";
import { winterArtwork, winterThemes } from "../v218/theme.js";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const workerSource = enabled => readFileSync(resolve(WEB, enabled ? "sw-import.js" : "sw.js"), "utf-8");

// CORE as the service worker builds it, as paths relative to web/.
const core = (() => {
    const enabled = workerSource(true);
    const assets = JSON.parse(enabled.match(/const ASSETS = ("[^"]*");/)[1]);
    const list = new Function("ASSETS", `return ${enabled.match(/const CORE = (\[[\s\S]*?\]);/)[1]}`)(assets);
    return new Set(list.map(p => relative(WEB, resolve(WEB, p))));
})();

const modules = readdirSync(resolve(WEB, "v218"),{recursive:true}).filter(f => /\.m?js$/.test(f));

// The modules a module imports, statically or on first use (import("./x.js")).
const importsOf = file => {
    const src = readFileSync(resolve(WEB, "v218", file), "utf-8");
    return [...src.matchAll(/(?:\bfrom\s*|\bimport\s*\(\s*|\bimport\s+)["'](\.[^"']+)["']/g)].map(m => m[1]);
};

test("the published module bytes match their offline generation",() => {
    const recorded = JSON.parse(workerSource(true).match(/const integrity = (\{[\s\S]*?\});/)[1]);
    for (const path of [...core].filter(p => p.startsWith("v218/") || p === "index.html" || p === "style.css")) {
        const hash = createHash("sha256").update(readFileSync(resolve(WEB,path))).digest("base64");
        assert.equal(recorded[path],"sha256-"+hash,path);
    }
    assert.equal(recorded["./"],recorded["index.html"]);
});

test("the enabled worker includes the shipped dictionary", () => {
    assert.ok(core.has("index.html"));
    assert.ok(core.has("v218/app.js"));
    assert.ok(core.has("../app/app/src/main/assets/decks.json"));
});

test("every module of the app is cached", () => {
    assert.ok(modules.length > 10);
    for (const f of modules) assert.ok(core.has("v218/" + f), `v218/${f} is not in the enabled offline copy`);
});

test("every module imported is cached, also one loaded on first use", () => {
    const seen = new Set();
    for (const f of modules) {
        for (const spec of importsOf(f)) {
            const path = relative(WEB, resolve(WEB, "v218", dirname(f), spec));
            seen.add(path);
            assert.ok(core.has(path), `${path}, imported by v218/${f}, is not in the enabled offline copy`);
        }
    }
    assert.ok(seen.has("v218/grammar.js") && seen.has("v218/picture.js"), [...seen].join());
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
            assert.ok(files.some(req => req.url.endsWith("/v218/anki/library-backup.js") && req.integrity.startsWith("sha256-")));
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

// The Cache API in memory: stored maps a cache name to its entries, URL to text.
function cacheStorage(stored) {
    const key = request => typeof request === "string" ? request : request.url;
    const entries = name => stored[name] ??= new Map();
    const cacheOf = name => ({match:async request => entries(name).has(key(request)) ? new Response(entries(name).get(key(request))) : undefined,
        put:async (request,response) => { entries(name).set(key(request),await response.text()); },
        delete:async request => entries(name).delete(key(request))});
    return {keys:async () => Object.keys(stored),open:async name => cacheOf(name),delete:async name => delete stored[name],
        match:async (request,{cacheName}) => stored[cacheName] && cacheOf(cacheName).match(request)};
}

test("activation reloads the pages it claims from a released installation, also on a full storage",async () => {
    for (const [released,full] of [[true,false],[false,false],[true,true]]) {
        const handlers = {}, registration = {}, location = new URL("https://example.org/web/sw.js"), navigated = [];
        let claimed = false;
        // The navigation waits for activation, so activation must not wait for it.
        const page = {id:"page",url:"https://example.org/web/?controlled=1",navigate:url => { navigated.push(url); return new Promise(() => {}); }};
        const clients = {claim:async () => { claimed = true; },matchAll:async options => {
            if (!options.includeUncontrolled) assert.deepEqual(options,{type:"window"});
            return options.includeUncontrolled || claimed ? [page] : [];
        }};
        const caches = cacheStorage({"reci-shell-216-0000000000000000":new Map([["https://example.org/web/","earlier"]]),
            ...(released ? {reci:new Map([["https://example.org/web/js/app.js",""]])} : {})});
        if (full) caches.open = async () => { throw new DOMException("full","QuotaExceededError"); };
        new Function("self","caches",workerSource(true))({location,clients,registration,addEventListener:(name,fn) => handlers[name] = fn},caches);
        await new Promise((ok,no) => handlers.activate({waitUntil:p => p.then(ok,no)}));
        assert.ok(claimed);
        assert.deepEqual(navigated,released ? [page.url] : []);
    }
});

// An earlier shell of this scope, one of another scope on the same origin, the
// released installation, the current shell and a cache of nobody known.
function shells(location) {
    const current = workerSource(true).match(/const CACHE = "([^"]+)";/)[1];
    const scope = new URL("./",location).href, other = new URL("../other/",location).href;
    return {current,stored:{"reci-shell-216-0000000000000000":new Map([[scope,"earlier"]]),
        "reci-shell-216-1111111111111111":new Map([[other,"another scope"]]),
        reci:new Map([[scope,"released"]]),[current]:new Map([[scope,"current"]]),other:new Map([[scope,"else"]])}};
}

test("an activation with no page alive drops the earlier shells of its own scope only",async () => {
    const handlers = {}, registration = {}, location = new URL("https://example.org/web/sw.js");
    const {current,stored} = shells(location);
    const clients = {claim:async () => {},matchAll:async () => []};
    new Function("self","caches",workerSource(true))({location,clients,registration,addEventListener:(name,fn) => handlers[name] = fn},cacheStorage(stored));
    await new Promise((ok,no) => handlers.activate({waitUntil:p => p.then(ok,no)}));
    assert.deepEqual(Object.keys(stored).sort(),[current,"other","reci","reci-shell-216-1111111111111111"].sort());
});

test("the pages alive at activation keep the earlier shells until a navigation finds them gone",async () => {
    const handlers = {}, registration = {}, location = new URL("https://example.org/web/sw.js");
    const {current,stored} = shells(location);
    // A page opened by a forced refresh is alive but not controlled.
    let alive = [{id:"old",url:"https://example.org/web/"}];
    const clients = {claim:async () => {},matchAll:async options => options.includeUncontrolled ? alive : []};
    new Function("self","caches","fetch",workerSource(true))({location,clients,registration,addEventListener:(name,fn) => handlers[name] = fn},
        cacheStorage(stored),async () => new Response("network"));
    await new Promise((ok,no) => handlers.activate({waitUntil:p => p.then(ok,no)}));
    const earlier = Object.keys(stored).sort();
    assert.ok(earlier.includes("reci-shell-216-0000000000000000"));
    // The navigation request of a page, which a Request built here cannot be.
    async function navigate(url) {
        const work = [];
        handlers.fetch({request:{url,method:"GET",mode:"navigate",cache:"default"},respondWith:() => {},waitUntil:p => work.push(p)});
        await Promise.all(work);
    }
    alive = [...alive,{id:"new",url:"https://example.org/web/"}];
    await navigate("https://example.org/web/");
    assert.deepEqual(Object.keys(stored).sort(),earlier);
    // A newer worker installs its shell while those pages live. The site went back to the earlier
    // build, so the shell of that build is one the waiting worker needs too.
    stored["reci-shell-216-2222222222222222"] = new Map([[new URL("./",location).href,"newer"]]);
    alive = alive.slice(1);
    for (const state of ["installing","waiting"]) {
        registration[state] = {};
        await navigate("https://example.org/web/");
        assert.ok(stored["reci-shell-216-0000000000000000"],state);
        delete registration[state];
    }
    await navigate("https://example.org/web/#import=job");
    assert.deepEqual(Object.keys(stored).sort(),
        [current,"other","reci","reci-shell-216-1111111111111111","reci-shell-216-2222222222222222"].sort());
    assert.deepEqual([...stored[current].keys()],[new URL("./",location).href]);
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

test("an activation overtaken by a newer worker leaves the earlier shells to a later navigation",async () => {
    const handlers = {}, registration = {installing:{}}, location = new URL("https://example.org/web/sw.js");
    const {stored} = shells(location);
    const clients = {claim:async () => {},matchAll:async () => []};
    new Function("self","caches","fetch",workerSource(true))({location,clients,registration,addEventListener:(name,fn) => handlers[name] = fn},
        cacheStorage(stored),async () => new Response("network"));
    await new Promise((ok,no) => handlers.activate({waitUntil:p => p.then(ok,no)}));
    assert.ok(stored["reci-shell-216-0000000000000000"]);
    delete registration.installing;
    let work;
    handlers.fetch({request:{url:"https://example.org/web/",method:"GET",mode:"navigate",cache:"default"},respondWith:() => {},waitUntil:p => { work = p; }});
    await work;
    assert.ok(!stored["reci-shell-216-0000000000000000"]);
});

test("a page or module missing from the shell comes from the network",async () => {
    const handlers = {}, location = new URL("https://example.org/web/sw.js");
    new Function("self","caches","fetch",workerSource(true))({location,addEventListener:(name,fn) => handlers[name] = fn},
        cacheStorage({}),async () => new Response("network"));
    for (const path of ["./","v218/app.js"]) {
        let response;
        handlers.fetch({request:new Request(new URL(path,location)),respondWith:p => { response = p; },waitUntil:() => {}});
        assert.equal(await (await response).text(),"network",path);
    }
});
