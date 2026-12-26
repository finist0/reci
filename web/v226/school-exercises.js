// The five exercises over a word list, made from a seed so that the three ports give the same
// questions: data/SchoolExercises.kt and ReciCore/SchoolExercises.swift follow this file, and
// tests/school-exercises.json holds the questions all three must make.
//
// A private deck may hold tens of thousands of cards, so the rows are read once, into deckOf, and a
// question is made only when it is asked.
import { fold } from "./search.js";
import { copied } from "./data.js";
import { markedParts, plainExample } from "./anki/anki-text.js";
import { isGap } from "./letter-tiles.js";

export const TYPES = ["meaning", "word", "spelling", "snake", "blank"];

// xorshift32: the same numbers on every platform. A zero seed would stay zero.
export function random(seed) {
    let x = (seed >>> 0) || 1;
    return n => {
        x ^= x << 13; x >>>= 0;
        x ^= x >>> 17;
        x ^= x << 5; x >>>= 0;
        return x % n;
    };
}

function shuffle(list, next) {
    for (let i = list.length - 1; i > 0; i--) {
        const j = next(i + 1);
        [list[i], list[j]] = [list[j], list[i]];
    }
    return list;
}

const length = text => [...text].length;
const lower = text => text.toLowerCase();
const plain = text => copied(text).normalize("NFC");
// A word that starts a sentence is shown as the other options are, in small letters.
const opening = (before, text) => /(?:^|[.!?…])[^\p{L}\p{N}]*$/u.test(before)
    ? lower(text.slice(0, 1)) + text.slice(1) : text;

// Three of the six candidates nearest, or all of fewer.
function pick(candidates, next) {
    const near = candidates.slice(0, 6), out = [];
    while (out.length < 3 && near.length) out.push(near.splice(next(near.length), 1)[0]);
    return out;
}

function choice(type, row, prompt, answer, wrong, next) {
    const options = shuffle([answer, ...wrong], next);
    return {type, key:row.key, prompt, options, answer:options.indexOf(answer)};
}

// What a sense says, for telling two senses apart: its parts between commas without the remarks in
// brackets, so that "что" and "что (союз)" are one sense, and "около, примерно" shares one with "около". lang is the language of the sense: a Serbian one may be
// in either script.
export function senseParts(text, lang) {
    const parts = text.replace(/\([^()]*\)/g, " ").split(/[,;/]/).map(p => fold(p, lang)).filter(Boolean);
    return parts.length ? parts : [fold(text, lang)].filter(Boolean);
}

// Entries by their length, each {at, length, ...}, at its place in the list.
function byLength(entries) {
    const buckets = new Map();
    let longest = 0;
    for (const e of entries) {
        const bucket = buckets.get(e.length);
        if (bucket) bucket.push(e); else buckets.set(e.length, [e]);
        longest = Math.max(longest, e.length);
    }
    return {buckets, longest};
}

// Up to limit entries that fit, no further than reach from the length: the same length first, then
// one shorter, one longer and so on; those of one length from the place at round to it again, so
// that a large list does not offer its first words every time.
function nearby({buckets, longest}, length, reach, at, limit, fits) {
    const out = [], last = Math.min(reach, Math.max(length, longest));
    for (let d = 0; d <= last && out.length < limit; d++) for (const size of d ? [length - d, length + d] : [length]) {
        const bucket = buckets.get(size);
        if (!bucket) continue;
        const start = Math.max(0, bucket.findIndex(e => e.at > at));
        for (let i = 0; i < bucket.length && out.length < limit; i++) {
            const e = bucket[(start + i) % bucket.length];
            if (fits(e)) out.push(e);
        }
    }
    return out;
}

// The headwords of a dictionary, each [word, senses], for real words a misspelling must not be and
// for answers a short list lacks. Made once for all the lists of a pair, lang the language learned and
// translation that of the senses.
export function poolOf(words, lang, translation) {
    const byKey = new Map();
    for (const [word, meanings] of words) {
        const key = fold(word, lang);
        if (!key) continue;
        let e = byKey.get(key);
        if (!e) byKey.set(key, e = {key, at:byKey.size, word, length:length(word), parts:new Set()});
        for (const m of meanings) for (const p of senseParts(m, translation)) e.parts.add(p);
    }
    return {translation, byKey, sizes:byLength(byKey.values())};
}

// The rows {key, word, meanings, example, exampleTr} of a private deck as the exercises read them.
// Rows of one headword make one word, with the senses of all of them.
export function deckOf(rows, lang, pool) {
    const words = new Map(), bySense = new Map(), senses = new Map();
    const items = rows.map(row => {
        const key = fold(row.word, lang), form = gap(row.example);
        let word = words.get(key);
        if (!word) words.set(key, word = {key, at:words.size, word:row.word, length:length(key), parts:new Set(), forms:[]});
        if (form) word.forms.push(form);
        for (const m of row.meanings) {
            const parts = senseParts(m, pool.translation), sense = parts.join(",");
            for (const p of parts) word.parts.add(p);
            if (sense && !senses.has(sense)) senses.set(sense, {at:word.at, length:length(m), text:m, parts});
        }
        return {...row, form, of:word};
    });
    // A word without a sense cannot be told from the right one.
    const told = [...words.values()].filter(w => w.parts.size);
    for (const w of told) for (const p of w.parts) {
        const sharing = bySense.get(p);
        if (sharing) sharing.push(w); else bySense.set(p, [w]);
    }
    return {rows:items, lang, pool, words, told, bySense, sizes:byLength(told), senses:byLength(senses.values()), strangers:new Set(), asked:{}};
}

const shares = (a, b) => !!a && [...a.parts].some(p => b.parts.has(p));
const sharing = (deck, word) => [...word.parts].map(p => deck.bySense.get(p));

// The words that would be right answers too: those sharing a sense with this one, itself included.
const related = (deck, word) => new Set([word, ...sharing(deck, word).flat()]);

// Whether the deck has so many words that are not. The words found so for other rows are tried
// first: the ones that suit one row mostly suit the next, whatever senses most of the deck shares.
function unrelated(deck, word, count) {
    const {told, strangers} = deck;
    let found = 0;
    for (const w of strangers) if (!shares(w, word) && ++found >= count) return true;
    if (sharing(deck, word).some(l => l.length === told.length)) return false;
    for (const w of told) {
        if (strangers.has(w) || shares(w, word)) continue;
        strangers.add(w);
        if (++found >= count) return true;
    }
    return false;
}

function levenshtein(a, b) {
    const x = [...a], y = [...b];
    let prev = y.map((_, j) => j + 1);
    prev.unshift(0);
    for (let i = 1; i <= x.length; i++) {
        const cur = [i];
        for (let j = 1; j <= y.length; j++)
            cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (x[i - 1] === y[j - 1] ? 0 : 1));
        prev = cur;
    }
    return prev[y.length];
}

// 1. The word and four translations: the right one is any sense of the word, the later ones too;
// the wrong ones are senses of the other words, near it in length, none a sense of this word.
function meaning(deck, row, next) {
    const answer = row.meanings[next(row.meanings.length)];
    const wrong = nearby(deck.senses, length(answer), Infinity, row.of.at, 6, s => !s.parts.some(p => row.of.parts.has(p)));
    return choice("meaning", row, row.word, answer, pick(wrong.map(s => s.text), next), next);
}

// How many words near in length are compared by sound.
const COMPARED = 200;

// 2. The translation and four words of the list, those that sound nearest first.
function word(deck, row, next) {
    const right = related(deck, row.of);
    const wrong = nearby(deck.sizes, row.of.length, Infinity, row.of.at, COMPARED, w => !right.has(w))
        .map((w, i) => [levenshtein(w.key, row.of.key), i, w.word]).sort((a, b) => a[0] - b[0] || a[1] - b[1]);
    return choice("word", row, row.meanings.join("; "), row.word, pick(wrong.map(w => w[2]), next), next);
}

// Slips a learner makes, as [what is written, what is written instead], tried at every place.
const SLIPS = {
    sr:[["č", "ć"], ["ć", "č"], ["ч", "ћ"], ["ћ", "ч"], ["dž", "đ"], ["đ", "dž"], ["џ", "ђ"], ["ђ", "џ"], ["lj", "l"], ["љ", "л"],
        ["nj", "n"], ["њ", "н"], ["š", "s"], ["ш", "с"], ["ž", "z"], ["ж", "з"], ["h", ""], ["х", ""]],
    ru:[["е", "и"], ["и", "е"], ["о", "а"], ["а", "о"], ["ь", ""], ["ъ", "ь"], ["щ", "ш"], ["ш", "щ"], ["нн", "н"], ["сс", "с"], ["тс", "ц"]],
};

// The misspellings of a word: the slips of its language, then two letters swapped, one dropped or
// one doubled, never at the first letter.
export function* misspellings(text, lang) {
    for (const [from, to] of SLIPS[lang.split("-")[0]] ?? []) {
        for (let at = text.indexOf(from, 1); at >= 0; at = text.indexOf(from, at + 1))
            yield text.slice(0, at) + to + text.slice(at + from.length);
    }
    const c = [...text];
    for (let i = 1; i + 1 < c.length; i++) if (c[i] !== c[i + 1]) yield [...c.slice(0, i), c[i + 1], c[i], ...c.slice(i + 2)].join("");
    for (let i = 1; i < c.length; i++) yield [...c.slice(0, i), ...c.slice(i + 1)].join("");
    for (let i = 1; i < c.length; i++) yield [...c.slice(0, i + 1), ...c.slice(i)].join("");
}

// The first six misspellings that are mistakes: one that is a real word of the list or the
// dictionary, or the same word in the other script, is none.
function mistakes({words, pool, lang}, text) {
    const seen = new Set(), out = [];
    if (/\s/.test(text) || length(text) < 3 || length(text) > 20) return out;
    for (const v of misspellings(text, lang)) {
        if (out.length === 6) break;
        const key = fold(v, lang);
        if (!key || seen.has(key) || words.has(key) || pool.byKey.has(key)) continue;
        seen.add(key);
        out.push(v);
    }
    return out;
}

// 3. The translation and four spellings of the word, one right.
const spelling = (deck, row, next) =>
    choice("spelling", row, row.meanings.join("; "), row.word, pick(mistakes(deck, row.word), next), next);

const LATIN_UNITS = ["a", "b", "c", "č", "ć", "d", "dž", "đ", "e", "f", "g", "h", "i", "j", "k", "l", "lj", "m", "n", "nj", "o", "p", "r", "s", "š", "t", "u", "v", "z", "ž"];
const ALPHABETS = {
    srCyrl:[..."абвгдђежзијклљмнњопрстћуфхцчџш"], srLatn:LATIN_UNITS, ru:[..."абвгдежзийклмнопрстуфхцчшщъыьэюя"],
};
const LOOKALIKES = {
    sr:{"č":"ć", "ć":"č", "ч":"ћ", "ћ":"ч", "đ":"dž", "dž":"đ", "ђ":"џ", "џ":"ђ", "lj":"l", "l":"lj", "nj":"n", "n":"nj", "љ":"л", "л":"љ",
        "њ":"н", "н":"њ", "š":"s", "s":"š", "ш":"с", "с":"ш", "ž":"z", "z":"ž", "ж":"з", "з":"ж", "e":"a", "a":"e", "е":"а", "а":"е"},
    ru:{"е":"и", "и":"е", "о":"а", "а":"о", "ш":"щ", "щ":"ш", "ь":"ъ", "ъ":"ь", "з":"с", "с":"з"},
};

// The letters of a word or a phrase as the cells of a grid hold them, or null for one with other
// signs: Serbian dž, lj and nj in Latin letters take one cell, as џ, љ and њ do, and so do a space
// and a hyphen. The sign at the end of a phrase is left out.
export function letters(text, lang) {
    const s = lower(text.normalize("NFC")).trim().replace(/[.!?…]+$/, "").replace(/\s+/g, " "), out = [];
    if (!/^\p{L}+(?:[ -]\p{L}+)*$/u.test(s)) return null;
    for (let i = 0; i < s.length; i++) {
        const two = s.slice(i, i + 2);
        if (lang.startsWith("sr") && ["dž", "lj", "nj"].includes(two)) { out.push(two); i++; }
        else out.push(s[i]);
    }
    return out;
}

// The fields a word is drawn in, [columns, rows, the most cells of a word]: the others are there to
// be mistaken for them, fewer in a large field. Without height for five rows the fields lie.
const STANDING = [[3, 3, 5], [3, 5, 9], [4, 5, 14], [5, 5, 18]];
const LYING = [[3, 3, 5], [5, 3, 9], [5, 4, 14]];
const fieldsOf = rows => (rows < 5 ? LYING : STANDING).filter(([, high]) => high <= rows);

// The longest word a screen with room for so many rows takes letter by letter.
export const longestWord = rows => fieldsOf(rows).at(-1)[2];

// The smallest field for a word of n cells, null for one too long.
export function fieldFor(n, rows) {
    const field = fieldsOf(rows).find(([, , most]) => n <= most);
    return field ? {cols:field[0], rows:field[1]} : null;
}

const walkable = units => !!units && units.filter(u => !isGap(u)).length >= 3 && units.length <= longestWord(5);

// A way of n cells through a grid, across or down, each cell once.
export function trail(n, cols, rows, next) {
    const steps = [[-1, 0], [0, 1], [1, 0], [0, -1]];
    let tries = 0;
    const walk = way => {
        if (way.length === n) return way;
        if (++tries > 2000) return null;
        const at = way[way.length - 1], r = Math.floor(at / cols), c = at % cols;
        const around = shuffle(steps.map(([dr, dc]) => [r + dr, c + dc]).filter(([y, x]) => y >= 0 && y < rows && x >= 0 && x < cols)
            .map(([y, x]) => y * cols + x).filter(cell => !way.includes(cell)), next);
        for (const cell of around) {
            const done = walk([...way, cell]);
            if (done) return done;
        }
        return null;
    };
    // A boustrophedon from the corner always fits.
    return walk([next(cols * rows)]) ?? Array.from({length:n}, (_, i) => {
        const r = Math.floor(i / cols), c = i % cols;
        return r * cols + (r % 2 ? cols - 1 - c : c);
    });
}

export const neighbours = (a, b, cols) => Math.abs(Math.floor(a / cols) - Math.floor(b / cols)) + Math.abs(a % cols - b % cols) === 1;

// 4. The translation and a field of letters: the word runs from the marked cell through
// neighbouring cells across or down, each cell once. The other cells take letters easy to mistake
// for the word's own, never a space. A word too long for the height of the screen takes the field
// of a higher one, which scrolls.
function snake({lang}, row, next, high) {
    const units = letters(row.word, lang);
    const n = units.length, {cols, rows} = fieldFor(n, high) ?? fieldFor(n, 5);
    const path = trail(n, cols, rows, next);
    const base = lang.split("-")[0];
    const alphabet = base === "sr" ? (/[\u0400-\u04ff]/.test(row.word) ? ALPHABETS.srCyrl : ALPHABETS.srLatn) : ALPHABETS[base] ?? [...new Set(units)].filter(u => !isGap(u));
    const cells = Array(cols * rows).fill(null);
    path.forEach((cell, i) => { cells[cell] = units[i]; });
    for (let i = 0; i < cells.length; i++) {
        if (cells[i] !== null) continue;
        const twin = next(2) === 0 ? LOOKALIKES[base]?.[units[next(n)]] : undefined;
        cells[i] = twin ?? alphabet[next(alphabet.length)];
    }
    return {type:"snake", key:row.key, prompt:row.meanings.join("; "), cols, rows, cells, start:path[0], path, letters:units};
}

// The marked word of an example that has exactly one, else null.
function gap(example) {
    const parts = markedParts(example), at = parts.findIndex(p => p[1]);
    if (at < 0 || parts.some((p, i) => p[1] && i !== at)) return null;
    return opening(parts.slice(0, at).map(p => p[0]).join(""), plain(parts[at][0]));
}

// The wrong words for a gap: the marked forms of the other words' examples, then the other words,
// then dictionary headwords of about its length. A word sharing a sense with the right one could
// fill the gap too, so it is left out.
function fillers(deck, {of, form}) {
    const {told, words, pool, lang} = deck, seen = new Set([of.key, fold(form, lang)]), out = [];
    // A sense that all the words share leaves none of them.
    const wrong = sharing(deck, of).some(l => l.length === told.length) ? [] : told;
    const right = wrong.length ? related(deck, of) : null, start = Math.max(0, wrong.findIndex(w => w.at > of.at));
    for (const texts of [w => w.forms, w => [plain(w.word)]]) for (let i = 0; i < wrong.length && out.length < 6; i++) {
        const w = wrong[(start + i) % wrong.length];
        if (right.has(w)) continue;
        for (const text of texts(w)) {
            const key = fold(text, lang);
            if (!key || seen.has(key)) continue;
            seen.add(key);
            out.push(text);
        }
    }
    if (out.length < 3) nearby(pool.sizes, length(form), 1, of.at, 3 - out.length, e =>
        !seen.has(e.key) && !shares(e, of) && !shares(words.get(e.key), of)).forEach(e => out.push(e.word));
    return out;
}

// 5. An example with its marked word left out, its translation, and four words to put in. Without
// the translation several words of one topic would fit; an example that has none shows the senses.
function blank(deck, row, next) {
    const q = choice("blank", row, plain(markedParts(row.example).map(([text, mark]) => mark ? "…" : text).join("")), row.form,
        pick(fillers(deck, row), next), next);
    return {...q, sentence:plain(plainExample(row.example)), translation:row.exampleTr || row.meanings.join("; ")};
}

const MAKERS = {meaning, word, spelling, snake, blank};
const FIT = {
    meaning:(deck, row) => row.of.parts.size > 0 && row.meanings.length > 0 && unrelated(deck, row.of, 1),
    word:(deck, row) => row.of.parts.size > 0 && row.meanings.length > 0 && unrelated(deck, row.of, 1),
    spelling:(deck, row) => row.meanings.length > 0 && mistakes(deck, row.word).length >= 3,
    snake:(deck, row) => row.meanings.length > 0 && walkable(letters(row.word, deck.lang)),
    // Of four other words one may be spelt as the answer.
    blank:(deck, row) => !!row.form && (!!row.exampleTr || row.meanings.length > 0) && (unrelated(deck, row.of, 4) || fillers(deck, row).length >= 3),
};

// The rows an exercise can ask, found once.
export const asked = (deck, type) => deck.asked[type] ??= deck.rows.filter(row => FIT[type](deck, row));

// One pass over an exercise in an order of the seed: total questions, each made by a call of next.
// only, if given, holds the keys of the rows to ask; high is how many rows of a snake there is
// room for.
export function pass(deck, type, seed, only, high = 5) {
    const numbers = random(seed);
    const rows = shuffle(asked(deck, type).filter(row => !only || only.has(row.key)), numbers);
    let i = 0;
    return {total:rows.length, next:() => MAKERS[type](deck, rows[i++], numbers, high)};
}
