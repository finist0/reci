// The screens, ported from the Compose UI (ui/*.kt). Each screen renders to HTML; taps are
// dispatched through data-act attributes.

import * as Store from "./store.js";
import * as D from "./data.js";
import { markedParts, plainExample, roleLabels } from "./anki/anki-text.js";
import * as R from "./repo.js";
import * as Decks from "./decks.js";
import { t, plural, primary, native } from "./decks.js";
import { prefs, setPref, setPrefs, keepPref, onChange, unsavedBackup, hasProgress, unsaved, cardScale, headSize, glassFilter, glassDim, WORD_SIZE, GLASS, GLASS_DIM, DONT_KNOW, UNSURE, KNOWN } from "./store.js";
import { speak, voiceName, noVoice, onVoices, canSpeak, importedVoice, sayImported } from "./speech.js";
import * as T from "./telemetry.js";
import * as W from "./whatsnew.js";
import { VERSION } from "./version.js";
import * as Th from "./theme.js";
import * as G from "./grammar.js";
import * as SC from "./search.js";
import { ijekavian as makeIjekavian } from "./ijekavian.js";
import * as Typed from "./typed-answer.js";
import * as Tiles from "./letter-tiles.js";
import * as Snake from "./letter-snake.js";
import * as Ways from "./answer-ways.js";
import * as Tut from "./tutorial.js";
import * as Lm from "./lemmas.js";
import * as Tours from "./tours.js";
import * as Tour from "./tour.js";
import * as Season from "./season.js";
import * as S from "./share.js";
import * as List from "./school-list.js";
import * as Drill from "./school-exercises.js";
import { importedSenses } from "./anki/anki-text.js";
import { createNoteView } from "./note-view.js";
import { plainText, textRuns, listed, textWords } from "./anki/anki-markup.js";
import { showLanguage } from "./page-lang.js";
import * as Menu from "./menu.js";
import { dayName, dayWeeks, learnedBars, periodNames } from "./progress-view.js";

const esc = D.esc;

// The system's light or dark, which Авто follows as it changes.
const systemDark = matchMedia("(prefers-color-scheme: dark)");

// The tint of the winter card and pills, as the two variables style.css reads.
const dimVars = v => {
    const { mul, add } = glassDim(v);
    return { "glass-dim-mul": String(mul), "glass-dim-add": String(add) };
};

function applyTheme() {
    const p = Th.currentPalette(prefs, systemDark.matches);
    // The headword of a card is --word-size, the rest of its text times --card-scale (style.css).
    // A dialog of a winter theme has the line of the card round it (style.css, .dialog).
    const vars = { ...Th.colors(p), "word-size": prefs.wordSize + "px", "card-scale": String(cardScale(prefs.wordSize)),
        "glass-blur": glassFilter(prefs.glassBlur), ...dimVars(prefs.glassDim),
        "dialog-frame": Th.winterTheme(prefs) ? "rgb(150 207 246 / .25)" : "transparent" };
    const s = document.documentElement.style;
    for (const [k, v] of Object.entries(vars)) s.setProperty("--" + k, v);
    s.colorScheme = p[6] ? "dark" : "light";
    document.querySelector('meta[name="theme-color"]')?.setAttribute("content", p[1]);
}

const ICONS = {
    add: "M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z",
    add_photo: "M19,7v2.99s-1.99,0.01 -2,0L17,7h-3s0.01,-1.99 0,-2h3L17,2h2v3h3v2h-3zM16,11L16,8h-3L13,5L5,5c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2v-8h-3zM5,19l3,-4 2,3 3,-4 4,5L5,19z",
    arrow_forward: "M12,4l-1.41,1.41L16.17,11H4v2h12.17l-5.58,5.59L12,20l8,-8z",
    back: "M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z",
    book: "M21,5c-1.11,-0.35 -2.33,-0.5 -3.5,-0.5c-1.95,0 -4.05,0.4 -5.5,1.5c-1.45,-1.1 -3.55,-1.5 -5.5,-1.5S2.45,4.9 1,6v14.65c0,0.25 0.25,0.5 0.5,0.5c0.1,0 0.15,-0.05 0.25,-0.05C3.1,20.45 5.05,20 6.5,20c1.95,0 4.05,0.4 5.5,1.5c1.35,-0.85 3.8,-1.5 5.5,-1.5c1.65,0 3.35,0.3 4.75,1.05c0.1,0.05 0.15,0.05 0.25,0.05c0.25,0 0.5,-0.25 0.5,-0.5V6C22.4,5.55 21.75,5.25 21,5zM21,18.5c-1.1,-0.35 -2.3,-0.5 -3.5,-0.5c-1.7,0 -4.15,0.65 -5.5,1.5V8c1.35,-0.85 3.8,-1.5 5.5,-1.5c1.2,0 2.4,0.15 3.5,0.5V18.5z",
    check: "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z",
    chevron_left: "M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z",
    chevron_right: "M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z",
    clear: "M12,2C6.47,2 2,6.47 2,12s4.47,10 10,10 10,-4.47 10,-10S17.53,2 12,2zM17,15.59L15.59,17 12,13.41 8.41,17 7,15.59 10.59,12 7,8.41 8.41,7 12,10.59 15.59,7 17,8.41 13.41,12 17,15.59z",
    edit: "M3,17.25V21h3.75L17.81,9.94l-3.75,-3.75L3,17.25zM20.71,7.04c0.39,-0.39 0.39,-1.02 0,-1.41l-2.34,-2.34c-0.39,-0.39 -1.02,-0.39 -1.41,0l-1.83,1.83 3.75,3.75 1.83,-1.83z",
    expand_more: Menu.ARROW,
    folder_open: "M20,6h-8l-2,-2H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2zM20,18H4V8h16v10z",
    keyboard: "M20,5H4c-1.1,0 -1.99,0.9 -1.99,2L2,17c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2zM11,8h2v2h-2zM11,11h2v2h-2zM8,8h2v2H8zM8,11h2v2H8zM7,13H5v-2h2v2zM7,10H5V8h2v2zM16,17H8v-2h8v2zM16,13h-2v-2h2v2zM16,10h-2V8h2v2zM19,13h-2v-2h2v2zM19,10h-2V8h2v2z",
    flag: "M14,6l-1,-2H5v17h2v-7h5l1,2h7V6h-6zM18,14h-4l-1,-2H7V6h5l1,2h5v6z",
    school: "M2,7h20v3H2zM4,10h2v10H4zM18,10h2v10h-2zM8,10h8v4H8zM9,3h6v3H9z",
    share: "M18,16.08c-0.76,0 -1.44,0.3 -1.96,0.77L8.91,12.7c0.05,-0.23 0.09,-0.46 0.09,-0.7s-0.04,-0.47 -0.09,-0.7l7.05,-4.11c0.54,0.5 1.25,0.81 2.04,0.81 1.66,0 3,-1.34 3,-3s-1.34,-3 -3,-3 -3,1.34 -3,3c0,0.24 0.04,0.47 0.09,0.7L8.04,9.81C7.5,9.31 6.79,9 6,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3c0.79,0 1.5,-0.31 2.04,-0.81l7.12,4.16c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.61 1.31,2.92 2.92,2.92 1.61,0 2.92,-1.31 2.92,-2.92s-1.31,-2.92 -2.92,-2.92z",
    open_in_new: "M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2v7zM14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z",
    phone_android: "M16,1L8,1C6.34,1 5,2.34 5,4v16c0,1.66 1.34,3 3,3h8c1.66,0 3,-1.34 3,-3L19,4c0,-1.66 -1.34,-3 -3,-3zM14,21h-4v-1h4v1zM17.25,18L6.75,18L6.75,4h10.5v14z",
    phone_iphone: "M15.5,1h-8C6.12,1 5,2.12 5,3.5v17C5,21.88 6.12,23 7.5,23h8c1.38,0 2.5,-1.12 2.5,-2.5v-17C18,2.12 16.88,1 15.5,1zM11.5,22c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM16,18L7,18L7,4h9v14z",
    download: "M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z",
    language: "M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM18.92,8h-2.95c-0.32,-1.25 -0.78,-2.45 -1.38,-3.56 1.84,0.63 3.37,1.91 4.33,3.56zM12,4.04c0.83,1.2 1.48,2.53 1.91,3.96h-3.82c0.43,-1.43 1.08,-2.76 1.91,-3.96zM4.26,14C4.1,13.36 4,12.69 4,12s0.1,-1.36 0.26,-2h3.38c-0.08,0.66 -0.14,1.32 -0.14,2 0,0.68 0.06,1.34 0.14,2L4.26,14zM5.08,16h2.95c0.32,1.25 0.78,2.45 1.38,3.56 -1.84,-0.63 -3.37,-1.9 -4.33,-3.56zM8.03,8L5.08,8c0.96,-1.66 2.49,-2.93 4.33,-3.56C8.81,5.55 8.35,6.75 8.03,8zM12,19.96c-0.83,-1.2 -1.48,-2.53 -1.91,-3.96h3.82c-0.43,1.43 -1.08,2.76 -1.91,3.96zM14.34,14L9.66,14c-0.09,-0.66 -0.16,-1.32 -0.16,-2 0,-0.68 0.07,-1.35 0.16,-2h4.68c0.09,0.65 0.16,1.32 0.16,2 0,0.68 -0.07,1.34 -0.16,2zM14.59,19.56c0.6,-1.11 1.06,-2.31 1.38,-3.56h2.95c-0.96,1.65 -2.49,2.93 -4.33,3.56zM16.36,14c0.08,-0.66 0.14,-1.32 0.14,-2 0,-0.68 -0.06,-1.34 -0.14,-2h3.38c0.16,0.64 0.26,1.31 0.26,2s-0.1,1.36 -0.26,2h-3.38z",
    search: "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
    settings: "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z",
    star: "M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z",
    star_border: "M22,9.24l-7.19,-0.62L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21 12,17.27 18.18,21l-1.63,-7.03L22,9.24zM12,15.4l-3.76,2.27 1,-4.28 -3.32,-2.88 4.38,-0.38L12,6.1l1.71,4.04 4.38,0.38 -3.32,2.88 1,4.28L12,15.4z",
    volume: "M3,9v6h4l5,5V4L7,9H3zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z",
};

export const icon = (name, cls = "") => `<svg class="ic ${cls}" viewBox="0 0 24 24" aria-hidden="true"><path d="${ICONS[name]}"/></svg>`;

// An element that runs action `act` with `arg` when tapped.
const act = (a, arg = "") => `data-act="${a}" data-arg="${esc(arg)}"`;

// --- Text helpers (Prefs.primary, native, headword, secondary) ---

const categoryName = id => R.importedSections.find(([key]) => key === id)?.[1] ?? D.category(id);

function headword(w) {
    if (w.family) return w.cyr;
    // A note's title is in the user's language.
    if (w.pos === "note") return native(w.cyr);
    return primary(w.acc ? D.showAccents(w.acc, prefs.accentMode) : w.cyr);
}

// Serbian text that may carry stress marks: an example, a note.
const marked = s => D.showAccents(s, prefs.accentMode);

// A word a card refers to, stressed as given or as on its own card.
const linked = (word, acc = "") => primary(acc ? marked(acc) : R.wordByCyr(word)?.acc ? marked(R.wordByCyr(word).acc) : word);

const secondary = cyr =>
    (prefs.showBothScripts && Decks.current().target === "sr" ? (prefs.latinFirst ? cyr : D.toLatin(cyr)) : null);

// "[x]" marks the headword inside an example sentence.
const highlighted = text => markedParts(text).map(([s, marked]) => (marked ? `<b class="hl">${esc(s)}</b>` : esc(s))).join("");
const plain = text => D.strip(plainExample(text));

// The language of a text of a card, for the marks of the search (markFound): an element in
// one, and the words of the language learned in a text in the user's own language, {...} in it,
// each in a span of theirs. A text of none, a label or the grammar line, is never marked.
const langAttr = l => `data-l="${l}"`;
const nativeHtml = s => Decks.nativeParts(s).map(([x, learned]) => (learned ? `<span ${langAttr(Decks.current().target)}>${esc(x)}</span>` : esc(x))).join("");

// The text of the reference in the deck's languages (grammar.js): the language learned, in {},
// in the word colour, an ending after "|" in the accent colour, **x** bold. The topic on stress
// keeps its marks whatever the setting.
const reading = () => {
    const d = Decks.current();
    return [d.target, d.native, prefs.latinFirst, prefs.accentMode];
};

const grammarText = (s, keep = false) => G.segments(s, ...reading(), keep).map(x => {
    const text = x.k === "p" ? esc(x.t) : `<span class="${x.k === "t" ? "sr" : "ending"}" ${langAttr(Decks.current().target)}>${esc(x.t)}</span>`;
    return x.b ? `<b>${text}</b>` : text;
}).join("");

// A title of a topic or of a group, as plain text.
const topicTitle = s => G.title(s, ...reading());

// The title of a topic over it, in the user's language with the words of the language learned in
// their own (langAttr).
const topicHeading = s => `<span ${langAttr(Decks.current().native)}>${G.segments(s, ...reading()).map(x =>
    (x.k === "p" ? esc(x.t) : `<span ${langAttr(Decks.current().target)}>${esc(x.t)}</span>`)).join("")}</span>`;


// --- Navigation ---

const stack = [{ name: "card" }];
const top = () => stack[stack.length - 1];

function saveScroll(entry) {
    entry.scroll = {};
    for (const el of document.querySelectorAll("[data-scroll]")) entry.scroll[el.dataset.scroll] = el.scrollTop;
    entry.winterScroll = document.querySelector(".winter-themes")?.scrollLeft;
}

// The help is not counted in the statistics.
// The server counts only the screens it knows.
const UNCOUNTED = new Set(["howto", "columns", "drills", "drill"]);

// The tour of a screen, if it has one (tours.js). The tour of the forms tells a tap on a case,
// which only the table of a noun has: on an adjective or a verb it would wait for a target that
// never comes, and the tour would end as missed before the first table of a noun.
function tourOf(name, arg) {
    switch (name) {
        case "categories": return Tours.CATEGORIES;
        case "list": return arg === "M:fav" ? Tours.FAVOURITES : Tours.LIST;
        case "search": return Tours.SEARCH;
        case "grammar": return Tours.REFERENCE;
        case "topic": return Tours.TOPIC;
        case "forms": return R.word(arg) && R.formsOf(R.word(arg)) ? Tours.FORMS : null;
        case "settings": return arg ? null : Tours.SETTINGS;
        default: return null;
    }
}

// `shown`: the tour the help asked for on this screen, done or not. Any other screen the user
// opens gets its tour the first time; it starts before the screen is drawn, so that the search
// does not take the focus under it.
function go(name, arg, shown = null, deck = R.viewing ? Decks.current().id : undefined) {
    if (!UNCOUNTED.has(name) && !(name === "settings" && arg)) T.count("opened", name);
    const from = top();
    saveScroll(from);
    // A second tap on a tick takes back a slip of the first one only until its screen is opened
    // again: a list or the reference, whose phrases have ticks.
    if (name === "list" || name === "grammar") R.listOpened();
    const e = { name, arg };
    // A card of another deck (deck) is only looked at; a card opened from it is of that deck too.
    if (deck) e.deck = deck;
    // A card or a topic opened from the search marks what was searched (markFound).
    if (from.name === "search" && (name === "detail" || name === "topic")) e.found = (from.q ?? "").trim();
    stack.push(e);
    history.pushState({ depth: stack.length }, "");
    if (shown) Tour.start(shown, stack.length);
    else Tour.opened(tourOf(name, arg), stack.length);
    render();
}

// Back to the card, at the bottom of the stack.
function home() {
    if (stack.length > 1) history.go(1 - stack.length);
    else schedule();
}

function back() {
    if (stack.length > 1) history.back();
}

// What lies open over a screen, the topmost first. A dialog of the card is none of these: the card
// is the first entry of the history, and Back there leaves the page.
const LAYERS = ["forget", "whatSent", "write", "help", "articles", "switchTo", "confirm", "report", "legend"];

function closeLayer() {
    const e = top(), layer = LAYERS.find(name => e[name]);
    if (layer) {
        e[layer] = null;
        schedule();
    } else if (e.caseOpen) {
        caseOpen(null, true, e.caseOpen);
    } else {
        return false;
    }
    return true;
}

// A reload is on its way back to the first entry of the history (start).
let rewinding = false;

window.addEventListener("popstate", e => {
    if (rewinding) {
        rewinding = false;
        return;
    }
    // Back in "My decks" is a step of that dialog (dialog-steps.js).
    if (document.querySelector(".import-dialog")) return;
    // Back during a tour skips it.
    if (Tour.popped(e.state)) return;
    const depth = Math.max(1, e.state?.depth ?? 1);
    if (depth >= stack.length) return;
    // Back with a menu or a dialog open closes it alone: the screen stays, and so does its place in
    // the history. A jump over several entries, picked in the browser, goes where it leads.
    const menu = Menu.close();
    if (depth === stack.length - 1 && (menu || closeLayer())) return void history.go(1);
    stack.length = depth;
    Tour.disarm();
    render();
});

// Grammar topics, comparison cards ("cmp:"), word cards ("w:") and the forms of a word ("forms:")
// share one link format.
function openRef(id) {
    if (!id) go("grammar");
    else if (id.startsWith("w:")) go("detail", id.slice(2));
    else if (id.startsWith("forms:")) go("forms", id.slice(6));
    else if (id.startsWith("cmp:")) go("detail", id);
    else go("topic", id);
}

// The card a Serbian word a card mentions opens; a word's own card is no link from itself. Both
// the look of the word (wordLink) and its tap go by it.
function cardOf(word, self) {
    const target = R.wordByCyr(word);
    return target && target.key !== self ? target : null;
}

// A Serbian word mentioned on a card: its own card if the dictionary has one, else its sound.
function openWord(sr, from) {
    const target = cardOf(sr, from);
    if (target) go("detail", target.key);
    else speak(sr);
}

// --- Shared pieces ---

// html: a title with markup, such as the arrow of a direction, instead of the plain one.
// `action`, if any, sits at the right end: a round button like the one of the way back. A title
// that may `wrap` takes more lines rather than lose its end on a narrow screen.
const header = (title, html = "", { action = "", wrap = false } = {}) => `
    <header class="head">
        <button class="round" ${act("back")} aria-label="${t("Назад")}">${icon("back")}</button>
        <h1${wrap ? ' class="wrap"' : ""}>${html || esc(title)}</h1>${action}
    </header>`;

const groupTitle = t => `<div class="group">${esc(t)}</div>`;
const panel = inner => `<div class="panel">${inner}</div>`;
const line = '<div class="line"></div>';

const chip = (text, selected, a, arg, opts = {}) => `
    <button class="chip ${selected ? "on" : ""}" ${act(a, arg)} ${opts.long ? `data-long="${opts.long}"` : ""} ${opts.tour ? `data-tour="${opts.tour}"` : ""}>
        ${opts.dot ? `<span class="dot" style="background:${selected ? "currentColor" : opts.dot}"></span>` : ""}${esc(text)}
    </button>`;

// Articles are read, not learned, so their buttons only say whether to show them again. Their
// labels are long: fit() swaps in the short one when the full one does not fit.
const mark = (on, color, state, label, brief, extra = "") => `
        <button class="mark ${on ? "on" : ""}" style="--c:${color};--on:${color === "var(--red)" ? "#fff" : "var(--mark-label)"}" ${act("mark", state)} ${extra}
            ${brief ? `aria-label="${label}" data-brief="${brief}"` : ""}><span class="dot"></span><span class="mark-text">${label}</span></button>`;

function marksRow(answered, article) {
    return `
    <div class="marks">${article
        ? mark(answered === DONT_KNOW, "var(--secondary)", DONT_KNOW, t("Перечитать позже"), t("Позже")) +
          mark(answered === KNOWN, "var(--known)", KNOWN, t("Не показывать"), t("Скрыть"), `data-tour="card.hide" data-tour-label="${t("Не показывать")}"`)
        : mark(answered === DONT_KNOW, "var(--red)", DONT_KNOW, t("Не знаю")) +
          mark(answered === KNOWN, "var(--known)", KNOWN, t("Знаю"), "", 'data-long="learned" data-tour="card.know"')}
    </div>`;
}

// --- Word card body (ui/WordBody.kt) ---

// With full accentuation the marks need a key: a tap on the word explains them (see WordBody.kt).
const withLegend = w => Decks.current().target === "sr" && prefs.accentMode === 0 && prefs.accentKey && !!w.acc;

const ACCENT_LEGEND = [["а̏", "краткое нисходящее"], ["а̀", "краткое восходящее"], ["а̑", "долгое нисходящее"],
    ["а́", "долгое восходящее"], ["а̄", "долгий безударный гласный"]];

function legendDialog(e) {
    if (!e.legend) return "";
    return `<div class="modal"><div class="dialog form">
        <div class="dialog-title">${t("Знаки ударения")}</div>
        <div class="legend">${ACCENT_LEGEND.map(([mark, name]) => `<div><span class="legend-mark">${mark}</span>${esc(t(name))}</div>`).join("")}</div>
        <div class="dialog-buttons stacked"><button class="primary" ${act("closelegend")}>${t("Понятно")}</button></div>
    </div></div>`;
}

// The name of the way from a card to its table of forms, by the part of speech.
const FORMS_LINK = { noun: "склонение", adj: "формы", verb: "спряжение", pron: "склонение", num: "склонение" };

// The part of speech and its marks; with links, also the topic that belongs on this line and the
// way to the forms of a word with a table.
function gramLine(w, links = false) {
    const link = links ? R.inlineLinkFor(w) : null;
    const forms = links && R.hasTable(w) ? `<button class="link forms-link" ${act("ref", "forms:" + w.key)} data-tour="card.forms">${esc(t(FORMS_LINK[w.pos]))} ›</button>` : "";
    return `<span>${esc(D.pos(w.pos))}</span>${gramMark(w)}${link ? topicLink(link, "card.topic") : ""}${forms}`;
}

function gramMark(w) {
    if (!w.gram) return "";
    // The gender of the translation is a hint for those who read the translations only.
    const rest = D.genderHint(w);
    if (!rest) return `<b class="${w.pos === "noun" ? "noun-gram" : ""}">${esc(native(w.gram))}</b>`;
    const strong = !!w.ruNoun;
    return `<span class="gender ${strong ? "strong" : ""}"><b>${esc(native(w.gram))}</b>${esc(rest)}</span>`;
}

// `anchor`: the target of a tour this link is.
const topicLink = (id, anchor = "") => `<button class="link" ${act("ref", id)}${anchor ? ` data-tour="${anchor}"` : ""}>§ ${esc(topicTitle(R.topic(id).title))}</button>`;

// The meanings shown while the word is hidden quote no Serbian that would give it away (recall),
// and their words open nothing, as a card of them would give it away too. Otherwise their words
// open cards as those of a note do.
// A dictionary entry labels a sense with its part of speech and adds a note under it, hidden with
// the word.
function importedMeanings(w, hidden) {
    return '<div class="meanings">' + w.senses.map(({text, label, note},i) =>
        (label ? sectionLabel(label) : "") +
            '<div class="meaning">' + (w.senses.length > 1 ? '<span class="num">' + (i + 1) + '</span>' : "") + '<span ' + langAttr(w.translation) + '>' + richHtml(w, text, !hidden) + '</span></div>' +
            (note && !hidden ? '<div class="sense-note">' + richHtml(w, note, true) + '</div>' : "")).join("") + '</div>';
}

// The card of the same imported deck a word opens (R.importedLookup), if any.
function importedCard(w, word) {
    const index = R.importedLookup(lookupDone);
    drawnWithoutLinks ||= !index;
    return index?.open(w.family, word, w.key);
}

const openCard = (key, inner, cls = "lw") => `<span class="${cls}" role="link" tabindex="0" ${act("lemma", JSON.stringify([key]))}>${inner}</span>`;

// A text of an imported card with the formatting its deck gave it (anki-markup.js): bold, italic,
// line breaks and the links to other cards of the deck, which open them where links do (links).
// A link to a word the deck has no card of is plain text.
function richHtml(w, text, links) {
    return text.split("\n").map(line => textRuns(line).map(r => {
        let s = esc(r.text);
        if (r.italic) s = `<em>${s}</em>`;
        if (r.bold) s = `<strong>${s}</strong>`;
        const key = links && r.link !== null ? importedCard(w, r.link) : null;
        return key ? openCard(key, s, "lw ilink") : s;
    }).join("")).join("<br>");
}

// An example of an imported card, its studied word highlighted: a tap on a word opens the card
// of the deck it is the headword of, as the words of the examples of the built-in decks do.
const importedExample = (w, text) => markedParts(text).map(([part, marked]) => {
    let out = "", at = 0;
    for (const {start, end, word} of textWords(part)) {
        const key = importedCard(w, word);
        if (!key) continue;
        out += esc(part.slice(at, start)) + openCard(key, esc(word));
        at = end;
    }
    out += esc(part.slice(at));
    return marked ? `<b class="hl">${out}</b>` : out;
}).join("");

const meanings = (w, hidden = false, links = null) => w.family ? importedMeanings(w,hidden) : `<div class="meanings">${(hidden && w.recall?.length ? w.recall : w.meanings).map((m, i) =>
    `<div class="meaning"><span class="num">${i + 1}</span><span ${langAttr(w.translation ?? Decks.current().native)}>${hidden ? nativeHtml(m) : linkedText(m, false, links)}</span></div>`).join("")}</div>`;

// The first comparison and the first topic are the targets of the tour of the card, the topic
// unless the grammar line has one.
function grammarLinks(w) {
    const compares = R.comparesFor(w), links = R.linksFor(w);
    if (!compares.length && !links.length) return "";
    const inline = !!R.inlineLinkFor(w);
    return `<div class="links">${compares.map((c, i) =>
        `<button class="link cmp" ${act("ref", c.key)}${i ? "" : ' data-tour="card.compare"'}>≈ ${esc(native(c.meanings[0] ?? "") || primary(c.cyr))}</button>`).join("")}${
        links.map((id, i) => topicLink(id, !inline && !i ? "card.topic" : "")).join("")}</div>`;
}

const sectionLabel = t => `<div class="label">${esc(t)}</div>`;
const divider = '<div class="divider"></div>';
// A Serbian word a card mentions (see MentionedWord in WordBody.kt): one with a card of its own reads
// as a link, in the link colour with a "›", and opens that card; any other only says itself aloud,
// and a speaker says so. One element either way, as some lists stack their children.
// head: one of the words a comparison compares, its headwords.
const wordLink = (word, acc, self = "", head = false) => {
    const lang = `${langAttr(Decks.current().target)}${head ? " data-head" : ""}`;
    return cardOf(word, self)
        ? `<b class="linkword" ${lang}>${esc(linked(word, acc))} ›</b>`
        : `<b ${lang}>${esc(linked(word, acc))} ${icon("volume", "say-icon")}</b>`;
};

// --- Words of the language learned that open their cards (LinkedText in WordBody.kt) ---

// The cards the words of a card open, by Lm.lookupKey: looked up when the card is first drawn,
// once the lookup of the dictionary is there, and kept for that card. A word card's own headword
// in its examples opens none; the words of a phrase in its examples are its parts and open theirs.
let cardLinks = null;
// The screen on top drew a card whose words wait for the lookup: only such a screen is drawn
// again once it is there. Any other is left alone, as a new drawing of it would take the
// selection, and may move the focus or say again what a screen reader was told.
let drawnWithoutLinks = false;

const lookupDone = () => drawnWithoutLinks && schedule();

function linksOf(w) {
    if (cardLinks?.key === w.key && cardLinks.words === R.words) return cardLinks.links;
    // A card of another deck is looked up in that deck.
    const lem = R.cardLookup(lookupDone);
    drawnWithoutLinks ||= !lem;
    if (!lem) return null;
    const heads = R.isArticle(w) || w.pos === "phrase";
    const texts = [...w.examples.map(e => [e.text, true]),
        ...[...w.meanings, ...w.examples.map(e => e.tr), w.note, ...w.tips, ...glosses(w)].filter(Boolean).map(s => [s, false])];
    cardLinks = { key: w.key, words: R.words, links: lem.resolve(learnedWords(texts, heads), w.key) };
    return cardLinks.links;
}

// The words of the language learned in the texts of a card, each [text, own].
function learnedWords(texts, heads) {
    const d = Decks.current();
    return new Set(texts.flatMap(([text, own]) =>
        Lm.pieces(text, own, d.target, d.native).filter(p => p.learned && (heads || !p.head)).map(p => p.text)));
}

// The translations of the words a card lists after a dash (relatedRow): their words open cards
// as those of a note do. The words a comparison lists are panels of their own, which open them.
const glosses = w => (w.pos === "compare" ? [] : w.related.map(r => r.tr));

// A text of a card as the settings show it: in the language learned (own, an example) or in the
// user's (a note), the words of the other language in their own script.
const shownPiece = (p, own) => (p.other === own ? native : primary)(marked(p.text));

// A text of a card whose words of the language learned open their cards. The words are not
// marked: one with a card is a link a tap or Enter follows, or that offers the cards to choose
// from where it has several. A word of the user's language opens its card in the deck of that
// language the same way, for a look (openAway). On a card only looked at, the words of its deck's
// language open cards of that deck, and those of the other language cards of the deck learned,
// if it teaches that language (openLearned). heads: the words in [ ] may be links too; on a
// word card they are its own headword, shown in the accent colour. tour: the word the tour of
// the card points at.
function linkedText(text, own, links, heads = true, tour = null) {
    const d = Decks.current();
    const away = R.viewing ? Decks.learned().target === d.native && "learned" : Lm.otherDeck(d, Decks.all) && "away";
    return Lm.pieces(text, own, d.target, d.native).map(p => {
        let s = esc(shownPiece(p, own));
        if (own && p.head) s = `<b class="hl">${s}</b>`;
        const keys = p.learned && (heads || !p.head) ? links?.get(Lm.lookupKey(p.text, d.target)) : null;
        const mark = keys && p.text === tour ? ' data-tour="card.word"' : "";
        if (mark) tour = null;
        if (keys) s = `<span class="lw" role="link" tabindex="0" ${act("lemma", JSON.stringify(keys))}${mark}>${s}</span>`;
        // A word of the user's language: whether it has a card is known only once it is tapped.
        else if (away && p.foreign) s = `<span class="fw" ${act(away, p.text)}>${s}</span>`;
        // A part in braces is in the other language of the text.
        return p.other ? `<span ${langAttr(own ? d.native : d.target)}>${s}</span>` : s;
    }).join("");
}

// A word a card lists, a dash and its translation. The word opens its card or says itself; the
// translation is a text of the user's language, whose words open cards as those of a note do:
// a tap on the translation never opens the word.
const relatedRow = (r, links, self = "") => `
            <div class="rel"><button class="relword" ${act("word", r.word)}>${wordLink(r.word, r.acc, self)}</button><span class="dash">—</span><span ${langAttr(Decks.current().native)}>${linkedText(r.tr, false, links)}</span></div>`;

// An example with the speaker before it, which says it; a tap on the example itself opens the
// cards of its words, and says nothing. The words of its translation open cards as those of a
// note do. key: the card, where the example may have a note of its own.
const exampleRow = (e, links, heads, cls = "", tour = null, literal = null, key = null) => `
            <div class="example ${cls}"${key === null ? "" : ` data-card="${esc(key)}" data-example="${esc(e.text)}"`}>${literal ? "" : `<button class="say-ex" ${act("say", plain(e.text))} aria-label="${t("Произнести пример")}">${icon("volume")}</button>`}<div class="ex-body"><span class="sr-text" ${langAttr(literal?.learned ?? Decks.current().target)}>${literal ? importedExample(literal, e.text) : linkedText(e.text, true, links, heads, tour)}</span><span class="ru" ${langAttr(literal?.translation ?? Decks.current().native)}>${literal ? esc(e.tr) : linkedText(e.tr, false, links)}</span>${key === null ? "" : `<div class="ex-note" aria-live="polite" ${langAttr(Decks.current().native)}>${noteView.note(key, e.text)}</div>`}</div>${
                key === null ? "" : `<span class="ex-ask">${noteView.button(Decks.current(), key, e.text)}</span>`}</div>`;

// The notes on the examples of the card on screen (note-view.js). The words of a note open cards
// as those of a note of the card do.
const noteView = createNoteView({ act, redraw: redrawNotes, linked(key, text) {
    const lem = R.cardLookup(lookupDone);
    drawnWithoutLinks ||= !lem;
    return linkedText(text, false, lem?.resolve(learnedWords([[text, false]], true), key));
} });

function redrawNotes(sentence) {
    onShownDeck(() => {
        for (const row of root.querySelectorAll("[data-example]")) {
            const { card, example } = row.dataset;
            if (sentence !== undefined && sentence !== example) continue;
            const ask = row.querySelector(".ex-ask"), note = row.querySelector(".ex-note");
            const focused = row.contains(document.activeElement) && document.activeElement.matches(".ask-ex, .retry-ex");
            ask.innerHTML = noteView.button(Decks.current(), card, example);
            note.innerHTML = noteView.note(card, example);
            if (focused) ask.firstElementChild?.focus();
        }
    });
    fit();
}

// The word of an example the card tour points at, on its demo card: [the example, the word].
function tourWord(w, links) {
    if (!links || Tour.demoWord() !== w) return null;
    const d = Decks.current();
    return Tours.wordToOpen(w.examples.map(e => e.text), d.target, d.native, links);
}

// The cards a word of several opens, under it, or over it where they do not fit under it and
// there is more room over it; a list too long for the room scrolls. Each with its headword, its
// part of speech and its first meaning, the most frequent first. It goes with the next drawing
// of the screen.
// o: the deck of the cards held, when it is not the one learned. learned: the cards are of the
// deck learned, offered on a card only looked at.
function showChoice(el, keys, o = null, learned = false) {
    closeChoice();
    const r = el.getBoundingClientRect();
    const menu = document.createElement("div");
    menu.className = "card-choice";
    menu.setAttribute("role", "menu");
    menu.style.left = `${Math.max(8, Math.min(r.left, innerWidth - 280))}px`;
    const items = () => keys.map(R.word).filter(Boolean).map(c => `
        <button role="menuitem" ${o ? act("other", `${o.deck.id}:${c.key}`) : act(learned ? "learned-card" : "detail", c.key)}><b>${esc(headword(c))}</b><span>${esc([D.pos(c.pos), native(c.meanings[0] ?? "")].filter(Boolean).join(" · "))}</span></button>`).join("");
    menu.innerHTML = o ? R.viewAs(o, items) : items();
    menu.dataset.from = el.dataset.arg;
    root.append(menu);
    const below = innerHeight - r.bottom - 12, above = r.top - 12;
    const over = menu.offsetHeight > below && above > below;
    menu.style.maxHeight = `${over ? above : below}px`;
    menu.style.top = `${over ? r.top - 4 - menu.offsetHeight : r.bottom + 4}px`;
    if (el.matches(":focus-visible")) menu.querySelector("button")?.focus();
}

function closeChoice() {
    root.querySelector(".card-choice")?.remove();
    letGoOfChoice();
}

// The deck held for the cards of another deck a word offers, till they go.
let choiceHeld = null;

function letGoOfChoice() {
    if (choiceHeld) R.releaseDeck(...choiceHeld);
    choiceHeld = null;
}

function openLemma(arg, el) {
    const keys = JSON.parse(arg);
    if (keys.length === 1) go("detail", keys[0]);
    else showChoice(el, keys);
}

// A word of the user's language: looked up as a word of the language learned is in the deck
// learned, in the word index of the deck of that language (Lm.otherDeck), which needs none of its
// cards: a word of none opens nothing, and its deck is not loaded. Else the deck is held for the
// tap and loaded unless held already. One card opens for a look, several are offered under the
// word. The card opened holds the deck while it is on the stack (holdDecks), so that the deck goes
// once the user leaves it. Each tap holds the deck for itself, so that one let go does not take
// the deck from another, and of quick taps the last one decides. Without an index the word is
// looked up in the cards of the deck once they are in.
let taps = 0;
function openAway(word, el) {
    const d = Lm.otherDeck(Decks.current(), Decks.all);
    if (!d) return;
    const id = d.id, from = top(), tap = ++taps, holder = "tap:" + tap;
    const still = () => top() === from && tap === taps;
    // The word may be on the card more than once (an example and a note): the copy tapped.
    const copies = () => root.querySelectorAll(`[data-act="away"][data-arg="${CSS.escape(word)}"]`);
    const copy = [...copies()].indexOf(el);
    const key = Lm.lookupKey(word, d.target);
    R.wordIndex(d, look => {
        const found = look?.resolve([word]).get(key);
        if (!still() || (look && !found)) return;
        R.holdDeck(id, holder, () => {
            const o = R.heldDeck(id);
            if (!o || !still()) return void R.releaseDeck(id, holder);
            R.heldLemmas(o, lem => {
                const keys = still() ? found ?? lem.resolve([word]).get(key) : null;
                // The card may have been drawn anew meanwhile: the word is found on it again.
                const at = el.isConnected ? el : copies()[copy];
                if (keys?.length === 1) go("detail", keys[0], null, id);
                else if (keys && at) {
                    showChoice(at, keys, o);
                    choiceHeld = [id, holder];
                    return;
                }
                R.releaseDeck(id, holder);
            });
        });
    });
}

// A word of the language of the deck learned on a card only looked at: looked up in the deck
// learned, its card opens as any of that deck, or its cards are offered under the word. The tap
// runs inside the look at the card (viewAs): the lookup and the choice wait till it is over.
function openLearned(word, el) {
    const d = Decks.learned(), from = top(), key = Lm.lookupKey(word, d.target);
    const still = () => top() === from && el.isConnected;
    const open = lem => {
        const keys = still() ? lem.resolve([word]).get(key) : null;
        if (keys?.length === 1) go("detail", keys[0], null, null);
        else if (keys) showChoice(el, keys, null, true);
    };
    queueMicrotask(() => {
        const lem = R.lemmaLookup(() => open(R.lemmaLookup()));
        if (lem) open(lem);
    });
}

function details(w) {
    let out = "";
    const links = linksOf(w);
    const word = tourWord(w, links);
    noteView.show(top(), Decks.current(), w.key);
    if (w.examples.length) {
        out += divider + sectionLabel(t("Примеры")) + '<div class="examples">' +
            w.examples.map((e, i) => exampleRow(e, links, w.pos === "phrase", "", word?.[0] === i ? word[1] : null, null, w.key)).join("") + "</div>";
    }
    if (w.syn.length || w.ant.length) {
        out += divider;
        const chips = (items, accs, cls) => `<div class="chips">${items.map((s, i) =>
            `<button class="wchip ${cls}" ${act("word", s)}>${wordLink(s, accs[i] ?? "", w.key)}</button>`).join("")}</div>`;
        if (w.syn.length) out += sectionLabel(t("Синонимы")) + chips(w.syn, w.synAcc, "syn");
        if (w.syn.length && w.ant.length) out += '<div class="gap"></div>';
        if (w.ant.length) out += sectionLabel(t("Антонимы")) + chips(w.ant, w.antAcc, "ant");
    }
    if (w.related.length) {
        out += divider + sectionLabel(t("Ещё по теме")) + '<div class="related">' + w.related.map(r => relatedRow(r, links, w.key)).join("") + "</div>";
    }
    const notes = [w.note, ...w.tips].filter(Boolean);
    if (notes.length) {
        out += `<div class="useful"><div class="useful-title">${t("Полезно знать")}</div>${notes.map(s =>
            `<div class="bullet"><span>•</span><span ${langAttr(Decks.current().native)}>${linkedText(s, false, links)}</span></div>`).join("")}</div>`;
    }
    return out;
}

// Only a voice of the device says the word of an imported card, else there is no speaker (speech.js).
const importedSpeaker = w => importedVoice(w)
    ? `<div class="gramrow"><button class="speak" ${act("sayimported", w.key)} aria-label="${t("Произнести")}">${icon("volume")}</button></div>` : "";

// typing: the field that asks for the hidden word, or the word built from tiles, in place of the
// button that shows it.
function wordBody(w, { slide = false, covered = slide, hideWord = false, typing = "" } = {}) {
    if (w.family) {
        const learned = w.learned, translation = w.translation;
        const word = hideWord ? typing || `<button class="hidden-word" ${act("reveal")}>${t("Показать слово")}</button>` : `<div class="headword" style="font-size:${w.cyr.trimEnd().endsWith("?") || w.cyr.trim().split(/\s+/).length >= 6 ? `calc(var(--word-size) * ${WORD_SIZE.phrase})` : "var(--word-size)"}" ${langAttr(learned)} data-head>${esc(w.cyr)}</div>`;
        const meaning = covered && !hideWord ? `<button class="cover" ${act("uncover")}>${t("Показать перевод")}</button>` : meanings(w,hideWord);
        const speaker = hideWord ? "" : importedSpeaker(w);
        return `<div data-imported-text ${hideWord ? "" : `data-speaks="${esc(w.key)}"`} dir="auto">` + word + speaker + `<div class="meanings-box" dir="auto" ${langAttr(translation)}>${meaning}</div>` +
            (hideWord || covered ? "" : (w.examples.length ? divider + sectionLabel(t("Примеры")) + '<div class="examples">' + w.examples.map(e => exampleRow(e,null,false,"",null,w)).join("") + "</div>" : "") + (w.note ? `<div class="useful"><div class="useful-title">${t("Полезно знать")}</div><div>${richHtml(w, listed(w.richNote), true)}</div></div>` : "")) + "</div>";
    }
    if (R.isArticle(w)) return articleBody(w);
    if (hideWord) return recallBody(w, typing);
    const sec = secondary(w.cyr);
    // Phrases are several words long and would wrap badly at the headword size.
    const size = w.pos === "phrase" ? `calc(var(--word-size) * ${WORD_SIZE.phrase})` : "var(--word-size)";
    return `
        ${sec !== null ? `<div class="secondary">${esc(sec)}</div>` : ""}
        ${withLegend(w) ? `<button class="headword" ${act("legend")} data-tour="card.headword" ${langAttr(Decks.current().target)} data-head style="font-size:${size}">${esc(headword(w))}</button>`
            : `<div class="headword" ${langAttr(Decks.current().target)} data-head style="font-size:${size}">${esc(headword(w))}</div>`}
        <div class="gramrow">
            <button class="speak" ${act("say", w.cyr)} aria-label="${t("Произнести")}">${icon("volume")}</button>
            <div><div class="gram">${gramLine(w, true)}</div>${w.forms ? `<div class="forms">${esc(primary(marked(D.formsWithAccents(w.forms, w.formsAcc))))}</div>` : ""}</div>
        </div>
        ${grammarLinks(w)}
        <div class="meanings-box"><div${covered ? " inert" : ""}>${meanings(w, false, linksOf(w))}</div>${covered ? `<button class="cover" ${act("uncover")}>${t("Показать перевод")}</button>` : ""}</div>
        ${details(w)}`;
}

// The translation side only: meanings and grammar, with a button that shows the word.
function recallBody(w, typing) {
    // The translations of the examples as a hint; the sentences themselves would give the word away.
    const hints = w.examples.length
        ? divider + sectionLabel(Decks.howToSay()) + `<div class="hints">${w.examples.map(e => `<div>«${esc(native(e.tr))}»</div>`).join("")}</div>`
        : "";
    return `
        ${typing || '<div class="hidden-word">· · ·</div>'}
        <div class="gram">${gramLine(w)}</div>
        ${meanings(w, true)}
        ${hints}
        ${typing ? "" : `<button class="reveal" ${act("reveal")}>${t("Показать слово")}</button>`}`;
}

// Comparisons ("compare") and short notes ("note") share the card but not the word layout.
function articleBody(w) {
    const compare = w.pos === "compare";
    const links = linksOf(w);
    const d = Decks.current();
    noteView.show(top(), d, w.key);
    // A comparison is titled by its meaning, else by the words it compares.
    const title = compare && !native(w.meanings[0] ?? "") ? `<div class="article-title" ${langAttr(d.target)} data-head>${esc(primary(w.cyr))}</div>`
        : `<div class="article-title" ${langAttr(d.native)} data-head>${nativeHtml(compare ? w.meanings[0] : w.cyr)}</div>`;
    let out = sectionLabel(compare ? t("Похожие слова") : t("Заметка")) + title;
    const text = w.note ? `<p class="article-text" ${langAttr(d.native)}>${linkedText(w.note, false, links)}</p>` : "";
    if (compare) {
        // The words compared are its headwords.
        out += '<div class="items">' + w.related.map(r => `
            <button class="item" ${act("word", r.word)}>${wordLink(r.word, r.acc, "", true)}<span ${langAttr(d.native)}>${nativeHtml(r.tr)}</span></button>`).join("") + "</div>";
        out += text;
    } else {
        out += text;
        if (w.related.length) {
            out += sectionLabel(t("Слова")) + '<div class="related">' + w.related.map(r => relatedRow(r, links)).join("") + "</div>";
        }
    }
    // The words in [ ] are those the article compares: links to their cards.
    if (w.examples.length) {
        out += divider + sectionLabel(t("Примеры")) + '<div class="examples">' + w.examples.map(e => exampleRow(e, links, true, "plain", null, null, w.key)).join("") + "</div>";
    }
    return out;
}

// --- Card screen (ui/Card.kt) ---

// What the user is asked to do with this card, shown above it.
function stageLabel(w) {
    if (R.isArticle(w)) return null;
    const p = R.shownProgress(w);
    const what = prefs.cardMode === 2 ? t("перевод") : t("слово");
    if (R.isDue(p)) return t("Проверка: вспомните %s", what);
    if (p.phase === R.RECALL) return t("Вспомните %s · «Знаю» %d из 3", what, p.streak);
    if (p.phase === R.LEARNED) return t("Выучено");
    if (p.state === DONT_KNOW || p.state === UNSURE) return t("Ещё раз: запомните слово");
    return t("Новое слово");
}

// --- Typing the word («С клавиатуры», typed-answer.js) ---

const learnedTag = w => w.learned ?? Decks.current().target;

const typeable = w => Typed.typeable(w.cyr, w.pos, learnedTag(w));

const typingField = (w, s) => `
    <div class="typing">
        <input data-input="typed" type="text" lang="${esc(learnedTag(w))}" dir="auto" autocomplete="off" autocorrect="off" autocapitalize="off" spellcheck="false"
            enterkeyhint="done" placeholder="${t("Напишите слово")}" aria-label="${t("Напишите слово")}" value="${esc(s.typed ?? "")}">
        <button class="reveal" ${act("check")}>${t("Проверить")}</button>
        <button class="link" ${act("giveup")}>${t("Не помню")}</button>
    </div>`;

function verdictText({ kind, hint, slips }) {
    if (hint === Tiles.TILE) return t("Почти: одна ошибка");
    if (slips > 1) return t("Ошибок: %d", slips);
    if (kind === Typed.RIGHT) return t("Верно");
    if (kind === Typed.LOOSE) return t("Верно, но пишется так:");
    if (kind === Typed.WRONG) return t("Неверно");
    return hint === Typed.SE ? t("Почти: посмотрите на возвратную частицу") : hint === Typed.ARTICLE ? t("Почти: посмотрите на артикль")
        : hint === Typed.MARKS ? t("Почти: посмотрите на буквы") : hint === Typed.PART ? t("Почти: это одно из слов карточки")
        : hint === Typed.SYNONYM ? t("Тоже верно, но на этой карточке другое слово") : t("Почти: похоже на опечатку");
}

// Above the word once it is checked: the verdict, and what was typed against the word.
function verdictBox(w, v) {
    if (v.kind === Typed.EMPTY) return "";
    const tags = { marked: "u", extra: "del", missing: "ins" };
    const letters = v.kind === Typed.RIGHT || !v.diff.length ? "" : `<div class="compared" lang="${esc(learnedTag(w))}" dir="auto">${v.diff.map(([type, text]) =>
        tags[type] ? `<${tags[type]}>${text === " " ? SPACE : esc(text)}</${tags[type]}>` : esc(text)).join("")}</div>`;
    return `<div class="verdict ${v.kind}"><b>${verdictText(v)}</b>${letters}${v.kind === Typed.NEAR ? `<div class="note">${t("Оцените сами: «Знаю» или «Не знаю»")}</div>` : ""}</div>`;
}

// The word is shown and the verdict answers for the user; a near miss waits for the buttons.
function checkTyped(typed) {
    const w = R.word(show.key);
    judge(w, Typed.check(typed, w.cyr, learnedTag(w), () => Typed.synonyms(w, R.words)));
}

// leaving: the card is left at once and does not wait for the answer to be saved.
function judge(w, verdict, leaving = false) {
    show.verdict = verdict;
    show.revealed = true;
    if (show.verdict.kind !== Typed.EMPTY) announce(`${verdictText(show.verdict)} ${w.cyr}`);
    schedule();
    const knows = Typed.knows(show.verdict.kind);
    if (knows !== null) answer(knows ? KNOWN : DONT_KNOW, false, leaving);
}

// --- The word from tiles («Буквами на экране», letter-tiles.js) ---

const FRESH_MS = 300, FLY_MS = 400, HELD_MS = 700;

// Some words of the deck, for the letters of a language without a table of its own.
let tilePool = { words: null, list: [] };

function poolOfTiles() {
    if (tilePool.words !== R.words) {
        const words = R.words.filter(typeable), step = Math.ceil(words.length / 300);
        tilePool = { words: R.words, list: words.filter((_, i) => i % step === 0).map(w => w.cyr) };
    }
    return tilePool.list;
}

const cardOfTiles = w => ({
    answer: w.cyr, lang: learnedTag(w), meanings: w.meanings, native: w.translation ?? Decks.current().native,
    latin: !w.family && Decks.current().target === "sr" && prefs.latinFirst,
    others: Typed.synonyms(w, R.words), pool: poolOfTiles(),
});

// Large letters and a small screen take fewer tiles and shorter pieces, not smaller buttons.
function startTiles(w, s) {
    const scale = Store.cardScale(prefs.wordSize);
    return Tiles.start({
        ...cardOfTiles(w),
        count: scale > 1.25 || innerHeight < 700 ? 6 : innerWidth < 480 ? 9 : 8, longest: scale > 1.25 ? 2 : scale > 1.1 ? 3 : 4,
    }, Tiles.seedOf(s.id));
}

// How the card on screen waits for its word (answer-ways.js), "" when it does not. The way and its
// letters stay with the showing of the card, so the way back from another screen finds them as
// they were. The settings may turn that way off meanwhile, or change the letters to another script.
function answerWay(w, s) {
    if (!s.recall || s.revealed) return "";
    const how = `${prefs.answerWays} ${prefs.latinFirst}`;
    if (s.how !== how) {
        const make = {
            [Ways.SNAKE]: () => startSnake(w, s),
            [Ways.TILES]: () => typeable(w) && startTiles(w, s),
            [Ways.TYPING]: () => typeable(w),
        };
        // Each is made only when the turn comes to it, and once.
        const made = s.script === prefs.latinFirst ? { [s.way]: s.board ?? s.tiles ?? true } : {};
        const game = way => (way in made ? made[way] : (made[way] = make[way]()));
        const [turn, way] = Ways.turn(Store.answersTurn(), s.id, prefs.answerWays, game);
        Store.keepAnswersTurn(turn);
        Object.assign(s, { how, way, script: prefs.latinFirst, held: "", board: way === Ways.SNAKE ? game(way) : null, tiles: way === Ways.TILES ? game(way) : null });
    }
    return s.way;
}

// The letters a voice may say alike are told apart.
const SOFT = /[ћђљњ]|ć|đ|lj|nj/g, HARD = /[чџ]|č|dž/g;

function tileName(text, tag) {
    const notes = tag.startsWith("sr") ? [...(text.match(SOFT) ?? []).map(l => t("мягкое %s", l)), ...(text.match(HARD) ?? []).map(l => t("твёрдое %s", l))]
        : tag.startsWith("ru") ? [text.includes("ь") ? t("мягкий знак") : "", text.includes("ъ") ? t("твёрдый знак") : ""].filter(Boolean) : [];
    return [text, ...notes].join(", ");
}

function tileButton(s, x, slot, tag, fresh = false) {
    if (!x) return `<span class="letter-tile gone" aria-hidden="true"></span>`;
    const tried = s.tiles.tried.includes(x.id), name = tileName(x.text, tag);
    return `<button class="letter-tile${fresh ? " fresh" : ""}${tried ? " tried" : ""}" ${act("tile", x.id)} data-key="${slot + 1}" lang="${esc(tag)}" dir="auto"
        aria-label="${esc(tried ? `${name}: ${t("не подходит")}` : name)}">${esc(x.text)}</button>`;
}

const builtText = s => `<span dir="auto">${esc(Tiles.built(s.tiles))}</span>${Tiles.done(s.tiles) ? "" : '<i class="slot" aria-hidden="true"></i>'}`;

const builtLine = (w, s) => `
    <div class="typing"><div class="built" data-built lang="${esc(learnedTag(w))}" dir="auto">${s.board ? drawnText(s.board) : builtText(s)}</div>
        <button class="link" ${act("giveup")}>${t("Не помню")}</button></div>`;

const tileRows = (w, s) => `<div class="letter-tiles" data-count="${s.tiles.tiles.length}" role="group" aria-label="${t("Соберите слово из букв")}">${
    s.tiles.tiles.map((x, i) => tileButton(s, x, i, learnedTag(w))).join("")}</div>`;

// Not the one in flight, which is a copy.
const tileEls = () => [...root.querySelectorAll(".letter-tiles .letter-tile")];

const calm = () => matchMedia("(prefers-reduced-motion: reduce)").matches;

// Only what a tap changed is drawn anew: the other tiles keep their places, and the focus stays.
function redrawTiles(s) {
    const tag = learnedTag(R.word(s.key)), line = root.querySelector("[data-built]");
    if (line) line.innerHTML = builtText(s);
    tileEls().forEach((el, i) => {
        const x = s.tiles.tiles[i], other = el.dataset.arg !== String(x?.id);
        if (!other && s.tiles.tried.includes(x.id) === el.classList.contains("tried")) return;
        const focused = el === document.activeElement;
        el.outerHTML = tileButton(s, x, i, tag, other);
        if (focused) tileEls()[i].focus();
    });
}

function flyTile(el) {
    const slot = root.querySelector(".built .slot");
    if (!el || !slot || calm()) return;
    const a = el.getBoundingClientRect(), b = slot.getBoundingClientRect();
    const copy = Object.assign(document.createElement("div"), { className: "letter-tile flying", textContent: el.textContent });
    copy.setAttribute("aria-hidden", "true");
    Object.assign(copy.style, { left: `${a.left}px`, top: `${a.top}px`, width: `${a.width}px`, height: `${a.height}px` });
    root.querySelector(".screen").append(copy);
    const by = `translate(${b.left + b.width / 2 - a.left - a.width / 2}px, ${b.top + b.height / 2 - a.top - a.height / 2}px) scale(.8)`;
    const over = () => copy.remove();
    // It fades only at the word, to be seen on its way.
    copy.animate([{ transform: "none", opacity: 1 }, { opacity: 1, offset: 0.8 }, { transform: by, opacity: 0.3 }], { duration: FLY_MS, easing: "ease-out" }).finished.then(over, over);
}

function tapTile(id) {
    const s = show, els = tileEls(), el = els.find(e => e.dataset.arg === String(id));
    if (!s?.tiles || s.revealed || !el) return;
    const columns = els.filter(e => e.offsetTop === els[0].offsetTop).length;
    const before = s.tiles, [after, how] = Tiles.tap(before, id, columns);
    if (!how) return;
    s.tiles = after;
    if (how !== "right") {
        redrawTiles(s);
        if (!calm()) tileEls().find(e => e.dataset.arg === String(id)).animate(
            [0, -6, 6, -4, 4, 0].map(x => ({ transform: `translateX(${x}px)` })), { duration: 300 });
        announce(t("Не подходит"));
        return;
    }
    const now = performance.now();
    s.fresh = new Map(after.tiles.filter(x => x && !before.tiles.includes(x)).map(x => [x.id, now + FRESH_MS]));
    flyTile(el);
    redrawTiles(s);
    if (!Tiles.done(after)) return void announce(Tiles.built(after));
    // The last tile lands before the card opens.
    setTimeout(() => show === s && openBuilt(), calm() ? 0 : FLY_MS);
}

// The letters of the card on screen if its word is put together and still seen before the card opens.
function builtLetters() {
    const letters = show && !show.revealed && (show.board?.snake ?? show.tiles);
    return letters && Tiles.done(letters) ? letters : null;
}

// Opens that card, and says whether it did.
function openBuilt() {
    const letters = builtLetters();
    if (letters) judge(R.word(show.key), Tiles.verdict(letters));
    return !!letters;
}

// A step from that card: its answer is kept and the step goes on. After a near miss the card opens
// and stays, as the user is to say whether the word was known. Says whether the card stays.
function leaveBuilt() {
    const letters = builtLetters();
    if (!letters) return false;
    const verdict = Tiles.verdict(letters);
    judge(R.word(show.key), verdict, true);
    stepped = { ...lastTap, at: performance.now() };
    return Typed.knows(verdict.kind) === null;
}

// The second tap of a double one, at the same place: after such a step it would pass a word nobody
// has seen, or answer the next question of an exercise.
const AGAIN_MS = 400, AGAIN_PX = 24;
let lastTap = { x: 0, y: 0 }, stepped = null;
const justStepped = () => !!stepped && performance.now() - stepped.at < AGAIN_MS;

window.addEventListener("click", ev => {
    const { clientX: x, clientY: y } = ev;
    if (justStepped() && Math.hypot(x - stepped.x, y - stepped.y) < AGAIN_PX) {
        ev.preventDefault();
        ev.stopPropagation();
    } else lastTap = { x, y };
}, true);

let heldTimer = 0;

// Letters of a keyboard take tiles too, and so do the digits: the tiles are numbered there. In a
// snake they draw the line.
function typeLetter(letter) {
    const b = board(), s = b ?? show, game = b ? Snake : Tiles, state = () => (b ? b.snake : s.tiles);
    const take = x => (b ? liftLine(b, x) : tapTile(x));
    clearTimeout(heldTimer);
    if (/^[1-9]$/.test(letter)) {
        s.held = "";
        const x = s.tiles?.tiles[letter - 1];
        if (x) tapTile(x.id);
        return;
    }
    const r = game.type(state(), s.held, letter);
    s.held = r.held;
    if (r.take !== null) take(r.take);
    if (r.again && !Tiles.done(state())) typeLetter(letter);
    else if (r.held) heldTimer = setTimeout(() => {
        if ((board() ?? show) !== s || s.revealed || !s.held) return;
        const found = game.typed(state(), s.held);
        s.held = "";
        if (found !== null) take(found);
    }, HELD_MS);
}

// --- The word drawn through a field of letters, letter-snake.js: «Змейкой из букв» of a card and
// «Змейка из букв» of the exercises ---

const LANDED_MS = 800, MISSED_MS = 600;

// A board is a field on the screen: snake, its state; stroke, the line under the finger; held, the
// letters typed; tag, the language; letter, how a letter is shown; done, what follows the whole word.

// Fewer rows on a small screen, in large letters and lying down.
const snakeRows = () => innerHeight <= 480 ? (innerHeight < 350 ? 3 : 4) : Store.cardScale(prefs.wordSize) > 1.25 || innerHeight < 700 ? 4 : 5;

// What no other way takes is a phrase here too: a card of an own deck does not say that it is one.
function startSnake(w, s) {
    const longest = Store.cardScale(prefs.wordSize) > 1.1 ? 2 : 3;
    const snake = Snake.start({ ...cardOfTiles(w), phrase: !typeable(w), rows: snakeRows(), longest }, Tiles.seedOf(s.id));
    return snake && cardBoard(w, s, snake);
}

const cardBoard = (w, s, snake) => ({ snake, stroke: null, held: "", tag: learnedTag(w), letter: text => text,
    // The whole line is seen before the card opens, also under another screen that opened since.
    done: () => setTimeout(() => show === s && openBuilt(), LANDED_MS) });

// The one that takes strokes now, if any.
function board() {
    const e = top();
    if (e.name === "card") return !e.report && show && !show.revealed && show.board || null;
    return e.name === "drill" && e.run && !e.run.answered && e.run.board || null;
}

const lineOf = b => b.stroke?.trail ?? b.snake.trail;

function drawnText(b) {
    const text = Snake.built(b.snake, lineOf(b));
    if (!lineOf(b).length) return `<span dir="auto">${esc(text)}</span><span class="draw-hint">${t("Проведите по буквам")}</span>`;
    return `<span dir="auto">${esc(text)}</span>${Snake.done(b.snake) ? "" : '<i class="slot" aria-hidden="true"></i>'}`;
}

const linePoints = b => lineOf(b).map(c => `${c % b.snake.cols + 0.5},${Math.floor(c / b.snake.cols) + 0.5}`).join(" ");

// A space has to be seen as one.
const SPACE = '<span class="open-box"> </span>';
const cellText = (b, text) => (text === " " ? SPACE : esc(b.letter(text)));

// One cell at a time is in the order of the Tab key; the arrows go to the others.
function snakeField(b, off = false) {
    const { cols, rows, cells, tried } = b.snake, line = lineOf(b), home = line.at(-1) ?? b.snake.first;
    return `<div class="letter-snake${cols > 3 && rows > 4 ? " tall" : ""}${Snake.done(b.snake) ? " done" : ""}" style="--cols:${cols};--rows:${rows}" role="group" aria-label="${t("Проведите по буквам слова")}">
        <svg viewBox="0 0 ${cols} ${rows}" aria-hidden="true"><polyline points="${linePoints(b)}"/></svg>${cells.map((text, i) =>
        `<button class="letter-tile${line.includes(i) ? " on" : ""}${tried.includes(i) ? " tried" : ""}${i === b.snake.first ? " start" : ""}${text.length > 2 ? " long" : ""}" ${act("cell", i)} tabindex="${i === home ? 0 : -1}"
            aria-pressed="${line.includes(i)}" lang="${esc(b.tag)}" dir="auto" aria-label="${esc(cellName(b, i))}"${off ? " disabled" : ""}>${cellText(b, text)}</button>`).join("")}</div>`;
}

const cellName = (b, i) => ({ " ": t("Пробел"), "-": t("Дефис") }[b.snake.cells[i]] ?? tileName(b.letter(b.snake.cells[i]), b.tag)) + (i === b.snake.first ? `, ${t("Начало слова")}` : "") + (b.snake.tried.includes(i) ? `: ${t("не подходит")}` : "");
const cellEls = () => [...root.querySelectorAll(".letter-snake .letter-tile")];

// The cells stay under the finger: only their looks follow the line.
function redrawSnake(b) {
    const field = root.querySelector(".letter-snake"), word = root.querySelector("[data-built]"), line = lineOf(b);
    if (!field) return;
    if (word) word.innerHTML = drawnText(b);
    field.classList.toggle("done", Snake.done(b.snake));
    field.querySelector("polyline").setAttribute("points", linePoints(b));
    const focused = field.contains(document.activeElement);
    cellEls().forEach((el, i) => {
        el.classList.toggle("on", line.includes(i));
        el.classList.toggle("tried", b.snake.tried.includes(i));
        el.setAttribute("aria-pressed", line.includes(i));
        el.setAttribute("aria-label", cellName(b, i));
        if (!focused) el.tabIndex = i === (line.at(-1) ?? b.snake.first) ? 0 : -1;
    });
}

// The line as the finger leaves it.
function liftLine(b, line) {
    const [after, how] = Snake.lift(b.snake, line);
    Object.assign(b, { snake: after, stroke: null });
    redrawSnake(b);
    if (how === "elsewhere") return void announce(cellName(b, b.snake.first));
    if (how !== "right") {
        cellEls().forEach((el, i) => {
            if (!line.trail.includes(i) || after.trail.includes(i)) return;
            el.classList.add("missed");
            const shake = calm() ? [{}, {}] : [0, -6, 6, -4, 4, 0, 0, 0].map(x => ({ transform: `translateX(${x}px)` }));
            const over = () => el.classList.remove("missed");
            el.animate(shake, { duration: MISSED_MS }).finished.then(over, over);
        });
        return void announce(t("Не подходит"));
    }
    if (!Snake.done(after)) return void announce(b.letter(Snake.built(after)));
    b.done(after);
}

// Where the finger is, in cells from the corner of the field.
function placeOf(ev, { snake }) {
    const box = root.querySelector(".letter-snake").getBoundingClientRect();
    return [(ev.clientX - box.left) / box.width * snake.cols, (ev.clientY - box.top) / box.height * snake.rows];
}

// Set by a turn of the card: the field of the next one takes the focus then, but not on the way
// back from another screen, where a keyboard would jump up unasked.
let turned = false;

// Fixed for one showing of a card: answering moves the word to its next stage, but the card on
// screen keeps the layout it was shown with. A later answer replaces the earlier one.
let show = null;

async function recordImpression(w) {
    const counted = await R.markShown(w);
    if (counted) T.count("cards");
    // They count the cards of the day.
    if (counted && top().name === "settings") schedule();
    return counted !== null;
}

function cardShow(w) {
    const id = w.key + "#" + prefs.cardCount;
    if (show?.id !== id) {
        const answered = R.answerOf(w);
        const p = R.shownProgress(w);
        show = {
            id, key: w.key, recall: R.asksRecall(w), stage: stageLabel(w), answered, revealed: answered !== null,
            covered: prefs.cardMode === 2 && !R.isArticle(w), mode: prefs.cardMode, latin: prefs.latinFirst,
        };
        if (w.family) show.impression = recordImpression(w);
        else if (R.markShown(w)) T.count("cards");
    } else if (show.mode !== prefs.cardMode) {
        // A card mode chosen in the settings applies to the card on screen as well.
        Object.assign(show, {
            mode: prefs.cardMode, recall: R.asksRecall(w), revealed: show.answered !== null,
            covered: prefs.cardMode === 2 && !R.isArticle(w),
        });
    }
    if (show.latin !== prefs.latinFirst) Object.assign(show, { latin: prefs.latinFirst, stage: stageLabel(w) });
    return show;
}

// The card of the card tour, shown as a new word in the mode «Обучение» whatever its progress
// and the mode: not counted as shown, not answered, and the user's card stays where it was.
const demoShow = w => ({ id: "demo-" + w.key, key: w.key, recall: false, stage: t("Новое слово"), answered: null, revealed: true, covered: false });

// The clock and the date in the user's language.
const formats = new Map();

function dateFormat(time) {
    const locale = Decks.locale(), key = locale + time;
    if (!formats.has(key)) {
        formats.set(key, new Intl.DateTimeFormat(locale, time ? { hour: "2-digit", minute: "2-digit" } : { weekday: "short", day: "numeric", month: "short" }));
    }
    return formats.get(key);
}

function deckChip(word) {
    const cats = R.categories();
    const first = Decks.sectionOnCard(cats,word?.sections ?? []);
    const title = first === undefined ? "—" : first.startsWith("L") ? categoryName(first).split(" ")[0] : categoryName(first);
    const more = cats.length > 1 ? `<span class="deck-more">+${cats.length - 1}</span>` : "";
    // Known words out of all words in the chosen sections, the marked ones included.
    let k = 0, t = 0;
    for (const w of R.words) {
        if (!cats.some(c => R.inCategory(w, c))) continue;
        t++;
        if (R.progress(w).state === KNOWN) k++;
    }
    return `<button class="deck" ${act("categories")} data-tour="card.deck"><span class="deck-title">${esc(title)}</span>${more}
        <span class="deck-count">${k}/${t}</span>${icon("expand_more")}</button>`;
}

function cardScreen() {
    const demo = Tour.demoWord();
    let w = demo ?? R.current();
    if (!w && !R.exhausted) {
        R.step(1);
        w = R.current();
    }
    const now = new Date();
    const head = `
        <header class="topbar">
            <div class="clock"><div class="time">${dateFormat(true).format(now)}</div><div class="date">${esc(dateFormat(false).format(now))}</div></div>
            <div class="bar">
                ${deckChip(demo ? null : w)}
                <div class="icons">
                    <button ${act("search")} aria-label="${t("Поиск")}" data-tour="card.search">${icon("search")}</button>
                    <button ${act("ref")} aria-label="${t("Грамматика")}" data-tour="card.reference">${icon("book")}</button>
                    <button ${act("settings")} aria-label="${t("Настройки")}" data-tour="card.settings">${icon("settings")}</button>
                </div>
            </div>
        </header>`;
    if (!w) {
        return head + `
            <div class="card-wrap"><div class="empty">
                <div class="empty-title">${t("Здесь пока пусто")}</div>
                <div class="empty-text">${t("В выбранных разделах не осталось слов")}</div>
                ${R.favSaved().length ? `<button class="primary" ${act("favback")}>${t("Вернуть прежние слова")}</button>` : ""}
                <button class="primary" ${act("categories")}>${t("Выбрать слова")}</button>
            </div></div>` + bottomNav();
    }
    const s = demo ? demoShow(w) : cardShow(w);
    const way = answerWay(w, s), letters = way === Ways.SNAKE || way === Ways.TILES, typing = letters || way === Ways.TYPING;
    // Once checked, the buttons are there whatever the setting: a near miss is graded by them.
    const verdict = s.revealed ? s.verdict : null;
    return head + `
        <div class="card-wrap">
            ${cardScroll(`card-${esc(s.id)}`, w, `
                ${s.stage ? `<div class="stage" data-tour="card.stage">${esc(s.stage)}</div>` : ""}
                ${verdict ? verdictBox(w, verdict) : ""}
                ${wordBody(w, { typing: letters ? builtLine(w, s) : typing ? typingField(w, s) : "", slide: !demo && prefs.cardMode === 2 && !R.isArticle(w), covered: s.covered, hideWord: s.recall && !s.revealed })}`,
                starButton(w))}
            ${learnedToast ? toast(learnedToast) : sentToast ? toast(sentToast) : ""}
        </div>
        ${Store.libraryWriteFailed ? toast(t("Не удалось сохранить изменения в колоде")) : unsaved() ? unsavedNotice() : Tour.holds() ? "" : statsNotice()}
        <div class="controls">
            ${way === Ways.SNAKE ? snakeField(s.board) : letters ? tileRows(w, s) : ""}
            ${(prefs.useMarks || verdict) && !typing ? marksRow(s.answered, R.isArticle(w)) : ""}
            ${bottomNav()}
        </div>
        ${reportDialog(top())}
        ${legendDialog(top())}`;
}

// Stays while the browser refuses to store the progress; a tap saves it to a file.
const unsavedNotice = () => `
    <button class="tip warn" ${act("rescueProgress")}><span>${t("Браузер не сохраняет прогресс: нет места или запись запрещена. Нажмите, чтобы сохранить его в файл.")}</span></button>`;

// --- Statistics notice and messages to the developer ---

const statsNotice = () => {
    if (!T.state.enabled || T.state.noticeClosed) return "";
    T.noticeShown();
    return `<div class="tip notice"><span>${t("Приложение раз в день отправляет анонимную статистику: сколько карточек показано, какие ") +
        t("разделы и настройки выбраны. Отключить: Настройки → Обратная связь → «Анонимная статистика».")}</span>
        <button ${act("closenotice")} aria-label="${t("Понятно")}">✕</button></div>`;
};

const wordProblems = () =>
    [["translation", t("Перевод")], ["stress", t("Ударение")], ["example", t("Пример")], ["forms", t("Род или формы")], ["other", t("Другое")]];
const articleProblems = () => [["text", t("Ошибка в тексте")], ["other", t("Другое")]];
const importedProblems = () => [["parse", t("Карточка разобрана с ошибкой")], ["translation", t("Перевод")], ["example", t("Пример")], ["other", t("Другое")]];

// In the corner of a card, the one being learned or one opened from anywhere.
function starButton(w) {
    const fav = R.starred(w);
    return `<button class="star ${fav ? "on" : ""}" ${act("fav", w.key)} data-long="favorites" aria-label="${t("Избранное")}" data-tour="card.star">${icon(fav ? "star" : "star_border")}</button>`;
}

// The text of a card. The star, the flag and the school button scroll with it; the flag and the
// school button come after the text, in the bottom corner of a short card and at the end of a
// long one.
const cardScroll = (id, w, body, star = "") => `<div class="card-scroll" data-scroll="${id}">
    <div class="card-body">${body}</div>${star}
    <div class="card-icons">
        <button class="flag schools" ${act("schools")} aria-label="${t("Куда пойти учиться")}">${icon("school")}</button>
        <button class="flag" ${act("report", w.key)} aria-label="${t("Сообщить об ошибке")}" data-tour="card.flag">${icon("flag")}</button>
    </div></div>`;

const emailField = (name, value) =>
    `<input type="email" inputmode="email" autocomplete="email" data-input="${name}" placeholder="${t("Почта для ответа, если нужен ответ")}" value="${esc(value)}">`;

// The message field with the count of its characters under it: the server takes no more.
// The picture is seldom needed, so it takes no line of its own until there is one: its icon sits on
// the line of the count.
const messageField = (name, value, rows, max, placeholder, extra, form, f) =>
    `<textarea data-input="${name}" rows="${rows}" maxlength="${max}" placeholder="${placeholder}" ${extra}>${esc(value)}</textarea>
        <div class="counter-row">${attachPicture(form, f)}
            <input type="file" accept="image/*" data-input="picture" data-form="${form}" hidden><div class="counter" data-counter="${name}">${counterText(value.length, max)}</div></div>`;

const counterText = (n, max) => `${n} / ${max}`;

const formError = f => (f.error ? `<div class="form-error">${esc(f.error)}</div>` : "");

// A picture to send along, such as a screenshot, kept as the JPEG that will go out. `form` names
// the form, "report" or "write".
const attachPicture = (form, f) => (f.busy ? `<span class="picture-note">${t("Готовлю картинку…")}</span>` : f.image ? ""
    : `<button class="attach" ${act("attach", form)} aria-label="${t("Приложить картинку")}" title="${t("Приложить картинку")}">${icon("add_photo")}</button>`);

const pictureField = (form, f) => (f.image && !f.busy || f.imageError ? `<div class="picture">${f.image && !f.busy
    ? `<div class="picture-row"><img class="picture-thumb" src="${f.image.url}" alt="${t("Картинка")}">
        <span class="picture-size">${t("%d КБ", Math.ceil(f.image.size / 1024))}</span>
        <button ${act("unattach", form)} aria-label="${t("Убрать картинку")}">${t("Убрать")}</button></div>
        <div class="picture-note">${t("Картинка уйдёт только разработчику, на почту.")}</div>` : ""}
    ${f.imageError ? `<div class="form-error">${t("Эту картинку не удалось открыть")}</div>` : ""}</div>` : "");

function reportDialog(e) {
    const r = e.report;
    if (!r) return "";
    const w = R.word(r.key);
    const problems = w.family ? importedProblems() : R.isArticle(w) ? articleProblems() : wordProblems();
    return `<div class="modal"><div class="dialog form">
        <div class="dialog-title">${t("Что не так с карточкой?")}</div>
        <div class="dialog-text">${esc(w.pos === "note" ? native(w.cyr) : primary(w.cyr))}</div>
        <div class="chips">${problems.map(([k, label]) => chip(label, r.problem === k, "problem", k)).join("")}</div>
        ${messageField("reporttext", r.text, 4, 2000, t("Что именно не так"), "", "report", r)}
        ${pictureField("report", r)}
        ${w.family ? importedParts(r) : ""}
        ${emailField("reportemail", r.email)}
        ${formError(r)}
        <div class="dialog-buttons"><button ${act("closeform")}>${t("Отмена")}</button>
            <button ${act("sendreport")} ${r.problem && !r.busy ? "" : "disabled"}>${t("Отправить")}</button></div>
    </div></div>`;
}

// What a report of an imported card sends along, prefilled, each part to edit or leave out.
function importedParts(r) {
    const s = r.imported;
    if (!s) return `<div class="picture-note">${t("Готовлю сведения о карточке…")}</div>`;
    const field = (name, label, value, max) =>
        `<label class="report-part">${esc(label)}<input type="text" data-input="${name}" maxlength="${max}" value="${esc(value)}"></label>`;
    const kb = Math.ceil(new TextEncoder().encode(s.raw).length / 1024);
    return `${field("reportdeck", t("Колода"), s.deck, 256)}${field("reportsource", t("Откуда колода"), s.source, 1024)}
        <label class="report-part">${t("Тип записи и поля")}<textarea data-input="reporttype" rows="2" maxlength="2000">${esc(s.type)}</textarea></label>
        ${s.raw ? `<div class="report-raw"><button role="checkbox" aria-checked="${s.rawOn}" ${act("reportraw")}>${s.rawOn ? "☑" : "☐"} ${t("Приложить исходную запись (%d КБ)", kb)}</button>
            <button aria-expanded="${s.rawOpen}" ${act("reportrawopen")}>${s.rawOpen ? t("Скрыть запись") : t("Показать запись")}</button>
            ${s.rawOpen ? `<pre class="packet raw-note">${esc(s.raw)}</pre>` : ""}</div>` : ""}
        <div class="picture-note" data-report-sent>${esc(reportSent(r))}</div>`;
}

// Says plainly what goes with the message: each part checked or not emptied, and what every
// message carries. The key of a card of a deck without ids is the start of its text.
function reportSent(r) {
    const s = r.imported;
    const parts = [r.image && (r.image.snapshot ? t("снимок карточки") : t("картинка")), s.deck.trim() && t("название колоды"),
        s.source.trim() && t("откуда колода"), s.type.trim() && t("тип записи и поля"), s.raw && s.rawOn && t("исходная запись"),
        s.key.startsWith("t:") ? t("слово карточки и начало её текста") : t("слово карточки и её ключ в колоде"),
        t("версия приложения, устройство и настройки")];
    return t("Вместе с сообщением уйдёт: %s.", parts.filter(Boolean).join(", "));
}

// The picture of an imported card a report starts with, drawn in the colours of the theme.
async function cardSnapshot(w) {
    const css = getComputedStyle(document.documentElement), color = k => css.getPropertyValue("--" + k).trim();
    const text = color("text"), secondary = color("secondary"), accent = color("accent");
    const small = s => [[s.toLocaleUpperCase(), { size: 14, weight: 600, color: secondary }]];
    const blocks = [{ runs: [[w.cyr, { size: 40, weight: 600, serif: true, color: color("word") }]], gap: 12 }];
    for (const [i, s] of w.senses.entries()) {
        if (s.label) blocks.push({ runs: small(s.label), gap: 2 });
        blocks.push({ runs: [[(w.senses.length > 1 ? i + 1 + ". " : "") + plainText(s.text), { size: 22, color: text }]], gap: s.note ? 0 : 6 });
        if (s.note) blocks.push({ runs: [[plainText(s.note), { size: 17, color: secondary }]], gap: 6 });
    }
    if (w.examples.length) blocks.push({ runs: small(t("Примеры")), gap: 4 });
    for (const e of w.examples) {
        blocks.push({ runs: markedParts(e.text).map(([part, marked]) => [part, { size: 21, serif: true, weight: marked ? 600 : 400, color: marked ? accent : text }]) });
        blocks.push({ runs: [[e.tr, { size: 17, color: secondary }]], gap: 10 });
    }
    if (w.note) blocks.push({ runs: [[t("Полезно знать") + ": " + w.note, { size: 17, color: text }]] });
    const { cardPicture } = await import("./picture.js");
    return cardPicture(blocks, color("card"));
}

// A cut that leaves no half of a surrogate pair: the server stores and posts the text as it is.
const cut = (s, n) => s.slice(0, n).replace(/[\ud800-\udbff]$/, "");

// Fills in a report of an imported card; sending waits for it.
async function prefillImported(w, r) {
    r.busy = true;
    try {
        // The library may be closed for a moment (a deck being reloaded): the form goes on without it.
        const [found, image] = await Promise.all([Promise.resolve().then(() => R.importedReport(w.key)).catch(() => null), cardSnapshot(w).catch(() => null)]);
        const note = found?.note;
        const fields = note ? (note.fields ?? []).map((label, i) => label && t(roleLabels[i]) + ": " + label).filter(Boolean).join(", ") : "";
        r.imported = { key: found?.key ?? w.key, deck: cut(found?.deck ?? "", 256), source: cut(found?.origin ?? "", 1024),
            type: cut([note?.type, fields].filter(Boolean).join(" · "), 2000), raw: note?.raw ?? "", rawOn: true, rawOpen: false };
        r.image ??= image;
    } finally {
        r.busy = false;
        schedule();
    }
}

// The report of an error from the last start, offered once.
let crashOffer = null;

const crashDialog = () => (crashOffer === null ? "" : `<div class="modal"><div class="dialog form">
        <div class="dialog-title">${t("В прошлый раз случилась ошибка")}</div>
        <div class="dialog-text">${t("В прошлый раз в приложении случилась ошибка. Отправить разработчику отчёт, чтобы он мог это исправить?")}
        ${t("В отчёте место в коде, где случилась ошибка, браузер, размер экрана и настройки приложения.")}
        ${t("Слова и прогресс не отправляются.")}</div>
        <div class="dialog-buttons"><button ${act("dropcrash")}>${t("Не отправлять")}</button><button ${act("sendcrash")}>${t("Отправить")}</button></div>
    </div></div>`);

// The news of an update, shown once after the report of an error, if any.
let news = [];

function newsDialog() {
    if (!news.length || crashOffer !== null) return "";
    const one = news.length === 1;
    return `<div class="modal"><div class="dialog form news">
        <div class="dialog-title">${esc(one ? t("Что нового в версии %s", news[0].version) : t("Что нового"))}</div>
        ${news.map(e => `${one ? "" : `<div class="news-version">${esc(t("Версия %s", e.version))}</div>`}
            <ul class="news-items">${e.items.map(i => `<li>${esc(t(i))}</li>`).join("")}</ul>`).join("")}
        <div class="dialog-buttons"><button ${act("closenews")}>${t("Понятно")}</button></div>
    </div></div>`;
}

function writeDialog(e) {
    const f = e.write;
    if (!f) return "";
    return `<div class="modal"><div class="dialog form">
        <div class="dialog-title">${t("Написать разработчику")}</div>
        <div class="dialog-text">${t("Идея, ошибка, вопрос — что угодно.")}</div>
        ${messageField("writetext", f.text, 6, 4000, t("Сообщение"), "autofocus", "write", f)}
        ${pictureField("write", f)}
        ${emailField("writeemail", f.email)}
        ${formError(f)}
        <div class="dialog-buttons"><button ${act("closeform")}>${t("Отмена")}</button><button ${act("sendwrite")} ${f.busy ? "disabled" : ""}>${t("Отправить")}</button></div>
    </div></div>`;
}

const GITHUB = "https://github.com/finist0/reci";

const linkRow = (title, summary, a, href) => `
    <a class="setting" href="${href}" target="_blank" rel="noopener" ${act(a)}>
        <span class="setting-main"><span class="setting-title">${esc(title)}</span><span class="setting-sub">${esc(summary)}</span></span>
        ${icon("arrow_forward", "faint")}
    </a>`;

function helpDialog(e) {
    if (!e.help) return "";
    return `<div class="modal"><div class="dialog form">
        <div class="dialog-title">${t("Помочь автору")}</div>
        <div class="dialog-text">${t("Приложение бесплатное. Вот чем можно помочь:")}</div>
        ${panel(linkRow(t("Оценить приложение"), t("В Google Play, для Android"), "rate", S.PLAY) + line +
            linkRow(t("Поставить звезду на GitHub"), t("Там лежит код приложения"), "star", GITHUB))}
        <div class="dialog-buttons"><button ${act("closeform")}>${t("Закрыть")}</button></div>
    </div></div>`;
}

function whatSentDialog(e) {
    if (!e.whatSent) return "";
    const last = T.state.last;
    return `<div class="modal"><div class="dialog form">
        <div class="dialog-title">${t("Анонимная статистика")}</div>
        <div class="dialog-text">${t("Раз в день уходит: случайный номер этой установки, платформа, версии приложения и системы, ") +
            t("язык, сколько карточек показано и ответов дано, сколько слов выучено, выбранные разделы ") +
            t("и настройки, какие экраны открывали.")} ${t("Если файла колоды из каталога по ссылке больше нет или он изменился, уходит и то, какая это колода, и код ошибки.")}<br><br>${t("Не уходит: слова и ответы по отдельным словам, имя, почта, точное местоположение. Адрес IP сервер не сохраняет.")}</div>
        <div class="setting-title">${esc(last ? t("Последний пакет, %s", last.day) : t("Пока ничего не отправлялось"))}</div>
        ${last ? `<pre class="packet">${esc(JSON.stringify(last, null, 1))}</pre>` : ""}
        <div class="ids">
            <div class="setting-sub">${t("Номер этой установки, для статистики")}</div>
            <code data-id="install">${esc(T.state.id)}</code>
            <div class="setting-sub">${t("Номер для сообщений разработчику")}</div>
            <code data-id="feedback">${esc(T.state.feedbackId)}</code>
        </div>
        <a class="policy" href="${T.privacyPage(Decks.lang())}" target="_blank" rel="noopener">${t("Политика конфиденциальности")}</a>
        <button class="forget-link" ${act("forgetask")}>${t("Удалить мои данные с сервера")}</button>
        <div class="dialog-buttons"><button ${act("closeform")}>${t("Закрыть")}</button></div>
    </div></div>${e.forget ? forgetDialog() : ""}`;
}

const forgetDialog = () => `<div class="modal"><div class="dialog form">
        <div class="dialog-title">${t("Удалить данные с сервера?")}</div>
        <div class="dialog-text">${t("С сервера разработчика удалятся статистика и сообщения, отправленные из этого браузера.")}
        ${t("Прогресс и настройки останутся.")}
        ${t("Приложение получит новые номера и дальше будет отправлять статистику уже с ними, если она включена.")}</div>
        <div class="dialog-buttons"><button ${act("forgetno")}>${t("Отмена")}</button><button ${act("forgetyes")}>${t("Удалить")}</button></div>
    </div></div>`;

const toast = text => `<div class="toast">${icon("check")}<span>${esc(text)}</span></div>`;

// render() rebuilds the screen, and a live region born with its text is not read out. Toasts and
// hints are told through this one, which outlives every render.
const announcer = Object.assign(document.createElement("div"), { className: "sr-only" });
announcer.setAttribute("aria-live", "polite");
announcer.dataset.announcer = "";
document.body.append(announcer);

function announce(text) {
    announcer.textContent = "";
    setTimeout(() => (announcer.textContent = text), 50);
}

// A long press on «Знаю» moves on at once, so a toast shows that it worked: the word learned, or
// the check passed.
let learnedToast = "";
let toastTimer = 0;

const learnedText = check => (check ? t("Проверка пройдена") : t("Слово отмечено выученным"));

function showLearnedToast(check) {
    learnedToast = learnedText(check);
    announce(learnedToast);
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
        learnedToast = "";
        schedule();
    }, 2500);
}

// What became of a message to the developer, shown for a few seconds on any screen.
let sentToast = "";
let sentTimer = 0;

function showSentToast(text) {
    sentToast = text;
    announce(text);
    clearTimeout(sentTimer);
    sentTimer = setTimeout(() => {
        sentToast = "";
        schedule();
    }, 3000);
    schedule();
}

const bottomNav = () => `
    <nav class="bottom">
        <button class="circle" ${act("prev")} aria-label="${t("Предыдущее слово")}">${icon("chevron_left")}</button>
        <button class="next" ${act("next")} aria-label="${t("Дальше")}"><span class="next-label">${t("Дальше")}</span> ${icon("arrow_forward")}</button>
    </nav>`;

// The help (tutorial.js), from assets/tutorial.json; none until it is in.
let tutorial = { help: [] };

// Where the app is: this deck and these settings. A page cannot tell whether a screen reader runs,
// so lines about a hold give the gesture, and the keys in a line of their own.
function tutorialContext() {
    const has = [];
    if (R.topics.length > 0) has.push("reference");
    if (R.words.some(w => w.pos === "phrase")) has.push("phrases");
    if (Lm.otherDeck(Decks.current(), Decks.all)) has.push("otherDeck");
    if (["sr", "ru"].includes(Decks.current().target)) has.push("forms");
    if (prefs.useMarks) has.push("marks");
    if (prefs.reviewKnown) has.push("review");
    // The link to the tour of the favourites, which has nothing to show without a starred card.
    if (R.words.some(R.starred)) has.push("favs");
    return { platform: "web", target: Decks.current().target, has };
}

// The screen the help shows a tour on: for the tour of a list, the list of the first level,
// which always has words with ticks.
function screenOf(tour) {
    switch (tour) {
        case Tours.CATEGORIES: return ["categories"];
        case Tours.LIST: return ["list", "L" + D.levels()[0][0]];
        case Tours.FAVOURITES: return ["list", "M:fav"];
        case Tours.SEARCH: return ["search"];
        case Tours.REFERENCE: return ["grammar"];
        case Tours.SETTINGS: return ["settings"];
        default: return null;
    }
}

// --- Settings → How to use ---

// Each question a card of its own, its answer under it, the cards in sections (Tut.page leaves
// out what is of another platform, another language learned, or something this deck or these
// settings lack). A section with a tour has «Показать на экране ›»: it opens the screen and
// starts its tour. "Show the tours again" at the top makes the tours wait again and goes to the
// card, where the first of them starts.
function helpScreen() {
    let n = 0;
    const sections = Tut.page(tutorial.help, tutorialContext()).map((s, k) => {
        const cards = s.cards.map(c => `<div class="help-card" role="group" aria-labelledby="help-q-${++n}">
            <h3 class="help-q" id="help-q-${n}">${esc(t(c.title))}</h3>${c.lines.map(l => `<p class="help-a">${esc(t(l))}</p>`).join("")}</div>`).join("");
        const title = esc(t(s.title));
        const show = s.show ? `<button class="help-show" ${act("showtour", s.show)} aria-label="${esc(`${t("Показать на экране")}: ${t(s.title)}`)}">${t("Показать на экране")} ›</button>` : "";
        return `<div class="help-head"><h2 class="group help-title" id="help-s-${k}">${title}</h2>${show}</div><div class="help-cards">${cards}</div>`;
    }).join("");
    return `<div class="screen-col">${header(t("Как пользоваться"))}
        <div class="scroll" data-scroll="howto">
            <div class="help-top">${panel(`<button class="help-action" ${act("showtours")}>${t("Показать туры заново")}</button>`)}</div>
            ${sections}
        </div></div>`;
}

// --- Categories (ui/Screens.kt CategoriesScreen) ---

function categoriesScreen(e) {
    e.sel ??= [...R.categories()];
    e.order ??= prefs.order;
    const sel = new Set(e.sel);
    const withKnown = sel.has("M:known");
    const total = R.words.filter(w => e.sel.some(c => R.inCategory(w, c)) && (withKnown || R.progress(w).state !== KNOWN)).length;
    const counts = R.counts();
    const count = id => counts.get(id)?.[0] ?? 0;
    const knownN = id => counts.get(id)?.[1] ?? 0;
    const dots = { "M:dontknow": "var(--red)", "M:known": "var(--known)", "M:fav": "var(--unsure)" };

    // The tour points at the first level, its list and the first section.
    const levels = D.levels().map(([lvl, name], i) => {
        const id = "L" + lvl, on = sel.has(id), n = count(id), k = knownN(id);
        return (i ? line : "") + `
            <div class="level" ${act("toggle", id)}>
                <span class="level-badge ${on ? "on" : ""}">${esc(name.split(" ")[0])}</span>
                <span class="level-main"><span class="level-name">${esc(name.split("· ")[1])}</span>
                    <span class="bar-track"><span class="bar-fill" style="width:${n ? (100 * k) / n : 0}%"></span></span>
                    <span class="level-count">${t("знаю %d из %d", k, n)}</span></span>
                <button class="round small" ${act("list", id)} aria-label="${t("Список слов")}"${i ? "" : ' data-tour="cats.levelList"'}>${icon("chevron_right")}</button>
                <span class="check ${on ? "on" : ""}"${i ? "" : ' data-tour="cats.levelCheck"'}>${on ? icon("check") : ""}</span>
            </div>`;
    }).join("");
    const flow = (items, attrs = "") => `<div class="flow"${attrs}>${items.join("")}</div>`;
    return `<div class="screen-col">${header(t("Что учим"))}
        <div class="scroll" data-scroll="cats">
            ${panel(navRow(t("Мои колоды"),null,"importdeck"))}
            ${Decks.current().words ? groupTitle(t("Уровни")) + panel(levels) : ""}
            ${groupTitle(t("Разделы"))}
            <div class="hint">${t("Удерживайте раздел, тему или отметку — откроется список слов")}</div>
            ${flow(D.sections().filter(([id]) => count(id) > 0).map(([id, name], i) => chip(`${name} · ${count(id)}`, sel.has(id), "toggle", id, { long: "list", tour: i || id.startsWith("S:") ? "" : "cats.section" })))}
            ${R.sectionFamilies().map(f => {
                const all = f.sections.every(s => sel.has(s.id)), expanded = e.openFamilies?.includes(f.id);
                return `<div class="deck-family">${chip(f.name+" · "+f.cards.length,all,"familyToggle",f.id)}
                    <button ${act("familyExpand",f.id)} aria-label="${t("Разделы")}" aria-expanded="${!!expanded}">${icon(expanded ? "expand_more" : "chevron_right")}</button>
                    ${expanded ? f.sections.map(s => `<button class="deck-section" data-long="list" role="switch" aria-checked="${sel.has(s.id)}" ${act("toggle",s.id)}>${sel.has(s.id) ? "☑" : "☐"} ${esc(s.name.replace(/^.*?::/,"").replaceAll("::"," › ").replace(/[_\s]+/g," ").trim())} · ${count(s.id)}</button>`).join("") : ""}</div>`;
            }).join("")}
            ${groupTitle(t("Мои отметки"))}
            ${flow(D.lists().map(([id, name]) => chip(`${name} · ${count(id)}`, sel.has(id), "toggle", id, { long: "list", dot: dots[id] })), ' data-tour="cats.marks"')}
            ${Decks.current().words ? groupTitle(t("Темы")) +
                flow(D.topics().filter(([c]) => count("T:" + c) > 0).map(([c, name]) => chip(`${name} · ${count("T:" + c)}`, sel.has("T:" + c), "toggle", "T:" + c, { long: "list" }))) : ""}
            ${groupTitle(t("Порядок"))}
            ${flow(D.orders().map((name, i) => chip(name, e.order === i, "order", i)))}
            <div class="spacer"></div>
        </div>
        <button class="primary wide ${sel.size ? "" : "off"}" ${act("learn")} data-tour="cats.learn">${esc(t("Учить %d %s", total, plural(total, "карточку", "карточки", "карточек")))}</button>
    </div>`;
}

// --- Search, detail and word lists ---

const { norm } = D;

// --- Search (SearchScreen in ui/Screens.kt) ---

// The search index of the deck learned, made once for its cards; null until made.
let searchIndex = null;
const searchIx = () => (searchIndex?.words === R.words && searchIndex?.topics === R.topics ? searchIndex.ix : null);

// The Ijekavian spellings the search knows, read by the first search and kept: null until then,
// a function of ijekavian.js after.
let ijekavian = null;
function readIjekavian() {
    ijekavian ??= fetch(R.ASSETS + "ijekavian.txt").then(r => (r.ok ? r.text() : Promise.reject())).then(text => {
        ijekavian = makeIjekavian(text);
    }).catch(() => {
        ijekavian = null;
    }).then(() => {
        // The search may have been left and opened again meanwhile: another screen.
        if (top().name === "search") searchAgain(top());
    });
}

// Makes the index once the search screen is drawn, not on the first letter typed, and then
// searches what was typed meanwhile.
function makeIndex(e) {
    readIjekavian();
    if (searchIx()) return;
    // The forms of our Serbian deck and a stemmer, whose file loads on demand, serve only the
    // cards of an imported deck.
    setTimeout(() => {
        const [d, words, topics] = [Decks.current(), R.words, R.topics];
        R.searchForms(d, words, async forms => {
            const stemmer = words.some(w => w.family) ? await SC.stemmer(d.target) : null;
            if (!searchIx()) searchIndex = { words, topics, ix: SC.index(d, words, topics, forms, stemmer) };
            searchAgain(e);
        });
    }, 0);
}

function searchAgain(e) {
    if (top() === e && (e.q ?? "").trim()) {
        runSearch(e);
        showResults(e);
    }
}

// The decks other than the one learned, held by id: { words, ix }, its cards and their search
// index, made once they are in. They are held while the search that looks in them is on the stack,
// those of any direction, so that a change of it loads none again; the deck of a card only looked
// at, while that card is: one the search found or a tap on a word of the user's language opened
// (openAway). Let go when the user leaves them, the index with them.
const held = new Map();

function holdDecks() {
    const want = new Set(stack.map(x => x.deck).filter(Boolean));
    if (stack.some(x => x.name === "search")) for (const d of SC.searchedDecks(Decks.searched(), "", Decks.all)) want.add(d.id);
    want.delete(Decks.learned().id);
    for (const id of [...held.keys()]) if (!want.has(id)) {
        R.releaseDeck(id, "search");
        held.delete(id);
    }
    for (const id of want) if (!held.has(id)) {
        held.set(id, {});
        R.holdDeck(id, "search", () => {
            const e = top();
            if (e.name === "search") searchAgain(e);
            else if (e.deck === id) schedule();
        });
    }
}

const heldIx = id => {
    const o = R.heldDeck(id);
    if (!o) return null;
    const h = held.get(id);
    if (h.words !== o.words) Object.assign(h, { words: o.words, ix: SC.index(o.deck, o.words, [], o.forms, o.stemmer) });
    return h.ix;
};

// The search as the user left it: the language of the query ("" for either), the types left out,
// whether the text is searched too.
function searchSettings() {
    const d = Decks.searched();
    return {
        learn: d.target,
        dir: SC.effectiveDir(prefs.searchDir, prefs.searchByMeaning, d.target, d.native),
        off: SC.offTypes(prefs.searchOff),
        inText: prefs.searchInText,
        ijekavian: typeof ijekavian === "function" ? ijekavian : null,
    };
}

// The rows a section shows before "More", and how many more each press shows.
const SECTION_ROWS = 50;
const MORE_ROWS = 100;

const TYPE_NAMES = { words: "Слова и выражения", compare: "Похожие слова", articles: "Статьи" };

// Runs the search of the screen: the headwords and, with «Перевод», the translations at once,
// the text after a pause and in slices, both its folding and the search in it, so that typing
// never waits for it. A newer query or setting makes an older run give up.
function runSearch(e) {
    const gen = (e.gen = (e.gen ?? 0) + 1);
    const settings = searchSettings();
    const q = (e.q ?? "").trim();
    // The decks the direction looks in, that of the pair searched first; one not learned comes in
    // when its cards do.
    const own = Decks.learned().id;
    const decks = SC.searchedDecks(Decks.searched(), settings.dir, Decks.all).map(d => d.id);
    const onItsWay = id => (id === own ? !searchIx() : R.loadingDeck(id));
    const all = onItsWay(decks[0]) ? [] : decks.map(id => (id === own ? searchIx() : heldIx(id))).filter(Boolean);
    // The hits found with the text stay when another deck or the Ijekavian spellings come in, until
    // those with them are found: the headwords alone would shorten the list for a while, and it
    // would lose its place.
    const asked = [Decks.searched().id, q, settings.dir, settings.off, settings.inText].join("|");
    if (!all.length || !e.sections || e.foundFor !== asked) {
        e.sections = q && all.length ? SC.run(all, { ...settings, skipText: true }, q) : [];
        e.foundFor = null;
    }
    // Nothing is told while an index, the cards of a deck or the text are still on their way: a
    // word of that deck would come after "nothing found".
    const waiting = () => decks.some(onItsWay) || ijekavian instanceof Promise;
    e.pending = !!q && (settings.inText && all.length > 0 || waiting());
    if (!q || !all.length || !settings.inText) return;
    let search = null;
    const step = () => {
        if (e.gen !== gen) return;
        if (!search) {
            if (!all.every(x => SC.prepareText(x, 12))) return void setTimeout(step, 0);
            search = SC.start(all, settings, q);
        }
        if (!search.step(12)) return void setTimeout(step, 0);
        e.sections = search.sections();
        e.foundFor = asked;
        e.pending = waiting();
        showResults(e);
    };
    setTimeout(step, 120);
}

function sectionTitle(s, many) {
    const type = t(TYPE_NAMES[s.type]);
    return many ? `${Decks.name(s.lang)} · ${type}` : type;
}

// A hit is "deck:key". A card of a deck not learned is drawn in its languages, with the
// direction of its deck after it, and opens for a look (act "other").
function hitRow(id) {
    const at = id.indexOf(":");
    const deck = id.slice(0, at), key = id.slice(at + 1);
    if (deck === Decks.current().id) return ownHitRow(key);
    const o = R.heldDeck(deck);
    if (!o) return "";
    const w = o.byKey.get(key);
    if (!w) return "";
    const tag = `<span class="row-deck">${arrows(esc(`${o.deck.target} → ${o.deck.native}`))}</span>`;
    return R.viewAs(o, () => ownHitRow(key, id, tag));
}

function ownHitRow(key, other = "", tag = "") {
    const d = Decks.current();
    const hit = `data-hit="${esc(other || `${d.id}:${key}`)}"`;
    const open = `${hit} ${other ? act("other", other) : act("detail", key)}`;
    if (key.startsWith("topic:")) {
        const tp = R.topic(key.slice(6));
        return tp ? `<button class="row" ${hit} ${act("ref", tp.id)}><span class="row-top"><span class="row-word" data-head>${topicHeading(tp.title)}</span></span>
            <span class="row-sub">${esc(topicTitle(tp.group))}</span></button>` : "";
    }
    const w = R.word(key);
    if (!w) return "";
    // What was typed is marked in the row as on the card it opens (markFound): the texts carry
    // their languages, a headword or a title is marked by any number of letters.
    if (w.pos === "compare" || w.pos === "note") {
        const title = w.pos === "compare" && w.meanings[0]
            ? `<span class="row-word" ${langAttr(d.native)} data-head>${nativeHtml(w.meanings[0])}</span>`
            : w.pos === "compare" ? `<span class="row-word" ${langAttr(d.target)} data-head>${esc(primary(w.cyr))}</span>`
            : `<span class="row-word" ${langAttr(d.native)} data-head>${nativeHtml(w.cyr)}</span>`;
        return `<button class="row" ${open}><span class="row-top">${title}${tag}</span></button>`;
    }
    return `<button class="row" ${open}>
        <span class="row-top"><span class="row-word" ${langAttr(d.target)} data-head>${esc(primary(w.cyr))}</span>
        ${tag}<span class="row-level">${esc(D.levelShort(w.level))}</span></span>
        <span class="row-sub" ${langAttr(d.native)}>${nativeHtml(w.meanings.join(" · "))}</span></button>`;
}

function searchResults(e) {
    const sections = e.sections ?? [];
    const many = new Set(sections.map(s => s.lang)).size > 1;
    e.more ??= {};
    return sections.map((s, i) => {
        const id = `${s.lang}:${s.type}`;
        const shown = SECTION_ROWS + (e.more[id] ?? 0);
        const rest = s.total - shown;
        return `<section class="hits" data-section="${id}" aria-labelledby="sec-${i}"><h2 class="group" id="sec-${i}">${esc(sectionTitle(s, many))} · ${s.total}</h2>
            ${s.hits.slice(0, shown).map(h => hitRow(h)).join("")}
            ${rest > 0 ? `<button class="more" ${act("more", id)}>${t("Ещё %d", rest)}</button>` : ""}</section>`;
    }).join("");
}

// How many were found, for a screen reader.
function liveText(e) {
    if (!(e.q ?? "").trim() || e.pending) return "";
    const n = (e.sections ?? []).reduce((a, s) => a + s.total, 0);
    return n ? t("Найдено: %d", n) : t("Ничего не найдено");
}

// A screen reader is told how many were found once typing has paused, not at each letter.
const LIVE_PAUSE = 800;
let liveTimer = 0;
function tellResults(e) {
    clearTimeout(liveTimer);
    const live = root.querySelector("[data-live]");
    if (live) live.textContent = "";
    liveTimer = setTimeout(() => {
        const now = root.querySelector("[data-live]");
        if (top() === e && now) now.textContent = liveText(e);
    }, LIVE_PAUSE);
}

// The rows from the first whole one in view, below the letters, and where they stand; none when the
// list is at its top.
function rowsInView(results, list) {
    if (list.scrollTop <= 0) return [];
    const letters = list.querySelector("[data-keys-wrap]");
    const edge = letters ? letters.getBoundingClientRect().bottom : list.getBoundingClientRect().top;
    return [...results.querySelectorAll("[data-hit]")]
        .map(row => ({ section: row.closest(".hits").dataset.section, hit: row.dataset.hit, y: row.getBoundingClientRect().top }))
        .filter(row => row.y >= edge - 1);
}

// Draws the results again, and nothing else, so the field keeps the focus and the keyboard. Hits of
// another deck come in between the others: the first row in view stays where it is, or the nearest
// one after it that is still there.
function showResults(e) {
    if (top() !== e) return;
    const results = root.querySelector("[data-results]"), list = results.closest("[data-scroll]");
    const place = row => (e.sections ?? []).find(s => `${s.lang}:${s.type}` === row.section)?.hits.indexOf(row.hit) ?? -1;
    const kept = rowsInView(results, list).find(row => place(row) >= 0);
    // Not under "More", if so many came in above it.
    if (kept) e.more[kept.section] = Math.max(e.more[kept.section] ?? 0, place(kept) + 1 - SECTION_ROWS);
    results.innerHTML = searchResults(e);
    markFound(e);
    const now = kept && results.querySelector(`[data-section="${kept.section}"] [data-hit="${CSS.escape(kept.hit)}"]`);
    if (now) list.scrollTop += now.getBoundingClientRect().top - kept.y;
    tellResults(e);
}

// A search field with a button that empties it, there only while the field has text. A label
// may hold no other control than its field, so the button stands beside it; the input is named by
// its hint, as a label of an icon alone gives it no name.
const searchField = (name, hint, q = "", cls = "", attrs = "") => `<div class="field ${cls}"><label>${icon("search")}<input data-input="${name}"
    type="search" autocomplete="off" ${attrs} placeholder="${esc(hint)}" aria-label="${esc(hint)}" value="${esc(q ?? "")}"></label>
    <button class="field-clear" ${act("clear", name)} aria-label="${t("Очистить")}" ${q ? "" : "hidden"}>${icon("clear")}</button></div>`;

// The alphabet of the search letters shown last (SC.keyAlphabet): a browser does not tell the
// language of its keyboard, so the last letter typed tells which of the two rows is of use, and
// an empty field keeps the row it had.
let keysAlphabet = "";

// Whether a finger types, on a keyboard that covers the screen.
const touchKeyboard = () => matchMedia("(pointer: coarse)").matches;
// Whether the search takes the focus, and with it the keyboard, unasked: not on a phone whose user
// put the keyboard away there.
const searchTakesFocus = () => prefs.searchIme || !touchKeyboard();

// The keyboard of a phone takes its height from the visual viewport, and nothing else tells that
// it went: on Android the field keeps the focus. The search remembers it put away while the field
// or nothing had the focus: a menu that has it took the keyboard down, not the user.
let bare = { width: 0, height: 0 }, keyboardUp = false;
function watchKeyboard() {
    const v = globalThis.visualViewport;
    if (!v || v.scale > 1.01 || !touchKeyboard()) return;
    if (v.width !== bare.width) {
        bare = { width: v.width, height: 0 };
        keyboardUp = false;
    }
    bare.height = Math.max(bare.height, v.height);
    const up = bare.height - v.height > 120;
    if (up === keyboardUp) return;
    keyboardUp = up;
    const el = document.activeElement;
    if (top()?.name !== "search" || !(el === document.body || el?.dataset.input === "search")) return;
    if (prefs.searchIme !== up) keepPref("searchIme", up);
}
// The first look, before any keyboard, tells the height without one.
watchKeyboard();
globalThis.visualViewport?.addEventListener("resize", watchKeyboard);
// Another app in front takes the keyboard down too.
document.addEventListener("visibilitychange", () => document.visibilityState === "hidden" && (keyboardUp = false));

const ROW_ALPHABET = { "ћирилица": "cyr", "latinica": "lat" };

function keyRows(rows, q) {
    keysAlphabet = SC.keyAlphabet("", q ?? "", keysAlphabet);
    // A single row is not one of two alphabets to choose from: it stays.
    const shown = rows.filter(([name]) => rows.length === 1 || !keysAlphabet || ROW_ALPHABET[name] === keysAlphabet);
    return `<div class="keys-card">${shown.map(([alphabet, letters]) => `<div class="letters" data-alphabet="${ROW_ALPHABET[alphabet] ?? ""}"><span class="alphabet">${alphabet}</span>${
        letters.map(l => `<button class="letter" ${act("letter", l)}>${l}</button>`).join("")}</div>`).join("")}</div>`;
}

// The rows follow the letters typed, and nothing else of the screen is drawn again: the row
// that stays keeps where it was scrolled to.
function showKeyRows(e) {
    const keys = root.querySelector("[data-keys]");
    const now = SC.keyAlphabet("", e.q ?? "", keysAlphabet);
    if (!keys || now === keysAlphabet || Decks.searchLetters().length === 1) return;
    const kept = now && keys.querySelector(`[data-alphabet="${now}"]`);
    if (kept) {
        keysAlphabet = now;
        for (const row of keys.querySelectorAll(".letters")) if (row !== kept) row.remove();
    } else {
        keys.innerHTML = keyRows(Decks.searchLetters(), e.q);
        for (const row of keys.querySelectorAll(".letters")) edges(row);
    }
}

const keysToggle = open => `<button class="round keys-toggle ${open ? "on" : ""}" ${act("keys")} aria-expanded="${open}" data-tour="search.keys"
    aria-label="${open ? t("Скрыть буквы") : t("Показать буквы")}">${icon("keyboard")}</button>`;

// The arrow of a direction is drawn, not typed: the ink of → and ⇄ of a font stands where the
// font puts it, in most a pixel or two above the middle of the small letters of the languages
// around it. A drawing set with vertical-align: middle has its middle at half the height of an
// x, within the one line of the chip's text. The character stays for the text of the chip,
// unseen.
const ARROW_PATHS = {
    "→": "M1 5H14.5M10.5 1.5L14.5 5L10.5 8.5",
    "⇄": "M1 2.5H14.5M11.5 0L14.5 2.5L11.5 5M15 7.5H1.5M4.5 5L1.5 7.5L4.5 10",
};
const arrows = html => html.replace(/[→⇄]/g, a => `<span class="arrow"><svg viewBox="0 0 16 10" aria-hidden="true"><path d="${ARROW_PATHS[a]}"/></svg><span class="sr-only">${a}</span></span>`);


// The pair of languages searched, a menu under a chip: the deck learned when none is picked. In
// the accent colour while another pair is searched than the one learned.
const pairName = d => `${Decks.name(d.target)} → ${Decks.name(d.native)}`;
const pairChip = d => choiceField("searchpair", { lead: ICONS.language }, el => {
    el.classList.add("pair-chip");
    el.classList.toggle("on", d.id !== Decks.learned().id);
});

function searchScreen(e) {
    const d = Decks.searched();
    const { dir, off, inText } = searchSettings();
    // The letters a keyboard lacks are of no use for a query in the native language.
    const rows = dir === d.native ? [] : Decks.searchLetters();
    makeIndex(e);
    if (e.sections === undefined) runSearch(e);
    // The count is told after a redraw by a chip too, once the screen is up.
    setTimeout(() => top() === e && tellResults(e), 0);
    const hint = dir === d.target ? Decks.wordHint() : dir === d.native ? Decks.meaningHint() : `${Decks.wordHint()} / ${Decks.meaningHint()}`;
    // One choice of three: a single stop for Tab, arrows move within (the keydown handler). The
    // label starts with the text shown, so a voice command names the chip as it reads.
    const dirChip = (value, text, label) => `<button class="chip ${dir === value ? "on" : ""}" role="radio" aria-checked="${dir === value}"
        tabindex="${dir === value ? 0 : -1}" aria-label="${esc(`${text}, ${label}`)}" ${act("dir", value)}><span>${arrows(esc(text))}</span></button>`;
    const kindChip = type => `<button class="chip ${off.includes(type) ? "" : "on"}" aria-pressed="${!off.includes(type)}" ${act("kind", type)}>${esc(t(TYPE_NAMES[type]))}</button>`;
    return `<div class="screen-col">
        <div class="searchbar">
            <button class="round" ${act("back")} aria-label="${t("Назад")}">${icon("back")}</button>
            ${searchField("search", hint, e.q, "", 'autocapitalize="off" spellcheck="false"' + (searchTakesFocus() ? " autofocus" : ""))}
        </div>
        <div class="search-tabs"><div class="flow tabs" role="radiogroup" aria-label="${t("Направление поиска")}" data-tour="search.dir" data-tour-label="${esc(`${d.target} ⇄ ${d.native}`)}" data-tour-bring="no">${
            dirChip("", `${d.target} ⇄ ${d.native}`, t("Оба направления"))}${
            dirChip(d.target, `${d.target} → ${d.native}`, `${Decks.name(d.target)} → ${Decks.name(d.native)}`)}${
            dirChip(d.native, `${d.native} → ${d.target}`, `${Decks.name(d.native)} → ${Decks.name(d.target)}`)}</div>${
            rows.length ? keysToggle(prefs.searchKeys) : ""}</div>
        <div class="flow tabs search-kinds" data-tour="search.types" data-tour-bring="no">${pairChip(d)}${SC.TYPES.map(kindChip).join("")}<button class="chip text-toggle ${inText ? "on" : ""}" aria-pressed="${inText}"
            aria-label="${t("Перевод: искать и в переводах, примерах и тексте статей")}" ${act("intext")}>${t("Перевод")}</button></div>
        <div class="sr-only" aria-live="polite" data-live></div>
        <div class="scroll" data-scroll="search">
            ${rows.length ? `<div class="keys-wrap ${prefs.searchKeys ? "open" : ""}" data-keys-wrap><div class="keys" data-keys>${keyRows(rows, e.q)}</div></div>` : ""}
            <div class="list" data-results>${searchResults(e)}</div>
        </div>
    </div>`;
}

function detailScreen(e) {
    const w = R.word(e.arg);
    if (!w) return `<div class="screen-col">${header("")}</div>`;
    // A card of another deck is only looked at: it has no answers there, and no star.
    if (e.deck) {
        return `<div class="screen-col">${header("", arrows(esc(`${Decks.current().target} → ${Decks.current().native}`)))}
        <div class="card-wrap detail">${cardScroll("detail", w, wordBody(w))}${sentToast ? toast(sentToast) : ""}</div>
        ${reportDialog(e)}
        ${legendDialog(e)}
    </div>`;
    }
    e.answered ??= R.answerOf(w);
    return `<div class="screen-col">${header("")}
        <div class="card-wrap detail">${cardScroll("detail", w, wordBody(w), starButton(w))}
            ${e.learned ? toast(learnedText(R.isDue(R.shownProgress(w)))) : sentToast ? toast(sentToast) : ""}</div>
        ${marksRow(e.answered, R.isArticle(w))}
        ${reportDialog(e)}
        ${legendDialog(e)}
    </div>`;
}

// The tick of a word in a list, green when it is learnt and grey otherwise: a tap learns the
// word, or sends a learnt one back to be recalled. A screen reader comes to the ticks one after
// another: each names its word.
function learnedTick(w, title, tour = false) {
    const on = R.progress(w).state === KNOWN;
    return `<button class="row-tick ${on ? "on" : ""}" role="checkbox" aria-checked="${on}" ${act("tick", w.key)}${tour ? ' data-tour="list.tick"' : ""}
        aria-label="${esc(t("Выучено: %s", title))}">${icon("check")}</button>`;
}

// The dot of «Не знаю» of a word in a list, yellow for an answer of the removed «Почти»: it stays
// before the tick and tells which words were not known.
const tickDot = state => (state === DONT_KNOW || state === UNSURE
    ? `<span class="dot" style="background:var(${state === UNSURE ? "--unsure" : "--red"})"></span>` : "");

// The cards of a list on the screen: those its search leaves.
function listWords(e) {
    const q = norm((e.q ?? "").trim());
    // The words in a list of marks (starred, «Знаю», «Не знаю») when it opened keep their rows
    // until it is opened again, whatever unstars or unticks them meanwhile, so a slip of the
    // finger is undone in place.
    if (e.arg.startsWith("M:")) e.opened ??= new Set(R.words.filter(w => R.inCategory(w, e.arg)).map(w => w.key));
    const all = R.words.filter(w => R.inCategory(w, e.arg) || e.opened?.has(w.key));
    return !q ? all : all.filter(w => norm(w.cyr).includes(q) || D.toLatin(norm(w.cyr)).includes(q) ||
        w.meanings.some(m => norm(m).includes(q) || D.toLatin(norm(m)).includes(q)));
}

function listResults(e) {
    const shown = listWords(e);
    // The tour points at the tick of the first word and the star of the first row.
    const tick = shown.find(w => !R.isArticle(w))?.key;
    return shown.map((w, i) => {
        const title = w.pos === "compare" ? (native(w.meanings[0] ?? "") || primary(w.cyr)) : headword(w);
        const state = R.progress(w).state;
        // An article has no mark: for it «learnt» means «Не показывать», and a tick would read as a
        // word learnt.
        const article = R.isArticle(w);
        const row = `
        <button class="row" ${act("detail", w.key)}>
            <span class="row-top"><span class="row-word">${esc(title)}</span>${article ? "" : tickDot(state)}</span>
            ${!article ? `<span class="row-sub">${esc(w.family ? w.meanings.join(" · ") : native(w.meanings.join(" · ")))}</span>` : ""}
        </button>`;
        const fav = R.starred(w);
        const star = e.arg !== "M:fav" ? "" : `<button class="row-star ${fav ? "on" : ""}" ${act("rowfav", w.key)} aria-pressed="${fav}" aria-label="${esc(t("Избранное: %s", title))}"${i ? "" : ' data-tour="fav.star"'}>${icon(fav ? "star" : "star_border")}</button>`;
        if (article && !star) return row;
        return `<div class="mark-row ${star ? "fav-row" : ""}">${row}${article ? "" : learnedTick(w, title, w.key === tick)}${star}</div>`;
    }).join("") + (e.arg === "M:fav" && shown.some(R.starred) ? `<button class="clear-fav" ${act("clearfav")}>${t("Очистить")}</button>` : "");
}

function listScreen(e) {
    const n = R.words.filter(w => R.inCategory(w, e.arg)).length;
    return `<div class="screen-col">${header(`${categoryName(e.arg)} · ${n}`)}
        ${searchField("list", t("найти в списке"), e.q, "inset")}
        <div class="scroll list" data-scroll="list" data-results>${listResults(e)}</div>
        ${e.arg === "M:fav" ? learnFavButton(n) : ""}
        ${e.confirm ? clearFavDialog(e.confirm.length) : ""}
    </div>`;
}

const clearFavDialog = n => `<div class="modal"><div class="dialog">
    <div class="dialog-title">${t("Убрать из избранного %d %s?", n, plural(n, "карточку", "карточки", "карточек"))}</div>
    <div class="dialog-text">${t("Прогресс останется.")}</div>
    <div class="dialog-buttons"><button ${act("cancel")}>${t("Отмена")}</button><button ${act("doclearfav")}>${t("Очистить")}</button></div>
</div></div>`;

// While the favourites alone are learned, the button is the way back to the sections before them,
// even with no favourite left. Chosen by hand they replaced nothing that was kept.
function learnFavButton(n) {
    const [action,title] = R.favSaved().length ? ["favback",t("Вернуть прежние слова")]
        : R.learnsFavOnly() ? ["categories",t("Выбрать слова")] : ["learnfav",t("Учить только их")];
    return n || action === "favback" ? `<button class="primary wide learn-fav" ${act(action)} data-tour="fav.learn">${title}</button>` : "";
}

// --- Grammar (ui/GrammarScreens.kt) ---

function grammarResults(e) {
    if (!e.tab) {
        // A group's topics are not contiguous in the file, so group them before listing.
        const groups = new Map();
        for (const tp of R.topics) {
            if (!groups.has(tp.group)) groups.set(tp.group, []);
            groups.get(tp.group).push(tp);
        }
        return [...groups].map(([g, ts]) => groupTitle(topicTitle(g)) +
            ts.map(tp => `<button class="tile" ${act("ref", tp.id)}>${esc(topicTitle(tp.title))}</button>`).join("")).join("");
    }
    const q = norm((e.q ?? "").trim());
    return R.words.filter(w => w.pos === REFERENCE_CARDS[e.tab - 1]).filter(w => !q || norm(w.cyr).includes(q) ||
        D.toLatin(norm(w.cyr)).includes(q) || w.meanings.some(m => norm(m).includes(q)) || w.related.some(r => r.word.includes(q)))
        // Of the reference cards only a phrase is learnt: it has a tick, while a comparison or a note
        // has no mark, as for it «learnt» means «Не показывать».
        .map(w => w.pos !== "phrase" ? `<button class="tile" ${act("detail", w.key)}><span>${tileText(w)}</span></button>`
            : `<div class="tile-row"><button class="tile" ${act("detail", w.key)}><span>${tileText(w)}</span>${tickDot(R.progress(w).state)}</button>${
                learnedTick(w, primary(w.cyr))}</div>`).join("");
}

// Comparisons, notes and phrases are cards in the dictionary; the reference lists them for
// browsing, a tab each after the grammar.
const REFERENCE_CARDS = ["compare", "note", "phrase"];

function tileText(w) {
    if (w.pos === "compare") return esc(native(w.meanings[0] ?? "") || primary(w.cyr));
    if (w.pos === "phrase") return `${esc(primary(w.cyr))}<span class="tile-sub">${esc(native(w.meanings[0] ?? ""))}</span>`;
    return esc(native(w.cyr));
}

function grammarScreen(e) {
    // A deck without a reference has the comparisons and the notes only, and so has one whose
    // reference did not load (offline before it was cached): no empty tab.
    const withGrammar = R.topics.length > 0;
    if (e.tab === undefined || (e.tab === 0 && !withGrammar)) e.tab = withGrammar ? 0 : 1;
    const n = REFERENCE_CARDS.map(pos => R.words.filter(w => w.pos === pos).length);
    const names = [t("Похожие"), t("Заметки"), t("Выражения")];
    // A deck may have no phrases: no empty tab for them.
    const tabs = [withGrammar ? chip(t("Грамматика"), e.tab === 0, "tab", 0) : "",
        ...names.map((name, i) => (i < 2 || n[i] ? chip(`${name} · ${n[i]}`, e.tab === i + 1, "tab", i + 1) : ""))];
    return `<div class="screen-col">${header(t("Справочник"))}
        <div class="flow tabs" data-tour="ref.tabs" data-tour-bring="no">${tabs.join("")}</div>
        ${e.tab ? searchField("grammar", t("найти по слову или названию"), e.q, "inset") : ""}
        <div class="scroll tiles" data-scroll="grammar-${e.tab}" data-results>${grammarResults(e)}</div>
    </div>`;
}

function block(b, keep) {
    const text = s => grammarText(s, keep);
    switch (b.type) {
        case "p": return `<p class="g-p">${text(b.text)}</p>`;
        case "tip": return `<p class="g-tip">${text(b.text)}</p>`;
        case "list": return `<div class="g-list">${b.items.map(it => `<div class="bullet"><span>•</span><span>${text(it)}</span></div>`).join("")}</div>`;
        case "ex": {
            // The language learned first, highlighted, then the deck's own; read out as written.
            const [first, second] = G.exLines(b, ...reading(), keep);
            return `<button class="g-ex" ${act("say", G.say(b, Decks.current().target))}><span class="sr-text" ${langAttr(Decks.current().target)}>${highlighted(first)}</span>${second ? `<span class="ru">${esc(second)}</span>` : ""}</button>`;
        }
        case "table": return `<div class="g-table"><table><thead><tr>${b.head.map(h => `<th>${text(h)}</th>`).join("")}</tr></thead>
            <tbody>${b.rows.map(r => `<tr>${r.map(c => `<td>${text(c)}</td>`).join("")}</tr>`).join("")}</tbody></table></div>`;
        default: return "";
    }
}

// --- Forms of a noun (ui/FormsScreen.kt) ---

const CASE_NAMES = { nom: "именительный", gen: "родительный", dat: "дательный", acc: "винительный",
    voc: "звательный", ins: "творительный", loc: "местный", prep: "предложный" };

// What makes an irregular word irregular: its special cell, as "мн. ч. браћа" or "винительный
// кћер".
function specialOf(p) {
    if (!p.special) return "";
    const [c, num] = p.special.split(".");
    const label = c === "nom" && num === "pl" ? t("мн. ч.") : t(CASE_NAMES[c]) + (num === "pl" ? " " + t("мн. ч.") : "");
    return `: ${esc(label)} <span class="sr-text">${esc(primary(p[num][c].join(" / ")))}</span>`;
}

// The table names a case short; a tap on the name opens its full name, its question in Serbian
// and in the user's language and the article on the cases. A screen reader hears the full name.
const CASE_SHORT = { nom: "им.", gen: "род.", dat: "дат.", acc: "вин.", voc: "зв.", ins: "твор.", loc: "местн.", prep: "предл." };
const CASE_TITLES = { nom: "Именительный падеж", gen: "Родительный падеж", dat: "Дательный падеж", acc: "Винительный падеж",
    voc: "Звательный падеж", ins: "Творительный падеж", loc: "Местный падеж" };
// The question of the table in Russian, which ui.json gives in the other languages; the vocative
// asks none and says what it is for.
const CASE_QUESTIONS = { "ко? шта?": "кто? что?", "кога? чега?": "кого? чего?", "коме? чему?": "кому? чему?",
    "кога? шта?": "кого? что?", "чиме?": "чем?", "с ким?": "с кем?", "о коме? о чему?": "о ком? о чём?" };
const CASE_TOPIC = "cases";

// The questions line of a case: the Serbian one, then the user's, once where they are the same
// (a Serbian interface).
function caseQuestions(q) {
    if (!q) return `<span>${esc(t("обращение"))}</span>`;
    const own = CASE_QUESTIONS[q] ? t(CASE_QUESTIONS[q]) : "";
    const sr = `<span ${langAttr("sr")}>${esc(primary(q))}</span>`;
    return own && own !== q ? `${sr} — <span>${esc(own)}</span>` : sr;
}

function casePopup(r) {
    const title = t(CASE_TITLES[r.case]);
    return `<div class="case-pop" role="dialog" aria-label="${esc(title)}" data-case-pop="${r.case}">
        <b class="case-title">${esc(title)}</b>
        <div class="case-qs">${caseQuestions(r.question)}</div>
        ${R.topic(CASE_TOPIC) ? `<button class="link case-link" ${act("caseref", CASE_TOPIC)}>§ ${esc(topicTitle(R.topic(CASE_TOPIC).title))}</button>` : ""}
    </div>`;
}

// The name of a case in the table: short, the full one for a screen reader; the popup of the
// case open follows it.
function caseHead(r, open, first) {
    return `<th><button class="case-name" ${act("case", r.case)} aria-label="${esc(t(CASE_NAMES[r.case]))}" aria-expanded="${open}"
        aria-haspopup="dialog"${first ? ' data-tour="forms.case"' : ""}>${esc(t(CASE_SHORT[r.case]))}</button>${open ? casePopup(r) : ""}</th>`;
}

function formsScreen(e) {
    const w = R.word(e.arg);
    const a = w && R.adjFormsOf(w);
    if (a) return adjScreen(w, a);
    const v = w && R.verbFormsOf(w);
    if (v) return verbScreen(w, v);
    const stored = w && R.storedOf(w);
    if (stored) return storedScreen(w, storedBody(w, stored));
    const p = w && R.formsOf(w);
    if (!p) return w && R.hasTable(w) ? storedScreen(w, waitForTable(w)) : `<div class="screen-col">${header("")}</div>`;
    const rows = R.formsTable(p);
    if (!rows.some(r => r.case === e.caseOpen)) e.caseOpen = null;
    const plural = p.pluralCollective ? `${t("мн. ч.")} (${t("собир.")})` : t("мн. ч.");
    const cols = [p.sg ? t("ед. ч.") : null, p.pl ? plural : null].filter(Boolean);
    // The noun stands out on a line of its own, each of its variants unbroken (fitForms); the
    // word before it and нов, small above it, are there to show the case and the agreement.
    const ctx = x => [x.before, x.adj].filter(Boolean).join(" ");
    const cell = x => `<td class="sr-text noun-cell">${x ? (ctx(x) ? `<span class="form-ctx">${esc(primary(ctx(x)))}</span> ` : "")
        + `<b class="form-noun">${unbroken(x.noun)}</b>` : ""}</td>`;
    const c = p.count;
    const special = p.irregular ? `<span class="special">${esc(t("особое склонение"))}${specialOf(p)}</span>` : "";
    const links = R.formsLinksFor(w);
    return `<div class="screen-col forms-screen">${header(primary(w.cyr))}
        <div class="scroll" data-scroll="forms">
            <div class="gram">${gramLine(w)}${special}</div>
            <div class="g-table forms-table"><table>
                <thead><tr><th></th>${cols.map(h => `<th>${esc(h)}</th>`).join("")}</tr></thead>
                <tbody>${rows.map((r, i) => `<tr data-case="${r.case}"${e.caseOpen === r.case ? ' class="case-on"' : ""}>${caseHead(r, e.caseOpen === r.case, i === 0)}${p.sg ? cell(r.sg) : ""}${p.pl ? cell(r.pl) : ""}</tr>`).join("")}</tbody>
            </table></div>
            ${c ? `${sectionLabel(t("Счёт"))}<div class="count">
                <div><b>1</b> ${esc(primary(c.one))}</div>
                <div><b>${c.collective ? "2 / 3 / 4" : "2–4"}</b> ${esc(primary(c.collective ? `двојица / тројица / четворица ${c.few}` : c.few))}</div>
                <div><b>5+</b> ${esc(primary(c.many))}</div></div>` : ""}
            ${links.length ? `<div class="links">${links.map(topicLink).join("")}</div>` : ""}
        </div>
    </div>`;
}

// Forms joined by " / ", each unbroken: a line breaks between them only.
const unbroken = forms => forms.split(" / ").map(f => `<span class="nw">${esc(primary(marked(f)))}</span>`).join(" / ");

// A form longer than its column, such as градовима on a small phone, makes the forms of the
// table smaller, all alike, rather than break; one too long even then (пољопривредницима at
// 320 px) breaks where it must.
const FORM_MIN_PX = 12;
function fitForms() {
    for (const table of root.querySelectorAll(".forms-table")) {
        table.style.removeProperty("--form-size");
        table.classList.remove("squeeze");
        const over = () => [...table.querySelectorAll("td")].some(td => {
            const cs = getComputedStyle(td);
            const room = td.clientWidth - parseFloat(cs.paddingLeft) - parseFloat(cs.paddingRight);
            return [...td.querySelectorAll(".nw")].some(e => e.getBoundingClientRect().width > room + 0.5);
        });
        const form = table.querySelector(".nw");
        let size = form ? parseFloat(getComputedStyle(form).fontSize) : 0;
        while (over() && size > FORM_MIN_PX) table.style.setProperty("--form-size", `${--size}px`);
        if (over()) table.classList.add("squeeze");
    }
}

// Opens the popup of a case, or closes it (null). Drawn again, the screen keeps the focus on the
// case (`focus`, the case that had it) and brings the whole popup into view.
function caseOpen(c, focus, at = c) {
    top().caseOpen = c;
    schedule();
    queueMicrotask(() => {
        if (focus) root.querySelector(`.case-name[data-arg="${at}"]`)?.focus({ preventScroll: true });
        root.querySelector(".case-pop")?.scrollIntoView({ block: "nearest" });
    });
}

// A topic of the reference under a part of the table, where the deck's reference has it.
const tableLink = id => (id && R.topic(id) ? `<div class="links">${topicLink(id)}</div>` : "");

// --- Forms of an adjective and a verb (ui/FormsScreen.kt) ---

const GENDER_NAMES = { m: "м. р.", n: "ср. р.", f: "ж. р." };
const variants = forms => forms.join(" / ");

// One number of an adjective: the names of the cases of a row on a line of their own, so the forms
// below them have the width of the table; a cell spans the genders that share it.
function adjNumber(title, rows, nouns) {
    const body = rows.map(r => {
        const cells = r.cells.map(c => {
            const label = c.genders.map(g => t(GENDER_NAMES[g])).join(", ");
            const own = esc(primary(variants(c.forms)));
            const inner = c.living
                ? `${own} <span class="form-ctx">(${esc(primary(nouns[0]))})</span><br>${esc(primary(variants(c.living)))} <span class="form-ctx">(${esc(primary(nouns[1]))})</span>`
                : own;
            return `<td class="sr-text" colspan="${c.genders.length}" aria-label="${esc(label)}: ${inner.replace(/<br>/g, ", ").replace(/<[^>]*>/g, "")}">${inner}</td>`;
        }).join("");
        return `<tr class="case-row"><th colspan="3">${esc(r.cases.map(c => t(CASE_NAMES[c])).join(" · "))}</th></tr>
            <tr data-cases="${r.cases.join(" ")}">${cells}</tr>`;
    }).join("");
    return `${sectionLabel(title)}<div class="g-table forms-table adj-table"><table>
        <thead><tr>${["m", "n", "f"].map(g => `<th>${esc(t(GENDER_NAMES[g]))}</th>`).join("")}</tr></thead>
        <tbody>${body}</tbody></table></div>`;
}

// The forms of an adjective: its two aspects, the cases of each number with the forms that repeat
// shown once, the agreement with a noun of each gender, the comparison and the adverb, each part
// with the topic of the reference that explains it.
function adjScreen(w, a) {
    const tb = R.adjTableOf(a);
    const nouns = [tb.agree.sg[0][1], tb.living];
    const aspect = (form, example, name) => `<div class="aspect-line"><b class="sr-text">${esc(primary(form))}</b>
        <span class="form-ctx sr-text">${esc(primary(example))}</span> <span class="aspect-name">${esc(t(name))}</span></div>`;
    const agree = pairs => `<div class="agree sr-text">${pairs.map(([adj, noun]) => `<span><b>${esc(primary(adj))}</b> ${esc(primary(noun))}</span>`).join(" · ")}</div>`;
    const sup = a.adverbComp && a.adverbComp.map(f => "нај" + f);
    return `<div class="screen-col forms-screen">${header(primary(w.cyr))}
        <div class="scroll" data-scroll="forms">
            <div class="gram">${gramLine(w)}</div>
            <div class="aspects">
                ${a.short ? aspect(a.short, `${nouns[0]} је ${a.short}`, "краткая форма") : ""}
                ${a.long ? aspect(a.long, `${a.long} ${nouns[0]}`, "полная форма") : ""}
            </div>
            ${adjNumber(t("Единственное число"), tb.sg, nouns)}
            ${adjNumber(t("Множественное число"), tb.pl, nouns)}
            ${sectionLabel(t("Согласование"))}
            <div class="agreement">${agree(tb.agree.sg)}${agree(tb.agree.pl)}</div>
            ${tableLink("adjectives")}
            ${a.comp ? `${sectionLabel(t("Степени сравнения"))}<div class="forms-line sr-text" data-part="comp">${esc(primary(variants(a.comp)))} — ${esc(primary(variants(a.sup)))}</div>` : ""}
            ${a.adverb ? `${sectionLabel(t("Наречие"))}<div class="forms-line sr-text" data-part="adverb">${esc(primary(variants(a.adverb)))}${a.adverbComp ? ` — ${esc(primary(variants(a.adverbComp)))} — ${esc(primary(variants(sup)))}` : ""}</div>` : ""}
            ${a.comp || a.adverb ? tableLink("comparison") : ""}
        </div>
    </div>`;
}

// --- Stored tables of a pronoun and a numeral (ui/FormsScreen.kt) ---

// The remarks under a stored table, by the id its entry gives; an example in the language learned
// follows each.
const STORED_NOTES = {
    clitics: "Краткие формы не ставят после предлога и в начале фразы:",
    negative: "С предлогом отрицательное местоимение распадается:",
    numerals: "Падежные формы книжные; после предлога обычно говорят без них:",
    prepositions: "После предлога местоимение начинается с «н»:",
    living: "О живых винительный падеж как родительный:",
};

const storedCell = c => c.lines.map(l => `${unbroken(l.text)}${l.note ? ` <span class="form-ctx">${esc(primary(l.note))}</span>` : ""}`).join("<br>");

// A section of a stored table: with the three genders, the name of the case on a line of its own
// above its forms, as in an adjective's table; with one or two columns, its short name before
// them, the full one for a screen reader. The rows of the other sections have the name their label
// gives, a UI string or a word of the language, or none.
function storedSection(s) {
    const wide = s.head.length > 2;
    const cases = s.labels === "cases";
    const full = r => esc(cases ? t(CASE_NAMES[r.label]) : s.labels === "ui" ? t(r.label) : r.label);
    const cells = r => {
        let at = 0;
        return r.cells.map(c => {
            const heads = s.head.slice(at, at += c.span).map(h => t(h)).join(", ");
            const forms = c.lines.map(l => primary(marked(l.note ? `${l.text} ${l.note}` : l.text))).join(", ");
            return `<td class="sr-text" colspan="${c.span}"${heads ? ` aria-label="${esc(`${heads}: ${forms}`)}"` : ""}>${storedCell(c)}</td>`;
        }).join("");
    };
    const head = s.head.length ? `<thead><tr>${wide ? "" : "<th></th>"}${s.head.map(h => `<th>${esc(t(h))}</th>`).join("")}</tr></thead>` : "";
    const body = s.rows.map(r => (wide
        ? `<tr class="case-row"><th colspan="${s.head.length}">${full(r)}</th></tr><tr data-case="${r.label}">${cells(r)}</tr>`
        : `<tr data-case="${esc(r.label)}">${!r.label ? "" : cases ? `<th aria-label="${full(r)}">${esc(t(CASE_SHORT[r.label]))}</th>` : `<th${s.labels === "words" ? ' class="sr-text"' : ""}>${full(r)}</th>`}${cells(r)}</tr>`)).join("");
    return `${s.title ? sectionLabel(t(s.title)) : ""}<div class="g-table forms-table stored-table${wide ? " adj-table" : ""}" data-section="${s.id}">
        <table>${head}<tbody>${body}</tbody></table></div>`;
}

// The table of a Russian word opened before the tables are in: a line that says so, and the table
// in its place once they come. Only that part is drawn: a finger may be on the button above it.
function waitForTable(w) {
    const here = () => root.querySelector(`.forms-wait[data-key="${CSS.escape(w.key)}"]`);
    const failed = () => here()?.replaceChildren(t("Не удалось загрузить таблицу. Проверьте интернет и откройте снова."));
    R.loadTables().then(() => {
        const tb = R.storedOf(w);
        if (!tb) return failed();
        const line = here();
        if (!line) return;
        line.outerHTML = storedBody(w, tb);
        fit();
    }, failed);
    return `<div class="forms-note forms-wait" role="status" data-key="${esc(w.key)}">${t("Таблица загружается…")}</div>`;
}

// The screen of the forms of a word stored whole (a Serbian pronoun or numeral, a Russian word).
const storedScreen = (w, body) => `<div class="screen-col forms-screen">${header(primary(w.cyr))}
        <div class="scroll" data-scroll="forms">
            <div class="gram">${gramLine(w)}</div>
            ${body}
        </div>
    </div>`;

// Its sections, the remark under them and the topics its card would link.
function storedBody(w, tb) {
    const links = R.storedLinksFor(w);
    const note = tb.note ? `<div class="forms-note" data-note="${tb.note.id}">${esc(t(STORED_NOTES[tb.note.id]))} <span class="sr-text">${esc(primary(marked(tb.note.example)))}</span></div>` : "";
    return `${tb.sections.map(storedSection).join("")}
            ${note}
            ${links.length ? `<div class="links">${links.map(topicLink).join("")}</div>` : ""}`;
}

const VERB_SECTIONS = {
    present: "Настоящее время", presPf: "Настоящее время сов. вида", neg: "Отрицание", perfect: "Прошедшее время",
    future: "Будущее время", conditional: "Условное наклонение", imperative: "Повелительное наклонение",
    adverb: "Деепричастие", aorist: "Аорист (книжная форма)",
};

// The pronouns of a row, one a line: он, она, оно stand one under the other.
const pronounsOf = r => (r.label ? primary(r.label).split(" / ") : []);

// One person: its pronouns in a column of their own, as wide as the widest pronoun of the table
// (--pron-w, verbScreen), and its forms beside them, on the line of the pronoun. Where the forms
// are one for each pronoun (је радио / радила / радило after он / она / оно) each stands on the
// line of its pronoun, the auxiliary once before the first and its room kept, unseen, before the
// others; one form for three pronouns stands across their middle. A screen reader reads the
// person as one line, as it was written before.
function person(r) {
    if (!r) return "<td></td>";
    const names = pronounsOf(r), text = primary(r.text), parts = text.split(" / ");
    const pron = n => `<span class="pron">${esc(n)}</span>`;
    let cell;
    if (names.length > 1 && parts.length === names.length && parts.slice(1).every(f => !f.includes(" "))) {
        const lead = parts[0].includes(" ") ? parts[0].slice(0, parts[0].lastIndexOf(" ") + 1) : "";
        cell = `<div class="verb-cell">${names.map((n, i) => pron(n) +
            `<b>${lead ? `<span class="lead${i ? " ghost" : ""}">${esc(lead)}</span>` : ""}${esc(i ? parts[i] : parts[0].slice(lead.length))}</b>`).join("")}</div>`;
    } else if (names.length > 1) {
        cell = `<div class="verb-cell across"><span class="prons">${names.map(pron).join("")}</span><b>${esc(text)}</b></div>`;
    } else if (names.length) {
        cell = `<div class="verb-cell">${pron(names[0])}<b>${esc(text)}</b></div>`;
    } else {
        return `<td class="sr-text"><b>${esc(text)}</b></td>`;
    }
    return `<td class="sr-text" aria-label="${esc(names.join(" / ") + " " + text)}">${cell}</td>`;
}

// The width of the widest pronoun of a verb's table in the font of .verb-table .pron, so the forms
// of every section start on one line; null where there is nothing to measure with.
let pronounRuler;
function pronounWidth(names) {
    if (!names.length) return null;
    pronounRuler ??= document.createElement("canvas").getContext("2d");
    if (!pronounRuler) return null;
    pronounRuler.font = `13px ${getComputedStyle(document.documentElement).getPropertyValue("--sans").trim()}`;
    return Math.ceil(Math.max(...names.map(n => pronounRuler.measureText(n).width)));
}

// The rows of a section: a grid pairs a person of the singular with the same of the plural (ја
// радим | ми радимо), a list has a row a person; a row the verb has no person in is left out.
function verbRows(s) {
    const pairs = s.grid ? [0, 1, 2].map(i => [s.rows[i], s.rows[i + 3]]) : s.rows.map(r => [r]);
    const body = pairs.filter(p => p.some(Boolean)).map(p => `<tr>${p.map(person).join("")}</tr>`).join("");
    return `<div class="g-table forms-table verb-table"><table><tbody>${body}</tbody></table></div>
        ${s.note ? `<div class="forms-note sr-text">${esc(primary(s.note))}</div>` : ""}`;
}

// The forms of a verb: its sections, each with the topic of the reference that explains it after
// the last section of that topic; the aorist, a bookish form, folded.
function verbScreen(w, v) {
    const sections = R.verbTableOf(v, w);
    const out = sections.map((s, i) => {
        const link = s.topic !== sections[i + 1]?.topic ? tableLink(s.topic) : "";
        if (s.id === "aorist") {
            return `<details class="forms-more" data-section="aorist"><summary>${esc(t(VERB_SECTIONS[s.id]))}</summary>${verbRows(s)}</details>${link}`;
        }
        return `<section data-section="${s.id}">${sectionLabel(t(VERB_SECTIONS[s.id]))}${verbRows(s)}</section>${link}`;
    }).join("");
    const special = v.irregular ? `<span class="special">${esc(t("неправильный глагол"))}</span>` : "";
    const width = pronounWidth(sections.flatMap(s => s.rows.filter(Boolean).flatMap(pronounsOf)));
    return `<div class="screen-col forms-screen"${width ? ` style="--pron-w:${width}px"` : ""}>${header(primary(w.cyr))}
        <div class="scroll" data-scroll="forms">
            <div class="gram">${gramLine(w)}${special}</div>
            ${out}
        </div>
    </div>`;
}

function topicScreen(e) {
    const tp = R.topic(e.arg);
    const next = R.topics[R.topics.indexOf(tp) + 1];
    return `<div class="screen-col topic">${header(topicTitle(tp.title), topicHeading(tp.title))}
        <div class="scroll" data-scroll="topic" ${langAttr(Decks.current().native)}>
            ${tp.blocks.map(b => block(b, tp.id === "stress")).join("")}
            ${next ? `<button class="next-topic" ${act("topic", next.id)}>${esc(t("Дальше: %s ›", topicTitle(next.title)))}</button>` : ""}
        </div>
    </div>`;
}

// --- Settings (ui/SettingsScreen.kt) ---

const toggle = (title, summary, on, a, attrs = "") => `
    <button class="setting" data-row="${esc(title)}" ${act(a)} ${attrs}>
        <span class="setting-main"><span class="setting-title">${esc(title)}</span>${summary ? `<span class="setting-sub">${esc(summary)}</span>` : ""}</span>
        <span class="switch ${on ? "on" : ""}"></span>
    </button>`;

const choice = (title, options, selected, a, attrs = "") => `
    <div class="choice" data-row="${esc(title)}" ${attrs}><div class="setting-title">${esc(title)}</div>
        <div class="segments">${options.map((o, i) => `<button class="${i === selected ? "on" : ""}" ${act(a, i)}>${esc(o)}</button>`).join("")}</div>
    </div>`;

const navRow = (title, summary, a, arg = "") => `
    <button class="setting" data-row="${esc(title)}" ${act(a, arg)}>
        <span class="setting-main"><span class="setting-title">${esc(title)}</span>${summary ? `<span class="setting-sub">${esc(summary)}</span>` : ""}</span>
        ${icon("arrow_forward", "faint")}
    </button>`;

// A choice that grows with the languages: the row has the value in a field, which unfolds into the
// list of the options (menus[name], menu.js).
function choiceField(name, how, dress) {
    const el = Menu.field(name, menus[name](), how);
    Object.assign(el.dataset, { act: "menu", arg: name });
    dress?.(el);
    return el.outerHTML;
}

// The rows of the choices of one group, their fields all of one width.
function choices(...names) {
    const widths = names.flatMap(name => menus[name]().options.map(o => o[1]));
    return names.map(name => choiceRow(name, widths)).join(line);
}

const choiceRow = (name, widths) => {
    const { title } = menus[name]();
    return `<label class="setting menu" data-row="${esc(title)}"><span class="setting-title">${esc(title)}</span>${choiceField(name, { widths })}</label>`;
};

const standalone = () => matchMedia("(display-mode: standalone)").matches || navigator.standalone === true;

const settingsPages = { root: "Настройки", progress: "Мой прогресс", learning: "Карточки и обучение", themes: "Тема",
        data: "Данные и прогресс", feedback: "Обратная связь", about: "О приложении" };

function settingsRoot() {
    const stats = R.progressStats();
    const knownN = stats.known, all = knownN + stats.working + stats.fresh;
    const cats = R.categories();
    const voice = voiceName();
    const serbian = Decks.current().target === "sr";
    const install = standalone() ? "" : groupTitle(t("Как приложение")) + panel(`<div class="note" data-row="Как приложение">
        <b>iPhone:</b> ${t("откройте эту страницу в Safari, нажмите «Поделиться» и «На экран „Домой“».")}<br>
        <b>Android:</b> ${t("в Chrome меню ⋮ → «Добавить на главный экран» или «Установить приложение».")}<br>
        <b>${t("Компьютер:")}</b> ${t("в Chrome или Edge значок установки в адресной строке.")}<br>
        ${t("Прогресс хранится в этом браузере на этом устройстве.")}</div>`);
    const languages = groupTitle(t("Язык")) + panel(choices("target", "native", "uilang"));
    // The tour names the choice with all the marks as it is shown.
    const accents = serbian ? choice(t("Ударения"), Decks.accentSamples(), prefs.accentMode, "accents", `data-tour="settings.accents" data-tour-label="${esc(Decks.accentSamples()[0])}"`) +
            (prefs.accentMode === 0 ? line + toggle(t("Пояснять ударения по тапу на слово"), null, prefs.accentKey, "accentkey", 'data-tour="settings.accentKey"') : "")
        // One kind of mark only: "with" is mode 1, "without" is mode 2.
        : choice(t("Ударения"), Decks.accentSamples(), prefs.accentMode === 2 ? 1 : 0, "stressplace");

    const section = (key, summary) => navRow(t(settingsPages[key]), summary, "settingspage", key);
    const mode = Th.themeMode(prefs), winter = Th.winterTheme(prefs);
    const themeName = winter ? t(Th.winterThemes[winter]) : mode === "auto" ? t("Авто") : Th.currentPalette(prefs, false)[0];
    return `<div class="progress-card">
        <div class="pc-top"><span class="pc-known">${knownN}</span><span class="pc-of">${t("из %d слов знаю", all)}</span></div>
        <div class="bar-track big"><span class="bar-fill" style="width:${all ? (100 * knownN) / all : 0}%"></span></div>
        <div class="pc-counts"><span><span class="dot" style="background:var(--red)"></span>${stats.unknown} ${t("не знаю")}</span>
            <span><span class="dot" style="background:var(--accent)"></span>${R.todayCount()} ${t("сегодня")}</span></div>
    </div>
    ${panel(section("progress"))}
    <div class="help-row" data-tour="settings.help">${panel(navRow(t("Как пользоваться"), t("Все неочевидные приёмы"), "howto") + line +
        navRow(t("Показать туры заново"), null, "showtours"))}</div>
    ${install}
    ${languages}
    ${groupTitle(t("Учёба"))}
    ${panel((navRow(t("Мои колоды"),null,"importdeck") + line) + navRow(t("Что учим"), (cats.length === 1 ? categoryName(cats[0]) : t("Разделов: %d", cats.length)) + " · " + D.orders()[prefs.order], "categories") + line +
        `<div data-tour="settings.activeSize">${section("learning")}</div>`)}
    ${groupTitle(t("Оформление"))}
    ${panel([section("themes", themeName),
        Decks.hasSerbian() ? choice(t("Алфавит"), [t("Кириллица"), "Latinica"], prefs.latinFirst ? 1 : 0, "alphabet") : "",
        serbian ? toggle(t("Подпись другим алфавитом"), null, prefs.showBothScripts, "bothscripts") : "",
        accents].filter(Boolean).join(line))}
    ${groupTitle(t("Звук"))}
    ${panel(toggle(t("Произносить слово сразу"), null, prefs.autoSpeak, "autospeak") + line +
        navRow(t("Голос"), !canSpeak() ? t("Браузер не умеет озвучивать")
            : voice ? t("%s · нажмите, чтобы послушать", voice[0].toUpperCase() + voice.slice(1)) : noVoice(), "testvoice"))}
    ${panel(section("data") + line +
        navRow(t("Написать разработчику"), T.state.queue.length ? t("Ждут отправки: %d", T.state.queue.length) : t("Идея, ошибка или вопрос"), "write") + line +
        section("feedback") + line + navRow(t("Поделиться"), null, "shareapp") + line + section("about"))}`;
}

const WEEKDAYS = ["Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье"];
// How many hard words the screen lists.
const HARD_SHOWN = 20;

// Rows of numbers in words, the counterpart of SettingsProgress in SettingsScreen.kt.
function progressSettings(e) {
    const s = R.progressStats(), h = R.progressDays(), period = e.period ?? 1;
    const value = (title, n, summary, row = title) => `<div class="setting" data-row="${esc(row)}">
        <span class="setting-main"><span class="setting-title">${esc(title)}</span>${summary ? `<span class="setting-sub">${esc(summary)}</span>` : ""}</span>
        <span class="setting-value">${esc(n)}</span></div>`;
    const note = text => `<div class="note">${esc(text)}</div>`;
    const words = [value(t("Выучено"), s.known), value(t("Из них знаю прочно"), s.strong, t("Проверяются раз в три недели или реже")),
        value(t("В работе"), s.working), value(t("Ещё не начато"), s.fresh)];
    const r = s.reviews;
    const day = (n, i) => value(i === 0 ? t("Ещё сегодня") : i === 1 ? t("Завтра") : t(WEEKDAYS[(s.weekday + i) % 7]), n, null, i > 1 ? `day ${i}` : undefined);
    const reviews = r && [value(t("Ждут сейчас"), r.now), ...r.days.map(day), value(t("Всего за 30 дней"), t("не меньше %d", r.month))];
    const inPeriod = h.learned[period].reduce((a, b) => a + b, 0);
    const learned = [`<div class="choice" data-row="Выучено по дням"><div class="segments" role="group" aria-label="${esc(t("За какое время"))}">${periodNames().map((name, i) =>
        `<button class="${i === period ? "on" : ""}" aria-pressed="${i === period}" ${act("period", i)}>${esc(name)}</button>`).join("")}</div>
        <div class="pc-top day-total"><span class="pc-known">${inPeriod}</span><span class="pc-of">${esc(t("выучено за это время"))}</span></div>
        ${learnedBars(h.learned[period], period, h.today)}</div>`, value(t("Раньше"), s.known - s.undated - inPeriod)];
    if (s.undated) learned.push(value(t("Дата неизвестна"), s.undated, t("Выучены до того, как приложение стало запоминать день")));
    const row = h.row ? [value(t("Дней подряд"), h.atLeast ? t("не меньше %d", h.row) : h.row, h.weeks.some(d => d.on && d.day === h.today) ? "" : t("По вчерашний день"))]
        : h.last === null ? [] : [value(t("Последний день с карточками"), dayName(h.last))];
    const days = [...row, `<div class="choice" data-row="Дни с карточками">${dayWeeks(h.weeks, h.today)}</div>`];
    const d = Decks.current();
    const hard = s.hard.slice(0, HARD_SHOWN).map(({ word: w, lapses }) => `<button class="setting" data-row="hard" ${act("detail", w.key)}>
        <span class="setting-main"><span class="setting-title" ${langAttr(d.target)}>${esc(primary(w.cyr))}</span>
        <span class="setting-sub"><span ${langAttr(d.native)}>${nativeHtml(w.meanings[0] ?? "")}</span> · ${esc(t("не вспомнили: %d", lapses))}</span></span>
        ${icon("arrow_forward", "faint")}</button>`);
    return `${groupTitle(Decks.name(d.target))}${panel(words.join(line))}
        ${groupTitle(t("Выучено по дням"))}${panel(learned.join(line))}
        ${groupTitle(t("Дни с карточками"))}${panel(days.join(line) + (h.note ? note(t("Карточка помнит только последний показ, поэтому дней с карточками могло быть больше.")) : ""))}
        ${groupTitle(t("Проверки"))}${panel(r ? reviews.join(line) + note(t("Считаются выученные слова выбранных разделов. Новые и забытые слова добавят проверок."))
            : note(t("Проверка выученных слов выключена в «Карточки и обучение».")))}
        ${groupTitle(t("Трудные слова"))}${panel(hard.length ? hard.join(line) + (s.hard.length > hard.length ? note(t("Показано %d из %d", hard.length, s.hard.length)) : "")
            : note(t("Здесь появятся слова, которые вы не вспомнили на проверке три раза или больше.")))}`;
}

function learningSettings() {
    const modeText = [t("Слово учится по шагам: сначала показано целиком, после «Знаю» ") +
        t("надо вспомнить его по переводу, после трёх «Знаю» подряд оно выучено. ") +
        t("«Не знаю» вернёт слово через пять карточек. Удерживайте «Знаю», если слово уже знакомо."),
    t("Видно только перевод: вспомните слово и откройте его кнопкой или ответом."),
    t("Видно только слово: перевод открывается по нажатию.")][prefs.cardMode];
    const sizes = [10, 15, 20, 30];
    const ways = Ways.chosen(prefs.answerWays);
    const answeringText = prefs.cardMode === 2 ? t("В режиме «Слово» вводить нечего")
        : ways.length > 1 ? t("Карточки берут эти способы по очереди. Если способ не подходит слову, оно берёт следующий.")
        : [t("Вспомните слово и откройте его кнопкой."), t("Соберите слово из букв и слогов: среди них есть лишние."),
            t("Проведите по буквам слова: следующая всегда рядом, сбоку, сверху или снизу."), t("Напишите слово в поле.")][Ways.WAYS.indexOf(ways[0])];
    const wayNames = [t("Кнопками"), t("Буквами на экране"), t("Змейкой из букв"), t("С клавиатуры")];
    return panel(choice(t("Карточки"), [t("Обучение"), t("Перевод"), t("Слово")], prefs.cardMode, "cardmode") + `<div class="note">${esc(modeText)}</div>` + line +
        `<div class="choice" data-row="${esc(t("Как отвечать"))}" data-wrap><div class="setting-title">${esc(t("Как отвечать"))}</div>
            <div class="segments several" role="group" aria-label="${esc(t("Как отвечать"))}">${Ways.WAYS.map((way, i) => {
                const on = ways.includes(way);
                return `<button class="${on ? "on" : ""}" ${act("answering", way)} aria-pressed="${on}"${on && ways.length === 1 ? ' aria-disabled="true"' : ""}>${on ? icon("check") : ""}${esc(wayNames[i])}</button>`;
            }).join("")}</div></div>` +
        `<div class="note">${esc(answeringText)}</div>` + line +
        choice(t("Слов в работе одновременно"), sizes.map(String), Math.max(0, sizes.indexOf(prefs.activeSize)), "activesize") + line +
        toggle(t("Кнопки «Не знаю / Знаю»"), null, prefs.useMarks, "usemarks") + line +
        toggle(t("Проверять выученные слова"), t("Через неделю, потом всё реже, до раза в год; забытые слова\u00A0— чаще"), prefs.reviewKnown, "reviewknown") + line +
        `<div class="choice"><div class="size-row"><span data-row="wordSize" class="setting-title" data-size-label>${t("Размер шрифта: %d", prefs.wordSize)}</span>
            <span class="size-sample" style="font-size:${prefs.wordSize * 0.6}px">${esc(Decks.sample())}</span></div>
            <input type="range" min="${WORD_SIZE.min}" max="${WORD_SIZE.max}" value="${prefs.wordSize}" data-input="wordsize"></div>`);
}

function backupScope(e) {
    return e.backupLanguage ?? Decks.all.find(d => d.target === Decks.current().target)?.target ?? Decks.all[0].target;
}
function dataSettings(e) {
    const full = navRow(t("Сохранить всю библиотеку"),t("Файл содержит текст ваших колод. Для восстановления нужна версия с импортом колод."),"fullExport") + line +
        navRow(t("Восстановить всю библиотеку"),".recibackup","fullRestore") + line +
        choices("backup");
    return `${panel(full + navRow(t("Сохранить прогресс в файл"), t("Только встроенные слова выбранного языка"), "export") + line +
        navRow(t("Загрузить прогресс из файла"), t("Заменит прогресс на этом устройстве"), "import") + line +
        [["compare", t("Снова показывать разборы")], ["note", t("Снова показывать заметки")]].map(([pos, title]) => {
            const hidden = R.hiddenArticles(pos);
            return navRow(title, hidden ? t("Скрыто: %d", hidden) : t("Скрытых нет"), "articles", pos) + line;
        }).join("") +
        `<button data-row="Сбросить прогресс" class="setting danger" ${act("reset")}>${t("Сбросить прогресс")}</button>` +
        (e.msg ? `<div class="note">${esc(e.msg)}</div>` : ""))}
    ${'<input type="file" accept=".recibackup" data-input="libraryfile" hidden>'}
    <input type="file" accept="application/json,.json" data-input="importfile" hidden>`;
}

function feedbackSettings() {
    return panel(toggle(t("Анонимная статистика"), t("Раз в день: сколько карточек показано и ответов дано, сколько слов выучено, разделы и настройки"),
            T.state.enabled, "stats") + line +
        navRow(t("Что отправляется"), T.state.last ? t("Последний раз: %s", T.state.last.day) : t("Ещё ничего не отправлялось"), "whatsent") + line +
        navRow(t("Помочь автору"), t("Оценить приложение") + " · " + t("Поставить звезду на GitHub"), "help"));
}

function aboutSettings() {
    const serbian = Decks.current().target === "sr";
    return panel(`<div class="about">
        <div class="app-title"><span>НЕ</span>РОДНАЯ РЕЧЬ</div>
        <div>${esc(t("Версия %s", VERSION))} · ${t("веб-версия")}</div>
        <div>${t("Автор: Константин Хоренко")}</div>
        <a data-row="Лицензии и источники" class="policy" href="licenses.html" target="_blank" rel="noopener">${t("Лицензии и источники")}</a></div>` + (serbian ? navRow(t("Куда пойти учиться?"), t("Школы сербского языка"), "schools") : ""));
}

function browseTheme(key) {
    top().preview = key;
    announce(root.querySelector(`.theme-page[data-mode="${CSS.escape(key)}"]`).getAttribute("aria-label"));
    schedule();
}

function chooseTheme(mode, palette) {
    top().preview = mode === "palette" ? String(palette) : mode;
    top().editing = null;
    setPrefs({ themeMode: mode, theme: palette });
}

function themeSettings(e) {
    // Авто first, showing its two palettes side by side, then the palettes.
    const mode = Th.themeMode(prefs), winter = Th.winterTheme(prefs);
    if (e.editing !== winter) e.editing = null;
    const themeButton = (name, on, bg, accent, a, arg = "") => `
        <button class="theme ${on ? "on" : ""}" ${act(a, arg)} aria-pressed="${on}" data-theme="${esc(name)}">
            <span class="swatch" style="background:${bg}"><span style="background:${accent}"></span></span><span>${esc(name)}</span>
        </button>`;
    const halves = i => `linear-gradient(90deg, ${Th.palettes[2][i]} 50%, ${Th.palettes[7][i]} 50%)`;
    const themes = themeButton(t("Авто"), mode === "auto", halves(1), halves(3), "autotheme") +
        Th.palettes.map(([name, bg, , accent], i) =>
            themeButton(name, !winter && mode !== "auto" && prefs.theme === i, bg, accent, "theme", i)).join("");
    // The strength of the frosting with a preview: a card with a word and its button over the
    // picture of the theme, enlarged, its right side at the height where the theme draws its
    // subject (Th.winterGlassFocus), so the card lies over something to blur.
    const mockCard = `<div class="glass-mock"><div class="glass-line"><span class="glass-word">пријатељи</span><span class="glass-pill">${t("Не знаю")}</span></div></div>`;
    const glassRow = key => `<div data-row="glassEditor" class="choice glass-row"><div class="size-row"><span class="setting-title">${t("Матовость стекла")}</span>
            <span class="setting-title" data-glass-value>${prefs.glassBlur}</span></div>
            <div class="glass-preview" data-glass-preview><img src="${Th.winterArtwork(key)}" style="object-position:50% ${Th.winterGlassFocus[key]}%" alt="" aria-hidden="true" draggable="false">
                ${mockCard}</div>
            <input type="range" min="${GLASS.min}" max="${GLASS.max}" value="${prefs.glassBlur}" data-input="glassblur" aria-label="${esc(t("Матовость стекла"))}">
            <div class="size-row glass-dim-title"><span class="setting-title">${t("Затемнение карточки")}</span>
                <span class="setting-title" data-glass-dim-value>${prefs.glassDim}</span></div>
            <input type="range" min="${GLASS_DIM.min}" max="${GLASS_DIM.max}" value="${prefs.glassDim}" data-input="glassdim" aria-label="${esc(t("Затемнение карточки"))}"></div>`;
    // A tile shows a corner of the picture (Th.winterTile); a title of two words takes two lines,
    // so the tiles stand close.
    const winterOptions = Object.entries(Th.winterThemes).map(([key, name]) => `
        <button class="theme ${winter === key ? "on" : ""}" ${act("wintertheme", key)} aria-pressed="${winter === key}" data-theme="${esc(t(name))}">
            <span class="winter-swatch"><img class="${Th.winterTile.bottom.includes(key) ? "tile-bottom" : ""}" src="${Th.winterArtwork(key)}"
                style="width:${100 / Th.winterTile.share}%" alt="" decoding="async"></span><span class="winter-title">${esc(t(name)).replace(" ", "<br>")}</span>
        </button>`).join("");

    function themePager() {
        const modes = ["auto", ...Th.palettes.map((_, i) => String(i)), ...Object.keys(Th.winterThemes)];
        const selected = winter ?? (mode === "auto" ? "auto" : String(Th.palettes.indexOf(Th.currentPalette(prefs, false))));
        return `<div data-row="themePager" class="theme-pager" aria-label="${esc(t("Тема"))}">${modes.map((key, index) => {
            const isWinter = Object.hasOwn(Th.winterThemes, key);
            const theme = isWinter || key === "auto" ? { themeMode: key } : { themeMode: "palette", theme: Number(key) };
            const [name, bg, card, accent, word] = Th.currentPalette(theme, systemDark.matches);
            const title = isWinter ? t(Th.winterThemes[key]) : key === "auto" ? t("Авто") : name;
            const on = key === selected;
            const picture = isWinter ? `<img loading="lazy" style="object-position:50% ${Th.winterGlassFocus[key]}%" src="${Th.winterArtwork(key)}" alt="" draggable="false">` : "";
            return `<div role="group" aria-label="${esc(title)}, ${index + 1} / ${modes.length}" class="theme-page" data-mode="${key}" style="--bg:${bg};--card:${card};--accent:${accent};--word:${word}">
                <div class="theme-picture glass-preview ${isWinter ? "icy" : ""}">${picture}${mockCard}</div>
                <button data-row="chooseTheme" class="setting" ${act("picktheme", key)} aria-pressed="${on}" ${on ? "disabled" : ""}><span>${esc(title)}</span><strong>${t(on ? "Выбрано" : "Выбрать")}</strong></button>
                ${on && isWinter ? navRow(t("Изменить"), null, "edittheme") : ""}</div>`;
        }).join("")}</div>`;
    }
    return panel(themePager() + (winter && e.editing === winter ? glassRow(winter) : "") +
        `<div class="choice"><div data-row="palettes" class="themes">${themes}</div></div>
        <div class="choice"><div class="setting-title">${t("Зимняя ночь")}</div><div class="themes winter-themes" data-row="winterThemes">${winterOptions}</div></div>`);
}

function settingsScreen(e) {
    let content;
    switch (e.arg) {
        case "progress": content = progressSettings(e); break;
        case "learning": content = learningSettings(); break;
        case "themes": content = themeSettings(e); break;
        case "data": content = dataSettings(e); break;
        case "feedback": content = feedbackSettings(); break;
        case "about": content = aboutSettings(); break;
        default: content = settingsRoot();
    }
    return `<div class="screen-col">${header(t(settingsPages[e.arg] ?? settingsPages.root), "", { wrap: !!e.arg })}
        <div class="scroll" data-scroll="settings">${content}
            <div class="spacer"></div>
        </div>
        ${sentToast ? toast(sentToast) : ""}
        ${writeDialog(e)}
        ${whatSentDialog(e)}
        ${helpDialog(e)}
        ${e.articles ? `<div class="modal"><div class="dialog">
            <div class="dialog-title">${t("Снова показывать %s?", e.articles === "compare" ? t("разборы похожих слов") : t("заметки"))}</div>
            <div class="dialog-text">${t("Скрытые кнопкой «Не показывать» станут новыми и снова будут приходить на карточках.")}</div>
            <div class="dialog-buttons"><button ${act("cancel")}>${t("Отмена")}</button><button ${act("showagain")}>${t("Показывать")}</button></div>
        </div></div>` : ""}
        ${e.switchTo ? `<div class="modal"><div class="dialog">
            <div class="dialog-title">${t("Прогресс не сохранён")}</div>
            <div class="dialog-text">${t("Браузер не сохраняет прогресс, и при смене изучаемого языка ответы этого раза пропадут. Сохранить его в файл?")}</div>
            <div class="dialog-buttons"><button ${act("cancel")}>${t("Отмена")}</button><button ${act("switchdrop")}>${t("Не сохранять")}</button><button ${act("switchsave")}>${t("Сохранить")}</button></div>
        </div></div>` : ""}
        ${e.confirm ? `<div class="modal"><div class="dialog">
            <div class="dialog-title">${t("Сбросить прогресс?")}</div>
            <div class="dialog-text">${t("Все слова снова станут новыми, избранное очистится.")}</div>
            <div class="dialog-buttons"><button ${act("cancel")}>${t("Отмена")}</button><button ${act("doreset")}>${t("Сбросить")}</button></div>
        </div></div>` : ""}
    </div>`;
}

// A place for Serbian language schools to tell about themselves; empty for now.
const schoolsScreen = () => `<div class="screen-col">${header(t("Куда пойти учиться?"))}
    <div class="schools-empty">${t("Здесь могла быть реклама вашей школы сербского языка")}</div></div>`;

// A word to show each language learned by, so that Serbian is not taken for Russian.
const SAMPLES = { sr: "ку́ћа · kuća", ru: "доро́га" };

// The first start: which language to learn and the language of the translations, preset by the
// browser's language. Shown instead of the cards until "Начать".
const pair = { name: "pair" };

function pairScreen(e) {
    e.target ??= Decks.current().target;
    e.native ??= Decks.current().native;
    // While the cards of the pair chosen load, another choice would race them.
    const off = e.loading ? " disabled" : "";
    const targets = Decks.targets().map(code => `<button class="pair-option${code === e.target ? " on" : ""}" ${act("pairtarget", code)} data-code="${code}"${off}>
        <span class="pair-lang"><span class="pair-name">${esc(Decks.name(code))}</span>${SAMPLES[code] ? `<span class="pair-sample">${esc(SAMPLES[code])}</span>` : ""}</span>
        <span class="radio"></span></button>`).join("");
    const natives = Decks.natives(e.target).map(code =>
        `<button class="pair-chip${code === e.native ? " on" : ""}" ${act("pairnative", code)} data-code="${code}"${off}>${esc(Decks.name(code))}</button>`).join("");
    // Apart from the translations: one may learn with Russian ones in an English interface.
    const uis = Decks.UI_LANGS.map(code =>
        `<button class="pair-ui${code === prefs.uiLang ? " on" : ""}" ${act("pairui", code)} data-code="${code}"${off}>${esc(Decks.uiName(code))}</button>`).join("");
    return `<div class="screen-col">
        <div class="scroll" data-scroll="pair"><div class="pair-body">
            <div class="pair-app">НЕРодная речь</div>
            <div class="pair-title">${t("Что будем учить?")}</div>
            <div class="pair-options">${targets}</div>
            <div class="pair-other"><p>${t("Хотите учить другой язык? Можно импортировать колоду Anki для любого языка.")}</p>
                <button class="pair-import" ${act("importdeck")}${off}>${t("Импортировать колоду")}</button></div>
            <div class="pair-sub">${t("Перевод на")}</div>
            <div class="pair-chips">${natives}</div>
            <div class="pair-sub">${t("Язык интерфейса")}</div>
            <div class="pair-chips">${uis}</div>
            <div class="pair-note">${t("Выбрано по языку браузера. Всё можно поменять потом в настройках.")}</div>
        </div></div>
        <button class="primary wide${e.loading ? " off" : ""}" ${act("pairstart")}${off}>${t("Начать")}</button>
        ${sentToast ? toast(sentToast) : ""}
    </div>`;
}

// Settings → Поделиться (ui/ShareApp.kt): four tiles, one for each place
// to get the app, each opening its link as a QR code for a friend nearby. The share button in the
// corner sends the text with all the links, as the row did before the tiles.
const shareButton = a => `<button class="round head-action" ${act(a)} aria-label="${t("Поделиться")}">${icon("share")}</button>`;

const shareAppScreen = () => `<div class="screen-col">${header(t("Поделиться приложением"), "", { action: shareButton("share"), wrap: true })}
    <div class="scroll" data-scroll="shareapp"><div class="share-app">
        <p class="share-hint">${esc(t("Покажите QR-код другу: камера его телефона откроет ссылку."))}</p>
        <div class="share-grid">${S.targets().map(x => `<button class="share-tile" data-tile="${x.id}" ${act("shareqr", x.id)}>
            ${icon(x.icon)}<span class="share-title">${esc(x.title)}</span><span class="share-sub">${esc(x.summary)}</span></button>`).join("")}</div>
    </div></div>
    ${sentToast ? toast(sentToast) : ""}
    </div>`;

// The link of one tile as a QR code, the link itself and what it opens under it, and the share
// button in the corner for the link alone.
function qrScreen(e) {
    const x = S.target(e.arg);
    return `<div class="screen-col">${header(x.title, "", { action: shareButton("shareurl"), wrap: true })}
        <div class="scroll" data-scroll="qr"><div class="qr-page">
            ${S.qrSvg(x.url, t("QR-код: %s", x.url))}
            <div class="qr-url">${esc(x.url)}</div>
            <div class="qr-about">${esc(x.about)}</div>
        </div></div>
        ${sentToast ? toast(sentToast) : ""}
    </div>`;
}

// --- A private deck in columns (school-list.js) ---

let listIndex = null;
// The dictionary of the deck learned by headword, for the card a row opens.
function listDictionary() {
    if (listIndex?.words !== R.words) listIndex = {words:R.words, index:List.dictionaryIndex(R.words, Decks.current().target)};
    return listIndex.index;
}

const columnFamily = e => R.sectionFamilies().find(f => f.id === e.arg);
const columnRows = f => List.columnRows(f, text => importedSenses(text).map(s => s.text));
const COLUMN_SIDES = [["", "Оба столбика"], ["word", "Скрыть слова"], ["meaning", "Скрыть переводы"]];

// A hidden half is not in the page until it is shown, so a screen reader does not read it out.
function columnsScreen(e) {
    const f = columnFamily(e);
    if (!f) return `<div class="screen-col">${header("")}</div>`;
    const rows = columnRows(f), hide = e.hide ?? "";
    if (e.order?.length !== rows.length) e.order = rows.map((_, i) => i);
    e.shown ??= new Set();
    const side = ([value, label]) => `<button class="chip ${hide === value ? "on" : ""}" role="radio" aria-checked="${hide === value}" ${act("colhide", value)}>${esc(t(label))}</button>`;
    const cell = (text, hidden) => (hidden ? '<span class="col-hidden"></span>' : esc(text));
    return `<div class="screen-col">${header(f.name)}
        <div class="flow tabs" role="radiogroup" aria-label="${esc(t("Столбики"))}">${COLUMN_SIDES.map(side).join("")}</div>
        <div class="flow"><button class="chip" ${act("colshuffle")}>${esc(t("Перемешать"))}</button><button class="chip" ${act("drills", f.id)}>${esc(t("Задания"))}</button></div>
        <div class="scroll list columns" data-scroll="columns">${e.order.map(i => {
            const r = rows[i], open = e.shown.has(r.key);
            const word = primary(r.word), meaning = native(r.meanings.join("; "));
            const hideWord = hide === "word" && !open, hideMeaning = hide === "meaning" && !open;
            return `<button class="col-row" ${act("colreveal", r.key)} data-long="colcard"${hide ? ` aria-expanded="${open}"` : ""}
                aria-label="${esc(hideWord ? meaning : hideMeaning ? word : word + " — " + meaning)}"><span class="col-word">${cell(word, hideWord)}</span><span class="col-meaning">${cell(meaning, hideMeaning)}</span></button>`;
        }).join("")}</div>
    </div>`;
}

// --- The exercises over a private deck (school-exercises.js) ---

// An answer counts once: a second tap on an option or a cell does nothing.
function settleDrill(run, ok) {
    run.answered = true;
    run.ok = ok;
    if (ok) run.right++;
    else run.wrong.push(run.q.key);
    if (run.board) {
        // The field stays in its place under the finger, with the word green in it.
        for (const el of cellEls()) el.disabled = true;
        root.querySelector(".drill").insertAdjacentHTML("beforeend", drillVerdict(run));
    } else render();
    root.querySelector('[data-act="drillnext"]').focus({ preventScroll: true });
}

const drillVerdict = ({ ok, q }) => `<p class="drill-verdict ${ok ? "right" : "wrong"}" role="status">${esc(t(ok ? "Верно" : "Ошибка"))}${
    q.type === "snake" ? ": " + esc(primary(q.letters.join(""))) : ""}</p>
    <button class="primary wide" ${act("drillnext")} autofocus>${esc(t("Дальше"))}</button>`;

const DRILLS = {meaning:"Слово → перевод", word:"Перевод → слово", spelling:"Как пишется", snake:"Змейка из букв", blank:"Пропущенное слово"};
let drillPool = null, drillDeck = null;
// A private deck as the exercises read it, made again when the cards change.
function drillDeckOf(f) {
    const lang = Decks.current().target;
    if (drillPool?.words !== R.words)
        drillPool = {words:R.words, pool:Drill.poolOf(R.words.filter(w => !w.family && !R.isArticle(w)).map(w => [w.cyr, w.meanings]), lang, Decks.current().native)};
    if (drillDeck?.family !== f || drillDeck.pool !== drillPool.pool)
        drillDeck = {family:f, pool:drillPool.pool, deck:Drill.deckOf(columnRows(f), lang, drillPool.pool)};
    return drillDeck.deck;
}

function drillsScreen(e) {
    const f = columnFamily(e);
    if (!f) return `<div class="screen-col">${header("")}</div>`;
    const deck = drillDeckOf(f);
    return `<div class="screen-col">${header(t("Задания"))}<div class="scroll list" data-scroll="drills">${Drill.TYPES.map(type => {
        const n = Drill.asked(deck, type).length;
        return n ? `<button class="row" ${act("drill", type + "|" + f.id)}><span class="row-word">${esc(t(DRILLS[type]))}</span><span class="row-sub">${esc(t("Вопросов: %d", n))}</span></button>`
            : `<div class="row" aria-disabled="true"><span class="row-word">${esc(t(DRILLS[type]))}</span><span class="row-sub">${esc(t("Не подходит для этого списка"))}</span></div>`;
    }).join("")}</div></div>`;
}

// One pass over the questions; only keys, if given, are asked again (the mistakes). The answers
// stay in the session: the schedule of ordinary study does not change.
function startDrill(type, f, keys) {
    const seed = crypto.getRandomValues(new Uint32Array(1))[0];
    return nextQuestion({pass:Drill.pass(drillDeckOf(f), type, seed, keys, snakeRows()), i:-1, right:0, wrong:[]});
}

function nextQuestion(run) {
    const i = run.i + 1, q = i < run.pass.total ? run.pass.next() : null, tag = Decks.current().target;
    const board = q?.type === "snake" ? {snake:Snake.fromField(q, tag), stroke:null, held:"", tag, letter:primary,
        done:snake => settleDrill(run, !snake.slips.length)} : null;
    return Object.assign(run, {i, q, board, answered:false, ok:false, picked:null});
}

function drillScreen(e) {
    const [type, id] = e.arg.split("|");
    const f = columnFamily({arg:id});
    if (!f) return `<div class="screen-col">${header("")}</div>`;
    const run = e.run ??= startDrill(type, f), q = run.q;
    if (!q) return `<div class="screen-col">${header(t(DRILLS[type]))}<div class="drill">
        <p class="drill-prompt" role="status">${esc(t("Правильно: %d из %d", run.right, run.pass.total))}</p>
        ${run.wrong.length ? `<button class="primary wide" ${act("drillagain", "wrong")}>${esc(t("Повторить ошибки"))}</button>` : ""}
        <button class="primary wide" ${act("drillagain", "all")}>${esc(t("Ещё раз"))}</button></div></div>`;
    const target = q.type === "meaning" || q.type === "blank";
    const prompt = q.type === "meaning" ? primary(q.prompt) : q.type === "blank" ? primary(run.answered ? q.sentence : q.prompt) : native(q.prompt);
    let body;
    if (q.type === "snake") {
        body = `<p class="drill-hint">${esc(t("Найдите слово: начните с выделенной буквы и идите по соседним клеткам"))}</p>
            ${snakeField(run.board, run.answered)}`;
    } else {
        body = `<div class="drill-options">${q.options.map((o, i) => `<button class="drill-option${run.answered && i === q.answer ? " right" : ""}${run.answered && i === run.picked && i !== q.answer ? " wrong" : ""}"
            ${act("drillpick", i)}${run.answered ? " disabled" : ""}>${esc(q.type === "meaning" ? native(o) : primary(o))}</button>`).join("")}</div>`;
    }
    return `<div class="screen-col">${header(t(DRILLS[type]), "", {action:`<span class="drill-count">${run.i + 1} / ${run.pass.total}</span>`})}
        <div class="drill"><p class="drill-prompt${target ? " target" : ""}">${esc(prompt)}</p>${q.type === "blank" ? `<p class="drill-hint">${esc(native(q.translation))}</p>` : ""}${body}${run.answered ? drillVerdict(run) : ""}</div></div>`;
}

const screens = {
    drills: drillsScreen,
    drill: drillScreen,
    columns: columnsScreen,
    pair: pairScreen,
    schools: schoolsScreen,
    shareapp: shareAppScreen,
    qr: qrScreen,
    card: cardScreen, categories: categoriesScreen, search: searchScreen, detail: detailScreen, list: listScreen,
    grammar: grammarScreen, topic: topicScreen, forms: formsScreen, settings: settingsScreen, howto: helpScreen,
};

// --- Rendering ---

const root = document.getElementById("app");
let rendered = null;

// A topic the deck's reference does not have (one left on the way back after a deck switch)
// opens the index of the reference instead of an empty screen; a code of no tile, the tiles.
function reachable(e) {
    if (e.name === "qr" && !S.target(e.arg)) {
        e.name = "shareapp";
        e.arg = undefined;
    }
    if (e.name === "topic" && !R.topic(e.arg)) {
        e.name = "grammar";
        e.arg = undefined;
        e.tab = undefined;
    }
    return e;
}

function render() {
    if (document.querySelector(".import-dialog[open]")) return;
    // Drawn with the deck learned, never inside a look at a card of another deck.
    if (R.viewing) return void schedule();
    holdDecks();
    const e = reachable(Decks.pairPending() ? pair : top());
    // Re-rendering the same screen keeps its scroll; returning to a screen restores it.
    if (rendered === e) saveScroll(e);
    const focused = document.activeElement?.dataset?.input;
    // Restore focus after a toggle or the theme editor redraws the settings.
    const toggle = document.activeElement?.matches?.("[aria-pressed][data-act], [aria-checked][data-act], [data-act=edittheme], [data-act=examplenote], [data-act=menu], .letter-tile") ? document.activeElement.dataset : null;
    // The button over the translation goes when it is pressed: the focus goes on to what it covered.
    const uncovering = document.activeElement?.matches?.(".cover, .meanings-box");
    drawnWithoutLinks = false;
    applyTheme();
    Season.showIcon(Season.current());
    showLanguage();
    const winter = e.name === "card" ? Th.winterTheme(prefs) : null;
    const artwork = winter ? `<img class="winter-artwork" src="${Th.winterArtwork(winter)}" alt="" aria-hidden="true" draggable="false">` : "";
    root.innerHTML = `<div class="screen ${e.name}${winter ? " winter" : ""}">${artwork}${drawScreen(e)}${Store.libraryWriteFailed && e.name !== "card" ? toast(t("Не удалось сохранить изменения в колоде")) : ""}</div>${crashDialog()}${newsDialog()}`;
    // The cards a word offered went with the drawing; a card of them opened holds its deck now.
    letGoOfChoice();
    markFound(e);
    for (const el of root.querySelectorAll("[data-scroll]")) el.scrollTop = e.scroll?.[el.dataset.scroll] ?? 0;
    const winterThemes = root.querySelector(".winter-themes");
    if (winterThemes) winterThemes.scrollLeft = e.winterScroll ?? 0;
    const pager = root.querySelector(".theme-pager");
    if (pager) {
        const chosen = pager.querySelector('[aria-pressed="true"]').parentElement;
        if (e.chosen !== chosen.dataset.mode) {
            e.chosen = chosen.dataset.mode;
            e.preview = e.chosen;
        }
        const page = pager.querySelector(`[data-mode="${CSS.escape(e.preview)}"]`);
        pager.scrollLeft = page.offsetLeft - pager.firstElementChild.offsetLeft;
        const showPage = visible => {
            for (const slide of pager.children) slide.inert = slide !== visible;
            const editor = root.querySelector(".glass-row");
            if (editor) editor.hidden = visible !== chosen;
        };
        showPage(page);
        pager.onscroll = () => {
            const index = Math.round(pager.scrollLeft / pager.clientWidth);
            const visible = pager.children[index];
            if (visible && visible.dataset.mode !== e.preview) {
                e.preview = visible.dataset.mode;
                showPage(visible);
                announce(visible.getAttribute("aria-label"));
            }
        };
    }
    // The search does not take the focus from a tour; it takes it when the tour is gone.
    if (Tour.running()) {
        // Nothing: the main tip of the tour has the focus.
    } else if (rendered !== e) {
        root.querySelector("[autofocus]")?.focus();
    } else if (focused && (focused !== "search" || searchTakesFocus())) {
        const input = root.querySelector(`[data-input="${focused}"]`);
        input?.focus();
        if (input?.selectionStart != null) input.setSelectionRange(input.value.length, input.value.length);
    } else if (toggle) {
        root.querySelector(`[data-act="${toggle.act}"][data-arg="${CSS.escape(toggle.arg)}"]`)?.focus();
    } else if (uncovering) {
        const box = root.querySelector(".meanings-box");
        if (box) box.tabIndex = -1;
        (box?.querySelector(".cover") ?? box)?.focus({ preventScroll: true });
    }
    if (turned && !Tour.running()) root.querySelector('[data-input="typed"]')?.focus();
    turned = false;
    rendered = e;
    // The field has the finger to itself: no swipe back of the browser, no fling that would eat the
    // tap after it.
    root.querySelector(".letter-snake")?.addEventListener("touchstart", ev => ev.preventDefault(), { passive: false });
    fit();
    Tour.afterRender();
}

// What was searched, marked on the card or the topic the search opened, and what is typed, in
// the rows the search found: in every text of it where the search would find it (SC.marks), in
// the language of each part of the text (langAttr) and only in the direction searched, a
// headword or a title by any number of letters. Labels, the grammar line and the links carry no
// language: the search does not look there. The texts are marked once drawn, a block of text at
// a time, across the links and the bold of its words.
function markFound(e) {
    const found = e.name === "search" ? (e.q ?? "").trim() : e.found;
    if (!found) return;
    const d = Decks.searched();
    const dir = SC.effectiveDir(prefs.searchDir, prefs.searchByMeaning, d.target, d.native);
    const areas = e.name === "detail" ? root.querySelectorAll(".card-body")
        : e.name === "search" ? root.querySelectorAll("[data-results] .row")
        : root.querySelectorAll(".screen.topic h1, [data-scroll=topic]");
    const blocks = new Map();
    for (const area of areas) {
        const walk = document.createTreeWalker(area, NodeFilter.SHOW_TEXT);
        for (let n = walk.nextNode(); n; n = walk.nextNode()) {
            if (!n.nodeValue || n.parentElement.closest(".next-topic, .cover, .reveal, .ex-ask, .ex-note")) continue;
            let b = n.parentElement;
            while (b !== area && getComputedStyle(b).display === "inline") b = b.parentElement;
            if (!blocks.has(b)) blocks.set(b, []);
            blocks.get(b).push(n);
        }
    }
    for (const [b, nodes] of blocks) {
        // The block as SC.marks takes it: the language of its first text, the parts in the other
        // one in braces, a text of none as spaces, so that the places stay those of the nodes.
        const langs = [];
        const text = nodes.map(n => {
            const l = n.parentElement.closest("[data-l]")?.dataset.l;
            if (!l) return " ".repeat(n.nodeValue.length);
            if (!langs.includes(l)) langs.push(l);
            return l === langs[0] ? n.nodeValue : `{${n.nodeValue}}`;
        }).join("");
        if (!langs.length) continue;
        const spans = SC.marks(text, found, langs, !!b.closest("[data-head], h1"), dir, d.target);
        if (!spans.length) continue;
        let at = 0;
        for (const n of nodes) {
            const from = at, to = at + n.nodeValue.length;
            at = to;
            const parts = spans.filter(([a, z]) => a < to && z > from).map(([a, z]) => [Math.max(a, from) - from, Math.min(z, to) - from]);
            if (!parts.length) continue;
            const v = n.nodeValue, frag = document.createDocumentFragment();
            let i = 0;
            for (const [a, z] of parts) {
                if (a > i) frag.append(v.slice(i, a));
                const m = document.createElement("mark");
                m.className = "found";
                m.textContent = v.slice(a, z);
                frag.append(m);
                i = z;
            }
            if (i < v.length) frag.append(v.slice(i));
            n.replaceWith(frag);
        }
    }
}

// A screen of a card of another deck is drawn with that deck's cards and languages, once they
// are in.
function drawScreen(e) {
    if (!e.deck) return screens[e.name](e);
    const o = R.heldDeck(e.deck);
    return o ? R.viewAs(o, () => screens[e.name](e)) : `<div class="screen-col">${header("")}</div>`;
}

// What CSS cannot do: the deck chip drops its count, its "+N" and its arrow before it cuts the
// title; a row of answer buttons too narrow for its labels takes the short ones, then drops the
// dots; a card with more text below fades out at its edge, a row with more beyond at its side.
function fit() {
    for (const deck of root.querySelectorAll(".deck")) {
        const steps = ["no-count", "no-more", "no-arrow"];
        deck.classList.remove(...steps);
        const title = deck.querySelector(".deck-title");
        for (const step of steps) {
            if (title.scrollWidth > title.clientWidth) deck.classList.add(step);
        }
    }
    for (const row of root.querySelectorAll(".marks")) {
        row.classList.remove("tight", "nodot");
        const cut = () => [...row.children].some(b => b.scrollWidth > b.clientWidth);
        if (row.querySelector("[data-brief]") && cut()) row.classList.add("tight");
        if (cut()) row.classList.add("nodot");
    }
    fitHeads();
    for (const el of root.querySelectorAll(".card-scroll")) fade(el);
    for (const el of root.querySelectorAll(SIDE_ROWS)) edges(el);
    fitForms();
}

// The headword is smaller where its widest word would not fit its line, rather than broken inside
// (headSize): measured in its own font, from the size it is drawn in, again at every fit.
let headRuler;
function fitHeads() {
    for (const el of root.querySelectorAll("[data-head]")) {
        el.dataset.size ??= el.style.fontSize;
        el.style.fontSize = el.dataset.size;
        headRuler ??= document.createElement("canvas").getContext("2d");
        const s = getComputedStyle(el);
        const size = parseFloat(s.fontSize);
        const room = el.clientWidth - parseFloat(s.paddingLeft) - parseFloat(s.paddingRight);
        if (!headRuler || !size || room <= 0) continue;
        headRuler.font = `${s.fontStyle} ${s.fontWeight} ${s.fontSize} ${s.fontFamily}`;
        const widest = Math.max(0, ...el.textContent.trim().split(/\s+/).map(word => headRuler.measureText(word).width));
        const span = el.classList.contains("headword") ? headRuler.measureText(el.textContent).width / 3 : 0;
        const fit = headSize(size, Math.max(widest,span), room);
        if (fit < size) el.style.fontSize = `${fit}px`;
    }
}

const fade = el => el.parentElement.classList.toggle("more", el.scrollTop + el.clientHeight < el.scrollHeight - 1);

// The rows that scroll sideways. Each fades out at an edge with more of it beyond, or a chip cut
// off by the screen edge would not tell that the row scrolls. The fade grows over the first
// SIDE_FADE pixels of the scroll, so it comes and goes with the row instead of popping up.
const SIDE_ROWS = ".flow.tabs, .letters, .themes";
const SIDE_FADE = 24;

function edges(el) {
    const left = Math.max(0, el.scrollLeft);
    const right = Math.max(0, el.scrollWidth - el.clientWidth - el.scrollLeft);
    el.classList.toggle("fade-start", left > 1);
    el.classList.toggle("fade-end", right > 1);
    el.style.setProperty("--fade-l", `${Math.min(SIDE_FADE, left)}px`);
    el.style.setProperty("--fade-r", `${Math.min(SIDE_FADE, right)}px`);
}

addEventListener("resize", fit);
document.fonts?.ready.then(fit);
root.addEventListener("scroll", ev => ev.target.classList?.contains("card-scroll") && fade(ev.target), true);
root.addEventListener("scroll", ev => ev.target.matches?.(SIDE_ROWS) && edges(ev.target), true);
// The letters of the search are set off once results scroll under them.
root.addEventListener("scroll", ev => {
    if (ev.target.dataset?.scroll === "search") ev.target.classList.toggle("scrolled", ev.target.scrollTop > 0);
}, true);
// The cards a word offers stand by it: they go when the card under them moves, not when their
// own list scrolls.
root.addEventListener("scroll", ev => ev.target.closest?.(".card-choice") || closeChoice(), true);

let pending = false;

function schedule() {
    if (pending) return;
    pending = true;
    queueMicrotask(() => {
        pending = false;
        render();
    });
}

// The browser may bring its voices at any time: before the cards are loaded, or under a finger on
// the card. So the card is not drawn anew: only the speaker of an imported one comes or goes.
onVoices(() => {
    if (top().name === "settings") schedule();
    for (const body of root.querySelectorAll("[data-speaks]")) {
        // The deck of a card under the open import dialog may have just been deleted.
        const w = R.word(body.dataset.speaks);
        const shown = body.querySelector(":scope > .gramrow"), speaker = w && importedSpeaker(w);
        if (!speaker) shown?.remove();
        else if (!shown) body.querySelector(":scope > .headword").insertAdjacentHTML("afterend", speaker);
    }
    fit();
});
systemDark.addEventListener("change", schedule);

// The clock on the card ticks once a minute while the page is visible.
setInterval(() => {
    if (document.visibilityState !== "visible") return;
    const now = new Date();
    const time = root.querySelector(".time"), d = root.querySelector(".date");
    if (time) time.textContent = dateFormat(true).format(now);
    if (d) d.textContent = dateFormat(false).format(now);
}, 15000);

// A new day or a due check may be waiting when the app comes back.
document.addEventListener("visibilitychange", () => document.visibilityState === "visible" && schedule());

// --- Actions ---

async function saveUnsavedProgress() {
    try {
        const backup = await import("./anki/library-backup.js");
        return await exportProgress(JSON.stringify(backup.projectScope(unsavedBackup())));
    } catch {
        showSentToast(t("Не удалось сохранить файл."));
        return false;
    }
}

function exportProgress(data) {
    const name = `reci-progress-${new Date().toISOString().slice(0, 10)}.json`;
    const file = new File([data], name, { type: "application/json" });
    return saveBackupFile(file);
}
function offerBackupFile(file) {
    const dialog = document.createElement("dialog");
    const save = document.createElement("button"), cancel = document.createElement("button");
    save.textContent = t("Сохранить всю библиотеку");
    cancel.textContent = t("Отмена");
    cancel.onclick = () => dialog.close();
    save.onclick = () => { dialog.close(); saveBackupFile(file,true); };
    dialog.append(save,cancel);
    dialog.onclose = () => dialog.remove();
    document.body.append(dialog);
    dialog.showModal();
}

async function saveBackupFile(file,fallback = false) {
    // iOS saves files through the share sheet; elsewhere a download does.
    if (navigator.canShare?.({ files: [file] })) {
        try {
            await navigator.share({files:[file]});
            return true;
        } catch (error) {
            if (error.name === "AbortError") return false;
            if (!fallback) throw error;
        }
    }
    downloadBackup(file);
    return true;
}
function downloadBackup(file) {
    const name = file.name;
    const a = document.createElement("a");
    a.href = URL.createObjectURL(file);
    a.download = name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 10000);
}

// Resolves to whether the deck is in use.
function switchDeck(d) {
    if (d === Decks.current()) return Promise.resolve(true);
    // The card on screen belongs to the deck left.
    show = null;
    return R.switchDeck(d.id).then(() => true, () => {
        showSentToast(t("Не удалось загрузить словарь. Проверьте интернет и откройте снова."));
        return false;
    });
}

let importOpen = false, manualImportPending = false;
async function openImport() {

    if (importOpen) { manualImportPending = true; return; }
    importOpen = true;
    try {
        const {openLibraryScreen} = await import("./import-screen.js");
        let study = false;
        const columns = await openLibraryScreen(async publication => {
            await R.importChanged(publication);
            if (publication) {
                show = null;
                if (Decks.pairPending()) Decks.pairChosen();
                study = true;
            }
        },{deck:Decks.current,first:Decks.pairPending,words:() => R.words,favourites:() => R.words.filter(w => R.inCategory(w,"M:fav"))},
            () => VERSION);
        if (study) home();
        if (columns) go("columns", columns);
    } catch { alert(t("Не удалось прочитать или сохранить колоду")); }
    finally {
        importOpen = false;
        if (manualImportPending) { manualImportPending = false; void openImport(); }
        else schedule();
    }
}

const actions = {
    importdeck: () => openImport(),
    back,
    pairtarget: code => {
        pair.native = Decks.pick(code, pair.native).native;
        pair.target = code;
        schedule();
    },
    pairnative: code => {
        pair.native = code;
        schedule();
    },
    pairui: code => {
        setPref("uiLang", code);
        schedule();
    },
    // The choice stays on screen until the cards of the pair chosen are in.
    pairstart: () => {
        pair.loading = true;
        schedule();
        switchDeck(Decks.pick(pair.target, pair.native)).then(ok => {
            pair.loading = false;
            if (ok) Decks.pairChosen();
            schedule();
        });
    },
    categories: () => go("categories"),
    search: () => go("search"),
    settings: () => go("settings"),
    menu: (name, el) => Menu.open(el, menus[name]()),
    settingspage: key => go("settings", key),
    period: i => {
        top().period = Number(i);
        schedule();
    },
    edittheme: () => {
        top().editing = top().editing ? null : Th.winterTheme(prefs);
        schedule();
    },
    picktheme: key => {
        if (key === "auto") chooseTheme("auto", 2);
        else if (Object.hasOwn(Th.winterThemes, key)) chooseTheme(key, 6);
        else chooseTheme("palette", Number(key));
    },
    schools: () => go("schools"),
    shareapp: () => go("shareapp"),
    shareqr: id => go("qr", id),
    ref: arg => openRef(arg),
    topic: arg => go("topic", arg),
    detail: arg => go("detail", arg),
    drills: id => go("drills", id),
    drill: arg => go("drill", arg),
    drillpick: i => {
        const run = top().run, q = run.q;
        if (run.answered) return;
        run.picked = Number(i);
        settleDrill(run, run.picked === q.answer);
    },
    drillnext: () => {
        nextQuestion(top().run);
        stepped = { ...lastTap, at: performance.now() };
        render();
    },
    drillagain: which => {
        const e = top(), [type, id] = e.arg.split("|");
        e.run = startDrill(type, columnFamily({arg:id}), which === "wrong" ? new Set(e.run.wrong) : null);
        render();
    },
    colhide: side => {
        const e = top();
        e.hide = side;
        e.shown = new Set();
        render();
    },
    colshuffle: () => {
        const e = top();
        e.order = List.shuffled(e.order);
        e.shown = new Set();
        render();
    },
    colreveal: key => {
        const e = top();
        if (!e.hide) return;
        if (!e.shown.delete(key)) e.shown.add(key);
        render();
    },
    // The popup of a case in the table of forms: a tap on a case opens it, on the open one closes it.
    case: (arg, el) => caseOpen(top().caseOpen === arg ? null : arg, el === document.activeElement, arg),
    caseref: arg => {
        top().caseOpen = null;
        openRef(arg);
    },
    // A card of the deck searched along, "deck:key".
    other: arg => {
        const at = arg.indexOf(":");
        go("detail", arg.slice(at + 1), null, arg.slice(0, at));
    },
    lemma: (arg, el) => openLemma(arg, el),
    away: (arg, el) => openAway(arg, el),
    learned: (arg, el) => openLearned(arg, el),
    // A card of the deck learned offered on a card only looked at.
    "learned-card": arg => go("detail", arg, null, null),
    list: arg => go("list", arg),
    say: arg => speak(arg),
    examplenote: (arg, el) => noteView.toggle(Decks.current(), el.closest("[data-card]").dataset.card, arg),
    retrynote: (arg, el) => noteView.load(Decks.current(), el.closest("[data-card]").dataset.card, arg),
    sayimported: key => sayImported(R.word(key)),
    word: arg => {
        const e = top();
        openWord(arg, e.name === "detail" ? e.arg : R.current()?.key);
    },
    fav: arg => {
        const w = R.word(arg);
        R.toggleFav(w);
    },
    favorites: () => go("list", "M:fav"),
    rowfav: arg => {
        // A word starred since the list opened keeps its row too.
        top().opened?.add(arg);
        R.toggleFav(R.word(arg));
    },
    tick: arg => {
        // A word ticked or unticked since the list opened keeps its row too.
        top().opened?.add(arg);
        const w = R.word(arg);
        // The card on screen no longer has the answer it was given: the tick replaced it. A
        // second tap that takes a slip back gives the answer back too.
        // Installed workers can serve this UI with a Repo that requires the target.
        const on = w.family ? undefined : R.progress(w).state !== KNOWN;
        afterStudy(R.setLearned(w,on),saved => {
            if (saved && show?.key === arg) show.answered = R.answerOf(w);
        });
    },
    // Asked about and cleared are the same cards, whatever is starred meanwhile.
    clearfav: () => {
        const e = top();
        e.confirm = listWords(e).filter(R.starred).map(w => w.key);
        schedule();
    },
    doclearfav: () => {
        const e = top(), keys = e.confirm;
        e.confirm = null;
        schedule();
        afterStudy(R.clearFavs(keys), saved => {
            if (!saved) return;
            // The rows go at once: a slip was asked about.
            e.opened = null;
            schedule();
            announce(`${categoryName(e.arg)} · ${R.words.filter(R.starred).length}`);
        });
    },
    // The starred cards are a list of one's own: it is learnt on its own straight from the list.
    learnfav: () => afterStudy(R.learnFavOnly(),toCard),
    favback: () => afterStudy(R.learnFavSaved(),toCard),
    reveal: () => {
        if (show) show.revealed = true;
        schedule();
    },
    uncover: () => {
        if (show) show.covered = false;
        schedule();
    },
    check: () => checkTyped(show.typed ?? ""),
    giveup: () => void (openBuilt() || checkTyped("")),
    // A tile that has just come lets no tap through that was meant for the one before it.
    tile: arg => {
        if (!(performance.now() < show?.fresh?.get(Number(arg)))) tapTile(Number(arg));
    },
    // From the keyboard and a screen reader: a finger and a mouse draw.
    cell: arg => {
        const b = board();
        if (!b || Snake.done(b.snake)) return;
        // A letter typed before waits no more, as under a finger.
        clearTimeout(heldTimer);
        b.held = "";
        liftLine(b, Snake.pressCell(b.snake, Number(arg)));
    },
    prev: () => {
        if (leaveBuilt()) return;
        R.step(-1);
        turned = true;
    },
    next: () => {
        if (leaveBuilt()) return;
        R.step(1);
        turned = true;
        const w = R.current();
        // Speech has to start inside the tap.
        if (prefs.autoSpeak && w && !R.isArticle(w) && !R.asksRecall(w)) {
            if (w.family) sayImported(w);
            else speak(w.cyr);
        }
    },
    mark: arg => answer(Number(arg), false),
    familyToggle: id => {
        const ids = R.sectionFamilies().find(f => f.id === id).sections.map(s => s.id);
        const sel = new Set(top().sel), remove = ids.every(key => sel.has(key));
        for (const key of ids) { if (remove) sel.delete(key); else sel.add(key); }
        top().sel = [...sel]; schedule();
    },
    familyExpand: id => {
        const open = top().openFamilies ?? [];
        top().openFamilies = open.includes(id) ? open.filter(key => key !== id) : [...open,id];
        schedule();
    },
    toggle: arg => {
        const e = top();
        e.sel = e.sel.includes(arg) ? e.sel.filter(x => x !== arg) : [...e.sel, arg];
        schedule();
    },
    order: arg => {
        top().order = Number(arg);
        schedule();
    },
    learn: () => {
        const e = top();
        if (!e.sel.length) return;
        afterStudy(R.setCategories(e.sel,e.order),saved => { if (saved !== false && e === top()) back(); });
    },
    // The letter goes in where the cursor is, and the field keeps the keyboard up.
    letter: arg => {
        const input = root.querySelector('[data-input="search"]');
        input.setRangeText(arg, input.selectionStart, input.selectionEnd, "end");
        input.dispatchEvent(new Event("input", { bubbles: true }));
        // A keyboard put away stays away: the letters can be typed without it.
        if (searchTakesFocus()) input.focus();
    },
    // The field is emptied as if by the keyboard, so the results follow; it keeps the focus.
    clear: arg => {
        const input = root.querySelector(`[data-input="${arg}"]`);
        input.value = "";
        input.dispatchEvent(new Event("input", { bubbles: true }));
        input.focus();
    },
    // The letters slide in from the right and the results make room below them; the cursor stays.
    keys: () => {
        const open = !prefs.searchKeys;
        keepPref("searchKeys", open);
        root.querySelector("[data-keys-wrap]").classList.toggle("open", open);
        // The same button, so a keyboard user keeps the focus on it.
        const button = root.querySelector('[data-act="keys"]');
        button.classList.toggle("on", open);
        button.setAttribute("aria-expanded", open);
        button.setAttribute("aria-label", open ? t("Скрыть буквы") : t("Показать буквы"));
        // The icon also brings back a keyboard put away. The field may have kept the focus: it is
        // the focus coming that brings the keyboard.
        if (!searchTakesFocus()) {
            const input = root.querySelector('[data-input="search"]');
            input.blur();
            input.focus();
            keepPref("searchIme", true);
        }
    },
    // The settings of the search redraw the screen, which searches again from its first rows.
    dir: arg => {
        Object.assign(top(), { sections: undefined, more: {} });
        setPref("searchDir", arg);
    },
    kind: arg => {
        const off = new Set(SC.offTypes(prefs.searchOff));
        if (off.has(arg)) off.delete(arg);
        else off.add(arg);
        Object.assign(top(), { sections: undefined, more: {} });
        setPref("searchOff", SC.TYPES.filter(x => off.has(x)).join(","));
    },
    intext: () => {
        Object.assign(top(), { sections: undefined, more: {} });
        setPref("searchInText", !prefs.searchInText);
    },
    more: arg => {
        const e = top();
        e.more[arg] = (e.more[arg] ?? 0) + MORE_ROWS;
        showResults(e);
    },
    tab: arg => {
        Object.assign(top(), { tab: Number(arg), q: "" });
        schedule();
    },
    cardmode: arg => setPref("cardMode", Number(arg)),
    activesize: arg => setPref("activeSize", [10, 15, 20, 30][Number(arg)]),
    answering: way => setPref("answerWays", Ways.tapped(prefs.answerWays, way)),
    usemarks: () => setPref("useMarks", !prefs.useMarks),
    reviewknown: () => setPref("reviewKnown", !prefs.reviewKnown),
    theme: browseTheme,
    wintertheme: browseTheme,
    autotheme: () => browseTheme("auto"),
    alphabet: arg => setPref("latinFirst", arg === "1"),
    bothscripts: () => setPref("showBothScripts", !prefs.showBothScripts),
    accents: arg => setPref("accentMode", Number(arg)),
    stressplace: arg => setPref("accentMode", Number(arg) + 1),
    accentkey: () => setPref("accentKey", !prefs.accentKey),
    autospeak: () => setPref("autoSpeak", !prefs.autoSpeak),
    testvoice: () => speak(Decks.greeting()),
    rescueProgress: saveUnsavedProgress,
    export: async () => {

        try {
            const backup = await import("./anki/library-backup.js");
            await backup.ready();
            await exportProgress(JSON.stringify(backup.scopedBackup(Decks.languageStore(backupScope(top())))));
        } catch { showSentToast(t("Не удалось сохранить файл.")); }
    },
    fullExport: async () => {

        try {
            const backup = await import("./anki/library-backup.js");
            offerBackupFile(new File([await backup.exportLibrary()],"reci.recibackup",{type:"application/zip"}));
        } catch { showSentToast(t("Не удалось сохранить файл.")); }
    },
    fullRestore: () => root.querySelector('[data-input="libraryfile"]')?.click(),
    import: () => root.querySelector('[data-input="importfile"]')?.click(),
    attach: () => root.querySelector('[data-input="picture"]')?.click(),
    unattach: form => {
        URL.revokeObjectURL(top()[form].image.url);
        top()[form].image = null;
        schedule();
    },
    reset: () => {
        top().confirm = true;
        schedule();
    },
    cancel: () => {
        Object.assign(top(), { confirm: false, articles: null, switchTo: null });
        schedule();
    },
    // The file is made before the switch, from the progress in memory.
    switchsave: async () => {
        const screen = top(), destination = screen.switchTo;
        if (await saveUnsavedProgress() && top() === screen && screen.switchTo === destination && destination)
            actions.switchdrop();
    },
    switchdrop: () => {
        const d = top().switchTo;
        top().switchTo = null;
        switchDeck(d).then(schedule);
    },
    articles: arg => {
        if (!R.hiddenArticles(arg)) return;
        top().articles = arg;
        schedule();
    },
    showagain: () => {
        const e = top();
        R.showArticlesAgain(e.articles);
        e.articles = null;
    },
    closenotice: () => {
        T.closeNotice();
        schedule();
    },
    howto: () => go("howto"),
    // Every tour waits again; the card tour starts on the card.
    showtours: () => {
        Tour.again();
        Tour.startOnCard();
        home();
    },
    // «Показать на экране ›» in the help: the screen of the tour, and its tour on it.
    showtour: id => {
        if (id === Tours.CARD) {
            Tour.startOnCard();
            return home();
        }
        const to = screenOf(id);
        if (to) go(to[0], to[1], id);
    },
    // The article on the marks, or a short key in the decks without the reference.
    legend: () => {
        if (R.topic("stress")) return go("topic", "stress");
        top().legend = true;
        schedule();
    },
    closelegend: () => {
        top().legend = false;
        schedule();
    },
    report: arg => {
        const r = top().report = { key: arg, problem: null, text: "", email: T.state.email, error: "", image: null, imageError: false };
        if (R.word(arg)?.family) prefillImported(R.word(arg), r);
        schedule();
    },
    reportraw: () => {
        const s = top().report.imported;
        s.rawOn = !s.rawOn;
        schedule();
    },
    reportrawopen: () => {
        const s = top().report.imported;
        s.rawOpen = !s.rawOpen;
        schedule();
    },
    problem: arg => {
        top().report.problem = arg;
        schedule();
    },
    sendreport: () => {
        const r = top().report;
        const w = R.word(r.key);
        if (!w || !r.problem || r.busy) return;
        if (w.family) {
            // The parts sent along say what is wrong: a comment may be left out.
            if (!checkEmail(r)) return;
            const s = r.imported, imported = {};
            for (const [k, v] of [["deck", s.deck], ["source", s.source], ["type", s.type], ["raw", s.rawOn ? s.raw : ""]]) if (v.trim()) imported[k] = v.trim();
            top().report = null;
            send({ kind: "card", text: r.text.trim(), card: { key: cut(s.key, 120), word: cut(w.cyr, 120), problem: r.problem, imported }, ...picture(r) }, r.email.trim());
            return;
        }
        if (!r.text.trim()) {
            r.error = t("Напишите, что не так");
            return schedule();
        }
        if (!checkEmail(r)) return;
        const card = { key: w.key.slice(0, 120), word: w.cyr.slice(0, 120), problem: r.problem, latin: prefs.latinFirst, stress: prefs.accentMode, deck: Decks.current().id };
        top().report = null;
        send({ kind: "card", text: r.text.trim(), card, ...picture(r) }, r.email.trim());
    },
    write: () => {
        top().write = { text: "", email: T.state.email, error: "", image: null, imageError: false };
        schedule();
    },
    sendwrite: () => {
        const f = top().write;
        if (f.busy) return;
        if (!f.text.trim()) {
            f.error = t("Напишите сообщение");
            return schedule();
        }
        if (!checkEmail(f)) return;
        top().write = null;
        send({ kind: "app", text: f.text.trim(), ...picture(f) }, f.email.trim());
    },
    sendcrash: () => {
        const text = crashOffer;
        crashOffer = null;
        T.clearCrash();
        send({ kind: "crash", text }, "");
    },
    closenews: () => {
        news = [];
        schedule();
    },
    dropcrash: () => {
        crashOffer = null;
        T.clearCrash();
        schedule();
    },
    closeform: () => {
        Object.assign(top(), { report: null, write: null, whatSent: false, forget: false, help: false });
        schedule();
    },
    stats: () => {
        T.setEnabled(!T.state.enabled);
        schedule();
    },
    whatsent: () => {
        top().whatSent = true;
        schedule();
    },
    forgetask: () => {
        top().forget = true;
        schedule();
    },
    forgetno: () => {
        top().forget = false;
        schedule();
    },
    forgetyes: async () => {
        top().forget = false;
        schedule();
        const ok = await T.forget();
        showSentToast(ok ? t("Данные удалены с сервера") : t("Не удалось связаться с сервером. Попробуйте позже"));
    },
    help: () => {
        top().help = true;
        schedule();
    },
    // The share sheet where the browser has one; elsewhere the text goes to the clipboard.
    share: async () => {
        T.count("opened", "share");
        if (navigator.share) {
            navigator.share({ title: "НЕРодная речь", text: S.shareText() }).catch(() => {});
            return;
        }
        try {
            await navigator.clipboard.writeText(S.shareText());
            showSentToast(t("Текст со ссылками скопирован"));
        } catch {
            showSentToast(t("Не получилось скопировать"));
        }
    },
    // The link of the code on the screen alone, the same way.
    shareurl: async () => {
        const x = S.target(top().arg);
        if (!x) return;
        T.count("opened", "share");
        if (navigator.share) {
            navigator.share({ url: x.url }).catch(() => {});
            return;
        }
        try {
            await navigator.clipboard.writeText(x.url);
            showSentToast(t("Ссылка скопирована"));
        } catch {
            showSentToast(t("Не получилось скопировать"));
        }
    },
    rate: () => T.count("opened", "rate"),
    star: () => T.count("opened", "star"),
    doreset: () => {
        afterStudy(R.resetAll(),saved => {
            Object.assign(top(), {confirm:false,msg:t(saved === false ? "Не удалось сохранить изменения в колоде" : "Прогресс сброшен.")});
            if (saved !== false) R.resetPosition();
        });
    },
};

function countAnswer(w, a, learnedNow) {
    if (R.isArticle(w)) T.count("answers", a === KNOWN ? "hide" : "later");
    else T.count("answers", learnedNow ? "long" : a === KNOWN ? "know" : "dontknow");
}

// history.go(0) would reload the page on the card screen.
function toCard(saved) {
    if (saved !== false && stack.length > 1) history.go(1 - stack.length);
}

function afterStudy(result,complete) {
    if (result instanceof Promise) result.then(complete);
    else complete(result);
}

async function answer(a, learnedNow, leaving = false) {
    const e = top(), detail = e.name === "detail", showing = show;
    if (!detail && !showing) return;
    const w = R.word(detail ? e.arg : showing.key);
    // The library writes the showing first anyway: a card that is left does not wait for it.
    if (!detail && w.family && !leaving) {
        const first = showing.impression;
        if (!await first && first === showing.impression) showing.impression = recordImpression(w);
        if (!await showing.impression || show !== showing || top() !== e) return;
    }
    const check = R.isDue(R.shownProgress(w));
    afterStudy(R.answer(w,a,learnedNow),saved => {
        if (!saved && w.family) return;
        if (saved) countAnswer(w,a,learnedNow);
        if (e !== top() || !detail && show !== showing) return;
        if (detail) {
            e.answered = a;
            e.learned = learnedNow;
        } else {
            show.answered = a;
            show.revealed = true;
            if (learnedNow) {
                showLearnedToast(check);
                R.step(1);
            }
        }
        schedule();
    });
}

const longActions = {
    learned: () => answer(KNOWN, true),
    list: el => go("list", el.dataset.arg),
    favorites: () => go("list", "M:fav"),
    colcard: el => {
        const row = columnRows(columnFamily(top())).find(r => r.key === el.dataset.arg);
        go("detail", List.cardKey(row, listDictionary(), Decks.current().target));
    },
};

// What a hold does, from a finger, a mouse or the keyboard.
const runLong = el => longActions[el.dataset.long]?.(el);

// Enter follows a link in a card's text, as it does a native link; Escape closes the cards a
// word offers and goes back to the word.
root.addEventListener("keydown", ev => {
    if (ev.key === "Enter" && ev.target.matches?.('[role="link"][data-act]')) {
        ev.preventDefault();
        ev.target.click();
    } else if (ev.key === "Escape" && root.querySelector(".card-choice")) {
        const from = root.querySelector(".card-choice").dataset.from;
        closeChoice();
        root.querySelector(`[data-act="lemma"][data-arg="${CSS.escape(from)}"]`)?.focus();
    }
});

// Enter checks the typed word; once it is answered or put together, Enter turns the card. One
// listener for both: the check takes the field away, and the same key would reach a second one from
// the page. The Enter that accepts a word of a Japanese or Chinese keyboard is not one: Safari sends
// it when the composition is over, and only its code 229 tells.
document.addEventListener("keydown", ev => {
    if (ev.key !== "Enter" || ev.isComposing || ev.keyCode === 229) return;
    // Held since it answered a question, it would go on from it: the button has the focus by then.
    if (ev.repeat) return void (ev.target.dataset?.act === "drillnext" && ev.preventDefault());
    const turns = top().name === "card" && !top().report && !Tour.running() && (ev.target === document.body
        ? builtLetters() || show?.verdict && show.answered !== null : builtLetters() && ev.target.closest?.(".letter-snake, .letter-tiles"));
    if (ev.target.dataset?.input === "typed") actions.check();
    else if (turns) justStepped() || actions.next();
    else return;
    ev.preventDefault();
});

// The tiles and the snake are taken from the keyboard as well, whatever has the focus but a field.
document.addEventListener("keydown", ev => {
    if (ev.isComposing || ev.repeat || (ev.ctrlKey || ev.altKey || ev.metaKey) && !ev.getModifierState("AltGraph")) return;
    if (ev.target.closest?.("input, textarea, select, dialog, .modal")) return;
    const b = board();
    // Space is also what presses the button in focus, and what scrolls the card.
    const gap = Tiles.isGap(ev.key) && b?.snake.word.units.includes(ev.key) && !(ev.key === " " && ev.target.closest?.("button, a, [tabindex]"));
    if (!gap && !/^[\p{L}1-9]\p{M}*$/u.test(ev.key)) return;
    if (Tour.running() || !(b ? !b.stroke && !Snake.done(b.snake) : top().name === "card" && !top().report && show?.tiles) || !root.querySelector(".letter-snake, .letter-tiles") || root.querySelector(".modal")) return;
    ev.preventDefault();
    typeLetter(ev.key);
});

// Arrows move within a group of radio chips and choose, as in a native radio group.
root.addEventListener("keydown", ev => {
    const radio = ev.target.closest?.('[role="radio"]');
    const step = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[ev.key];
    if (!radio || !step) return;
    const all = [...radio.closest('[role="radiogroup"]').querySelectorAll('[role="radio"]')];
    const next = all[(all.indexOf(radio) + step + all.length) % all.length];
    ev.preventDefault();
    next.focus();
    next.click();
});

// The popup of a case closes on a tap anywhere but on it or on a case, and on Escape.
root.addEventListener("click", ev => {
    if (top().caseOpen && !ev.target.closest?.(".case-pop, .case-name")) caseOpen(null, false);
});
document.addEventListener("keydown", ev => {
    if (ev.key !== "Escape" || !top().caseOpen || Tour.running()) return;
    ev.preventDefault();
    caseOpen(null, true, top().caseOpen);
});

// Long press: a timer started on touch, cancelled when the finger moves or lifts.
const HOLD_MS = 550;
const LATE_MS = 50;
let pressTimer = 0;
let pressGesture = null;
let longFired = false;
// The selection as a press found it: a click that ends with another one selected text.
let selectedAtPress = "";

// A finger or a mouse button is down: the context menu it brings belongs to the long press.
let pressing = false;

root.addEventListener("pointerdown", ev => {
    // Some browsers send no click after a long press, so the flag must not outlive the gesture.
    longFired = false;
    pressing = true;
    selectedAtPress = getSelection().toString();
    // A letter button must not take the focus from the search field and close the keyboard.
    if (ev.target.closest(".letter, .keys-toggle, .field-clear")) ev.preventDefault();
    // Nor a chip or «Ещё» of the search while the keyboard is up: the user did not put it away.
    if (keyboardUp && ev.target.closest("[data-act=dir], [data-act=kind], [data-act=intext], [data-act=more]")) ev.preventDefault();
    // A drag that starts on a focusable word selects nothing in Chrome: the word leaves the
    // keyboard's order for the press only, so the drag selects as on any other text.
    const word = ev.target.closest(".lw[tabindex]");
    if (word) {
        word.removeAttribute("tabindex");
        const back = () => word.setAttribute("tabindex", "0");
        window.addEventListener("pointerup", back, { once: true });
        window.addEventListener("pointercancel", back, { once: true });
    }
    // A new press ends the one before, its timer too: a finger down elsewhere before the first
    // lifted would else leave that hold to fire.
    pressGesture?.abort();
    clearTimeout(pressTimer);
    const el = ev.target.closest("[data-long]");
    if (!el) return;
    const [x, y] = [ev.clientX, ev.clientY];
    const fire = () => {
        longFired = true;
        navigator.vibrate?.(20);
        runLong(el);
    };
    // A page busy for a while (the words of the cards are looked up once in an idle moment, and
    // that takes a second on a slow phone) handles a press late, and its timer later still. A
    // finger lifted meanwhile waits behind the timer, so a late timer does not decide: it waits a
    // moment more, for the lift to come first if there is one. The lift decides by the times of
    // the events, which are those of the finger. A finger still down holds from its touch, not
    // from the moment the page saw it; but a press seen when its hold is due or nearly so waits
    // that moment too, or its timer could run before a lift queued behind the press.
    let due = Math.max(ev.timeStamp + HOLD_MS, performance.now() + LATE_MS);
    const timer = () => {
        if (performance.now() - due > LATE_MS) {
            due = performance.now() + LATE_MS;
            pressTimer = setTimeout(timer, LATE_MS);
        } else fire();
    };
    pressTimer = setTimeout(timer, due - performance.now());
    // The listeners of a press end with it, or with the next press if it ended outside the page.
    const gesture = (pressGesture = new AbortController());
    const cancel = e2 => {
        // Only this finger moves or lifts this press.
        if (e2.pointerId !== ev.pointerId) return;
        if (e2.type === "pointermove" && Math.hypot(e2.clientX - x, e2.clientY - y) < 10) return;
        clearTimeout(pressTimer);
        gesture.abort();
        if (e2.type === "pointerup" && !longFired && e2.timeStamp - ev.timeStamp >= HOLD_MS) fire();
    };
    for (const t of ["pointermove", "pointerup", "pointercancel"]) root.addEventListener(t, cancel, { signal: gesture.signal });
});

// A tap on a word whose text moves under the finger: the note on an example comes in above it, or the
// screen is drawn anew. The browser gives the click to what is under the finger at the lift, another
// word or none. The finger is followed on the screen, and the tap is that of the word it went down on.
let wordPress = null;
// The click that comes after such a tap, or after a line drawn with a mouse or a pen.
let clickSpent = false;

const copiesOf = el => [...root.querySelectorAll(`[data-act="${el.dataset.act}"][data-arg="${CSS.escape(el.dataset.arg)}"]`)];
const scrollOf = el => el.closest("[data-scroll]")?.scrollTop ?? 0;

root.addEventListener("pointerdown", ev => {
    clickSpent = false;
    const el = ev.target.closest(".lw, .fw");
    wordPress = null;
    if (!el || !ev.isPrimary || ev.button) return;
    const { left, top: y } = el.getBoundingClientRect(), copies = copiesOf(el);
    // What comes in stands above the word more often than below: its copies are counted from the last.
    wordPress = { el, left, y, scroll: scrollOf(el), copy: copies.indexOf(el) - copies.length, screen: top(), down: ev };
});

window.addEventListener("pointermove", ev => {
    const down = wordPress?.down;
    if (ev.pointerId === down?.pointerId && Math.hypot(ev.clientX - down.clientX, ev.clientY - down.clientY) >= 10) wordPress = null;
});
window.addEventListener("pointercancel", () => (wordPress = null));
window.addEventListener("pointerup", ev => {
    const p = wordPress;
    if (ev.pointerId !== p?.down.pointerId) return;
    wordPress = null;
    if (longFired || ev.timeStamp - p.down.timeStamp >= HOLD_MS || top() !== p.screen) return;
    const el = p.el.isConnected ? p.el : copiesOf(p.el).at(p.copy);
    if (!el) return;
    const { left, top: y } = el.getBoundingClientRect();
    // The click finds a word that stands where it was. A scroll moved the text, or a selection was made.
    if (el === p.el && left === p.left && y === p.y || Math.abs(scrollOf(el) - p.scroll) >= 1) return;
    const sel = getSelection();
    if (!sel.isCollapsed && sel.toString() !== selectedAtPress) return;
    clickSpent = true;
    onShownDeck(() => actions[el.dataset.act](el.dataset.arg, el));
});
// One from the keyboard (detail 0) is no part of the press.
window.addEventListener("click", ev => {
    if (!clickSpent || !ev.detail) return;
    clickSpent = false;
    ev.preventDefault();
    ev.stopPropagation();
}, true);

// --- A line drawn through a field of letters ---

// The finger may leave the field and come back, and a redraw of the screen replaces the cells under
// it: so the window follows it, not the field.
let drawing = null;

root.addEventListener("pointerdown", ev => {
    if (!ev.target.closest(".letter-snake") || drawing || !ev.isPrimary || ev.button) return;
    const b = board();
    if (!b || Snake.done(b.snake)) return;
    const line = Snake.press(b.snake, ...placeOf(ev, b));
    if (!line) return;
    clearTimeout(heldTimer);
    drawing = { id: ev.pointerId, board: b };
    Object.assign(b, { stroke: line, held: "" });
    drawLine(b);
});

// The last letter ends the line without a lift.
function drawLine(b) {
    if (Snake.complete(b.snake, b.stroke.trail)) liftLine(b, { ...b.stroke, again: false });
    else redrawSnake(b);
}

const strokeOf = ev => (ev.pointerId === drawing?.id && board() === drawing.board && drawing.board.stroke && root.querySelector(".letter-snake") ? drawing.board : null);

window.addEventListener("pointermove", ev => {
    const b = strokeOf(ev);
    if (!b) return;
    const before = b.stroke.trail, moves = ev.getCoalescedEvents?.() ?? [];
    for (const e of moves.length ? moves : [ev]) b.stroke = Snake.follow(b.snake, b.stroke, ...placeOf(e, b));
    if (b.stroke.trail !== before) drawLine(b);
});
// A finger the system took away gave no answer, so it made no mistake.
for (const type of ["pointerup", "pointercancel"]) window.addEventListener(type, ev => {
    const b = strokeOf(ev);
    if (ev.pointerId !== drawing?.id) return;
    drawing = null;
    if (type === "pointerup" && ev.pointerType !== "touch") clickSpent = true;
    if (!b) return;
    if (type === "pointerup") return void liftLine(b, b.stroke);
    b.stroke = null;
    redrawSnake(b);
});

// The arrows of the keyboard go from cell to cell.
root.addEventListener("keydown", ev => {
    const field = ev.target.closest(".letter-snake"), by = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[ev.key], b = board();
    if (!field || !by || !b || ev.ctrlKey || ev.altKey || ev.metaKey) return;
    ev.preventDefault();
    const { cols, rows } = b.snake, at = Number(ev.target.dataset.arg), x = at % cols + by[0], y = Math.floor(at / cols) + by[1];
    if (x < 0 || y < 0 || x >= cols || y >= rows) return;
    ev.target.tabIndex = -1;
    const el = cellEls()[y * cols + x];
    el.tabIndex = 0;
    el.focus();
});

// A button may be released outside the page.
for (const t of ["pointerup", "pointercancel"]) window.addEventListener(t, () => (pressing = false));

// The keyboard has no long press: Shift+F10 or the menu key on the button does what a hold does.
// Chrome on a phone sends a context menu during a long touch too; that one is left to the timer,
// or the action would run twice.
root.addEventListener("contextmenu", ev => {
    const el = ev.target.closest("[data-long]");
    if (!el) return;
    ev.preventDefault();
    if (pressing || longFired) return;
    runLong(el);
});

// Text copied from the app leaves its stress marks behind: pasted elsewhere they only get in the way.
// A field's own text is copied as it is.
document.addEventListener("copy", ev => {
    if (ev.target.closest?.("input, textarea, .import-dialog, [data-imported-text]")) return;
    const text = getSelection().toString();
    const plain = D.copied(text);
    if (plain === text) return;
    ev.clipboardData.setData("text/plain", plain);
    ev.preventDefault();
});

root.addEventListener("click", ev => {
    // A tap anywhere closes the cards a word offers; on one of them, it opens it.
    const choice = root.querySelector(".card-choice");
    if (choice && !choice.contains(ev.target) && ev.target.closest?.("[data-act]")?.dataset.arg !== choice.dataset.from) closeChoice();
    if (longFired) {
        longFired = false;
        ev.preventDefault();
        return;
    }
    const el = ev.target.closest("[data-act]");
    if (!el) return;
    // The end of a selection made on a button's text, by a drag or a double click, is no tap on
    // the button. A click from the keyboard (detail 0) always is.
    const sel = getSelection();
    if (ev.detail > 0 && !sel.isCollapsed && el.contains(sel.anchorNode) &&
        (ev.detail > 1 || sel.toString() !== selectedAtPress)) return;
    onShownDeck(() => actions[el.dataset.act]?.(el.dataset.arg, el));
});

// Runs with the deck of the card on screen: on a card of another deck, with its cards and its
// languages.
function onShownDeck(run) {
    const o = top().deck && R.heldDeck(top().deck);
    if (o) R.viewAs(o, run);
    else run();
}

// The field keeps its focus: only the line of what goes along follows it.
function reportPart(key, v) {
    const r = top().report;
    r.imported[key] = v;
    const line = root.querySelector("[data-report-sent]");
    if (line) line.textContent = reportSent(r);
}

const inputs = {
    typed: v => (show.typed = v),
    reporttext: v => (top().report.text = v),
    reportemail: v => (top().report.email = v),
    reportdeck: v => reportPart("deck", v),
    reportsource: v => reportPart("source", v),
    reporttype: v => reportPart("type", v),
    writetext: v => (top().write.text = v),
    writeemail: v => (top().write.email = v),
    search: v => (top().q = v),
    list: v => (top().q = v),
    grammar: v => (top().q = v),
};

root.addEventListener("input", ev => {
    const name = ev.target.dataset.input;
    if (name === "wordsize") {
        // Only the label follows the slider; the setting is stored when it is released.
        const v = Number(ev.target.value);
        document.documentElement.style.setProperty("--word-size", v + "px");
        document.documentElement.style.setProperty("--card-scale", String(cardScale(v)));
        const label = root.querySelector("[data-size-label]");
        if (label) label.textContent = t("Размер шрифта: %d", v);
        const sample = root.querySelector(".size-sample");
        if (sample) sample.style.fontSize = v * 0.6 + "px";
        return;
    }
    if (name === "glassblur") {
        // The preview follows the slider at once; the setting is stored when it is released.
        const v = Number(ev.target.value);
        document.documentElement.style.setProperty("--glass-blur", glassFilter(v));
        const label = root.querySelector("[data-glass-value]");
        if (label) label.textContent = String(v);
        return;
    }
    if (name === "glassdim") {
        const v = Number(ev.target.value);
        for (const [k, x] of Object.entries(dimVars(v))) document.documentElement.style.setProperty("--" + k, x);
        const label = root.querySelector("[data-glass-dim-value]");
        if (label) label.textContent = String(v);
        return;
    }
    if (!inputs[name]) return;
    inputs[name](ev.target.value);
    ev.target.closest(".field")?.querySelector(".field-clear")?.toggleAttribute("hidden", !ev.target.value);
    const counter = root.querySelector(`[data-counter="${name}"]`);
    if (counter) counter.textContent = counterText(ev.target.value.length, ev.target.maxLength);
    // Re-render only the results, so the field keeps focus and the keyboard stays up.
    const e = top();
    if (name === "search") {
        e.more = {};
        runSearch(e);
        // New hits start at the top: a letter can be typed over scrolled ones.
        root.querySelector("[data-scroll=search]").scrollTop = 0;
        showResults(e);
        showKeyRows(e);
        return;
    }
    const results = root.querySelector("[data-results]");
    if (results) results.innerHTML = { list: listResults, grammar: grammarResults }[name](e);
});

// Another language learned has its own progress, and what the browser did not store of this
// one is lost: the user may save it to a file first.
function askSwitch(d) {
    if (unsaved() && Decks.store(d.id) !== Decks.store(Decks.current().id)) {
        top().switchTo = d;
        schedule();
    } else {
        switchDeck(d);
    }
}

// The menus of the screens, by the name of the button that opens them, as menu.js takes them.
const named = (values, name) => values.map(v => [v, name(v)]);
const menus = {
    target: () => ({ title: t("Учу"), options: named(Decks.targets(), Decks.name), value: Decks.current().target,
        pick: v => askSwitch(Decks.pickLearned(v)) }),
    native: () => ({ title: t("Перевод на"), options: named(Decks.natives(Decks.current().target), Decks.name), value: Decks.current().native,
        pick: v => askSwitch(Decks.pick(Decks.current().target, v)) }),
    uilang: () => ({ title: t("Язык интерфейса"), options: named(Decks.UI_LANGS, Decks.uiName), value: prefs.uiLang,
        pick: v => setPref("uiLang", v) }),
    // The deck learned is no choice of a pair: the search follows it again.
    searchpair: () => ({ title: t("Словарь поиска"), options: Decks.searchPairs().map(d => [d.id, pairName(d)]), value: Decks.searched().id,
        pick: v => {
            Object.assign(top(), { sections: undefined, more: {} });
            setPref("searchPair", v === Decks.learned().id ? null : v);
        } }),
    backup: () => ({ title: t("Язык совместимого файла"), options: named([...new Set(Decks.all.map(d => d.target))], Decks.name), value: backupScope(top()),
        pick: v => {
            top().backupLanguage = v;
            schedule();
        } }),
};

document.addEventListener("keydown", Menu.openByArrow);

root.addEventListener("change", async ev => {
    const name = ev.target.dataset.input;
    if (name === "wordsize") setPref("wordSize", Number(ev.target.value));
    if (name === "glassblur") setPref("glassBlur", Number(ev.target.value));
    if (name === "glassdim") setPref("glassDim", Number(ev.target.value));
    if (name === "picture") {
        const file = ev.target.files?.[0];
        const f = top()[ev.target.dataset.form];
        if (!file || !f) return;
        Object.assign(f, { busy: true, imageError: false });
        schedule();
        // Loaded on first use: a start without network must not need it. Whatever fails, the form
        // must not stay busy: sending waits for it.
        try {
            const { jpegOf } = await import("./picture.js");
            f.image = await jpegOf(file);
        } catch {
            f.image = null;
        } finally {
            Object.assign(f, { busy: false, imageError: !f.image });
            schedule();
        }
    }
    if (name === "libraryfile") {
        const file = ev.target.files?.[0];
        if (!file) return;
        try {
            const backup = await import("./anki/library-backup.js");
            if (file.size > backup.limit) throw Error("limit");
            const archive = await backup.readLibrary(file,true);
            if (!confirm(t("Заменить всю библиотеку?")+" "+t("Карточек: %d",archive.data.count))) return;
            await backup.restoreLibrary(archive);
            location.reload();
        } catch { showSentToast(t("Это не файл с прогрессом.")); }
    }
    if (name === "importfile") {
        const file = ev.target.files?.[0];
        if (!file) return;
        try {
            if (file.size > 64*1024*1024) throw Error("limit");
            const raw = await file.text();
            const parsed = (await import("./anki/library-backup.js")).parseScope(raw);
            const tag = backupScope(top());
            if (!confirm(t("Заменит прогресс на этом устройстве")+" · "+Decks.name(tag)+" · "+
                t("Карточек: %d",Object.keys(parsed.progress).length))) return;
            const backup = await import("./anki/library-backup.js");
            await backup.restoreProjection(Decks.languageStore(tag),parsed);
            location.reload();
            return;
        } catch {
            top().msg = t("Это не файл с прогрессом.");
        }
        schedule();
    }
});

// The "image" field of a message, from a form's picture.
const picture = f => (f.image ? { image: { type: f.image.type, data: f.image.data } } : {});

function checkEmail(f) {
    const email = f.email.trim();
    if (!email || T.isEmail(email)) return true;
    f.error = t("Проверьте адрес почты");
    schedule();
    return false;
}

async function send(message, email) {
    schedule();
    const sent = await T.sendFeedback(message, email, VERSION);
    showSentToast(sent ? t("Спасибо! Сообщение отправлено") : t("Сообщение уйдёт, когда появится интернет"));
}

const learnedCount = () => R.words.reduce((n, w) => n + (!w.family && R.progress(w).state === KNOWN ? 1 : 0), 0);

function sendStats() {
    T.sendPing(VERSION, learnedCount()).then(sent => sent && top().name === "settings" && schedule());
    T.flush().then(() => top().name === "settings" && schedule());
}

document.addEventListener("visibilitychange", () => document.visibilityState === "visible" && sendStats());
window.addEventListener("online", () => T.flush());

export async function start() {
    // Not before: the deck picked on a first start changes the settings while the cards load.
    T.useStudyCategories(R.categories);
    // Only an arriving deck opens «Мои колоды» by itself; an import left over waits there.
    if (/^#import(?:-error)?=/.test(location.hash)) void openImport();
    // Listing the imports drops those older than a day, files of many megabytes.
    import("./import-inbox.js").then(inbox => inbox.jobs()).catch(() => {});
    window.addEventListener("hashchange",() => {
        if (/^#import(?:-error)?=/.test(location.hash)) void openImport();
    });
    onChange(schedule);
    // A reload starts on the card. The entries of the screens before it are left behind, or Back
    // would go through them with nothing to show for it. A tour has one over its screen.
    const left = (history.state?.depth ?? 1) - 1 + (history.state?.tour ? 1 : 0);
    if (left) {
        rewinding = true;
        history.go(-left);
    } else {
        history.replaceState({ depth: 1 }, "");
    }
    crashOffer = T.pendingCrash();
    // Showing the first card already counts as progress.
    W.begin(VERSION, !hasProgress());
    // Messages do not wait for the news, as the statistics do.
    T.flush();
    const told = fetch(R.ASSETS + "whatsnew.json").then(r => r.json()).then(all => {
        news = W.check(all, VERSION);
        if (news.length) schedule();
    }).catch(() => {});
    // Once the first card is drawn: the ping waits for its notice and counts the card.
    told.then(sendStats);
    Tours.start();
    Tour.init({
        root,
        depth: () => stack.length,
        // Nothing else on screen: the choice of the languages, the report of a crash, the news.
        scene: () => ({ choosing: Decks.pairPending(), crash: crashOffer !== null, news: news.length > 0, ready: !!R.current() || R.exhausted, busy: Decks.pairPending() || crashOffer !== null || news.length > 0 }),
        screen: () => (Decks.pairPending() ? pair : top()),
        current: () => R.current(),
        redraw: schedule,
        // The word of an example waits for the cards the words open.
        pending: id => id === "card.word" && !!Tour.demoWord() && cardLinks?.key !== Tour.demoWord().key,
        // The screen is drawn anew as if just opened, where the tour left its scroll: the search
        // takes the focus back.
        ended: () => {
            saveScroll(top());
            rendered = null;
        },
    });
    fetch(R.ASSETS + "tours.json").then(r => r.json()).then(c => Tour.loaded(c)).catch(() => {});
    // After the news, so that the card tour never comes under them.
    Promise.allSettled([told]).then(() => Tour.newsDone());
    // Only the help shows it.
    fetch(R.ASSETS + "tutorial.json").then(r => r.json()).then(c => {
        tutorial = c;
        if (top().name === "howto") schedule();
    }).catch(() => {});
    render();
}
