// The in-app help: the tour of hidden tricks, the hints at a first meeting and the invitation to
// the tour. The counterpart of data/Tutorial.kt and ReciCore/Tutorial.swift; tests/tutorial.json
// checks all three. The texts are in assets/tutorial.json, shared with Android and the iPhone app.
//
// - A new user gets the hints at once and the invitation once twenty words have been shown or
//   on the next day; "Later" brings it back once, three days on.
// - A user with progress, after an update or after loading a file on a new device, knows the app:
//   only the hints of new things (those with "since") and one invitation, at once.
// - Whether the user knows the app is decided once, by the words shown: a new user who has
//   learned many words since keeps the hints.
// - At most one hint a day, ten cards at least between two, none with the news of an update,
//   a crash report or another window, and none twice once closed or shown twice.
// - The state stays on this device: it is not in the progress file, so loading one does not
//   bring the hints back. Without a state nothing is shown.

export const KEY = "reci.tutorial";
// Stored by the UI tests that need no tutorial.
export const OFF = "off";

const DAY = 24 * 3600 * 1000;

// The local day number: the day changes at midnight where the user is.
export const today = (now = Date.now()) => Math.floor((now - new Date(now).getTimezoneOffset() * 60000) / DAY);

export function begin(day) {
    return { start: day, exp: null, left: 2, at: day, done: [], shown: {}, hday: -1, hcard: -1, iday: -1, ishown: 0 };
}

// The user knows the app: the hints of old things are spent and one invitation is left.
function knows(s, c) {
    const done = new Set(s.done);
    for (const h of c.hints) if (!h.since) done.add(h.id);
    return { ...s, exp: true, done: [...done], left: Math.min(s.left, 1) };
}

// The first look at the progress after the state was begun decides whether the user knows the app.
export function settle(s, seen, c) {
    if (!s || s.exp !== null) return s;
    return seen >= c.limits.seenWords ? knows(s, c) : { ...s, exp: false };
}

// A progress file was loaded: one with progress makes a user who knows the app.
export function imported(s, seen, c) {
    if (!s || s.exp === true || seen < c.limits.seenWords) return s;
    return knows(s, c);
}

export function invite(s, { day, seen, news = false, busy = false }, c) {
    if (!s || s.left <= 0 || day < s.at || (s.iday ?? -1) === day || news || busy) return false;
    return s.exp === true || seen >= c.limits.seenWords || day > s.start;
}

export const later = (s, day, c) => (s ? { ...s, left: s.left - 1, at: day + c.limits.inviteLater, ishown: 0 } : s);

// The invitation came on screen. It comes once a day, and left unanswered a few times it counts as
// "Later": a strip nobody answers must not keep the hints away for good.
export function invited(s, day, c) {
    if (!s) return s;
    const n = (s.ishown ?? 0) + 1;
    return n >= c.limits.inviteIgnored ? { ...later(s, day, c), iday: day } : { ...s, iday: day, ishown: n };
}

export const toured = s => (s ? { ...s, left: 0 } : s);

// Whether the hint `id` comes up now, and the state after it. The caller asks once per meeting.
export function hint(s, id, { day, card, news = false, busy = false }, c) {
    if (!s || s.done.includes(id) || news || busy || s.hday === day) return [false, s];
    if (s.hcard >= 0 && card >= s.hcard && card - s.hcard < c.limits.hintGap) return [false, s];
    const n = (s.shown[id] ?? 0) + 1;
    return [true, { ...s, shown: { ...s.shown, [id]: n }, done: n >= 2 ? [...s.done, id] : s.done, hday: day, hcard: card }];
}

export const closed = (s, id) => (s && !s.done.includes(id) ? { ...s, done: [...s.done, id] } : s);

export const resetHints = s => (s ? { ...s, done: [], shown: {}, hday: -1, hcard: -1 } : s);

// The text of a line of the tour, a hint or the help, or null where it does not apply: another
// platform (`only`), another language learned (`target`), a deck or setting without what it
// speaks of (`needs`, one name or several). With a screen reader a line about a hold says
// where the action is instead (`reader`).
export function visible(item, { platform, target, has = [], reader = false }) {
    if (item.only && !item.only.includes(platform)) return null;
    if (item.target && item.target !== target) return null;
    const needs = item.needs === undefined ? [] : [].concat(item.needs);
    if (!needs.every(n => has.includes(n))) return null;
    return reader && item.reader ? item.reader : item.text;
}

// What the help shows here, section by section: the title, the tour its link «Показать на
// экране ›» starts (`show`: its id, filtered as a line; null where it does not apply) and the
// cards, each a question with the lines of its answer that apply. A card whose question or
// every line does not apply goes, and so does a section with no card left.
export function page(help, ctx) {
    return help.map(s => {
        const cards = s.cards.map(c => ({
            title: c.title,
            lines: visible({ ...c, text: c.title }, ctx) === null ? [] : c.lines.map(l => visible(l, ctx)).filter(t => t !== null),
        })).filter(c => c.lines.length);
        return { title: s.title, show: s.show ? visible({ ...s.show, text: s.show.tour }, ctx) : null, cards };
    }).filter(s => s.cards.length);
}

// The steps of the tour for this deck and these settings: without the answer buttons, none about them.
export const steps = (c, { has = [] }) => c.tour.filter(s => [].concat(s.needs ?? []).every(n => has.includes(n)));

// --- The state on this device ---

export function load() {
    try {
        const v = localStorage.getItem(KEY);
        return v === null || v === OFF ? null : JSON.parse(v);
    } catch {
        return null;
    }
}

export function save(s) {
    try {
        if (s) localStorage.setItem(KEY, JSON.stringify(s));
    } catch {}
}

// The first start of a version with the tutorial begins its state; a state stored as OFF stays off.
export function start(day) {
    try {
        if (localStorage.getItem(KEY) === null) localStorage.setItem(KEY, JSON.stringify(begin(day)));
    } catch {}
}
