// Which news the first start after an update shows.
// Usage: node --test web/tests/

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { parse, pick, compare, begin, check, BEFORE } from "../v221/whatsnew.js";
import { VERSION } from "../v221/version.js";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");

const entries = parse([
    { version: "2.0", items: [{ text: "future" }] },
    { version: "1.10", items: [{ text: "ten" }, { text: "ten, Android only", only: ["android"] }] },
    { version: "1.8", items: [{ text: "eight, iPhone only", only: ["ios"] }] },
    { version: "1.7", items: [{ text: "seven" }, { text: "seven, web", only: ["ios", "web"] }] },
], "web");
const versions = (seen, version) => pick(entries, version, seen).map(e => e.version);

test("only the platform's items are kept", () => {
    assert.deepEqual(entries.map(e => e.version), ["2.0", "1.10", "1.7"]);
    assert.deepEqual(entries[1].items, ["ten"]);
    assert.deepEqual(entries[2].items, ["seven", "seven, web"]);
});

test("an update shows every version since the last seen, newest first", () => {
    assert.deepEqual(versions("1.6", "1.7"), ["1.7"]);
    assert.deepEqual(versions("1.6", "1.10"), ["1.10", "1.7"]);
    assert.deepEqual(versions("1.7", "1.10"), ["1.10"]);
});

test("the same version, an older one or a version without news show nothing", () => {
    assert.deepEqual(versions("1.7", "1.7"), []);
    assert.deepEqual(versions("1.10", "1.7"), []);
    assert.deepEqual(versions("1.7", "1.8"), []);
});

test("an update from before the window shows every version since", () => {
    assert.deepEqual(versions(null, "1.10"), ["1.10", "1.7"]);
});

test("a fresh start cut short before the news arrive leaves no update to tell about", () => {
    const all = [{ version: "1.7", items: [{ text: "seven" }] }];
    const start = (stored, fresh) => {
        globalThis.localStorage = { getItem: k => stored.get(k) ?? null, setItem: (k, v) => stored.set(k, v) };
        begin("1.7", fresh);
        return () => check(all, "1.7").map(e => e.version);
    };
    const fresh = new Map();
    start(fresh, true);
    assert.deepEqual(start(fresh, false)(), []);
    const old = new Map();
    start(old, false);
    assert.deepEqual(start(old, false)(), ["1.7"], "an update cut short tells its news the next time");
    assert.deepEqual(start(new Map([["reci.whatsNewSeen", "1.6"]]), true)(), ["1.7"], "a version seen before stays");
});

test("the shared file has news for the web", () => {
    const all = JSON.parse(readFileSync(resolve(ROOT, "app/app/src/main/assets/whatsnew.json"), "utf-8"));
    const web = parse(all, "web");
    assert.ok(web.length > 0);
    for (const e of web) assert.ok(compare(e.version, BEFORE) > 0, e.version);
});

test("the modules carry the version of the release", () => {
    const gradle = readFileSync(resolve(ROOT, "app/app/build.gradle.kts"), "utf-8");
    assert.equal(VERSION, gradle.match(/versionName\s*=\s*"([^"]+)"/)[1]);
});
