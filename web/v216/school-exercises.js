// The five exercises over a word list, made from a seed so that the three ports give the same
// questions: data/SchoolExercises.kt and ReciCore/SchoolExercises.swift follow this file, and
// tests/school-exercises.json holds the questions all three must make.
//
// Rows are {key, word, meanings, example, exampleTr}; lang is the language learned; pool is the
// headwords of the pair's dictionary, for real words a misspelling must not be and for answers a
// short list lacks.
import { fold } from "./search.js";
import { copied } from "./data.js";
import { markedParts, plainExample } from "./anki/anki-text.js";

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

// Up to three of the six candidates nearest by the score, ties in their given order.
function nearest(candidates, score, next) {
    const near = candidates.map((c, i) => [score(c), i, c]).sort((a, b) => a[0] - b[0] || a[1] - b[1]).slice(0, 6).map(x => x[2]);
    const out = [];
    while (out.length < 3 && near.length) out.push(near.splice(next(near.length), 1)[0]);
    return out;
}

function choice(type, row, prompt, answer, wrong, next) {
    const options = shuffle([answer, ...wrong], next);
    return {type, key:row.key, prompt, options, answer:options.indexOf(answer)};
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
function meaning(row, rows, lang, next) {
    if (!row.meanings.length) return null;
    const answer = row.meanings[next(row.meanings.length)];
    const own = new Set(row.meanings.map(lower)), seen = new Set();
    const candidates = rows.filter(r => r !== row).flatMap(r => r.meanings).filter(m => {
        const key = lower(m);
        if (own.has(key) || seen.has(key)) return false;
        seen.add(key);
        return true;
    });
    if (!candidates.length) return null;
    return choice("meaning", row, row.word, answer, nearest(candidates, m => Math.abs(length(m) - length(answer)), next), next);
}

// 2. The translation and four words of the list, those that sound nearest first; a word sharing
// a sense with this one would be right too, so it is left out.
function word(row, rows, lang, next) {
    const own = new Set(row.meanings.map(lower)), key = fold(row.word, lang), seen = new Set([key]);
    const candidates = rows.filter(r => {
        const k = fold(r.word, lang);
        if (seen.has(k) || r.meanings.some(m => own.has(lower(m)))) return false;
        seen.add(k);
        return true;
    });
    if (!candidates.length || !row.meanings.length) return null;
    return choice("word", row, row.meanings.join("; "), row.word,
        nearest(candidates, r => levenshtein(fold(r.word, lang), key), next).map(r => r.word), next);
}

// Slips a learner makes, as [what is written, what is written instead], tried at every place.
const SLIPS = {
    sr:[["č", "ć"], ["ć", "č"], ["ч", "ћ"], ["ћ", "ч"], ["dž", "đ"], ["đ", "dž"], ["џ", "ђ"], ["ђ", "џ"], ["lj", "l"], ["љ", "л"],
        ["nj", "n"], ["њ", "н"], ["š", "s"], ["ш", "с"], ["ž", "z"], ["ж", "з"], ["h", ""], ["х", ""]],
    ru:[["е", "и"], ["и", "е"], ["о", "а"], ["а", "о"], ["ь", ""], ["ъ", "ь"], ["щ", "ш"], ["ш", "щ"], ["нн", "н"], ["сс", "с"], ["тс", "ц"]],
};

// The misspellings of a word: the slips of its language, then two letters swapped, one dropped or
// one doubled, never at the first letter.
export function misspellings(text, lang) {
    const out = [];
    for (const [from, to] of SLIPS[lang.split("-")[0]] ?? []) {
        for (let at = text.indexOf(from, 1); at >= 0; at = text.indexOf(from, at + 1))
            out.push(text.slice(0, at) + to + text.slice(at + from.length));
    }
    const c = [...text];
    for (let i = 1; i + 1 < c.length; i++) if (c[i] !== c[i + 1]) out.push([...c.slice(0, i), c[i + 1], c[i], ...c.slice(i + 2)].join(""));
    for (let i = 1; i < c.length; i++) out.push([...c.slice(0, i), ...c.slice(i + 1)].join(""));
    for (let i = 1; i < c.length; i++) out.push([...c.slice(0, i + 1), ...c.slice(i)].join(""));
    return out;
}

// 3. The translation and four spellings of the word, one right. A misspelling that is a real word
// of the list or the dictionary, or the same word in the other script, is no mistake.
function spelling(row, rows, lang, next, known) {
    if (!row.meanings.length || /\s/.test(row.word) || length(row.word) < 3 || length(row.word) > 20) return null;
    const seen = new Set([fold(row.word, lang)]);
    const candidates = misspellings(row.word, lang).filter(v => {
        const key = fold(v, lang);
        if (!key || seen.has(key) || known.has(key)) return false;
        seen.add(key);
        return true;
    });
    if (candidates.length < 3) return null;
    const wrong = [];
    const near = candidates.slice(0, 6);
    while (wrong.length < 3) wrong.push(near.splice(next(near.length), 1)[0]);
    return choice("spelling", row, row.meanings.join("; "), row.word, wrong, next);
}

const LATIN_UNITS = ["a", "b", "c", "č", "ć", "d", "dž", "đ", "e", "f", "g", "h", "i", "j", "k", "l", "lj", "m", "n", "nj", "o", "p", "r", "s", "š", "t", "u", "v", "z", "ž"];
const ALPHABETS = {
    srCyrl:[..."абвгдђежзијклљмнњопрстћуфхцчџш"], srLatn:LATIN_UNITS, ru:[..."абвгдежзийклмнопрстуфхцчшщъыьэюя"],
};
const LOOKALIKES = {
    sr:{"č":"ć", "ć":"č", "ч":"ћ", "ћ":"ч", "đ":"dž", "dž":"đ", "ђ":"џ", "џ":"ђ", "lj":"l", "l":"lj", "nj":"n", "n":"nj", "љ":"л", "л":"љ",
        "њ":"н", "н":"њ", "š":"s", "s":"š", "ш":"с", "с":"ш", "ž":"z", "z":"ž", "ж":"з", "з":"ж", "e":"a", "a":"e", "е":"а", "а":"е"},
    ru:{"е":"и", "и":"е", "о":"а", "а":"о", "ш":"щ", "щ":"ш", "ь":"ъ", "ъ":"ь", "з":"с", "с":"з"},
};

// The letters of a word as the cells of a grid hold them, or null for a word with other signs:
// Serbian dž, lj and nj in Latin letters take one cell, as џ, љ and њ do.
export function letters(text, lang) {
    const s = lower(text.normalize("NFC")), out = [];
    if (!/^\p{L}+$/u.test(s)) return null;
    for (let i = 0; i < s.length; i++) {
        const two = s.slice(i, i + 2);
        if (lang.startsWith("sr") && ["dž", "lj", "nj"].includes(two)) { out.push(two); i++; }
        else out.push(s[i]);
    }
    return out;
}

// 4. The translation and a square of letters: the word runs from the marked cell through
// neighbouring cells across or down, each cell once. The other cells take letters easy to mistake
// for the word's own.
function snake(row, rows, lang, next) {
    const units = letters(row.word, lang);
    if (!row.meanings.length || !units || units.length < 3 || units.length > 18) return null;
    const n = units.length, size = Math.min(6, Math.max(3, Math.ceil(Math.sqrt(2 * n))));
    const steps = [[-1, 0], [0, 1], [1, 0], [0, -1]];
    let path = null, tries = 0;
    const walk = trail => {
        if (trail.length === n) return trail;
        if (++tries > 2000) return null;
        const at = trail[trail.length - 1], r = Math.floor(at / size), c = at % size;
        const around = shuffle(steps.map(([dr, dc]) => [r + dr, c + dc]).filter(([y, x]) => y >= 0 && y < size && x >= 0 && x < size)
            .map(([y, x]) => y * size + x).filter(cell => !trail.includes(cell)), next);
        for (const cell of around) {
            const done = walk([...trail, cell]);
            if (done) return done;
        }
        return null;
    };
    path = walk([next(size * size)]);
    // A boustrophedon from the corner always fits.
    path ??= Array.from({length:n}, (_, i) => {
        const r = Math.floor(i / size), c = i % size;
        return r * size + (r % 2 ? size - 1 - c : c);
    });
    const base = lang.split("-")[0];
    const alphabet = base === "sr" ? (/[\u0400-\u04ff]/.test(row.word) ? ALPHABETS.srCyrl : ALPHABETS.srLatn) : ALPHABETS[base] ?? [...new Set(units)];
    const cells = Array(size * size).fill(null);
    path.forEach((cell, i) => { cells[cell] = units[i]; });
    for (let i = 0; i < cells.length; i++) {
        if (cells[i] !== null) continue;
        const twin = next(2) === 0 ? LOOKALIKES[base]?.[units[next(n)]] : undefined;
        cells[i] = twin ?? alphabet[next(alphabet.length)];
    }
    return {type:"snake", key:row.key, prompt:row.meanings.join("; "), size, cells, start:path[0], path, letters:units};
}

// Whether a tap on cell continues the word after the cells already chosen: the next letter, a
// neighbour of the last cell (the marked cell first), not taken before. Any such path is right.
export function snakeStep(q, chosen, cell) {
    const k = chosen.length;
    if (k >= q.letters.length || chosen.includes(cell) || q.cells[cell] !== q.letters[k]) return false;
    if (!k) return cell === q.start;
    const last = chosen[k - 1];
    const dr = Math.abs(Math.floor(last / q.size) - Math.floor(cell / q.size)), dc = Math.abs(last % q.size - cell % q.size);
    return dr + dc === 1;
}

// The marked word of an example that has exactly one, else null.
function gap(example) {
    const parts = markedParts(example), at = parts.findIndex(p => p[1]);
    if (at < 0 || parts.some((p, i) => p[1] && i !== at)) return null;
    return opening(parts.slice(0, at).map(p => p[0]).join(""), plain(parts[at][0]));
}

// 5. An example with its marked word left out, and four words to put in: the marked forms of the
// other words' examples, then the other words, then dictionary headwords of about its length.
function blank(row, rows, lang, next, known, pool) {
    const answer = gap(row.example);
    if (!answer) return null;
    const seen = new Set([fold(answer, lang)]);
    const take = (text, key = fold(text, lang)) => {
        if (!key || seen.has(key)) return false;
        seen.add(key);
        return true;
    };
    const others = rows.filter(r => r !== row);
    const forms = others.map(r => gap(r.example)).filter(Boolean);
    const candidates = [...forms, ...others.map(r => r.word)].filter(w => take(w));
    for (const [w, key] of pool) {
        if (candidates.length >= 3) break;
        if (Math.abs(length(w) - length(answer)) <= 1 && take(w, key)) candidates.push(w);
    }
    if (candidates.length < 3) return null;
    const near = candidates.slice(0, 6), wrong = [];
    while (wrong.length < 3) wrong.push(near.splice(next(near.length), 1)[0]);
    const q = choice("blank", row, plain(markedParts(row.example).map(([text, mark]) => mark ? "…" : text).join("")), answer, wrong, next);
    return {...q, sentence:plain(plainExample(row.example)), translation:row.exampleTr};
}

const MAKERS = {meaning, word, spelling, snake, blank};

// The headwords of a dictionary with their search keys, made once for all the exercises.
export const poolOf = (words, lang) => words.map(w => [w, fold(w, lang)]);

// The questions of one exercise over the rows in an order of the seed, and the rows it skipped.
// pool comes from poolOf.
export function questions(type, rows, lang, seed, pool = []) {
    const next = random(seed);
    const known = new Set([...pool.map(p => p[1]), ...rows.map(r => fold(r.word, lang))]);
    const items = [];
    let skipped = 0;
    for (const row of shuffle([...rows], next)) {
        const q = MAKERS[type](row, rows, lang, next, known, pool);
        if (q) items.push(q);
        else skipped++;
    }
    return {items, skipped};
}
