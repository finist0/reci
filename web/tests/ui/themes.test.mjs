// Авто and the palettes picked in the settings and seen on the page as the system
// goes dark and light, which Emulation.setEmulatedMedia switches.
// Usage: node --test web/tests/ui/themes.test.mjs

import { enterSection, openSettings } from "./settings-navigation.mjs";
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

const CHOSEN = ".winter-page.on";
const pageOf = mode => `.winter-page[data-mode=${mode}]`;
const choose = (page, mode) => page.eval(`document.querySelector('${pageOf(mode)} .winter-caption button').click()`);
const shownMode = page => page.eval(`document.querySelector('${CHOSEN}')?.dataset.mode ?? null`);
// How far the page of a theme is from the start of the row.
const offset = (page, mode) => page.eval(`document.querySelector('${pageOf(mode)}').getBoundingClientRect().left - document.querySelector('.winter-row').getBoundingClientRect().left - 18`);

test("all six winter themes are selectable and the choice survives a reload", async t => {
    const winter = JSON.parse(readFileSync(new URL("../../../tests/winter-themes.json", import.meta.url), "utf-8"));
    const page = await app(t);
    await settings(page);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('.winter-page')].map(e => e.dataset.mode)"), winter.modes);
    assert.deepEqual(await page.eval("[...document.querySelectorAll('.winter-name')].map(e => e.textContent)"), winter.titles);
    for (const mode of winter.modes) {
        await choose(page, mode);
        await page.waitFor(`document.querySelector('${CHOSEN}')?.dataset.mode === "${mode}"`);
        assert.deepEqual([(await stored(page)).themeMode, (await stored(page)).theme], [mode, 6]);
        assert.equal(await bg(page), "#061122");
        assert.deepEqual(await on(page), [], "no palette is on");
    }
    await page.reload();
    await page.waitFor("document.querySelector('.winter-artwork')?.naturalWidth > 0");
    assert.equal(await page.eval("document.querySelector('.winter-artwork').src.split('/').at(-1)"), "winter-aurora.webp");
    await openSettings(page, "themes");
    await page.tap('[data-act="autotheme"]');
    assert.equal((await stored(page)).themeMode, "auto");
    assert.equal(await shownMode(page), null);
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
    const saved = await page.eval("import('./v226/store.js').then(S => JSON.parse(JSON.stringify(S.exportData())).prefs)");
    assert.equal(saved.theme, 5);
    assert.deepEqual(Object.keys(saved).filter(k => k.startsWith("custom")), []);
    assert.deepEqual(page.errors, []);
});

// A file saved by a version before the modes, with Ноћ picked, replaces the palette of Своя.
test("an old progress file brings its palette", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ deck: "sr-ru", theme: 1, themeMode: "custom", customDark: false,
        customBg: "#E9EEF6", customCard: "#FFFFFF", customAccent: "#2F5DA8", customWord: "#1F3A5F" }) });
    assert.equal(await bg(page), "#EAF1F2");
    await page.eval(`import('./v226/store.js').then(S => S.importData({ app: "reci", format: 1, prefs: { theme: 5 }, progress: {} }))`);
    await page.waitFor(`getComputedStyle(document.documentElement).getPropertyValue('--bg').trim() === "${NOC}"`);
    assert.equal(await bg(page), NOC);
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
    assert.equal(await page.eval(`document.querySelector("${CHOSEN}").dataset.mode`), "winter-fir");
    assert.equal(await page.eval("document.body.innerText.includes('Сезонное оформление')"), false, "the switch of the seasonal look is still there");
    assert.equal((await stored(page))?.themeMode ?? null, null, "nothing is stored until a pick");
    const off = await winterDay({ "reci.prefs": JSON.stringify({ seasonal: false }) });
    assert.equal(await artwork(off), "winter-fir.webp");
    const picked = await winterDay({ "reci.prefs": JSON.stringify({ theme: 2, themeMode: "auto" }) });
    assert.equal(await artwork(picked), null);
    assert.equal(await bg(picked), LIPA);
});

test("the winter themes stand first as whole screens, the next one in sight", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ theme: 2, themeMode: "palette" }) });
    await settings(page);
    for (const [width, height] of [[320, 568], [360, 640], [390, 844], [768, 1024], [740, 360]]) {
        await page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 2, mobile: true });
        await page.waitFor(`innerWidth === ${width}`);
        const o = await page.eval(`(() => {
            const box = s => { const r = document.querySelector(s).getBoundingClientRect(); return { l: r.left, r: r.right, t: r.top, b: r.bottom }; };
            const mini = document.querySelector(".mini"), inside = [...mini.querySelectorAll(".mini-pill, .mini-card, .mini-next")];
            const m = mini.getBoundingClientRect();
            return { first: box(".mini"), next: box(".winter-page:nth-child(2) .mini"), palettes: box(".themes"),
                out: inside.filter(e => { const r = e.getBoundingClientRect(); return r.left < m.left || r.right > m.right + 1 || r.bottom > m.bottom + 1; }).length,
                cut: [...mini.querySelectorAll(".mini-word, .mini-meaning, .mini-marks span, .mini-next")].filter(e => e.scrollWidth > e.clientWidth + 1).map(e => e.className),
                word: parseFloat(getComputedStyle(mini.querySelector(".mini-word")).fontSize), text: parseFloat(getComputedStyle(mini).fontSize) };
        })()`);
        const what = `${width}x${height}: ${JSON.stringify(o)}`;
        assert.ok(o.first.t < o.palettes.t, what);
        assert.ok(o.next.l < width - 30, "the next one peeps in, " + what);
        assert.equal(o.out, 0, what);
        assert.deepEqual(o.cut, [], what);
        assert.ok(o.text >= 8 && o.word >= 22, what);
    }
});

test("a tap on a picture chooses its theme, and the row slides to it", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ theme: 6, themeMode: "winter-snow" }) });
    await settings(page);
    const next = await page.eval(`(() => { const r = document.querySelector('${pageOf("winter-flurries")} .mini').getBoundingClientRect(); return { x: r.left + 15, y: r.top + 60 }; })()`);
    for (const type of ["touchStart", "touchEnd"]) await page.send("Input.dispatchTouchEvent", { type, touchPoints: type === "touchStart" ? [next] : [] });
    await page.waitFor(`document.querySelector('${CHOSEN}')?.dataset.mode === "winter-flurries"`);
    await page.waitFor("JSON.parse(localStorage.getItem('reci.prefs')).themeMode === 'winter-flurries'");
    await page.waitFor(`Math.abs(document.querySelector('${pageOf("winter-flurries")}').getBoundingClientRect().left - document.querySelector('.winter-row').getBoundingClientRect().left - 18) < 2`);
});

test("a finger turns the row and chooses nothing", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ theme: 6, themeMode: "winter-snow" }) });
    await settings(page);
    const at = await page.point(pageOf("winter-snow") + " .mini"), start = Date.now() / 1000;
    for (let step = 0; step <= 10; step++) {
        await page.send("Input.dispatchTouchEvent", { type: step ? "touchMove" : "touchStart",
            timestamp: start + step * 0.04, touchPoints: [{ x: at.x + 90 - 20 * step, y: at.y }] });
    }
    await page.send("Input.dispatchTouchEvent", { type: "touchEnd", timestamp: start + 0.48, touchPoints: [] });
    await page.waitFor(`Math.abs(document.querySelector('${pageOf("winter-flurries")}').getBoundingClientRect().left - document.querySelector('.winter-row').getBoundingClientRect().left - 18) < 2`);
    assert.equal((await stored(page)).themeMode, "winter-snow");
    assert.deepEqual(page.errors, []);
});

test("the editor takes the place of the row, and Применить brings the row back at the chosen theme", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ themeMode: "winter-frost", theme: 6 }) });
    await settings(page);
    assert.ok(Math.abs(await offset(page, "winter-frost")) < 2, "the row begins at the chosen theme");
    const box = () => page.eval("(() => { const r = document.querySelector('.winter-place').getBoundingClientRect(); return [r.top, r.height]; })()");
    const before = await box();
    await page.tap('[data-act="edittheme"]');
    await page.waitFor("document.querySelector('[data-glass-preview]')");
    assert.equal(await page.eval("document.querySelectorAll('.winter-row, .winter-page').length"), 0);
    assert.equal(await page.eval("document.activeElement.dataset.input"), "glassblur");
    const editor = await box();
    assert.ok(Math.abs(editor[0] - before[0]) < 1 && Math.abs(editor[1] - before[1]) < 24, `${before} ${editor}`);
    // A redraw keeps it open.
    await night(page, true);
    assert.equal(await page.eval("!!document.querySelector('[data-glass-preview]')"), true);
    await page.tap('[data-act="applytheme"]');
    await page.waitFor("document.querySelector('.winter-row')");
    assert.ok(Math.abs(await offset(page, "winter-frost")) < 2);
    assert.equal(await page.eval("document.activeElement.dataset.act"), "edittheme");
    // Left without it, the page shows the row next time, and the sliders keep what was set.
    await page.tap('[data-act="edittheme"]');
    await page.eval(`(() => { const s = document.querySelector('[data-input=glassdim]'); s.value = 80;
        for (const type of ["input", "change"]) s.dispatchEvent(new Event(type, { bubbles: true })); })()`);
    await page.tap('[data-act="back"]');
    await page.waitFor(`document.querySelector('[data-act="settingspage"]')`);
    await enterSection(page, "themes");
    assert.equal(await page.eval("!!document.querySelector('.winter-row')"), true);
    assert.equal((await stored(page)).glassDim, 80);
    assert.deepEqual(page.errors, []);
});

test("Tab and the arrows go through the winter themes", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ theme: 6, themeMode: "winter-snow" }) });
    await settings(page);
    const press = async key => { for (const type of ["rawKeyDown", "keyUp"]) await page.send("Input.dispatchKeyEvent", { type, key, code: key, windowsVirtualKeyCode: { Tab: 9, ArrowLeft: 37, ArrowRight: 39 }[key] }); };
    const at = () => page.eval("document.activeElement.closest('.winter-page')?.dataset.mode");
    await page.eval("document.querySelector('[data-act=back]').focus()");
    await press("Tab");
    assert.equal(await at(), "winter-snow");
    await press("ArrowRight");
    await press("ArrowRight");
    assert.equal(await at(), "winter-fir");
    await press("ArrowLeft");
    assert.equal(await at(), "winter-flurries");
    await page.enter();
    await page.waitFor(`document.querySelector('${CHOSEN}')?.dataset.mode === "winter-flurries"`);
    assert.equal(await page.eval("document.activeElement.dataset.act"), "edittheme");
});

test("a small screen has the glass of the real one", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ themeMode: "winter-fir", theme: 6, glassDim: 70, glassBlur: 35 }) });
    const surface = selector => page.eval("(() => { const s = getComputedStyle(document.querySelector(" + JSON.stringify(selector) + ")); return [s.backgroundImage, s.backdropFilter]; })()");
    const [card, pill, next] = [await surface(".card-wrap"), await surface(".deck"), await surface(".next")];
    await settings(page);
    const mini = pageOf("winter-fir");
    assert.deepEqual([await surface(mini + " .mini-card"), await surface(mini + " .mini-deck"), await surface(mini + " .mini-next")], [card, pill, next]);
});

test("browser text size scales each kind of picker label", async t => {
    const page = await app(t, { "reci.prefs": JSON.stringify({ themeMode: "winter-fir", theme: 6 }) });
    await settings(page);
    const selectors = ['[data-act="autotheme"] > span:last-child', '[data-act="theme"] > span:last-child', ".winter-name", ".winter-button"];
    const sizes = () => page.eval(JSON.stringify(selectors) + ".map(s => parseFloat(getComputedStyle(document.querySelector(s)).fontSize))");
    const normal = await sizes();
    await page.send("Page.setFontSizes", { fontSizes: { standard: 32 } });
    const large = await sizes();
    selectors.forEach((selector, i) => assert.ok(large[i] >= 1.9 * normal[i], selector));
});
