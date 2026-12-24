// The button that empties a search field: in the search, in a word list and in the reference.
// It is there only while the field has text; a tap empties the field, brings back what the
// screen shows without a query and leaves the focus in the field, so a phone keeps its keyboard.
// The counterpart of SearchClearTest.kt.
// Usage: node --test web/tests/ui/search-clear.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, width = 390, height = 844) {
    const page = await launch();
    t.after(() => page.close());
    await page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 2, mobile: true });
    await page.open(server.url);
    return page;
}

// The field, its clear button and what the screen lists.
const state = (page, name) => page.eval(`(() => {
    const f = document.querySelector('[data-input=${name}]');
    const b = f.closest('.field').querySelector('.field-clear');
    const box = el => { const r = el.getBoundingClientRect(); return { left: r.left, right: r.right, top: r.top, bottom: r.bottom, width: r.width, height: r.height }; };
    return { value: f.value, focused: document.activeElement === f, shown: !!b && b.getClientRects().length > 0,
        label: b?.getAttribute('aria-label') ?? null, button: b && box(b), field: box(f.closest('.field')),
        results: document.querySelector('[data-results]').children.length };
})()`);

// A real tap on the button. The field must not lose the focus on the way, not even for a moment
// before the button gives it back: a phone would drop its keyboard.
async function clear(page) {
    assert.equal(await page.eval(`(() => {
        const f = document.activeElement;
        window.blurs = 0;
        f.addEventListener("blur", () => window.blurs++);
        return f.tagName;
    })()`), "INPUT", "the field has the focus before the tap");
    await page.tap(".field-clear");
    assert.equal(await page.eval("window.blurs"), 0, "the field lost the focus during the tap");
}

// The button keeps to its field and gives a finger 44px.
function fits(s) {
    assert.ok(s.button.width >= 44 && s.button.height >= 44, `the button is ${s.button.width}x${s.button.height}`);
    assert.ok(s.button.right <= s.field.right && s.button.left >= s.field.left, "the button is inside the field");
    assert.ok(s.button.top >= s.field.top - 0.5 && s.button.bottom <= s.field.bottom + 0.5, "the button keeps the height of the field");
}

test("the search field: no button while empty, one after typing, and a tap brings back the empty search", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    const empty = await state(page, "search");
    assert.equal(empty.shown, false, "an empty field has no button");
    assert.equal(empty.results, 0);

    await page.type("ку");
    const typed = await state(page, "search");
    assert.equal(typed.shown, true);
    assert.equal(typed.label, "Очистить");
    assert.ok(typed.results > 0);
    assert.equal(typed.field.height, empty.field.height, "the field keeps its height");
    fits(typed);
    // Clear of the icon that pulls out the letters.
    const toggle = await page.eval("(r => ({ top: r.top, bottom: r.bottom, left: r.left, right: r.right }))(document.querySelector('.keys-toggle').getBoundingClientRect())");
    assert.ok(typed.button.bottom <= toggle.top || typed.button.right <= toggle.left, "the button does not cover the letters icon");
    // A press on it keeps the focus in the field, as a press on a letter does.
    assert.ok(await page.eval(`(() => {
        const ev = new PointerEvent("pointerdown", { bubbles: true, cancelable: true });
        document.querySelector('.field-clear').dispatchEvent(ev);
        return ev.defaultPrevented;
    })()`));
    const keys = await page.eval("[document.querySelector('[data-keys-wrap]').classList.contains('open'), document.querySelector('.keys-toggle').getAttribute('aria-expanded')]");

    await clear(page);
    const cleared = await state(page, "search");
    assert.equal(cleared.value, "");
    assert.equal(cleared.focused, true, "the field keeps the focus");
    assert.equal(cleared.shown, false, "the button goes with the text");
    assert.equal(cleared.results, 0, "no results, as before typing");
    assert.deepEqual(await page.eval("[document.querySelector('[data-keys-wrap]').classList.contains('open'), document.querySelector('.keys-toggle').getAttribute('aria-expanded')]"), keys,
        "the letters stay as they were");
    assert.equal(await page.eval("import('./v219/store.js').then(S => S.prefs.searchKeys)"), true);

    // The field works on as before: a letter and the keyboard go in, the button comes back.
    await page.tap('[data-act="letter"]', "ћ");
    await page.type("а");
    const again = await state(page, "search");
    assert.equal(again.value, "ћа");
    assert.equal(again.shown, true);
    assert.equal(again.focused, true);
});

test("the search remembers no query after a clear: a redraw keeps the field empty and the button away", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    await page.type("kuć");
    await clear(page);
    // A switch to Russian draws the screen again from what it remembers.
    await page.tap('[data-act="dir"][data-arg="ru"]');
    const s = await state(page, "search");
    assert.equal(s.value, "");
    assert.equal(s.shown, false);
    assert.equal(s.results, 0);
    await page.eval("document.querySelector('[data-input=search]').focus()");
    await page.type("дом");
    assert.equal((await state(page, "search")).shown, true, "searching translations has the button too");
});

test("a word list: the clear button brings every word of the list back", async t => {
    const page = await app(t);
    await page.tap('[data-act="categories"]');
    await page.tap('[data-act="list"]');
    await page.waitFor("!!document.querySelector('.screen.list .row')");
    const all = await state(page, "list");
    assert.equal(all.shown, false, "an empty field has no button");
    await page.tap('[data-input="list"]');
    await page.type("ку");
    const some = await state(page, "list");
    assert.ok(some.results > 0 && some.results < all.results, `${some.results} of ${all.results} rows`);
    assert.equal(some.shown, true);
    assert.equal(some.label, "Очистить");
    assert.equal(some.field.height, all.field.height, "the field keeps its height");
    fits(some);

    await clear(page);
    const back = await state(page, "list");
    assert.equal(back.value, "");
    assert.equal(back.focused, true, "the field keeps the focus");
    assert.equal(back.shown, false);
    assert.equal(back.results, all.results, "the whole list is back");
});

test("the reference: the clear button brings every card of the tab back", async t => {
    const page = await app(t);
    await page.tap('[data-act="ref"]');
    await page.tap('[data-act="tab"]', "Выражения");
    await page.waitFor("!!document.querySelector('[data-input=grammar]')");
    const all = await state(page, "grammar");
    assert.equal(all.shown, false, "an empty field has no button");
    await page.tap('[data-input="grammar"]');
    await page.type("мачка ти");
    const one = await state(page, "grammar");
    assert.equal(one.results, 1);
    assert.equal(one.shown, true);
    fits(one);

    await clear(page);
    const back = await state(page, "grammar");
    assert.equal(back.value, "");
    assert.equal(back.focused, true, "the field keeps the focus");
    assert.equal(back.shown, false);
    assert.equal(back.results, all.results, "every phrase is back");

    // Another tab starts with an empty field and no button.
    await page.type("мачка");
    await page.tap('[data-act="tab"]', "Похожие");
    const other = await state(page, "grammar");
    assert.equal(other.value, "");
    assert.equal(other.shown, false);
});

test("a keyboard user reaches the button, and its press puts the focus back in the field", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    await page.type("ку");
    await page.eval("document.querySelector('.field-clear').focus()");
    await page.enter();
    await page.waitFor("document.querySelector('[data-input=search]').value === ''");
    const s = await state(page, "search");
    assert.equal(s.focused, true);
    assert.equal(s.shown, false);
});

test("a screen reader names the field by its hint and the button by its own name", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    await page.type("ку");
    await page.send("Accessibility.enable");
    const { nodes } = await page.send("Accessibility.getFullAXTree");
    const names = nodes.filter(n => !n.ignored).map(n => [n.role?.value, n.name?.value]);
    assert.ok(names.some(([role, name]) => role === "searchbox" && name === "реч, reč / слово по-русски"),
        JSON.stringify(names.filter(([role]) => role === "searchbox")));
    assert.ok(names.some(([role, name]) => role === "button" && name === "Очистить"));
    // A label holds its field alone.
    assert.equal(await page.eval("document.querySelectorAll('label button').length"), 0);
});

for (const [width, height] of [[320, 568], [280, 600]]) {
    test(`at ${width}px the field with its button stays inside the screen`, async t => {
        const page = await app(t, width, height);
        await page.tap('[data-act="search"]');
        await page.waitFor("document.activeElement?.dataset?.input === 'search'");
        await page.type("кућа");
        const s = await state(page, "search");
        assert.equal(s.field.right, width - 14, `the field ends at ${s.field.right}`);
        fits(s);
        assert.ok(await page.eval("document.documentElement.scrollWidth <= innerWidth"), "the page does not scroll sideways");
    });
}
