// When the invitation to the tour and the hints come, by the scenarios of tests/tutorial.json,
// which TutorialTest.kt and ReciCore's TutorialTests.swift run too; and the shared texts.
// Usage: node --test web/tests/

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import * as Tut from "../js/tutorial.js";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const json = path => JSON.parse(readFileSync(resolve(ROOT, path), "utf-8"));
const fixture = json("tests/tutorial.json");
const c = { limits: fixture.limits, hints: fixture.hints };

for (const sc of fixture.scenarios) {
    test(sc.name, () => {
        let s = sc.state === false ? null : Tut.settle(Tut.begin(sc.begin.day), sc.begin.seen, c);
        sc.steps.forEach((step, i) => {
            const where = `${sc.name}, step ${i + 1}`;
            if (step.invite) {
                assert.equal(Tut.invite(s, step.invite, c), step.expect, where);
            } else if (step.hint) {
                const [show, after] = Tut.hint(s, step.hint, step, c);
                assert.equal(show, step.expect, where);
                s = after;
            } else if (step.do === "invited") {
                s = Tut.invited(s, step.day, c);
            } else if (step.do === "later") {
                s = Tut.later(s, step.day, c);
            } else if (step.do === "tour") {
                s = Tut.toured(s);
            } else if (step.do === "settle") {
                s = Tut.settle(s, step.seen, c);
            } else if (step.do === "import") {
                s = Tut.imported(s, step.seen, c);
            } else if (step.do === "close") {
                s = Tut.closed(s, step.id);
            } else if (step.do === "reset") {
                s = Tut.resetHints(s);
            } else {
                assert.fail(`${where}: unknown step`);
            }
        });
    });
}

for (const f of fixture.filters) {
    test(`filter: ${f.name}`, () => assert.equal(Tut.visible(f.item, f.ctx), f.expect));
}

for (const c of fixture.help.pages) {
    test(`help: ${c.name}`, () => assert.deepEqual(Tut.page(fixture.help.content, c.ctx), c.expect));
}

for (const c of fixture.steps) {
    test(`steps: ${c.name}`, () => assert.deepEqual(Tut.steps({ tour: fixture.tour }, { has: c.has }).map(s => s.id), c.expect));
}

test("the state survives a round trip through the storage format", () => {
    const s = Tut.hint(Tut.settle(Tut.begin(3), 0, c), "links", { day: 3, card: 7 }, c)[1];
    assert.deepEqual(JSON.parse(JSON.stringify(s)), s);
});

test("the local day changes at local midnight", () => {
    const d = new Date(2026, 11, 4, 23, 59).getTime();
    assert.equal(Tut.today(d + 2 * 60000), Tut.today(d) + 1);
    assert.equal(Tut.today(new Date(2026, 11, 4, 0, 1).getTime()), Tut.today(d));
});

// The shared texts: every hint the apps ask for is there, short enough for a strip over the
// buttons of a narrow phone.
const content = json("app/app/src/main/assets/tutorial.json");

test("the shared file has the hints, the tour and the invitation the apps show", () => {
    assert.deepEqual(content.hints.map(h => h.id).sort(), ["article", "check", "links", "search"]);
    assert.deepEqual(content.tour.map(s => s.id), ["hold", "back", "links", "star", "learn", "search"]);
    assert.ok(content.invite.text);
    assert.deepEqual(Object.keys(content.demo).sort(), ["ru", "sr"]);
    for (const h of content.hints) assert.ok(h.text.length <= 90, `${h.id} is ${h.text.length} long`);
    assert.deepEqual(Object.keys(content.limits).sort(), Object.keys(fixture.limits).sort());
});

// The help of the web: no link to a tour (the web has none yet), no line of another platform.
test("the help of the web has no link to a tour and keeps to the web", () => {
    const page = Tut.page(content.help, { platform: "web", target: "sr", has: ["marks", "review", "reference", "forms", "favs"] });
    assert.ok(page.length > 5);
    assert.deepEqual(page.filter(s => s.show), []);
    const text = page.flatMap(s => s.cards.flatMap(c => [c.title, ...c.lines])).join("\n");
    assert.match(text, /Shift\+F10/);
    assert.match(text, /очистка данных сайта/);
    assert.doesNotMatch(text, /Показать туры заново|«Скопировать»|Поверх других окон|Виджеты/);
});
