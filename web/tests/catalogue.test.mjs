// The catalogue of Anki decks: what is read of dict/catalogue.json and what the messages say, by
// tests/catalogue.json, and what happens to the copy kept of it. Usage: node --test web/tests/catalogue.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import * as C from "../v225/catalogue.js";

const read = path => readFileSync(new URL("../../" + path, import.meta.url), "utf-8");
const shared = JSON.parse(read("tests/catalogue.json"));
const list = (...decks) => JSON.stringify({ format: 1, decks });
const byId = id => shared.good.find(d => d.id === id);
const ids = decks => decks && decks.map(d => d.id);

test("the good entries are read as they are", () => assert.deepEqual(C.parse(list(...shared.good)), shared.good));

for (const { name, change } of shared.bad) test("an entry is dropped: " + name, () => {
    const deck = { ...shared.good[0], ...change };
    // Only the licence is null in a good entry: here null stands for a field left out.
    for (const k in change) if (change[k] === null) delete deck[k];
    assert.deepEqual(C.parse(list(deck)), []);
});

for (const { name, file, ids: want } of shared.files) test("the list: " + name, () =>
    assert.deepEqual(ids(C.parse(JSON.stringify(file))), want));

test("a text that is not JSON is no list", () => assert.equal(C.parse("<html>"), null));

test("every deck published is read, and its interface labels are translated", () => {
    const text = read("dict/catalogue.json"), decks = C.parse(text);
    assert.equal(decks.length, JSON.parse(text).decks.length);
    const ui = JSON.parse(read("app/app/src/main/assets/ui.json"));
    for (const label of [...Object.values(C.PROBLEMS), ...Object.values(C.KINDS)]) assert.ok(ui[label]?.sr && ui[label].en, label);
    for (const d of decks) assert.ok(C.KINDS[d.kind], d.id);
});

test("a page fetches only what the other site lets it read", () =>
    assert.deepEqual(ids(shared.good.filter(C.direct)), shared.direct.web));

const { names, decks: pairs, lists } = shared.filters;
const decksOf = list => list.map((pair, id) => ({ id, learn: pair.split("-")[0], from: pair.split("-")[1] }));
const all = decksOf(pairs);
const by = ui => [tag => names[ui][tag], new Intl.Collator(ui).compare];
const entries = list => list.map(([tag, n]) => `${tag}=${n}`);

test("the decks go by the names of their languages, and each menu offers what the other filter leaves", () => {
    for (const row of lists) {
        const filter = { learn: row.filter[0], from: row.filter[1] }, what = `${row.ui} ${row.filter}`;
        for (const side of ["learn", "from"]) assert.deepEqual(entries(C.languages(all, side, filter, ...by(row.ui))), row[side], `${what}: ${side}`);
        assert.deepEqual(ids(C.listed(all, filter, ...by(row.ui))), row.shown, what);
    }
});

test("no choice of a filter leads to an empty list, and its count is that of the list", () => {
    const [name, compare] = by("ru"), seen = new Set(), next = [C.NO_FILTER];
    for (let filter; (filter = next.pop());) {
        if (seen.has(JSON.stringify(filter))) continue;
        seen.add(JSON.stringify(filter));
        for (const side of ["learn", "from"]) {
            const options = C.languages(all, side, filter, name, compare);
            assert.ok(options.some(([tag]) => tag === filter[side]), "the present value is an entry of the menu");
            for (const [tag, n] of options) {
                const chosen = { ...filter, [side]: tag };
                assert.ok(n > 0 && C.listed(all, chosen, name, compare).length === n, JSON.stringify(chosen));
                next.push(chosen);
            }
        }
    }
    assert.ok(seen.size > new Set(pairs).size);
});

test("the named fields give the mapping, or nothing without the word and the meaning", () => {
    for (const { fields, want } of shared.mapping) assert.deepEqual(C.mapping(shared.good[0], fields), want);
    assert.equal(C.mapping(shared.good[1], ["Serbian", "English"]), null);
});

test("only a file gone for everyone is told of by itself", () => {
    for (const { error, status, want } of shared.gone) assert.equal(C.gone(error, status), want, error + " " + status);
    for (const { step, reason, want } of shared.problem) assert.equal(C.problemOf(step, reason), want, step);
});

test("the messages to the developer", () => {
    for (const { deck, problem, comment, text } of shared.flag) assert.equal(C.flagText(byId(deck), problem, comment), text);
    for (const { text, ...said } of shared.offer) assert.equal(C.offerText(said), text);
    for (const { typed, sent } of shared.languages) assert.equal(C.languageText(typed), sent, typed);
});

test("a deck of the catalogue is known by its id or its address", () => {
    for (const { address, id, want } of shared.known) assert.equal(C.known(shared.good, address, id)?.id ?? null, want, address + " " + id);
});

test("an imported deck is offered unless it came from the catalogue", () => {
    for (const { origin, want } of shared.own) assert.equal(C.own(shared.good, origin), want, origin);
});

test("the longest message is within the server's 4000 characters", () => {
    const long = "ш".repeat(C.LONGEST), deck = { ...shared.good[0], title: "ш".repeat(256), file: "https://github.com/" + "a".repeat(900) };
    assert.ok(C.flagText(deck, "dead", long).length <= 4000);
    assert.ok(C.offerText({ link: long, learn: C.languageText(long), from: C.languageText(long), comment: long }).length <= 4000);
});

test("the hash of a file", async () =>
    assert.equal(await C.sha256(new Blob(["abc"])), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));

// The part of the Cache API load() uses.
function fakeStore() {
    const kept = new Map();
    return { kept, open: async () => ({ put: async (url, res) => void kept.set(url, await res.text()),
        match: async url => (kept.has(url) ? new Response(kept.get(url)) : undefined) }) };
}
const url = "../dict/catalogue.json";
const answer = (body, status = 200) => async () => new Response(body, { status });

test("a fresh list is shown and kept, past the service worker", async () => {
    const store = fakeStore();
    let asked;
    const get = async (...args) => { asked = args; return new Response(list(shared.good[0])); };
    assert.deepEqual(await C.load({ get, store }), { decks: [shared.good[0]], kept: false });
    assert.deepEqual([asked[0], asked[1].cache], [url, "no-store"]);
    assert.equal(store.kept.get(url), list(shared.good[0]));
});

test("without a fresh list the kept one stands in and stays", async () => {
    const newer = JSON.stringify({ format: 2, decks: [] });
    for (const get of [async () => { throw new TypeError("offline"); }, answer("gone", 404), answer("<html>"), answer(newer)]) {
        const store = fakeStore();
        store.kept.set(url, list(shared.good[2]));
        assert.deepEqual(await C.load({ get, store }), { decks: [shared.good[2]], kept: true });
        assert.equal(store.kept.get(url), list(shared.good[2]));
        assert.deepEqual([await C.kept({ store }), await C.kept({ store: fakeStore() })], [[shared.good[2]], []]);
        assert.equal(await C.load({ get, store: fakeStore() }), null);
    }
});

test("a browser that keeps nothing still shows a fresh list", async () => {
    for (const store of [undefined, { open: async () => { throw new DOMException("denied", "SecurityError"); } }]) {
        assert.equal((await C.load({ get: answer(list(shared.good[0])), store })).decks.length, 1);
        assert.equal(await C.load({ get: answer("", 500), store }), null);
    }
});
