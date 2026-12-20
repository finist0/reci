// The rows that scroll sideways fade at an edge with more of them beyond: on a narrow screen at
// the end not reached yet, at both edges in between, at neither when the row fits. Each row is
// first checked to overflow or to fit, so that no case passes for a row of another width. A
// smaller viewport stands for larger text too. The counterpart of EdgeFadeTest.kt.
// Usage: node --test web/tests/ui/edge-fade.test.mjs

import { openSettings } from "./settings-navigation.mjs";
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());

const size = (page, width, height) => page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 2, mobile: true });

async function app(t, width, height = 640) {
    const page = await launch();
    t.after(() => page.close());
    await size(page, width, height);
    await page.open(server.url);
    await page.waitFor("document.fonts.ready.then(() => true)");
    return page;
}

async function openSearch(page) {
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
}

// How far the row overflows, the edges it fades at and whether a mask is on it.
const state = (page, sel) => page.eval(`(e => {
    const s = getComputedStyle(e), mask = s.maskImage || s.webkitMaskImage;
    return { over: e.scrollWidth - e.clientWidth, fade: ["fade-start", "fade-end"].filter(c => e.classList.contains(c)).join(" "),
        masked: mask !== "none" };
})(document.querySelector(${JSON.stringify(sel)}))`);

const fadeIs = (sel, fade) => `(e => ["fade-start", "fade-end"].filter(c => e.classList.contains(c)).join(" ") === ${JSON.stringify(fade)})(document.querySelector(${JSON.stringify(sel)}))`;

async function scrollTo(page, sel, x, fade) {
    await page.eval(`document.querySelector(${JSON.stringify(sel)}).scrollLeft = ${x}`);
    await page.waitFor(fadeIs(sel, fade));
}

// Faded at the end, at both edges a little way on, at the start only at the end of the row.
async function walk(page, sel) {
    const s = await state(page, sel);
    assert.ok(s.over > 1, `${sel} fits`);
    assert.deepEqual(s, { over: s.over, fade: "fade-end", masked: true });
    await scrollTo(page, sel, 40, "fade-start fade-end");
    await scrollTo(page, sel, 100000, "fade-start");
    assert.ok((await state(page, sel)).masked);
    await scrollTo(page, sel, 0, "fade-end");
}

async function fits(page, sel) {
    const s = await state(page, sel);
    assert.ok(s.over <= 1, `${sel} overflows by ${s.over}`);
    assert.deepEqual(s, { over: s.over, fade: "", masked: false });
}

test("the types of the search fade on a narrow screen, and the last one takes a tap", async t => {
    const page = await app(t, 320);
    await openSearch(page);
    await walk(page, ".search-kinds");
    assert.equal(await page.eval(`document.querySelector('[data-act="intext"]').getAttribute("aria-pressed")`), "false");
    await scrollTo(page, ".search-kinds", 100000, "fade-start");
    await page.tap('[data-act="intext"]');
    await page.waitFor(`document.querySelector('[data-act="intext"]').getAttribute("aria-pressed") === "true"`);
});

// The faded edge covers a chip, and a touch there reaches the chip.
test("a chip under the fade takes a tap", async t => {
    const page = await app(t, 320);
    await openSearch(page);
    assert.equal((await state(page, ".search-kinds")).fade, "fade-end");
    // 12px in from the right edge is inside the 24px of the fade; a gap between chips moves the point.
    const hit = await page.eval(`(() => {
        const r = document.querySelector(".search-kinds").getBoundingClientRect();
        for (const inset of [12, 16, 8, 20]) {
            const x = r.right - inset, y = r.top + r.height / 2;
            const chip = document.elementFromPoint(x, y)?.closest(".search-kinds .chip");
            if (chip) return { x, y, act: chip.dataset.act, arg: chip.dataset.arg ?? null, pressed: chip.getAttribute("aria-pressed") };
        }
        return null;
    })()`);
    assert.ok(hit, "no chip under the faded edge");
    const start = Date.now() / 1000;
    await page.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x: hit.x, y: hit.y }], timestamp: start });
    await page.sleep(40);
    await page.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [], timestamp: start + 0.04 });
    const chip = `document.querySelector('.search-kinds [data-act="${hit.act}"]${hit.arg === null ? "" : `[data-arg="${hit.arg}"]`}')`;
    await page.waitFor(`${chip}.getAttribute("aria-pressed") !== ${JSON.stringify(hit.pressed)}`);
});

test("the letters fade on a small screen and not on a wider one", async t => {
    const page = await app(t, 320);
    await openSearch(page);
    const row = '.letters[data-alphabet="cyr"]';
    await walk(page, row);
    await scrollTo(page, row, 100000, "fade-start");
    await size(page, 390, 844);
    await page.waitFor(fadeIs(row, ""));
    await fits(page, row);
});

test("the directions fade only when they do not fit", async t => {
    const page = await app(t, 390, 844);
    await openSearch(page);
    const row = ".search-tabs .flow.tabs";
    await fits(page, row);
    await size(page, 220, 600);
    await page.waitFor(fadeIs(row, "fade-end"));
    await walk(page, row);
});

test("the themes fade on a narrow screen", async t => {
    const page = await app(t, 320);
    await openSettings(page, "themes");
    await page.waitFor("document.querySelector('.themes')");
    await walk(page, ".themes");
});

test("the tabs of the reference fade on a narrow screen", async t => {
    const page = await app(t, 320);
    await page.tap('[data-act="ref"]');
    await page.waitFor("document.querySelector('[data-tour=\"ref.tabs\"]')");
    await walk(page, '[data-tour="ref.tabs"]');
});
