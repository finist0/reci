// The daily statistics and the message queue of web/v221/telemetry.js, with fetch faked.
// Usage: node --test web/tests/*.test.mjs

import { test, beforeEach } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const fields = JSON.parse(readFileSync(resolve(WEB, "../tests/telemetry.json"), "utf-8"));

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
const session = new Map();
globalThis.sessionStorage = {
    getItem: k => session.get(k) ?? null,
    setItem: (k, v) => session.set(k, String(v)),
    removeItem: k => session.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
// A summer day (v221/season.js), so the theme of the default settings is not the winter one.
globalThis.reciToday = "2026-07-01";
const ANDROID_UA = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0 Mobile Safari/537.36";
Object.defineProperty(globalThis, "navigator", {
    configurable: true,
    value: { userAgent: ANDROID_UA, language: "ru-RS", maxTouchPoints: 5 },
});

const S = await import("../v221/store.js");
const T = await import("../v221/telemetry.js");

let requests, reply;
globalThis.fetch = async (url, init) => {
    requests.push({ url, body: JSON.parse(init.body), keepalive: init.keepalive });
    const r = await reply(url);
    if (r instanceof Error) throw r;
    return { ok: r >= 200 && r < 300, status: r };
};

const NOON = new Date(2026, 10, 2, 12).getTime();
const HOUR = 60 * 60 * 1000;

beforeEach(() => {
    requests = [];
    reply = () => 204;
    Object.assign(T.state, {
        enabled: true, noticeShown: true, noticeClosed: true, sentDay: "", triedAt: 0, counts: {}, last: null,
        email: "", queue: [], toldDecks: [],
    });
});

const allowed = (obj, list) => Object.keys(obj).filter(k => !list.includes(k));

test("a new install has two different random ids and statistics on", () => {
    const ids = JSON.parse(storage.get("reci.telemetry"));
    assert.match(ids.id, /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    assert.notEqual(ids.id, ids.feedbackId);
    assert.equal(ids.enabled, true);
    assert.equal(ids.noticeShown, false);
});

test("the ping carries only the fields the server accepts", async () => {
    T.count("cards");
    T.count("answers", "know");
    T.count("opened", "search");
    assert.equal(await T.sendPing("0.12", 7, NOON), true);
    const p = requests[0].body;
    assert.match(requests[0].url, /\/ping$/);
    assert.deepEqual(allowed(p, [...fields.ping.required, ...fields.ping.optional]), []);
    for (const k of fields.ping.required) assert.ok(p[k], k);
    assert.deepEqual(allowed(p.answers, fields.answers), []);
    assert.equal(p.day, "2026-11-02");
    assert.equal(p.platform, "web-android");
    assert.equal(p.locale, "ru-RS");
    assert.deepEqual([p.cards, p.answers, p.opened, p.learned], [1, { know: 1 }, { search: 1 }, 7]);
    assert.deepEqual(p.cats, S.prefs.categories);
    assert.equal(p.lock, undefined);
    assert.equal(p.deck, "sr-ru");
    assert.equal(p.ui, "");
});

test("a dead deck of the catalogue goes with the next ping, once for each file", async () => {
    const file = "https://raw.githubusercontent.com/ana/deck/1/a.apkg";
    assert.equal(T.deadDeck("sr-en-words", "404", file), true);
    assert.equal(T.deadDeck("sr-en-words", "404", file), false);
    await T.sendPing("2.18", 0, NOON);
    const p = requests[0].body;
    assert.deepEqual(p.deaddecks, { "sr-en-words:404": 1 });
    assert.deepEqual(allowed(p, [...fields.ping.required, ...fields.ping.optional]), []);
    // The next day's ping says nothing of it, and a mended link that dies too is told anew.
    await T.sendPing("2.18", 0, NOON + 24 * HOUR);
    assert.ok(!("deaddecks" in requests[1].body));
    assert.equal(T.deadDeck("sr-en-words", "404", file.replace("/1/", "/2/")), true);
});

test("a dead deck is not told of while statistics are off, nor beyond what the server counts", () => {
    T.setEnabled(false);
    assert.equal(T.deadDeck("sr-en-words", "404", "a"), false);
    T.setEnabled(true);
    for (let i = 0; i < 20; i++) assert.equal(T.deadDeck("deck-" + i, "sum", "file-" + i), true);
    assert.equal(T.deadDeck("deck-20", "sum", "file-20"), false);
    assert.equal(Object.keys(T.state.counts.deaddecks).length, 20);
    // Left out now, it may be told of another time.
    T.state.counts = {};
    assert.equal(T.deadDeck("deck-20", "sum", "file-20"), true);
});

test("one ping a day, and the sums start again after it", async () => {
    T.count("cards");
    assert.equal(await T.sendPing("0.12", 0, NOON), true);
    assert.deepEqual(T.state.counts, {});
    T.count("cards");
    assert.equal(await T.sendPing("0.12", 0, NOON + 2 * HOUR), false);
    assert.equal(requests.length, 1);
    assert.equal(await T.sendPing("0.12", 0, NOON + 24 * HOUR), true);
    assert.equal(requests[1].body.day, "2026-11-03");
    assert.equal(requests[1].body.cards, 1);
});

test("nothing is sent while statistics are off, and nothing collected then is sent later", async () => {
    T.setEnabled(false);
    T.count("cards");
    assert.equal(await T.sendPing("0.12", 0, NOON), false);
    assert.equal(requests.length, 0);
    T.setEnabled(true);
    await T.sendPing("0.12", 0, NOON);
    assert.equal(requests[0].body.cards, undefined);
});

test("nothing is sent before the notice about statistics was shown", async () => {
    T.state.noticeShown = false;
    assert.equal(await T.sendPing("0.12", 0, NOON), false);
    T.noticeShown();
    assert.equal(await T.sendPing("0.12", 0, NOON), true);
});

test("without a known app version there is no ping", async () => {
    assert.equal(await T.sendPing("", 0, NOON), false);
    assert.equal(requests.length, 0);
});

test("a failed ping keeps the sums and waits an hour", async () => {
    reply = () => new Error("offline");
    T.count("cards");
    assert.equal(await T.sendPing("0.12", 0, NOON), false);
    assert.equal(T.state.counts.cards, 1);
    reply = () => 204;
    assert.equal(await T.sendPing("0.12", 0, NOON + HOUR / 2), false);
    assert.equal(requests.length, 1);
    assert.equal(await T.sendPing("0.12", 0, NOON + HOUR), true);
    assert.equal(requests[1].body.cards, 1);
});

test("counts made while a ping is on its way are kept", async () => {
    T.count("cards");
    reply = () => {
        T.count("cards");
        T.count("answers", "know");
        return 204;
    };
    assert.equal(await T.sendPing("0.12", 0, NOON), true);
    assert.equal(requests[0].body.cards, 1);
    assert.deepEqual(T.state.counts, { cards: 1, answers: { know: 1 } });
});

test("a ping hitting the daily limit is tried again later", async () => {
    reply = () => 503;
    assert.equal(await T.sendPing("0.12", 0, NOON), false);
    assert.equal(T.state.sentDay, "");
});

test("a rejected ping is not sent again that day", async () => {
    reply = () => 400;
    T.count("cards");
    assert.equal(await T.sendPing("0.12", 0, NOON), false);
    assert.equal(T.state.sentDay, "2026-11-02");
    assert.deepEqual(T.state.counts, {});
});

test("the operating system", async () => {
    const hints = v => ({ getHighEntropyValues: async () => ({ platformVersion: v }) });
    assert.equal(await T.osName(ANDROID_UA, hints("15.0.0")), "Android 15");
    assert.equal(await T.osName(ANDROID_UA, undefined), "Android 10");
    assert.equal(await T.osName("Mozilla/5.0 (iPhone; CPU iPhone OS 18_6 like Mac OS X) AppleWebKit/605.1.15", undefined), "iOS 18.6");
    assert.equal(await T.osName("Mozilla/5.0 (Windows NT 10.0; Win64; x64)", undefined), "Windows");
    assert.equal(await T.osName("Mozilla/5.0 (X11; Linux x86_64)", undefined), "Linux");
    assert.equal(await T.osName("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)", undefined), "macOS");
});

test("the platform", () => {
    assert.equal(T.platform("Mozilla/5.0 (iPhone; CPU iPhone OS 18_6 like Mac OS X)", 5), "web-ios");
    assert.equal(T.platform("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)", 5), "web-ios");
    assert.equal(T.platform("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)", 0), "web-desktop");
    assert.equal(T.platform(ANDROID_UA, 5), "web-android");
    assert.equal(T.platform("Mozilla/5.0 (Windows NT 10.0; Win64; x64)", 0), "web-desktop");
});

test("a message with a picture goes out without keepalive, which browsers cap at 64 KB", async () => {
    const image = { type: "image/jpeg", data: "/9j/" + "A".repeat(400_000) };
    assert.equal(await T.sendFeedback({ kind: "app", text: "снимок", image }, "", "0.12"), true);
    assert.equal(await T.sendFeedback({ kind: "app", text: "без снимка" }, "", "0.12"), true);
    const [withPicture, without] = requests.filter(r => r.url.endsWith("/feedback"));
    assert.deepEqual(withPicture.body.image, image);
    assert.equal(withPicture.keepalive, false);
    assert.equal(without.keepalive, true);
    const spec = fields.feedback.image;
    assert.ok(spec.types.includes(image.type) && spec.kinds.includes("app"));
});

const jpeg = n => ({ type: "image/jpeg", data: "/9j/" + String(n).repeat(8) });
const sentFeedback = () => requests.filter(r => r.url.endsWith("/feedback")).map(r => r.body);

test("a waiting picture is kept apart from the counts and goes out later", async () => {
    reply = () => new Error("offline");
    const image = jpeg(1);
    assert.equal(await T.sendFeedback({ kind: "app", text: "без сети", image }, "", "0.12"), false);
    assert.ok(!storage.get("reci.telemetry").includes(image.data), "the picture is not saved with the counts");
    assert.ok(!storage.has("reci.telemetry.picture"), "nor anywhere else in the local storage");
    assert.ok(session.get("reci.telemetry.picture").includes(image.data), "it waits in the session storage");
    reply = () => 204;
    requests = [];
    await T.flush();
    const [m] = sentFeedback();
    assert.deepEqual(m.image, image);
    assert.equal(m.picture, undefined, "the local name of the picture does not leave");
    assert.equal(session.get("reci.telemetry.picture"), undefined, "a sent picture is not kept");
});

test("one waiting picture at most: the older message goes without it", async () => {
    reply = () => new Error("offline");
    await T.sendFeedback({ kind: "app", text: "первое", image: jpeg(1) }, "", "0.12");
    await T.sendFeedback({ kind: "app", text: "второе", image: jpeg(2) }, "", "0.12");
    reply = () => 204;
    requests = [];
    await T.flush();
    const sent = sentFeedback();
    assert.deepEqual(sent.map(m => m.text), ["первое", "второе"]);
    assert.equal(sent[0].image, undefined);
    assert.deepEqual(sent[1].image, jpeg(2));
});

const timedOut = () => Object.assign(new Error("timed out"), { name: "TimeoutError" });

test("a picture that does not get through holds no message up and goes alone at last", async () => {
    reply = () => (requests.at(-1).body.image ? timedOut() : 204);
    assert.equal(await T.sendFeedback({ kind: "app", text: "с картинкой", image: jpeg(1) }, "", "0.12"), false);
    assert.equal(await T.sendFeedback({ kind: "app", text: "без картинки" }, "", "0.12"), true);
    assert.deepEqual(sentFeedback().map(m => [m.text, !!m.image]), [["с картинкой", true], ["с картинкой", true], ["без картинки", false]]);
    assert.equal(T.state.queue.length, 1);
    reply = () => (requests.at(-1).body.image ? 503 : 204);
    requests = [];
    await T.flush();
    assert.deepEqual(sentFeedback().map(m => [m.text, !!m.image]), [["с картинкой", true], ["с картинкой", false]]);
    assert.deepEqual(T.state.queue, []);
    assert.equal(session.get("reci.telemetry.picture"), undefined);
});

test("a picture sent while an older one uploads keeps its own picture", async () => {
    let release;
    reply = () => new Promise(r => (release = () => r(204)));
    const first = T.sendFeedback({ kind: "app", text: "A", image: jpeg(1) }, "", "0.12");
    await new Promise(r => setTimeout(r, 10));
    reply = () => new Error("offline");
    const second = T.sendFeedback({ kind: "app", text: "B", image: jpeg(2) }, "", "0.12");
    await new Promise(r => setTimeout(r, 10));
    release();
    await first;
    await second;
    reply = () => 204;
    requests = [];
    await T.flush();
    assert.deepEqual(sentFeedback().map(m => [m.text, m.image]), [["B", jpeg(2)]]);
});

test("the server's limit on messages costs a picture no try", async () => {
    reply = () => 429;
    await T.sendFeedback({ kind: "app", text: "с картинкой", image: jpeg(1) }, "", "0.12");
    for (let i = 0; i < 5; i++) await T.flush();
    reply = () => 204;
    requests = [];
    await T.flush();
    assert.deepEqual(sentFeedback().map(m => [m.text, !!m.image]), [["с картинкой", true]]);
});

test("a picture waits out any time without network", async () => {
    reply = () => new Error("offline");
    await T.sendFeedback({ kind: "app", text: "с картинкой", image: jpeg(1) }, "", "0.12");
    for (let i = 0; i < 5; i++) await T.flush();
    reply = () => 204;
    requests = [];
    await T.flush();
    assert.deepEqual(sentFeedback().map(m => [m.text, !!m.image]), [["с картинкой", true]]);
});

test("a server from before pictures gets the text alone", async () => {
    let tries = 0;
    reply = url => (url.endsWith("/feedback") && tries++ === 0 ? 413 : 204);
    assert.equal(await T.sendFeedback({ kind: "app", text: "не тот перевод", image: jpeg(1) }, "", "0.12"), true);
    const sent = sentFeedback();
    assert.equal(sent.length, 2);
    assert.ok(sent[0].image);
    assert.equal(sent[1].image, undefined);
    assert.equal(sent[1].text, "не тот перевод");
});

test("the picture limit of the app is within the server's", async () => {
    const { MAX_BYTES } = await import("../v221/picture.js");
    assert.ok(MAX_BYTES <= fields.feedback.image.maxBytes);
});

test("a message goes out with its own id and only the accepted fields", async () => {
    const card = { key: "бити", word: "бити", problem: "stress", latin: false, stress: 1 };
    assert.equal(await T.sendFeedback({ kind: "card", text: "", card }, "me@example.org", "0.12"), true);
    const m = requests[0].body;
    assert.match(requests[0].url, /\/feedback$/);
    assert.deepEqual(allowed(m, [...fields.feedback.required, ...fields.feedback.optional]), []);
    assert.deepEqual(allowed(m.card, fields.feedback.card), []);
    assert.equal(m.id, T.state.feedbackId);
    assert.notEqual(m.id, T.state.id);
    assert.equal(m.text, undefined);
    assert.equal(m.email, "me@example.org");
    assert.equal(T.state.email, "me@example.org");
    assert.deepEqual(T.state.queue, []);
});

// The statistics count each winter theme of tests/winter-themes.json as statBase plus its place.
test("each winter theme is counted on its own", async () => {
    const winter = JSON.parse(readFileSync(resolve(WEB, "../tests/winter-themes.json"), "utf-8"));
    const Th = await import("../v221/theme.js");
    for (const [i, mode] of winter.modes.entries()) {
        S.setPrefs({ theme: winter.fallback, themeMode: mode });
        assert.equal(Th.statTheme(S.prefs), winter.statBase + i, mode);
        assert.equal((await T.ping("0.12", 0)).theme, winter.statBase + i, mode);
    }
    for (const palette of [0, 5, 7]) {
        S.setPrefs({ theme: palette, themeMode: "palette" });
        assert.equal(Th.statTheme(S.prefs), palette);
        assert.equal((await T.ping("0.12", 0)).theme, palette);
    }
    S.setPrefs({ theme: 2, themeMode: "auto" });
    assert.equal(Th.statTheme(S.prefs), 2);
    S.setPrefs({ theme: winter.fallback, themeMode: "winter-future" });
    assert.equal(Th.statTheme(S.prefs), winter.fallback);
});

test("a message tells where the app runs within the server's limits", async () => {
    await T.sendFeedback({ kind: "app", text: "Карточка не помещается" }, "", "1.2");
    const env = requests[0].body.env;
    const rules = fields.feedback.env;
    const name = new RegExp(rules.name, "u");
    assert.ok(Object.keys(env).length <= rules.maxEntries);
    for (const [k, v] of Object.entries(env)) {
        assert.match(k, name);
        if (typeof v === "string") assert.ok(v.length <= rules.maxString && !/[\u0000-\u001f]/.test(v), k);
        else assert.ok(typeof v === "boolean" || Number.isFinite(v), `${k}: ${v}`);
    }
    for (const k of ["browser", "screen", "ratio", "locale", "mode", "theme", "latin"]) assert.ok(k in env, k);
    assert.equal(env.browser, "Chrome 141");
    assert.equal(env.ui, "");
});

test("a crash report goes out without the remembered email", async () => {
    T.state.email = "me@example.org";
    await T.sendFeedback({ kind: "crash", text: "TypeError: x is undefined" }, "me@example.org", "1.2");
    const m = requests[0].body;
    assert.ok(fields.feedback.kinds.includes(m.kind));
    assert.equal(m.email, undefined);
    assert.equal(T.state.email, "me@example.org");
});

test("the browser", () => {
    const cases = [
        ["Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1", "Safari 18"],
        ["Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/131.0 Mobile/15E148 Safari/604.1", "Chrome 131"],
        ["Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36 Edg/131.0", "Edge 131"],
        ["Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0", "Firefox 133"],
        [ANDROID_UA, "Chrome 141"],
        ["curl/8", "other"],
    ];
    for (const [ua, name] of cases) assert.equal(T.browser(ua), name, ua);
});

test("an error of the app is kept for the next start, the first one only", () => {
    const handlers = {};
    globalThis.addEventListener = (type, f) => (handlers[type] = f);
    globalThis.location = { origin: "https://finist0.github.io" };
    T.clearCrash();
    T.watchErrors();
    handlers.error({ filename: "chrome-extension://abc/x.js", message: "theirs", lineno: 1, colno: 1 });
    assert.equal(T.pendingCrash(), null);
    handlers.error({ filename: "https://finist0.github.io/reci/web/v221/ui.js", lineno: 7, colno: 3,
                     error: { stack: "TypeError: w is undefined\n    at render (ui.js:7:3)" } });
    handlers.unhandledrejection({ reason: { stack: "Error: later\n    at https://finist0.github.io/reci/web/v221/repo.js:1:1" } });
    const kept = T.pendingCrash();
    assert.match(kept, /Script error at line 7, column 3$/);
    assert.doesNotMatch(kept, /undefined|ui\.js|https:/);
    T.clearCrash();
    handlers.unhandledrejection({ reason: { stack: "Error: later\n    at https://finist0.github.io/reci/web/v221/repo.js:1:1" } });
    assert.match(T.pendingCrash(), /Unhandled rejection$/);
    T.clearCrash();
});

test("without network a message waits and goes out later", async () => {
    reply = () => new Error("offline");
    assert.equal(await T.sendFeedback({ kind: "app", text: "Привет" }, "", "0.12"), false);
    assert.equal(T.state.queue.length, 1);
    assert.equal(JSON.parse(storage.get("reci.telemetry")).queue.length, 1);
    reply = () => 204;
    await T.flush();
    assert.deepEqual(T.state.queue, []);
    assert.equal(requests.length, 2);
});

test("a message over the limit waits, a rejected one is dropped", async () => {
    reply = () => 429;
    await T.sendFeedback({ kind: "app", text: "один" }, "", "0.12");
    assert.equal(T.state.queue.length, 1);
    reply = () => 400;
    await T.flush();
    assert.deepEqual(T.state.queue, []);
});

test("messages go out in order", async () => {
    reply = () => new Error("offline");
    await T.sendFeedback({ kind: "app", text: "первое" }, "", "0.12");
    await T.sendFeedback({ kind: "app", text: "второе" }, "", "0.12");
    requests = [];
    reply = () => 204;
    await T.flush();
    assert.deepEqual(requests.map(r => r.body.text), ["первое", "второе"]);
});

test("control characters are dropped from a message", async () => {
    await T.sendFeedback({ kind: "app", text: "a\u000cb\nc\u0000" }, "", "0.12");
    assert.equal(requests[0].body.text, "ab\nc");
    // An imported card brings its headword, key and parts from the deck.
    const imported = { deck: "D\u0007eck", source: "a.apkg", type: "Basic\u000b", raw: "Front: x\u001f" };
    await T.sendFeedback({ kind: "card", card: { key: "t:\u0001x", word: "x\u000by", problem: "parse", imported } }, "", "0.12");
    assert.deepEqual(requests[1].body.card, { key: "t:x", word: "xy", problem: "parse",
        imported: { deck: "Deck", source: "a.apkg", type: "Basic", raw: "Front: x" } });
});

test("a message sent while an earlier one is on its way goes out too", async () => {
    let release;
    const gate = new Promise(r => (release = r));
    reply = () => gate.then(() => 204);
    const first = T.sendFeedback({ kind: "app", text: "первое" }, "", "0.12");
    await new Promise(r => setTimeout(r, 10));
    const second = T.sendFeedback({ kind: "app", text: "второе" }, "", "0.12");
    release();
    assert.deepEqual([await first, await second], [true, true]);
    assert.deepEqual(requests.map(r => r.body.text), ["первое", "второе"]);
});

test("messages are sent with statistics off", async () => {
    T.setEnabled(false);
    assert.equal(await T.sendFeedback({ kind: "app", text: "Привет" }, "", "0.12"), true);
});

test("the email check matches the server", () => {
    for (const ok of ["a@b.cd", "me.name+tag@mail.example.org"]) assert.ok(T.isEmail(ok), ok);
    for (const bad of ["", "a@b", "a b@c.de", "@c.de", "a@.de", "<a>@c.de"]) assert.ok(!T.isEmail(bad), bad);
});

test("the progress file carries no statistics ids", () => {
    const text = JSON.stringify(S.exportData());
    assert.ok(!text.includes(T.state.id));
    assert.ok(!text.includes(T.state.feedbackId));
});

test("forget sends both ids, then starts afresh with new ones and drops waiting messages", async () => {
    reply = () => new Error("offline");
    await T.sendFeedback({ kind: "app", text: "ещё не ушло" }, "me@example.org", "1.4");
    const { id, feedbackId } = T.state;
    reply = () => 204;
    assert.equal(await T.forget(), true);
    const r = requests.at(-1);
    assert.match(r.url, /\/forget$/);
    assert.deepEqual(Object.keys(r.body).sort(), [...fields.forget.required].sort());
    assert.deepEqual(r.body, { id, feedbackId });
    assert.notEqual(T.state.id, id);
    assert.notEqual(T.state.feedbackId, feedbackId);
    assert.notEqual(T.state.id, T.state.feedbackId);
    assert.deepEqual(T.state.queue, []);
    assert.equal(T.state.email, "");
    assert.equal(JSON.parse(storage.get("reci.telemetry")).id, T.state.id);
});

test("a failed forget keeps the ids and the waiting messages", async () => {
    reply = () => new Error("offline");
    await T.sendFeedback({ kind: "app", text: "ещё не ушло" }, "", "1.4");
    const { id, feedbackId } = T.state;
    assert.equal(await T.forget(), false);
    reply = () => 503;
    assert.equal(await T.forget(), false);
    assert.equal(T.state.id, id);
    assert.equal(T.state.feedbackId, feedbackId);
    assert.equal(T.state.queue.length, 1);
});

test("a message sent while a forget is on its way does not go out under the old id", async () => {
    let answer;
    reply = url => (url.endsWith("/forget") ? new Promise(r => (answer = r)) : 204);
    const forgetting = T.forget();
    await new Promise(r => setTimeout(r, 0));
    const sending = T.sendFeedback({ kind: "app", text: "во время удаления" }, "", "1.4");
    await new Promise(r => setTimeout(r, 20));
    assert.ok(!requests.some(r => r.url.endsWith("/feedback")));
    answer(204);
    assert.equal(await forgetting, true);
    await sending;
    assert.ok(!requests.some(r => r.url.endsWith("/feedback")));
    assert.deepEqual(T.state.queue, []);
});

test("a ping that comes back after a forget does not bring back the old id", async () => {
    let answer;
    reply = url => (url.endsWith("/ping") ? new Promise(r => (answer = r)) : 204);
    const pinging = T.sendPing("1.4", 0);
    await new Promise(r => setTimeout(r, 20));
    assert.equal(await T.forget(), true);
    answer(204);
    await pinging;
    assert.equal(T.state.last, null);
});

test("a restored private label stays out of diagnostics on a shipped course",async () => {
    const old = {...S.prefs};
    try {
        S.importData({app:"reci",prefs:{uiLang:"private-sentinel",categories:["T:private-sentinel","L3"]},progress:{}});
        assert.ok(!JSON.stringify(T.environment()).includes("private-sentinel"));
        await T.sendPing("0.12",0,NOON);
        assert.deepEqual(requests[0].body.cats,["L3"]);
        assert.ok(!JSON.stringify(requests[0].body).includes("private-sentinel"));
    } finally { S.setPrefs(old); }
});
