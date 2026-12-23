// The tours: on a real screen, dimmed, arrows to what can be tapped and floating tips that say
// what a tap does. The counterpart of data/Tours.kt: the same assets/tours.json, the same ids,
// and tests/tours.json checks when a tour starts on both.
//
// - The card tour comes once, as soon as the card is on screen with nothing else over it: right
//   after the languages are chosen, and on the first start of an update from a version without
//   it. The tour of an article comes the first time an article is on the card after that.
// - Each other screen with a tour (Что учим, a list of words, the favourites, the search, the
//   reference, an article of the reference, the forms of a noun, the settings) gets it the first
//   time the user opens the screen after the card tour. The tour of an article of the reference
//   waits for an article with a table wider than the screen.
// - Skipped or done, a tour is done; "Show the tours again" makes them all wait again.
// - The state stays in this browser, not in the progress file. Without it no tour comes; the
//   UI tests of other things store it as OFF.
//
// What is only on another platform is left out by `only` (a step: the lock screen of Android),
// and a tip may carry the text of the web (`web`): a hold is also the right button of a mouse or
// Shift+F10 here.

import * as Lm from "./lemmas.js";

export const KEY = "reci.tours";
// Stored by the UI tests that need no tours.
export const OFF = "off";

export const CARD = "card";
export const ARTICLE = "article";
export const CATEGORIES = "categories";
export const LIST = "list";
export const FAVOURITES = "favourites";
export const SEARCH = "search";
export const REFERENCE = "reference";
export const TOPIC = "topic";
export const FORMS = "forms";
export const SETTINGS = "settings";

// The tours of the screens other than the card, which come when the user opens the screen.
export const SCREENS = new Set([CATEGORIES, LIST, FAVOURITES, SEARCH, REFERENCE, TOPIC, FORMS, SETTINGS]);

// The targets the screens of the web mark (data-tour); the tips of tours.json point at them.
// Android also has settings.lock, a step the web leaves out.
export const ANCHORS = new Set([
    "card.deck", "card.search", "card.reference", "card.settings", "card.star", "card.topic", "card.compare",
    "card.forms", "card.word", "card.flag", "card.know", "card.stage", "card.headword", "card.hide",
    "cats.levelCheck", "cats.levelList", "cats.section", "cats.marks", "cats.learn",
    "list.tick", "fav.star", "fav.learn",
    "search.dir", "search.types", "search.keys",
    "ref.tabs", "topic.table", "forms.case",
    "settings.help", "settings.activeSize", "settings.accents", "settings.accentKey",
]);

// What a step or a tip may need, as on Android (Tours.NEEDS); `reader` never holds here, as a
// page cannot tell whether a screen reader runs.
export const NEEDS = new Set([
    "reference", "topic", "compare", "forms", "word", "marks", "review", "accents", "reader",
    "sr", "fullAccents", "accentKey", "letters", "listDone", "listWord", "favs", "favWord", "otherDeck",
    "phrases",
]);

export const PLATFORM = "web";

// Whether what `needs` asks for is here: "x" must be in `has`, "!x" must not.
export const meets = (needs = [], has) => [].concat(needs).every(n => (n.startsWith("!") ? !has.has(n.slice(1)) : has.has(n)));

const here = (o, platform) => !o.only || o.only.includes(platform);

// The steps of a tour here, each with the tips that apply and their texts of this platform; a
// step left with neither tips nor text of its own is dropped.
export function steps(tour, has, platform = PLATFORM) {
    if (!tour) return [];
    return tour.steps.filter(s => here(s, platform) && meets(s.needs, has))
        .map(s => ({ ...s, tips: (s.tips ?? []).filter(p => here(p, platform) && meets(p.needs, has)).map(p => ({ ...p, text: p[platform] ?? p.text })) }))
        .filter(s => s.tips.length || s.main?.trim());
}

// --- When a tour comes (tests/tours.json) ---

// The tour to start now, if any: never two things at once, and the card tour first. The scene:
// `choosing` the languages, the report of a `crash`, the `news` of an update, the card screen
// in front (`onCard`), the cards `ready`, an `article` on the card, the tours that have steps
// with this deck and these settings (`shown`).
export function due(s, off, { choosing = false, crash = false, news = false, onCard = true, ready = true, article = false, shown = [CARD, ARTICLE] } = {}) {
    if (!s || off) return null;
    if (choosing || crash || news || !onCard || !ready) return null;
    if (!s.done.includes(CARD)) return shown.includes(CARD) ? CARD : null;
    if (article && !s.done.includes(ARTICLE) && shown.includes(ARTICLE)) return ARTICLE;
    return null;
}

// The tour of a screen just opened, if it comes now: `own`, the user opened it in the app; only
// after the card tour, and once.
export function opened(s, off, id, own) {
    if (!s || off || !own || !SCREENS.has(id)) return null;
    if (!s.done.includes(CARD) || s.done.includes(id)) return null;
    return id;
}

// Whether the card tour has yet to come: the strip on the statistics waits for it.
export const holdsOffer = (s, off) => !!s && !off && !s.done.includes(CARD);

export const finished = (s, id, also = []) => (s ? { ...s, done: [...new Set([...s.done, id, ...also])].sort() } : s);

// Settings → How to use → Show the tours again.
export const again = () => ({ done: [] });

// The word of an example the tip on taps points at: one that opens exactly one other card, so
// that a tap on it does what the tip says; a longer one first, as a form of a word shows best
// that any form leads to its card. [the index of the example, the word], or null.
export function wordToOpen(examples, target, native, links) {
    for (let i = 0; i < examples.length; i++) {
        const words = Lm.pieces(examples[i], true, target, native)
            .filter(p => p.learned && !p.head && links.get(Lm.lookupKey(p.text, target))?.length === 1)
            .map(p => p.text);
        const w = words.find(x => x.length >= 4) ?? words[0];
        if (w !== undefined) return [i, w];
    }
    return null;
}

// --- The state in this browser ---

export function load() {
    try {
        const v = localStorage.getItem(KEY);
        if (v === null || v === OFF) return null;
        const s = JSON.parse(v);
        return Array.isArray(s?.done) ? { done: s.done.filter(x => typeof x === "string") } : null;
    } catch {
        return null;
    }
}

export const isOff = () => {
    try {
        return localStorage.getItem(KEY) === OFF;
    } catch {
        return false;
    }
};

export function save(s) {
    try {
        if (s && !isOff()) localStorage.setItem(KEY, JSON.stringify(s));
    } catch {}
}

// The first start of a version with the tours begins their state: the card tour waits, for a new
// user and for one who updates alike. A state stored as OFF stays off. The state of the tour of
// 2.8 and its hints goes.
export function start() {
    try {
        localStorage.removeItem("reci.tutorial");
        if (localStorage.getItem(KEY) === null) localStorage.setItem(KEY, JSON.stringify(again()));
    } catch {}
}
