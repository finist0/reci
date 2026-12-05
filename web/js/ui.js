// The screens, ported from the Compose UI (ui/*.kt). Each screen renders to HTML; taps are
// dispatched through data-act attributes.

import * as D from "./data.js";
import * as R from "./repo.js";
import * as Decks from "./decks.js";
import { t, plural, primary, native } from "./decks.js";
import { prefs, setPref, setPrefs, keepPref, onChange, exportData, hasProgress, seenWords, unsaved, DONT_KNOW, UNSURE, KNOWN } from "./store.js";
import { speak, voiceName, onVoices, canSpeak } from "./speech.js";
import * as T from "./telemetry.js";
import * as W from "./whatsnew.js";
import * as Th from "./theme.js";
import * as G from "./grammar.js";
import * as SC from "./search.js";
import * as Tut from "./tutorial.js";
import * as Lm from "./lemmas.js";

const esc = D.esc;

// The system's light or dark, which Авто follows as it changes.
const systemDark = matchMedia("(prefers-color-scheme: dark)");

function applyTheme() {
    const p = Th.currentPalette(prefs, systemDark.matches);
    const vars = { ...Th.colors(p), "word-size": prefs.wordSize + "px" };
    const s = document.documentElement.style;
    for (const [k, v] of Object.entries(vars)) s.setProperty("--" + k, v);
    s.colorScheme = p[6] ? "dark" : "light";
    document.querySelector('meta[name="theme-color"]')?.setAttribute("content", p[1]);
}

const ICONS = {
    add_photo: "M19,7v2.99s-1.99,0.01 -2,0L17,7h-3s0.01,-1.99 0,-2h3L17,2h2v3h3v2h-3zM16,11L16,8h-3L13,5L5,5c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2v-8h-3zM5,19l3,-4 2,3 3,-4 4,5L5,19z",
    arrow_forward: "M12,4l-1.41,1.41L16.17,11H4v2h12.17l-5.58,5.59L12,20l8,-8z",
    back: "M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z",
    book: "M21,5c-1.11,-0.35 -2.33,-0.5 -3.5,-0.5c-1.95,0 -4.05,0.4 -5.5,1.5c-1.45,-1.1 -3.55,-1.5 -5.5,-1.5S2.45,4.9 1,6v14.65c0,0.25 0.25,0.5 0.5,0.5c0.1,0 0.15,-0.05 0.25,-0.05C3.1,20.45 5.05,20 6.5,20c1.95,0 4.05,0.4 5.5,1.5c1.35,-0.85 3.8,-1.5 5.5,-1.5c1.65,0 3.35,0.3 4.75,1.05c0.1,0.05 0.15,0.05 0.25,0.05c0.25,0 0.5,-0.25 0.5,-0.5V6C22.4,5.55 21.75,5.25 21,5zM21,18.5c-1.1,-0.35 -2.3,-0.5 -3.5,-0.5c-1.7,0 -4.15,0.65 -5.5,1.5V8c1.35,-0.85 3.8,-1.5 5.5,-1.5c1.2,0 2.4,0.15 3.5,0.5V18.5z",
    check: "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z",
    chevron_left: "M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z",
    chevron_right: "M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z",
    clear: "M12,2C6.47,2 2,6.47 2,12s4.47,10 10,10 10,-4.47 10,-10S17.53,2 12,2zM17,15.59L15.59,17 12,13.41 8.41,17 7,15.59 10.59,12 7,8.41 8.41,7 12,10.59 15.59,7 17,8.41 13.41,12 17,15.59z",
    expand_more: "M16.59,8.59L12,13.17 7.41,8.59 6,10l6,6 6,-6z",
    keyboard: "M20,5H4c-1.1,0 -1.99,0.9 -1.99,2L2,17c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2zM11,8h2v2h-2zM11,11h2v2h-2zM8,8h2v2H8zM8,11h2v2H8zM7,13H5v-2h2v2zM7,10H5V8h2v2zM16,17H8v-2h8v2zM16,13h-2v-2h2v2zM16,10h-2V8h2v2zM19,13h-2v-2h2v2zM19,10h-2V8h2v2z",
    flag: "M14,6l-1,-2H5v17h2v-7h5l1,2h7V6h-6zM18,14h-4l-1,-2H7V6h5l1,2h5v6z",
    school: "M2,7h20v3H2zM4,10h2v10H4zM18,10h2v10h-2zM8,10h8v4H8zM9,3h6v3H9z",
    search: "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
    settings: "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z",
    star: "M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z",
    star_border: "M22,9.24l-7.19,-0.62L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21 12,17.27 18.18,21l-1.63,-7.03L22,9.24zM12,15.4l-3.76,2.27 1,-4.28 -3.32,-2.88 4.38,-0.38L12,6.1l1.71,4.04 4.38,0.38 -3.32,2.88 1,4.28L12,15.4z",
    volume: "M3,9v6h4l5,5V4L7,9H3zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z",
};

const icon = (name, cls = "") => `<svg class="ic ${cls}" viewBox="0 0 24 24" aria-hidden="true"><path d="${ICONS[name]}"/></svg>`;

// An element that runs action `act` with `arg` when tapped.
const act = (a, arg = "") => `data-act="${a}" data-arg="${esc(arg)}"`;

// --- Text helpers (Prefs.primary, native, headword, secondary) ---

function headword(w) {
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
const highlighted = text => esc(text).replace(/\[([^\]]*)\]/g, '<b class="hl">$1</b>');
const plain = text => D.strip(text.replace(/[[\]]/g, ""));

// The text of the reference in the deck's languages (grammar.js): the language learned, in {},
// in the word colour, an ending after "|" in the accent colour, **x** bold. The topic on stress
// keeps its marks whatever the setting.
const reading = () => {
    const d = Decks.current();
    return [d.target, d.native, prefs.latinFirst, prefs.accentMode];
};

const grammarText = (s, keep = false) => G.segments(s, ...reading(), keep).map(x => {
    const text = x.k === "p" ? esc(x.t) : `<span class="${x.k === "t" ? "sr" : "ending"}">${esc(x.t)}</span>`;
    return x.b ? `<b>${text}</b>` : text;
}).join("");

// A title of a topic or of a group, as plain text.
const topicTitle = s => G.title(s, ...reading());


// --- Navigation ---

const stack = [{ name: "card" }];
const top = () => stack[stack.length - 1];

function saveScroll(entry) {
    entry.scroll = {};
    for (const el of document.querySelectorAll("[data-scroll]")) entry.scroll[el.dataset.scroll] = el.scrollTop;
}

// The help and the tour are not counted in the statistics.
const UNCOUNTED = new Set(["howto", "tour"]);

function go(name, arg) {
    if (!UNCOUNTED.has(name)) T.count("opened", name);
    saveScroll(top());
    // A second tap on a tick takes back a slip of the first one only until its screen is opened
    // again: a list or the reference, whose phrases have ticks.
    if (name === "list" || name === "grammar") R.listOpened();
    stack.push({ name, arg });
    history.pushState({ depth: stack.length }, "");
    render();
}

function back() {
    if (stack.length > 1) history.back();
}

window.addEventListener("popstate", e => {
    const depth = Math.max(1, e.state?.depth ?? 1);
    if (depth >= stack.length) return;
    stack.length = depth;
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

const header = title => `
    <header class="head">
        <button class="round" ${act("back")} aria-label="${t("Назад")}">${icon("back")}</button>
        <h1>${esc(title)}</h1>
    </header>`;

const groupTitle = t => `<div class="group">${esc(t)}</div>`;
const panel = inner => `<div class="panel">${inner}</div>`;
const line = '<div class="line"></div>';

const chip = (text, selected, a, arg, opts = {}) => `
    <button class="chip ${selected ? "on" : ""}" ${act(a, arg)} ${opts.long ? `data-long="${opts.long}"` : ""}>
        ${opts.dot ? `<span class="dot" style="background:${selected ? "#fff" : opts.dot}"></span>` : ""}${esc(text)}
    </button>`;

// Articles are read, not learned, so their buttons only say whether to show them again. Their
// labels are long: fit() swaps in the short one when the full one does not fit.
const mark = (on, color, state, label, brief, extra = "") => `
        <button class="mark ${on ? "on" : ""}" style="--c:${color}" ${act("mark", state)} ${extra}
            ${brief ? `aria-label="${label}" data-brief="${brief}"` : ""}><span class="dot"></span><span class="mark-text">${label}</span></button>`;

function marksRow(answered, article) {
    return `
    <div class="marks">${article
        ? mark(answered === DONT_KNOW, "var(--secondary)", DONT_KNOW, t("Перечитать позже"), t("Позже")) +
          mark(answered === KNOWN, "var(--known)", KNOWN, t("Не показывать"), t("Скрыть"))
        : mark(answered === DONT_KNOW, "var(--red)", DONT_KNOW, t("Не знаю")) +
          mark(answered === KNOWN, "var(--known)", KNOWN, t("Знаю"), "", 'data-long="learned"')}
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

// The part of speech and its marks; with links, also the topic that belongs on this line and the
// way to the forms of a noun.
function gramLine(w, links = false) {
    const link = links ? R.inlineLinkFor(w) : null;
    const forms = links && R.formsOf(w) ? `<button class="link forms-link" ${act("ref", "forms:" + w.key)}>${esc(t("склонение"))} ›</button>` : "";
    return `<span>${esc(D.pos(w.pos))}</span>${gramMark(w)}${link ? topicLink(link) : ""}${forms}`;
}

function gramMark(w) {
    if (!w.gram) return "";
    // The gender in Russian is a hint for those who read Russian translations only.
    if (!w.ruGram || Decks.current().native !== "ru") return `<b class="${w.pos === "noun" ? "noun-gram" : ""}">${esc(native(w.gram))}</b>`;
    const strong = !!w.ruNoun;
    const rest = strong ? t("  ≠ рус. «%s» %s", w.ruNoun, w.ruGram) : t("  · в рус. %s", w.ruGram);
    return `<span class="gender ${strong ? "strong" : ""}"><b>${esc(native(w.gram))}</b>${esc(rest)}</span>`;
}

const topicLink = id => `<button class="link" ${act("ref", id)}>§ ${esc(topicTitle(R.topic(id).title))}</button>`;

// The meanings shown while the word is hidden quote no Serbian that would give it away (recall).
const meanings = (w, hidden = false) => `<div class="meanings">${(hidden && w.recall?.length ? w.recall : w.meanings).map((m, i) =>
    `<div class="meaning"><span class="num">${i + 1}</span><span>${esc(native(m))}</span></div>`).join("")}</div>`;

function grammarLinks(w) {
    const compares = R.comparesFor(w), links = R.linksFor(w);
    if (!compares.length && !links.length) return "";
    return `<div class="links">${compares.map(c =>
        `<button class="link cmp" ${act("ref", c.key)}>≈ ${esc(native(c.meanings[0] ?? "") || primary(c.cyr))}</button>`).join("")}${links.map(topicLink).join("")}</div>`;
}

const sectionLabel = t => `<div class="label">${esc(t)}</div>`;
const divider = '<div class="divider"></div>';
// A Serbian word a card mentions (see MentionedWord in WordBody.kt): one with a card of its own reads
// as a link, in the link colour with a "›", and opens that card; any other only says itself aloud,
// and a speaker says so. One element either way, as some lists stack their children.
const wordLink = (word, acc, self = "") => (cardOf(word, self)
    ? `<b class="linkword">${esc(linked(word, acc))} ›</b>`
    : `<b>${esc(linked(word, acc))} ${icon("volume", "say-icon")}</b>`);

// --- Words of the language learned that open their cards (LinkedText in WordBody.kt) ---

// The cards the words of a card open, by Lm.lookupKey: looked up when the card is first drawn,
// once the lookup of the dictionary is there, and kept for that card. A word card's own headword
// in its examples opens none.
let cardLinks = null;

function linksOf(w) {
    if (cardLinks?.key === w.key && cardLinks.words === R.words) return cardLinks.links;
    const lem = R.lemmaLookup(schedule);
    if (!lem) return null;
    const d = Decks.current(), article = R.isArticle(w);
    const texts = [...w.examples.map(e => [e.text, true]), ...[w.note, ...w.tips].filter(Boolean).map(s => [s, false])];
    const asked = new Set(texts.flatMap(([text, own]) =>
        Lm.pieces(text, own, d.target, d.native).filter(p => p.learned && (article || !p.head)).map(p => p.text)));
    cardLinks = { key: w.key, words: R.words, links: Lm.resolve(lem, asked, w.key) };
    return cardLinks.links;
}

// A text of a card as the settings show it: in the language learned (own, an example) or in the
// user's (a note), the words of the other language in their own script.
const shownPiece = (p, own) => (p.other === own ? native : primary)(marked(p.text));

// A text of a card whose words of the language learned open their cards. The words are not
// marked: one with a card is a link a tap or Enter follows, or that offers the cards to choose
// from where it has several. heads: the words in [ ] may be links too; on a word card they are
// its own headword, shown in the accent colour.
function linkedText(text, own, links, heads = true) {
    const d = Decks.current();
    return Lm.pieces(text, own, d.target, d.native).map(p => {
        let s = esc(shownPiece(p, own));
        if (own && p.head) s = `<b class="hl">${s}</b>`;
        const keys = p.learned && (heads || !p.head) ? links?.get(Lm.lookupKey(p.text, d.target)) : null;
        return keys ? `<span class="lw" role="link" tabindex="0" ${act("lemma", JSON.stringify(keys))}>${s}</span>` : s;
    }).join("");
}

// An example with the speaker before it, which says it; a tap on the example itself opens the
// cards of its words, and says nothing.
const exampleRow = (e, links, heads, cls = "") => `
            <div class="example ${cls}"><button class="say-ex" ${act("say", plain(e.text))} aria-label="${t("Произнести пример")}">${icon("volume")}</button><div class="ex-body"><span class="sr-text">${linkedText(e.text, true, links, heads)}</span><span class="ru">${esc(native(e.tr))}</span></div></div>`;

// The cards a word of several opens, under it: each with its headword, its part of speech and its
// first meaning, the most frequent first. It goes with the next drawing of the screen.
function showChoice(el, keys) {
    closeChoice();
    const r = el.getBoundingClientRect();
    const menu = document.createElement("div");
    menu.className = "card-choice";
    menu.setAttribute("role", "menu");
    menu.style.left = `${Math.max(8, Math.min(r.left, innerWidth - 280))}px`;
    menu.style.top = `${r.bottom + 4}px`;
    menu.innerHTML = keys.map(R.word).filter(Boolean).map(c => `
        <button role="menuitem" ${act("detail", c.key)}><b>${esc(headword(c))}</b><span>${esc([D.pos(c.pos), native(c.meanings[0] ?? "")].filter(Boolean).join(" · "))}</span></button>`).join("");
    menu.dataset.from = el.dataset.arg;
    root.append(menu);
    if (el.matches(":focus-visible")) menu.querySelector("button")?.focus();
}

function closeChoice() {
    root.querySelector(".card-choice")?.remove();
}

function openLemma(arg, el) {
    const keys = JSON.parse(arg);
    if (keys.length === 1) go("detail", keys[0]);
    else showChoice(el, keys);
}

function details(w) {
    let out = "";
    const links = linksOf(w);
    if (w.examples.length) {
        out += divider + sectionLabel(t("Примеры")) + '<div class="examples">' + w.examples.map(e => exampleRow(e, links, false)).join("") + "</div>";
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
        out += divider + sectionLabel(t("Ещё по теме")) + '<div class="related">' + w.related.map(r => `
            <button class="rel" ${act("word", r.word)}>${wordLink(r.word, r.acc, w.key)}<span class="dash">—</span>${esc(native(r.tr))}</button>`).join("") + "</div>";
    }
    const notes = [w.note, ...w.tips].filter(Boolean);
    if (notes.length) {
        out += `<div class="useful"><div class="useful-title">${t("Полезно знать")}</div>${notes.map(s =>
            `<div class="bullet"><span>•</span><span>${linkedText(s, false, links)}</span></div>`).join("")}</div>`;
    }
    return out;
}

function wordBody(w, { slide = false, covered = slide, hideWord = false } = {}) {
    if (R.isArticle(w)) return articleBody(w);
    if (hideWord) return recallBody(w);
    const sec = secondary(w.cyr);
    // Phrases are several words long and would wrap badly at the headword size.
    const size = w.pos === "phrase" ? "calc(var(--word-size) * 0.72)" : "var(--word-size)";
    return `
        ${sec !== null ? `<div class="secondary">${esc(sec)}</div>` : ""}
        ${withLegend(w) ? `<button class="headword" ${act("legend")} style="font-size:${size}">${esc(headword(w))}</button>`
            : `<div class="headword" style="font-size:${size}">${esc(headword(w))}</div>`}
        <div class="gramrow">
            <button class="speak" ${act("say", w.cyr)} aria-label="${t("Произнести")}">${icon("volume")}</button>
            <div><div class="gram">${gramLine(w, true)}</div>${w.forms ? `<div class="forms">${esc(primary(w.forms))}</div>` : ""}</div>
        </div>
        ${grammarLinks(w)}
        <div class="meanings-box">${meanings(w)}${covered ? `<button class="cover" ${act("uncover")}>${t("Показать перевод")}</button>` : ""}</div>
        ${details(w)}`;
}

// The translation side only: meanings and grammar, with a button that shows the word.
function recallBody(w) {
    // The translations of the examples as a hint; the sentences themselves would give the word away.
    const hints = w.examples.length
        ? divider + sectionLabel(Decks.howToSay()) + `<div class="hints">${w.examples.map(e => `<div>«${esc(native(e.tr))}»</div>`).join("")}</div>`
        : "";
    return `
        <div class="hidden-word">· · ·</div>
        <div class="gram">${gramLine(w)}</div>
        ${meanings(w, true)}
        ${hints}
        <button class="reveal" ${act("reveal")}>${t("Показать слово")}</button>`;
}

// Comparisons ("compare") and short notes ("note") share the card but not the word layout.
function articleBody(w) {
    const compare = w.pos === "compare";
    const links = linksOf(w);
    let out = sectionLabel(compare ? t("Похожие слова") : t("Заметка")) +
        `<div class="article-title">${esc(compare ? (native(w.meanings[0] ?? "") || primary(w.cyr)) : native(w.cyr))}</div>`;
    if (compare) {
        out += '<div class="items">' + w.related.map(r => `
            <button class="item" ${act("word", r.word)}>${wordLink(r.word, r.acc)}<span>${esc(native(r.tr))}</span></button>`).join("") + "</div>";
        if (w.note) out += `<p class="article-text">${linkedText(w.note, false, links)}</p>`;
    } else {
        if (w.note) out += `<p class="article-text">${linkedText(w.note, false, links)}</p>`;
        if (w.related.length) {
            out += sectionLabel(t("Слова")) + '<div class="related">' + w.related.map(r => `
                <button class="rel" ${act("word", r.word)}>${wordLink(r.word, r.acc)}<span class="dash">—</span>${esc(native(r.tr))}</button>`).join("") + "</div>";
        }
    }
    // The words in [ ] are those the article compares: links to their cards.
    if (w.examples.length) {
        out += divider + sectionLabel(t("Примеры")) + '<div class="examples">' + w.examples.map(e => exampleRow(e, links, true, "plain")).join("") + "</div>";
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

// Fixed for one showing of a card: answering moves the word to its next stage, but the card on
// screen keeps the layout it was shown with. A later answer replaces the earlier one.
let show = null;

function cardShow(w) {
    const id = w.key + "#" + prefs.cardCount;
    if (show?.id !== id) {
        const answered = R.answerOf(w);
        const p = R.shownProgress(w);
        show = {
            id, key: w.key, recall: R.asksRecall(w), stage: stageLabel(w), answered, revealed: answered !== null,
            covered: prefs.cardMode === 2 && !R.isArticle(w), mode: prefs.cardMode, latin: prefs.latinFirst,
            fresh: !R.isArticle(w) && p.phase <= R.INTRO && p.streak === 0, hintCounted: false, hint: false,
        };
        if (R.markShown(w)) T.count("cards");
    } else if (show.mode !== prefs.cardMode) {
        // A card mode chosen in the settings applies to the card on screen as well.
        Object.assign(show, {
            mode: prefs.cardMode, recall: R.asksRecall(w), revealed: show.answered !== null,
            covered: prefs.cardMode === 2 && !R.isArticle(w),
        });
    }
    if (show.latin !== prefs.latinFirst) Object.assign(show, { latin: prefs.latinFirst, stage: stageLabel(w) });
    // The invitation to the tour, or else a hint: one thing at a time, asked once per showing, as
    // soon as the texts are in.
    if (!show.asked && tutorialReady) {
        show.asked = true;
        const busy = favHint || learnedToast !== "";
        show.invite = inviteNow(busy);
        const id = tutorialMeets(w);
        if (!show.invite && id && askHint(id, busy)) show.tut = id;
    }
    return show;
}

// The clock and the date in the user's language.
const formats = new Map();

function dateFormat(time) {
    const locale = Decks.locale(), key = locale + time;
    if (!formats.has(key)) {
        formats.set(key, new Intl.DateTimeFormat(locale, time ? { hour: "2-digit", minute: "2-digit" } : { weekday: "short", day: "numeric", month: "short" }));
    }
    return formats.get(key);
}

function deckChip() {
    const cats = prefs.categories;
    const first = [...cats].sort()[0];
    const title = first === undefined ? "—" : first.startsWith("L") ? D.category(first).split(" ")[0] : D.category(first);
    const more = cats.length > 1 ? `<span class="deck-more">+${cats.length - 1}</span>` : "";
    // Known words out of all words in the chosen sections, the marked ones included.
    let k = 0, t = 0;
    for (const w of R.words) {
        if (!cats.some(c => R.inCategory(w, c))) continue;
        t++;
        if (R.progress(w).state === KNOWN) k++;
    }
    return `<button class="deck" ${act("categories")}><span class="deck-title">${esc(title)}</span>${more}
        <span class="deck-count">${k}/${t}</span>${icon("expand_more")}</button>`;
}

function cardScreen() {
    let w = R.current();
    if (!w && !R.exhausted) {
        R.step(1);
        w = R.current();
    }
    const now = new Date();
    const head = `
        <header class="topbar">
            <div class="clock"><div class="time">${dateFormat(true).format(now)}</div><div class="date">${esc(dateFormat(false).format(now))}</div></div>
            <div class="bar">
                ${deckChip()}
                <div class="icons">
                    <button ${act("search")} aria-label="${t("Поиск")}">${icon("search")}</button>
                    <button ${act("ref")} aria-label="${t("Грамматика")}">${icon("book")}</button>
                    <button ${act("settings")} aria-label="${t("Настройки")}">${icon("settings")}</button>
                </div>
            </div>
        </header>`;
    if (!w) {
        return head + `
            <div class="card-wrap"><div class="empty">
                <div class="empty-title">${t("Здесь пока пусто")}</div>
                <div class="empty-text">${t("В выбранных разделах не осталось слов")}</div>
                <button class="primary" ${act("categories")}>${t("Выбрать слова")}</button>
            </div></div>` + bottomNav();
    }
    const s = cardShow(w);
    const fav = R.progress(w).fav;
    return head + `
        <div class="card-wrap">
            ${cardScroll(`card-${esc(s.id)}`, w, `
                ${s.stage ? `<div class="stage">${esc(s.stage)}</div>` : ""}
                ${wordBody(w, { slide: prefs.cardMode === 2 && !R.isArticle(w), covered: s.covered, hideWord: s.recall && !s.revealed })}`,
                `<button class="star ${fav ? "on" : ""}" ${act("fav", w.key)} data-long="favorites" aria-label="${t("Избранное")}">${icon(fav ? "star" : "star_border")}</button>`)}
            ${learnedToast ? toast(learnedToast) : favHint ? favHintToast() : sentToast ? toast(sentToast) : s.tut ? tutorialHint(s.tut) : ""}
        </div>
        ${unsaved() ? unsavedNotice() : statsNotice()}
        ${prefs.useMarks && s.hint ? longPressHint() : ""}
        ${s.invite ? tourInvite() : ""}
        <div class="controls">
            ${prefs.useMarks ? marksRow(s.answered, R.isArticle(w)) : ""}
            ${bottomNav()}
        </div>
        ${reportDialog(top())}
        ${legendDialog(top())}`;
}

// Stays while the browser refuses to store the progress; a tap saves it to a file.
const unsavedNotice = () => `
    <button class="tip warn" ${act("export")}><span>${t("Браузер не сохраняет прогресс: нет места или запись запрещена. Нажмите, чтобы сохранить его в файл.")}</span></button>`;

// --- Statistics notice and messages to the developer ---

const statsNotice = () => {
    if (T.state.noticeClosed) return "";
    T.noticeShown();
    return `<div class="tip notice"><span>${t("Приложение раз в день отправляет анонимную статистику: сколько карточек показано, какие ") +
        t("разделы и настройки выбраны. Отключить: Настройки → «Анонимная статистика».")}</span>
        <button ${act("closenotice")} aria-label="${t("Понятно")}">✕</button></div>`;
};

const wordProblems = () =>
    [["translation", t("Перевод")], ["stress", t("Ударение")], ["example", t("Пример")], ["forms", t("Род или формы")], ["other", t("Другое")]];
const articleProblems = () => [["text", t("Ошибка в тексте")], ["other", t("Другое")]];

// The text of a card. The star, the flag and the school button scroll with it; the flag and the
// school button come after the text, in the bottom corner of a short card and at the end of a
// long one.
const cardScroll = (id, w, body, star = "") => `<div class="card-scroll" data-scroll="${id}">
    <div class="card-body">${body}</div>${star}
    <div class="card-icons">
        <button class="flag schools" ${act("schools")} aria-label="${t("Куда пойти учиться")}">${icon("school")}</button>
        <button class="flag" ${act("report", w.key)} aria-label="${t("Сообщить об ошибке")}">${icon("flag")}</button>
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
    const problems = R.isArticle(w) ? articleProblems() : wordProblems();
    return `<div class="modal"><div class="dialog form">
        <div class="dialog-title">${t("Что не так с карточкой?")}</div>
        <div class="dialog-text">${esc(w.pos === "note" ? native(w.cyr) : primary(w.cyr))}</div>
        <div class="chips">${problems.map(([k, label]) => chip(label, r.problem === k, "problem", k)).join("")}</div>
        ${messageField("reporttext", r.text, 4, 2000, t("Что именно не так"), "", "report", r)}
        ${pictureField("report", r)}
        ${emailField("reportemail", r.email)}
        ${formError(r)}
        <div class="dialog-buttons"><button ${act("closeform")}>${t("Отмена")}</button>
            <button ${act("sendreport")} ${r.problem && !r.busy ? "" : "disabled"}>${t("Отправить")}</button></div>
    </div></div>`;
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

const PLAY = "https://play.google.com/store/apps/details?id=org.kostja.reci";
const GITHUB = "https://github.com/finist0/reci";
const shareText = () => Decks.shareText() + `\nAndroid: ${PLAY}\n` + t("iPhone и компьютер:") + " https://finist0.github.io/reci/web/";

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
        ${panel(navRow(t("Поделиться с другом"), t("Ссылки на Android, iPhone и компьютер"), "share") + line +
            linkRow(t("Оценить приложение"), t("В Google Play, для Android"), "rate", PLAY) + line +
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
            t("и настройки, какие экраны открывали.")}<br><br>${t("Не уходит: слова и ответы по отдельным словам, имя, почта, точное местоположение. Адрес IP сервер не сохраняет.")}</div>
        <div class="setting-title">${esc(last ? t("Последний пакет, %s", last.day) : t("Пока ничего не отправлялось"))}</div>
        ${last ? `<pre class="packet">${esc(JSON.stringify(last, null, 1))}</pre>` : ""}
        <div class="ids">
            <div class="setting-sub">${t("Номер этой установки, для статистики")}</div>
            <code data-id="install">${esc(T.state.id)}</code>
            <div class="setting-sub">${t("Номер для сообщений разработчику")}</div>
            <code data-id="feedback">${esc(T.state.feedbackId)}</code>
        </div>
        <a class="policy" href="privacy.html" target="_blank" rel="noopener">${t("Политика конфиденциальности")}</a>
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

// A page cannot tell whether a screen reader runs, so the hint names the keys as well.
const longPressText = () => t("Слово уже знакомо? Удерживайте «Знаю» — оно сразу станет выученным.");
const longPressKeys = () => t("С клавиатуры: Shift+F10 на «Знаю».");
const longPressHint = () => `
    <div class="tip"><span>${longPressText()} <span class="sr-only">${longPressKeys()}</span></span>
        <button ${act("hintclose")} aria-label="${t("Закрыть")}">✕</button></div>`;

// The long-press hint is shown on the 1st, 10th and 30th «Знаю» given to a new word, until it is
// closed or the long press is used once.
function hintAfterNewKnown() {
    if (prefs.hintDone) return false;
    const n = prefs.newKnownCount + 1;
    setPrefs({ newKnownCount: n, hintDone: n >= 30 });
    return n === 1 || n === 10 || n === 30;
}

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

// Where the starred cards are is told on the first star, and once more on a star three days later
// at the earliest: by then the first hint may be forgotten. Never after that. The list opens from
// the hint too.
const FAV_HINT_GAP = 3 * 24 * 3600 * 1000;
let favHint = false;
let favHintTimer = 0;

function favHintNow(now = Date.now()) {
    const shown = prefs.favHints;
    if (shown >= 2 || (shown === 1 && now - prefs.favHintAt < FAV_HINT_GAP)) return false;
    setPrefs(shown === 0 ? { favHints: 1, favHintAt: now } : { favHints: 2 });
    return true;
}

function showFavHint() {
    favHint = true;
    announce(t("Добавлено в избранное. Весь список — удерживайте звёздочку"));
    clearTimeout(favHintTimer);
    favHintTimer = setTimeout(() => {
        favHint = false;
        schedule();
    }, 5000);
}

const favHintToast = () => `<button class="toast fav-hint" ${act("favorites")}>${icon("star")}<span>${esc(t("Добавлено в избранное. Весь список — удерживайте звёздочку"))}</span></button>`;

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

// The texts of the tutorial (tutorial.js), from assets/tutorial.json; none until it is in.
let tutorial = { limits: { hintGap: 10, seenWords: 20, inviteLater: 3 }, hints: [], tour: [], help: [] };
let tutorialReady = false;

// Where the app is: this deck and these settings. A page cannot tell whether a screen reader runs,
// so lines about a hold give the gesture, and the keys in a line of their own.
function tutorialContext() {
    const has = [];
    if (R.topics.length > 0) has.push("reference");
    if (Decks.current().target === "sr") has.push("forms");
    if (prefs.useMarks) has.push("marks");
    if (prefs.reviewKnown) has.push("review");
    return { platform: "web", target: Decks.current().target, has };
}

// The news of an update or a crash report came up at this start: no hint and no invitation
// until the next one.
let tutorialHeld = false;

// The hint the card on screen meets first, if any: an article, a check of a learned word, a link
// to another card.
function tutorialMeets(w) {
    if (R.isArticle(w)) return "article";
    if (prefs.useMarks && R.isDue(R.shownProgress(w))) return "check";
    if (R.linksOut(w)) return "links";
    return null;
}

// Whether the hint comes up at this meeting, asked once per meeting. `busy`: another hint or
// window is on screen.
function askHint(id, busy) {
    // Of a hint on what this deck or these settings lack, Tut.hint would spend the day's hint on
    // nothing.
    if (!tutorialReady || hintText(id) === null) return false;
    tutorialHeld ||= news.length > 0 || crashOffer !== null;
    const s = Tut.load();
    const [shown, after] = Tut.hint(s, id, { day: Tut.today(), card: prefs.cardCount, news: tutorialHeld, busy }, tutorial);
    Tut.save(after);
    if (shown) announce(hintText(id));
    return shown;
}

// The text of the hint `id` here, or null where it does not apply (Tut.visible).
const hintText = id => {
    const item = tutorial.hints.find(h => h.id === id);
    const text = item ? Tut.visible(item, tutorialContext()) : null;
    return text === null ? null : t(text);
};

// A hint at a first meeting: a strip with a close button over the bottom of the card, or under the
// chips of the search. None where it no longer applies, as after the answer buttons were turned off.
const tutorialHint = id => (hintText(id) === null ? "" : `<div class="tip tut-hint" data-hint="${id}"><span>${esc(hintText(id))}</span>
    <button ${act("hintoff", id)} aria-label="${t("Закрыть")}">✕</button></div>`);

// The invitation to the tour, over the answer buttons until answered or the card changes.
function inviteNow(busy) {
    if (!tutorialReady) return false;
    tutorialHeld ||= news.length > 0 || crashOffer !== null;
    const s = Tut.load(), day = Tut.today();
    if (!Tut.invite(s, { day, seen: seenWords(), news: tutorialHeld, busy }, tutorial)) return false;
    Tut.save(Tut.invited(s, day, tutorial));
    announce(t(tutorial.invite?.text ?? ""));
    return true;
}

const tourInvite = () => `<div class="tip tour-invite" data-invite><span>${esc(t(tutorial.invite?.text ?? ""))}</span>
    <button class="text-button" ${act("invitelater")}>${t("Позже")}</button>
    <button class="text-button strong" ${act("invitetour")}>${t("Показать")}</button></div>`;

// --- The tour of the hidden tricks ---
//
// A step to a screen: what is hidden, and the one live part of the card it is about. The parts
// are in a scope of their own (data-scope="tour"): their taps and holds go to tourActs, never to
// the progress, the favourites or another screen.

const tourSteps = () => Tut.steps(tutorial, tutorialContext());

const demoWord = () => R.wordByCyr(tutorial.demo?.[Decks.current().target] ?? "") ?? R.word(tutorial.demo?.[Decks.current().target] ?? "");

function tourDemo(e, step) {
    switch (step.id) {
    case "hold":
        return marksRow(e.answered ?? null, false);
    case "back":
        return `<div class="tour-back"><button class="circle" ${act("prev")} aria-label="${t("Предыдущее слово")}">${icon("chevron_left")}</button>
            ${marksRow(e.answered ?? DONT_KNOW, false)}</div>`;
    case "links": {
        const w = demoWord();
        return w ? `<div class="tour-card card-body">${wordBody(w)}</div>` : "";
    }
    case "star":
        return `<button class="star tour-star ${e.fav ? "on" : ""}" ${act("fav")} data-long="favorites" aria-label="${t("Избранное")}"
            aria-pressed="${!!e.fav}">${icon(e.fav ? "star" : "star_border")}</button>`;
    case "learn": {
        e.sel ??= ["L1"];
        const [level, name] = D.levels()[0];
        const topic = D.topics()[0], mark = D.lists()[0];
        return `<div class="flow">${chip(name, e.sel.includes("L" + level), "cat", "L" + level, { long: "list" })}${
            chip(topic[1], e.sel.includes("T:" + topic[0]), "cat", "T:" + topic[0], { long: "list" })}${
            chip(mark[1], e.sel.includes(mark[0]), "cat", mark[0], { long: "list" })}</div>`;
    }
    case "search": {
        const d = Decks.current();
        e.dir ??= "";
        e.off ??= [];
        const dirChip = (value, text) => `<button class="chip ${e.dir === value ? "on" : ""}" role="radio" aria-checked="${e.dir === value}" ${act("dir", value)}>${esc(text)}</button>`;
        return `<div class="flow" role="radiogroup" aria-label="${t("Направление поиска")}">${dirChip("", `${d.target} ⇄ ${d.native}`)}${
            dirChip(d.target, `${d.target} → ${d.native}`)}${dirChip(d.native, `${d.native} → ${d.target}`)}</div>
            <div class="flow">${SC.TYPES.map(type => `<button class="chip ${e.off.includes(type) ? "" : "on"}" aria-pressed="${!e.off.includes(type)}" ${
            act("kind", type)}>${esc(t(TYPE_NAMES[type]))}</button>`).join("")}<button class="chip text-toggle ${e.inText ? "on" : ""}" aria-pressed="${!!e.inText}" ${
            act("intext")}>${icon("check")}${t("Перевод")}</button></div>`;
    }
    }
    return "";
}

function tourScreen(e) {
    const steps = tourSteps();
    if (!steps.length) return `<div class="screen-col">${header(t("Тур по скрытым приёмам"))}</div>`;
    e.step = Math.max(0, Math.min(e.step ?? 0, steps.length - 1));
    const step = steps[e.step];
    const ctx = tutorialContext();
    const lines = step.lines.map(l => Tut.visible(l, ctx)).filter(Boolean);
    const last = e.step === steps.length - 1;
    return `<div class="screen-col tour" role="dialog" aria-modal="true" aria-labelledby="tour-title">
        <div class="tour-top"><span class="tour-count">${t("Шаг %d из %d", e.step + 1, steps.length)}</span>
            <button class="round" ${act("tourclose")} aria-label="${t("Закрыть")}">✕</button></div>
        <div class="scroll" data-scroll="tour-${e.step}">
            <h1 id="tour-title" class="tour-title" tabindex="-1" data-step="${step.id}">${esc(t(step.title))}</h1>
            <ul class="tour-lines">${lines.map(l => `<li>${esc(t(l))}</li>`).join("")}</ul>
            <div class="tour-demo" data-scope="tour">${tourDemo(e, step)}</div>
            ${e.feedback ? `<div class="tour-feedback">${esc(e.feedback)}</div>` : ""}
        </div>
        <nav class="tour-nav">${e.step > 0 ? `<button class="tour-prev" ${act("tourstep", e.step - 1)}>${icon("chevron_left")}${t("Назад")}</button>` : "<span></span>"}
            <button class="next" ${last ? act("tourclose") : act("tourstep", e.step + 1)}>${last ? t("Готово") : t("Дальше")}</button></nav>
    </div>`;
}

// What a tap in the tour does: answers, the star and the chips change only the screen of the step.
function tourFeedback(text) {
    top().feedback = text;
    announce(text);
    schedule();
}

const tourActs = {
    mark: arg => {
        top().answered = Number(arg);
        schedule();
    },
    prev: () => tourFeedback(t("Так возвращается прошлая карточка.")),
    fav: () => {
        top().fav = !top().fav;
        schedule();
    },
    cat: arg => {
        const e = top();
        e.sel = e.sel.includes(arg) ? e.sel.filter(x => x !== arg) : [...e.sel, arg];
        schedule();
    },
    dir: arg => {
        top().dir = arg;
        schedule();
    },
    kind: arg => {
        const e = top();
        e.off = e.off.includes(arg) ? e.off.filter(x => x !== arg) : [...e.off, arg];
        schedule();
    },
    intext: () => {
        top().inText = !top().inText;
        schedule();
    },
    say: arg => speak(arg),
    word: arg => (R.wordByCyr(arg) ? tourFeedback(t("Так открывается карточка слова.")) : speak(arg)),
    lemma: () => tourFeedback(t("Так открывается карточка слова.")),
    // The headword with full stress marks opens the article on the marks.
    legend: () => tourFeedback(t("Так открывается статья справочника.")),
    ref: arg => tourFeedback(arg.startsWith("forms:") ? t("Так открывается таблица форм.")
        : arg.startsWith("w:") || arg.startsWith("cmp:") ? t("Так открывается карточка слова.") : t("Так открывается статья справочника.")),
};

const tourLongs = {
    learned: () => {
        top().answered = KNOWN;
        tourFeedback(t("Так слово сразу стало бы выученным. Здесь прогресс не меняется."));
    },
    favorites: () => tourFeedback(t("Так открывается список избранного.")),
    list: () => tourFeedback(t("Так открывается список слов.")),
};

// Opens the tour at a step, by its id from the help, and counts it as taken: no more invitations.
function openTour(id) {
    Tut.save(Tut.toured(Tut.load()));
    if (show) show.invite = false;
    const i = tourSteps().findIndex(s => s.id === id);
    go("tour");
    top().step = Math.max(0, i);
    render();
    root.querySelector("#tour-title")?.focus();
}

// --- Settings → How to use ---

function helpScreen(e) {
    const ctx = tutorialContext();
    // A screen reader reads "Show" with its line: a row of bare "Show" buttons says nothing.
    let n = 0;
    const sections = tutorial.help.map(s => {
        const lines = s.items.map(i => [i, Tut.visible(i, ctx)]).filter(([, text]) => text);
        if (!lines.length) return "";
        return groupTitle(t(s.title)) + panel(lines.map(([i, text]) => `<div class="help-line"><span id="help-${++n}">${esc(t(text))}</span>${
            i.show ? `<button class="help-show" ${act("helpshow", i.show)} data-show="${esc(i.show)}" aria-describedby="help-${n}">${t("Показать")}</button>` : ""}</div>`).join(line));
    }).join("");
    return `<div class="screen-col">${header(t("Как пользоваться"))}
        <div class="scroll" data-scroll="howto">
            <div class="help-top">${panel(`<button class="help-action" ${act("tourstart")}>${t("Пройти тур заново")}</button>${line}
                <button class="help-action" ${act("showhints")}>${t("Снова показывать подсказки")}</button>`)}</div>
            ${e.reset ? `<div class="note help-note">${t("Подсказки снова будут показываться.")}</div>` : ""}
            ${sections}
        </div></div>`;
}

// --- Categories (ui/Screens.kt CategoriesScreen) ---

function categoriesScreen(e) {
    e.sel ??= [...prefs.categories];
    e.order ??= prefs.order;
    const sel = new Set(e.sel);
    const withKnown = sel.has("M:known");
    const total = R.words.filter(w => e.sel.some(c => R.inCategory(w, c)) && (withKnown || R.progress(w).state !== KNOWN)).length;
    const counts = R.counts();
    const count = id => counts.get(id)?.[0] ?? 0;
    const knownN = id => counts.get(id)?.[1] ?? 0;
    const dots = { "M:dontknow": "var(--red)", "M:known": "var(--known)", "M:fav": "var(--unsure)" };

    const levels = D.levels().map(([lvl, name], i) => {
        const id = "L" + lvl, on = sel.has(id), n = count(id), k = knownN(id);
        return (i ? line : "") + `
            <div class="level" ${act("toggle", id)}>
                <span class="level-badge ${on ? "on" : ""}">${esc(name.split(" ")[0])}</span>
                <span class="level-main"><span class="level-name">${esc(name.split("· ")[1])}</span>
                    <span class="bar-track"><span class="bar-fill" style="width:${n ? (100 * k) / n : 0}%"></span></span>
                    <span class="level-count">${t("знаю %d из %d", k, n)}</span></span>
                <button class="round small" ${act("list", id)} aria-label="${t("Список слов")}">${icon("chevron_right")}</button>
                <span class="check ${on ? "on" : ""}">${on ? icon("check") : ""}</span>
            </div>`;
    }).join("");
    const flow = items => `<div class="flow">${items.join("")}</div>`;
    return `<div class="screen-col">${header(t("Что учим"))}
        <div class="scroll" data-scroll="cats">
            ${groupTitle(t("Уровни"))}${panel(levels)}
            ${groupTitle(t("Разделы"))}
            <div class="hint">${t("Удерживайте раздел, тему или отметку — откроется список слов")}</div>
            ${flow(D.sections().filter(([id]) => count(id) > 0).map(([id, name]) => chip(`${name} · ${count(id)}`, sel.has(id), "toggle", id, { long: "list" })))}
            ${groupTitle(t("Мои отметки"))}
            ${flow(D.lists().map(([id, name]) => chip(`${name} · ${count(id)}`, sel.has(id), "toggle", id, { long: "list", dot: dots[id] })))}
            ${groupTitle(t("Темы"))}
            ${flow(D.topics().filter(([c]) => count("T:" + c) > 0).map(([c, name]) => chip(`${name} · ${count("T:" + c)}`, sel.has("T:" + c), "toggle", "T:" + c, { long: "list" })))}
            ${groupTitle(t("Порядок"))}
            ${flow(D.orders().map((name, i) => chip(name, e.order === i, "order", i)))}
            <div class="spacer"></div>
        </div>
        <button class="primary wide ${sel.size ? "" : "off"}" ${act("learn")}>${esc(t("Учить %d %s", total, plural(total, "карточку", "карточки", "карточек")))}</button>
    </div>`;
}

// --- Search, detail and word lists ---

const { norm } = D;

// --- Search (SearchScreen in ui/Screens.kt) ---

// The search index of the deck learned, made once for its cards; null until made.
let searchIndex = null;
const searchIx = () => (searchIndex?.words === R.words && searchIndex?.topics === R.topics ? searchIndex.ix : null);

// Makes the index once the search screen is drawn, not on the first letter typed, and then
// searches what was typed meanwhile.
function makeIndex(e) {
    if (searchIx()) return;
    setTimeout(() => {
        if (!searchIx()) searchIndex = { words: R.words, topics: R.topics, ix: SC.index(Decks.current(), R.words, R.topics) };
        if (top() === e && (e.q ?? "").trim()) {
            runSearch(e);
            showResults(e);
        }
    }, 0);
}

// The search as the user left it: the language of the query ("" for either), the types left out,
// whether the text is searched too.
function searchSettings() {
    const d = Decks.current();
    return {
        learn: d.target,
        dir: SC.effectiveDir(prefs.searchDir, prefs.searchByMeaning, d.target, d.native),
        off: SC.offTypes(prefs.searchOff),
        inText: prefs.searchInText,
    };
}

// The rows a section shows before "More", and how many more each press shows.
const SECTION_ROWS = 50;
const MORE_ROWS = 100;

const TYPE_NAMES = { words: "Слова и выражения", compare: "Похожие слова", articles: "Статьи" };

// Runs the search of the screen: the headwords at once, the text after a pause and in slices,
// both its folding and the search in it, so that typing never waits for it. A newer query or
// setting makes an older run give up.
function runSearch(e) {
    const gen = (e.gen = (e.gen ?? 0) + 1);
    const settings = searchSettings();
    const q = (e.q ?? "").trim();
    const ix = searchIx();
    e.sections = q && ix ? SC.run([ix], { ...settings, inText: false }, q) : [];
    // Nothing is told while the index or the text is still being searched.
    e.pending = !!q && (!ix || settings.inText);
    if (!q || !ix || !settings.inText) return;
    let search = null;
    const step = () => {
        if (e.gen !== gen) return;
        if (!search) {
            if (!SC.prepareText(ix, 12)) return void setTimeout(step, 0);
            search = SC.start([ix], settings, q);
        }
        if (!search.step(12)) return void setTimeout(step, 0);
        e.sections = search.sections();
        e.pending = false;
        showResults(e);
    };
    setTimeout(step, 120);
}

function sectionTitle(s, many) {
    const type = t(TYPE_NAMES[s.type]);
    return many ? `${Decks.name(s.lang)} · ${type}` : type;
}

function hitRow(e, id, lang) {
    const d = Decks.current();
    const key = id.slice(d.id.length + 1);
    if (key.startsWith("topic:")) {
        const tp = R.topic(key.slice(6));
        return tp ? `<button class="row" ${act("ref", tp.id)}><span class="row-top"><span class="row-word">${esc(tp.title)}</span></span>
            <span class="row-sub">${esc(tp.group)}</span></button>` : "";
    }
    const w = R.word(key);
    if (!w) return "";
    if (w.pos === "compare" || w.pos === "note") {
        const title = w.pos === "compare" ? native(w.meanings[0] ?? "") || primary(w.cyr) : native(w.cyr);
        return `<button class="row" ${act("detail", w.key)}><span class="row-top"><span class="row-word">${esc(title)}</span></span></button>`;
    }
    // The start of a headword typed as it is shown comes in the accent colour.
    const shown = primary(w.cyr);
    const q = D.norm((e.q ?? "").trim());
    const n = lang === d.target && D.norm(shown).startsWith(q) ? q.length : 0;
    return `<button class="row" ${act("detail", w.key)}>
        <span class="row-top"><span class="row-word"><span class="match">${esc(shown.slice(0, n))}</span>${esc(shown.slice(n))}</span>
        <span class="row-level">${esc(D.levelShort(w.level))}</span></span>
        <span class="row-sub">${esc(native(w.meanings.join(" · ")))}</span></button>`;
}

function searchResults(e) {
    const sections = e.sections ?? [];
    const many = new Set(sections.map(s => s.lang)).size > 1;
    e.more ??= {};
    return sections.map((s, i) => {
        const id = `${s.lang}:${s.type}`;
        const shown = SECTION_ROWS + (e.more[id] ?? 0);
        const rest = s.total - shown;
        return `<section class="hits" aria-labelledby="sec-${i}"><h2 class="group" id="sec-${i}">${esc(sectionTitle(s, many))} · ${s.total}</h2>
            ${s.hits.slice(0, shown).map(h => hitRow(e, h, s.lang)).join("")}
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

// Draws the results again, and nothing else, so the field keeps the focus and the keyboard.
function showResults(e) {
    if (top() !== e) return;
    const results = root.querySelector("[data-results]");
    if (results) results.innerHTML = searchResults(e);
    tellResults(e);
}

// A search field with a button that empties it, there only while the field has text. A label
// may hold no other control than its field, so the button stands beside it; the input is named by
// its hint, as a label of an icon alone gives it no name.
const searchField = (name, hint, q = "", cls = "", attrs = "") => `<div class="field ${cls}"><label>${icon("search")}<input data-input="${name}"
    type="search" autocomplete="off" ${attrs} placeholder="${esc(hint)}" aria-label="${esc(hint)}" value="${esc(q ?? "")}"></label>
    <button class="field-clear" ${act("clear", name)} aria-label="${t("Очистить")}" ${q ? "" : "hidden"}>${icon("clear")}</button></div>`;

const keysToggle = open => `<button class="round keys-toggle ${open ? "on" : ""}" ${act("keys")} aria-expanded="${open}"
    aria-label="${open ? t("Скрыть буквы") : t("Показать буквы")}">${icon("keyboard")}</button>`;

function searchScreen(e) {
    const d = Decks.current();
    const { dir, off, inText } = searchSettings();
    // The letters a keyboard lacks are of no use for a query in the native language.
    const rows = dir === d.native ? [] : Decks.searchLetters();
    makeIndex(e);
    // The hint on the chips, asked once each time the search opens.
    e.tut ??= askHint("search", false);
    if (e.sections === undefined) runSearch(e);
    // The count is told after a redraw by a chip too, once the screen is up.
    setTimeout(() => top() === e && tellResults(e), 0);
    const hint = dir === d.target ? Decks.wordHint() : dir === d.native ? Decks.meaningHint() : `${Decks.wordHint()} / ${Decks.meaningHint()}`;
    // One choice of three: a single stop for Tab, arrows move within (the keydown handler). The
    // label starts with the text shown, so a voice command names the chip as it reads.
    const dirChip = (value, text, label) => `<button class="chip ${dir === value ? "on" : ""}" role="radio" aria-checked="${dir === value}"
        tabindex="${dir === value ? 0 : -1}" aria-label="${esc(`${text}, ${label}`)}" ${act("dir", value)}>${esc(text)}</button>`;
    const kindChip = type => `<button class="chip ${off.includes(type) ? "" : "on"}" aria-pressed="${!off.includes(type)}" ${act("kind", type)}>${esc(t(TYPE_NAMES[type]))}</button>`;
    return `<div class="screen-col">
        <div class="searchbar">
            <button class="round" ${act("back")} aria-label="${t("Назад")}">${icon("back")}</button>
            ${searchField("search", hint, e.q, "", 'autocapitalize="off" spellcheck="false" autofocus')}
        </div>
        <div class="search-tabs"><div class="flow tabs" role="radiogroup" aria-label="${t("Направление поиска")}">${
            dirChip("", `${d.target} ⇄ ${d.native}`, t("Оба направления"))}${
            dirChip(d.target, `${d.target} → ${d.native}`, `${Decks.name(d.target)} → ${Decks.name(d.native)}`)}${
            dirChip(d.native, `${d.native} → ${d.target}`, `${Decks.name(d.native)} → ${Decks.name(d.target)}`)}</div>${
            rows.length ? keysToggle(prefs.searchKeys) : ""}</div>
        <div class="flow tabs search-kinds">${SC.TYPES.map(kindChip).join("")}<button class="chip text-toggle ${inText ? "on" : ""}" aria-pressed="${inText}"
            aria-label="${t("Перевод: искать и в переводах, примерах и тексте статей")}" ${act("intext")}>${icon("check")}${t("Перевод")}</button></div>
        ${rows.length ? `<div class="keys-wrap ${prefs.searchKeys ? "open" : ""}" data-keys-wrap><div class="keys" data-keys>${rows.map(([alphabet, letters]) =>
            `<div class="letters"><span class="alphabet">${alphabet}</span>${
            letters.map(l => `<button class="letter" ${act("letter", l)}>${l}</button>`).join("")}</div>`).join("")}</div></div>` : ""}
        ${e.tut ? tutorialHint("search") : ""}
        <div class="sr-only" aria-live="polite" data-live></div>
        <div class="scroll list" data-scroll="search" data-results>${searchResults(e)}</div>
    </div>`;
}

function detailScreen(e) {
    const w = R.word(e.arg);
    if (!w) return `<div class="screen-col">${header("")}</div>`;
    e.answered ??= R.answerOf(w);
    return `<div class="screen-col">${header("")}
        <div class="card-wrap detail">${cardScroll("detail", w, wordBody(w))}
            ${e.learned ? toast(learnedText(R.isDue(R.shownProgress(w)))) : sentToast ? toast(sentToast) : ""}</div>
        ${marksRow(e.answered, R.isArticle(w))}
        ${reportDialog(e)}
        ${legendDialog(e)}
    </div>`;
}

// The tick of a word in a list, green when it is learnt and grey otherwise: a tap learns the
// word, or sends a learnt one back to be recalled. A screen reader comes to the ticks one after
// another: each names its word.
function learnedTick(w, title) {
    const on = R.progress(w).state === KNOWN;
    return `<button class="row-tick ${on ? "on" : ""}" role="checkbox" aria-checked="${on}" ${act("tick", w.key)}
        aria-label="${esc(t("Выучено: %s", title))}">${icon("check")}</button>`;
}

// The dot of «Не знаю» of a word in a list, yellow for an answer of the removed «Почти»: it stays
// before the tick and tells which words were not known.
const tickDot = state => (state === DONT_KNOW || state === UNSURE
    ? `<span class="dot" style="background:var(${state === UNSURE ? "--unsure" : "--red"})"></span>` : "");

function listResults(e) {
    const q = norm((e.q ?? "").trim());
    // The words in a list of marks (starred, «Знаю», «Не знаю») when it opened keep their rows
    // until it is opened again, whatever unstars or unticks them meanwhile, so a slip of the
    // finger is undone in place.
    if (e.arg.startsWith("M:")) e.opened ??= new Set(R.words.filter(w => R.inCategory(w, e.arg)).map(w => w.key));
    const all = R.words.filter(w => R.inCategory(w, e.arg) || e.opened?.has(w.key));
    const shown = !q ? all : all.filter(w => norm(w.cyr).includes(q) || D.toLatin(norm(w.cyr)).includes(q) ||
        w.meanings.some(m => norm(m).includes(q) || D.toLatin(norm(m)).includes(q)));
    return shown.map(w => {
        const title = w.pos === "compare" ? (native(w.meanings[0] ?? "") || primary(w.cyr)) : headword(w);
        const state = R.progress(w).state;
        // An article has no mark: for it «learnt» means «Не показывать», and a tick would read as a
        // word learnt.
        const article = R.isArticle(w);
        const row = `
        <button class="row" ${act("detail", w.key)}>
            <span class="row-top"><span class="row-word">${esc(title)}</span>${article ? "" : tickDot(state)}</span>
            ${!article ? `<span class="row-sub">${esc(native(w.meanings.join(" · ")))}</span>` : ""}
        </button>`;
        const fav = R.progress(w).fav;
        const star = e.arg !== "M:fav" ? "" : `<button class="row-star ${fav ? "on" : ""}" ${act("rowfav", w.key)} aria-pressed="${fav}" aria-label="${esc(t("Избранное: %s", title))}">${icon(fav ? "star" : "star_border")}</button>`;
        if (article && !star) return row;
        return `<div class="mark-row ${star ? "fav-row" : ""}">${row}${article ? "" : learnedTick(w, title)}${star}</div>`;
    }).join("");
}

function listScreen(e) {
    const n = R.words.filter(w => R.inCategory(w, e.arg)).length;
    return `<div class="screen-col">${header(`${D.category(e.arg)} · ${n}`)}
        ${searchField("list", t("найти в списке"), e.q, "inset")}
        <div class="scroll list" data-scroll="list" data-results>${listResults(e)}</div>
        ${e.arg === "M:fav" && n ? `<button class="primary wide learn-fav" ${act("learnfav")}>${t("Учить только их")}</button>` : ""}
    </div>`;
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
    // The Russian decks have no phrases: no empty tab for them.
    const tabs = [withGrammar ? chip(t("Грамматика"), e.tab === 0, "tab", 0) : "",
        ...names.map((name, i) => (i < 2 || n[i] ? chip(`${name} · ${n[i]}`, e.tab === i + 1, "tab", i + 1) : ""))];
    return `<div class="screen-col">${header(t("Справочник"))}
        <div class="flow tabs">${tabs.join("")}</div>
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
            return `<button class="g-ex" ${act("say", G.say(b, Decks.current().target))}><span class="sr-text">${highlighted(first)}</span>${second ? `<span class="ru">${esc(second)}</span>` : ""}</button>`;
        }
        case "table": return `<div class="g-table"><table><thead><tr>${b.head.map(h => `<th>${text(h)}</th>`).join("")}</tr></thead>
            <tbody>${b.rows.map(r => `<tr>${r.map(c => `<td>${text(c)}</td>`).join("")}</tr>`).join("")}</tbody></table></div>`;
        default: return "";
    }
}

// --- Forms of a noun (ui/FormsScreen.kt) ---

const CASE_NAMES = { nom: "именительный", gen: "родительный", dat: "дательный", acc: "винительный",
    voc: "звательный", ins: "творительный", loc: "местный" };

// What makes an irregular word irregular: its special cell, as "мн. ч. браћа" or "винительный
// кћер".
function specialOf(p) {
    if (!p.special) return "";
    const [c, num] = p.special.split(".");
    const label = c === "nom" && num === "pl" ? t("мн. ч.") : t(CASE_NAMES[c]) + (num === "pl" ? " " + t("мн. ч.") : "");
    return `: ${esc(label)} <span class="sr-text">${esc(primary(p[num][c].join(" / ")))}</span>`;
}

function formsScreen(e) {
    const w = R.word(e.arg);
    const p = w && R.formsOf(w);
    if (!p) return `<div class="screen-col">${header("")}</div>`;
    const rows = R.formsTable(p);
    const plural = p.pluralCollective ? `${t("мн. ч.")} (${t("собир.")})` : t("мн. ч.");
    const cols = [p.sg ? t("ед. ч.") : null, p.pl ? plural : null].filter(Boolean);
    // The noun stands out; the word before it and нов are there to show the case and the agreement.
    const cell = x => `<td class="sr-text">${x ? [x.before, x.adj].filter(Boolean).map(s => `<span class="form-ctx">${esc(primary(s))}</span> `).join("")
        + `<b class="form-noun">${esc(primary(x.noun))}</b>` : ""}</td>`;
    const c = p.count;
    const special = p.irregular ? `<span class="special">${esc(t("особое склонение"))}${specialOf(p)}</span>` : "";
    const links = R.formsLinksFor(w);
    return `<div class="screen-col forms-screen">${header(primary(w.cyr))}
        <div class="scroll" data-scroll="forms">
            <div class="gram">${gramLine(w)}${special}</div>
            <div class="g-table forms-table"><table>
                <thead><tr><th></th>${cols.map(h => `<th>${esc(h)}</th>`).join("")}</tr></thead>
                <tbody>${rows.map(r => `<tr data-case="${r.case}"><th>${esc(t(CASE_NAMES[r.case]))}${r.question ? `<span class="case-q">${esc(primary(r.question))}</span>` : ""}</th>${p.sg ? cell(r.sg) : ""}${p.pl ? cell(r.pl) : ""}</tr>`).join("")}</tbody>
            </table></div>
            ${c ? `${sectionLabel(t("Счёт"))}<div class="count">
                <div><b>1</b> ${esc(primary(c.one))}</div>
                <div><b>${c.collective ? "2 / 3 / 4" : "2–4"}</b> ${esc(primary(c.collective ? `двојица / тројица / четворица ${c.few}` : c.few))}</div>
                <div><b>5+</b> ${esc(primary(c.many))}</div></div>` : ""}
            ${links.length ? `<div class="links">${links.map(topicLink).join("")}</div>` : ""}
        </div>
    </div>`;
}

function topicScreen(e) {
    const tp = R.topic(e.arg);
    const next = R.topics[R.topics.indexOf(tp) + 1];
    return `<div class="screen-col topic">${header(topicTitle(tp.title))}
        <div class="scroll" data-scroll="topic">
            ${tp.blocks.map(b => block(b, tp.id === "stress")).join("")}
            ${next ? `<button class="next-topic" ${act("topic", next.id)}>${esc(t("Дальше: %s ›", topicTitle(next.title)))}</button>` : ""}
        </div>
    </div>`;
}

// --- Settings (ui/SettingsScreen.kt) ---

const toggle = (title, summary, on, a) => `
    <button class="setting" ${act(a)}>
        <span class="setting-main"><span class="setting-title">${esc(title)}</span>${summary ? `<span class="setting-sub">${esc(summary)}</span>` : ""}</span>
        <span class="switch ${on ? "on" : ""}"></span>
    </button>`;

const choice = (title, options, selected, a) => `
    <div class="choice"><div class="setting-title">${esc(title)}</div>
        <div class="segments">${options.map((o, i) => `<button class="${i === selected ? "on" : ""}" ${act(a, i)}>${esc(o)}</button>`).join("")}</div>
    </div>`;

const navRow = (title, summary, a, arg = "") => `
    <button class="setting" ${act(a, arg)}>
        <span class="setting-main"><span class="setting-title">${esc(title)}</span>${summary ? `<span class="setting-sub">${esc(summary)}</span>` : ""}</span>
        ${icon("arrow_forward", "faint")}
    </button>`;

// A choice that grows with the languages: the row shows the value, and a native menu over the
// whole row offers the options; picking one goes to menus[name].
const menu = (title, values, value, label, name) => `
    <label class="setting menu">
        <span class="setting-main"><span class="setting-title">${esc(title)}</span></span>
        <span class="setting-value">${esc(label(value))}</span>${icon("expand_more", "faint")}
        <select data-menu="${name}" aria-label="${esc(title)}">${values.map(v =>
            `<option value="${esc(v)}"${v === value ? " selected" : ""}>${esc(label(v))}</option>`).join("")}</select>
    </label>`;

const standalone = () => matchMedia("(display-mode: standalone)").matches || navigator.standalone === true;

let appVersion = "";

function settingsScreen(e) {
    const counts = [0, 0, 0, 0];
    for (const w of R.words) counts[R.progress(w).state]++;
    const all = R.words.length, knownN = counts[KNOWN];
    const cats = prefs.categories;
    const modeText = [t("Слово учится по шагам: сначала показано целиком, после «Знаю» ") +
        t("надо вспомнить его по переводу, после трёх «Знаю» подряд оно выучено. ") +
        t("«Не знаю» вернёт слово через пять карточек. Удерживайте «Знаю», если слово уже знакомо."),
    t("Видно только перевод: вспомните слово и откройте его кнопкой или ответом."),
    t("Видно только слово: перевод открывается по нажатию.")][prefs.cardMode];
    const sizes = [10, 15, 20, 30];
    const voice = voiceName();
    const serbian = Decks.current().target === "sr";
    // Авто first, showing its two palettes side by side, the palettes, then Своя, which opens its
    // editor.
    const mode = Th.themeMode(prefs), custom = Th.storedCustom(prefs);
    const themeButton = (name, on, bg, accent, a, arg = "") => `
        <button class="theme ${on ? "on" : ""}" ${act(a, arg)} data-theme="${esc(name)}">
            <span class="swatch" style="background:${bg}"><span style="background:${accent}"></span></span><span>${esc(name)}</span>
        </button>`;
    const halves = i => `linear-gradient(90deg, ${Th.palettes[2][i]} 50%, ${Th.palettes[7][i]} 50%)`;
    const own = custom ? Th.customPalette(custom) : Th.currentPalette(prefs, systemDark.matches);
    const themes = themeButton(t("Авто"), mode === "auto", halves(1), halves(3), "autotheme") +
        Th.palettes.map(([name, bg, , accent], i) =>
            themeButton(name, mode !== "auto" && (mode !== "custom" || !custom) && prefs.theme === i, bg, accent, "theme", i)).join("") +
        themeButton(t("Своя"), mode === "custom" && custom !== null, own[1], own[3], "customtheme");

    const install = standalone() ? "" : groupTitle(t("Как приложение")) + panel(`<div class="note">
        <b>iPhone:</b> ${t("откройте эту страницу в Safari, нажмите «Поделиться» и «На экран „Домой“».")}<br>
        <b>Android:</b> ${t("в Chrome меню ⋮ → «Добавить на главный экран» или «Установить приложение».")}<br>
        <b>${t("Компьютер:")}</b> ${t("в Chrome или Edge значок установки в адресной строке.")}<br>
        ${t("Прогресс хранится в этом браузере на этом устройстве.")}</div>`);
    const deck = Decks.current();
    const languages = groupTitle(t("Язык")) + panel(menu(t("Учу"), Decks.targets(), deck.target, Decks.name, "target") + line +
        menu(t("Перевод на"), Decks.natives(deck.target), deck.native, Decks.name, "native") + line +
        menu(t("Язык интерфейса"), Decks.UI_LANGS, prefs.uiLang, Decks.uiName, "uilang"));
    const accents = serbian ? choice(t("Ударения"), Decks.accentSamples(), prefs.accentMode, "accents") +
            (prefs.accentMode === 0 ? line + toggle(t("Пояснять ударения по тапу на слово"), null, prefs.accentKey, "accentkey") : "")
        // One kind of mark only: "with" is mode 1, "without" is mode 2.
        : choice(t("Ударения"), Decks.accentSamples(), prefs.accentMode === 2 ? 1 : 0, "stressplace");

    return `<div class="screen-col">${header(t("Настройки"))}
        <div class="scroll" data-scroll="settings">
            <div class="progress-card">
                <div class="pc-top"><span class="pc-known">${knownN}</span><span class="pc-of">${t("из %d слов знаю", all)}</span></div>
                <div class="bar-track big"><span class="bar-fill" style="width:${all ? (100 * knownN) / all : 0}%"></span></div>
                <div class="pc-counts"><span><span class="dot" style="background:var(--red)"></span>${counts[DONT_KNOW] + counts[UNSURE]} ${t("не знаю")}</span>
                    <span><span class="dot" style="background:var(--accent)"></span>${R.todayCount()} ${t("сегодня")}</span></div>
            </div>
            <div class="help-row">${panel(navRow(t("Как пользоваться"), t("Все неочевидные приёмы"), "howto"))}</div>
            ${install}
            ${languages}
            ${groupTitle(t("Учёба"))}
            ${panel(navRow(t("Что учим"), (cats.length === 1 ? D.category(cats[0]) : t("Разделов: %d", cats.length)) + " · " + D.orders()[prefs.order], "categories") + line +
                choice(t("Карточки"), [t("Обучение"), t("Перевод"), t("Слово")], prefs.cardMode, "cardmode") + `<div class="note">${esc(modeText)}</div>` + line +
                choice(t("Слов в работе одновременно"), sizes.map(String), Math.max(0, sizes.indexOf(prefs.activeSize)), "activesize") + line +
                toggle(t("Кнопки «Не знаю / Знаю»"), null, prefs.useMarks, "usemarks") + line +
                toggle(t("Проверять выученные слова"), t("Через неделю, потом всё реже, до раза в год; забытые слова\u00A0— чаще"), prefs.reviewKnown, "reviewknown") +
                (serbian ? line + navRow(t("Куда пойти учиться?"), t("Школы сербского языка"), "schools") : ""))}
            ${groupTitle(t("Оформление"))}
            ${panel([`<div class="choice"><div class="setting-title">${t("Тема")}</div><div class="themes">${themes}</div></div>`,
                Decks.hasSerbian() ? choice(t("Алфавит"), [t("Кириллица"), "Latinica"], prefs.latinFirst ? 1 : 0, "alphabet") : "",
                serbian ? toggle(t("Подпись другим алфавитом"), null, prefs.showBothScripts, "bothscripts") : "",
                accents,
                `<div class="choice"><div class="size-row"><span class="setting-title" data-size-label>${t("Размер шрифта: %d", prefs.wordSize)}</span>
                    <span class="size-sample" style="font-size:${prefs.wordSize * 0.6}px">${esc(Decks.sample())}</span></div>
                    <input type="range" min="28" max="72" value="${prefs.wordSize}" data-input="wordsize"></div>`].filter(Boolean).join(line))}
            ${groupTitle(t("Звук"))}
            ${panel(toggle(t("Произносить слово сразу"), null, prefs.autoSpeak, "autospeak") + line +
                navRow(t("Голос"), !canSpeak() ? t("Браузер не умеет озвучивать")
                    : voice ? t("%s · нажмите, чтобы послушать", voice[0].toUpperCase() + voice.slice(1)) : Decks.noVoice(), "testvoice"))}
            ${groupTitle(t("Данные"))}
            ${panel(navRow(t("Сохранить прогресс в файл"), t("Чтобы перенести его на другое устройство"), "export") + line +
                navRow(t("Загрузить прогресс из файла"), t("Заменит прогресс на этом устройстве"), "import") + line +
                [["compare", t("Снова показывать разборы")], ["note", t("Снова показывать заметки")]].map(([pos, title]) => {
                    const hidden = R.hiddenArticles(pos);
                    return navRow(title, hidden ? t("Скрыто: %d", hidden) : t("Скрытых нет"), "articles", pos) + line;
                }).join("") +
                `<button class="setting danger" ${act("reset")}>${t("Сбросить прогресс")}</button>` +
                (e.msg ? `<div class="note">${esc(e.msg)}</div>` : ""))}
            <input type="file" accept="application/json,.json" data-input="importfile" hidden>
            ${groupTitle(t("Обратная связь"))}
            ${panel(navRow(t("Написать разработчику"), T.state.queue.length ? t("Ждут отправки: %d", T.state.queue.length) : t("Идея, ошибка или вопрос"), "write") + line +
                toggle(t("Анонимная статистика"), t("Раз в день: сколько карточек показано и ответов дано, сколько слов выучено, разделы и настройки"),
                    T.state.enabled, "stats") + line +
                navRow(t("Что отправляется"), T.state.last ? t("Последний раз: %s", T.state.last.day) : t("Ещё ничего не отправлялось"), "whatsent") + line +
                navRow(t("Помочь автору"), t("Поделиться, оценить, поставить звезду"), "help"))}
            ${groupTitle(t("О приложении"))}
            ${panel(`<div class="about">
                <div class="app-title"><span>НЕ</span>РОДНАЯ РЕЧЬ</div>
                <div>${esc(t("Версия %s", appVersion))} · ${t("веб-версия")}</div>
                <div>${t("Автор: Константин Хоренко")}</div>
                <a class="policy" href="licenses.html" target="_blank" rel="noopener">${t("Лицензии и источники")}</a></div>`)}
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

// Своя тема: the base and four colours from its swatches, seen at once on a sample card, and
// applied only by the button, so that trying colours leaves the app as it was.
function themeScreen(e) {
    e.custom ??= Th.storedCustom(prefs) ?? Th.customOf(Th.currentPalette(prefs, systemDark.matches));
    const c = e.custom, sw = Th.offers(c, Th.storedCustom(prefs));
    const v = Th.colors(Th.customPalette(c));
    const row = (title, role, colors, value) => `
        <div class="choice"><div class="setting-title">${esc(title)}</div>
            <div class="swatches">${colors.map(h =>
                `<button class="pick ${h === value ? "on" : ""}" style="background:${h}" ${act("swatch", role + ":" + h)} aria-label="${h}"></button>`).join("")}</div>
        </div>`;
    const warnings = Th.warnings(c).map(w => `<div class="warning" data-warning="${w}">${
        w === "word" ? t("Слово плохо читается на карточке") : t("Акцент плохо виден на карточке")}</div>`).join("");
    return `<div class="screen-col">${header(t("Своя тема"))}
        <div class="scroll" data-scroll="theme">
            <div class="preview" style="background:${v.bg}">
                <div class="preview-card" style="background:${v.card}">
                    <div class="preview-word" style="color:${v.word}">${esc(Decks.sample())}</div>
                    <div style="color:${v.text}">${t("Так будет выглядеть карточка.")}</div>
                    <span class="preview-link" style="background:${v.hl};color:${v.link}">${t("Ссылка на другое слово")} ›</span>
                </div>
                <span class="preview-button" style="background:${v.accent}">${t("Дальше")}</span>
            </div>
            ${warnings}
            ${panel([choice(t("Основа"), [t("Светлая"), t("Тёмная")], c.dark ? 1 : 0, "themebase"),
                row(t("Фон"), "bg", sw.bg, c.bg), row(t("Карточка"), "card", sw.card, c.card),
                row(t("Акцент"), "accent", sw.accent, c.accent), row(t("Слово"), "word", sw.word, c.word)].join(line))}
        </div>
        <button class="primary wide" ${act("applytheme")}>${t("Применить")}</button>
    </div>`;
}

const screens = {
    pair: pairScreen,
    schools: schoolsScreen,
    card: cardScreen, categories: categoriesScreen, search: searchScreen, detail: detailScreen, list: listScreen,
    grammar: grammarScreen, topic: topicScreen, forms: formsScreen, settings: settingsScreen, theme: themeScreen, howto: helpScreen,
    tour: tourScreen,
};

// --- Rendering ---

const root = document.getElementById("app");
let rendered = null;

// A topic the deck's reference does not have (one left on the way back after a deck switch)
// opens the index of the reference instead of an empty screen.
function reachable(e) {
    if (e.name === "topic" && !R.topic(e.arg)) {
        e.name = "grammar";
        e.arg = undefined;
        e.tab = undefined;
    }
    return e;
}

function render() {
    const e = reachable(Decks.pairPending() ? pair : top());
    // Re-rendering the same screen keeps its scroll; returning to a screen restores it.
    if (rendered === e) saveScroll(e);
    const focused = document.activeElement?.dataset?.input;
    // A toggle stays where it was, and so does the focus of a keyboard or a screen reader on it.
    const toggle = document.activeElement?.matches?.("[aria-pressed][data-act], [aria-checked][data-act]") ? document.activeElement.dataset : null;
    applyTheme();
    document.documentElement.lang = Decks.lang();
    root.innerHTML = `<div class="screen ${e.name}">${screens[e.name](e)}</div>${crashDialog()}${newsDialog()}`;
    for (const el of root.querySelectorAll("[data-scroll]")) el.scrollTop = e.scroll?.[el.dataset.scroll] ?? 0;
    if (rendered !== e) {
        root.querySelector("[autofocus]")?.focus();
    } else if (focused) {
        const input = root.querySelector(`[data-input="${focused}"]`);
        input?.focus();
        input?.setSelectionRange?.(input.value.length, input.value.length);
    } else if (toggle) {
        root.querySelector(`[data-act="${toggle.act}"][data-arg="${CSS.escape(toggle.arg)}"]`)?.focus();
    }
    rendered = e;
    fit();
}

// What CSS cannot do: the deck chip drops its count, its "+N" and its arrow before it cuts the
// title; a row of answer buttons too narrow for its labels takes the short ones, then drops the
// dots; a card with more text below fades out at its edge.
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
    for (const el of root.querySelectorAll(".card-scroll")) fade(el);
}

const fade = el => el.parentElement.classList.toggle("more", el.scrollTop + el.clientHeight < el.scrollHeight - 1);

addEventListener("resize", fit);
document.fonts?.ready.then(fit);
root.addEventListener("scroll", ev => ev.target.classList?.contains("card-scroll") && fade(ev.target), true);
// The cards a word offers stand under it: they go when the card under them moves.
root.addEventListener("scroll", closeChoice, true);

let pending = false;

function schedule() {
    if (pending) return;
    pending = true;
    queueMicrotask(() => {
        pending = false;
        render();
    });
}

onVoices(() => top().name === "settings" && schedule());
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

function exportProgress() {
    const data = JSON.stringify(exportData());
    const name = `reci-progress-${new Date().toISOString().slice(0, 10)}.json`;
    const file = new File([data], name, { type: "application/json" });
    // iOS saves files through the share sheet; elsewhere a download does.
    if (navigator.canShare?.({ files: [file] })) {
        navigator.share({ files: [file] }).catch(() => {});
        return;
    }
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

const actions = {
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
    schools: () => go("schools"),
    ref: arg => openRef(arg),
    topic: arg => {
        stack[stack.length - 1] = { name: "topic", arg };
        history.replaceState({ depth: stack.length }, "");
        render();
    },
    detail: arg => go("detail", arg),
    lemma: (arg, el) => openLemma(arg, el),
    list: arg => go("list", arg),
    say: arg => speak(arg),
    word: arg => {
        const e = top();
        openWord(arg, e.name === "detail" ? e.arg : R.current()?.key);
    },
    fav: arg => {
        const w = R.word(arg);
        R.toggleFav(w);
        if (R.progress(w).fav && favHintNow()) showFavHint();
    },
    favorites: () => {
        favHint = false;
        go("list", "M:fav");
    },
    // No hint here: it tells where this very list is.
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
        if (R.setLearned(w, R.progress(w).state !== KNOWN) && show?.key === arg) show.answered = R.answerOf(w);
    },
    // The starred cards are a list of one's own: it is learnt on its own straight from the list.
    learnfav: () => {
        R.setCategories(["M:fav"], prefs.order);
        history.go(1 - stack.length);
    },
    reveal: () => {
        if (show) show.revealed = true;
        schedule();
    },
    uncover: () => {
        if (show) show.covered = false;
        schedule();
    },
    hintclose: () => {
        if (show) show.hint = false;
        setPref("hintDone", true);
    },
    prev: () => R.step(-1),
    next: () => {
        R.step(1);
        const w = R.current();
        // Speech has to start inside the tap.
        if (prefs.autoSpeak && w && !R.isArticle(w) && !R.asksRecall(w)) speak(w.cyr);
    },
    mark: arg => answer(Number(arg), false),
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
        R.setCategories(e.sel, e.order);
        back();
    },
    // The letter goes in where the cursor is, and the field keeps the keyboard up.
    letter: arg => {
        const input = root.querySelector('[data-input="search"]');
        input.setRangeText(arg, input.selectionStart, input.selectionEnd, "end");
        input.dispatchEvent(new Event("input", { bubbles: true }));
        input.focus();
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
    usemarks: () => setPref("useMarks", !prefs.useMarks),
    reviewknown: () => setPref("reviewKnown", !prefs.reviewKnown),
    theme: arg => setPrefs({ theme: Number(arg), themeMode: "palette" }),
    autotheme: () => setPrefs({ theme: 2, themeMode: "auto" }),
    customtheme: () => go("theme"),
    themebase: arg => {
        const e = top(), dark = arg === "1";
        if (dark !== e.custom.dark) e.custom = Th.customOf(Th.palettes[dark ? 7 : 2]);
        schedule();
    },
    swatch: arg => {
        const [role, color] = arg.split(":");
        top().custom = { ...top().custom, [role]: color };
        schedule();
    },
    applytheme: () => {
        const c = top().custom;
        setPrefs({ themeMode: "custom", theme: Th.nearest(c), customDark: c.dark, customBg: c.bg, customCard: c.card, customAccent: c.accent, customWord: c.word });
        back();
    },
    alphabet: arg => setPref("latinFirst", arg === "1"),
    bothscripts: () => setPref("showBothScripts", !prefs.showBothScripts),
    accents: arg => setPref("accentMode", Number(arg)),
    stressplace: arg => setPref("accentMode", Number(arg) + 1),
    accentkey: () => setPref("accentKey", !prefs.accentKey),
    autospeak: () => setPref("autoSpeak", !prefs.autoSpeak),
    testvoice: () => speak(Decks.greeting()),
    export: exportProgress,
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
    switchsave: () => {
        exportProgress();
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
    tourstart: () => openTour(null),
    invitetour: () => openTour(null),
    invitelater: () => {
        Tut.save(Tut.later(Tut.load(), Tut.today(), tutorial));
        if (show) show.invite = false;
        schedule();
    },
    // Each step starts from its own state, as the Android and iPhone tours make each step anew.
    tourstep: arg => {
        Object.assign(top(), {
            step: Number(arg), feedback: "", answered: undefined, fav: undefined, sel: undefined, dir: undefined, off: undefined, inText: undefined,
        });
        render();
        root.querySelector("#tour-title")?.focus();
    },
    tourclose: () => back(),
    // "Show" in the help: the screen the line speaks of.
    helpshow: target => {
        if (target.startsWith("tour:")) return openTour(target.slice(5));
        const screen = { "screen:categories": "categories", "screen:search": "search", "screen:reference": "grammar" }[target];
        if (screen) go(screen);
    },
    // The hints of the tutorial and the two older ones, on the hold of «Знаю» and on where the
    // starred cards are, come again from the start.
    showhints: () => {
        setPrefs({ hintDone: false, newKnownCount: 0, favHints: 0, favHintAt: 0 });
        Tut.save(Tut.resetHints(Tut.load()));
        top().reset = true;
        announce(t("Подсказки снова будут показываться."));
        schedule();
    },
    hintoff: id => {
        Tut.save(Tut.closed(Tut.load(), id));
        if (show?.tut === id) show.tut = null;
        if (top().tut === true && id === "search") top().tut = false;
        schedule();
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
        top().report = { key: arg, problem: null, text: "", email: T.state.email, error: "", image: null, imageError: false };
        schedule();
    },
    problem: arg => {
        top().report.problem = arg;
        schedule();
    },
    sendreport: () => {
        const r = top().report;
        const w = R.word(r.key);
        if (!r.problem || r.busy) return;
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
            navigator.share({ title: "НЕРодная речь", text: shareText() }).catch(() => {});
            return;
        }
        try {
            await navigator.clipboard.writeText(shareText());
            showSentToast(t("Текст со ссылками скопирован"));
        } catch {
            showSentToast(t("Не получилось скопировать"));
        }
    },
    rate: () => T.count("opened", "rate"),
    star: () => T.count("opened", "star"),
    doreset: () => {
        Object.assign(top(), { confirm: false, msg: t("Прогресс сброшен.") });
        R.resetAll();
        R.resetPosition();
    },
};

function countAnswer(w, a, learnedNow) {
    if (R.isArticle(w)) T.count("answers", a === KNOWN ? "hide" : "later");
    else T.count("answers", learnedNow ? "long" : a === KNOWN ? "know" : "dontknow");
}

function answer(a, learnedNow) {
    const e = top();
    if (e.name === "detail") {
        const w = R.word(e.arg);
        if (R.answer(w, a, learnedNow)) countAnswer(w, a, learnedNow);
        e.answered = a;
        e.learned = learnedNow;
    } else if (show) {
        const w = R.word(show.key);
        const check = R.isDue(R.shownProgress(w));
        if (R.answer(w, a, learnedNow)) countAnswer(w, a, learnedNow);
        show.answered = a;
        show.revealed = true;
        if (learnedNow) {
            show.hint = false;
            setPref("hintDone", true);
            showLearnedToast(check);
            R.step(1);
        } else if (a === KNOWN && show.fresh && !show.hintCounted) {
            show.hintCounted = true;
            show.hint = hintAfterNewKnown();
            if (show.hint) announce(`${longPressText()} ${longPressKeys()}`);
        }
    }
    schedule();
}

const longActions = {
    learned: () => answer(KNOWN, true),
    list: el => go("list", el.dataset.arg),
    favorites: () => go("list", "M:fav"),
};

// What a hold does, from a finger, a mouse or the keyboard.
const runLong = el => (el.closest("[data-scope=tour]") ? tourLongs : longActions)[el.dataset.long]?.(el);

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

// Long press: a timer started on touch, cancelled when the finger moves or lifts.
let pressTimer = 0;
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
    // A drag that starts on a focusable word selects nothing in Chrome: the word leaves the
    // keyboard's order for the press only, so the drag selects as on any other text.
    const word = ev.target.closest(".lw[tabindex]");
    if (word) {
        word.removeAttribute("tabindex");
        const back = () => word.setAttribute("tabindex", "0");
        window.addEventListener("pointerup", back, { once: true });
        window.addEventListener("pointercancel", back, { once: true });
    }
    const el = ev.target.closest("[data-long]");
    if (!el) return;
    const [x, y] = [ev.clientX, ev.clientY];
    pressTimer = setTimeout(() => {
        longFired = true;
        navigator.vibrate?.(20);
        runLong(el);
    }, 550);
    const cancel = e2 => {
        if (e2.type === "pointermove" && Math.hypot(e2.clientX - x, e2.clientY - y) < 10) return;
        clearTimeout(pressTimer);
        root.removeEventListener("pointermove", cancel);
    };
    root.addEventListener("pointermove", cancel);
    for (const t of ["pointerup", "pointercancel"]) root.addEventListener(t, cancel, { once: true });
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
    if (ev.target.closest?.("input, textarea")) return;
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
    // The live parts of a step of the tour act on that step only.
    if (el.closest("[data-scope=tour]")) return tourActs[el.dataset.act]?.(el.dataset.arg);
    actions[el.dataset.act]?.(el.dataset.arg, el);
});

const inputs = {
    reporttext: v => (top().report.text = v),
    reportemail: v => (top().report.email = v),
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
        const label = root.querySelector("[data-size-label]");
        if (label) label.textContent = t("Размер шрифта: %d", v);
        const sample = root.querySelector(".size-sample");
        if (sample) sample.style.fontSize = v * 0.6 + "px";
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
        showResults(e);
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

const menus = {
    target: v => askSwitch(Decks.pick(v, Decks.current().native)),
    native: v => askSwitch(Decks.pick(Decks.current().target, v)),
    uilang: v => setPref("uiLang", v),
};

root.addEventListener("change", async ev => {
    menus[ev.target.dataset.menu]?.(ev.target.value);
    const name = ev.target.dataset.input;
    if (name === "wordsize") setPref("wordSize", Number(ev.target.value));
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
    if (name === "importfile") {
        const file = ev.target.files?.[0];
        if (!file) return;
        try {
            const n = R.importProgress(JSON.parse(await file.text()));
            R.resetPosition();
            Tut.save(Tut.imported(Tut.load(), seenWords(), tutorial));
            top().msg = t("Загружен прогресс по %d %s.", n, plural(n, "слову", "словам", "словам"));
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
    const sent = await T.sendFeedback(message, email, appVersion);
    showSentToast(sent ? t("Спасибо! Сообщение отправлено") : t("Сообщение уйдёт, когда появится интернет"));
}

const learnedCount = () => R.words.reduce((n, w) => n + (R.progress(w).state === KNOWN ? 1 : 0), 0);

function sendStats() {
    T.sendPing(appVersion, learnedCount()).then(sent => sent && top().name === "settings" && schedule());
    T.flush().then(() => top().name === "settings" && schedule());
}

document.addEventListener("visibilitychange", () => document.visibilityState === "visible" && sendStats());
window.addEventListener("online", () => T.flush());

export async function start() {
    // Not before: the deck picked on a first start changes the settings while the cards load.
    onChange(schedule);
    history.replaceState({ depth: 1 }, "");
    crashOffer = T.pendingCrash();
    // Showing the first card already counts as progress.
    const fresh = !hasProgress();
    // Messages need no app version, so they do not wait for it.
    T.flush();
    const told = fetch("../app/app/build.gradle.kts").then(r => r.text()).then(t => {
        appVersion = t.match(/versionName\s*=\s*"([^"]+)"/)?.[1] ?? "";
        sendStats();
        return appVersion && fetch(R.ASSETS + "whatsnew.json").then(r => r.json()).then(all => {
            news = W.check(all, appVersion, fresh);
            if (news.length) schedule();
        });
    }).catch(() => {});
    Tut.start(Tut.today());
    // After the news, so that a hint never comes with them.
    Promise.allSettled([told]).then(() => fetch(R.ASSETS + "tutorial.json")).then(r => r.json()).then(c => {
        tutorial = c;
        tutorialReady = true;
        Tut.save(Tut.settle(Tut.load(), seenWords(), c));
        schedule();
    }).catch(() => {});
    render();
}
