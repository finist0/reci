import { test } from "node:test";
import assert from "node:assert/strict";

// The labels in data.js are translated, which reaches the settings in the browser storage.
globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const { showAccents, strip, copied, toLatin, formsWithAccents } = await import("../v222/data.js");
const { readFileSync } = await import("node:fs");

const ex = "Имамо малу [ку̏ћу] на [сѐлу].";

test("an example follows the accent setting", () => {
    assert.equal(showAccents(ex, 0), ex);
    assert.equal(showAccents(ex, 1), "Имамо малу [ку́ћу] на [се́лу].");
    assert.equal(showAccents(ex, 2), "Имамо малу [кућу] на [селу].");
    assert.equal(toLatin(showAccents(ex, 1)), "Imamo malu [kúću] na [sélu].");
});

test("copied text loses the marks of both scripts", () => {
    const { cases } = JSON.parse(readFileSync(new URL("../../tests/copied.json", import.meta.url), "utf-8"));
    for (const [text, plain] of cases) assert.equal(copied(text), plain, text);
});

test("the forms of a card take their marks and follow the accent setting", () => {
    const { cases } = JSON.parse(readFileSync(new URL("../../tests/forms-acc.json", import.meta.url), "utf-8"));
    assert.ok(cases.length > 0);
    for (const [forms, acc, mode, shown] of cases) {
        assert.equal(showAccents(formsWithAccents(forms, acc.split(" ").filter(Boolean)), Number(mode)), shown, `${forms} ${mode}`);
    }
});

test("strip leaves other marks alone", () => {
    assert.equal(strip("йё ку̏ћа̄"), "йё кућа");
    assert.equal(strip("кућа"), "кућа");
    assert.equal(strip("ćevapi, kȕća, с́"), "ćevapi, kȕća, с́");
});

test("Russian stress marks are dropped from every vowel", () => {
    assert.equal(showAccents("доро́га, сло́во, ю́г, я́блоко", 2), "дорога, слово, юг, яблоко");
    assert.equal(showAccents("доро́га", 1), "доро́га");
});
