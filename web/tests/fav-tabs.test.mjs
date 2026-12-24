// Two tabs over one storage and one library: what «Учить только их» replaced in one pair outlives
// what the other tab writes for its own.

import { test, after } from "node:test";
import assert from "node:assert/strict";
import { cpSync, mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { pathToFileURL } from "node:url";
import { mergePreview } from "../v218/import-library.js";

const read = name => readFileSync(new URL("../" + name, import.meta.url), "utf8");
const storage = new Map();
globalThis.localStorage = { getItem: k => storage.get(k) ?? null, setItem: (k, v) => storage.set(k, v), removeItem: k => storage.delete(k) };
globalThis.document = { addEventListener() {} };
globalThis.fetch = async url => ({ ok: true, json: async () => JSON.parse(read(url)), text: async () => read(url) });

// Each tab has modules of its own.
const dir = mkdtempSync(join(tmpdir(), "reci-tabs-"));
after(() => rmSync(dir, { recursive: true }));
async function openTab(name) {
    cpSync(new URL("../v218", import.meta.url), join(dir, name), { recursive: true });
    const load = file => import(pathToFileURL(join(dir, name, file)));
    return { R: await load("repo.js"), S: await load("store.js") };
}

const state = { families: [mergePreview({ id: "f", name: "Travel", learned: "sr", translation: "ru", cards: [], sections: [] },
    { cards: [{ guid: "g", notetypeId: "1", noteId: "1", word: "воз", meaning: "поезд", sections: [{ id: "1", name: "Travel" }] }] })],
progress: new Map(), selections: new Map(), revision: 1 };
const channels = [];
let told = [];
function connection() {
    const channel = {};
    channels.push(channel);
    const db = {
        channel,
        snapshot: async choose => { choose?.(state.families); return structuredClone(state); },
        revision: async () => state.revision,
        select: async (l, t, ids) => {
            state.selections.set(JSON.stringify([l, t]), ids);
            for (const c of channels) if (c !== channel) told.push(c.onmessage?.({ data: "study" }));
        },
        initializeSelection: async (l, t, ids) => {
            const key = JSON.stringify([l, t]);
            if (!state.selections.has(key)) await db.select(l, t, ids);
            return state.selections.get(key);
        },
    };
    return db;
}
const heard = async () => { const all = told; told = []; await Promise.all(all); };

const a = await openTab("a"), b = await openTab("b");

async function start() {
    channels.length = 0;
    storage.clear();
    storage.set("reci.prefs", JSON.stringify({ deck: "sr-ru" }));
    state.selections.clear();
    for (const tab of [a, b]) {
        tab.S.rereadBackup();
        await tab.R.load(connection());
    }
    await heard();
    await a.R.setCategories(["L2"], 0);
    await a.R.learnFavOnly();
    await heard();
}

async function reload(tab, deck) {
    await tab.S.prefsWritten();
    tab.S.rereadBackup();
    await tab.R.load(connection());
    await tab.R.switchDeck(deck);
}

for (const [name, act] of [
    ["opens the other pair", () => b.R.switchDeck("sr-en")],
    ["learns only the favourites of the other pair", async () => {
        await b.R.switchDeck("sr-en");
        await b.R.setCategories(["L5"], 0);
        await b.R.learnFavOnly();
    }],
]) test("a tab keeps its way back when another one " + name, async () => {
    await start();
    await act();
    await b.S.prefsWritten();
    await heard();
    assert.deepEqual(a.R.favSaved(), ["L2"]);
    await reload(a, "sr-ru");
    assert.deepEqual(a.R.categories(), ["M:fav"]);
    assert.deepEqual(a.R.favSaved(), ["L2"]);
});

test("a tab goes back to what another one replaced last in the same pair", async () => {
    await start();
    assert.deepEqual(b.R.favSaved(), ["L2"]);
    await a.R.learnFavSaved();
    await a.R.setCategories(["L5"], 0);
    await a.R.learnFavOnly();
    await heard();
    assert.deepEqual(b.R.favSaved(), ["L5"]);
    await b.R.learnFavSaved();
    await heard();
    assert.deepEqual(a.R.categories(), ["L5"]);
});

// Tab a without imported decks: its settings wait for a lock of the browser, given by the test.
// `next` lets one waiting write through, `event` is a write of another tab.
async function withLock(fn) {
    const families = state.families;
    state.families = [];
    const own = Object.getOwnPropertyDescriptor(globalThis, "navigator");
    const gates = [], heardStorage = [];
    let gated = false, tail = Promise.resolve();
    const request = (name, write) => {
        const gate = gated ? new Promise(ok => gates.push(ok)) : null;
        return (tail = tail.then(() => gate).then(write));
    };
    Object.defineProperty(globalThis, "navigator", { configurable: true, value: { locks: { request } } });
    globalThis.addEventListener = (type, f) => type === "storage" && heardStorage.push(f);
    const settled = () => new Promise(setImmediate);
    const next = async () => { gates.shift()(); await settled(); };
    const event = async () => {
        for (const f of heardStorage) f({ key: "reci.prefs", newValue: storage.get("reci.prefs") });
        await settled();
    };
    try {
        storage.set("reci.prefs", JSON.stringify({ deck: "sr-ru" }));
        state.selections.clear();
        a.S.rereadBackup();
        await a.R.load(connection());
        a.R.setCategories(["L2"], 0);
        await a.S.prefsWritten();
        gated = true;
        await fn({ next, event });
        while (gates.length) await next();
        await a.S.prefsWritten();
        await event();
        assert.deepEqual(a.R.favSaved(), ["L2"]);
        assert.deepEqual(JSON.parse(storage.get("reci.prefs"))["favBefore."], ["L2"]);
    } finally {
        state.families = families;
        delete globalThis.addEventListener;
        Object.defineProperty(globalThis, "navigator", own);
    }
}

test("a tab keeps its way back when another one writes a setting before this one could", () =>
    withLock(async ({ event }) => {
        a.R.learnFavOnly();
        assert.deepEqual(a.R.favSaved(), ["L2"]);
        await event();
        assert.deepEqual(a.R.favSaved(), ["L2"]);
    }));

test("a tab keeps a way back made while an earlier write of its own waits", () =>
    withLock(async ({ next, event }) => {
        a.S.setPref("wordSize", 50);
        await event();
        a.R.learnFavOnly();
        assert.deepEqual(a.R.favSaved(), ["L2"]);
        await next();
        assert.deepEqual(a.R.favSaved(), ["L2"]);
        await event();
        assert.deepEqual(a.R.favSaved(), ["L2"]);
    }));
