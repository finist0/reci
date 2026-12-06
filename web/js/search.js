// The search over the cards and the reference of one or more decks, without the screen: text
// folding, the fields of a card, match tiers, order and sections. The same as SearchCore.kt and
// SearchCore.swift; tests/search-text.json and tests/search.json hold the cases all three run.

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
function kept(ch, c) {
    if (c < 0x80) return (c >= 0x61 && c <= 0x7a) || (c >= 0x30 && c <= 0x39) || (c >= 0x41 && c <= 0x5a);
    if (c >= 0x400 && c <= 0x4ff) return c !== 0x482;
    if (c >= 0x300 && c <= 0x36f) return true;
    let v = KEPT.get(ch);
    if (v === undefined) KEPT.set(ch, (v = /^[\p{L}\p{Nd}\p{M}]$/u.test(ch)));
    return v;
}

// What copied() does, faster on long text: in NFD text, the marks above off after a vowel or р
// of either script.
const VOWELS = new Set([..."аеиоурАЕИОУРяюыэёЯЮЫЭЁaeiourAEIOUR"].map(c => c.charCodeAt(0)));
const isMark = c => (c >= 0x300 && c <= 0x36f) || (c >= 0x483 && c <= 0x489) || (c >= 0x591 && /\p{Mn}/u.test(String.fromCharCode(c)));

function unmarked(nfd) {
    let out = "", vowel = false;
    for (let i = 0; i < nfd.length; i++) {
        const c = nfd.charCodeAt(i);
        const mark = c === 0x300 || c === 0x301 || c === 0x304 || c === 0x30f || c === 0x311;
        if (!mark || !vowel) out += nfd[i];
        if (!isMark(c)) vowel = VOWELS.has(c);
    }
    return out;
}

// The key a text is looked up by, in the language it is in:
// 1. stress and length marks off, as copied() takes them;
// 2. NFC, lower case, ё as е;
// 3. brackets [ ] { } off, any run of characters other than letters, decimal digits and
//    combining marks a single space, no space at the ends;
// 4. Serbian in Latin letters: NFD, the 30 Serbian Cyrillic letters as toLatin() writes them in
//    lower case, NFC; so кућа and kuća are one key.
// Done in one pass over the text, with checks that only spare work.
export function fold(text, lang) {
    let s = text;
    if (!NO_MARKS.test(s)) {
        const nfd = s.normalize("NFD");
        s = (MARKS.test(nfd) ? unmarked(nfd) : s).normalize("NFC");
    }
    s = s.toLowerCase();
    if (s.includes("ё")) s = s.replaceAll("ё", "е");
    // A Serbian letter with a mark goes into Latin letters apart from it (NFD), so the text of
    // such letters is put into Latin after the pass.
    const later = lang === "sr" && !STABLE.test(s);
    const sr = lang === "sr" && !later;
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
export const loose = key => key.replace(/[čćšžđ]/g, ch => LOOSE[ch]).replaceAll("dj", "d");

// A query in plain Latin letters says nothing of the marks it lacks: it is looked up loosely, and
// frequency alone tells кућа from куца. One with marks or in Cyrillic is looked up as written.
export const isPlain = query => [...unmarked(query.normalize("NFD")).normalize("NFC").toLowerCase()].every(ch => ch.charCodeAt(0) < 128);

// A query ready for one language, or null when nothing of it is left.
function queryKey(query, lang, plain) {
    const key = fold(query, lang);
    return key ? (plain && lang === "sr" ? loose(key) : key) : null;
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
export const bare = item => item.trim().replace(/^\([^)]*\)\s*/, "").replace(/\s*\([^()]*\)$/, "").trim();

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

const folded = fields => fields.map(([lang, text]) => {
    const strict = fold(text, lang);
    return { lang, strict, loose: lang === "sr" ? loose(strict) : strict };
}).filter(f => f.strict);

// The search index of a deck: its cards and the sections of its reference with their headwords
// and the items of their translations folded; the text is folded on the first search that asks
// for it.
export function index(deck, words, topics = []) {
    const docs = words.map(w => ({ key: w.key, type: typeOf(w), order: 0, rank: w.rank, titles: folded(cardTitles(w, deck)),
        trans: folded(cardTranslations(w, deck)), raw: () => cardTexts(w, deck) }));
    topics.forEach((tp, i) => {
        const titles = [];
        split(tp.title, deck.native, deck.target, titles);
        docs.push({ key: "topic:" + tp.id, type: "articles", order: 1, rank: i, titles: folded(titles), trans: [], raw: () => topicTexts(tp, deck) });
    });
    return { deck, docs, texts: null };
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
        ix.texts.push(folded(ix.docs[ix.texts.length].raw()));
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
// only their headwords; skipText, the text left out even so, for a first pass at once while the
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
    const { learn = "", dir = "", off = [], inText = false, skipText = false } = settings;
    const present = [...new Set(indexes.flatMap(ix => [ix.deck.target, ix.deck.native]))];
    let langs = [...new Set([learn, ...present])].filter(l => present.includes(l));
    if (dir) langs = langs.filter(l => l === dir);
    const plain = isPlain(query);
    // The text needs two letters typed: љ is one letter, though lj in a Serbian key.
    const typed = [...fold(query, "")].length;
    const qs = new Map();
    for (const l of langs) {
        const q = queryKey(query, l, plain);
        if (q) qs.set(l, [q, " " + q]);
    }
    const hits = [];
    let di = 0, i = 0;
    const step = ms => {
        const end = performance.now() + ms;
        for (; di < indexes.length; di++, i = 0) {
            const ix = indexes[di];
            const all = inText && !skipText ? texts(ix) : null;
            for (; i < ix.docs.length; i++) {
                if (i % 256 === 255 && performance.now() > end) return false;
                const doc = ix.docs[i];
                if (off.includes(doc.type)) continue;
                // The score of a hit: a headword by its tier, an item of a translation just after
                // a headword of the same tier, the text after both.
                const best = new Map();
                const take = (f, tier, then) => {
                    const score = tier * 2 + then;
                    if (tier >= 0 && (!best.has(f.lang) || score < best.get(f.lang))) best.set(f.lang, score);
                };
                for (const f of doc.titles) {
                    const q = qs.get(f.lang);
                    if (q) take(f, titleTier(plain ? f.loose : f.strict, q[0], q[1]), 0);
                }
                if (inText && typed >= TEXT_MIN) {
                    for (const f of doc.trans) {
                        const q = qs.get(f.lang);
                        if (q) take(f, titleTier(plain ? f.loose : f.strict, q[0], q[1]), 1);
                    }
                }
                if (all) {
                    for (const f of all[i]) {
                        const q = qs.get(f.lang);
                        if (q && typed >= TEXT_MIN) take(f, textTier(plain ? f.loose : f.strict, q[0], q[1]), 0);
                    }
                }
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
