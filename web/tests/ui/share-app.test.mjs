// Settings → Помочь автору → Поделиться с другом: the four tiles in their places, the QR code of
// each link read back from the page, the share buttons and their clipboard stand-in, the way
// back, a dark theme, narrow and wide screens, English and Serbian Latin.
// Usage: node --test web/tests/ui/share-app.test.mjs   (CHROME=/path/to/chrome if needed)

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";
import { decode, matrixOfSvg } from "../qr-reader.mjs";

const fixture = JSON.parse(readFileSync(new URL("../../../tests/share-app.json", import.meta.url), "utf-8"));
const LINKS = fixture.links;
const url = id => LINKS.find(l => l.id === id).url;

let server;
before(async () => (server = await serve()));
after(() => server.close());

async function app(t, { width = 390, height = 844, prefs = {} } = {}) {
    const page = await launch({ storage: { "reci.prefs": JSON.stringify({ uiLang: "ru", ...prefs }) } });
    t.after(() => page.close());
    await page.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 2, mobile: true });
    await page.open(server.url);
    return page;
}

const has = (page, sel) => page.eval(`!!document.querySelector(${JSON.stringify(sel)})`);
const telemetry = page => page.eval("JSON.parse(localStorage.getItem('reci.telemetry'))");
const rect = (page, sel) => page.eval(`(() => {
    const r = document.querySelector(${JSON.stringify(sel)}).getBoundingClientRect();
    return { left: r.left, right: r.right, top: r.top, bottom: r.bottom, width: r.width, height: r.height };
})()`);
const title = page => page.eval("document.querySelector('.head h1').textContent");
// What the code on the screen says, read from the SVG the page shows.
const qrText = async page => decode(matrixOfSvg(await page.eval("document.querySelector('svg.qr-code').outerHTML"))).text;
// No element sticks out at the right, and no text runs past its box.
const fits = page => page.eval(`(() => {
    const w = document.documentElement.clientWidth;
    const bad = [...document.querySelectorAll('.screen *')].filter(el => {
        const r = el.getBoundingClientRect();
        return r.width > 0 && (r.right > w + 0.5 || r.left < -0.5 || el.scrollWidth > el.clientWidth + 1 && getComputedStyle(el).overflowX !== 'auto');
    }).map(el => el.className.baseVal ?? el.className);
    return { scroll: document.scrollingElement.scrollWidth <= w, bad };
})()`);

async function openShare(page, help = "help") {
    await page.tap('[data-act="settings"]');
    await page.tap(`[data-act="${help}"]`);
    await page.tap('[data-act="shareapp"]');
    await page.waitFor("document.querySelector('.share-grid')");
}

async function openTile(page, id) {
    await page.tap(`[data-act="shareqr"][data-arg="${id}"]`);
    await page.waitFor("document.querySelector('svg.qr-code')");
}

test("the row of helping the author opens four tiles in their places", async t => {
    const page = await app(t);
    await page.tap('[data-act="settings"]');
    await page.tap('[data-act="help"]');
    const row = await page.eval("document.querySelector('[data-act=\"shareapp\"]').innerText.replace(/\\s+/g, ' ').trim()");
    assert.equal(row, "Поделиться с другом QR-код и ссылки на Android, iPhone и компьютер");
    await page.tap('[data-act="shareapp"]');
    assert.ok(!(await has(page, ".modal")), "the dialog closes");
    assert.equal(await title(page), "Поделиться приложением");
    assert.match(await page.text(), /Покажите QR-код другу: камера его телефона откроет ссылку\./);
    const tiles = await page.eval(`[...document.querySelectorAll('.share-tile')].map(b => {
        const r = b.getBoundingClientRect();
        return { id: b.dataset.arg, text: b.innerText.replace(/\\s+/g, " ").trim(), x: r.left, y: r.top, w: r.width, h: r.height, icon: !!b.querySelector('svg.ic') };
    })`);
    assert.deepEqual(tiles.map(x => x.id), ["play", "appstore", "apk", "web"]);
    assert.deepEqual(tiles.map(x => x.text), ["Google Play Android", "App Store iPhone и iPad", "APK-файл Android без Google Play", "Веб-версия В браузере"]);
    assert.ok(tiles.every(x => x.icon));
    const [play, store, apk, web] = tiles;
    // Google Play top left, App Store top right, the APK bottom left, the web app bottom right.
    assert.ok(play.x + play.w <= store.x && play.y === store.y, JSON.stringify(tiles));
    assert.ok(apk.x === play.x && apk.y >= play.y + play.h, JSON.stringify(tiles));
    assert.ok(web.x === store.x && web.y === apk.y, JSON.stringify(tiles));
    assert.equal(new Set(tiles.map(x => x.w)).size, 1);
    assert.equal((await telemetry(page)).counts.opened.shareapp, 1);
    assert.deepEqual(page.errors, []);
});

test("each tile shows its link as a QR code that reads back, the link and what it opens", async t => {
    const page = await app(t);
    await openShare(page);
    const about = ["Страница приложения в Google Play, для Android", "Страница приложения в App Store, для iPhone и iPad",
        "Файл для установки на Android без Google Play", "Приложение в браузере, на телефоне или компьютере"];
    for (const [i, { id, url }] of LINKS.entries()) {
        await openTile(page, id);
        assert.equal(await qrText(page), url);
        const svg = await page.eval("(s => [s.getAttribute('aria-label'), s.getAttribute('role')])(document.querySelector('svg.qr-code'))");
        assert.deepEqual(svg, [`QR-код: ${url}`, "img"]);
        assert.equal(await page.eval("document.querySelector('.qr-url').textContent"), url);
        assert.equal(await page.eval("document.querySelector('.qr-about').textContent"), about[i]);
        assert.equal(await page.eval("document.querySelector('.head-action').getAttribute('aria-label')"), "Поделиться");
        // Under the code, in this order: the link, then what it opens.
        assert.ok((await rect(page, "svg.qr-code")).bottom <= (await rect(page, ".qr-url")).top);
        assert.ok((await rect(page, ".qr-url")).bottom <= (await rect(page, ".qr-about")).top);
        await page.tap('[data-act="back"]');
        await page.waitFor("document.querySelector('.share-grid')");
    }
    assert.equal(await title(page), "Поделиться приложением");
    assert.equal((await telemetry(page)).counts.opened.qr, LINKS.length);
    assert.deepEqual(page.errors, []);
});

test("the share button of a code hands its link alone to the share sheet", async t => {
    const page = await app(t);
    await openShare(page);
    await page.eval("navigator.share = d => { (window.shared ??= []).push(d); return Promise.resolve(); }");
    for (const { id, url } of LINKS) {
        await openTile(page, id);
        await page.tap('[data-act="shareurl"]');
        await page.tap('[data-act="back"]');
        await page.waitFor("document.querySelector('.share-grid')");
    }
    assert.deepEqual(await page.eval("window.shared"), LINKS.map(({ url }) => ({ url })));
    assert.equal((await telemetry(page)).counts.opened.share, LINKS.length);
});

test("the share button over the tiles sends the text with all the links", async t => {
    const page = await app(t);
    await openShare(page);
    await page.eval("navigator.share = d => { window.shared = d; return Promise.resolve(); }");
    await page.tap('[data-act="share"]');
    const text = await page.eval("window.shared.text");
    assert.ok(text.endsWith(fixture.shareTail.ru), text);
    assert.match(text, /^НЕРодная речь/);
    assert.equal((await telemetry(page)).counts.opened.share, 1);
});

test("without a share sheet the link is copied", async t => {
    const page = await app(t);
    await page.send("Browser.grantPermissions", { permissions: ["clipboardReadWrite", "clipboardSanitizedWrite"] });
    await openShare(page);
    await openTile(page, "web");
    await page.eval("delete navigator.share; Navigator.prototype.share = undefined");
    await page.tap('[data-act="shareurl"]');
    await page.waitFor("document.querySelector('.toast')?.textContent.includes('Ссылка скопирована')");
    assert.equal(await page.eval("navigator.clipboard.readText()"), url("web"));
});

test("back goes to the tiles, then to the settings", async t => {
    const page = await app(t);
    await openShare(page);
    await openTile(page, "apk");
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.share-grid')");
    assert.ok(!(await has(page, "svg.qr-code")));
    await page.tap('[data-act="back"]');
    await page.waitFor("document.querySelector('.screen.settings')");
    assert.ok(!(await has(page, ".modal")), "the dialog of helping the author stays closed");
});

test("in a dark theme the code stays black on white", async t => {
    const page = await app(t, { prefs: { deck: "sr-ru", theme: 5, themeMode: "palette" } });
    assert.equal(await page.eval("document.documentElement.style.colorScheme"), "dark");
    await openShare(page);
    await openTile(page, "play");
    const colors = await page.eval(`(() => {
        const s = document.querySelector('svg.qr-code');
        return [s.querySelector('rect').getAttribute('fill'), s.querySelector('path').getAttribute('fill'),
            getComputedStyle(s.querySelector('rect')).fill, getComputedStyle(s.querySelector('path')).fill,
            getComputedStyle(document.body).backgroundColor];
    })()`);
    assert.deepEqual(colors.slice(0, 4), ["#fff", "#000", "rgb(255, 255, 255)", "rgb(0, 0, 0)"]);
    assert.notEqual(colors[4], "rgb(255, 255, 255)");
    assert.equal(await qrText(page), url("play"));
});

// The web version sizes its text in pixels: a large font is a narrower page in CSS pixels.
test("narrow phones: two tiles in a row, the code within the screen, nothing cut", async t => {
    for (const [width, height] of [[320, 568], [280, 500]]) {
        const page = await app(t, { width, height });
        await openShare(page);
        assert.deepEqual(await fits(page), { scroll: true, bad: [] }, `${width} px`);
        // The title takes two lines rather than lose its end.
        assert.equal(await page.eval("(h => h.scrollWidth <= h.clientWidth && h.getClientRects().length > 0)(document.querySelector('.head h1'))"), true);
        assert.equal(await page.eval("getComputedStyle(document.querySelector('.head h1')).textOverflow === 'ellipsis' && getComputedStyle(document.querySelector('.head h1')).whiteSpace === 'nowrap'"), false);
        const grid = await rect(page, ".share-grid");
        assert.ok(grid.right <= width && grid.left >= 0, JSON.stringify(grid));
        for (const { id } of LINKS) {
            await openTile(page, id);
            const qr = await rect(page, "svg.qr-code");
            assert.ok(qr.width >= 160 && qr.right <= width - 16 && qr.left >= 16, `${width} px ${id}: ${JSON.stringify(qr)}`);
            assert.equal(qr.width, qr.height);
            assert.deepEqual(await fits(page), { scroll: true, bad: [] }, `${width} px ${id}`);
            assert.equal(await qrText(page), url(id));
            await page.tap('[data-act="back"]');
            await page.waitFor("document.querySelector('.share-grid')");
        }
    }
});

test("a tablet and a phone on its side: the code fits and keeps a sane size", async t => {
    for (const [width, height] of [[1024, 768], [844, 390]]) {
        const page = await app(t, { width, height });
        await openShare(page);
        const grid = await rect(page, ".share-grid");
        assert.ok(grid.width <= 520, JSON.stringify(grid));
        await openTile(page, "web");
        const qr = await rect(page, "svg.qr-code");
        assert.ok(qr.width <= 420 && qr.width >= 160, JSON.stringify(qr));
        if (height > 500) assert.ok(qr.bottom <= height, JSON.stringify(qr));
    }
});

test("the tiles in English and in Serbian Latin", async t => {
    let page = await app(t, { prefs: { uiLang: "en" } });
    await openShare(page);
    assert.equal(await title(page), "Share the app");
    assert.match(await page.text(), /APK file[\s\S]*Web app[\s\S]*In a browser/);
    await openTile(page, "apk");
    assert.equal(await page.eval("document.querySelector('svg.qr-code').getAttribute('aria-label')"), `QR code: ${url("apk")}`);
    assert.equal(await page.eval("document.querySelector('.qr-about').textContent"), "A file to install on Android without Google Play");
    page = await app(t, { prefs: { deck: "sr-ru", uiLang: "sr", latinFirst: true } });
    await openShare(page);
    assert.equal(await title(page), "Podeli aplikaciju");
    assert.match(await page.text(), /APK datoteka[\s\S]*Veb verzija[\s\S]*U pregledaču/);
});
