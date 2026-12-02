// Авто, the palettes and Своя тема picked in the settings and seen on the page as the system
// goes dark and light, which Emulation.setEmulatedMedia switches.
// Usage: node --test web/tests/ui/themes.test.mjs

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, storage) {
    const page = await launch({ storage });
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

const LIPA = "#EEF2E6", SUMA = "#111612", NOC = "#14161B";

const bg = page => page.eval("getComputedStyle(document.documentElement).getPropertyValue('--bg').trim()");
const stored = page => page.eval("JSON.parse(localStorage.getItem('reci.prefs'))");
const on = page => page.eval("[...document.querySelectorAll('.theme.on')].map(e => e.dataset.theme)");

async function night(page, dark) {
    await page.send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-color-scheme", value: dark ? "dark" : "light" }] });
    await page.sleep(100);
}

async function settings(page) {
    await page.tap('[data-act="settings"]');
}

test("a new browser follows the system as it changes", async t => {
    const page = await app(t);
    assert.equal(await bg(page), LIPA);
    await night(page, true);
    assert.equal(await bg(page), SUMA);
    assert.equal(await page.eval("document.querySelector('meta[name=theme-color]').content"), SUMA);
    assert.equal(await page.eval("document.documentElement.style.colorScheme"), "dark");
    await settings(page);
    assert.deepEqual(await on(page), ["Авто"]);
    await night(page, false);
    assert.equal(await bg(page), LIPA);
    assert.deepEqual(page.errors, []);
});

// Липа was the default before Авто: a browser that kept it follows the system now, one with
// another palette keeps it.
test("a palette kept from before Авто", async t => {
    let page = await app(t, { "reci.prefs": JSON.stringify({ deck: "sr-ru", theme: 2 }) });
    await night(page, true);
    assert.equal(await bg(page), SUMA);
    page = await app(t, { "reci.prefs": JSON.stringify({ deck: "sr-ru", theme: 5 }) });
    assert.equal(await bg(page), NOC);
    await night(page, false);
    assert.equal(await bg(page), NOC);
});

test("a picked palette stays whatever the system", async t => {
    const page = await app(t);
    await settings(page);
    await page.tap('[data-act="theme"]', "Липа");
    assert.deepEqual(await on(page), ["Липа"]);
    await night(page, true);
    assert.equal(await bg(page), LIPA);
    await page.tap('[data-act="theme"]', "Ноћ");
    assert.equal(await bg(page), NOC);
    await night(page, false);
    assert.equal(await bg(page), NOC);
    const prefs = await stored(page);
    assert.deepEqual([prefs.theme, prefs.themeMode], [5, "palette"]);
    await page.tap('[data-act="autotheme"]');
    assert.deepEqual(await on(page), ["Авто"]);
    assert.equal(await bg(page), LIPA);
    await night(page, true);
    assert.equal(await bg(page), SUMA);
});

test("the editor applies the colours picked, and only them", async t => {
    const page = await app(t);
    await settings(page);
    await page.tap('[data-act="customtheme"]');
    assert.match(await page.text(), /Своя тема/);
    // It starts from the palette on screen.
    assert.equal(await page.eval("document.querySelector('.pick.on').getAttribute('aria-label')"), LIPA);
    await page.tap('[data-act="themebase"]', "Тёмная");
    for (const s of ["bg:#000000", "card:#1E1E1E", "accent:#F2B84B", "word:#7D8594"]) await page.tap(`[data-arg="${s}"]`);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('[data-warning]')].map(e => e.dataset.warning)"), ["word"]);
    assert.equal(await page.eval("document.querySelector('.preview').style.background"), "rgb(0, 0, 0)");
    await page.tap('[data-arg="word:#FFFFFF"]');
    assert.equal(await page.eval("document.querySelectorAll('[data-warning]').length"), 0);
    // Nothing changes until the button.
    assert.equal(await bg(page), LIPA);
    assert.equal((await stored(page)).themeMode, undefined);
    await page.tap('[data-act="applytheme"]', "Применить");
    await page.waitFor("document.querySelector('.screen.settings')");
    assert.equal(await bg(page), "#000000");
    const prefs = await stored(page);
    assert.deepEqual([prefs.themeMode, prefs.theme, prefs.customDark, prefs.customBg, prefs.customCard, prefs.customAccent, prefs.customWord],
        ["custom", 5, true, "#000000", "#1E1E1E", "#F2B84B", "#FFFFFF"]);
    assert.deepEqual(await on(page), ["Своя"]);
    await night(page, true);
    await night(page, false);
    assert.equal(await bg(page), "#000000");
    await page.reload();
    assert.equal(await bg(page), "#000000");

    // Opened again, it shows the colours applied; leaving it by Back keeps them.
    await settings(page);
    await page.tap('[data-act="customtheme"]');
    await page.tap('[data-arg="accent:#5CC8A8"]');
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.settings')");
    assert.equal((await stored(page)).customAccent, "#F2B84B");
    assert.deepEqual(page.errors, []);
});

test("switching the base starts from its palette", async t => {
    const page = await app(t);
    await settings(page);
    await page.tap('[data-act="customtheme"]');
    await page.tap('[data-act="themebase"]', "Тёмная");
    assert.equal(await page.eval("document.querySelector('.pick.on').getAttribute('aria-label')"), SUMA);
    assert.equal(await page.eval("document.querySelectorAll('.pick').length"), 80);
    await page.tap('[data-act="themebase"]', "Светлая");
    assert.equal(await page.eval("document.querySelector('.pick.on').getAttribute('aria-label')"), LIPA);
});

// A file saved by a version before the modes, with Ноћ picked, replaces Своя.
test("an old progress file brings its palette", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ deck: "sr-ru", theme: 1, themeMode: "custom", customDark: false,
        customBg: "#E9EEF6", customCard: "#FFFFFF", customAccent: "#2F5DA8", customWord: "#1F3A5F" }) });
    assert.equal(await bg(page), "#E9EEF6");
    await page.eval(`import('./js/store.js').then(S => S.importData({ app: "reci", format: 1, prefs: { theme: 5 }, progress: {} }))`);
    await page.sleep(100);
    assert.equal(await bg(page), NOC);
});
