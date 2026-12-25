// The unsaved word lists kept in the browser, as ListDraftTest.kt and ListDraftsTests.swift check
// them on the phones. Usage: node --test web/tests/list-drafts.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";

const storage = new Map();
let full = false;
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => { if (full) throw new DOMException("full", "QuotaExceededError"); storage.set(k, String(v)); },
    removeItem: k => storage.delete(k),
};
// A page after a reload: the module starts anew over the same storage.
let loads = 0;
const page = () => import(`../v222/list-drafts.js?${++loads}`);

const rows = [
    {word:"кућа", meanings:["дом", "здание"], example:"Ово је [кућа].", exampleTr:"Это \"дом\".", note:"", origin:"deck"},
    {word:"pospanko", meanings:[], example:"", exampleTr:"", note:"", origin:""},
];
const made = {pair:"sr_ru", name:"К пятнице", text:"ђак\nмолим – пожалуйста", rows};
const empty = pair => ({pair, name:"", text:"", rows:[]});

test("a list is read back whole after a reload, in its own pair, until it is dropped", async () => {
    (await page()).keep(made);
    const next = await page();
    assert.deepEqual(next.open("sr_ru"), made);
    assert.deepEqual(next.open("sr_en"), empty("sr_en"));
    next.keep({...made, rows:rows.slice(0, 1)});
    assert.deepEqual((await page()).open("sr_ru").rows, rows.slice(0, 1));
    next.drop("sr_ru");
    assert.deepEqual((await page()).open("sr_ru"), empty("sr_ru"));
    assert.equal(storage.size, 0);
});

test("a list the browser has no room for stays while the page lives", async () => {
    const drafts = await page();
    drafts.keep({...made, name:"раньше"});
    full = true;
    drafts.keep(made);
    assert.deepEqual(drafts.open("sr_ru"), made, "newer than the stored one");
    assert.equal((await page()).open("sr_ru").name, "раньше", "the last stored one stays");
    full = false;
    drafts.drop("sr_ru");
    assert.deepEqual(drafts.open("sr_ru"), empty("sr_ru"));
});

test("a record that cannot be read gives a new list and is replaced", async () => {
    const drafts = await page();
    drafts.keep(made);
    const [key] = storage.keys();
    for (const record of ["", '{"name":"К пят', "null", "{}", "7", '{"name":"","text":"","rows":{}}',
        '{"name":"","text":"","rows":[null]}', '{"name":"","text":"","rows":[{"word":"кућа"}]}']) {
        storage.set(key, record);
        assert.deepEqual(drafts.open("sr_ru"), empty("sr_ru"), record);
        drafts.keep(made);
        assert.deepEqual(drafts.open("sr_ru"), made, record);
    }
});

test("a record without its pair opens under the pair it was kept for", async () => {
    const drafts = await page();
    drafts.keep(made);
    const [key] = storage.keys();
    storage.set(key, JSON.stringify({...made, pair:undefined}));
    assert.deepEqual(drafts.open("sr_ru"), made);
});
