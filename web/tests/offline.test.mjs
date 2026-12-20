// The offline copy has every module and reference, not the word lists. Usage: node --test web/tests/offline.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { dirname, resolve, relative } from "node:path";
import { fileURLToPath } from "node:url";
import { winterArtwork, winterThemes } from "../js/theme.js";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const workerSource = enabled => readFileSync(resolve(WEB, enabled ? "sw-import.js" : "sw.js"), "utf-8");

// CORE as the service worker builds it, as paths relative to web/.
const core = (() => {
    const enabled = workerSource(true);
    const assets = JSON.parse(enabled.match(/const ASSETS = ("[^"]*");/)[1]);
    const list = new Function("ASSETS", `return ${enabled.match(/const CORE = (\[[\s\S]*?\]);/)[1]}`)(assets);
    return new Set(list.map(p => relative(WEB, resolve(WEB, p))));
})();

const modules = readdirSync(resolve(WEB, "js")).filter(f => f.endsWith(".js"));

// The modules a module imports, statically or on first use (import("./x.js")).
const importsOf = file => {
    const src = readFileSync(resolve(WEB, "js", file), "utf-8");
    return [...src.matchAll(/(?:\bfrom\s*|\bimport\s*\(\s*|\bimport\s+)["'](\.[^"']+)["']/g)].map(m => m[1]);
};

test("the enabled worker includes the shipped dictionary", () => {
    assert.ok(core.has("index.html"));
    assert.ok(core.has("js/app.js"));
    assert.ok(core.has("../app/app/src/main/assets/decks.json"));
});

test("every module of the app is cached", () => {
    assert.ok(modules.length > 10);
    for (const f of modules) assert.ok(core.has("js/" + f), `js/${f} is not in the enabled offline copy`);
});

test("every module imported is cached, also one loaded on first use", () => {
    const seen = new Set();
    for (const f of modules) {
        for (const spec of importsOf(f)) {
            const path = relative(WEB, resolve(WEB, "js", spec));
            seen.add(path);
            assert.ok(core.has(path), `${path}, imported by js/${f}, is not in the enabled offline copy`);
        }
    }
    assert.ok(seen.has("js/grammar.js") && seen.has("js/picture.js"), [...seen].join());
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

test("the service worker fetches the private library only on enabled builds", async () => {
    let shipping;
    for (const enabled of [false, true]) {
        const handlers = {};
        const files = [];
        const worker = {
            location: new URL(enabled ? "sw-import.js" : "sw.js", "https://example.org/"),
            addEventListener(name, handler) { handlers[name] = handler; },
            skipWaiting() {}
        };
        const caches = { async open() { return { addAll(paths) { files.push(...paths); } }; } };
        new Function("self", "caches", workerSource(enabled))(worker, caches);
        let installing;
        handlers.install({waitUntil(promise) { installing = promise; }});
        await installing;
        assert.ok(files.includes("js/app.js"));
        assert.equal(files.includes("js/import-library.js"), enabled);
        if (enabled) {
            for (const path of shipping) assert.ok(files.includes(path),path);
        } else {
            assert.ok(!files.some(path => /import-|vendor\/anki/.test(path)));
            shipping = files;
        }
    }
});
