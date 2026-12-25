// The statistics notice and switch, reporting a card and writing to the developer, against a fake
// server. Usage: node --test "web/tests/ui/*.test.mjs"   (CHROME=/path/to/chrome if needed)

import { openSettings } from "./settings-navigation.mjs";
import { test, before, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import { serve, launch } from "./chrome.mjs";

let server;
before(async () => (server = await serve()));
after(() => server.close());
beforeEach(() => {
    server.posts.length = 0;
    Object.assign(server.status, { ping: 204, feedback: 204, forget: 204 });
});

async function app(t, opts) {
    const page = await launch(opts);
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

const posts = kind => server.posts.filter(p => p.kind === kind).map(p => p.body);
const has = (page, sel) => page.eval(`!!document.querySelector(${JSON.stringify(sel)})`);
const currentKey = page => page.eval("import('./v222/repo.js').then(R => R.current()?.key)");
const telemetry = page => page.eval("JSON.parse(localStorage.getItem('reci.telemetry'))");

// Nothing is sent for that long.
async function noPosts(page, sent, ms) {
    for (const end = Date.now() + ms; Date.now() < end; await page.sleep(50)) assert.deepEqual(sent(), []);
    assert.deepEqual(sent(), []);
}

async function waitPosts(page, kind, n = 1) {
    for (const end = Date.now() + 20000; posts(kind).length < n && Date.now() < end;) await page.sleep(50);
    assert.equal(posts(kind).length, n, `${kind} posts`);
}

test("the first start tells about statistics and where to turn them off", async t => {
    const page = await app(t, { telemetry: {} });
    assert.match(await page.text(), /анонимную статистику[\s\S]*Настройки → Обратная связь → «Анонимная статистика»/);
    await waitPosts(page, "ping");
    const p = posts("ping")[0];
    assert.ok(["web-ios", "web-android", "web-desktop"].includes(p.platform), p.platform);
    assert.equal(p.id, (await telemetry(page)).id);
    await page.tap('[data-act="closenotice"]');
    assert.ok(!(await has(page, ".notice")));
    await page.reload();
    assert.ok(!(await has(page, ".notice")));
    assert.equal(posts("ping").length, 1);
});

test("an error from the last start is offered once and sent on yes", async t => {
    const page = await app(t, { storage: { "reci.crash.v2": "2026-11-02T10:00:00.000Z\nTypeError: w is undefined" } });
    assert.match(await page.text(), /В прошлый раз случилась ошибка/);
    await page.tap('[data-act="sendcrash"]');
    await waitPosts(page, "feedback");
    const m = posts("feedback")[0];
    assert.equal(m.kind, "crash");
    assert.match(m.text, /TypeError: w is undefined/);
    assert.equal(m.env.screen, "390x844 css px");
    await page.reload();
    assert.ok(!(await has(page, '[data-act="sendcrash"]')));
});

test("a declined error report is dropped unsent", async t => {
    const page = await app(t, { storage: { "reci.crash.v2": "TypeError: w is undefined" } });
    await page.tap('[data-act="dropcrash"]');
    await noPosts(page, () => posts("feedback"), 300);
    assert.equal(await page.eval("localStorage.getItem('reci.crash.v2')"), null);
});

test("with statistics off nothing is sent", async t => {
    const page = await app(t, { telemetry: { noticeShown: false, noticeClosed: false, enabled: false } });
    assert.equal(await page.eval('!!document.querySelector(".tip.notice")'),false);
    await page.tap('[data-act="next"]');
    await noPosts(page, () => server.posts, 500);
});

test("the statistics switch and what is sent", async t => {
    const page = await app(t);
    await waitPosts(page, "ping");
    await openSettings(page, "feedback");
    assert.match(await page.text(), /Анонимная статистика[\s\S]*Последний раз: \d{4}-\d\d-\d\d/);
    await page.tap('[data-act="whatsent"]');
    const packet = await page.eval("document.querySelector('.packet').textContent");
    assert.equal(JSON.parse(packet).id, (await telemetry(page)).id);
    assert.ok(await has(page, 'a.policy[href="privacy.html"]'));
    await page.tap('[data-act="closeform"]');
    await page.tap('[data-act="stats"]');
    assert.equal((await telemetry(page)).enabled, false);
    assert.ok(!(await has(page, '[data-act="stats"] .switch.on')));
    await page.tap('[data-act="stats"]');
    assert.equal((await telemetry(page)).enabled, true);
});

test("what is sent shows both ids and forgets them on request", async t => {
    const page = await app(t);
    await waitPosts(page, "ping");
    const before = await telemetry(page);
    await openSettings(page, "feedback");
    await page.tap('[data-act="whatsent"]');
    assert.equal(await page.eval("document.querySelector('[data-id=install]').textContent"), before.id);
    assert.equal(await page.eval("document.querySelector('[data-id=feedback]').textContent"), before.feedbackId);
    await page.tap('[data-act="forgetask"]');
    await page.tap('[data-act="forgetno"]');
    assert.deepEqual(posts("forget"), []);
    await page.tap('[data-act="forgetask"]');
    await page.tap('[data-act="forgetyes"]');
    await waitPosts(page, "forget");
    assert.deepEqual(posts("forget")[0], { id: before.id, feedbackId: before.feedbackId });
    await page.waitFor(`JSON.parse(localStorage.getItem('reci.telemetry')).id !== ${JSON.stringify(before.id)}`);
    const after = await telemetry(page);
    assert.notEqual(after.id, before.id);
    assert.notEqual(after.feedbackId, before.feedbackId);
    assert.match(await page.text(), /Данные удалены с сервера/);
    assert.equal(await page.eval("document.querySelector('[data-id=install]').textContent"), after.id);
});

test("a card is reported from the card itself, and the email is remembered", async t => {
    const page = await app(t);
    const key = await currentKey(page);
    await page.tap('[data-act="report"]');
    assert.match(await page.text(), /Что не так с карточкой\?/);
    assert.ok(await page.eval("document.querySelector('[data-act=sendreport]').disabled"));
    await page.tap('[data-act="problem"][data-arg="stress"]');
    await page.tap('[data-act="sendreport"]');
    assert.match(await page.text(), /Напишите, что не так/);
    await page.tap('[data-input="reporttext"]');
    await page.type("ударение на втором слоге");
    await page.tap('[data-input="reportemail"]');
    await page.type("me@example.org");
    await page.tap('[data-act="sendreport"]');
    await waitPosts(page, "feedback");
    const m = posts("feedback")[0];
    assert.deepEqual([m.kind, m.card.key, m.card.problem, m.card.deck, m.text, m.email],
                     ["card", key, "stress", "sr-ru", "ударение на втором слоге", "me@example.org"]);
    assert.equal(m.env.browser.split(" ")[0], "Chrome");
    assert.notEqual(m.id, (await telemetry(page)).id);
    await page.waitFor("document.querySelector('.toast')?.textContent.includes('Спасибо')");
    await page.tap('[data-act="report"]');
    assert.equal(await page.eval("document.querySelector('[data-input=reportemail]').value"), "me@example.org");
});

// In a winter theme the form has the line of the card round it, or it would melt into the dark
// picture; a theme that draws no line round the card draws none round the form either.
test("the form has the line of the card round it in a winter theme only", async t => {
    const frame = page => page.eval("getComputedStyle(document.querySelector('.dialog')).boxShadow");
    const winter = await app(t, { storage: { "reci.prefs": JSON.stringify({ themeMode: "winter-fir" }) } });
    await winter.tap('[data-act="report"]');
    assert.match(await winter.text(), /Что не так с карточкой\?/);
    assert.match(await frame(winter), /rgba\(150, 207, 246, 0\.25\) 0px 0px 0px 1px inset/);
    const plain = await app(t, { storage: { "reci.prefs": JSON.stringify({ theme: 2, themeMode: "palette" }) } });
    await plain.tap('[data-act="report"]');
    assert.match(await frame(plain), /^rgba\(0, 0, 0, 0\) 0px 0px 0px 1px inset$/);
});

test("a mistyped email is caught before sending", async t => {
    const page = await app(t);
    await page.tap('[data-act="report"]');
    await page.tap('[data-act="problem"][data-arg="translation"]');
    await page.tap('[data-input="reporttext"]');
    await page.type("не тот перевод");
    await page.tap('[data-input="reportemail"]');
    await page.type("me@example");
    await page.tap('[data-act="sendreport"]');
    assert.match(await page.text(), /Проверьте адрес почты/);
    await noPosts(page, () => posts("feedback"), 300);
});

test("an article offers the kinds of errors that fit it", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="categories"]');
    for (const id of ["L3", "L4", "X:phrase", "X:note"]) await page.tap(`[data-act="toggle"][data-arg="${id}"]`);
    await page.tap('[data-act="learn"]');
    await page.tap('[data-act="back"]');
    assert.match(await currentKey(page), /^cmp:/);
    await page.tap('[data-act="report"]');
    const kinds = await page.eval("[...document.querySelectorAll('[data-act=problem]')].map(b => b.dataset.arg)");
    assert.deepEqual(kinds, ["text", "other"]);
});

test("a word found by search is reported from its screen", async t => {
    const page = await app(t);
    await page.tap('[data-act="search"]');
    await page.waitFor("document.activeElement?.dataset?.input === 'search'");
    await page.type("кућа");
    await page.tap(".row-word", "кућа");
    await page.waitFor("document.querySelector('.detail')");
    await page.tap('[data-act="report"]');
    await page.tap('[data-act="problem"][data-arg="example"]');
    await page.tap('[data-input="reporttext"]');
    await page.type("пример без слова");
    await page.tap('[data-act="sendreport"]');
    await waitPosts(page, "feedback");
    assert.equal(posts("feedback")[0].card.word, "кућа");
});

test("without network a message waits and goes out when the network is back", async t => {
    const page = await app(t);
    await page.offline(true);
    await page.tap('[data-act="report"]');
    await page.tap('[data-act="problem"][data-arg="other"]');
    await page.tap('[data-input="reporttext"]');
    await page.type("карточка повторяется");
    await page.tap('[data-act="sendreport"]');
    await page.waitFor("document.querySelector('.toast')?.textContent.includes('интернет')");
    await openSettings(page);
    assert.match(await page.text(), /Ждут отправки: 1/);
    await page.offline(false);
    await page.eval("window.dispatchEvent(new Event('online'))");
    await waitPosts(page, "feedback");
    await page.waitFor("JSON.parse(localStorage.getItem('reci.telemetry')).queue.length === 0");
});

test("writing to the developer from the settings", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="write"]');
    await page.tap('[data-act="sendwrite"]');
    assert.match(await page.text(), /Напишите сообщение/);
    await page.tap('[data-input="writetext"]');
    await page.type("Добавьте, пожалуйста, глаголы движения");
    await page.tap('[data-act="sendwrite"]');
    await waitPosts(page, "feedback");
    const m = posts("feedback")[0];
    assert.deepEqual([m.kind, m.text, m.card, m.email], ["app", "Добавьте, пожалуйста, глаголы движения", undefined, undefined]);
});

// Hands the open form's file field a picture, as the browser's file chooser would: a PNG of noise,
// the worst case for JPEG, made in the page, or a file that is no picture at all.
async function choosePicture(page, { w, h, junk = false }) {
    // The chooser itself is out of reach of a test: the button must only open it. Any file field
    // of a picture: the screen may be drawn anew before the tap (once the words of the card under
    // the form are looked up), with a new field.
    await page.eval(`(() => {
        window.chooserOpened = false;
        const click = HTMLInputElement.prototype.click;
        HTMLInputElement.prototype.click = function () { if (this.dataset.input === "picture") window.chooserOpened = true; else click.call(this); };
    })()`);
    await page.tap('[data-act="attach"]');
    assert.ok(await page.eval("window.chooserOpened"), "the button opens the file chooser");
    await page.eval(`(async () => {
        let file;
        if (${junk}) file = new File(["not a picture"], "notes.txt", { type: "text/plain" });
        else {
            const c = document.createElement("canvas");
            c.width = ${w};
            c.height = ${h};
            const g = c.getContext("2d");
            const img = g.createImageData(${w}, ${h});
            for (let i = 0; i < img.data.length; i++) img.data[i] = (i % 4 === 3) ? 255 : Math.random() * 256;
            g.putImageData(img, 0, 0);
            file = new File([await new Promise(ok => c.toBlob(ok, "image/png"))], "shot.png", { type: "image/png" });
        }
        const dt = new DataTransfer();
        dt.items.add(file);
        const input = document.querySelector("[data-input=picture]");
        input.files = dt.files;
        input.dispatchEvent(new Event("change", { bubbles: true }));
    })()`);
}

test("a picture goes with a message, scaled down as a JPEG", async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="write"]');
    assert.doesNotMatch(await page.text(), /Картинка уйдёт только разработчику/);
    // Square noise is the worst case for the size of the JPEG.
    await choosePicture(page, { w: 3000, h: 3000 });
    await page.waitFor("document.querySelector('.picture-thumb')");
    assert.match(await page.text(), /Картинка уйдёт только разработчику, на почту\./);
    await page.tap('[data-input="writetext"]');
    await page.type("Посмотрите на снимок");
    await page.tap('[data-act="sendwrite"]');
    await waitPosts(page, "feedback");
    const { image } = posts("feedback")[0];
    assert.deepEqual(Object.keys(image).sort(), ["data", "type"]);
    assert.equal(image.type, "image/jpeg");
    const bytes = Buffer.from(image.data, "base64");
    assert.ok(bytes.length <= 700_000, `${bytes.length} bytes`);
    assert.deepEqual([...bytes.subarray(0, 3)], [0xff, 0xd8, 0xff]);
    const size = await page.eval(`new Promise(ok => { const i = new Image(); i.onload = () => ok([i.naturalWidth, i.naturalHeight]);
        i.src = "data:image/jpeg;base64,${image.data}"; })`);
    assert.deepEqual(size, [1600, 1600]);
});

test("a removed picture stays behind, and one that cannot be read is said so", async t => {
    const page = await app(t);
    await page.tap('[data-act="report"]');
    await choosePicture(page, { junk: true });
    await page.waitFor("/Эту картинку не удалось открыть/.test(document.getElementById('app').innerText)");
    await choosePicture(page, { w: 400, h: 300 });
    await page.waitFor("document.querySelector('.picture-thumb')");
    assert.doesNotMatch(await page.text(), /Эту картинку не удалось открыть/);
    // The icon on the line of the count gives way to the picture, and comes back when it goes.
    assert.ok(!(await has(page, '[data-act="attach"]')));
    await page.tap('[data-act="unattach"]');
    assert.ok(!(await has(page, ".picture-thumb")));
    assert.equal(await page.eval(`(() => { const b = document.querySelector('.counter-row [data-act="attach"]');
        return [b.getAttribute("aria-label"), b.textContent.trim(), !!b.querySelector("svg")].join("|"); })()`), "Приложить картинку||true");
    await page.tap('[data-act="problem"][data-arg="translation"]');
    await page.tap('[data-input="reporttext"]');
    await page.type("не тот перевод");
    await page.tap('[data-act="sendreport"]');
    await waitPosts(page, "feedback");
    assert.equal(posts("feedback")[0].image, undefined);
});

test("the message fields take several lines and count their characters up to the server's limit", async t => {
    const page = await app(t);
    const counter = name => page.eval(`document.querySelector('[data-counter=${name}]').textContent`);
    await page.tap('[data-act="report"]');
    assert.equal(await counter("reporttext"), "0 / 2000");
    await page.tap('[data-input="reporttext"]');
    await page.type("перевод");
    await page.enter();
    await page.type("и пример");
    assert.equal(await page.eval("document.querySelector('[data-input=reporttext]').value"), "перевод\nи пример");
    assert.equal(await counter("reporttext"), "16 / 2000");
    await page.tap('[data-act="closeform"]');
    await openSettings(page);
    await page.tap('[data-act="write"]');
    assert.equal(await counter("writetext"), "0 / 4000");
    await page.tap('[data-input="writetext"]');
    await page.type("x".repeat(4100));
    assert.equal(await page.eval("document.querySelector('[data-input=writetext]').value.length"), 4000);
    assert.equal(await counter("writetext"), "4000 / 4000");
});

test("the privacy policy opens without network", async t => {
    const page = await app(t);
    await page.waitFor("caches.match(new URL('privacy.html',location.href))");
});

test("statistics count shown cards and answers", async t => {
    const page = await app(t, { telemetry: { noticeShown: true, noticeClosed: true, sentDay: "2000-01-01", triedAt: 0 } });
    await waitPosts(page, "ping");
    await page.tap(".mark", "Знаю");
    await page.tap(".mark", "Знаю");
    await page.tap('[data-act="next"]');
    await page.tap(".mark", "Не знаю");
    await page.tap('[data-act="search"]');
    const counts = (await telemetry(page)).counts;
    assert.deepEqual(counts.answers, { know: 1, dontknow: 1 });
    assert.equal(counts.cards, 1);
    assert.deepEqual(counts.opened, { search: 1 });
});

test("help the author: share, rate and star", async t => {
    const page = await app(t);
    await openSettings(page, "feedback");
    await page.tap('[data-act="help"]');
    assert.match(await page.text(), /Помочь автору[\s\S]*Оценить приложение[\s\S]*Поставить звезду на GitHub/);
    assert.equal(await page.eval("document.querySelector('a[data-act=rate]').href"), "https://play.google.com/store/apps/details?id=org.kostja.reci");
    assert.equal(await page.eval("document.querySelector('a[data-act=star]').href"), "https://github.com/finist0/reci");
    assert.equal(await has(page, '[data-act="shareapp"]'), false);
    await page.tap('[data-act="closeform"]');
    await page.tap('[data-act="back"]');
    // The row opens the tiles of sharing the app, whose share button sends all the links.
    await page.eval("navigator.share = d => { window.shared = d; return Promise.resolve(); }");
    await page.tap('[data-act="shareapp"]');
    assert.ok(await has(page, ".screen.shareapp"));
    assert.ok(!(await has(page, ".modal")));
    await page.tap('[data-act="share"]');
    const text = await page.eval("window.shared.text");
    assert.match(text, /\nAndroid: https:\/\/play\.google\.com\/store\/apps\/details\?id=org\.kostja\.reci\n/);
    assert.match(text, /\niPhone: https:\/\/apps\.apple\.com\/app\/id6831608708\n/);
    assert.match(text, /\nКомпьютер: https:\/\/finist0\.github\.io\/reci\/web\/$/);
    assert.deepEqual((await telemetry(page)).counts.opened.share, 1);
});

test("sharing without a share sheet the text is copied", async t => {
    const page = await app(t);
    await page.send("Browser.grantPermissions", { permissions: ["clipboardReadWrite", "clipboardSanitizedWrite"] });
    await openSettings(page);
    await page.eval("delete navigator.share; Navigator.prototype.share = undefined");
    await page.tap('[data-act="shareapp"]');
    await page.tap('[data-act="share"]');
    await page.waitFor("document.querySelector('.toast')?.textContent.includes('скопирован')");
    assert.match(await page.eval("navigator.clipboard.readText()"), /НЕРодная речь/);
});
