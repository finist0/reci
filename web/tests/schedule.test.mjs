// Runs tests/schedule.json, the review schedule as a table of transitions, against
// web/v224/schedule.js; ScheduleTest.kt and ScheduleTests.swift run the same table.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import * as S from "../v224/schedule.js";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const rows = JSON.parse(readFileSync(resolve(WEB, "../tests/schedule.json"), "utf-8"));

const events = {
    miss: p => S.missed(p),
    learn: (p, now) => S.learned(p, now, false),
    long: (p, now) => S.learned(p, now, true),
    pass: (p, now) => S.passed(p, now),
    fail: p => S.failed(p),
};

test("the table has rows of every event", () => {
    assert.deepEqual(new Set(rows.map(r => r.event)), new Set(Object.keys(events)));
});

for (const r of rows) {
    test(`${r.event}: ${r.name}`, () => {
        const after = events[r.event]({ ...r.before }, r.now);
        for (const [k, v] of Object.entries(r.after)) assert.equal(after[k] ?? 0, v, k);
    });
}
