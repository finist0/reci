// The seasonal look on the card screen: by the date the app takes for the device's, off and on
// in the settings, and never over a text, an icon or a control, on narrow and wide phones, in
// light and dark, with the largest word and with and without the answer buttons. The
// counterpart of SeasonUiTest.kt and SeasonUITests.swift.
// Usage: node --test web/tests/ui/season.test.mjs

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, today, storage = {}) {
    const page = await launch({ today, storage });
    t.after(() => page.close());
    await page.open(server.url);
    await page.waitFor("document.fonts.ready.then(() => !!document.querySelector('.card-wrap'))");
    return page;
}

// What is on screen of the season: its name, the parts drawn and the icon of the tab.
const look = page => page.eval(`(() => ({
    season: document.querySelector(".season-top")?.dataset.season ?? "",
    drift: !!document.querySelector(".season-drift"),
    caps: [...document.querySelectorAll(".season-top svg[data-on]")].map(e => e.dataset.on).join(),
    flakes: document.querySelectorAll(".season-flake").length,
    garland: !!document.querySelector(".season-garland"),
    icon: document.querySelector('link[rel="icon"]').getAttribute("href"),
}))()`);

// Snow lies on the chip of the words, twice on the buttons beside it and on the answers.
const CAPS = "deck,icons,icons,marks";
const NONE = { season: "", drift: false, caps: "", flakes: 0, garland: false, icon: "icon-192.png" };
const SNOW = { season: "snow", drift: true, caps: CAPS, flakes: 3, garland: false, icon: "icon-192-snow.png" };
const GARLAND = { ...SNOW, season: "garland", garland: true, icon: "icon-192-garland.png" };

test("the look follows the date of the device", async t => {
    for (const [today, want] of [["2026-11-30", NONE], ["2026-12-01", SNOW], ["2026-12-15", GARLAND], ["2027-01-15", GARLAND],
        ["2027-01-16", SNOW], ["2028-02-29", SNOW], ["2027-03-01", NONE]]) {
        const page = await app(t, today);
        await page.waitFor(want.drift ? "!!document.querySelector('.season-drift')" : "true");
        assert.deepEqual(await look(page), want, today);
        assert.deepEqual(page.errors, []);
        await page.close();
    }
});

test("«Сезонное оформление» off takes the look and the icon away, on brings them back", async t => {
    const page = await app(t, "2026-12-20");
    await page.waitFor("!!document.querySelector('.season-drift')");
    await page.tap('[data-act="settings"]');
    assert.equal(await page.eval(`document.querySelector('[data-act="seasonal"] .switch').classList.contains("on")`), true);
    await page.tap('[data-act="seasonal"]');
    assert.equal(await page.eval(`document.querySelector('[data-act="seasonal"] .switch').classList.contains("on")`), false);
    await page.tap('[data-act="back"]');
    assert.deepEqual(await look(page), NONE);
    assert.equal(await page.eval("import('./js/store.js').then(S => S.prefs.seasonal)"), false);
    // It stays off after a reload.
    await page.reload();
    assert.deepEqual(await look(page), NONE);
    await page.tap('[data-act="settings"]');
    await page.tap('[data-act="seasonal"]');
    await page.tap('[data-act="back"]');
    await page.waitFor("!!document.querySelector('.season-drift')");
    assert.deepEqual(await look(page), GARLAND);
    assert.deepEqual(page.errors, []);
});

test("the label of the setting is in the language of the interface", async t => {
    for (const [lang, label] of [["ru", "Сезонное оформление"], ["en", "Seasonal look"], ["sr", "Сезонски изглед"]]) {
        const page = await app(t, "2026-07-01", { "reci.prefs": JSON.stringify({ uiLang: lang }) });
        await page.tap('[data-act="settings"]');
        assert.equal(await page.eval(`document.querySelector('[data-act="seasonal"] .setting-title').textContent`), label, lang);
        await page.close();
    }
});

// Everything the user reads or taps, against every shape of the season. A text is taken where
// it is seen: a long card cuts its text at its edges.
const CHECK = `(() => {
    const shapes = [...document.querySelectorAll(".season-top svg :is(path, ellipse, rect), .season-bottom svg :is(path, ellipse, rect)")]
        .map(e => ({ what: e.getAttribute("class") ?? e.tagName, r: e.getBoundingClientRect(), on: e.closest("svg").dataset.on }));
    const clip = (r, el) => {
        let a = { left: r.left, top: r.top, right: r.right, bottom: r.bottom };
        for (let p = el; p && p !== document.body; p = p.parentElement) {
            if (getComputedStyle(p).overflow === "visible") continue;
            const c = p.getBoundingClientRect();
            a = { left: Math.max(a.left, c.left), top: Math.max(a.top, c.top), right: Math.min(a.right, c.right), bottom: Math.min(a.bottom, c.bottom) };
        }
        return a.right > a.left && a.bottom > a.top ? a : null;
    };
    const things = [];
    const walker = document.createTreeWalker(document.getElementById("app"), NodeFilter.SHOW_TEXT);
    for (let n; (n = walker.nextNode());) {
        if (!n.textContent.trim() || n.parentElement.closest(".season-top, .season-bottom")) continue;
        const range = document.createRange();
        range.selectNodeContents(n);
        for (const r of range.getClientRects()) {
            const seen = clip(r, n.parentElement);
            if (seen) things.push({ what: "text " + n.textContent.trim().slice(0, 24), r: seen });
        }
    }
    for (const e of document.querySelectorAll("#app svg.ic, #app button, #app [data-act], #app input")) {
        const seen = clip(e.getBoundingClientRect(), e.parentElement);
        if (seen) things.push({ what: (e.dataset.act ?? e.getAttribute("class") ?? e.tagName), r: seen, button: e.tagName === "BUTTON" ? e : null });
    }
    // A shape's box does not hold its outline: a pixel more on each side. The one exception: snow
    // lying on a surface may touch its top edge, so it keeps off the buttons that are or lie in
    // that surface by lying wholly above the edge. Texts and icons keep the pixel.
    const meet = (s, r) => s.left - 1 < r.right && s.right + 1 > r.left && s.top - 1 < r.bottom && s.bottom + 1 > r.top;
    const hits = [];
    for (const s of shapes) {
        const host = s.on && document.querySelector((s.on === "marks" ? ".controls ." : ".topbar .") + s.on);
        for (const t of things) {
            const lies = host && t.button && host.contains(t.button);
            if (lies ? s.r.bottom > host.getBoundingClientRect().top + 0.05 : meet(s.r, t.r)) hits.push(s.what + " over " + t.what);
        }
    }
    return { shapes: shapes.length, things: things.length, hits: [...new Set(hits)] };
})()`;

async function showShortCard(page) {
    const short = "(e => e && e.scrollHeight <= e.clientHeight + 1)(document.querySelector('.card-scroll'))";
    for (let i = 0; i < 60 && !(await page.eval(short)); i++) {
        const id = await page.eval("document.querySelector('.card-scroll').dataset.scroll");
        await page.tap('[data-act="next"]');
        await page.waitFor(`document.querySelector('.card-scroll')?.dataset.scroll !== ${JSON.stringify(id)}`);
    }
    assert.ok(await page.eval(short), "no short card in 60 taps");
}

test("the look lies over no text and no control", async t => {
    const page = await app(t, "2026-12-20");
    for (const card of ["long", "short"]) {
        if (card === "short") await showShortCard(page);
        for (const [width, height] of [[320, 568], [360, 640], [360, 780], [412, 915]]) {
            await page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 2, mobile: true });
            for (const theme of ["light", "dark"]) {
                await page.send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-color-scheme", value: theme }] });
                await page.waitFor(`document.documentElement.style.colorScheme === "${theme}"`);
                for (const [wordSize, useMarks] of [[42, true], [72, true], [72, false]]) {
                    await page.eval(`import('./js/store.js').then(S => S.setPrefs({ wordSize: ${wordSize}, useMarks: ${useMarks} }))`);
                    await page.waitFor(`!!document.querySelector('.season-drift') && !!document.querySelector('.season-garland')
                        && document.documentElement.style.getPropertyValue('--word-size') === '${wordSize}px'`);
                    const r = await page.eval(CHECK);
                    const where = `${card} card, ${width}x${height}, ${theme}, word ${wordSize}, marks ${useMarks}`;
                    assert.ok(r.shapes >= 10 && r.things > 10, `${where}: ${JSON.stringify(r)}`);
                    assert.deepEqual(r.hits, [], where);
                    // Each pile of snow lies on the straight part of the top edge of its surface.
                    const caps = await page.eval(`[...document.querySelectorAll(".season-top svg[data-on]")].map(svg => {
                        const host = document.querySelector((svg.dataset.on === "marks" ? ".controls ." : ".topbar .") + svg.dataset.on);
                        const h = host.getBoundingClientRect(), b = svg.querySelector(".season-cap").getBoundingClientRect();
                        const rad = Math.min(parseFloat(getComputedStyle(host).borderTopLeftRadius), h.height / 2);
                        return { on: svg.dataset.on, bottom: b.bottom - h.top, left: b.left - h.left - rad, right: h.right - rad - b.right, height: b.height };
                    })`);
                    assert.equal(caps.map(c => c.on).join(), useMarks ? CAPS : CAPS.replace(",marks", ""), where);
                    for (const c of caps) {
                        assert.ok(Math.abs(c.bottom) < 0.05 && c.left > -0.05 && c.right > -0.05 && c.height >= 2.5, `${where}: ${JSON.stringify(c)}`);
                    }
                    // The garland hangs under the drift, not in it.
                    const g = await page.eval(`(() => {
                        const drift = document.querySelector('.season-drift').getBoundingClientRect();
                        const parts = [...document.querySelector('.season-garland').parentElement.children].map(e => e.getBoundingClientRect());
                        return { drift: drift.bottom, garland: Math.min(...parts.map(b => b.top)) };
                    })()`);
                    assert.ok(g.garland >= g.drift - 0.01, `${where}: garland from ${g.garland}, drift down to ${g.drift}`);
                    // The smallest phone leaves too little room under the card for snowflakes.
                    const flakes = await page.eval("document.querySelectorAll('.season-flake').length");
                    assert.ok(flakes === 3 || (height < 600 && flakes === 0), `${where}: ${flakes} snowflakes`);
                }
            }
        }
    }
    assert.deepEqual(page.errors, []);
});
