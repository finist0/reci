// The word of a card put together from tiles with its letters, without the screen: how the word is
// cut, which wrong tiles stand among the right ones, and what a tap does. The same as LetterTiles.kt
// and LetterTiles.swift; tests/letter-tiles.json holds the cases all three run.
//
// Everything follows from the seed: the same seed and the same taps give the same tiles. So no
// Math.random and no clock here, and only whole numbers of 32 bits.

import { copied, toLatin } from "./data.js";
import { fold, loose, literalKey, items } from "./search.js";
import { whole, accepted, RIGHT, NEAR, WRONG } from "./typed-answer.js";

// What a near miss of the tiles is about: one wrong tile.
export const TILE = "tile";

const primary = lang => lang.toLowerCase().split("-")[0];

// Written in Latin letters, these take lj, nj and dž for one letter each.
const DIGRAPHS = ["sr", "hr", "bs", "sh", "cnr"];

const ALPHABET = { sr: [..."абвгдђежзијклљмнњопрстћуфхцчџш"], ru: [..."абвгдеёжзийклмнопрстуфхцчшщъыьэюя"] };

// What a learner writes in place of a letter, the likelier the higher: "ч" for "ћ". A key or a
// value of more than one letter changes the length of a piece, so it serves pieces only.
const LIKE = {
    sr: {
        а: "о5 е3", б: "п5 в2", в: "ф4 б3", г: "х5 к4", д: "т5 ђ3", ђ: "џ9 ћ5 д3 ж2", е: "и5 а3 је6 ије5", ж: "з6 ш5 џ3",
        з: "ж6 с5", и: "е5 ј2 у2", ј: "и3 љ2", је: "е6 ије4", к: "г4 х3", л: "љ8 р2", љ: "л8 њ3 ј3", м: "н3", н: "њ8 м2",
        њ: "н8 љ3 ј2", о: "у5 а5", п: "б5", р: "л2", с: "ш6 з5 ц3", т: "д5 ћ3", ћ: "ч9 ђ5 ц3", у: "о5 и2", ф: "в4",
        х: "г4 к4", ц: "ч5 с4 ћ3", ч: "ћ9 ц4 џ3", џ: "ђ9 ч4 ж4", ш: "с6 ж5 ч3",
    },
    ru: {
        а: "о8 я4", б: "п6 бь2", в: "ф6 вь2", г: "к6 х3", д: "т6 дь3", е: "и8 э5 я4", ё: "о7 ю2", ж: "ш6 з3", з: "с6 зь2",
        и: "е8 ы7", й: "и6", к: "г6 х3", л: "ль5 р2", м: "н2", н: "нн4 нь4 м1", нн: "н6", о: "а8 у2", п: "б6", р: "л2 рь2",
        с: "з6 ц2 сь3", сч: "щ6", т: "д6 ть4", ть: "т5", тс: "ц6", ль: "л5", нь: "н5", у: "ю6 о3", ф: "в6", х: "к3 г3",
        ц: "тс6 с3 ч3", ч: "щ5 ц3 ш3", ш: "щ8 ж5 с2", щ: "ш8 сч5 ч4", ъ: "ь8", ы: "и8", ь: "ъ8", э: "е7", ю: "у6 я2", я: "е5 а5 и3",
    },
    // The other languages in Latin letters, as far as their decks have the letter.
    "": {
        a: "e4 o3 u2", b: "p5 d3", c: "k5 s3", d: "t5 b3", e: "i5 a4", f: "v5 ph4", g: "k4 j3", i: "e5 y5", j: "g3 y3 i3", k: "c5 g4",
        l: "r3 ll3", m: "n5", n: "m5 nn3", o: "u5 a3", p: "b5", q: "k4 c3", r: "l3 s1", s: "z5 ss3 c3", ß: "ss7 s5", t: "d5 tt3",
        u: "o5 i2", v: "f5 w5 b3", w: "v6", x: "s3 z3", y: "i6 j3", z: "s6 c3", ie: "ei7", ei: "ie7", ch: "sch4 k3 sh4", ss: "ß6 s4",
    },
};

const parse = table => Object.entries(table).map(([from, to]) => [from, to.split(" ").map(x => [x.slice(0, -1), Number(x.slice(-1))])]);
const RULES = Object.fromEntries(Object.entries(LIKE).map(([lang, table]) => [lang, parse(table)]));
const LATIN_RULES = RULES.sr.map(([from, to]) => [toLatin(from), to.map(([s, score]) => [toLatin(s), score])]);

// Pieces nobody needs to read on a button, right or wrong.
export const RUDE = ["бля", "еба", "ебе", "еби", "ебу", "хуй", "хуе", "хуи", "хуя", "пизд", "јеб", "jeb", "fuck", "cunt", "shit"];
export const rude = text => RUDE.some(s => text.includes(s));

// --- Chance ---

const next = seed => (seed + 0x6d2b79f5) | 0;

function mixed(seed) {
    let x = Math.imul(seed ^ (seed >>> 15), seed | 1);
    x ^= x + Math.imul(x ^ (x >>> 7), x | 61);
    return (x ^ (x >>> 14)) >>> 0;
}

// A number below n; the state moves on.
export function below(s, n) {
    s.seed = next(s.seed);
    return mixed(s.seed) % n;
}

export const oneOf = (s, list) => list[below(s, list.length)];

// The seed of one showing of a card.
export function seedOf(text) {
    let h = 0x811c9dc5 | 0;
    for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 0x01000193);
    return h;
}

// --- The word ---

const LETTER = /^\p{L}/u;

function lower(text, p) {
    return p === "tr" || p === "az" ? text.toLocaleLowerCase(p) : text.toLowerCase();
}

// What parts the words of a phrase, where it has a cell of its own in the field of a snake.
export const isGap = unit => unit === " " || unit === "-";
const gapOf = sign => (/\s/.test(sign) ? " " : /\p{Pd}/u.test(sign) ? "-" : null);

// The letters of a text, a letter with its marks as one, and what stands before each of them: a
// space, a hyphen. With gaps, the first space or hyphen between two letters is a unit too.
// Serbian in Cyrillic is cut before it goes over to Latin letters: only there "нј" of
// конјугација differs from "њ".
function letters(text, p, latin, gaps = false) {
    const clean = (p === "sr" || p === "ru" ? copied(text) : text).normalize("NFC");
    const signs = clean.match(DIGRAPHS.includes(p) ? /(?:lj|nj|dž|.)\p{M}*/giu : /.\p{M}*/gsu) ?? [];
    const units = [], shown = [], before = [];
    let gap = "";
    for (const sign of signs) {
        if (!LETTER.test(sign)) {
            gap += sign;
            continue;
        }
        const at = gaps && units.length ? [...gap].findIndex(gapOf) : -1;
        if (at >= 0) {
            const signs = [...gap], unit = gapOf(signs[at]);
            units.push(unit);
            shown.push(unit === " " ? unit : signs[at]);
            before.push(signs.slice(0, at).join(""));
            gap = signs.slice(at + 1).join("");
        }
        shown.push(latin ? toLatin(sign) : sign);
        units.push(lower(shown.at(-1), p));
        before.push(gap);
        gap = "";
    }
    return { units, shown, before, after: gap };
}

// е passes for ё, so neither is ever a mistake for the other.
export const same = text => text.replaceAll("ё", "е");

export const flat = l => same(l.units.join(""));

// Where each letter starts in the word without its spaces, and where the last one ends.
export const starts = l => l.units.reduce((at, u) => [...at, at.at(-1) + u.length], [0]);

// Whether a word goes on with a piece from "at", and the piece ends with a letter of it: "l" is no
// part of "lj".
const goesOn = (word, at, piece) => word.flat.startsWith(piece, at) && word.starts.includes(at + piece.length);

// --- The sister language ---

// The translation in the letters of the language learned: the piece as it is there is the likeliest
// slip between Serbian and Russian, "оло" in млеко.
const TO_SERBIAN = { ться: "ти", й: "ј", ё: "јо", ю: "ју", я: "ја", ы: "и", э: "е", щ: "шч", ъ: "", ь: "" };
const TO_RUSSIAN = { ја: "я", је: "е", ју: "ю", јо: "ё", ј: "й", љ: "ль", њ: "нь", ђ: "дь", ћ: "ть", џ: "дж" };

function sisters(meanings, p, native, latin) {
    const to = p === "sr" && native === "ru" ? TO_SERBIAN : p === "ru" && native === "sr" ? TO_RUSSIAN : null;
    const out = [];
    for (const item of meanings.flatMap(items)) {
        if (/\s/.test(item) || out.length === 4) continue;
        let text = item.toLowerCase();
        if (to) for (const [from, s] of Object.entries(to)) text = text.replaceAll(from, s);
        const { units } = letters(text, p, latin);
        if (units.length) out.push(units);
    }
    return out;
}

const VOWEL = /^[аеёиоуыэюяaeiouy]/;

// How far the letters of a word lead in a word close to it: ends[i] of them stand for the first i.
// None for a word of its own.
function aligned(units, other) {
    const n = units.length, m = other.length;
    const cost = (a, b) => (same(a) === same(b) ? 0 : VOWEL.test(a) === VOWEL.test(b) ? 1 : 2);
    const d = Array.from({ length: n + 1 }, (_, i) => Array.from({ length: m + 1 }, (_, j) => i + j));
    for (let i = 1; i <= n; i++) {
        for (let j = 1; j <= m; j++) d[i][j] = Math.min(d[i - 1][j - 1] + cost(units[i - 1], other[j - 1]), d[i - 1][j] + 1, d[i][j - 1] + 1);
    }
    if (d[n][m] === 0 || 2 * d[n][m] > Math.max(n, m)) return null;
    const ends = [];
    let i = n, j = m;
    while (i > 0) {
        ends[i] ??= j;
        if (j > 0 && d[i][j] === d[i - 1][j - 1] + cost(units[i - 1], other[j - 1])) i--, j--;
        else if (d[i][j] === d[i - 1][j] + 1) i--;
        else j--;
    }
    ends[0] = 0;
    return ends;
}

// --- The pieces ---

const LONGEST = 4;
const SHORT = 4;

// Where the word is cut: a short word letter by letter, a longer one so at times, else in pieces
// of one to four letters, half of the word at most. A piece never goes over a space or a hyphen.
function cut(s, longest) {
    const { units } = s.word, half = Math.ceil(units.length / 2);
    const single = units.length <= SHORT || below(s, units.length > 8 ? 5 : 3) === 0;
    return { ends: split(s, () => (single ? 1 : Math.min(oneOf(s, [1, 1, 2, 2, 2, 2, 3, 3, 3, 4]), longest, half))), single };
}

// Where the pieces of the word end, each as many letters as next() says or fewer.
export function split(s, next) {
    const { units, before } = s.word, ends = [];
    for (let at = 0; at < units.length;) {
        let size = next();
        while (size > 1) {
            const text = units.slice(at, at + size).join("");
            const joined = at + size <= units.length && before.slice(at + 1, at + size).every(g => !g) && !units.slice(at, at + size).some(isGap);
            if (joined && text.length <= LONGEST && !rude(text)) break;
            size--;
        }
        at += size;
        ends.push(at);
    }
    return ends;
}

// The next pieces as they are cut, [from, to].
function upcoming(s, count) {
    const ends = s.ends.filter(e => e > s.at).slice(0, count);
    return ends.map((to, i) => [i ? ends[i - 1] : s.at, to]);
}

const textOf = (s, [from, to]) => s.word.units.slice(from, to).join("");

// Whether the word goes on with this tile.
export const fits = (s, text) => goesOn(s, s.starts[s.at], same(text));

// Whether another right answer goes on with it: the second spelling of the card, a synonym. Such a
// tile would be a mistake only by the card, so it is not shown.
export function elsewhere(s, text) {
    const next = s.flat.slice(0, s.starts[s.at]) + same(text);
    return s.also.some(a => goesOn(a, 0, next));
}

const onScreen = (s, text) => s.tiles.some(x => x && same(x.text) === same(text));

const allowed = (s, text) => !!text && !fits(s, text) && !elsewhere(s, text) && !onScreen(s, text) && !rude(text);

// The wrong tiles for a piece, text -> how likely a slip it is.
function lookalikes(s, [from, to]) {
    const { units } = s.word, piece = units.slice(from, to), found = new Map();
    const known = new Set(s.alphabet);
    const add = (list, score) => {
        const text = list.join("");
        if (list.length === 0 || text.length > LONGEST || (s.single && list.length > 1) || list.some(u => !known.has(u))) return;
        // No Russian word has it so, and no slip does.
        if (s.lang === "ru" && (from === 0 && /^[ьъы]/.test(text) || /[ьъ][ьъыаоуэ]|(.)\1\1/.test(text))) return;
        if (same(text) !== same(piece.join("")) && score > (found.get(text) ?? 0)) found.set(text, score);
    };
    for (let k = 0; k < piece.length; k++) {
        const swapIn = (n, text, score) => add([...piece.slice(0, k), ...letters(text, s.lang, false).units, ...piece.slice(k + n)], score);
        for (const [key, list] of s.rules) {
            const n = piece.slice(k, k + 2).join("") === key ? Math.min(2, piece.length - k) : piece[k] === key ? 1 : 0;
            if (n) for (const [text, score] of list) swapIn(piece[k] === key ? 1 : n, text, score);
        }
        for (const other of s.marks[piece[k]] ?? []) swapIn(1, other, 8);
        if (k + 1 < piece.length) add([...piece.slice(0, k), piece[k + 1], piece[k], ...piece.slice(k + 2)], 3);
    }
    for (const { units: other, ends } of s.sisters) {
        // Where a letter is missing there, the next one comes in its place: "гр" for "го" of город.
        let end = ends[to];
        while (end < other.length && same(piece.join("")).startsWith(same(other.slice(ends[from], end).join("")))) end++;
        const there = other.slice(ends[from], end);
        add(s.single ? there.slice(0, 1) : there, 9);
    }
    return found;
}

// A lookalike of the piece, the likelier the oftener.
export function lookalike(s, piece, ok = text => allowed(s, text)) {
    const list = [...lookalikes(s, piece)].filter(([text]) => ok(text));
    if (!list.length) return null;
    let at = below(s, list.reduce((sum, [, score]) => sum + score * score, 0));
    return list.find(([, score]) => (at -= score * score) < 0)[0];
}

// A piece of another word of the deck, as long as the pieces of this one; in the end any letter.
export function filler(s, size, ok = text => allowed(s, text)) {
    for (let i = 0; i < 30 && s.pool.length; i++) {
        const { units, before } = letters(oneOf(s, s.pool), s.lang, s.latin);
        if (units.length < size) continue;
        const from = below(s, units.length - size + 1);
        const text = units.slice(from, from + size).join("");
        if (text.length <= LONGEST && before.slice(from + 1, from + size).every(g => !g) && ok(text)) return text;
    }
    const start = below(s, s.alphabet.length);
    return [...s.alphabet.slice(start), ...s.alphabet.slice(0, start)].find(ok) ?? null;
}

function wrong(s, order) {
    const pieces = upcoming(s, 3);
    for (const i of [...order, 0, 1, 2]) {
        const text = pieces[i] && lookalike(s, pieces[i]);
        if (text) return text;
    }
    const [from, to] = pieces[0];
    return filler(s, to - from);
}

// What takes an empty place. One of the next pieces is always on the screen. Most of the time it
// was there before: were it always the tile that has just come, there would be nothing to look for.
function fresh(s) {
    const pieces = upcoming(s, 4).map(p => textOf(s, p));
    if (!s.tiles.some(x => x && fits(s, x.text))) return pieces[0];
    const ahead = pieces.filter(text => onScreen(s, text)).length;
    const missing = pieces.find(text => !onScreen(s, text) && !elsewhere(s, text));
    if (missing && ahead < oneOf(s, [1, 2, 2, 3])) return missing;
    return wrong(s, [oneOf(s, [0, 0, 1, 1, 2])]);
}

function put(s, slot) {
    s.tiles[slot] = null;
    const text = fresh(s);
    if (text) s.tiles[slot] = { id: s.id++, text };
}

// --- The game ---

// Letters of the deck with the same base: é, è and ê for e.
function markings(alphabet) {
    const base = u => u.normalize("NFD").replace(/\p{M}/gu, "");
    const out = {};
    for (const u of alphabet) out[u] = alphabet.filter(v => v !== u && base(v) === base(u));
    return out;
}

// What is known of the word of a card before it is cut, or null where there is nothing to choose
// from: no letters, or a deck with fewer than "least" to take other characters from.
//   answer, lang: the word of the card and its language; meanings, native: its translation
//   latin: Serbian in Cyrillic is to be shown in Latin letters
//   others: the words of other cards that the translation asks for as well
//   pool: words of the deck, for the letters of a language without a table here
//   phrase: the answer is a phrase, and its commas part no variants
//   gaps: the spaces and hyphens of the answers are units, as in letters
export function wordOf({ answer, lang, meanings = [], native = "", latin = false, others = [], pool = [], phrase = false, gaps = false }, least) {
    const p = primary(lang), { given, text } = whole(answer, lang, phrase);
    const word = letters(text, p, latin, gaps);
    if (!word.units.length) return null;
    word.before[0] = given + word.before[0];
    const latinWord = /^[a-zà-ɏ]/.test(word.units[0]);
    const fixed = p === "sr" && latinWord ? ALPHABET.sr.map(toLatin) : p === "ru" && latinWord ? null : ALPHABET[p];
    const alphabet = fixed ?? [...new Set([word, ...pool.map(w => letters(w, p, latin))].flatMap(l => l.units).filter(u => !isGap(u)))].sort((a, b) => (a < b ? -1 : 1));
    if (alphabet.length < least) return null;
    return {
        lang: p, latin, word, alphabet, pool, at: 0, tried: [], slips: [],
        flat: flat(word), starts: starts(word),
        rules: fixed ? (latinWord ? LATIN_RULES : RULES[p]) : RULES[""], marks: fixed ? {} : markings(alphabet),
        also: [...accepted(answer, lang), ...others].map(a => letters(a, p, latin, gaps)).map(l => ({ flat: flat(l), starts: starts(l) })),
        sisters: sisters(meanings, p, primary(native), latin).map(units => ({ units, ends: aligned(word.units, units) })).filter(x => x.ends),
    };
}

// The word of a card as tiles, or null as above.
//   count: how many tiles; longest: the most letters on one
export function start({ count = 8, longest = LONGEST, ...card }, seed) {
    const s = wordOf(card, count + 6);
    if (!s) return null;
    Object.assign(s, { seed, id: 1, tiles: Array(count).fill(null) });
    Object.assign(s, cut(s, longest));
    // The right one, one or two more of the next, and slips for them; then the places are mixed.
    const right = upcoming(s, oneOf(s, [2, 3])).map(x => textOf(s, x));
    const texts = [];
    const add = text => {
        if (!text) return;
        texts.push(text);
        s.tiles[texts.length - 1] = { id: 0, text };
    };
    for (const text of right) if (!onScreen(s, text) && (texts.length === 0 || !elsewhere(s, text))) add(text);
    for (const order of [[0], [0], [1], [0], [1], [2]]) if (texts.length < count) add(wrong(s, order));
    while (texts.length < count) {
        const text = filler(s, upcoming(s, 1)[0][1]);
        if (!text) return null;
        add(text);
    }
    for (let i = count - 1; i > 0; i--) {
        const j = below(s, i + 1);
        [texts[i], texts[j]] = [texts[j], texts[i]];
    }
    s.tiles = texts.map(text => ({ id: s.id++, text }));
    return s;
}

const near = (a, b, columns) => Math.abs((a % columns) - (b % columns)) <= 1 && Math.abs(Math.floor(a / columns) - Math.floor(b / columns)) <= 1;

export const done = s => s.at === s.word.units.length;

// A tap on a tile: [the state after it, "right", "wrong", "again" for a wrong one tapped twice at
// the same place, or null for a tile that is gone]. columns: how the tiles stand on the screen.
export function tap(old, id, columns) {
    const slot = old.tiles.findIndex(x => x?.id === id);
    if (slot < 0 || done(old)) return [old, null];
    const { text } = old.tiles[slot];
    if (!fits(old, text)) {
        if (old.tried.includes(id)) return [old, "again"];
        return [{ ...old, tried: [...old.tried, id], slips: [...old.slips, { at: old.at, text }] }, "wrong"];
    }
    const s = { ...old, tiles: [...old.tiles], tried: [] };
    const goal = s.starts[s.at] + text.length;
    while (s.starts[s.at] < goal) s.at++;
    // The tile taken is gone from the row; at the end of the word nothing comes for it.
    s.tiles[slot] = null;
    if (done(s)) return [s, "right"];
    put(s, slot);
    // A tile left from before may have become right for another answer of the card.
    s.tiles.forEach((x, i) => {
        if (x && !fits(s, x.text) && elsewhere(s, x.text)) put(s, i);
    });
    refresh(s, slot, columns);
    return [s, "right"];
}

// Now and then one more tile changes, away from the finger; always when no tile looks like the
// next piece, or it would stand out.
function refresh(s, slot, columns) {
    const pieces = upcoming(s, 4), like = pieces.slice(0, 2).map(p => lookalikes(s, p));
    const bare = !s.tiles.some(x => x && like[0].has(x.text));
    if (below(s, 5) !== 0 && !bare) return;
    const texts = pieces.map(p => textOf(s, p));
    const idle = s.tiles.map((x, i) => i).filter(i => {
        const x = s.tiles[i];
        return x && !near(i, slot, columns) && !fits(s, x.text) && !texts.includes(x.text) && !like.some(l => l.has(x.text));
    });
    if (!idle.length) return;
    const i = oneOf(s, idle), was = s.tiles[i];
    s.tiles[i] = null;
    const text = wrong(s, [0]);
    s.tiles[i] = text ? { id: s.id++, text } : was;
}

// The word as far as it is built, with the space or the article that comes next.
export function built(s) {
    const { shown, before, after } = s.word;
    return shown.slice(0, s.at).map((u, i) => before[i] + u).join("") + (done(s) ? after : before[s.at]);
}

// The verdict in the form of typed-answer.js: no slip is the word, one leaves the answer to the
// user, more are «Не знаю». The runs show each wrong tile where it was taken.
export function verdict(s) {
    const { shown, before, after } = s.word, diff = [];
    const kind = s.slips.length === 0 ? RIGHT : s.slips.length === 1 ? NEAR : WRONG;
    let at = 0;
    const upTo = end => {
        const text = shown.slice(at, end).map((u, i) => before[at + i] + u).join("");
        if (text) diff.push(["equal", text]);
        at = end;
    };
    for (const slip of s.slips) {
        upTo(slip.at);
        diff.push(["extra", slip.text]);
    }
    upTo(shown.length);
    if (after) diff.push(["equal", after]);
    return { kind, hint: kind === NEAR ? TILE : null, diff, slips: s.slips.length };
}

// --- The keyboard of a computer ---

const keyOf = (s, text) => (isGap(text) ? text : s.lang === "sr" || s.lang === "ru" ? fold(text, s.lang) : literalKey(text));

// A letter typed for the tiles; held is what was typed since the last tile. The answer: the tile
// to take or null, what is held on, and whether the letter is to be typed anew after that tile.
// "л" waits while "ље" is there too, in case Latin "lj" is meant. A letter without its mark is
// enough where one tile only can be meant.
export function type(s, held, letter) {
    const key = held + keyOf(s, letter);
    const tiles = s.tiles.filter(Boolean);
    let found = tiles.filter(x => keyOf(s, x.text).startsWith(key));
    if (!found.length && s.lang === "sr") found = tiles.filter(x => loose(keyOf(s, x.text)).startsWith(loose(key)));
    if (!found.length) return held ? { take: typed(s, held), held: "", again: true } : { take: null, held: "", again: false };
    const take = found.length === 1 ? typed(s, key) : null;
    return { take, held: take === null ? key : "", again: false };
}

// The tile that says what is held, once nothing more comes.
export function typed(s, held) {
    const tiles = s.tiles.filter(Boolean);
    const exact = tiles.filter(x => keyOf(s, x.text) === held);
    const found = exact.length || s.lang !== "sr" ? exact : tiles.filter(x => loose(keyOf(s, x.text)) === loose(held));
    return found.length === 1 ? found[0].id : null;
}
