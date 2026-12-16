// "Матовость стекла" in the settings (tests/glass.json, web/tests/glass.test.mjs): the slider shows
// only under a winter theme, its preview follows it as it moves, and the card uses the setting.
// Usage: node --test web/tests/ui/glass.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";

const fixture = JSON.parse(readFileSync(new URL("../../../tests/glass.json", import.meta.url), "utf-8"));
const px = v => (v / fixture.max) * fixture.maxRadius;
const filter = v => (v === 0 ? "none" : `blur(${+px(v).toFixed(2)}px) saturate(1.1)`);

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, prefs = { theme: 6, themeMode: "winter-fir" }) {
    const page = await launch({ storage: { "reci.prefs": JSON.stringify(prefs) } });
    t.after(() => page.close());
    await page.send("Emulation.setDeviceMetricsOverride", { width: 412, height: 915, deviceScaleFactor: 2, mobile: true });
    await page.open(server.url);
    return page;
}

const rootFilter = page => page.eval("document.documentElement.style.getPropertyValue('--glass-blur')");
const cardFilter = page => page.eval("getComputedStyle(document.querySelector('.card-wrap')).backdropFilter");
const mockFilter = page => page.eval("getComputedStyle(document.querySelector('.glass-mock')).backdropFilter");
const stored = page => page.eval("JSON.parse(localStorage.getItem('reci.prefs')).glassBlur");

// The slider moved to v: the input events of the drag, then the release.
const drag = (page, v, release = true) => page.eval(`(() => {
    const s = document.querySelector('[data-input="glassblur"]');
    s.value = ${v};
    s.dispatchEvent(new Event("input", { bubbles: true }));
    ${release ? 's.dispatchEvent(new Event("change", { bubbles: true }));' : ""}
})()`);

test("the card has the default frosting, and the slider shows it", async t => {
    const page = await app(t);
    await page.waitFor("document.querySelector('.winter-artwork')");
    assert.equal(await cardFilter(page), filter(fixture.default));
    await page.tap('[data-act="settings"]');
    assert.equal(await page.eval("document.querySelector('[data-input=glassblur]').value"), String(fixture.default));
    assert.equal(await page.eval("document.querySelector('[data-glass-value]').textContent"), String(fixture.default));
    assert.match(await page.text(), new RegExp(fixture.label));
    assert.equal(await mockFilter(page), filter(fixture.default));
    assert.equal(await page.eval("document.querySelector('.glass-preview img').src.split('/').at(-1)"), "winter-fir.webp");
});

test("the slider is there under a winter theme only", async t => {
    for (const prefs of [{ theme: 2, themeMode: "palette" }, {}]) {
        const page = await app(t, prefs);
        await page.tap('[data-act="settings"]');
        assert.equal(await page.eval("document.querySelectorAll('[data-input=glassblur], .glass-preview').length"), 0);
        assert.doesNotMatch(await page.text(), new RegExp(fixture.label));
    }
    const page = await app(t, {});
    await page.tap('[data-act="settings"]');
    await page.tap('[data-arg="winter-aurora"]');
    await page.waitFor("document.querySelector('[data-input=glassblur]')");
    assert.equal(await page.eval("document.querySelector('.glass-preview img').src.split('/').at(-1)"), "winter-aurora.webp");
});

test("the preview follows the slider as it moves, the setting is stored on release", async t => {
    const page = await app(t);
    await page.tap('[data-act="settings"]');
    await drag(page, 100, false);
    assert.equal(await mockFilter(page), filter(fixture.max));
    assert.equal(await page.eval("document.querySelector('[data-glass-value]').textContent"), String(fixture.max));
    assert.equal(await stored(page) ?? null, null, "stored before the release");
    await drag(page, 0, false);
    assert.equal(await mockFilter(page), "none");
    await drag(page, 30);
    await page.waitFor(`JSON.parse(localStorage.getItem('reci.prefs')).glassBlur === 30`);
    assert.equal(await mockFilter(page), filter(30));
    assert.equal(await page.eval("document.querySelector('[data-input=glassblur]').value"), "30");
});

test("the card uses the setting, and 0 turns the blur off on it", async t => {
    const page = await app(t);
    await page.tap('[data-act="settings"]');
    for (const v of [100, 7, 0]) {
        await drag(page, v);
        await page.waitFor(`JSON.parse(localStorage.getItem('reci.prefs')).glassBlur === ${v}`);
        await page.waitFor(`document.documentElement.style.getPropertyValue('--glass-blur') === ${JSON.stringify(filter(v))}`);
        await page.tap('[data-act="back"]');
        await page.waitFor("document.querySelector('.card-wrap')");
        assert.equal(await rootFilter(page), filter(v));
        assert.equal(await cardFilter(page), filter(v), `the card at ${v}`);
        const pills = await page.eval("[...document.querySelectorAll('.deck, .icons, .marks, .circle, .next')].map(e => getComputedStyle(e).backdropFilter)");
        assert.ok(pills.length > 0);
        for (const p of pills) assert.equal(p, filter(v), `a pill at ${v}`);
        await page.tap('[data-act="settings"]');
    }
});

test("the setting is kept over a reload", async t => {
    const page = await app(t, { theme: 6, themeMode: "winter-snow", glassBlur: 0 });
    assert.equal(await cardFilter(page), "none");
    await page.tap('[data-act="settings"]');
    assert.equal(await page.eval("document.querySelector('[data-input=glassblur]').value"), "0");
    await drag(page, 64);
    await page.waitFor(`JSON.parse(localStorage.getItem('reci.prefs')).glassBlur === 64`);
    await page.reload();
    await page.waitFor("document.querySelector('.card-wrap')");
    assert.equal(await cardFilter(page), filter(64));
    assert.deepEqual(page.errors, []);
});
