// UI tests of the tours over the screens (tours.js, tour.js): when each comes, what it points at,
// Skip, Escape and Back, the help's links and "Show the tours again", what a screen reader gets,
// and that nothing of a step covers anything else on small and large screens.
// Usage: node --test web/tests/ui/tours.test.mjs   (CHROME=/path/to/chrome if it is not google-chrome)
// With SHOTS=<dir> each step of each tour is saved there as a picture, to be looked at.

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { join, dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { openSettings } from "./settings-navigation.mjs";
import { serve, launch } from "./chrome.mjs";
// The news of this version are seen, so that they do not come before a tour.
import { VERSION } from "../../v224/version.js";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../../..");
const content = JSON.parse(readFileSync(resolve(ROOT, "app/app/src/main/assets/tours.json"), "utf-8"));

let server;
before(async () => (server = await serve()));
after(() => server.close());

const done = (...ids) => JSON.stringify({ done: ids });
// Every tour done but the ones named.
const allBut = (...ids) => done(...["card", "article", "categories", "list", "favourites", "search", "reference", "topic", "settings"].filter(x => !ids.includes(x)));
// An article of the reference with a table wider than a phone.
const WIDE_TOPIC = "noun-m";

async function app(t, { size = [390, 844], mobile = true, storage = {}, tours = true, intro = false, telemetry, srv = server } = {}) {
    const page = await launch({ tours, storage, intro, ...(telemetry ? { telemetry } : {}) });
    t.after(() => page.close());
    await page.send("Emulation.setDeviceMetricsOverride", { width: size[0], height: size[1], deviceScaleFactor: 2, mobile });
    if (!mobile) await page.send("Emulation.setTouchEmulationEnabled", { enabled: false });
    await page.open(srv.url);
    return page;
}

// --- What a step shows ---

const SHOWN = "document.querySelector('.tour-layer:not([hidden])')?.dataset.shown";

// The next screen of a step, once its tips are placed and it is read out, the last thing it does.
async function step(page, before = null) {
    await page.waitFor(`(s => !!s && s !== ${JSON.stringify(before)})(${SHOWN})`);
    await page.waitFor(`document.querySelector('.tour-layer').dataset.said === ${SHOWN}`);
    return inspect(page);
}

const gone = page => page.waitFor("!document.querySelector('.tour-layer:not([hidden])')");
const running = page => page.eval("import('./v224/tour.js').then(T => T.running()?.id ?? null)");
// No tour comes for that long.
const noTour = async (page, why, ms = 800) => assert.ok(await page.stays("import('./v224/tour.js').then(T => !T.running())", ms), why ?? "a tour came");
const state = page => page.eval("(v => (v === null || v === 'off' ? v : JSON.parse(v)))(localStorage.getItem('reci.tours'))");
const screen = page => page.eval("document.querySelector('#app .screen')?.classList[1]");

// What the layer shows, as boxes on the screen, with what the layout itself finds wrong.
const inspect = page => page.eval(`(async () => {
    const T = await import('./v224/tour.js');
    const L = await import('./v224/tour-layout.js');
    const l = document.querySelector('.tour-layer');
    const box = e => { const r = e.getBoundingClientRect(); return { l: r.left, t: r.top, r: r.right, b: r.bottom }; };
    const main = l.querySelector('.tour-main');
    const texts = main.querySelector('.tour-texts');
    const lay = T.shownLayout();
    const ar = L.area(innerWidth, innerHeight, { top: 0, bottom: 0 });
    const wide = () => [...document.querySelectorAll('.topic .g-table')].find(e => e.scrollWidth - e.clientWidth > 7);
    const target = id => id === 'topic.table' ? wide()?.querySelector('thead') : document.querySelector('[data-tour="' + id + '"]');
    return {
        key: l.dataset.shown, id: T.running()?.id ?? null, plan: T.plan(), W: innerWidth, H: innerHeight,
        rings: [...l.querySelectorAll('[data-ring]')].map(e => ({ id: e.dataset.ring, box: box(e), target: target(e.dataset.ring) ? box(target(e.dataset.ring)) : null })),
        tips: [...l.querySelectorAll('.tour-tip[data-tip]')].map(e => ({ id: e.dataset.tip, box: box(e), text: e.textContent,
            cut: e.scrollHeight - e.clientHeight > 1 || e.scrollWidth - e.clientWidth > 1 })),
        main: box(main), text: [...texts.querySelectorAll('p')].map(p => p.textContent),
        cut: !texts.classList.contains('scroll') && texts.scrollHeight - texts.clientHeight > 1,
        next: main.querySelector('.tour-next').textContent,
        skip: main.querySelector('.tour-skip').hidden ? null : main.querySelector('.tour-skip').textContent,
        skipCut: main.querySelector('.tour-skip').scrollWidth > main.querySelector('.tour-skip').clientWidth + 1,
        nextBox: box(main.querySelector('.tour-next')),
        count: main.querySelector('.tour-count').hidden ? '' : main.querySelector('.tour-count').textContent,
        problems: lay ? L.problems(ar, lay.placements[lay.part]) : ['no layout'],
        parts: lay?.placements.length ?? 0,
        live: l.querySelector('[data-tour-live]').textContent, label: main.getAttribute('aria-label'),
        focus: document.activeElement === main, role: l.getAttribute('role'), modal: l.getAttribute('aria-modal'),
        inert: document.getElementById('app').inert,
        scrollW: document.documentElement.scrollWidth,
    };
})()`);

const meets = (a, b) => a.l < b.r - 0.5 && b.l < a.r - 0.5 && a.t < b.b - 0.5 && b.t < a.b - 0.5;
const inside = (a, W, H) => a.l >= -0.5 && a.t >= -0.5 && a.r <= W + 0.5 && a.b <= H + 0.5;

// Nothing of the step over anything else, all of it on the screen, no text cut.
function check(s, at) {
    assert.deepEqual(s.problems, [], at);
    const boxes = [...s.tips.map(p => p.box), s.main];
    for (const b of boxes) assert.ok(inside(b, s.W, s.H), `${at}: off the screen ${JSON.stringify(b)}`);
    for (let i = 0; i < boxes.length; i++) for (let j = i + 1; j < boxes.length; j++) assert.ok(!meets(boxes[i], boxes[j]), `${at}: tips over each other`);
    for (const b of boxes) for (const r of s.rings) assert.ok(!meets(b, r.box), `${at}: a tip over the ring of ${r.id}`);
    for (const p of s.tips) assert.ok(!p.cut, `${at}: the tip of ${p.id} is cut`);
    assert.ok(!s.cut, `${at}: the main tip is cut`);
    assert.ok(inside(s.nextBox, s.W, s.H) && s.nextBox.r <= s.main.r + 0.5, `${at}: the main button is off its tip`);
    // A ring is around its target, as much of it as is in view.
    for (const r of s.rings) {
        assert.ok(r.target, `${at}: no target for the ring of ${r.id}`);
        const seen = { l: Math.max(0, r.target.l), t: Math.max(0, r.target.t), r: Math.min(s.W, r.target.r), b: Math.min(s.H, r.target.b) };
        assert.ok(meets(r.box, seen), `${at}: the ring of ${r.id} is off its target`);
    }
    assert.ok(s.scrollW <= s.W + 0.5, `${at}: the page is wider than the screen`);
}

async function shot(page, name) {
    if (!process.env.SHOTS) return;
    const { data } = await page.send("Page.captureScreenshot", { format: "png" });
    writeFileSync(join(process.env.SHOTS, `tour-web-${name}.png`), Buffer.from(data, "base64"));
}

const click = (page, sel) => page.eval(`document.querySelector(${JSON.stringify(sel)}).click()`);
const openTourSettings = page => openSettings(page, null, selector => click(page, selector));
const next = page => click(page, ".tour-layer .tour-next");

// A tour through to «Готово», each screen of each step checked; the targets it ringed.
async function walk(page, id, tag = "") {
    let s = await step(page);
    assert.equal(s.id, id);
    const plan = s.plan;
    const ringed = new Set();
    for (let n = 1; n < 40; n++) {
        const at = `${tag}${id} ${n} (${s.key})`;
        check(s, at);
        await shot(page, `${tag}${id}-${n}`);
        for (const r of s.rings) ringed.add(r.id);
        if (s.next === "Готово") {
            await next(page);
            await gone(page);
            assert.deepEqual([...ringed].sort(), [...new Set(plan.flat())].sort(), `${tag}${id}: every target ringed`);
            assert.ok((await state(page)).done.includes(id), `${tag}${id} is done`);
            return { plan, ringed };
        }
        assert.equal(s.next, "Дальше", at);
        await next(page);
        s = await step(page, s.key);
    }
    assert.fail(`${tag}${id} has no end`);
}

const back = async (page, to) => {
    await page.eval("history.back()");
    await page.waitFor(`document.querySelector('#app .screen.${to}')`);
};

const contextMenu = (page, sel) => page.eval(`document.querySelector(${JSON.stringify(sel)}).dispatchEvent(new MouseEvent("contextmenu", { bubbles: true, cancelable: true }))`);

// Every tour of the web in the order a user meets them, from a first start.
async function everyTour(page, tag, phone = true) {
    const card = await walk(page, "card", tag);
    assert.ok(card.ringed.has("card.deck") && card.ringed.has("card.know") && card.ringed.has("card.word"), [...card.ringed].join());
    await click(page, '[data-act="categories"]');
    await walk(page, "categories", tag);
    await click(page, '[data-tour="cats.levelList"]');
    await walk(page, "list", tag);
    await back(page, "categories");
    await back(page, "card");
    await click(page, ".star");
    await contextMenu(page, ".star");
    const fav = await walk(page, "favourites", tag);
    assert.ok(fav.ringed.has("fav.star") && fav.ringed.has("fav.learn"));
    await back(page, "card");
    await click(page, '[data-act="search"]');
    await walk(page, "search", tag);
    await back(page, "card");
    await click(page, '[data-act="ref"]');
    await walk(page, "reference", tag);
    await click(page, `.screen.grammar [data-act="ref"][data-arg="${WIDE_TOPIC}"]`);
    await page.waitFor("document.querySelector('#app .screen.topic .g-table')");
    // A table wider than the screen brings the tour of an article. On a phone the table of
    // WIDE_TOPIC is wider than the screen, so the tour must come; a wide screen may have none.
    const wide = await page.eval("!![...document.querySelectorAll('.topic .g-table')].find(e => e.scrollWidth - e.clientWidth > 7)");
    if (phone) assert.ok(wide, `${tag}: no table of ${WIDE_TOPIC} is wider than the screen`);
    if (wide) await walk(page, "topic", tag);
    await back(page, "grammar");
    await back(page, "card");
    await openTourSettings(page);
    await walk(page, "settings", tag);
    await back(page, "card");
    // The articles of a deck bring the tour of an article the first time one is on the card.
    await page.eval("import('./v224/repo.js').then(R => R.setCategories(['X:compare']))");
    await walk(page, "article", tag);
}

// --- The tours in a row, on every screen size ---

const SIZES = [
    ["320x568", [320, 568]],
    ["360x640", [360, 640]],
    ["411x914", [411, 914]],
    // A larger text setting leaves fewer CSS pixels: 360x640 at 1.3.
    ["360x640 font 1.3", [277, 492]],
];

for (const [name, size] of SIZES) {
    test(`every tour points at its targets and nothing overlaps on ${name}`, async t => {
        const page = await app(t, { size });
        await everyTour(page, `${name.replace(/ /g, "-")}-`);
        assert.deepEqual(page.errors, []);
    });
}

test("every tour points at its targets and nothing overlaps on a computer screen", async t => {
    const page = await app(t, { size: [1280, 800], mobile: false });
    await everyTour(page, "1280x800-", false);
    assert.deepEqual(page.errors, []);
});

// With the accents the card tour has its last step, on the headword.
test("with the marks explained by a tap the card tour ends on the headword", async t => {
    const page = await app(t, { storage: { "reci.prefs": JSON.stringify({ accentKey: true, accentMode: 0 }) } });
    const { plan } = await walk(page, "card", "accents-");
    assert.deepEqual(plan.at(-1), ["card.headword"]);
});

// --- When a tour comes ---

// The card of the user comes first, and is counted as shown before the card tour comes over the
// demo card; the progress is stored a moment later. What the tour must not change is that.
const storedProgress = async page => {
    await page.waitFor("localStorage.getItem('reci.progress') !== null");
    return page.eval("localStorage.getItem('reci.progress')");
};

test("a first start brings the card tour over a demo card, which changes no progress", async t => {
    const page = await app(t);
    const s = await step(page);
    assert.equal(s.id, "card");
    const progress = await storedProgress(page);
    const current = await page.eval("import('./v224/repo.js').then(R => R.current().key)");
    // The demo card of the deck, whatever the card of the user.
    assert.ok(await page.eval(`!!document.querySelector('#app .card-scroll[data-scroll="card-demo-${content.demo["sr-ru"]}"]')`));
    assert.equal(await page.eval("document.querySelector('#app .stage')?.textContent"), "Новое слово");
    await walk(page, "card");
    assert.equal(await page.eval("localStorage.getItem('reci.progress')"), progress);
    assert.equal(await page.eval("import('./v224/repo.js').then(R => R.current().key)"), current);
    assert.deepEqual(await state(page), { done: ["card"] });
    assert.deepEqual(page.errors, []);
});

// A first visit chooses the languages first: the card tour comes after, on the demo card of the
// deck chosen; a deck without a reference has its own tip on the book.
test("a first visit gets the card tour once the languages are chosen", async t => {
    const page = await app(t, { intro: true });
    await page.waitFor("document.querySelector('#app .screen.pair')");
    await noTour(page, "no tour over the choice of the languages", 1000);
    await page.tap('.pair-option[data-code="ru"]');
    await page.tap('.pair-chip[data-code="en"]');
    if (await page.eval("!!document.querySelector('.pair-ui[data-code=\"ru\"]')")) await page.tap('.pair-ui[data-code="ru"]');
    await page.tap('[data-act="pairstart"]');
    const s = await step(page);
    assert.equal(s.id, "card");
    assert.equal(await page.eval("import('./v224/decks.js').then(D => D.current().id)"), "ru-en");
    assert.ok(await page.eval(`!!document.querySelector('#app .card-scroll[data-scroll="card-demo-${content.demo["ru-en"]}"]')`));
    const tip = s.tips.find(p => p.id === "card.reference")?.text ?? s.text.join(" ");
    assert.doesNotMatch(tip, /грамматика/);
    await walk(page, "card", "ru-en-");
    assert.deepEqual(page.errors, []);
});

// The tips at the targets are said with the main tip, in their order: hidden from a screen
// reader where they stand.
test("the main tip says the tips at the targets to a screen reader", async t => {
    const page = await app(t);
    const s = await step(page);
    assert.ok(s.tips.length >= 3);
    assert.equal(await page.eval("document.querySelector('.tour-tips').getAttribute('aria-hidden')"), "true");
    assert.equal(await page.eval("document.querySelector('.tour-main .sr-only').textContent"), s.tips.map(p => p.text).join(" "));
    await page.waitFor("document.querySelector('[data-tour-live]').textContent !== ''");
    assert.equal(await page.eval("document.querySelector('[data-tour-live]').textContent"), [...s.text, ...s.tips.map(p => p.text)].join("\n"));
    assert.equal(s.label, `Шаг 1 из ${s.plan.length}`);
});

test("a tap on the screen under a tour does nothing", async t => {
    const page = await app(t);
    await step(page);
    await storedProgress(page);
    const before = await page.eval("JSON.stringify([localStorage.getItem('reci.progress'), location.href, history.length])");
    await page.tap('#app [data-act="settings"]');
    await page.tap("#app .star");
    await page.tap("#app .mark", "Знаю");
    assert.equal(await screen(page), "card");
    assert.equal(await page.eval("JSON.stringify([localStorage.getItem('reci.progress'), location.href, history.length])"), before);
    assert.equal(await running(page), "card");
    // A real tap on the button of the tip goes on.
    const s = await inspect(page);
    await page.tap(".tour-layer .tour-next");
    assert.notEqual((await step(page, s.key)).key, s.key);
});

test("each tour comes once, and not after a reload", async t => {
    const page = await app(t, { storage: { "reci.tours": allBut("categories") } });
    await noTour(page, "the card tour is done");
    await click(page, '[data-act="categories"]');
    await walk(page, "categories");
    await back(page, "card");
    await click(page, '[data-act="categories"]');
    await page.waitFor("document.querySelector('#app .screen.categories')");
    await noTour(page);
    await page.reload();
    await noTour(page);
});

test("a screen opened before the card tour gets no tour", async t => {
    const page = await app(t, { storage: { "reci.tours": done() } });
    await step(page);
    await page.eval("document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))");
    await page.eval("document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))");
    await gone(page);
    assert.deepEqual(await state(page), { done: ["card"] });
    // The card tour skipped is done: the others come.
    await click(page, '[data-act="search"]');
    assert.equal((await step(page)).id, "search");
});

// On a slow phone the tours may come after the user opened a screen: its tour starts then, as
// long as the screen is in front. The tours come here only when the test lets them.
test("a screen opened before the tours came gets its tour once they come", async t => {
    const page = await launch({ tours: true, storage: { "reci.tours": allBut("settings") } });
    t.after(() => page.close());
    await page.send("Page.addScriptToEvaluateOnNewDocument", { source: `{ const f = window.fetch; window.fetch = (u, ...a) =>
        String(u).endsWith("/tours.json") ? new Promise(ok => (window.letToursIn = () => ok(f(u, ...a)))) : f(u, ...a); }` });
    await page.open(server.url);
    await page.waitFor("!!window.letToursIn && !!document.querySelector('[data-act=\"settings\"]')");
    await openTourSettings(page);
    await page.waitFor("document.querySelector('#app .screen')?.classList[1] === 'settings'");
    assert.equal(await running(page), null);
    await page.eval("window.letToursIn()");
    assert.equal((await step(page)).id, "settings");
    // Not once the screen is left before they come.
    await page.reload();
    await page.waitFor("!!window.letToursIn && !!document.querySelector('[data-act=\"settings\"]')");
    await openTourSettings(page);
    await page.waitFor("document.querySelector('#app .screen')?.classList[1] === 'settings'");
    await page.eval("history.back()");
    await page.waitFor("document.querySelector('#app .screen')?.classList[1] === 'card'");
    await page.eval("window.letToursIn()");
    await noTour(page);
    assert.deepEqual(page.errors, []);
});

test("the test switch keeps every tour away", async t => {
    const page = await app(t, { tours: false });
    await noTour(page);
    for (const act of ["categories", "search", "settings"]) {
        await click(page, `[data-act="${act}"]`);
        await noTour(page, act, 600);
        await back(page, "card");
    }
    assert.equal(await state(page), "off");
});

test("the state of the tour of 2.8 goes, and the card tour comes to a user of 2.8", async t => {
    const page = await app(t, { storage: {
        "reci.tutorial": JSON.stringify({ start: 1, exp: true, left: 0, done: ["links"] }),
        "reci.progress": JSON.stringify({ "x": { state: 3 } }),
        "reci.whatsNewSeen": VERSION,
    } });
    assert.equal((await step(page)).id, "card");
    assert.equal(await page.eval("localStorage.getItem('reci.tutorial')"), null);
    assert.deepEqual(await state(page), { done: [] });
});

// The strip about the statistics comes after the card tour, never under it.
test("the strip on the statistics waits for the card tour", async t => {
    const page = await app(t, { telemetry: { noticeShown: false, noticeClosed: false } });
    await step(page);
    assert.equal(await page.eval("!!document.querySelector('#app .tip.notice')"), false);
    assert.equal(await page.eval("import('./v224/telemetry.js').then(T => T.state.noticeShown)"), false);
    await walk(page, "card");
    await page.waitFor("document.querySelector('#app .tip.notice')");
});

test("the card tour waits for the news of an update", async t => {
    const srv = await serve({ files: {
        "/web/v224/version.js": 'export const VERSION = "9.9";\n',
        "/app/app/src/main/assets/whatsnew.json": JSON.stringify([{ version: "9.9", items: [{ text: "Новое в 9.9" }] }]),
    } });
    t.after(() => srv.close());
    const page = await app(t, { srv, storage: { "reci.whatsNewSeen": "9.8", "reci.progress": JSON.stringify({ "x": { state: 3 } }) } });
    await page.waitFor("document.querySelector('.news')");
    await noTour(page);
    await page.tap(".news button", "Понятно");
    assert.equal((await step(page)).id, "card");
});

// --- Skip, Escape and Back ---

test("Skip ends the tour and tells on the gear how to see it again", async t => {
    const page = await app(t);
    let s = await step(page);
    assert.equal(s.skip, "Пропустить");
    await page.tap(".tour-layer .tour-skip");
    s = await step(page, s.key);
    assert.deepEqual(s.rings.map(r => r.id), ["card.settings"]);
    assert.deepEqual([...s.tips.map(p => p.text), ...s.text], [content.skip]);
    assert.equal(s.skip, null);
    assert.equal(s.next, "Понятно");
    assert.equal(s.count, "");
    check(s, "skip tip");
    await shot(page, "skip-card");
    assert.deepEqual(await state(page), { done: ["card"] });
    await page.tap(".tour-layer .tour-next");
    await gone(page);
    assert.equal(await page.eval("document.getElementById('app').inert"), false);
    await page.reload();
    await noTour(page);
});

test("Escape skips a tour, and closes the tip that follows; the screen stays", async t => {
    const page = await app(t, { storage: { "reci.tours": allBut("settings") } });
    await openTourSettings(page);
    let s = await step(page);
    assert.equal(s.id, "settings");
    await page.send("Input.dispatchKeyEvent", { type: "keyDown", key: "Escape", code: "Escape", windowsVirtualKeyCode: 27 });
    await page.send("Input.dispatchKeyEvent", { type: "keyUp", key: "Escape", code: "Escape", windowsVirtualKeyCode: 27 });
    s = await step(page, s.key);
    // Off the card the tip has nothing to point at: the main tip says the way in words.
    assert.deepEqual(s.rings, []);
    assert.deepEqual(s.text, [content.skip]);
    check(s, "skip tip off the card");
    await shot(page, "skip-settings");
    assert.ok((await state(page)).done.includes("settings"));
    await page.send("Input.dispatchKeyEvent", { type: "keyDown", key: "Escape", code: "Escape", windowsVirtualKeyCode: 27 });
    await gone(page);
    assert.equal(await screen(page), "settings");
    await back(page, "card");
});

test("Back skips a tour, and closes the tip that follows; the screen stays", async t => {
    const page = await app(t, { storage: { "reci.tours": allBut("categories") } });
    await click(page, '[data-act="categories"]');
    const s = await step(page);
    await page.eval("history.back()");
    assert.deepEqual((await step(page, s.key)).text, [content.skip]);
    assert.equal(await screen(page), "categories");
    await page.eval("history.back()");
    await gone(page);
    assert.ok(await page.stays(`document.querySelector('#app .screen.categories')`, 300), "the screen went with the tour");
    // The next Back leaves the screen, as it does without a tour.
    await back(page, "card");
    assert.deepEqual(page.errors, []);
});

test("Back on the card skips the card tour and leaves the card working", async t => {
    const page = await app(t);
    const s = await step(page);
    await page.eval("history.back()");
    await step(page, s.key);
    await page.eval("history.back()");
    await gone(page);
    assert.ok(await page.stays(`document.querySelector('#app .screen.card')`, 300), "the screen went with the tour");
    const key = await page.eval("import('./v224/repo.js').then(R => R.current().key)");
    await page.tap('[data-act="next"]');
    assert.notEqual(await page.eval("import('./v224/repo.js').then(R => R.current().key)"), key);
    await openTourSettings(page);
    assert.equal((await step(page)).id, "settings");
});

// --- Show the tours again, the links of the help ---

test("«Показать туры заново» in the settings makes every tour wait again, the card tour first", async t => {
    const page = await app(t, { storage: { "reci.tours": allBut() } });
    await openTourSettings(page);
    await page.waitFor("document.querySelector('#app .screen.settings')");
    await page.tap('#app [data-act="showtours"]');
    assert.equal((await step(page)).id, "card");
    assert.equal(await screen(page), "card");
    await walk(page, "card");
    await openTourSettings(page);
    assert.equal((await step(page)).id, "settings");
});

const openHelp = async page => {
    await openTourSettings(page);
    await click(page, '[data-act="howto"]');
    await page.waitFor("document.querySelector('#app .screen.howto .help-card')");
};

test("the help shows each tour on its screen, done or not", async t => {
    const page = await app(t, { storage: { "reci.tours": allBut() } });
    // The favourites have a link once a card is starred.
    await click(page, ".star");
    await openHelp(page);
    const links = await page.eval("[...document.querySelectorAll('#app .help-show')].map(b => [b.dataset.arg, b.getAttribute('aria-label')])");
    assert.deepEqual(links.map(l => l[0]), ["card", "categories", "list", "favourites", "search", "reference", "settings"]);
    for (const [, label] of links) assert.match(label, /^Показать на экране: /);
    await shot(page, "help-links");
    const where = { categories: "categories", list: "list", favourites: "list", search: "search", reference: "grammar", settings: "settings" };
    for (const [id, to] of Object.entries(where)) {
        await click(page, `#app .help-show[data-arg="${id}"]`);
        const s = await step(page);
        assert.equal(s.id, id);
        assert.equal(await screen(page), to, id);
        await page.eval("document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))");
        await step(page, s.key);
        await page.eval("document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))");
        await gone(page);
        await back(page, "howto");
    }
    await click(page, '#app .help-show[data-arg="card"]');
    assert.equal((await step(page)).id, "card");
    assert.equal(await screen(page), "card");
    assert.deepEqual(page.errors, []);
});

test("«Показать туры заново» at the top of the help brings the card tour back", async t => {
    const page = await app(t, { storage: { "reci.tours": allBut() } });
    await openHelp(page);
    await page.tap('#app .help-action', "Показать туры заново");
    assert.equal((await step(page)).id, "card");
    assert.deepEqual(await state(page), { done: [] });
});

// --- A screen reader ---

test("a screen reader hears each step from the main tip, which takes the focus", async t => {
    const page = await app(t, { storage: { "reci.tours": allBut("search") } });
    await click(page, '[data-act="search"]');
    let s = await step(page);
    assert.equal(s.role, "dialog");
    assert.equal(s.modal, "true");
    assert.ok(s.inert, "the screen under the tour is out of reach");
    assert.ok(s.focus, "the main tip has the focus, not the search field");
    const n = s.plan.length;
    assert.ok(n >= 2);
    assert.equal(s.label, `Шаг 1 из ${n}`);
    await page.waitFor("document.querySelector('[data-tour-live]').textContent !== ''");
    s = await inspect(page);
    assert.equal(s.live, [...s.text, ...s.tips.map(p => p.text)].join("\n"));
    // Said once: it does not stay after the buttons to be read again.
    await page.waitFor("document.querySelector('[data-tour-live]').textContent === ''");
    assert.equal(await page.eval(SHOWN), s.key);
    await page.send("Input.dispatchKeyEvent", { type: "keyDown", key: "Enter", code: "Enter", windowsVirtualKeyCode: 13 });
    s = await step(page, s.key);
    assert.ok(s.focus);
    assert.equal(s.label, `Шаг 2 из ${n}`);
    for (let k = 2; k < n; k++) {
        await next(page);
        s = await step(page, s.key);
    }
    await next(page);
    await gone(page);
    // The search takes the focus once the tour is gone.
    await page.waitFor("document.activeElement?.dataset.input === 'search'");
});
