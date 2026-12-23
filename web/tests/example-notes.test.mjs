// Notes on examples, over tests/example-notes.json, which test_build_example_notes.py,
// ExampleNotesTest.kt and the ReciCore tests run too, and the loader against a fake site.
// Usage: node --test web/tests/example-notes.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const fixture = JSON.parse(readFileSync(resolve(ROOT, "tests/example-notes.json"), "utf-8"));
const N = await import("../v216/example-notes.js");
const deck = { id: "sr-ru", target: "sr" };
const HOUR = 3600 * 1000;

// A fake site: the files by name, the requests made, and whether they went past the cache.
function fakeSite() {
    const site = { files: new Map(), gets: [], clock: new Date(2026, 11, 2, 9).getTime() };
    site.publish = () => {
        site.files.set("sr-ru/index.json", fixture.index);
        for (const [s, text] of Object.entries(fixture.shards)) site.files.set(`sr-ru/${s}.json`, text);
    };
    site.notes = N.createNotes({
        base: "",
        now: () => site.clock,
        get: async (url, init) => {
            site.gets.push(url + (init?.cache === "no-store" ? " no-store" : ""));
            const body = site.files.get(url);
            return { ok: body !== undefined, text: async () => body };
        },
    });
    return site;
}

test("the shared normalization, ids and shards", () => {
    for (const [given, want] of fixture.normalize) assert.equal(N.normalize(given), want);
    for (const c of fixture.ids) {
        assert.equal(N.noteId(c.key, c.sentence), c.id);
        assert.equal(N.shardOf(c.key), c.shard);
    }
});

test("the shared bad files are refused", () => {
    for (const text of fixture.badIndexes) assert.equal(N.parseIndex(text), null, text);
    for (const text of fixture.badShards) assert.equal(N.parseShard(text, "sr"), null, text);
    assert.ok(N.parseIndex(fixture.index));
});

test("the shared lookups through the site", async () => {
    const s = fakeSite();
    s.publish();
    assert.equal(await s.notes.check(deck), true);
    for (const c of fixture.lookups) {
        assert.equal(s.notes.has(deck, c.key, c.sentence), c.note !== null, c.sentence);
        assert.equal(await s.notes.note(deck, c.key, c.sentence), c.note, c.sentence);
    }
    // An example without a note asks the site for nothing.
    assert.deepEqual(s.gets.filter(g => !/(c0|d8)\.json$/.test(g)), ["sr-ru/index.json"]);
});

test("nothing is known before the index is read", async () => {
    const s = fakeSite();
    s.publish();
    const c = fixture.lookups[0];
    assert.equal(s.notes.has(deck, c.key, c.sentence), false);
    assert.equal(await s.notes.note(deck, c.key, c.sentence), null);
    assert.deepEqual(s.gets, []);
});

test("a shard kept by the browser that is not the one the index names is asked past the cache", async () => {
    const s = fakeSite();
    s.publish();
    await s.notes.check(deck);
    const c = fixture.lookups[0];
    s.files.set("sr-ru/d8.json", fixture.shards.d8 + " ");
    assert.equal(await s.notes.note(deck, c.key, c.sentence), null);
    assert.deepEqual(s.gets.slice(1), ["sr-ru/d8.json", "sr-ru/d8.json no-store"]);
    s.publish();
    assert.equal(await s.notes.note(deck, c.key, c.sentence), c.note);
});

test("the index is fetched once a day", async () => {
    const s = fakeSite();
    s.publish();
    assert.equal(await s.notes.check(deck), true);
    assert.equal(await s.notes.check(deck), false);
    s.clock += 6 * HOUR;
    assert.equal(await s.notes.check(deck), false);
    assert.equal(s.gets.length, 1);
    s.clock += 24 * HOUR;
    assert.equal(await s.notes.check(deck), false);
    assert.equal(s.gets.length, 2);
});

test("a failed fetch is tried again an hour later", async () => {
    const s = fakeSite();
    assert.equal(await s.notes.check(deck), false);
    s.clock += HOUR / 2;
    await s.notes.check(deck);
    assert.equal(s.gets.length, 1);
    s.clock += HOUR / 2 + 60_000;
    s.publish();
    assert.equal(await s.notes.check(deck), true);
    assert.equal(s.gets.length, 2);
    assert.equal(s.notes.has(deck, "да", "Хоћу [да] идем кући."), true);
});

test("a broken index keeps the one read", async () => {
    const s = fakeSite();
    s.publish();
    await s.notes.check(deck);
    s.files.set("sr-ru/index.json", "not json");
    s.clock += 24 * HOUR;
    assert.equal(await s.notes.check(deck), false);
    assert.equal(s.notes.has(deck, "да", "Хоћу [да] идем кући."), true);
});

test("every note the site serves is found by the loader", async () => {
    const source = readFileSync(resolve(ROOT, "data/example-notes/sr-ru.jsonl"), "utf-8").split("\n").filter(Boolean).map(l => JSON.parse(l));
    const s = N.createNotes({ base: "", get: async url => ({ ok: true, text: async () => readFileSync(resolve(ROOT, "dict/notes", url), "utf-8") }) });
    assert.equal(await s.check(deck), true);
    for (const n of source) {
        assert.equal(s.has(deck, n.key, n.sr), true, n.sr);
        assert.equal(await s.note(deck, n.key, n.sr), n.note, n.sr);
    }
});
