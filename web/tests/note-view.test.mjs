// What the "?" of an example and the note under it show (web/v216/note-view.js), with the site
// faked: the page itself is web/tests/ui/example-notes.test.mjs's.
// Usage: node --test web/tests/note-view.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const store = new Map();
globalThis.localStorage = { getItem: k => store.get(k) ?? null, setItem: (k, v) => store.set(k, v), removeItem: k => store.delete(k) };
const fixture = JSON.parse(readFileSync(new URL("../../tests/example-notes.json", import.meta.url), "utf-8"));
const { createNoteView } = await import("../v216/note-view.js");

const deck = { id: "sr-ru", target: "sr" };
const { key, sentence, note } = fixture.lookups[0];
const FAILED = /^Не удалось загрузить пояснение <button class="retry-ex"/;

// The view over a site with the shared notes. Its answers come once `release` is called when
// `hold` is set. drawn() is over when the view has drawn once more.
function view() {
    const files = { "index.json": fixture.index, "d8.json": fixture.shards.d8 };
    const held = [];
    const s = { files, entry: {}, hold: false, release: () => held.splice(0).forEach(go => go()), redraws: [] };
    globalThis.fetch = async url => {
        const name = url.split("/").pop();
        if (s.hold) await new Promise(go => held.push(go));
        return { ok: name in files, text: async () => files[name] };
    };
    let waiting = null;
    s.drawn = () => new Promise(done => (waiting = done));
    s.v = createNoteView({
        act: (name, arg) => `data-act="${name}" data-arg="${arg}"`,
        linked: (of, text) => `${of}: ${text}`,
        redraw: which => { s.redraws.push(which ?? "all"); waiting?.(); },
    });
    s.show = async () => { const drawn = s.drawn(); s.v.show(s.entry, deck, key); await drawn; };
    // A tap, up to what its answer draws: the first drawing shows that the note is asked for.
    s.tap = async () => { s.v.toggle(deck, key, sentence); await s.drawn(); };
    s.note = () => s.v.note(key, sentence);
    s.button = () => s.v.button(deck, key, sentence);
    return s;
}

test("a tap opens the note, and a second one closes it", async () => {
    const s = view();
    assert.equal(s.button(), "", "nothing is known before the index is read");
    await s.show();
    assert.match(s.button(), /aria-label="Пояснение к примеру" aria-expanded="false"/);
    assert.equal(s.v.button(deck, key, "Ја [сам] студент."), "");
    await s.tap();
    assert.equal(s.note(), `${key}: ${note}`);
    assert.match(s.button(), /aria-expanded="true"/);
    s.v.toggle(deck, key, sentence);
    assert.equal(s.note(), "");
    // Only the example tapped was drawn again, not the card.
    assert.deepEqual(s.redraws, ["all", sentence, sentence, sentence]);
});

test("a note that did not come says so, and the retry brings it", async () => {
    const s = view();
    await s.show();
    delete s.files["d8.json"];
    await s.tap();
    assert.match(s.note(), FAILED);
    s.files["d8.json"] = fixture.shards.d8;
    void s.v.load(deck, key, sentence);
    assert.equal(s.note(), "…");
    await s.drawn();
    assert.equal(s.note(), `${key}: ${note}`);
});

test("the «?» of a note gone from the site goes with it", async () => {
    const s = view();
    await s.show();
    s.files["index.json"] = '{"format": 1, "shards": {}, "ids": []}';
    delete s.files["d8.json"];
    await s.tap();
    assert.equal(s.button(), "");
    assert.equal(s.note(), "");
    assert.equal(s.redraws.at(-1), "all");
});

test("an open note is open again on the way back to its screen, and on no other screen of the same card", async () => {
    const s = view();
    await s.show();
    await s.tap();
    s.v.show({}, deck, "кућа");
    assert.equal(s.note(), "");
    s.v.show({}, deck, key);
    assert.equal(s.note(), "", "the same card opened once more starts with its notes closed");
    s.v.show(s.entry, deck, key);
    assert.equal(s.note(), `${key}: ${note}`);
    assert.match(s.button(), /aria-expanded="true"/);
});

test("an answer that comes while another screen is shown waits on the screen it was asked in", async () => {
    // Another card, and the same card on another screen.
    for (const other of ["кућа", key]) {
        const s = view();
        await s.show();
        s.hold = true;
        s.v.toggle(deck, key, sentence);
        s.v.show({}, deck, other);
        const before = s.redraws.length;
        s.release();
        await new Promise(done => setTimeout(done, 100));
        assert.equal(s.note(), "");
        assert.equal(s.redraws.length, before);
        s.v.show(s.entry, deck, key);
        assert.equal(s.note(), `${key}: ${note}`);
    }
});

test("an answer that comes after the next card has come on its screen, or after its note was closed, shows nowhere", async () => {
    for (const leave of [s => s.v.show(s.entry, deck, "кућа"), s => s.v.toggle(deck, key, sentence)]) {
        const s = view();
        await s.show();
        s.hold = true;
        s.v.toggle(deck, key, sentence);
        assert.equal(s.note(), "…");
        leave(s);
        const before = s.redraws.length;
        s.release();
        // Every request the loader makes of this answer is over well before this.
        await new Promise(done => setTimeout(done, 100));
        assert.equal(s.note(), "");
        assert.equal(s.redraws.length, before);
    }
});
