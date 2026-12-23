// The word typed on a card against the word of the card, without the screen. The same as
// TypedAnswer.kt and TypedAnswer.swift; tests/typed-answer.json holds the cases all three run.
//
// The keys are those of the search. Serbian and Russian are folded: stress marks, case, ё, and
// the two scripts of Serbian as one. The other languages stay as written but for case and
// punctuation: fold() takes marks off Latin vowels, and "esta" would pass for "está".

import { fold, loose, isPlain, literalKey, kept } from "./search.js";

// The verdicts: the word, the word in plain Latin letters (kuca), a near miss, another word,
// nothing typed.
export const RIGHT = "right", LOOSE = "loose", NEAR = "near", WRONG = "wrong", EMPTY = "empty";
// What a near miss is about: «се», the article, the marks of the letters, a slip of the finger.
export const SE = "se", ARTICLE = "article", MARKS = "marks", TYPO = "typo";

const MAX_WORDS = 3;

const ARTICLES = {
    de: ["der", "die", "das", "ein", "eine"],
    fr: ["le", "la", "les", "l", "un", "une"],
    es: ["el", "la", "los", "las", "un", "una"],
    it: ["il", "lo", "la", "i", "gli", "le", "l", "un", "una", "uno"],
    pt: ["o", "a", "os", "as", "um", "uma"],
    nl: ["de", "het", "een"],
};

// Written without spaces: one other character is another word there, not a slip.
const UNSPACED = ["ja", "zh", "yue", "th", "lo", "km", "my", "bo"];

// An imported deck may name a script or a region: sr-Latn.
const primary = lang => lang.toLowerCase().split("-")[0];

// Letters, digits and marks, with one space for whatever stands between them.
function words(text) {
    let out = "", gap = false;
    for (const ch of text) {
        if (!kept(ch, ch.codePointAt(0))) {
            gap = true;
            continue;
        }
        if (gap && out) out += " ";
        gap = false;
        out += ch;
    }
    return out;
}

// An English verb may be written with "to" or without it.
function key(text, p) {
    if (p === "sr" || p === "ru") return fold(text, p);
    const k = words(literalKey(text));
    return p === "en" && k.startsWith("to ") ? k.slice(3) : k;
}

const withoutBrackets = s => s.replace(/\([^()]*\)/g, " ");

// What passes for the answer: all of it, a part of "a / b" or "a; b", the part before a comma
// ("go, went, gone", "der Hund, -e"), each with the words in brackets and without them.
function variants(answer) {
    const parts = answer.split(/[;/]/);
    return [answer, ...parts, ...parts.map(p => p.split(",")[0])].flatMap(p => [p, withoutBrackets(p)]);
}

// Whether a card of this word asks to type it: not a phrase, nor an article of the reference.
export function typeable(answer, pos, lang) {
    if (pos === "phrase" || pos === "compare" || pos === "note") return false;
    const k = key(withoutBrackets(answer), primary(lang));
    return k !== "" && k.split(" ").length <= MAX_WORDS;
}

// How many letters to change, put in, leave out or swap with the next one.
function distance(x, y) {
    const d = Array.from({ length: x.length + 1 }, (_, i) => Array.from({ length: y.length + 1 }, (_, j) => i + j));
    for (let i = 1; i <= x.length; i++) {
        for (let j = 1; j <= y.length; j++) {
            d[i][j] = Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + (x[i - 1] === y[j - 1] ? 0 : 1));
            if (i > 1 && j > 1 && x[i - 1] === y[j - 2] && x[i - 2] === y[j - 1]) d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
        }
    }
    return d[x.length][y.length];
}

const slips = letters => (letters < 5 ? 0 : letters < 10 ? 1 : 2);

const withoutSe = k => k.split(" ").filter(w => w !== "se").join(" ");

function withoutArticle(k, articles) {
    const at = k.indexOf(" ");
    return at > 0 && articles.includes(k.slice(0, at)) ? k.slice(at + 1) : k;
}

const unmarked = k => k.normalize("NFD").replace(/[\u0300-\u036f]/g, "").normalize("NFC").replaceAll("ß", "ss");

// The typed key t against the key k of one variant: the kind and what a near miss is about.
function compare(t, k, p, plain) {
    if (t === k) return [RIGHT, null];
    const lax = s => (p === "sr" && plain ? loose(s) : s);
    const a = lax(t), b = lax(k);
    if (a === b) return [LOOSE, null];
    if (p === "sr" && withoutSe(a) === withoutSe(b)) return [NEAR, SE];
    const articles = ARTICLES[p];
    if (articles && withoutArticle(a, articles) === withoutArticle(b, articles)) return [NEAR, ARTICLE];
    if (UNSPACED.includes(p)) return [WRONG, null];
    const bare = s => unmarked(p === "sr" ? loose(s) : s);
    if (bare(a) === bare(b)) return [NEAR, MARKS];
    // Characters, not UTF-16 units: the three languages of the ports count units differently.
    const x = Array.from(a), y = Array.from(b);
    return distance(x, y) <= slips(y.filter(c => c !== " ").length) ? [NEAR, TYPO] : [WRONG, null];
}

const ORDER = [RIGHT, LOOSE, NEAR, WRONG];

// The verdict on what was typed for a word: its kind, what a near miss is about, and the letters
// of both (diff). The best of the variants counts, the first of equals.
export function check(typed, answer, lang) {
    const p = primary(lang), t = key(typed, p);
    if (!t) return { kind: EMPTY, hint: null, diff: [] };
    const plain = isPlain(typed);
    let best = null;
    for (const v of variants(answer)) {
        const k = key(v, p);
        if (!k) continue;
        const [kind, hint] = compare(t, k, p, plain);
        if (!best || ORDER.indexOf(kind) < ORDER.indexOf(best.kind)) best = { kind, hint, variant: v };
    }
    return { kind: best.kind, hint: best.hint, diff: diff(typed, best.variant, p) };
}

// The answer a verdict gives: true is «Знаю», false «Не знаю»; a near miss gives none, since only
// the user can tell a slip from a word not known.
export const knows = kind => (kind === NEAR ? null : kind === RIGHT || kind === LOOSE);

const CYRILLIC = /[\u0400-\u04ff]/;

// What was typed against the answer, as runs [type, text] of their keys: "equal"; "marked", a
// letter of the answer typed without its mark; "extra", typed only; "missing", in the answer
// only. Serbian is in Latin letters, unless both are in Cyrillic.
function diff(typed, answer, p) {
    const cyrillic = p === "sr" && CYRILLIC.test(typed) && CYRILLIC.test(answer);
    const latin = p === "sr" && !cyrillic;
    // A keyboard without Serbian types đ as dj: one letter.
    const letters = s => (cyrillic ? Array.from(fold(s, "")) : latin ? key(s, p).match(/dj|./gu) : Array.from(key(s, p)));
    const x = letters(typed), y = letters(answer);
    const marked = (a, b) => latin && a !== b && loose(a) === loose(b);
    const cost = (a, b) => (a === b ? 0 : marked(a, b) ? 1 : 3);
    const d = Array.from({ length: x.length + 1 }, (_, i) => Array.from({ length: y.length + 1 }, (_, j) => 2 * (i + j)));
    for (let i = 1; i <= x.length; i++) {
        for (let j = 1; j <= y.length; j++) d[i][j] = Math.min(d[i - 1][j - 1] + cost(x[i - 1], y[j - 1]), d[i - 1][j] + 2, d[i][j - 1] + 2);
    }
    // From the end back. Of equal ways a pair of letters goes first, then a letter left out: the
    // order makes the runs the same in the three ports.
    const out = [];
    let extra = "", missing = "";
    const add = (type, text) => {
        if (!text) return;
        if (out[0]?.[0] === type) out[0][1] = text + out[0][1];
        else out.unshift([type, text]);
    };
    // Changes in a row read as all that was typed, then all that was meant.
    const flush = () => {
        add("missing", missing);
        add("extra", extra);
        extra = missing = "";
    };
    let i = x.length, j = y.length;
    while (i > 0 || j > 0) {
        if (i > 0 && j > 0 && d[i][j] === d[i - 1][j - 1] + cost(x[i - 1], y[j - 1])) {
            const a = x[--i], b = y[--j];
            if (a === b || marked(a, b)) {
                flush();
                add(a === b ? "equal" : "marked", b);
            } else {
                extra = a + extra;
                missing = b + missing;
            }
        } else if (j > 0 && d[i][j] === d[i][j - 1] + 2) missing = y[--j] + missing;
        else extra = x[--i] + extra;
    }
    flush();
    return out;
}
