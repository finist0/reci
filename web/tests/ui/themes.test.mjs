// Авто and the palettes picked in the settings and seen on the page as the system
// goes dark and light, which Emulation.setEmulatedMedia switches.
// Usage: node --test web/tests/ui/themes.test.mjs

import { confirmPreview, openSettings } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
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
const stored = page => page.eval("JSON.parse(localStorage.getItem('reci.study.prefs'))");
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
    await openSettings(page, "themes");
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
    await confirmPreview(page);
    assert.deepEqual(await on(page), ["Липа"]);
    await night(page, true);
    assert.equal(await bg(page), LIPA);
    await page.tap('[data-act="theme"]', "Ноћ");
    await confirmPreview(page);
    assert.equal(await bg(page), NOC);
    await night(page, false);
    assert.equal(await bg(page), NOC);
    const prefs = await stored(page);
    assert.deepEqual([prefs.theme, prefs.themeMode], [5, "palette"]);
    await page.tap('[data-act="autotheme"]');
    await confirmPreview(page);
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
        await page.tap(`[data-act="wintertheme"][data-arg="${mode}"]`);
        await confirmPreview(page);
        assert.deepEqual([(await stored(page)).themeMode, (await stored(page)).theme], [mode, 6]);
        assert.equal(await bg(page), "#061122");
        assert.equal(await page.eval("document.querySelector('.theme.on').dataset.arg"), mode);
    }
    await page.reload();
    await page.waitFor("document.querySelector('.winter-artwork')?.naturalWidth > 0");
    assert.equal(await page.eval("document.querySelector('.winter-artwork').src.split('/').at(-1)"), "winter-aurora.webp");
    await openSettings(page, "themes");
    await page.tap('[data-act="autotheme"]');
    await confirmPreview(page);
    assert.equal((await stored(page)).themeMode, "auto");
});

// In the season of snow a browser that never picked a theme opens on the fir branch, also with the
// switch of the seasonal look of older versions off; with a theme picked it keeps what it had.
test("a browser that never picked a theme gets the fir branch in winter", async t => {
    const winterDay = async storage => {
        const page = await launch({ today: "2026-12-20", storage });
        t.after(() => page.close());
        await page.open(server.url);
        await page.waitFor("document.querySelector('.screen.card')");
        return page;
    };
    const artwork = page => page.eval("document.querySelector('.winter-artwork')?.src.split('/').at(-1) ?? null");
    const page = await winterDay();
    assert.equal(await artwork(page), "winter-fir.webp");
    assert.equal(await bg(page), "#061122");
    await settings(page);
    assert.deepEqual(await on(page), ["Еловая ветка"]);
    assert.equal(await page.eval("document.body.innerText.includes('Сезонное оформление')"), false, "the switch of the seasonal look is still there");
    assert.equal((await stored(page))?.themeMode ?? null, null, "nothing is stored until a pick");
    const off = await winterDay({ "reci.prefs": JSON.stringify({ seasonal: false }) });
    assert.equal(await artwork(off), "winter-fir.webp");
    const picked = await winterDay({ "reci.prefs": JSON.stringify({ theme: 2, themeMode: "auto" }) });
    assert.equal(await artwork(picked), null);
    assert.equal(await bg(picked), LIPA);
});

// A tile shows the right top corner of its picture, half its width, the drifts the right bottom
// one (tests/winter-themes.json, tile); a title of two words takes two lines.
test("a winter tile shows a corner of its picture and its title on two lines", async t => {
    const winter = JSON.parse(readFileSync(new URL("../../../tests/winter-themes.json", import.meta.url), "utf-8"));
    const page = await app(t);
    await settings(page);
    await page.waitFor("[...document.querySelectorAll('.winter-swatch img')].every(i => i.complete && i.naturalWidth > 0)");
    const tiles = await page.eval(`[...document.querySelectorAll('[data-act=wintertheme]')].map(b => {
        const s = b.querySelector('.winter-swatch'), i = s.querySelector('img');
        const box = s.getBoundingClientRect(), img = i.getBoundingClientRect();
        const inner = { left: box.left + s.clientLeft, top: box.top + s.clientTop, width: s.clientWidth, height: s.clientHeight };
        const title = b.querySelector('.winter-title');
        return { mode: b.dataset.arg, name: b.dataset.theme, share: inner.width / img.width, tileTop: box.top,
            right: Math.abs(img.right - (inner.left + inner.width)), top: Math.abs(img.top - inner.top),
            bottom: Math.abs(img.bottom - (inner.top + inner.height)), taller: img.height > inner.height,
            lines: Math.round(title.getBoundingClientRect().height / parseFloat(getComputedStyle(title).lineHeight)),
            text: title.innerText, align: getComputedStyle(title).textAlign };
    })`);
    assert.equal(tiles.length, winter.modes.length);
    for (const tile of tiles) {
        assert.ok(Math.abs(tile.share - winter.tile.share) < 0.02, `${tile.mode}: ${tile.share}`);
        assert.ok(tile.right < 1, `${tile.mode} at the right`);
        assert.ok(tile.taller, `${tile.mode} shows a part of the height`);
        assert.ok((winter.tile.bottom.includes(tile.mode) ? tile.bottom : tile.top) < 1, `${tile.mode} at its corner`);
        assert.equal(tile.lines, tile.name.includes(" ") ? 2 : 1, tile.name);
        assert.equal(tile.text, tile.name.replace(" ", "\n"));
        assert.equal(tile.align, "center");
    }
    assert.deepEqual(tiles.map(x => x.name), winter.titles);
    // The tiles stand in one line, whatever their titles.
    for (const tile of tiles) assert.ok(Math.abs(tile.tileTop - tiles[0].tileTop) < 1, tile.mode);
});

// Своя тема is gone after 2.14: a browser that kept it shows the palette it stored for older
// versions, the one nearest to its colours, picked among the tiles, and its colours go nowhere.
test("Своя тема of an older version shows the palette nearest to it", async t => {
    const prefs = { deck: "sr-ru", theme: 5, themeMode: "custom", customDark: true, customBg: "#000000", customCard: "#1E1E1E",
        customAccent: "#F2B84B", customWord: "#FFFFFF" };
    const page = await app(t, { "reci.prefs": JSON.stringify(prefs) });
    assert.equal(await bg(page), NOC);
    await settings(page);
    assert.deepEqual(await on(page), ["Ноћ"]);
    assert.equal(await page.eval("document.querySelector('[data-act=\"customtheme\"]')"), null);
    assert.doesNotMatch(await page.text(), /Своя/);
    const saved = await page.eval("import('./v216/store.js').then(S => JSON.parse(JSON.stringify(S.exportData())).prefs)");
    assert.equal(saved.theme, 5);
    assert.deepEqual(Object.keys(saved).filter(k => k.startsWith("custom")), []);
    assert.deepEqual(page.errors, []);
});

// A file saved by a version before the modes, with Ноћ picked, replaces the palette of Своя.
test("an old progress file brings its palette", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ deck: "sr-ru", theme: 1, themeMode: "custom", customDark: false,
        customBg: "#E9EEF6", customCard: "#FFFFFF", customAccent: "#2F5DA8", customWord: "#1F3A5F" }) });
    assert.equal(await bg(page), "#EAF1F2");
    await page.eval(`import('./v216/store.js').then(S => S.importData({ app: "reci", format: 1, prefs: { theme: 5 }, progress: {} }))`);
    await page.waitFor(`getComputedStyle(document.documentElement).getPropertyValue('--bg').trim() === "${NOC}"`);
    assert.equal(await bg(page), NOC);
});

async function accessiblePages(page) {
    const { nodes } = await page.send("Accessibility.getFullAXTree", {});
    return nodes.filter(node => !node.ignored && node.role.value === "group" && /, \d+ \/ 15$/.test(node.name?.value))
        .map(node => node.name.value);
}

test("Tab reaches Edit on saved fir and Choose on the browsed palette", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ theme: 6, themeMode: "winter-fir" }) });
    await settings(page);
    async function tabTo(selector, backwards = false) {
        for (const type of ["rawKeyDown", "keyUp"]) {
            await page.send("Input.dispatchKeyEvent", { type, key: "Tab", code: "Tab", windowsVirtualKeyCode: 9, modifiers: backwards ? 8 : 0 });
        }
        assert.ok(await page.eval(`document.activeElement.matches(${JSON.stringify(selector)})`), selector);
    }
    await page.eval("document.querySelector('[data-act=back]').focus()");
    await tabTo('[data-mode="winter-fir"] [data-act=edittheme]');
    const fir = await page.eval("document.querySelector('[data-mode=winter-fir]').getAttribute('aria-label')");
    assert.deepEqual(await accessiblePages(page), [fir]);
    await page.enter();
    await tabTo('[data-input=glassblur]');
    await tabTo('[data-input=glassdim]');
    await tabTo('[data-act=autotheme]');
    await tabTo('[data-act=theme][data-arg="0"]');
    await page.enter();
    await page.waitFor("((p) => Math.abs(p.scrollLeft - p.clientWidth) < 2)(document.querySelector('.theme-pager'))");
    assert.equal((await stored(page)).themeMode, "winter-fir");
    assert.deepEqual(await accessiblePages(page), ["Кајмак, 2 / 15"]);
    await tabTo('[data-act=autotheme]', true);
    await tabTo('[data-act=picktheme][data-arg="0"]', true);
    await page.enter();
    assert.equal((await stored(page)).themeMode, "palette");
    assert.equal((await stored(page)).theme, 0);
});

test("a swipe browses the next theme before Choose applies it", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ theme: 6, themeMode: "winter-snow" }) });
    await settings(page);
    assert.equal(await page.eval("!!document.querySelector('[data-glass-preview]')"), false);
    const at = await page.point('.theme-page[data-mode=winter-snow] .theme-picture');
    const width = await page.eval("document.querySelector('.theme-pager').clientWidth");
    const start = Date.now() / 1000;
    for (let step = 0; step <= 10; step++) {
        const x = at.x + width * (0.36 - 0.072 * step);
        await page.send("Input.dispatchTouchEvent", { type: step ? "touchMove" : "touchStart",
            timestamp: start + step * 0.04, touchPoints: [{ x, y: at.y }] });
    }
    await page.send("Input.dispatchTouchEvent", { type: "touchEnd", timestamp: start + 0.48, touchPoints: [] });
    await page.waitFor("Math.abs(document.querySelector('.theme-page[data-mode=winter-flurries]').getBoundingClientRect().left - document.querySelector('.theme-pager').getBoundingClientRect().left) < 2");
    const flurries = await page.eval("document.querySelector('[data-mode=winter-flurries]').getAttribute('aria-label')");
    assert.deepEqual(await accessiblePages(page), [flurries]);
    assert.equal((await stored(page)).themeMode, "winter-snow");
    await page.tap('[data-act="picktheme"][data-arg="winter-flurries"]');
    assert.equal((await stored(page)).themeMode, "winter-flurries");
    assert.equal(await page.eval("!!document.querySelector('[data-glass-preview]')"), false);
    await page.tap('[data-act="edittheme"]');
    assert.equal(await page.eval("!!document.querySelector('[data-glass-preview]')"), true);
    assert.deepEqual(page.errors, []);
});

test("winter preview matches the live surface and editor visibility survives redraw", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ themeMode: "winter-fir", theme: 6, glassDim: 70, glassBlur: 35 }) });
    const surface = selector => page.eval("(() => { const s = getComputedStyle(document.querySelector(" + JSON.stringify(selector) + ")); return [s.backgroundImage, s.backdropFilter]; })()");
    await night(page, false);
    const card = await surface(".card-wrap");
    await settings(page);
    assert.deepEqual(await surface("[data-mode=winter-fir] .glass-mock"), card);
    await page.tap('[data-act="edittheme"]');
    await page.tap('[data-act="autotheme"]');
    await page.waitFor("document.querySelector('.theme-pager').scrollLeft < 1");
    assert.equal((await stored(page)).themeMode, "winter-fir");
    await page.eval("window.beforeThemeRedraw = document.querySelector('.glass-row')");
    await night(page, true);
    await page.waitFor("document.querySelector('.glass-row') !== window.beforeThemeRedraw && document.querySelector('.glass-row').hidden");
    await page.tap('[data-act=wintertheme][data-arg=winter-fir]');
    await page.waitFor("!document.querySelector('.glass-row').hidden");
});

test("narrow and landscape previews keep the winter artwork focus and sample word", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ themeMode: "winter-fir", theme: 6 }) });
    await settings(page);
    for (const [width, height] of [[320, 568], [1024, 600]]) {
        await page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 1, mobile: true });
        for (const [key, focus] of [["winter-fir", "0%"], ["winter-drifts", "100%"]]) {
            const style = await page.eval("(() => { const p = document.querySelector('[data-mode=" + key + "]'); const word = p.querySelector('.glass-word'); return [getComputedStyle(p.querySelector('img')).objectPosition, word.clientWidth, word.scrollWidth]; })()");
            assert.equal(style[0], "50% " + focus);
            assert.ok(style[1] >= style[2], key + " sample word at " + width);
        }
    }
});

test("browser text size scales each kind of picker label", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ themeMode: "winter-fir", theme: 6 }) });
    await settings(page);
    const selectors = [
        '[data-act="autotheme"] > span:last-child', '[data-act="theme"] > span:last-child',
        '[data-act="wintertheme"][data-arg="winter-fir"] .winter-title',
        '[data-act="edittheme"] .setting-title', '[data-act="picktheme"] strong',
    ];
    const sizes = () => page.eval(JSON.stringify(selectors) + ".map(s => parseFloat(getComputedStyle(document.querySelector(s)).fontSize))");
    const lineHeight = () => page.eval("parseFloat(getComputedStyle(document.querySelector('.winter-title')).lineHeight)");
    const normalLine = await lineHeight();
    const normal = await sizes();
    await page.send("Page.setFontSizes", { fontSizes: { standard: 32 } });
    const large = await sizes();
    assert.ok(await lineHeight() >= 1.9 * normalLine, "both winter caption lines scale");
    selectors.forEach((selector, i) => assert.ok(large[i] >= 1.9 * normal[i], selector));
});
