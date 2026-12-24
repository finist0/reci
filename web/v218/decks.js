// Language pairs and the interface language, the counterpart of data/Deck.kt. A deck has the
// language learned (target) and the user's own (native), the language of the translations.
// Decks are listed in assets/decks.json, so a new pair needs data only.

import * as Store from "./store.js";
import { prefs, setPref, deck, useDeck, setStores, hasProgress, FIRST } from "./store.js";
import { textToLatin, toLatin } from "./data.js";
import { searchPair } from "./search.js";


export function sectionOnCard(selected,memberships) {
    return memberships.filter(id => selected.includes(id)).sort()[0] ?? selected.filter(id => !id.startsWith("S:")).sort()[0];
}

export let all = [{ id: FIRST, target: "sr", native: "ru", words: "words.json", grammar: "grammar.json" }];

// Asset readers enumerate all. Settings and study also see private pairs.
export let available = all;

// Russian text -> language -> translation. Russian is the key, so code reads as before.
let table = {};

// Serbian and the languages close to it.
const SERBIAN = ["sr", "hr", "bs", "sh", "cnr", "mk", "sl"];
const RUSSIAN_READERS = ["ru", "uk", "be"];
const browserLang = langs => String(langs[0] ?? "").toLowerCase().split(/[-_]/)[0];

// A first start opens Serbian with Russian translations in a browser set to Russian, Ukrainian or
// Belarusian, Russian for Serbs in one set to Serbian or a close language, and Serbian with
// English translations elsewhere.
export function guess(langs = navigator.languages ?? [navigator.language]) {
    const lang = browserLang(langs);
    const id = RUSSIAN_READERS.includes(lang) ? FIRST : SERBIAN.includes(lang) ? "ru-sr" : "sr-en";
    return all.some(d => d.id === id) ? id : FIRST;
}

// Progress belongs to the language learned, not to the deck: a Serbian word learned with
// Russian translations stays learned with English ones. Keep the historical store aliases.
export function store(id) {
    const d = available.find(x => x.id === id);
    return d ? languageStore(d.target) : id;
}

export function languageStore(tag) {
    if (tag === "sr") return "sr-ru";
    if (tag === "ru") return "ru-sr";
    return all.find(x => x.target === tag && x.words)?.id
        ?? "language-" + Array.from(new TextEncoder().encode(tag), b => b.toString(16).padStart(2, "0")).join("");
}

// The interface language of a first start: the browser's, if the interface speaks it, and
// Russian where the translations are Russian.
export function guessUi(langs = navigator.languages ?? [navigator.language]) {
    const lang = browserLang(langs);
    return RUSSIAN_READERS.includes(lang) ? "ru" : SERBIAN.includes(lang) ? "sr" : "en";
}

const LATIN_READERS = ["hr", "bs", "sl", "sh", "cnr"];

// A first start shows Serbian in Latin letters in a browser set to a language written in them.
export function guessLatin(langs = navigator.languages ?? [navigator.language]) {
    const lang = browserLang(langs);
    return LATIN_READERS.includes(lang) || lang === "sr" && /[-_]latn\b/i.test(String(langs[0]));
}

// The values of prefs.uiLang, in the order they are offered.
export const UI_LANGS = ["ru", "sr", "en"];

// An interface language named in itself, so that a user who cannot read the interface finds
// their own.
export const uiName = code => code === "ru" ? "Русский" : code === "sr" ? (prefs.latinFirst ? "Srpski" : "Српски") : "English";

// A first start asks for the languages on a screen of its own (ui.js): "pair" until they are
// chosen, then "done".
const INTRO = "reci.intro";

function intro() {
    try {
        return localStorage.getItem(INTRO);
    } catch {
        return "done";
    }
}

function setIntro(v) {
    try {
        localStorage.setItem(INTRO, v);
    } catch {
        // Storage blocked: the guess stays, as before there was a choice.
    }
}

export const pairPending = () => intro() === "pair";
export const pairChosen = () => setIntro("done");

// Earlier users learned the first deck before there was a choice, and kept the interface in the
// deck's native language before that was a choice. Once stored, the interface language changes
// only in the settings.
export function includePairs(families = []) {
    available = [...all];
    const ordered = [...families].sort((a,b) => a.learned < b.learned ? -1 : a.learned > b.learned ? 1 :
        a.translation < b.translation ? -1 : a.translation > b.translation ? 1 : 0);
    for (const {learned:target, translation:native} of ordered) {
        if (!available.some(d => d.target === target && d.native === native))
            available.push({id:"pair." + target + "." + native, target, native, words:"", grammar:""});
    }
    Store.setCatalogue(available,families);
}

export function init(decks, ui, families) {
    if (!families && available !== all) Store.setCatalogue([]);
    if (decks?.length) all = decks;
    available = all;
    if (families) includePairs(families);
    table = ui ?? {};
    setStores(store);
    const earlier = prefs.currentKey || hasProgress();
    if (!deck()) {
        useDeck(earlier ? FIRST : guess());
        if (!earlier && intro() === null) setIntro("pair");
        if (!earlier) setPref("latinFirst", guessLatin());
    }
    if (!prefs.uiLang) {
        const native = current().native;
        setPref("uiLang", earlier && (["ru","sr","en"].includes(native)) ? native : guessUi());
    }
}

// The deck whose card is drawn (viewAs), else the one learned.
let viewed = null;
// The deck learned, whatever card is drawn.
export const learned = () => available.find(d => d.id === deck()) ?? all[0];
export const current = () => viewed ?? learned();
// The deck of the pair of languages the search looks in: the one learned unless the user picked
// another there, whose cards are only looked at.
export const searched = () => searchPair(prefs.searchPair, learned(), all);
// The pairs of languages the search offers: those of our decks, and the one learned.
export const searchPairs = () => (all.includes(learned()) ? all : [...all, learned()]);

// Runs fn with deck d taken as the current one: its languages, not its progress (repo.js viewAs).
export function viewAs(d, fn) {
    const before = viewed;
    viewed = d;
    try {
        return fn();
    } finally {
        viewed = before;
    }
}

// Tests set it to see a language without switching decks.
export const i18n = { override: null };

export const lang = () => i18n.override ?? prefs.uiLang;

// For dates and language names: Serbian in the script the user reads.
export const locale = () => (lang() === "sr" && prefs.latinFirst ? "sr-Latn" : lang());

export function tIn(l, ru) {
    if (l === "ru") return ru;
    const s = table[ru]?.[l] ?? ru;
    return l === "sr" && prefs.latinFirst ? textToLatin(s) : s;
}

// %s and %d take the arguments in turn.
const format = (s, args) => {
    let i = 0;
    return args.length ? s.replace(/%[sd]/g, () => String(args[i++])) : s;
};

// t("Учить %d %s", n, what) in the user's language.
export const t = (ru, ...args) => format(tIn(lang(), ru), args);

// A text given in every language of the interface, {ru, sr, en}.
export const tOf = texts => (lang() === "sr" && prefs.latinFirst ? textToLatin(texts.sr) : texts[lang()]);

// Russian and Serbian have three plural forms, English two: the forms are given in Russian.
export function plural(n, one, few, many) {
    if (lang() === "en") return t(n === 1 ? one : many);
    const m10 = n % 10, m100 = n % 100;
    if (m10 === 1 && m100 !== 11) return t(one);
    if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return t(few);
    return t(many);
}

// Cyrillic in the translations that the script setting turns into Latin: Serbian ones, or
// Serbian words quoted in translations into a language not written in Cyrillic.
const CYRILLIC = ["ru", "sr"];
export const serbianInNative = d => d.native === "sr" || (d.target === "sr" && !CYRILLIC.includes(d.native));

const inTarget = s => (prefs.latinFirst && current().target === "sr" ? toLatin(s) : s);
const inNative = s => (prefs.latinFirst && serbianInNative(current()) ? toLatin(s) : s);

// {...} in a card's text holds words of the deck's other language: Russian quoted in a Serbian
// note, a Russian gloss in the forms of a Serbian word. Each part keeps the script of its own.
const mixed = (s, own, other) => s.replace(/\{([^}]*)\}|[^{]+|\{/g, (m, inner) => (inner === undefined ? own(m) : other(inner)));

// The parts of a text in the user's own language, each in its script: [text, whether it is a
// word of the language learned, one in {...}], for a screen that tells the two apart.
export const nativeParts = s => [...s.matchAll(/\{([^}]*)\}|[^{]+|\{/g)].map(m => (m[1] === undefined ? [inNative(m[0]), false] : [inTarget(m[1]), true]));

// Text in the language learned: Serbian in the script the user reads first.
export const primary = s => mixed(s, inTarget, inNative);

// Text in the user's own language: a translation, a note, a grammar label.
export const native = s => mixed(s, inNative, inTarget);

// The script setting matters wherever Serbian is shown.
export const hasSerbian = () => current().target === "sr" || current().native === "sr" || lang() === "sr";

function langName(code, l) {
    const shipped = {sr:"сербский", ru:"русский", en:"английский"};
    if (Object.hasOwn(shipped,code)) return tIn(l,shipped[code]);
    try { return new Intl.DisplayNames([l === "sr" && prefs.latinFirst ? "sr-Latn" : l], {type:"language"}).of(code) ?? code; }
    catch { return code; }
}

// A language as an option of the settings, named in the interface language.
export const name = code => {
    const s = langName(code, lang());
    return s[0].toUpperCase() + s.slice(1);
};

// The settings choose the language learned and the language of the translations, not a deck.
export const targets = () => [...new Set(available.map(d => d.target))];
export function pickLearned(target) {
    const saved = Store.lastTranslation(target);
    return pick(target,natives(target).includes(saved) ? saved : current().native);
}
export const natives = target => available.filter(d => d.target === target).map(d => d.native);

// The deck of the two languages, else the first one of the language learned: a change of the
// language learned keeps the translations where a deck has them.
export const pick = (target, native) =>
    available.find(d => d.target === target && d.native === native) ?? available.find(d => d.target === target);

const target = () => current().target;

export const howToSay = () =>
    (target() === "ru" ? t("Как сказать по-русски") : target() === "en" ? t("Как сказать по-английски") : t("Как сказать по-сербски"));

// A word to show the font size and the stress marks on.
export const sample = () => (target() === "sr" ? "реч" : target() === "ru" ? "сло́во" : "word");

// How the stress setting looks: Serbian marks four accents, Russian only the place.
export const accentSamples = () => (target() === "sr" ? ["ку̏ћа", "ку́ћа", "кућа"] : ["доро́га", "дорога"]);

// Search: a word in the user's language, or in the language learned.
export const meaningHint = () =>
    (searched().native === "sr" ? t("слово по-сербски") : searched().native === "en" ? t("слово по-английски") : t("слово по-русски"));
// The letters of the language searched that the user's keyboard lacks, offered under the search
// field a row per alphabet, named in itself: ј and j look alike. The Serbian ones that neither a
// Russian nor a Latin keyboard has, the script the user reads first before the other; the Russian
// ones that a Serbian keyboard has not (Deck.kt).
const CYRILLIC_LETTERS = ["ћирилица", ["ђ", "ј", "љ", "њ", "ћ", "џ"]];
const LATIN_LETTERS = ["latinica", ["č", "ć", "đ", "š", "ž"]];
const RUSSIAN_LETTERS = ["кириллица", ["ё", "й", "щ", "ъ", "ы", "ь", "э", "ю", "я"]];
export const searchLetters = () => (searched().target === "ru" ? [RUSSIAN_LETTERS] : searched().target !== "sr" ? []
    : prefs.latinFirst ? [LATIN_LETTERS, CYRILLIC_LETTERS] : [CYRILLIC_LETTERS, LATIN_LETTERS]);
export const wordHint = () => (searched().target === "sr" ? "реч, reč" : searched().target === "ru" ? "слово" : "word");

export const noVoice = () => (target() === "ru" ? t("Нет русского голоса") : target() === "en" ? t("Нет английского голоса")
    : target() === "sr" ? t("Нет сербского, хорватского или боснийского голоса") : t("Нет голоса этого языка на устройстве"));

// What the voice test says: in the language of an imported deck, its name.
export const greeting = () => (target() === "ru" ? "Добрый день" : target() === "en" ? "Good afternoon" : target() === "sr" ? "Добар дан"
    : langName(target(), target()));

export function shareText() {
    switch (current().id) {
        case "ru-sr": return t("НЕРодная речь — русские слова для тех, кто говорит по-сербски: карточки с ударениями и примерами. Бесплатно.");
        case "sr-en": return t("НЕРодная речь — сербские слова для тех, кто говорит по-английски: карточки с ударениями и примерами. Бесплатно.");
        case "ru-en": return t("НЕРодная речь — русские слова для тех, кто говорит по-английски: карточки с ударениями и примерами. Бесплатно.");
        default: return t("НЕРодная речь — сербские слова для тех, кто говорит по-русски: карточки с ударениями, примерами и грамматикой. Бесплатно.");
    }
}
