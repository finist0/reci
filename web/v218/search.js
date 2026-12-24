// The search over the cards and the reference of one or more decks, without the screen: text
// folding, the fields of a card, match tiers, order and sections. The same as SearchCore.kt and
// SearchCore.swift; tests/search-text.json and tests/search.json hold the cases all three run.

import { plainExample } from "./anki/anki-text.js";

// Characters NFC and NFD leave alone: ASCII and Latin-1 up to the accented letters, đ, the
// Serbian and Russian Cyrillic letters but й, ё and those with marks, and the punctuation of
// U+2010-U+205E. Text of them only needs neither, the common case: a deck has tens of thousands
// of fields. Й and ё are NFC as they are, and NFD gives them no mark copied() takes off.
const RANGES = "\\u0000-\\u00BF\\u0110\\u0111\\u0402\\u0404-\\u0406\\u0408-\\u040B\\u040F-\\u0418\\u041A-\\u0438\\u043A-\\u044F\\u0452\\u0454-\\u0456\\u0458-\\u045B\\u045F\\u2010-\\u2027\\u2030-\\u205E";
const STABLE = new RegExp(`^[${RANGES}]*$`);
const NO_MARKS = new RegExp(`^[${RANGES}\\u0401\\u0419\\u0439\\u0451]*$`);
// The marks copied() takes off.
const MARKS = /[\u0300\u0301\u0304\u030F\u0311]/;
const LATIN = {
    "а": "a", "б": "b", "в": "v", "г": "g", "д": "d", "ђ": "đ", "е": "e", "ж": "ž", "з": "z",
    "и": "i", "ј": "j", "к": "k", "л": "l", "љ": "lj", "м": "m", "н": "n", "њ": "nj", "о": "o",
    "п": "p", "р": "r", "с": "s", "т": "t", "ћ": "ć", "у": "u", "ф": "f", "х": "h", "ц": "c",
    "ч": "č", "џ": "dž", "ш": "š",
};
const TABLE = [];
for (const [c, l] of Object.entries(LATIN)) TABLE[c.charCodeAt(0) - 0x400] = l;

// Whether a character is a letter, a decimal digit or a combining mark: the ones a key keeps.
const KEPT = new Map();
export function kept(ch, c) {
    if (c < 0x80) return (c >= 0x61 && c <= 0x7a) || (c >= 0x30 && c <= 0x39) || (c >= 0x41 && c <= 0x5a);
    if (c >= 0x400 && c <= 0x4ff) return c !== 0x482;
    if (c >= 0x300 && c <= 0x36f) return true;
    let v = KEPT.get(ch);
    if (v === undefined) KEPT.set(ch, (v = /^[\p{L}\p{Nd}\p{M}]$/u.test(ch)));
    return v;
}

// What copied() does, faster on long text: in NFD text, the marks above off after a vowel or р
// of either script.
const CYRILLIC_VOWELS = new Set([..."аеиоурАЕИОУРяюыэёЯЮЫЭЁ"].map(c => c.charCodeAt(0)));
const VOWELS = new Set([...CYRILLIC_VOWELS, ...[..."aeiourAEIOUR"].map(c => c.charCodeAt(0))]);
const isMark = c => (c >= 0x300 && c <= 0x36f) || (c >= 0x483 && c <= 0x489) || (c >= 0x591 && /\p{Mn}/u.test(String.fromCharCode(c)));

function unmarked(nfd, vowels = VOWELS) {
    let out = "", vowel = false;
    for (let i = 0; i < nfd.length; i++) {
        const c = nfd.charCodeAt(i);
        const mark = c === 0x300 || c === 0x301 || c === 0x304 || c === 0x30f || c === 0x311;
        if (!mark || !vowel) out += nfd[i];
        if (!isMark(c)) vowel = vowels.has(c);
    }
    return out;
}

// Serbian by its primary subtag: an imported deck may name its script or region (sr-Latn).
export const serbian = lang => lang === "sr" || lang.startsWith("sr-");

// Our decks mark stress on Latin vowels too: Serbian in Latin letters, quoted in their Russian and
// English text. In another language an acute or a grave on a Latin vowel is a letter of its own
// (é), and only the stress marks of Cyrillic vowels go.
const latinStress = lang => !lang || lang === "ru" || lang === "en" || serbian(lang);

// Turkish and Azerbaijani have a dotless ı: I is its capital, İ that of i.
const turkic = lang => ["tr", "az"].includes(lang.split("-")[0]);

// The key a text is looked up by, in the language it is in:
// 1. stress and length marks off, as copied() takes them (only those of Cyrillic vowels in a
//    language other than ours, as strip() does);
// 2. NFC, lower case (Turkish I as ı), ё as е;
// 3. brackets [ ] { } off, any run of characters other than letters, decimal digits and
//    combining marks a single space, no space at the ends;
// 4. Serbian in Latin letters: NFD, the 30 Serbian Cyrillic letters as toLatin() writes them in
//    lower case, NFC; so кућа and kuća are one key.
// Done in one pass over the text, with checks that only spare work.
export function fold(text, lang) {
    let s = text;
    if (!NO_MARKS.test(s)) {
        const nfd = s.normalize("NFD");
        s = (MARKS.test(nfd) ? unmarked(nfd, latinStress(lang) ? VOWELS : CYRILLIC_VOWELS) : s).normalize("NFC");
    }
    if (turkic(lang)) s = s.replaceAll("I", "ı").replaceAll("İ", "i");
    s = s.toLowerCase();
    if (s.includes("ё")) s = s.replaceAll("ё", "е");
    // A Serbian letter with a mark goes into Latin letters apart from it (NFD), so the text of
    // such letters is put into Latin after the pass.
    const later = serbian(lang) && !STABLE.test(s);
    const sr = serbian(lang) && !later;
    let out = "", gap = false;
    for (let i = 0; i < s.length; i++) {
        let c = s.charCodeAt(i), ch = s[i];
        if (c === 0x5b || c === 0x5d || c === 0x7b || c === 0x7d) continue;
        if (c >= 0xd800 && c <= 0xdbff && i + 1 < s.length) {
            ch = s.slice(i, i + 2);
            c = ch.codePointAt(0);
            i++;
        }
        if (!kept(ch, c)) {
            gap = true;
            continue;
        }
        if (gap && out) out += " ";
        gap = false;
        out += (sr && c >= 0x400 && c < 0x460 && TABLE[c - 0x400]) || ch;
    }
    return later ? latin(out.normalize("NFD")).normalize("NFC") : out;
}

function latin(s) {
    let out = "";
    for (let i = 0; i < s.length; i++) {
        const c = s.charCodeAt(i);
        out += (c >= 0x400 && c < 0x460 && TABLE[c - 0x400]) || s[i];
    }
    return out;
}

const LOOSE = { "č": "c", "ć": "c", "š": "s", "ž": "z", "đ": "d" };

// A folded Serbian key without the letters a keyboard without Serbian lacks: kuća as kuca, đak
// and djak as dak, džep as dzep. Other languages have none: their loose key is the strict one.
export const loose = key => markless(key).replaceAll("dj", "d");
export const markless = key => key.replace(/[čćšžđ]/g, ch => LOOSE[ch]);

const LOOSENED = { "ß": "ss", "ø": "o", "ł": "l", "æ": "ae", "œ": "oe", "ı": "i", "đ": "d", "ð": "d", "þ": "th" };
const isLatin = c => (c >= 0x61 && c <= 0x7a) || (c >= 0xc0 && c <= 0x24f) || (c >= 0x1e00 && c <= 0x1eff);

// A folded key of an imported card in a language other than Serbian without what a keyboard of
// another language lacks: the marks of Latin letters (é ü ñ å as e u n a) and the Latin letters
// NFD leaves whole (ß ø ł æ œ ı đ ð þ). Other scripts keep their marks: a vowel sign of Hindi or
// the dakuten of Japanese is part of the letter.
export function loosen(key) {
    if (/^[\u0000-\u00bf]*$/.test(key)) return key;
    const d = key.normalize("NFD");
    let out = "", latin = false;
    for (let i = 0; i < d.length; i++) {
        const c = d.charCodeAt(i);
        if (c >= 0x300 && c <= 0x36f) {
            if (!latin) out += d[i];
            continue;
        }
        latin = isLatin(c);
        out += LOOSENED[d[i]] ?? d[i];
    }
    return out.normalize("NFC");
}

// A query in plain Latin letters says nothing of the marks it lacks: it is looked up loosely, and
// frequency alone tells кућа from куца. One with marks or in Cyrillic is looked up as written.
export const isPlain = query => [...unmarked(query.normalize("NFD")).normalize("NFC").toLowerCase()].every(ch => ch.charCodeAt(0) < 128);

const isRussian = lang => lang.split("-")[0] === "ru";

// A Russian field as a Serbian keyboard types it, the way Pravopis transcribes Russian: ь and ъ
// dropped, э as е, ы as и, щ as шч. Its loose key.
const RU_SOFT = { "ь": "", "ъ": "", "э": "е", "ы": "и", "щ": "шч" };
export const ruSoft = key => key.replace(/[ьъэыщ]/g, ch => RU_SOFT[ch]);

// A soft key as plain Latin letters type it: ш ж ч as с з ц.
const RU_ROUGH = { "ш": "с", "ж": "з", "ч": "ц" };
const ruRough = key => key.replace(/[шжч]/g, ch => RU_ROUGH[ch]);

const RU_LETTERS = {
    a: "а", b: "б", c: "ц", "č": "ч", "ć": "ч", d: "д", "đ": "дж", e: "е", f: "ф", g: "г", h: "х", i: "и", k: "к",
    l: "л", m: "м", n: "н", o: "о", p: "п", r: "р", s: "с", "š": "ш", t: "т", u: "у", v: "в", y: "и", z: "з", "ž": "ж",
};
// The vowel a j before it makes: ja я, je and jo е (ё folds to е), ju ю; ji is ьи, soft и.
const J_VOWELS = { a: "я", e: "е", o: "е", u: "ю" };
// Letters a Russian word is typed with on a Serbian keyboard and not on a Russian one.
const SERBIAN = /[a-zčćđšžјљњћђџ]/;
// Letters only a Russian keyboard types: a query with one is looked up as written.
const RUSSIAN_ONLY = /[ьъэыщ]/;

// A folded Russian key with the Serbian letters of either alphabet in it as Russian ones, soft.
// The Cyrillic ones go into Latin letters first, so that ја is ja.
function asRussian(key) {
    const s = latin(key);
    let out = "";
    for (let i = 0; i < s.length; i++) {
        const c = s[i], next = s[i + 1];
        if (c === "d" && next === "ž") {
            out += "дж";
            i++;
        } else if ((c === "l" || c === "n") && next === "j" && !J_VOWELS[s[i + 2]]) {
            out += RU_LETTERS[c];
            i++;
        } else if (c === "j") {
            if (J_VOWELS[next]) {
                out += J_VOWELS[next];
                i++;
            } else if (next !== "i") {
                out += "й";
            }
        } else {
            out += RU_LETTERS[c] ?? c;
        }
    }
    return ruSoft(out);
}

// The Russian key of a query typed on a Serbian keyboard; in plain Latin letters, rough.
export function ruQuery(query) {
    const key = asRussian(fold(query, "ru"));
    return isPlain(query) ? ruRough(key) : key;
}

// The keys a query is looked up by in one language, each with the key of a field it is matched
// against: strict, loose (the soft one of a Russian field) or rough. learn: the
// language learned. A query in plain Latin letters is loose. In a Russian pair a Russian field is
// also looked up by the letters of a Serbian keyboard: a query with them as Russian, soft or, in
// plain Latin letters, rough; one without them as typed and then soft (1: what only this key
// finds comes after what is as typed). One with a letter only a Russian keyboard types finds only
// itself.
function queryKeys(query, lang, plain, learn) {
    const key = fold(query, lang);
    if (!key) return [];
    if (!isRussian(lang) || !isRussian(learn)) {
        // Plain Turkish I folds to ı: loosened as a loose key is.
        return [plain ? [serbian(lang) ? loose(key) : loosen(key), "loose"] : [key, "strict"]];
    }
    if (SERBIAN.test(key)) return [[key, "strict"], [ruQuery(query), plain ? "rough" : "loose"]];
    return RUSSIAN_ONLY.test(key) ? [[key, "strict"]] : [[key, "strict"], [key, "loose", 1]];
}

const fieldKey = (f, mode) => (mode === "strict" ? f.strict : mode === "loose" ? f.loose : ruRough(f.loose));

// What the soft key of a Russian field has when a query finds it by either of its two keys, so
// that few fields are matched twice. In plain Latin letters: a word that starts as typed or as the
// rough key, and only such fields are made rough. In Cyrillic, without a letter the soft key
// changes: a word that starts as typed. null: no such test.
const ROUGH_FROM = { "с": "[сш]", "з": "[зж]", "ц": "[цч]" };
function finderOf([typed], second) {
    if (second?.[1] === "rough") return new RegExp(`(?:^| )(?:${typed}|${second[0].replace(/[сзц]/g, ch => ROUGH_FROM[ch])})`);
    return second?.[2] && /^[\u0400-\u04ff ]*$/.test(typed) ? new RegExp("(?:^| )" + typed) : null;
}

// How well a field matches: 0 all of it, 1 its start, 2 the start of a word in it; text only by
// the start of a word, 3. -1 when it does not. sq is the query after a space, passed in by a
// search so that it is made once.
export function titleTier(field, q, sq = " " + q) {
    if (field === q) return 0;
    if (field.startsWith(q)) return 1;
    return field.includes(sq) ? 2 : -1;
}

export const textTier = (field, q, sq = " " + q) => (field.startsWith(q) || field.includes(sq) ? 3 : -1);

// Text needs two letters at least: a single one would find most cards.
export const TEXT_MIN = 2;

// Text in a deck's own language n with words of its other language t in {…}: the two parts, each
// in its language.
function split(text, n, t, out) {
    if (!text) return;
    if (!text.includes("{")) {
        out.push([n, text]);
        return;
    }
    let own = "", other = "", i = 0;
    while (i < text.length) {
        const open = text.indexOf("{", i);
        const close = open < 0 ? -1 : text.indexOf("}", open + 1);
        if (close < 0) {
            own += text.slice(i);
            break;
        }
        own += text.slice(i, open) + " ";
        other += text.slice(open + 1, close) + " ";
        i = close + 1;
    }
    out.push([n, own]);
    if (other.trim()) out.push([t, other]);
}

// A headword without a note in brackets at its start or its end: "(о человеке) добрый" is
// "добрый", "что (союз)" is "что".
export const bare = item => item.trim().replace(/^\([^)]*\)\s*/, "").replace(/\([^()]*\)$/, "").trim();

// The items of a translation as headwords: parted by commas and semicolons outside brackets,
// without their notes in brackets.
export function items(meaning) {
    if (!meaning.includes("(")) return meaning.split(/[,;]/).map(p => p.trim()).filter(Boolean);
    const parts = [];
    let depth = 0, cur = "";
    for (const ch of meaning) {
        if (ch === "(") depth++;
        if (ch === ")") depth = Math.max(0, depth - 1);
        if ((ch === "," || ch === ";") && depth === 0) {
            parts.push(cur);
            cur = "";
        } else {
            cur += ch;
        }
    }
    parts.push(cur);
    return parts.map(bare).filter(Boolean);
}

export const TYPES = ["words", "compare", "articles"];

const typeOf = w => (w.pos === "compare" ? "compare" : w.pos === "note" ? "articles" : "words");

function examples(w, d, out) {
    for (const e of w.examples) {
        if (e.text) out.push([d.target, e.text]);
        split(e.tr, d.native, d.target, out);
    }
}

// The translations of a card: a comparison and a note have none, their meanings are titles.
const meaningsOf = w => (w.pos === "compare" || w.pos === "note" ? [] : w.meanings);

// The headwords of a card in its own language: what is found without «Перевод».
function cardTitles(w, d) {
    const out = [];
    if (w.pos === "compare") {
        for (const part of w.cyr.split(" · ")) out.push([d.target, part]);
    } else if (w.pos === "note") {
        split(w.cyr, d.native, d.target, out);
    } else {
        out.push([d.target, w.cyr]);
    }
    return out;
}

// The items of a card's translations: with «Перевод» they match as headwords do, just after them,
// but by two letters at least, as the text: one letter finds headwords only. A phrase is
// translated by a phrase, whose commas are its own ("я слышал, что"): it is one item.
function cardTranslations(w, d) {
    const out = [];
    for (const m of meaningsOf(w)) for (const item of w.pos === "phrase" ? [bare(m)] : items(m)) if (item) split(item, d.native, d.target, out);
    return out;
}

// The text of a card: its translations, both lines of its examples and its note.
function cardTexts(w, d) {
    const out = [];
    for (const m of meaningsOf(w)) split(m, d.native, d.target, out);
    examples(w, d, out);
    split(w.note, d.native, d.target, out);
    return out;
}

// A section of the reference: its blocks are written in the deck's native language, with the
// learned one in {…}; an example has both.
function topicTexts(tp, d) {
    const out = [];
    for (const b of tp.blocks) {
        if (b.type === "ex") {
            if (b.sr) out.push(["sr", b.sr]);
            if (b.ru) out.push(["ru", b.ru]);
            continue;
        }
        split(b.text ?? "", d.native, d.target, out);
        for (const it of b.items ?? []) split(it, d.native, d.target, out);
        for (const h of b.head ?? []) split(h, d.native, d.target, out);
        for (const r of b.rows ?? []) for (const c of r) split(c, d.native, d.target, out);
    }
    return out;
}

export const literalKey = s => s.trim().toLowerCase().normalize("NFC");

// The keys of fields: a literal one as written in lower case; else folded, the loose key of
// Serbian without the letters with marks, of an imported card in another language loosened, while
// our cards in English need none; that of Russian soft.
const folded = (fields, literal = false, imported = false) => fields.map(([lang, text]) => {
    const strict = literal ? literalKey(text) : fold(text, lang);
    const lo = literal ? strict : serbian(lang) ? loose(strict) : imported ? loosen(strict) : strict;
    return { lang, strict, loose: !literal && isRussian(lang) ? ruSoft(lo) : lo };
}).filter(f => f.strict);

// The search index of a deck: its cards and the sections of its reference with their headwords
// and the items of their translations folded; the text is folded on the first search that asks
// for it. The cards of an imported deck that teaches Serbian are folded as ours are and found by
// the forms of their headword too when our deck has it: forms(head) gives them folded, for the
// headword folded. Those of a language stemmer makes stemmers of are folded with a loose key for a
// keyboard without the marks of the language, and found by the stems of the words of their
// headword. Those of other languages are matched as written. The places in docs of those cards by
// these keys: forms and looseForms, strict and loose; stems, by the stems of the words of a
// headword, loose.
export function index(deck, words, topics = [], forms = () => [], stemmer = null) {
    const strictForms = new Map(), looseForms = new Map(), stems = new Map();
    const add = (map, k, i) => (map.get(k)?.push(i) ?? map.set(k, [i]));
    const sr = serbian(deck.target);
    const stemming = sr || !words.some(w => w.family) ? null : stemmer;
    const stem = stemming?.();
    const literal = !sr && !stem;
    const docs = words.map((w, i) => {
        if (w.family) {
            const translations = w.meanings.map(m => [w.translation,m]);
            const head = fold(w.cyr, w.learned);
            if (sr) for (const f of forms(head)) {
                add(strictForms, f, i);
                add(looseForms, loose(f), i);
            }
            if (stem) for (const p of head.split(" ")) add(stems, loosen(stem(p)), i);
            return {key:w.key, type:"words", order:0, rank:w.rank, literal, imported:true,
                titles:folded([[w.learned,w.cyr]],literal,true), trans:folded(translations,literal,true),
                raw:() => [...translations,...w.examples.flatMap(e => [[w.learned,plainExample(e.text)],[w.translation,e.tr]]),[w.translation,w.note]]};
        }
        return { key: w.key, type: typeOf(w), order: 0, rank: w.rank, titles: folded(cardTitles(w, deck)),
            trans: folded(cardTranslations(w, deck)), raw: () => cardTexts(w, deck) };
    });
    topics.forEach((tp, i) => {
        const titles = [];
        split(tp.title, deck.native, deck.target, titles);
        docs.push({ key: "topic:" + tp.id, type: "articles", order: 1, rank: i, titles: folded(titles), trans: [], raw: () => topicTexts(tp, deck) });
    });
    return { deck, docs, texts: null, forms: strictForms, looseForms, stems, stemmer: stemming };
}

function texts(ix) {
    if (!ix.texts || ix.texts.length < ix.docs.length) prepareText(ix, Infinity);
    return ix.texts;
}

// Folds the text of an index for about ms milliseconds, so that a page can do it in slices
// between frames; true once all of it is folded.
export function prepareText(ix, ms) {
    ix.texts ??= [];
    const end = performance.now() + ms;
    while (ix.texts.length < ix.docs.length) {
        const doc = ix.docs[ix.texts.length];
        ix.texts.push(folded(doc.raw(),doc.literal,doc.imported));
        if (performance.now() > end) break;
    }
    return ix.texts.length === ix.docs.length;
}

// The direction of the search a user left: the language of the query, "" for either. A setting
// stored by an older version, searchByMeaning, means the deck's native language when true. A
// language the deck does not have, after a change of deck, is either.
export function effectiveDir(stored, legacy, target, native) {
    if (stored != null) return stored === target || stored === native ? stored : "";
    return legacy === true ? native : "";
}

// The types left out of the search, as stored: names parted by commas. Unknown names are passed
// over, and with every type left out none is: a search with nothing to look in is no search.
export function offTypes(stored) {
    const names = new Set((stored ?? "").split(",").map(x => x.trim()));
    const off = TYPES.filter(x => names.has(x));
    return off.length === TYPES.length ? [] : off;
}

const byUtf16 = (a, b) => (a < b ? -1 : a > b ? 1 : 0);

// The hits of a query in the indexes, the first one the deck learned, in sections by the
// language of the field matched and by type. settings: learn, the language learned, whose
// sections come first; dir, the language of the query ("" for any); off, the types left out;
// inText, «Перевод»: whether the translations and the text of the cards are searched too, not
// only their headwords; ijekavian, find() of ijekavian.js, by which an Ijekavian spelling finds the
// Ekavian headword; skipText, the text left out even so, for a first pass at once while the
// text is still folded. A section: {lang, type, total, hits}, the hits as "deck:key", all of
// them.
export function run(indexes, settings, query) {
    const search = start(indexes, settings, query);
    search.step(Infinity);
    return search.sections();
}

// The same search in slices, so that a page can run it between frames: step(ms) goes on through
// the cards for about ms milliseconds and tells whether it is through; sections() gives the hits
// once it is. The text must be folded already (prepareText) if it is searched.
export function start(indexes, settings, query) {
    const { learn = "", dir = "", off = [], inText = false, skipText = false, ijekavian = null } = settings;
    const present = [...new Set(indexes.flatMap(ix => [ix.deck.target, ix.deck.native]))];
    let langs = [...new Set([learn, ...present])].filter(l => present.includes(l));
    if (dir) langs = langs.filter(l => l === dir);
    const plain = isPlain(query);
    // The text needs two letters typed: љ is one letter, though lj in a Serbian key.
    const typed = [...fold(query, "")].length;
    const qs = new Map();
    for (const l of langs) {
        const keys = queryKeys(query, l, plain, learn);
        if (keys.length) qs.set(l, { finder: finderOf(...keys), twins: serbian(l) && ijekavian?.(fold(query, l), plain), keys: keys.map(([q, mode, soft = 0]) => [q, " " + q, mode, soft]) });
    }
    const literal = literalKey(query);
    const privateQueries = new Map(literal ? langs.map(l => [l,{ finder: null, keys: [[literal," " + literal,"strict",0]] }]) : []);
    const hits = [];
    let di = 0, i = 0;
    const step = ms => {
        const end = performance.now() + ms;
        for (; di < indexes.length; di++, i = 0) {
            const ix = indexes[di];
            const all = inText && !skipText ? texts(ix) : null;
            // An imported card a whole form of its headword or the stem of a word finds, by two
            // letters at least as a translation: one letter is a form of many words.
            const own = { lang: ix.deck.target };
            const whole = typed >= TEXT_MIN ? qs.get(own.lang)?.keys[0][0] : undefined;
            const formed = new Set(whole && (plain ? ix.looseForms : ix.forms).get(whole));
            // A stemmer takes the query with its marks: isPlain() reads é as a stress mark.
            const word = whole && ix.stemmer ? fold(query, own.lang) : "";
            const stemKey = word && !word.includes(" ") ? loosen(ix.stemmer()(word)) : undefined;
            const stemmed = new Set(stemKey && ix.stems.get(stemKey));
            for (; i < ix.docs.length; i++) {
                if (i % 256 === 255 && performance.now() > end) return false;
                const doc = ix.docs[i];
                if (off.includes(doc.type) || (doc.imported && own.lang !== learn)) continue;
                // The score of a hit: a headword by its tier, an item of a translation just after
                // a headword of the same tier, the text after both; at each place what only the
                // soft key matches comes after what is as typed.
                const queries = doc.literal ? privateQueries : qs;
                const best = new Map();
                const take = (f, tier, then, soft = 0) => {
                    const score = (tier * 2 + then) * 2 + soft;
                    if (tier >= 0 && (!best.has(f.lang) || score < best.get(f.lang))) best.set(f.lang, score);
                };
                const look = (fields, tierOf, then) => {
                    for (const f of fields) {
                        const query = queries.get(f.lang);
                        // An Ijekavian spelling of the headword comes after what is as typed.
                        if (query?.twins && tierOf === titleTier) take(f, query.twins.get(f.strict) ?? -1, then, 1);
                        if (!query || (query.finder && !query.finder.test(f.loose))) continue;
                        for (const q of query.keys) take(f, tierOf(fieldKey(f, q[2]), q[0], q[1]), then, q[3]);
                    }
                };
                look(doc.titles, titleTier, 0);
                if (formed.has(i)) take(own, 0, 1);
                // A stem may be another word's: such a hit comes after a headword with a word the query starts.
                if (stemmed.has(i)) take(own, 2, 1);
                if (inText && typed >= TEXT_MIN) look(doc.trans, titleTier, 1);
                if (all && typed >= TEXT_MIN) look(all[i], textTier, 0);
                for (const [lang, score] of best) hits.push({ lang, type: doc.type, score, di, order: doc.order, rank: doc.rank, key: doc.key, id: ix.deck.id + ":" + doc.key });
            }
        }
        return true;
    };
    const sections = () => {
        hits.sort((a, b) => a.score - b.score || a.di - b.di || a.order - b.order || a.rank - b.rank || byUtf16(a.key, b.key));
        const out = [];
        for (const lang of langs) {
            for (const type of TYPES) {
                const list = hits.filter(h => h.lang === lang && h.type === type).map(h => h.id);
                if (list.length) out.push({ lang, type, total: list.length, hits: list });
            }
        }
        return out;
    };
    return { step, sections };
}

// The Snowball stemmers (BSD, licenses/snowball-3.2.1.txt) of the languages an imported deck is
// searched by stems in, by primary subtag: the same as Stem.kt and Stem.swift.
const STEMMERS = { da: "danish", de: "german", en: "english", es: "spanish", fr: "french", it: "italian", nl: "dutch",
    no: "norwegian", nb: "norwegian", nn: "norwegian", pt: "portuguese", ru: "russian", sv: "swedish", tr: "turkish" };

// What makes a stemmer of the language of tag for index(), loaded on demand; null for a language
// without one or when its file does not load.
export async function stemmer(tag) {
    const name = STEMMERS[tag.split("-")[0]];
    if (!name) return null;
    try {
        const Stemmer = (await import(`./vendor/snowball/${name}-stemmer.js`)).default;
        return () => {
            const s = new Stemmer();
            return w => s.stemWord(w);
        };
    } catch {
        return null;
    }
}

// The deck searched along with d (decks.json lists all): its mirror, the two languages the other
// way round (sr-ru and ru-sr), else the first deck of the same translations and another language
// learned (sr-en and ru-en). null when there is none.
export function pairedDeck(d, all) {
    return mirror(d, all) ?? all.find(x => x.native === d.native && x.target !== d.target) ?? null;
}

const mirror = (d, all) => all.find(x => x.target === d.native && x.native === d.target);

// The decks a search looks in, the pair of languages searched first and always: its cards are
// found from either side. The query in the language learned (dir pair.target) is looked up in
// the pair alone; in the other one in its mirror too, the dictionary of that direction; in
// either ("") in the deck searched along with it too.
export function searchedDecks(pair, dir, all) {
    const other = dir === pair.target ? null : dir === pair.native ? mirror(pair, all) : pairedDeck(pair, all);
    return other ? [pair, other] : [pair];
}

// The pair of languages searched: the deck stored (searchPair), the deck learned when none is or
// the one stored is no longer listed.
export const searchPair = (stored, learned, all) => all.find(x => x.id === stored) ?? learned;

// Characters of a text with the marks that follow each, as the folding sees them.
const CLUSTERS = /\P{M}\p{M}*|\p{M}+/gu;
const BRACKETS = new Set(["[", "]", "{", "}"]);

// The folded text of one language with, for each of its UTF-16 units, the span of the text it
// comes from: what fold() makes, one character at a time. A character away from the part of the
// text in that language (away(at) true) parts words, as a space does.
function foldedSpans(text, lang, mode, away = () => false) {
    let out = "";
    const from = [], to = [];
    let gap = false;
    for (const m of text.matchAll(CLUSTERS)) {
        const c = m[0], s = m.index, e = s + c.length;
        if (BRACKETS.has(c)) continue;
        // A plain query looks a language other than Serbian up loosened, as folded() keeps it.
        const f = away(s) ? "" : mode !== "strict" && !serbian(lang) ? loosen(fold(c, lang)) : fold(c, lang);
        if (!f) {
            gap = true;
            continue;
        }
        if (gap && out) {
            out += " ";
            from.push(s);
            to.push(s);
        }
        gap = false;
        for (let i = 0; i < f.length; i++) {
            out += f[i];
            from.push(s);
            to.push(e);
        }
    }
    if (mode === "strict" || !serbian(lang) && !isRussian(lang)) return { out, from, to };
    if (isRussian(lang)) {
        // The soft key, and the rough one: a letter gone takes no unit, щ takes two.
        let ro = "";
        const rf = [], rt = [];
        for (let i = 0; i < out.length; i++) {
            const soft = RU_SOFT[out[i]] ?? out[i];
            for (const ch of soft) {
                ro += mode === "rough" ? RU_ROUGH[ch] ?? ch : ch;
                rf.push(from[i]);
                rt.push(to[i]);
            }
        }
        return { out: ro, from: rf, to: rt };
    }
    // The loose key: the letters a keyboard without Serbian lacks, and dj as d.
    let lo = "";
    const lf = [], lt = [];
    for (let i = 0; i < out.length; i++) {
        const ch = LOOSE[out[i]] ?? out[i];
        if (ch === "d" && (LOOSE[out[i + 1]] ?? out[i + 1]) === "j") {
            lo += "d";
            lf.push(from[i]);
            lt.push(to[i + 1]);
            i++;
            continue;
        }
        lo += ch;
        lf.push(from[i]);
        lt.push(to[i]);
    }
    return { out: lo, from: lf, to: lt };
}

// A text without the braces of its parts in the other language, and for each of its UTF-16
// units whether it is in one. A brace without its pair is a character of the text, as split()
// takes it.
function unbraced(text) {
    let shown = "";
    const quoted = [];
    let inside = false;
    const last = text.lastIndexOf("}");
    for (let i = 0; i < text.length; i++) {
        const c = text[i];
        if (c === "{" && !inside && last > i) {
            inside = true;
            continue;
        }
        if (c === "}" && inside) {
            inside = false;
            continue;
        }
        shown += c;
        quoted.push(inside);
    }
    return { shown, quoted };
}

// Where a query is in a text shown on a card, as the search finds it: folded the same way, at
// the start of a word, in the languages the search looked in. langs: the language of the text
// and, for a text that quotes words of the other language of its deck in {…} as a card's texts
// do, the language of those; a part of no language given is not marked. The braces are not
// shown: the spans leave them out. dir: the language of the query, "" for either; a part in
// another language is not marked, as the search did not look there. A shown text may be in Latin
// letters or without stress marks: the folding makes no matter of it. The text needs two letters
// typed, as in the search, but a headword (head) any. learn: the language learned, which makes a
// Russian query on a Serbian keyboard as the search does. The spans [start, end) in UTF-16 units
// of the text without its braces, in order and apart.
export function marks(text, query, langs, head = false, dir = "", learn = "") {
    const typed = [...fold(query, "")].length;
    if (!typed || !text || (!head && typed < TEXT_MIN)) return [];
    const plain = isPlain(query);
    const { shown, quoted } = unbraced(text);
    const spans = [];
    for (let k = 0; k < 2; k++) {
        const lang = langs[k];
        if (!lang || (dir && lang !== dir)) continue;
        for (const [q, mode] of queryKeys(query, lang, plain, learn)) {
            const { out, from, to } = foldedSpans(shown, lang, mode, at => quoted[at] !== (k === 1));
            for (let p = out.indexOf(q); p >= 0; p = out.indexOf(q, p + 1)) {
                if (p === 0 || out[p - 1] === " ") spans.push([from[p], to[p + q.length - 1]]);
            }
        }
    }
    spans.sort((a, b) => a[0] - b[0] || a[1] - b[1]);
    const merged = [];
    for (const s of spans) {
        const last = merged[merged.length - 1];
        if (last && s[0] <= last[1]) last[1] = Math.max(last[1], s[1]);
        else merged.push([...s]);
    }
    return merged;
}

// The alphabet of the search letters: "cyr" for the Cyrillic row only, "lat" for the Latin one,
// "" for both. The alphabet of the last letter typed tells: a keyboard may change its alphabet
// and keep the language it tells (Samsung Keyboard and SwiftKey switch layouts in one input
// type). With no letter typed a keyboard whose language is known (layout: a language tag such
// as "sr-Latn" or "ru_RU", "" when unknown) tells, as it types one alphabet: the letters it lacks
// are of the same one. Else the one shown before (last) stays, both at first.
export function keyAlphabet(layout, query, last = "") {
    for (const ch of [...query].reverse()) {
        if (!/\p{L}/u.test(ch)) continue;
        if (/\p{Script=Cyrillic}/u.test(ch)) return "cyr";
        if (/\p{Script=Latin}/u.test(ch)) return "lat";
    }
    return layoutAlphabet(layout ?? "") || (last === "cyr" || last === "lat" ? last : "");
}
// Languages a keyboard types in Cyrillic, unless its tag says Latin: Serbian among them.
const CYRILLIC_KEYBOARDS = new Set(["ru", "sr", "uk", "be", "bg", "mk", "kk", "ky", "mn", "tg", "tt", "ba", "cv", "sah", "ce"]);
// Languages a keyboard types in Latin letters.
const LATIN_KEYBOARDS = new Set(["en", "hr", "bs", "sl", "sh", "cnr", "de", "fr", "es", "it", "pt", "pl", "cs", "sk", "hu", "ro",
    "nl", "sv", "no", "nb", "nn", "da", "fi", "et", "lv", "lt", "tr", "az", "uz", "sq", "id", "ms", "vi", "ca", "eu", "gl", "ga",
    "cy", "is", "mt", "af", "sw", "tl", "fil"]);

function layoutAlphabet(layout) {
    const parts = layout.toLowerCase().split(/[-_#]+/).filter(Boolean);
    if (!parts.length) return "";
    if (parts.includes("latn")) return "lat";
    if (parts.includes("cyrl")) return "cyr";
    if (CYRILLIC_KEYBOARDS.has(parts[0])) return "cyr";
    if (LATIN_KEYBOARDS.has(parts[0])) return "lat";
    return "";
}
