// Edits of the words of one's own deck: the rules by the shared cases, the store over a database in
// memory, and the backup of what comes out. Usage: node --test web/tests/deck-edits.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { ImportLibrary, learnedKey } from "../v225/import-library.js";
import { revised, renamed, shownMeaning } from "../v225/deck-edits.js";
import { encode, readLibrary } from "../v225/anki/library-backup.js";

const f = JSON.parse(readFileSync(new URL("../../tests/deck-edits.json", import.meta.url), "utf8"));
const card = ([id, source, ...texts], i) => {
    const sections = texts.pop();
    return {id, source:source === "t:" ? "t:" + JSON.stringify(texts) : source, fields:texts, sections, family:"deck", ordinal:2 * i};
};
const sections = f.deck.sections.map(([id, source, name], ordinal) => ({id, source, name, family:"deck", ordinal}));
const cards = f.deck.cards.map(card);
const counter = () => { let n = 0; return () => "new" + ++n; };
const line = c => [c.id, c.source.startsWith("t:") ? "t:" : c.source, ...c.fields, c.sections];

for (const c of f.cases) test(c.name, () => {
    const before = structuredClone({cards, sections});
    const run = () => revised({cards, sections}, c.edit, f.learned, counter());
    if (c.error) assert.throws(run, {message:c.error});
    else {
        const out = run(), want = f.deck.cards.map(r => Object.hasOwn(c.after, r[0]) ? c.after[r[0]] : r).filter(Boolean);
        for (const [id, row] of Object.entries(c.after)) if (row && !cards.some(k => k.id === id)) want.push(row);
        assert.deepEqual(out.cards.map(line), want);
        assert.deepEqual(out.cards.filter(k => !cards.includes(k)).map(k => k.id), c.written);
        assert.deepEqual(out.sources.map(([, to]) => to), c.sources);
        assert.deepEqual(out.sections.map(s => s.id), c.sections ?? sections.map(s => s.id));
        assert.equal(out.added, c.added ?? 0);
        const order = out.cards.map(k => k.ordinal);
        assert.deepEqual(order, [...new Set(order)].sort((a, b) => a - b), "a place of its own for each card");
    }
    assert.deepEqual({cards, sections}, before, "the rows read are not touched");
});

test("a field for editing shows the translation without its marks", () => {
    for (const [id, text] of Object.entries(f.shownMeanings)) assert.equal(shownMeaning(cards.find(c => c.id === id).fields[1]), text);
});

for (const c of f.renames) test(c.name, () => {
    const rows = c.sections.map((name, i) => ({id:"S:" + i, name}));
    const next = new Map(renamed(rows, c.from, c.to).map(s => [s.id, s.name]));
    assert.deepEqual(rows.map(s => next.get(s.id) ?? s.name), c.after);
});

// The library over stores in memory. A transaction that fails leaves them as they were.
function library() {
    const bytes = cards.flatMap(c => c.fields).reduce((n, s) => n + new TextEncoder().encode(s).length, 0);
    const family = {id:"deck", name:f.deck.name, learned:"sr", translation:"ru", size:bytes, created:0, mapping:{}};
    let data = {families:new Map([["deck", family]]), cards:new Map(cards.map(c => [c.id, c])), sections:new Map(sections.map(s => [s.id, s])),
        progress:new Map(cards.map(c => [c.id, {fav:c.id === "I:1", seen:3, state:1}])), selections:new Map(),
        metadata:new Map([["revision", 5], ["count", cards.length], ["bytes", bytes], ...cards.map(c => [learnedKey(c.id), 1700000000000])]),
        notes:new Map([["deck\n", {origin:"words.apkg"}], ...cards.map(c => ["deck\n" + c.source, {of:c.id}])])};
    const answer = result => { const req = {result}; queueMicrotask(() => req.onsuccess?.()); return req; };
    const db = Object.create(ImportLibrary.prototype);
    db.transaction = async (_, fn) => {
        const next = structuredClone(data);
        const store = rows => ({
            get:k => answer(rows.get(k)), getAll:() => answer([...rows.values()]), getAllKeys:() => answer([...rows.keys()]),
            put:(v, k) => void rows.set(k, structuredClone(v)), delete:k => void rows.delete(k),
            index:() => {
                const of = id => [...rows].filter(([, v]) => v.family === id);
                return {getAll:id => answer(of(id).map(([, v]) => v)), count:id => answer(of(id).length), openCursor(id) {
                    const list = of(id).map(([, v]) => v), req = {};
                    const step = () => queueMicrotask(() => {
                        const value = list.shift();
                        req.result = value && {value, continue:step};
                        req.onsuccess();
                    });
                    step();
                    return req;
                }};
            }});
        const out = await fn(Object.fromEntries(Object.entries(next).map(([k, rows]) => [k, store(rows)])));
        data = next;
        return out;
    };
    return {db, data:() => data};
}
const restored = data => {
    const family = {...data.families.get("deck"), cards:[...data.cards.values()], sections:[...data.sections.values()]};
    return readLibrary(new Blob([encode({snapshot:{families:[family], progress:data.progress}, languages:["sr"],
        route:{learned:"sr", translation:"ru", translations:{}}, scopes:[{app:"reci", progress:{}}]})]));
};
const total = data => [...data.cards.values()].flatMap(c => c.fields).reduce((n, s) => n + Buffer.byteLength(s), 0);

test("an edit keeps the progress and the star, and what is removed takes its own along", async () => {
    const {db, data} = library(), old = data();
    const want = f.stored, added = await db.revise("deck", want.edit, 5);
    const now = data(), fresh = [...now.cards.values()].at(-1);
    assert.equal(added, want.added);
    assert.equal(fresh.family, "deck");
    assert.deepEqual([...now.progress], want.kept.map(id => [id, old.progress.get(id)]));
    assert.deepEqual([...now.metadata.keys()].filter(k => k.startsWith("learned:")), want.kept.map(learnedKey));
    const notes = [...now.notes].filter(([k]) => k !== "deck\n");
    assert.equal(now.notes.get("deck\n").origin, "words.apkg");
    assert.deepEqual(Object.fromEntries(notes.map(([k, v]) => [v.of, k.slice(5).replace(/^g:.{36}$/, "g:new")])), want.notes);
    for (const [k, v] of notes) assert.equal(k, "deck\n" + now.cards.get(v.of).source, "the note of a card goes with its new source");
    const family = now.families.get("deck");
    assert.deepEqual([now.metadata.get("revision"), now.metadata.get("count"), now.metadata.get("bytes"), family.size],
        [6, want.cards, total(now), total(now)]);
    assert.ok(family.rowBudget > 0);
    const {data:read} = await restored(now);
    assert.deepEqual(read.cards.map(([, c]) => [c.id, c.source, c.fields]), [...now.cards.values()].map(c => [c.id, c.source, c.fields]));
    assert.equal(read.progress.find(([id]) => id === "I:1")[1].fav, true);
});

test("an edit that changes nothing or is refused leaves the library as it was", async () => {
    const {db, data} = library(), old = structuredClone(data());
    assert.equal(await db.revise("deck", {changed:[{id:"I:1", word:"кућа"}], added:[{word:"kuća", meaning:"дом"}]}, 5), 0);
    await assert.rejects(db.revise("deck", {removed:["I:1"]}, 4), {message:"staleRevision"});
    await assert.rejects(db.revise("gone", {removed:["I:1"]}, 5), {message:"staleRevision"});
    await assert.rejects(db.revise("deck", {changed:[{id:"I:1", word:""}], removed:["I:2"]}, 5), {message:"emptyWord"});
    await assert.rejects(db.revise("deck", {changed:[{id:"I:1", word:"я".repeat(65537)}]}, 5), {message:"limit"});
    assert.deepEqual(data(), old);
});

test("a deck emptied to one section is still read from a backup", async () => {
    const {db, data} = library();
    await db.revise("deck", {removed:["I:1", "I:2"]}, 5);
    assert.deepEqual([...data().sections.keys()], ["S:b"]);
    assert.deepEqual((await restored(data())).data.sections.map(([id]) => id), ["S:b"]);
});

test("a new name goes to the only section too, and the sizes are told without the cards", async () => {
    const {db, data} = library(), to = "К субботе";
    await db.rename("deck", to, 5);
    assert.deepEqual([...data().sections.values()].map(s => s.name), sections.map(s => s.name));
    await db.rename("deck", f.deck.name, 6);
    await db.revise("deck", {removed:["I:1", "I:2"]}, 7);
    const {rowBudget} = data().families.get("deck");
    await db.rename("deck", to, 8);
    assert.deepEqual([...data().sections.values()].map(s => s.name), [to]);
    assert.equal(data().families.get("deck").name, to);
    assert.equal(data().families.get("deck").rowBudget - rowBudget, 6 * (Buffer.byteLength(to) - Buffer.byteLength(f.deck.name)));
    assert.deepEqual(await db.sizes(), new Map([["deck", 2]]));
});
