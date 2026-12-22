import test from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";

// The prefs and the progress are written in library transactions that an unloading page never
// finishes; a reload must not find the card's lastShown saved and its showing lost.
test("a showing is saved no later than the lastShown that marks it",async () => {
    const disk = new Map();
    globalThis.localStorage = {getItem:k => disk.get(k) ?? null,setItem:(k,v) => disk.set(k,v),removeItem:k => disk.delete(k)};
    globalThis.fetch = async url => {
        const text = readFileSync(new URL("../"+url,import.meta.url),"utf8");
        return {json:async () => JSON.parse(text),text:async () => text};
    };
    // Readwrite transactions on one store run in the order they were opened.
    const queue = [];
    const idb = {transaction:() => {
        const tx = {objectStore:() => ({get:() => { const request = {}; queue.push(() => { request.onsuccess(); tx.oncomplete(); }); return request; }})};
        return tx;
    }};
    const db = {
        db:idb,channel:{},revision:async () => 1,
        snapshot:async choose => { choose([]); return {families:[],revision:1,progress:new Map(),selections:new Map()}; },
    };
    const R = await import("../v216/repo.js");
    await R.load(db);
    while (queue.length) queue.shift()();
    R.step(1);
    const w = R.current();
    assert.ok(R.markShown(w));
    // The page lives on long enough for the writes opened so far, and no longer.
    for (const run of queue.splice(0)) run();
    assert.ok(JSON.parse(disk.get("reci.prefs")).lastShown.startsWith(w.key+"#"));
    assert.equal(JSON.parse(disk.get("reci.progress") ?? "{}")[w.key]?.seen,1);
});
