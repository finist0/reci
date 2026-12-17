// The seasons by tests/seasons.json, which SeasonTest.kt and ReciCore's SeasonTests run too, and
// the icon of each.
// Usage: node --test web/tests/season.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import * as S from "../js/season.js";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/seasons.json"), "utf-8"));

test("each date of the fixture gets its season", () => {
    for (const [date, season] of fixture.dates) {
        const [y, m, d] = date.split("-").map(Number);
        assert.equal(S.seasonOf(y, m, d), season, date);
    }
});

test("today is the fake date when one is set, and the setting off shows no season", t => {
    t.after(() => delete globalThis.reciToday);
    for (const [date, season] of fixture.dates) {
        globalThis.reciToday = date;
        const [year, month, day] = date.split("-").map(Number);
        assert.deepEqual(S.today(), { year, month, day });
        assert.equal(S.current(true), season, date);
        assert.equal(S.current(false), "", date);
    }
});

test("the tab shows the icon of the season", () => {
    assert.equal(S.iconFile(""), "icon-192.png");
    assert.equal(S.iconFile("snow"), "icon-192-snow.png");
    assert.equal(S.iconFile("garland"), "icon-192-garland.png");
    for (const f of ["icon-192.png", "icon-192-snow.png", "icon-192-garland.png"]) readFileSync(resolve(WEB, f));
});
