// When a tour starts, by the scenarios of tests/tours.json, which ToursTest.kt runs on Android
// too; what the web shows of assets/tours.json; the state kept in the browser.
// Usage: node --test web/tests/tours.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const json = path => JSON.parse(readFileSync(resolve(ROOT, path), "utf-8"));

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const Tours = await import("../v226/tours.js");
const L = await import("../v226/lemmas.js");
const G = await import("../v226/grammar.js");
const { parse } = await import("../v226/repo.js");

const fixture = json("tests/tours.json");
const content = json("app/app/src/main/assets/tours.json");
const ui = json("app/app/src/main/assets/ui.json");
const tour = id => content.tours.find(t => t.id === id);
const has = (...xs) => new Set(xs);
const all = Tours.NEEDS;

for (const sc of fixture.scenarios) {
    test(sc.name, () => {
        let s = sc.state;
        const off = !!sc.off;
        sc.steps.forEach((step, i) => {
            const at = `${sc.name}, step ${i + 1}`;
            if (step.do === "finish") s = Tours.finished(s, step.tour, step.also ?? []);
            else if (step.do === "again") s = Tours.again();
            else if (step.do) assert.fail(`${at}: unknown step`);
            else if ("open" in step) assert.equal(Tours.opened(s, off, step.open, step.own), step.expect, at);
            else {
                assert.equal(Tours.due(s, off, step.scene), step.expect, at);
                if ("offerHeld" in step) assert.equal(Tours.holdsOffer(s, off), step.offerHeld, `${at}, offer`);
            }
        });
    });
}

test("a need is met by what is there and a negated one by what is not", () => {
    assert.ok(Tours.meets(["marks", "!review"], has("marks")));
    assert.ok(!Tours.meets(["marks", "!review"], has("marks", "review")));
    assert.ok(!Tours.meets(["marks"], has()));
    assert.ok(Tours.meets(undefined, has()));
});

// The card the card tour is shown on has what its tips speak of: a tip with nothing to point at is
// left out without a word. TourDemoTest.kt and ToursTests.swift check the same.
for (const d of json("app/app/src/main/assets/decks.json")) {
    test(`the demo card of the card tour has all its tips speak of (${d.id})`, () => {
        const words = json("app/app/src/main/assets/" + d.words).map(x => parse(x, d));
        const w = words.find(x => x.key === content.demo[d.id]);
        const compares = words.filter(x => x.pos === "compare");
        if (compares.length) assert.ok(compares.some(c => c.related.some(r => r.word === w.cyr)), "no comparison");
        if (d.grammar) {
            const topics = new Set(json("app/app/src/main/assets/" + d.grammar).map(x => x.id));
            const links = G.links(d.target, w, true, id => topics.has(id));
            assert.ok(links.inline || links.links.length, "no topic");
        }
        const texts = w.examples.map(e => e.text);
        const asked = texts.flatMap(x => L.pieces(x, true, d.target, d.native)).filter(p => p.learned && !p.head).map(p => p.text);
        const forms = d.target === "sr" ? json("app/app/src/main/assets/forms.json").nouns : null;
        const found = L.resolve(L.prepare(words, d.target, forms), asked, w.key);
        const word = Tours.wordToOpen(texts, d.target, d.native, found);
        assert.ok(word, "no word opens one other card");
        assert.notEqual(found.get(L.lookupKey(word[1], d.target))[0], w.key, "the word opens the demo card itself");
    });
}

// Every tip the web shows points at a target its screens mark and needs only what the app tells;
// the card tour has a demo card for each deck; each step has one tip per target in any settings.
test("the tours of the web point at targets its screens mark", () => {
    const decks = json("app/app/src/main/assets/decks.json");
    assert.deepEqual(Object.keys(content.demo).sort(), (decks.decks ?? decks).map(d => d.id).sort());
    assert.deepEqual(content.tours.map(t => t.id).sort(), [Tours.CARD, Tours.ARTICLE, ...Tours.SCREENS].sort());
    assert.ok(content.skip.trim());
    for (const t of content.tours) for (const s of Tours.steps(t, all)) {
        for (const n of [...[].concat(s.needs ?? []), ...s.tips.flatMap(p => p.needs ?? [])]) assert.ok(all.has(n.replace(/^!/, "")), `${t.id}.${s.id}: ${n}`);
        for (const p of s.tips) assert.ok(Tours.ANCHORS.has(p.anchor), `${t.id}.${s.id}: ${p.anchor}`);
        for (const p of s.tips) for (const c of p.covers ?? []) assert.ok(Tours.SCREENS.has(c) && c !== t.id, `${t.id}.${s.id}: covers ${c}`);
    }
    const needs = [...all];
    for (let mask = 0; mask < 1 << needs.length; mask++) {
        const h = new Set(needs.filter((_, i) => mask & (1 << i)));
        for (const t of content.tours) for (const s of Tours.steps(t, h)) {
            const anchors = s.tips.map(p => p.anchor);
            assert.deepEqual([...new Set(anchors)], anchors, `${t.id}.${s.id}`);
        }
    }
});

// The web has no lock screen: the settings tour leaves its step out; Android keeps it.
test("the settings tour of the web has no step on the lock screen", () => {
    const ids = (platform, h) => Tours.steps(tour(Tours.SETTINGS), h, platform).map(s => s.id);
    assert.deepEqual(ids("web", has("sr", "accentKey")), ["help", "active", "accents"]);
    assert.deepEqual(ids("android", has("sr", "accentKey")), ["help", "active", "lock", "accents"]);
    assert.deepEqual(ids("web", has()), ["help", "active"]);
});

// A hold is a right click or Shift+F10 on a computer: every tip that asks for one says so on the
// web, and only there.
test("a tip of the web that asks for a hold names the right button and Shift+F10", () => {
    for (const t of content.tours) for (const s of Tours.steps(t, all)) for (const p of s.tips) {
        if (/[Пп]одержи/.test(p.text)) assert.match(p.text, /правая кнопка, Shift\+F10/, `${t.id}.${s.id} ${p.anchor}`);
    }
    for (const t of content.tours) for (const s of Tours.steps(t, all, "android")) for (const p of s.tips) assert.doesNotMatch(p.text, /Shift\+F10/);
    const word = Tours.steps(tour(Tours.CARD), has("word")).find(s => s.id === "text").tips[0].text;
    assert.match(word, /Выдели/);
});

// The texts the web shows are in ui.json in every language of the interface.
test("every text of the tours of the web is translated", () => {
    const texts = [content.skip];
    const bare = new Set([...all].filter(n => n !== "phrases"));
    for (const t of content.tours) for (const s of [...Tours.steps(t, all), ...Tours.steps(t, bare)]) texts.push(...[s.main, ...s.tips.map(p => p.text)].filter(Boolean));
    for (const s of ["Пропустить", "Дальше", "Готово", "Понятно", "Тур по экрану", "Показать туры заново", "Показать на экране"]) texts.push(s);
    for (const x of texts) for (const l of ["en", "sr"]) assert.ok(ui[x]?.[l], `${x} (${l})`);
});

// The ways of answering are named as their plates in the settings are.
test("the step that answers a card tells of the four ways of answering", () => {
    const tip = Tours.steps(tour(Tours.CARD), all).find(s => s.id === "know").tips.find(p => p.anchor === "card.settings");
    const named = ["Как отвечать", "Кнопками", "Буквами на экране", "Змейкой из букв", "С клавиатуры"];
    for (const x of named) assert.ok(tip.text.includes(`«${x}»`), x);
    for (const [l, open, close] of [["en", "“", "”"], ["sr", "„", "”"]])
        for (const x of named) assert.ok(ui[tip.text][l].includes(open + ui[x][l] + close), `${x} (${l})`);
});

test("the card tour and the screen tours have the steps of Android", () => {
    const ids = (id, h) => Tours.steps(tour(id), h).map(s => s.id);
    assert.equal(Tours.steps(tour(Tours.CARD), has())[0].tips.length, 4);
    assert.deepEqual(ids(Tours.CARD, all), ["places", "icons", "text", "know", "accents"]);
    assert.deepEqual(ids(Tours.CATEGORIES, has()), ["choose", "lists", "learn"]);
    assert.deepEqual(ids(Tours.LIST, has()), []);
    assert.deepEqual(ids(Tours.FAVOURITES, has("favs")), ["row", "learn"]);
    assert.deepEqual(ids(Tours.SEARCH, has()), ["dir", "types"]);
    assert.deepEqual(ids(Tours.REFERENCE, has()), []);
    // The phrases are named only where the deck has them.
    const tabs = h => Tours.steps(tour(Tours.REFERENCE), h).flatMap(s => s.tips.map(p => p.text));
    assert.deepEqual(tabs(has("reference", "phrases")).map(x => /выражения/.test(x)), [true]);
    assert.deepEqual(tabs(has("reference")).map(x => /выражения/.test(x)), [false]);
    assert.deepEqual(ids(Tours.TOPIC, has()), ["table"]);
    assert.deepEqual(ids(Tours.FORMS, has()), ["case"]);
    // The tip on a case tells of the article only where the deck has a reference.
    const caseTip = h => Tours.steps(tour(Tours.FORMS), h)[0].tips.map(p => p.text);
    assert.match(caseTip(has("reference")).join(), /справочнике/);
    assert.equal(caseTip(has("reference")).length, 1);
    assert.doesNotMatch(caseTip(has()).join(), /справочнике/);
    assert.deepEqual(ids(Tours.ARTICLE, has()), []);
});

// A word of the user's language opens a card only where a deck teaches that language: not on the
// English decks.
test("the tip on the words of a card tells of the user's language only where a deck teaches it", () => {
    const tip = h => Tours.steps(tour(Tours.CARD), h).flatMap(s => s.tips).filter(p => p.anchor === "card.word").map(p => p.text);
    assert.equal(tip(has("word", "otherDeck")).length, 1);
    assert.match(tip(has("word", "otherDeck"))[0], /на твоём языке/);
    assert.equal(tip(has("word")).length, 1);
    assert.doesNotMatch(tip(has("word"))[0], /на твоём языке/);
});

test("the word a tip points at opens exactly one other card, a longer one first", async () => {
    const Lm = await import("../v226/lemmas.js");
    const links = new Map([["пас", ["пас"]], ["кућа", ["кућа"]], ["град", ["град", "град2"]]].map(([w, keys]) => [Lm.lookupKey(w, "sr"), keys]));
    assert.deepEqual(Tours.wordToOpen(["Видим [кућу] и пас.", "Пас и кућа."], "sr", "ru", links), [0, "пас"]);
    assert.deepEqual(Tours.wordToOpen(["Град.", "Пас и кућа."], "sr", "ru", links), [1, "кућа"]);
    assert.equal(Tours.wordToOpen(["Град."], "sr", "ru", links), null);
});

test("the state is begun once, kept as saved and stays off in the tests", () => {
    storage.clear();
    storage.set("reci.tutorial", "{}");
    Tours.start();
    assert.deepEqual(Tours.load(), { done: [] });
    assert.equal(storage.has("reci.tutorial"), false, "the state of the tour of 2.8 goes");
    Tours.save(Tours.finished(Tours.load(), Tours.CARD));
    Tours.start();
    assert.deepEqual(Tours.load(), { done: ["card"] });
    assert.deepEqual(Tours.finished({ done: ["card"] }, "favourites", ["list"]), { done: ["card", "favourites", "list"] });
    storage.set(Tours.KEY, Tours.OFF);
    Tours.start();
    Tours.save({ done: [] });
    assert.equal(storage.get(Tours.KEY), Tours.OFF);
    assert.equal(Tours.load(), null);
    storage.set(Tours.KEY, "not json");
    assert.equal(Tours.load(), null);
    storage.set(Tours.KEY, '{"start": 3}');
    assert.equal(Tours.load(), null);
});
