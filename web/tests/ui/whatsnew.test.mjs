// The window with the news of an update, on the first start of a new version.
// Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

// 9.10 was published after the page was installed: its worker brings the new files of the site to the
// old modules.
const NEWS = [
    { version: "9.10", items: [{ text: "Новое в 9.10" }] },
    { version: "9.9", items: [{ text: "Новое в 9.9" }, { text: "Только для iPhone", only: ["ios"] }] },
    { version: "9.8", items: [{ text: "Новое в 9.8", only: ["web", "android"] }] },
];

const FILES = {
    "/web/v218/version.js": 'export const VERSION = "9.9";\n',
    "/app/app/build.gradle.kts": 'versionName = "9.10"\n',
    "/app/app/src/main/assets/whatsnew.json": JSON.stringify(NEWS),
};

let server;
before(async () => (server = await serve({ files: FILES })));
after(() => server.close());

async function app(t, storage) {
    const page = await launch({ storage });
    t.after(() => page.close());
    await page.open(server.url);
    await page.waitFor("localStorage.getItem('reci.whatsNewSeen') === '9.9'");
    return page;
}

const news = page => page.eval("document.querySelector('.news')?.innerText ?? null");
const progress = JSON.stringify({ "x": { state: 3 } });

test("an update shows its news once", async t => {
    const page = await app(t, { "reci.whatsNewSeen": "9.8" });
    await page.waitFor("document.querySelector('.news')");
    const text = await news(page);
    assert.match(text, /Что нового в версии 9\.9/);
    assert.match(text, /Новое в 9\.9/);
    assert.doesNotMatch(text, /Только для iPhone|Новое в 9\.8|Новое в 9\.10/);
    await page.tap(".news button", "Понятно");
    assert.equal(await news(page), null);
    await page.reload();
    assert.ok(await page.stays("!document.querySelector('.news')", 500), "the news came again");
});

test("an update from before the window shows every version since, under its number", async t => {
    const page = await app(t, { "reci.progress": progress });
    await page.waitFor("document.querySelector('.news')");
    const text = await news(page);
    assert.match(text, /^Что нового\n/);
    assert.match(text, /Версия 9\.9[\s\S]*Новое в 9\.9[\s\S]*Версия 9\.8[\s\S]*Новое в 9\.8/);
    assert.doesNotMatch(text, /9\.10/);
});

const ARRIVED = "performance.getEntriesByType('resource').some(r => r.name.endsWith('/whatsnew.json') && r.responseEnd)";

test("a first visit is not told about changes", async t => {
    const page = await app(t, {});
    await page.waitFor(ARRIVED);
    assert.ok(await page.stays("!document.querySelector('.news')", 500));
});

test("a first visit cut short before the news arrive is not taken for an old version", async t => {
    let held = true;
    const own = await serve({ files: FILES, intercept: req => held && req.url.endsWith("/whatsnew.json") });
    t.after(() => own.close());
    const page = await launch({ storage: {} });
    t.after(() => page.close());
    await page.open(own.url);
    await page.waitFor("Object.keys(JSON.parse(localStorage.getItem('reci.progress') ?? '{}')).length > 0");
    held = false;
    await page.reload();
    await page.waitFor(ARRIVED);
    assert.ok(await page.stays("!document.querySelector('.news')", 500), "the news of an update on a second visit");
});
