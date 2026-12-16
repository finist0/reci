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

// Waits until the page has heard of the switch; a switch to the current theme fires nothing.
async function night(page, dark) {
    await page.eval(`(() => {
        const q = (window.reciNightQuery ??= matchMedia("(prefers-color-scheme: dark)"));
        window.reciNight = q.matches === ${dark};
        // The app hears it first, as it asked first; past this task its new colours are set.
        if (!window.reciNight) q.addEventListener("change", () => setTimeout(() => (window.reciNight = true)), { once: true });
    })()`);
    await page.send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-color-scheme", value: dark ? "dark" : "light" }] });
    await page.waitFor("window.reciNight");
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

test("all six winter themes are selectable and the choice survives a reload", async t => {
    const page = await app(t);
    await settings(page);
    const modes = await page.eval("[...document.querySelectorAll('[data-act=wintertheme]')].map(el => el.dataset.arg)");
    assert.equal(modes.length, 6);
    for (const mode of modes) {
        await page.tap(`[data-arg="${mode}"]`);
        assert.deepEqual([(await stored(page)).themeMode, (await stored(page)).theme], [mode, 6]);
        assert.equal(await bg(page), "#061122");
        assert.equal(await page.eval("document.querySelector('.theme.on').dataset.arg"), mode);
    }
    await page.reload();
    await page.waitFor("document.querySelector('.winter-artwork')?.naturalWidth > 0");
    assert.equal(await page.eval("document.querySelector('.winter-artwork').src.split('/').at(-1)"), "winter-aurora.webp");
    await page.tap('[data-act="settings"]');
    await page.tap('[data-act="autotheme"]');
    assert.equal((await stored(page)).themeMode, "auto");
});

test("the editor applies the colours picked, and only them", async t => {
    const page = await app(t);
    await settings(page);
    await page.tap('[data-act="customtheme"]');
    assert.match(await page.text(), /Своя тема/);
    // It starts from the palette on screen.
    assert.equal(await page.eval("document.querySelector('.pick.on').getAttribute('aria-label')"), LIPA);
    await page.tap('[data-act="themebase"]', "Тёмная");
    for (const s of ["bg:#000000", "card:#14305A", "accent:#C89B22", "word:#8E96A3"]) await page.tap(`[data-arg="${s}"]`);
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
        ["custom", 5, true, "#000000", "#14305A", "#C89B22", "#FFFFFF"]);
    assert.deepEqual(await on(page), ["Своя"]);
    await night(page, true);
    await night(page, false);
    assert.equal(await bg(page), "#000000");
    await page.reload();
    assert.equal(await bg(page), "#000000");

    // Opened again, it shows the colours applied; leaving it by Back keeps them.
    await settings(page);
    await page.tap('[data-act="customtheme"]');
    await page.tap('[data-arg="accent:#51B296"]');
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.settings')");
    assert.equal((await stored(page)).customAccent, "#C89B22");
    assert.deepEqual(page.errors, []);
});

test("switching the base starts from its palette", async t => {
    const page = await app(t);
    await settings(page);
    await page.tap('[data-act="customtheme"]');
    await page.tap('[data-act="themebase"]', "Тёмная");
    assert.equal(await page.eval("document.querySelector('.pick.on').getAttribute('aria-label')"), SUMA);
    assert.equal(await page.eval("document.querySelectorAll('.pick').length"), 43);
    await page.tap('[data-act="themebase"]', "Светлая");
    assert.equal(await page.eval("document.querySelector('.pick.on').getAttribute('aria-label')"), LIPA);
});

const picked = page => page.eval("[...document.querySelectorAll('.pick.on')].map(e => e.dataset.arg)");
const OLD = { customBg: "#121212", customCard: "#241A1F", customAccent: "#8A4E7A", customWord: "#7D8594" };

// Colours applied from the swatches of an older version show picked, first in their rows, and
// stay there to be picked back.
test("the editor keeps colours of old swatches", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ deck: "sr-ru", theme: 7, themeMode: "custom", customDark: true, ...OLD }) });
    assert.equal(await bg(page), "#121212");
    await settings(page);
    await page.tap('[data-act="customtheme"]');
    const old = ["bg:#121212", "card:#241A1F", "accent:#8A4E7A", "word:#7D8594"];
    assert.deepEqual(await picked(page), old);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('.swatches')].map(e => e.firstElementChild.dataset.arg)"), old);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('[data-warning]')].map(e => e.dataset.warning)"), ["accent"]);
    await page.tap('[data-arg="bg:#0B2245"]');
    assert.equal((await picked(page))[0], "bg:#0B2245");
    await page.tap('[data-arg="bg:#121212"]');
    await page.tap('[data-act="themebase"]', "Светлая");
    assert.equal(await page.eval("document.querySelector('[data-arg=\"bg:#121212\"]')"), null);
    await page.tap('[data-act="themebase"]', "Тёмная");
    assert.deepEqual(await picked(page), ["bg:#111612", "card:#1A211B", "accent:#7EAF63", "word:#E6F0E0"]);
    for (const s of old) await page.tap(`[data-arg="${s}"]`);
    await page.tap('[data-act="applytheme"]', "Применить");
    await page.waitFor("document.querySelector('.screen.settings')");
    const prefs = await stored(page);
    assert.deepEqual([prefs.customBg, prefs.customCard, prefs.customAccent, prefs.customWord], Object.values(OLD));
    assert.equal(await bg(page), "#121212");
    assert.deepEqual(page.errors, []);
});

test("old colours applied untouched stay as they were", async t => {
    const prefs = { deck: "sr-ru", theme: 5, themeMode: "custom", customDark: true, customBg: "#000000", customCard: "#1E1E1E",
        customAccent: "#F2B84B", customWord: "#FFFFFF" };
    const page = await app(t, { "reci.prefs": JSON.stringify(prefs) });
    await settings(page);
    await page.tap('[data-act="customtheme"]');
    assert.deepEqual(await picked(page), ["bg:#000000", "card:#1E1E1E", "accent:#F2B84B", "word:#FFFFFF"]);
    await page.tap('[data-act="applytheme"]', "Применить");
    await page.waitFor("document.querySelector('.screen.settings')");
    const after = await stored(page);
    assert.deepEqual([after.themeMode, after.theme, after.customBg, after.customCard, after.customAccent, after.customWord],
        ["custom", 5, "#000000", "#1E1E1E", "#F2B84B", "#FFFFFF"]);
});

// A file saved by a version before the modes, with Ноћ picked, replaces Своя.
test("an old progress file brings its palette", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ deck: "sr-ru", theme: 1, themeMode: "custom", customDark: false,
        customBg: "#E9EEF6", customCard: "#FFFFFF", customAccent: "#2F5DA8", customWord: "#1F3A5F" }) });
    assert.equal(await bg(page), "#E9EEF6");
    await page.eval(`import('./js/store.js').then(S => S.importData({ app: "reci", format: 1, prefs: { theme: 5 }, progress: {} }))`);
    await page.waitFor(`getComputedStyle(document.documentElement).getPropertyValue('--bg').trim() === "${NOC}"`);
    assert.equal(await bg(page), NOC);
});
