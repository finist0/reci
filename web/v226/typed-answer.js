// The word typed on a card against the word of the card, without the screen. The same as
// TypedAnswer.kt and TypedAnswer.swift; tests/typed-answer.json holds the cases all three run.
//
// The keys are those of the search. Serbian and Russian are folded: stress marks, case, ё, and
// the two scripts of Serbian as one; Turkish and Azerbaijani too, for the capital of ı. The other
// languages stay as written but for case and punctuation.

import { fold, loose, loosen, isPlain, items, literalKey, kept } from "./search.js";

// The verdicts: the word, the word in plain Latin letters (kuca), a near miss, another word,
// nothing typed.
export const RIGHT = "right", LOOSE = "loose", NEAR = "near", WRONG = "wrong", EMPTY = "empty";
// What a near miss is about: «се», the article, the marks of the letters, a slip of the finger,
// one of several words of the answer, the word of another card with the same translation.
export const SE = "se", ARTICLE = "article", MARKS = "marks", TYPO = "typo", PART = "part", SYNONYM = "synonym";

const MAX_WORDS = 3;

const ARTICLES = {
    en: ["a", "an", "the"],
    de: ["der", "die", "das", "ein", "eine"],
    fr: ["le", "la", "les", "l", "un", "une"],
    es: ["el", "la", "los", "las", "un", "una"],
    it: ["il", "lo", "la", "i", "gli", "le", "l", "un", "una", "uno"],
    pt: ["o", "a", "os", "as", "um", "uma"],
    nl: ["de", "het", "een"],
    sv: ["en", "ett", "den", "det"],
    da: ["en", "et", "den", "det"],
    no: ["en", "ei", "et", "den", "det"],
    nb: ["en", "ei", "et", "den", "det"],
    nn: ["ein", "ei", "eit", "den", "det"],
    el: ["ο", "η", "το", "οι", "τα", "ένας", "μία", "μια", "ένα"],
};

const REFLEXIVE = {
    sr: ["se"], hr: ["se"], bs: ["se"], sh: ["se"], cnr: ["se"], sl: ["se", "si"], cs: ["se", "si"], sk: ["sa", "si"],
    pl: ["się"], bg: ["се"], mk: ["се"], de: ["sich"], nl: ["zich"], fr: ["se", "s"],
};

// The abbreviations of a dictionary for the object of a verb: jdn./etw. beobachten.
const OBJECTS = {
    de: ["jdn", "jdm", "jds", "jmd", "jmdn", "jmdm", "jmds", "etw"],
    en: ["sb", "sth", "smb", "smth"],
    fr: ["qn", "qc", "qqn", "qqch"],
};

// The neighbours of Serbian that write đ, which a keyboard without it types as dj.
const DJ = ["hr", "bs", "sh", "cnr"];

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

const FOLDED = ["sr", "ru", "tr", "az"];

// The signs a dictionary puts between the parts of one word: auf|fallen, um·schreiben.
const JOINTS = /(\S)[|·‧\u00ad](?=\S)/g;

// An English verb may be written with "to" or without it.
function key(text, p) {
    const s = text.replace(JOINTS, "$1");
    if (FOLDED.includes(p)) return fold(s, p);
    const k = words(literalKey(s));
    return p === "en" && k.startsWith("to ") ? k.slice(3) : k;
}

const withoutBrackets = s => s.replace(/\([^()]*\)/g, "");
// A transcription or a reading: dog [dɒɡ].
const withoutSquare = s => s.replace(/\[[^[\]]*\]/g, "");

// Outside the brackets: what parts whole answers, what parts the forms or synonyms of one, and a
// slash that joins single words (le/la collègue).
const BREAK = /(?:[;؛；]|\s[/／]|[/／]\s)(?![^()]*\))/;
const COMMA = /[,،、，](?![^()]*\))/;
const SLASH = /[/／](?![^()]*\))/;

// An article, a reflexive word or an object on its own is no answer, but belongs to what follows.
const minor = (s, p) => [ARTICLES, REFLEXIVE, OBJECTS].some(m => m[p]?.includes(key(s, p)));

// "le/la petit/petite ami" is "le petit ami" and "la petite ami": the first words of the slashes
// together, then the second ones.
function sides(s) {
    const ws = s.split(/\s+/).map(w => w.split(/[/／]/));
    const n = Math.max(...ws.map(w => w.length));
    return n === 1 ? [] : Array.from({ length: n }, (_, i) => ws.map(w => w[Math.min(i, w.length - 1)]).join(" "));
}

const withoutObjects = (s, p) => s.split(/\s+/).filter(w => !OBJECTS[p]?.includes(key(w, p))).join(" ");

// The ways to write one answer: with the words or letters in brackets and without them, each side
// of a slash, without the abbreviation of an object.
const ways = (s, p) => [s, s.replace(/[()]/g, ""), withoutBrackets(s)].flatMap(b => [b, ...sides(b)]).flatMap(b => [b, withoutObjects(b, p)]);

// What passes for the answer: all of it, a part of "a / b" or "a; b", the part before a comma
// ("go, went, gone", "der Hund, -e"). And what is only one of its words: the parts after a comma
// and the sides of a slash that joins them ("der Hund/die Hunde").
function variants(answer, p) {
    const whole = withoutSquare(answer);
    const parts = [];
    for (const s of whole.split(BREAK)) {
        if (parts.length && minor(parts.at(-1), p)) parts.push(`${parts.pop().trim()}/${s.trim()}`);
        else parts.push(s);
    }
    // "Haus, das" does not ask for "das", "der, die, das" does. After "-" comes an ending.
    const rest = parts.flatMap(s => {
        const [first, ...others] = s.split(COMMA);
        return [...others.filter(o => !/^\s*[-–~]/.test(o) && (minor(first, p) || !minor(o, p))), ...s.split(SLASH).filter(o => !minor(o, p))];
    });
    return {
        full: [whole, ...parts, ...parts.map(s => s.split(COMMA)[0])].flatMap(s => ways(s, p)),
        part: rest.flatMap(s => ways(s, p)),
    };
}

// Whether a card of this word asks to type it: not a phrase, nor an article of the reference, nor a
// text of a deck far longer than a word, whose variants take long to make.
const LONGEST = 1024;
export function typeable(answer, pos, lang) {
    if (pos === "phrase" || pos === "compare" || pos === "note" || answer.length > LONGEST) return false;
    const k = key(withoutBrackets(withoutSquare(answer)), primary(lang));
    return k !== "" && k.split(" ").length <= MAX_WORDS;
}

// The one way to write the answer that letter tiles build (letter-tiles.js), with what stands before
// the word itself and is given: an article, the "to" of an English verb. A phrase is whole with
// its commas.
export function whole(answer, lang, phrase = false) {
    const p = primary(lang), part = withoutSquare(answer).split(BREAK)[0], head = part.split(COMMA)[0];
    const some = (phrase ? [part] : [head, part]).find(s => key(withoutBrackets(s), p) && !minor(withoutBrackets(s), p));
    const all = (some ? withoutBrackets(some) : withoutSquare(answer).replace(/[()]/g, " ")).replace(JOINTS, "$1");
    // The first side of a slash: "le" of le/la, but all of "der Hund" of der Hund/die Hunde.
    const words = [];
    for (const word of all.trim().split(/\s+/)) {
        const [first, second] = word.split(/[/／]/);
        words.push(first);
        if (second && minor(second, p) && !minor(first, p)) break;
    }
    const text = withoutObjects(words.join(" "), p), [, lead, rest] = text.match(/^(\p{L}+(?:['’]|\s+))(\S.*)$/u) ?? [];
    const given = lead && (ARTICLES[p]?.includes(key(lead, p)) || p === "en" && /^to\s/i.test(lead)) && !rest.split(" ").every(w => minor(w, p));
    return given ? { given: lead, text: rest } : { given: "", text };
}

// Every way to write the answer that passes for it.
export const accepted = (answer, lang) => variants(answer, primary(lang)).full;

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

const without = (k, some) => k.split(" ").filter(w => !some.includes(w)).join(" ");

function withoutArticle(k, articles) {
    const at = k.indexOf(" ");
    return at > 0 && articles.includes(k.slice(0, at)) ? k.slice(at + 1) : k;
}

// The vowel points of Hebrew and Arabic: most texts leave them out.
const POINTS = /[\u0591-\u05bd\u05bf\u05c1\u05c2\u05c4\u05c5\u05c7\u064b-\u0652\u0670]/g;
const withoutPoints = s => s.replace(POINTS, "");
const pointed = s => withoutPoints(s) !== s;

const unmarked = k => loosen(withoutPoints(k.normalize("NFD").replace(/[\u0300-\u036f]/g, "")).normalize("NFC"));

// The typed key t against the key k of one variant: the kind and what a near miss is about.
function compare(t, k, p, plain) {
    if (t === k) return [RIGHT, null];
    // Not by loose(): it takes the "dj" of подједнако for đ too, and "podednako" would pass.
    if (p === "sr" && plain && (t === loosen(k) || t === loosen(k.replaceAll("đ", "dj")))) return [LOOSE, null];
    // đ typed as dj is a mark left out. Only where the answer has đ: the dj of odjednom is
    // two letters.
    if (DJ.includes(p) && t.includes("dj") && k.includes("đ")) {
        const [kind, hint] = compare(t.replaceAll("dj", "đ"), k.replaceAll("dj", "đ"), p, plain);
        if (kind !== WRONG) return [NEAR, hint ?? MARKS];
    }
    const lax = s => (p === "sr" && plain ? loose(s) : s);
    const a = lax(t), b = lax(k);
    const reflexive = REFLEXIVE[p];
    if (a !== b && reflexive && without(a, reflexive) === without(b, reflexive)) return [NEAR, SE];
    const articles = ARTICLES[p];
    if (articles && withoutArticle(a, articles) === withoutArticle(b, articles)) return [NEAR, ARTICLE];
    if (UNSPACED.includes(p)) return [WRONG, null];
    const bare = s => unmarked(p === "sr" ? loose(s) : s);
    if (bare(a) === bare(b)) return [NEAR, MARKS];
    // Characters, not UTF-16 units: the three languages of the ports count units differently.
    const x = Array.from(a), y = Array.from(b);
    return distance(x, y) <= slips(y.filter(c => c !== " ").length) ? [NEAR, TYPO] : [WRONG, null];
}

// One word of several, typed as it is, says more than a near miss of the whole.
const ORDER = [RIGHT, LOOSE, PART, NEAR, WRONG];
const rank = (kind, hint) => ORDER.indexOf(hint === PART ? PART : kind);

const passes = kind => kind === RIGHT || kind === LOOSE;

// The verdict on what was typed for a word: its kind, what a near miss is about, and the letters
// of both (diff). The best of the variants counts, the first of equals. synonyms gives the words of
// other cards that the question of this one asks for as well; it reads the whole deck, so it is
// called only for an answer that does not pass.
export function check(typed, answer, lang, synonyms = () => []) {
    const p = primary(lang);
    if (!key(typed, p)) return { kind: EMPTY, hint: null, diff: [] };
    const plain = isPlain(typed);
    const { full, part } = variants(answer, p);
    let best = null;
    const weigh = (v, partial) => {
        // Points count only where both have them.
        const [x, y] = pointed(typed) && pointed(v) ? [typed, v] : [typed, v].map(withoutPoints);
        const k = key(y, p);
        if (!k) return;
        let [kind, hint] = compare(key(x, p), k, p, plain);
        if (partial && passes(kind)) [kind, hint] = [NEAR, PART];
        if (!best || rank(kind, hint) < rank(best.kind, best.hint)) best = { kind, hint, x, y };
    };
    for (const v of full) weigh(v, false);
    for (const v of part) weigh(v, true);
    const guess = best.kind === WRONG || best.hint === TYPO || best.hint === MARKS;
    if (guess && synonyms().some(s => passes(check(typed, s, lang).kind))) return { kind: NEAR, hint: SYNONYM, diff: [] };
    return { kind: best.kind, hint: best.hint, diff: diff(best.x, best.y, p) };
}

// The words of the other cards of the deck that the translation of w asks for as well: the same
// part of speech and a translation in common.
export function synonyms(w, words) {
    const senses = c => c.meanings.flatMap(m => items(m.toLowerCase()));
    const own = new Set(senses(w));
    return words.filter(c => c.key !== w.key && c.pos === w.pos && senses(c).some(m => own.has(m))).map(c => c.cyr);
}

// The answer a verdict gives: true is «Знаю», false «Не знаю»; a near miss gives none, since only
// the user can tell a slip from a word not known.
export const knows = kind => (kind === NEAR ? null : passes(kind));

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
