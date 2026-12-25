// What the help shows, by the filters and pages of tests/tutorial.json, which HelpTest.kt and
// ReciCore's TutorialTests.swift run too; and the help of the web in the shared texts.
// Usage: node --test web/tests/

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import * as Tut from "../v225/tutorial.js";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const json = path => JSON.parse(readFileSync(resolve(ROOT, path), "utf-8"));
const fixture = json("tests/tutorial.json");

for (const f of fixture.filters) {
    test(`filter: ${f.name}`, () => assert.equal(Tut.visible(f.item, f.ctx), f.expect));
}

for (const c of fixture.help.pages) {
    test(`help: ${c.name}`, () => assert.deepEqual(Tut.page(fixture.help.content, c.ctx), c.expect));
}

const content = json("app/app/src/main/assets/tutorial.json");

test("Anki help covers all platforms in every interface language", () => {
    const translations = json("app/app/src/main/assets/ui.json");
    for (const platform of ["android","ios","web"]) {
        const section = Tut.page(content.help,{platform,target:"de",has:[]}).find(s => s.title === "Импорт колод Anki");
        assert.ok(section,platform);
        const instructions = section.cards[0].lines.join(" ");
        assert.equal(instructions.includes("«Поделиться»"),platform !== "ios");
        if (platform === "ios") assert.match(instructions,/приложения Файлы/);
        const labels = [section.title,...section.cards.flatMap(c => [c.title,...c.lines])];
        for (const label of labels) for (const lang of ["en","sr"]) assert.ok(translations[label]?.[lang],label);
    }
});

// The help of the web: each section with a tour links to it, as on Android, and no line of
// another platform.
test("the help of the web links to the tours of its screens and keeps to the web", () => {
    const page = Tut.page(content.help, { platform: "web", target: "sr", has: ["marks", "review", "reference", "forms", "favs"] });
    assert.ok(page.length > 5);
    assert.deepEqual(page.filter(s => s.show).map(s => s.show), ["card", "categories", "list", "favourites", "search", "reference", "settings"]);
    const text = page.flatMap(s => s.cards.flatMap(c => [c.title, ...c.lines])).join("\n");
    assert.match(text, /Shift\+F10/);
    assert.match(text, /очистка данных сайта/);
    assert.match(text, /Показать туры заново/);
    assert.doesNotMatch(text, /«Скопировать»|Поверх других окон|Виджеты/);
});

// The rules and the phrases only where the deck has them.
test("the help names what the reference of the deck has", () => {
    const lines = (target, has) => Tut.page(content.help, { platform: "web", target, has }).flatMap(s => s.cards)
        .find(c => c.title === "Что есть в справочнике?").lines;
    const rules = "Правила грамматики.", articles = "Разборы похожих слов и заметки.", phrases = "Выражения.";
    assert.deepEqual(lines("sr", ["reference", "phrases"]), [rules, articles, phrases]);
    assert.deepEqual(lines("ru", ["reference", "phrases"]), [rules, articles, phrases]);
    assert.deepEqual(lines("ru", ["reference"]), [rules, articles]);
    assert.deepEqual(lines("ru", []), [articles]);
    const ui = json("app/app/src/main/assets/ui.json");
    for (const x of [rules, articles, phrases]) for (const l of ["en", "sr"]) assert.ok(ui[x]?.[l], `${x} (${l})`);
});

// A word of the user's language opens a card only where a deck teaches that language; a screen
// reader is told it is in the actions of the text.
test("the help tells of a word of the user's language only where a deck teaches it", () => {
    const lines = (has, reader = false) => Tut.page(content.help, { platform: "web", target: "sr", has, reader }).flatMap(s => s.cards.flatMap(c => c.lines));
    assert.ok(lines(["otherDeck"]).some(l => /^Слово на вашем языке, в примере/.test(l)));
    assert.ok(lines(["otherDeck"], true).some(l => /через действия текста/.test(l)));
    assert.ok(!lines([]).some(l => /на вашем языке/.test(l)));
});

// Without a starred card the favourites have nothing to show: no link to their tour.
test("the help links to the favourites only with a starred card", () => {
    const shows = has => Tut.page(content.help, { platform: "web", target: "sr", has }).filter(s => s.show).map(s => s.show);
    assert.ok(!shows(["marks", "reference"]).includes("favourites"));
    assert.ok(shows(["marks", "reference", "favs"]).includes("favourites"));
});

test("the general transfer answer names the file that carries imported cards",() => {
    const card = content.help.flatMap(section => section.cards).find(c => c.title === "Как перенести прогресс на другое устройство?");
    const key = card.lines[0].text;
    const translated = json("app/app/src/main/assets/ui.json")[key];
    for (const answer of [key,translated.en,translated.sr]) assert.ok(answer.includes(".recibackup"));
});
