// Which way of answering a card takes; node --test web/tests/answer-ways.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const A = await import("../v226/answer-ways.js");
const json = path => JSON.parse(readFileSync(new URL(path, import.meta.url), "utf-8"));
const fx = json("../../tests/answer-ways.json");

test("the ways and the setting that holds them", () => {
    assert.deepEqual(A.WAYS, fx.ways);
    for (const [setting, ways] of fx.chosen) assert.deepEqual(A.chosen(setting), ways, String(setting));
});

test("a tap turns a way on or off, but not the last one off", () => {
    for (const [was, way, now] of fx.tapped) assert.equal(A.tapped(was, way), now, `${was}: ${way}`);
});

test("the choice of 2.25 becomes the one way that is on", () => {
    assert.equal(fx.upgraded.length, 8);
    for (const [old, setting] of fx.upgraded) assert.equal(A.upgraded(old), setting, JSON.stringify(old));
});

for (const { name, steps } of fx.turns) {
    test(name, () => {
        let state = A.START;
        for (const { id, ways, fits, way, used } of steps) {
            const was = JSON.stringify(state), [next, found] = A.turn(state, id, ways, x => fits.includes(x));
            assert.equal(JSON.stringify(state), was, "the state given is not changed");
            assert.deepEqual([found, next.used], [way, used], id);
            // As it comes back from the storage.
            state = JSON.parse(JSON.stringify(next));
        }
    });
}

test("whatever the words suit, a way that is on comes in turn and none is forgotten", () => {
    for (const setting of ["buttons,snake", "tiles,snake,typing", "buttons,tiles,snake,typing"]) {
        const on = A.chosen(setting), seen = [];
        let state = A.START;
        for (let i = 0; i < 400; i++) {
            const phrase = i % 5 === 0 || i % 7 === 3;
            let way;
            [state, way] = A.turn(state, String(i), setting, x => !phrase || x === A.SNAKE);
            seen.push(way);
        }
        for (const way of on) assert.ok(seen.filter(x => x === way).length >= 400 / on.length / 2, `${setting}: ${way}`);
    }
});

// --- What the browser keeps ---

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
const saved = () => JSON.parse(storage.get("reci.prefs"));
let opened = 0;
const open = prefs => {
    storage.clear();
    if (prefs) storage.set("reci.prefs", JSON.stringify(prefs));
    return import("../v226/store.js?" + ++opened);
};

test("someone who updates keeps the way chosen, stored at once under the one setting", async () => {
    for (const [old, setting] of fx.upgraded) {
        const S = await open({ ...old, activeSize: 15 });
        assert.equal(S.prefs.answerWays, setting);
        assert.deepEqual(saved(), { activeSize: 15, answerWays: setting });
        assert.equal(S.scopedBackup(S.FIRST).prefs.answerWays, setting, "a backup made before any other change has it");
    }
});

test("a new user has the buttons, and what a tab of 2.25 writes later changes nothing", async () => {
    assert.equal((await open()).prefs.answerWays, fx.default);
    const S = await open({ answerWays: "tiles,snake", typeAnswer: true });
    assert.equal(S.prefs.answerWays, "tiles,snake");
    assert.deepEqual(saved(), { answerWays: "tiles,snake" });
});

test("a progress file carries the ways, one of 2.25 the way it had", async () => {
    const S = await open();
    const file = prefs => ({ app: "reci", format: 1, prefs, progress: {} });
    S.importData(file({ letterSnake: true, letterTiles: false, typeAnswer: false }));
    assert.equal(S.prefs.answerWays, "snake");
    S.setPref("answerWays", "buttons,typing");
    const out = JSON.parse(JSON.stringify(S.exportData()));
    S.setPref("answerWays", "tiles");
    S.importData(out);
    assert.equal(S.prefs.answerWays, "buttons,typing");
    const writes = Object.fromEntries(S.scopeWrites([[S.FIRST, file({ typeAnswer: true })]]));
    assert.equal(JSON.parse(writes["reci.prefs"]).answerWays, "typing");
});

test("the turn outlives a reload and is no part of the settings", async () => {
    let S = await open({ answerWays: "tiles,snake" });
    const [state, way] = A.turn(S.answersTurn(), "вода#7", S.prefs.answerWays, () => true);
    S.keepAnswersTurn(state);
    S = await import("../v226/store.js?" + ++opened);
    assert.equal(A.turn(S.answersTurn(), "вода#7", S.prefs.answerWays, () => true)[1], way);
    assert.equal(A.turn(S.answersTurn(), "кућа#8", S.prefs.answerWays, () => true)[1], A.SNAKE);
    assert.ok(!JSON.stringify(S.exportData()).includes("вода#7"));
});
