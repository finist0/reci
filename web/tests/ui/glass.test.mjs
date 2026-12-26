// "Матовость стекла" in the settings (tests/glass.json, web/tests/glass.test.mjs): the slider shows
// only under a winter theme, its preview follows it as it moves, and the card uses the setting.
// Usage: node --test web/tests/ui/glass.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { openSettings, settingsBack } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";

const fixture = JSON.parse(readFileSync(new URL("../../../tests/glass.json", import.meta.url), "utf-8"));
const mid = (fixture.min + fixture.max) / 2;
const px = v => (v <= mid ? (v / mid) ** fixture.curve * fixture.middleRadius
    : fixture.middleRadius + ((v - mid) / (fixture.max - mid)) ** fixture.curve * (fixture.maxRadius - fixture.middleRadius));
const filter = v => (v === 0 ? "none" : `blur(${+px(v).toFixed(2)}px) saturate(1.1)`);

const dim = JSON.parse(readFileSync(new URL("../../../tests/glass-dim.json", import.meta.url), "utf-8"));
const dimMid = (dim.min + dim.max) / 2;
const shade = (a, v) => (v <= dimMid ? (a * dim.middle * v) / dimMid
    : a * dim.middle * (1 - (v - dimMid) / (dim.max - dimMid)) + (v - dimMid) / (dim.max - dimMid));
// The first alpha of the gradient of the card, as the browser computes it.
const cardAlpha = page => page.eval(`+(getComputedStyle(document.querySelector('.card-wrap')).backgroundImage.match(/rgba?\\([^)]*\\)/)[0].match(/[\\d.]+/g)[3] ?? 1)`);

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
const mockFilter = page => page.eval("getComputedStyle(document.querySelector('.glass-row .glass-mock')).backdropFilter");
const stored = (page, key = "glassBlur") => page.eval(`JSON.parse(localStorage.getItem('reci.prefs')).${key}`);

// The slider moved to v: the input events of the drag, then the release.
const drag = (page, v, release = true) => page.eval(`(() => {
    const s = document.querySelector('[data-input="glassblur"]');
    s.value = ${v};
    s.dispatchEvent(new Event("input", { bubbles: true }));
    ${release ? 's.dispatchEvent(new Event("change", { bubbles: true }));' : ""}
})()`);

const dragDim = (page, v, release = true) => page.eval(`(() => {
    const s = document.querySelector('[data-input="glassdim"]');
    s.value = ${v};
    s.dispatchEvent(new Event("input", { bubbles: true }));
    ${release ? 's.dispatchEvent(new Event("change", { bubbles: true }));' : ""}
})()`);

test("the card has the default frosting, and the slider shows it", async t => {
    const page = await app(t);
    await page.waitFor("document.querySelector('.winter-artwork')");
    assert.equal(await cardFilter(page), filter(fixture.default));
    await openSettings(page, "themes");
    await page.tap('[data-act="edittheme"]');
    assert.equal(await page.eval("document.querySelector('[data-input=glassblur]').value"), String(fixture.default));
    assert.equal(await page.eval("document.querySelector('[data-glass-value]').textContent"), String(fixture.default));
    assert.match(await page.text(), new RegExp(fixture.label));
    assert.equal(await mockFilter(page), filter(fixture.default));
    assert.equal(await page.eval("document.querySelector('[data-glass-preview] img').src.split('/').at(-1)"), "winter-fir.webp");
});

test("the slider is there under a winter theme only", async t => {
    for (const prefs of [{ theme: 2, themeMode: "palette" }, {}]) {
        const page = await app(t, prefs);
        await openSettings(page, "themes");
        assert.equal(await page.eval("document.querySelectorAll('[data-input=glassblur], [data-glass-preview]').length"), 0);
        assert.doesNotMatch(await page.text(), new RegExp(fixture.label));
    }
    const page = await app(t, {});
    await openSettings(page, "themes");
    await page.eval(`document.querySelector('.winter-caption [data-act="wintertheme"][data-arg="winter-aurora"]').click()`);
    await page.tap('[data-act="edittheme"]');
    await page.waitFor("document.querySelector('[data-input=glassblur]')");
    assert.equal(await page.eval("document.querySelector('[data-glass-preview] img').src.split('/').at(-1)"), "winter-aurora.webp");
});

// The preview shows the right side of the picture, enlarged 1.6 times, at the height where each
// theme draws its subject (glassFocus of tests/winter-themes.json); the mock card lies in its middle
// 36px in from the sides, with a word and the button of a card.
test("the mock card lies over the busy part of the picture", async t => {
    const winter = JSON.parse(readFileSync(new URL("../../../tests/winter-themes.json", import.meta.url), "utf-8"));
    for (const [i, mode] of winter.modes.entries()) {
        const page = await app(t, { theme: 6, themeMode: mode });
        await openSettings(page, "themes");
        await page.tap('[data-act="edittheme"]');
        const o = await page.eval(`(() => {
            const box = document.querySelector('[data-glass-preview]'), b = box.getBoundingClientRect();
            const img = box.querySelector('img'), r = img.getBoundingClientRect();
            const m = box.querySelector('.glass-mock').getBoundingClientRect();
            const word = box.querySelector('.glass-word');
            return { zoom: r.width / b.width, right: r.right - b.right, height: r.height - b.height, fit: getComputedStyle(img).objectFit,
                y: getComputedStyle(img).objectPosition.split(" ")[1], box: b.height,
                inset: [m.left - b.left, m.top - b.top, b.right - m.right, b.bottom - m.bottom],
                word: word.textContent, size: getComputedStyle(word).fontSize, serif: getComputedStyle(word).fontFamily.includes("Literata"),
                pill: box.querySelector('.glass-pill').textContent };
        })()`);
        assert.ok(Math.abs(o.zoom - 1.6) < 0.01, `${mode}: ${o.zoom}`);
        assert.ok(Math.abs(o.right) < 1 && Math.abs(o.height) < 1, mode);
        assert.equal(o.fit, "cover");
        assert.equal(o.y, `${winter.glassFocus[i]}%`, mode);
        assert.ok(o.box >= 150, `${mode}: ${o.box}`);
        for (const v of [o.inset[0], o.inset[2]]) assert.ok(Math.abs(v - 36) < 1, `${mode}: ${o.inset}`);
        assert.ok(Math.abs(o.inset[1] - o.inset[3]) < 1.5, `${mode}: in the middle, ${o.inset}`);
        assert.deepEqual([o.word, o.size, o.serif, o.pill], ["пријатељи", "24px", true, "Не знаю"]);
    }
});

// The word and the label of the button share the baseline of their text, the two together in the
// middle of the card.
test("the word and the button of the mock card stand on one line", async t => {
    const page = await app(t);
    await openSettings(page, "themes");
    await page.tap('[data-act="edittheme"]');
    const o = await page.eval(`(() => {
        // The baseline of an element's first line: a zero-height inline-block at the end of its text.
        const base = el => {
            const probe = document.createElement("span");
            probe.style.cssText = "display:inline-block;width:0;height:0;vertical-align:baseline";
            el.append(probe);
            const y = probe.getBoundingClientRect().top;
            probe.remove();
            return y;
        };
        const mock = document.querySelector('.glass-row .glass-mock'), line = mock.querySelector('.glass-line');
        const m = mock.getBoundingClientRect(), l = line.getBoundingClientRect();
        return { word: base(mock.querySelector('.glass-word')), pill: base(mock.querySelector('.glass-pill')),
            above: l.top - m.top, below: m.bottom - l.bottom };
    })()`);
    assert.ok(Math.abs(o.word - o.pill) < 1, JSON.stringify(o));
    assert.ok(Math.abs(o.above - o.below) < 1.5, JSON.stringify(o));
});

test("the preview follows the slider as it moves, the setting is stored on release", async t => {
    const page = await app(t);
    await openSettings(page, "themes");
    await page.tap('[data-act="edittheme"]');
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
    await openSettings(page, "themes");
    await page.tap('[data-act="edittheme"]');
    for (const v of [100, 7, 0]) {
        await drag(page, v);
        await page.waitFor(`JSON.parse(localStorage.getItem('reci.prefs')).glassBlur === ${v}`);
        await page.waitFor(`document.documentElement.style.getPropertyValue('--glass-blur') === ${JSON.stringify(filter(v))}`);
        await settingsBack(page);
        await page.tap('[data-act="back"]');
        await page.waitFor("document.querySelector('.card-wrap')");
        assert.equal(await rootFilter(page), filter(v));
        assert.equal(await cardFilter(page), filter(v), `the card at ${v}`);
        const pills = await page.eval("[...document.querySelectorAll('.deck, .icons, .marks, .circle, .next')].map(e => getComputedStyle(e).backdropFilter)");
        assert.ok(pills.length > 0);
        for (const p of pills) assert.equal(p, filter(v), `a pill at ${v}`);
        await openSettings(page, "themes");
        await page.tap('[data-act="edittheme"]');
    }
});

test("the setting is kept over a reload", async t => {
    const page = await app(t, { theme: 6, themeMode: "winter-snow", glassBlur: 0 });
    assert.equal(await cardFilter(page), "none");
    await openSettings(page, "themes");
    await page.tap('[data-act="edittheme"]');
    assert.equal(await page.eval("document.querySelector('[data-input=glassblur]').value"), "0");
    await drag(page, 64);
    await page.waitFor(`JSON.parse(localStorage.getItem('reci.prefs')).glassBlur === 64`);
    await page.reload();
    await page.waitFor("document.querySelector('.card-wrap')");
    assert.equal(await cardFilter(page), filter(64));
    assert.deepEqual(page.errors, []);
});

test("the shading slider sits under the frosting one and moves the preview as it moves", async t => {
    const page = await app(t);
    await openSettings(page, "themes");
    await page.tap('[data-act="edittheme"]');
    assert.equal(await page.eval("document.querySelector('[data-input=glassdim]').value"), String(dim.default));
    assert.equal(await page.eval("document.querySelector('[data-glass-dim-value]').textContent"), String(dim.default));
    assert.match(await page.text(), new RegExp(dim.label));
    // One preview for both sliders: the shading slider is right after the frosting one.
    assert.equal(await page.eval("document.querySelector('[data-input=glassblur]').nextElementSibling.nextElementSibling.dataset.input"), "glassdim");
    const mockAlpha = () => page.eval(`+(getComputedStyle(document.querySelector('.glass-row .glass-mock')).backgroundImage.match(/rgba?\\([^)]*\\)/)[0].match(/[\\d.]+/g)[3] ?? 1)`);
    const base = await mockAlpha();
    assert.ok(Math.abs(base - shade(0.4, dim.default)) < 0.01, `the mock at the default: ${base}`);
    await dragDim(page, 100, false);
    assert.ok((await mockAlpha()) > 0.99, "full at 100");
    assert.equal(await page.eval("document.querySelector('[data-glass-dim-value]').textContent"), "100");
    assert.equal(await stored(page, "glassDim") ?? null, null, "stored before the release");
    await dragDim(page, 0, false);
    assert.ok((await mockAlpha()) < 0.01, "clear at 0");
    // The frosting slider still acts on the same preview.
    await drag(page, 0, false);
    assert.equal(await mockFilter(page), "none");
});

test("the card follows the shading setting: its share at 50, thinner below, full at 100", async t => {
    const page = await app(t);
    await page.waitFor("document.querySelector('.card-wrap')");
    assert.ok(Math.abs((await cardAlpha(page)) - shade(0.68, dim.default)) < 0.005, "the share of the default");
    await openSettings(page, "themes");
    await page.tap('[data-act="edittheme"]');
    for (const v of [0, 25, 75, 100]) {
        await dragDim(page, v);
        await page.waitFor(`JSON.parse(localStorage.getItem('reci.prefs')).glassDim === ${v}`);
        await settingsBack(page);
        await page.tap('[data-act="back"]');
        await page.waitFor("document.querySelector('.card-wrap')");
        const a = await cardAlpha(page);
        assert.ok(Math.abs(a - shade(0.68, v)) < 0.01, `the card at ${v}: ${a}, not ${shade(0.68, v)}`);
        await openSettings(page, "themes");
        await page.tap('[data-act="edittheme"]');
    }
});

// Under a winter picture the clock and the date lie on one plate of the glass of the pills, which
// follows both sliders; the other themes leave them on the background.
test("the clock of a winter theme lies on a glass plate", async t => {
    const plate = page => page.eval(`(() => {
        const c = getComputedStyle(document.querySelector('.clock')), d = getComputedStyle(document.querySelector('.deck'));
        return { filter: c.backdropFilter, card: getComputedStyle(document.querySelector('.card-wrap')).backdropFilter,
            image: c.backgroundImage, deck: d.backgroundImage, radius: c.borderRadius,
            padding: c.padding, patch: getComputedStyle(document.querySelector('.clock'), '::before').content };
    })()`);
    const page = await app(t, { theme: 6, themeMode: "winter-frost", glassBlur: 60, glassDim: 30 });
    await page.waitFor("document.querySelector('.clock')");
    const o = await plate(page);
    assert.equal(o.filter, o.card, "the frost of the card");
    assert.notEqual(o.filter, "none");
    assert.equal(o.image, o.deck, "the tint of the pills");
    assert.deepEqual([o.radius, o.padding, o.patch], ["18px", "8px 14px", "none"]);
    const plain = await app(t, { theme: 6, themeMode: "palette" });
    await plain.waitFor("document.querySelector('.clock')");
    const p = await plate(plain);
    assert.deepEqual([p.filter, p.image], ["none", "none"]);
});

test("the shading is kept over a reload", async t => {
    const page = await app(t, { theme: 6, themeMode: "winter-snow", glassDim: 0 });
    assert.ok(Math.abs((await cardAlpha(page)) - shade(0.68, 0)) < 0.01);
    await openSettings(page, "themes");
    await page.tap('[data-act="edittheme"]');
    assert.equal(await page.eval("document.querySelector('[data-input=glassdim]').value"), "0");
    await dragDim(page, 90);
    await page.waitFor(`JSON.parse(localStorage.getItem('reci.prefs')).glassDim === 90`);
    await page.reload();
    await page.waitFor("document.querySelector('.card-wrap')");
    assert.ok(Math.abs((await cardAlpha(page)) - shade(0.68, 90)) < 0.01);
    assert.deepEqual(page.errors, []);
});
