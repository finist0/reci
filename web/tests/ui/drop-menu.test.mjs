// The choices of the settings, the search and the import (v225/menu.js): a field that unfolds over
// itself, how it closes, the keyboard and the colours.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { openSettings } from "./settings-navigation.mjs";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, opts) {
    const page = await launch(opts);
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

const size = (page, width, height, mobile = true) => page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 1, mobile });
const isOpen = page => page.eval("!!document.querySelector('.drop-menu')");
const openMenu = async (page, name) => {
    await page.tap(`[data-menu="${name}"]`);
    assert.ok(await isOpen(page), name);
};
// The open box and the field it lies over, with their first lines: the text of the value and the
// arrow, where they stand and how they look.
const LINE = `(line => { const box = e => e.getBoundingClientRect().toJSON(), v = line.querySelector(".menu-value"), css = getComputedStyle(v);
    return { text: v.offsetParent ? box(v) : null, first: box(line.querySelector("svg")), arrow: box(line.querySelector("svg:last-child")), value: v.textContent, look: [css.color, css.font] }; })`;
const boxes = (page, name) => page.eval(`(() => {
    const box = e => e.getBoundingClientRect().toJSON(), field = document.querySelector('[data-menu="${name}"]'), menu = document.querySelector(".drop-menu");
    return { menu: menu && box(menu), head: menu && ${LINE}(menu.querySelector(".menu-head")), field: box(field), closed: ${LINE}(field), width: innerWidth, height: innerHeight };
})()`);
// A box lies over its field to the pixel and goes down from it; its entries are the lines below.
function assertUnfolded(at, before = at) {
    onScreen(at);
    assert.deepEqual([at.menu.left, at.menu.top, at.menu.width], [before.field.left, before.field.top, before.field.width], "the box is the field");
    assert.deepEqual(at.head, before.closed, "the first line has not moved");
    assert.ok(at.menu.bottom > at.field.bottom + 20, "the entries are below");
}
const focused = page => page.eval("(e => e.dataset.menu ?? e.dataset.value ?? e.tagName)(document.activeElement)");
const uiLang = page => page.eval("import('./v225/store.js').then(S => S.prefs.uiLang)");

function onScreen({ menu, width, height }) {
    assert.ok(menu.left >= 0 && menu.right <= width && menu.top >= 0 && menu.bottom <= height, JSON.stringify({ menu, width, height }));
}

test("a field unfolds downwards over itself, from a tap on the title too", async t => {
    const page = await app(t);
    await size(page, 390, 1000);
    await openSettings(page);
    const before = await boxes(page, "uilang");
    await page.tap('[data-row="Язык интерфейса"] .setting-title');
    const at = await boxes(page, "uilang");
    assertUnfolded(at, before);
    assert.deepEqual(await page.eval(`(() => {
        const field = document.querySelector('[data-menu="uilang"]'), list = document.querySelector(".drop-menu");
        const text = e => { const r = document.createRange(); r.selectNodeContents(e); return r.getBoundingClientRect(); };
        const options = [...list.querySelectorAll("[role=option]")];
        return [["role", "aria-haspopup", "aria-expanded", "aria-label"].map(a => field.getAttribute(a)), document.getElementById(field.getAttribute("aria-controls")) === list,
            list.getAttribute("role"), list.getAttribute("aria-label"), options.map(o => o.dataset.value),
            options.filter(o => o.getAttribute("aria-selected") === "true").map(o => o.dataset.value),
            new Set(options.map(o => Math.round(text(o.querySelector("span[dir]")).left))).size, new Set(options.map(o => Math.round(o.getBoundingClientRect().height))).size];
    })()`), [["combobox", "listbox", "true", "Язык интерфейса: Русский"], true, "listbox", "Язык интерфейса", ["ru", "sr", "en"], ["ru"], 1, 1]);
});

test("the value chosen is the first line and stands there once, the others in their order", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.choose("uilang", "en");
    await page.waitFor("document.querySelector('h1').textContent === 'Settings'");
    assert.deepEqual(await page.menuOptions("uilang"), [["en", "English"], ["ru", "Русский"], ["sr", "Српски"]]);
    // Another value of the same entries leaves the field as wide as the longest of them.
    const { field } = await boxes(page, "native");
    await page.choose("native", "en");
    await page.waitFor(`document.querySelector('[data-menu="native"]').value === "en"`);
    assert.equal((await boxes(page, "native")).field.width, field.width);
});

for (const [width, height, font] of [[320, 568, ""], [320, 568, "32px"], [1280, 600, ""]])
test(`near the bottom of a page of ${width}x${height} ${font} the page goes up and the box still goes down`, async t => {
    const page = await app(t);
    await size(page, width, height, width < 1000);
    await page.eval(`document.documentElement.style.fontSize = "${font}"`);
    await openSettings(page);
    for (const name of ["target", "native", "uilang"]) {
        await page.eval(`(() => {
            const field = document.querySelector('[data-menu="${name}"]');
            field.closest("[data-scroll]").scrollTop += field.getBoundingClientRect().bottom - innerHeight + 4;
        })()`);
        await openMenu(page, name);
        assertUnfolded(await boxes(page, name));
        assert.ok(await page.eval("(m => m.scrollWidth <= m.clientWidth)(document.querySelector('.menu-rest'))"), name);
        await page.key("End", 35);
        assert.ok(await page.eval(`(() => { const m = document.querySelector(".drop-menu").getBoundingClientRect(), r = document.activeElement.getBoundingClientRect();
            return document.activeElement.matches(".menu-rest > :last-child") && r.bottom <= m.bottom + 1 && r.top >= m.top - 1; })()`), name);
        await page.escape();
    }
    assert.ok(await page.eval("document.documentElement.scrollWidth <= innerWidth"), "the page does not scroll sideways");
});

for (const width of [320, 1280]) test(`the fields of one group have one width and one right edge at ${width}`, async t => {
    const page = await app(t);
    await size(page, width, 700, width < 1000);
    await openSettings(page);
    const sides = async () => new Set(await page.eval(`["target", "native", "uilang"].map(name => {
        const r = document.querySelector('[data-menu="' + name + '"]').getBoundingClientRect(); return r.left + " " + r.right; })`));
    assert.equal((await sides()).size, 1);
    await page.choose("uilang", "en");
    await page.waitFor("document.querySelector('h1').textContent === 'Settings'");
    assert.equal((await sides()).size, 1);
});

test("a page at its end is lengthened for the box, and only while it is open", async t => {
    const page = await app(t);
    await size(page, 390, 600);
    await openSettings(page);
    await page.eval(`(() => {
        const field = document.querySelector('[data-menu="uilang"]'), page = field.closest("[data-scroll]");
        for (let e = field.closest(".panel"); e.nextElementSibling;) e.nextElementSibling.remove();
        page.style.paddingBottom = "";
        page.scrollTop = page.scrollHeight;
    })()`);
    await openMenu(page, "uilang");
    assertUnfolded(await boxes(page, "uilang"));
    await page.escape();
    assert.equal(await page.eval(`document.querySelector('[data-menu="uilang"]').closest("[data-scroll]").style.paddingBottom`), "");
});

test("a field with no value yet shows a dash and offers every entry", async t => {
    const page = await app(t);
    const lines = await page.eval(`import("./v225/menu.js").then(Menu => {
        const choice = { title: "X", options: [["0", "Front"], ["1", "Back"]], value: "-1", pick: v => { window.picked = v; } };
        const field = Menu.field("x", choice);
        document.body.append(field);
        Menu.open(field, choice);
        return [field.querySelector(".menu-value").textContent, ...[...document.querySelectorAll(".menu-rest [role=option]")].map(o => o.textContent)];
    })`);
    assert.deepEqual(lines, ["—", "Front", "Back"]);
    await page.eval(`document.querySelector('.menu-rest [data-value="0"]').click()`);
    assert.equal(await page.eval("window.picked"), "0");
});

test("a tap on the first line folds the box and changes nothing", async t => {
    const page = await app(t);
    await openSettings(page);
    await openMenu(page, "uilang");
    await page.tap(".menu-head");
    assert.equal(await isOpen(page), false);
    assert.equal(await uiLang(page), "ru");
    assert.equal(await focused(page), "uilang");
    await page.waitFor("!document.querySelector('.menu-box')");
});

test("a pick changes the value and the focus is on the row drawn anew", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.choose("uilang", "en");
    assert.equal(await isOpen(page), false);
    assert.equal(await uiLang(page), "en");
    await page.waitFor("document.querySelector('h1').textContent === 'Settings'");
    assert.equal(await focused(page), "uilang");
    assert.equal((await boxes(page, "uilang")).closed.value, "English");
    assert.deepEqual(page.errors, []);
});

test("a tap beside the menu, on its row, Escape, back and a scroll close it and do nothing else", async t => {
    const page = await app(t);
    await size(page, 390, 600);
    await openSettings(page);
    const screen = () => page.eval("document.querySelector('.screen').className + document.querySelector('h1').textContent");
    const before = await screen();
    const closers = {
        beside: () => page.tap("h1"),
        row: () => page.tap('[data-row="Язык интерфейса"] .setting-title'),
        escape: () => page.escape(),
        back: () => page.eval("history.back()"),
        scroll: () => page.eval("document.querySelector('.screen.settings [data-scroll]').scrollTop += 40"),
    };
    for (const [name, run] of Object.entries(closers)) {
        await openMenu(page, "uilang");
        await run();
        await page.waitFor("!document.querySelector('.drop-menu')");
        assert.equal(await focused(page), "uilang", name);
        assert.equal(await screen(), before, name);
        assert.equal(await page.eval(`document.querySelector('[data-menu="uilang"]').getAttribute("aria-expanded")`), "false", name);
    }
    // The way back still leads to the card in one step.
    await page.waitFor("history.state.depth === 2");
    await page.eval("history.back()");
    await page.waitFor("document.querySelector('.screen.card')");
    assert.deepEqual(page.errors, []);
});

test("a tap beside the menu on another row does not open that row", async t => {
    const page = await app(t);
    await openSettings(page);
    await openMenu(page, "target");
    // In sight already: a tap on a row further down would scroll to it first, and close the menu so.
    await page.tap('[data-act="settingspage"][data-arg="progress"]');
    assert.equal(await isOpen(page), false);
    assert.equal(await page.eval("document.querySelector('h1').textContent"), "Настройки");
});

test("the keyboard opens the menu, goes through it, picks and goes on", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.eval(`document.querySelector('[data-menu="uilang"]').focus()`);
    await page.key("ArrowDown", 40);
    assert.equal(await focused(page), "ru", "on the entry chosen");
    const all = await page.eval("[...document.querySelectorAll('.drop-menu [role=option]')].map(o => o.dataset.value)");
    await page.key("Home", 36);
    assert.equal(await focused(page), all[0]);
    await page.key("ArrowUp", 38);
    assert.equal(await focused(page), all[0], "no way over the first");
    await page.key("ArrowDown", 40);
    assert.equal(await focused(page), all[1]);
    await page.key("End", 35);
    assert.equal(await focused(page), all.at(-1));
    await page.key("e", 69);
    assert.equal(await focused(page), "en", "the first letter of English");
    // Tab closes without a pick and goes on from the row.
    await page.key("Tab", 9);
    assert.equal(await isOpen(page), false);
    assert.equal(await uiLang(page), "ru");
    assert.ok(await page.eval(`(() => { const all = [...document.querySelectorAll("button")]; return all.indexOf(document.activeElement) === all.findIndex(b => b.dataset.menu === "uilang") + 1; })()`));
    await page.eval(`document.querySelector('[data-menu="uilang"]').focus()`);
    await page.enter();
    assert.ok(await isOpen(page));
    await page.key("e", 69);
    await page.enter();
    await page.waitFor("document.querySelector('h1').textContent === 'Settings'");
    assert.equal(await focused(page), "uilang");
    assert.equal(await isOpen(page), false);
});

test("the keyboard opens a field scrolled off the screen", async t => {
    const page = await app(t);
    await size(page, 390, 600);
    await openSettings(page);
    await page.eval(`document.querySelector('[data-menu="uilang"]').focus()`);
    await page.eval("(e => e.scrollTop = e.scrollHeight)(document.querySelector('.screen.settings [data-scroll]'))");
    assert.ok(await page.eval(`document.querySelector('[data-menu="uilang"]').getBoundingClientRect().bottom < 0`));
    await page.key("ArrowDown", 40);
    assert.equal(await focused(page), "ru");
    assertUnfolded(await boxes(page, "uilang"));
    assert.deepEqual(page.errors, []);
});

test("a menu open while its screen is drawn anew stays at its row", async t => {
    const page = await app(t);
    await size(page, 390, 600);
    await openSettings(page);
    await page.eval("document.querySelector('.screen.settings [data-scroll]').scrollTop = 60");
    await openMenu(page, "native");
    const old = await boxes(page, "native");
    await page.eval(`window.row = document.querySelector('[data-menu="native"]'); import('./v225/store.js').then(S => S.setPref('searchKeys', !S.prefs.searchKeys))`);
    await page.waitFor("!row.isConnected");
    assert.ok(await page.stays("document.querySelector('.drop-menu')", 400));
    const now = await boxes(page, "native");
    assertUnfolded(now);
    assert.deepEqual(now.menu, old.menu);
    assert.equal(await page.eval(`document.querySelector('[data-menu="native"]').getAttribute("aria-expanded")`), "true");
    await page.escape();
    assert.equal(await focused(page), "native");
});

test("the menu has the colours of each theme", async t => {
    for (const prefs of [{ themeMode: "palette", theme: 2 }, { themeMode: "palette", theme: 5 }, { themeMode: "winter-fir" }]) {
        const page = await app(t, { storage: { "reci.prefs": JSON.stringify(prefs) } });
        await openSettings(page);
        await openMenu(page, "native");
        const [menu, chosen, other, vars] = await page.eval(`(() => {
            const css = (s, k) => getComputedStyle(document.querySelector(s))[k];
            const probe = document.body.appendChild(document.createElement("i"));
            const color = v => { probe.style.color = "var(--" + v + ")"; return getComputedStyle(probe).color; };
            return [css(".drop-menu", "backgroundColor"), css(".menu-head .menu-value", "color"), css(".drop-menu [aria-selected=false]", "color"), ["card", "link", "text"].map(color)];
        })()`);
        assert.deepEqual([menu, chosen, other], vars, JSON.stringify(prefs));
    }
});

test("the chip of the pair in the search unfolds from its place: the globe, the pair, the arrow", async t => {
    const page = await app(t);
    await size(page, 320, 568);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.querySelector('.screen.search')");
    const { field, closed } = await boxes(page, "searchpair");
    await openMenu(page, "searchpair");
    const at = await boxes(page, "searchpair");
    onScreen(at);
    assert.deepEqual([at.menu.left, at.menu.top, at.head.first], [field.left, field.top, closed.first], "the globe has not moved");
    assert.equal(at.head.value, "Сербский → Русский");
    assert.ok(at.head.text && at.head.arrow.left > at.head.text.right, "the pair, then the arrow");
    const under = await page.eval("(e => e.getBoundingClientRect().left)(document.querySelector('.menu-rest span'))");
    assert.equal(under, at.head.text.left, "the pairs stand one under the other");
    assert.equal(await focused(page), "sr-ru");
    await page.tap('.drop-menu [data-value="ru-en"]');
    await page.waitFor("document.querySelector('.pair-chip.on')");
    assert.equal(await focused(page), "searchpair");
});

test("in the import dialog a field unfolds over itself, and Escape or back closes it alone", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor(`[...document.querySelectorAll("dialog button:enabled")].some(b => b.textContent === "Выбрать колоду из готового каталога")`);
    await page.tap("dialog button", "Выбрать колоду из готового каталога");
    await page.waitFor(`document.querySelector('[data-menu="Учу"]')`);
    for (const close of [() => page.escape(), () => page.eval("history.back()"), () => page.tap("dialog h2")]) {
        await openMenu(page, "Учу");
        assertUnfolded(await boxes(page, "Учу"));
        assert.ok(await page.eval("(r => document.querySelector('.drop-menu').contains(document.elementFromPoint(r.x + r.width / 2, r.y + 20)))(document.querySelector('.drop-menu').getBoundingClientRect())"), "over the dialog");
        await close();
        await page.waitFor("!document.querySelector('.drop-menu')");
        assert.ok(await page.eval("document.querySelector('dialog').open"));
        assert.equal(await focused(page), "Учу");
        assert.ok(await page.eval(`document.querySelector('[data-menu="Учу"]').getBoundingClientRect().top >= document.querySelector("dialog header").getBoundingClientRect().bottom`), "not under the header");
    }
    await page.choose("Перевод на", "");
    const other = (await page.menuOptions("Учу")).map(([v]) => v).at(-1);
    await page.choose("Учу", other);
    assert.equal(await page.eval(`document.querySelector('[data-menu="Учу"]').value`), other);
    assert.equal(await focused(page), "Учу");
    assert.deepEqual(page.errors, []);
});
