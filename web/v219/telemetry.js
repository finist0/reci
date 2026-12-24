// Anonymous daily statistics and messages to the developer, sent to the project's server.
// Kept apart from the settings, so that a progress file never carries the install id.

import * as Labels from "./data.js";
import { prefs } from "./store.js";
import { statTheme } from "./theme.js";
import { learned as learnedDeck } from "./decks.js";
import { timeout } from "./net.js";

let categories = () => prefs.categories;
export function useStudyCategories(read) { categories = read; }

const KEY = "reci.telemetry";
const SERVER = "https://reci.finist.workers.dev";
const RETRY = 60 * 60 * 1000;

const server = () => globalThis.reciServer ?? SERVER;

// randomUUID is missing before Safari 15.4.
function uuid() {
    if (crypto.randomUUID) return crypto.randomUUID();
    const b = crypto.getRandomValues(new Uint8Array(16));
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    const h = [...b].map(x => x.toString(16).padStart(2, "0")).join("");
    return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}

const fresh = () => ({
    id: uuid(), feedbackId: uuid(), enabled: true, noticeShown: false,
    noticeClosed: false, sentDay: "", triedAt: 0, counts: {}, last: null, email: "", queue: [],
    toldDecks: [],
});

function read() {
    try {
        return { ...fresh(), ...JSON.parse(localStorage.getItem(KEY)) };
    } catch {
        return fresh();
    }
}

export const state = read();

// The picture of a waiting message, {name, image, tries}, apart from the queue: the counts beside
// the queue are saved on every answer. One waits at most; a message names it by "picture", a field
// that never leaves the device. It is kept in the session storage, which has a quota of its own:
// a megabyte of picture never crowds out the progress in the local storage, which the other
// projects of the same site share too. A closed tab drops it, and the text goes alone, as it does
// when another tab of the app sends the queue first. Without room there it waits in memory.
const PICTURE_KEY = "reci.telemetry.picture";

function readPicture() {
    try {
        return JSON.parse(sessionStorage.getItem(PICTURE_KEY));
    } catch {
        return null;
    }
}

let waitingPicture = readPicture();

function keepPicture(p) {
    waitingPicture = p;
    try {
        if (p) sessionStorage.setItem(PICTURE_KEY, JSON.stringify(p));
        else sessionStorage.removeItem(PICTURE_KEY);
    } catch {}
}

// Another tab of the app wrote first: its switch, sums and queue are the current ones.
globalThis.addEventListener?.("storage", e => {
    if (e.key === KEY) Object.assign(state, read());
});

function save() {
    try {
        localStorage.setItem(KEY, JSON.stringify(state));
    } catch {
        // Storage full or blocked: statistics for this session are lost, nothing else.
    }
}
save();

// Local date: the day the person lives in, as the server expects.
export function localDay(d = new Date()) {
    const p = n => String(n).padStart(2, "0");
    return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

// --- What the app does, summed since the last ping ---

export function count(name, sub) {
    if (!state.enabled) return;
    const c = state.counts;
    if (sub) {
        c[name] ??= {};
        c[name][sub] = (c[name][sub] ?? 0) + 1;
    } else {
        c[name] = (c[name] ?? 0) + 1;
    }
    save();
}

// The most counters of one kind the server takes in a ping.
const COUNTERS = 20;

// A deck of the catalogue whose file is gone for everyone (catalogue.js gone): its id and the
// reason go with the next ping, once for each file from one install. Whether they will.
export function deadDeck(id, reason, file) {
    if (!state.enabled || state.toldDecks.includes(file)) return false;
    const key = id + ":" + reason, counts = state.counts.deaddecks ?? {};
    if (!(key in counts) && Object.keys(counts).length >= COUNTERS) return false;
    state.toldDecks = [...state.toldDecks, file].slice(-100);
    count("deaddecks", key);
    return true;
}

// What was counted while a ping was on its way stays for the next one.
function minus(now, sent) {
    const out = {};
    for (const [k, v] of Object.entries(now)) {
        if (typeof v === "number") {
            if (v - (sent[k] ?? 0) > 0) out[k] = v - (sent[k] ?? 0);
            continue;
        }
        const o = {};
        for (const [sub, n] of Object.entries(v)) if (n - (sent[k]?.[sub] ?? 0) > 0) o[sub] = n - (sent[k]?.[sub] ?? 0);
        if (Object.keys(o).length) out[k] = o;
    }
    return out;
}

// --- Where the app runs ---

export function platform(ua = navigator.userAgent, touch = navigator.maxTouchPoints) {
    if (/iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && touch > 1)) return "web-ios";
    if (/Android/.test(ua)) return "web-android";
    return "web-desktop";
}

// Chrome on Android reports Android 10 in the user agent whatever the version, so the real one
// comes from the client hints where the browser has them.
export async function osName(ua = navigator.userAgent, hints = navigator.userAgentData) {
    if (/Android/.test(ua) && hints?.getHighEntropyValues) {
        try {
            const v = (await hints.getHighEntropyValues(["platformVersion"])).platformVersion;
            if (v) return "Android " + v.split(".")[0];
        } catch {}
    }
    const ios = ua.match(/OS (\d+)_(\d+)/);
    if (/iPhone|iPad|iPod/.test(ua) && ios) return `iOS ${ios[1]}.${ios[2]}`;
    const android = ua.match(/Android (\d+)/);
    if (android) return "Android " + android[1];
    for (const [re, name] of [[/Windows/, "Windows"], [/CrOS/, "ChromeOS"], [/Macintosh/, "macOS"], [/Linux/, "Linux"]]) {
        if (re.test(ua)) return name;
    }
    return "other";
}

// The browser and its version, from the user agent; enough to tell which engine drew a card.
export function browser(ua = navigator.userAgent) {
    for (const [re, name] of [[/EdgA?\/(\d+)/, "Edge"], [/FxiOS\/(\d+)/, "Firefox"], [/Firefox\/(\d+)/, "Firefox"],
                              [/CriOS\/(\d+)/, "Chrome"], [/SamsungBrowser\/(\d+)/, "Samsung Internet"],
                              [/Chrome\/(\d+)/, "Chrome"], [/Version\/(\d+).*Safari/, "Safari"]]) {
        const m = ua.match(re);
        if (m) return `${name} ${m[1]}`;
    }
    return "other";
}

// Where the app runs, sent with every message and crash report so that a card can be seen as
// the user saw it. No words, answers or progress.
export function environment() {
    const media = q => globalThis.matchMedia?.(q).matches ?? false;
    return {
        browser: browser(),
        screen: `${globalThis.innerWidth}x${globalThis.innerHeight} css px`,
        ratio: globalThis.devicePixelRatio ?? 1,
        touch: navigator.maxTouchPoints > 0,
        installed: media("(display-mode: standalone)") || navigator.standalone === true,
        dark: media("(prefers-color-scheme: dark)"),
        locale: String(navigator.language).slice(0, 120),
        deck: publicDeckId(), ui: ["ru","en","sr"].includes(prefs.uiLang) ? prefs.uiLang : "",
        mode: prefs.cardMode, theme: statTheme(prefs), latin: prefs.latinFirst, both: prefs.showBothScripts,
        stress: prefs.accentMode, size: prefs.wordSize, marks: prefs.useMarks, review: prefs.reviewKnown,
        speak: prefs.autoSpeak, active: prefs.activeSize, order: prefs.order,
    };
}

// --- Errors ---

const CRASH = "reci.crash.v2";

// An error the page did not handle is kept, the first one only, and offered to the developer
// at the next start. Errors of browser extensions and other sites are not ours to report.
export function watchErrors() {
    try { localStorage.removeItem("reci.crash"); } catch {}
    const keep = text => {
        try {
            if (!localStorage.getItem(CRASH)) localStorage.setItem(CRASH, `${new Date().toISOString()}\n${text}`.slice(0, 11000));
        } catch {}
    };
    globalThis.addEventListener("error", e => {
        try { if (new URL(e.filename).origin !== globalThis.location.origin) return; } catch { return; }
        const line = Number.isSafeInteger(e.lineno) ? e.lineno : 0;
        const column = Number.isSafeInteger(e.colno) ? e.colno : 0;
        keep(`Script error at line ${line}, column ${column}`);
    });
    globalThis.addEventListener("unhandledrejection", e => {
        if (typeof e.reason?.stack === "string" && e.reason.stack.includes(globalThis.location.origin))
            keep("Unhandled rejection");
    });
}

export const pendingCrash = () => {
    try {
        return localStorage.getItem(CRASH);
    } catch {
        return null;
    }
};

export function clearCrash() {
    try {
        localStorage.removeItem(CRASH);
    } catch {}
}

// --- The daily ping ---

function publicDeckId() {
    return learnedDeck().words && (!categories().length || categories().some(c => !c.startsWith("S:"))) ? learnedDeck().id : "";
}

export async function ping(app, learned, day = localDay(), c = state.counts) {
    const p = {
        id: state.id, day, platform: platform(), app, os: await osName(),
        locale: /^[\w-]{1,40}$/.test(navigator.language) ? navigator.language : "other",
        cats: (publicDeckId() ? categories() : []).filter(c => Labels.shippedCategory(c)).slice(0, 100),
        mode: prefs.cardMode, theme: statTheme(prefs), latin: prefs.latinFirst, learned, deck: publicDeckId(),
        ui: ["ru","en","sr"].includes(prefs.uiLang) ? prefs.uiLang : "",
    };
    if (c.cards) p.cards = c.cards;
    if (c.answers) p.answers = c.answers;
    if (c.opened) p.opened = c.opened;
    if (c.deaddecks) p.deaddecks = c.deaddecks;
    return p;
}

let sending = false;

// Sends today's ping once: when statistics are on, the notice about them has been shown and
// nothing went out today. A failed attempt is retried an hour later at the earliest.
export async function sendPing(app, learned, now = Date.now()) {
    const day = localDay(new Date(now));
    if (sending || !state.enabled || !state.noticeShown || !app || state.sentDay === day) return false;
    if (now - state.triedAt < RETRY) return false;
    sending = true;
    state.triedAt = now;
    save();
    try {
        const sent = structuredClone(state.counts);
        const p = await ping(app, learned, day, sent);
        const res = await fetch(server() + "/ping", {
            method: "POST", body: JSON.stringify(p), keepalive: true, signal: timeout(5000),
        });
        // A rejected ping would be rejected again: drop it with the sums, as if it was sent.
        if (res.ok || res.status === 400 || res.status === 413) {
            // A forget that finished meanwhile gave the install a new id.
            const last = res.ok && p.id === state.id ? p : state.last;
            Object.assign(state, { sentDay: day, counts: minus(state.counts, sent), last });
            save();
            return res.ok;
        }
    } catch {
        // No network or no answer within 5 seconds: try another time.
    } finally {
        sending = false;
    }
    return false;
}

export function setEnabled(on) {
    state.enabled = on;
    // Sums collected while statistics were off are never sent.
    if (!on) state.counts = {};
    save();
}

export function noticeShown() {
    if (state.noticeShown) return;
    state.noticeShown = true;
    save();
}

export function closeNotice() {
    state.noticeClosed = true;
    save();
}

// --- Messages to the developer ---

let flushing = null;
let forgetting = null;

// Sends the waiting messages in order. One that the server rejects is dropped; one that hit a
// limit or no network waits for the next try. A call during a running flush waits for it. A
// forget on its way is let finish first: it drops the messages that carry the old id.
export function flush() {
    flushing ??= (async () => {
        while (forgetting) await forgetting;
        await drain();
    })().finally(() => (flushing = null));
    return flushing;
}

// A message with a picture that does not get through waits without holding up the ones behind it:
// a slow uplink or a proxy may never pass a big body. After PICTURE_TRIES such failures with the
// network up (a timeout or an error from the server other than its limit) the text goes alone.
const NO_NETWORK = -1, TIMED_OUT = -2, PICTURE_TRIES = 3;

async function drain() {
    for (let i = 0; i < state.queue.length;) {
        let status;
        const { picture: name, ...m } = state.queue[i];
        const picture = name && waitingPicture?.name === name ? waitingPicture : null;
        const image = picture?.image;
        if (image) m.image = image;
        const body = JSON.stringify(m);
        try {
            // keepalive lets a message leave with a closing page, but browsers refuse it past 64 KB
            // in all: a message with a picture goes without it, and with time for the upload.
            status = (await fetch(server() + "/feedback", {
                method: "POST", body, keepalive: new TextEncoder().encode(body).length < 48_000,
                signal: timeout(image ? 120_000 : 10_000),
            })).status;
        } catch (e) {
            status = e?.name === "TimeoutError" ? TIMED_OUT : NO_NETWORK;
        }
        const failed = status < 0 || status === 429 || status >= 500;
        if (failed && !image) return;
        // The server's own limit on messages is no fault of the picture.
        const tries = (picture?.tries ?? 0) + (status === NO_NETWORK || status === 429 ? 0 : 1);
        // A server from before pictures refuses the field: the text goes alone.
        const dropPicture = failed ? tries >= PICTURE_TRIES : image && (status === 400 || status === 413);
        if (dropPicture) delete state.queue[i].picture;
        else if (failed) i++;
        else state.queue.splice(i, 1);
        // A newer message may have brought its own picture during the upload: that one stays.
        if (picture && waitingPicture?.name === name) keepPicture(failed && !dropPicture ? { ...picture, tries } : null);
        save();
    }
}

// Asks the server to delete what this install sent: the statistics by its id and the messages by
// theirs. On success the install starts afresh with new ids, so what it sends later is not tied to
// what was deleted, and the messages still waiting are dropped. A running flush is let finish
// first, and a flush started meanwhile waits, so that no message goes out after the deletion.
export function forget() {
    forgetting ??= forgetNow().finally(() => (forgetting = null));
    return forgetting;
}

async function forgetNow() {
    if (flushing) await flushing;
    let res;
    try {
        res = await fetch(server() + "/forget", {
            method: "POST", body: JSON.stringify({ id: state.id, feedbackId: state.feedbackId }), signal: timeout(10000),
        });
    } catch {
        return false;
    }
    if (!res.ok) return false;
    Object.assign(state, { id: uuid(), feedbackId: uuid(), queue: [], last: null, email: "", counts: {} });
    save();
    keepPicture(null);
    return true;
}

// The policy is in Russian and in Serbian; the English interface links the Russian one.
export const privacyPage = lang => (lang === "sr" ? "privacy-sr.html" : "privacy.html");

// The server's check, so that a mistyped address is caught before the message is queued.
export const isEmail = s => /^[^\s@<>"]{1,64}@[^\s@<>"]{1,128}\.[^\s@<>"]{2,32}$/.test(s);

// Queues a message ({kind, text, card, image}) and tries to send it; true when it went out at once.
// It carries its own id, so that it cannot be tied to the statistics of the same install. A
// crash report carries no email and leaves the remembered one alone.
export async function sendFeedback(message, email, app) {
    if (message.kind !== "crash") state.email = email;
    const m = { id: state.feedbackId, platform: platform(), app: app || "unknown", os: await osName(), ...message,
                env: environment() };
    // The server refuses control characters; pasted text may carry some.
    const control = /[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g;
    m.text = (m.text ?? "").replace(control, "");
    if (!m.text) delete m.text;
    // The headword and the key of an imported card come from the deck as well.
    const imported = m.card?.imported;
    if (imported) {
        for (const k of ["key", "word"]) m.card[k] = m.card[k].replace(control, "");
        for (const k of Object.keys(imported)) imported[k] = imported[k].replace(control, "");
    }
    if (email && message.kind !== "crash") m.email = email;
    if (m.image) {
        m.picture = uuid();
        keepPicture({ name: m.picture, image: m.image });
        delete m.image;
    }
    state.queue.push(m);
    save();
    // A flush already running may have passed the end of the queue before this message came.
    // Compared as text: another tab may have reloaded the queue meanwhile.
    const waiting = () => state.queue.some(q => JSON.stringify(q) === JSON.stringify(m));
    const running = flushing !== null;
    await flush();
    if (running && waiting()) await flush();
    return !waiting();
}
