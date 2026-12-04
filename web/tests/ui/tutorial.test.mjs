// UI tests of the in-app tutorial: its state on the device, the help page, the hints and the tour.
// Usage: node --test web/tests/ui/tutorial.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { serve, launch } from "./chrome.mjs";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../../..");
const words = JSON.parse(readFileSync(resolve(ROOT, "app/app/src/main/assets/words.json"), "utf-8"));

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, opts = {}) {
    const page = await launch({ tutorial: true, ...opts });
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

// The progress of an earlier user: `n` words shown, the first of them learned.
const progress = n => JSON.stringify(Object.fromEntries(words.slice(0, n).map((w, i) =>
    [w.key, { state: i === 0 ? 3 : 0, fav: false, seen: 1, last: 1, due: 0, step: 0, phase: 1, streak: 0, showAt: 0 }])));

const state = page => page.eval("(() => { const v = localStorage.getItem('reci.tutorial'); return v && v !== 'off' ? JSON.parse(v) : v; })()");
const settled = page => page.waitFor("(() => { const v = localStorage.getItem('reci.tutorial'); return v && v !== 'off' && JSON.parse(v).exp !== null; })()");

test("other UI tests see no tutorial: its state is off", async t => {
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    assert.equal(await state(page), "off");
});

test("a first start begins the tutorial of a new user", async t => {
    const page = await app(t);
    await settled(page);
    const s = await state(page);
    assert.equal(s.exp, false);
    assert.equal(s.left, 2);
    assert.deepEqual(s.done, []);
    assert.deepEqual(page.errors, []);
});

test("an earlier user with progress gets one invitation and only the hints of new things", async t => {
    const page = await app(t, { storage: { "reci.progress": progress(25) } });
    await settled(page);
    const s = await state(page);
    assert.equal(s.exp, true);
    assert.equal(s.left, 1);
    assert.deepEqual([...s.done].sort(), ["article", "check", "links"]);
});

test("an earlier user with little progress is new to the tutorial", async t => {
    const page = await app(t, { storage: { "reci.progress": progress(5) } });
    await settled(page);
    assert.equal((await state(page)).exp, false);
});

test("a file with progress loaded on a new device makes a user who knows the app", async t => {
    const page = await app(t);
    await settled(page);
    const dir = mkdtempSync(join(tmpdir(), "reci-export-"));
    t.after(() => rmSync(dir, { recursive: true, force: true }));
    const file = join(dir, "progress.json");
    writeFileSync(file, JSON.stringify({ app: "reci", format: 1, prefs: {}, progress: JSON.parse(progress(30)) }));
    await page.tap('[data-act="settings"]');
    await page.eval("document.querySelector('[data-input=importfile]').id = 'importfile'");
    const { root } = await page.send("DOM.getDocument");
    const { nodeId } = await page.send("DOM.querySelector", { nodeId: root.nodeId, selector: "#importfile" });
    await page.send("DOM.setFileInputFiles", { nodeId, files: [file] });
    await page.waitFor("/Загружен прогресс/.test(document.getElementById('app').innerText)");
    const s = await state(page);
    assert.equal(s.exp, true);
    assert.equal(s.left, 1);
    // The settings of the file are not the tutorial's: its state stays on the device.
    assert.ok(s.done.includes("article"));
});
