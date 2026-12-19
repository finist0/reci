// A tap on a word of the language learned opens the card of its base form: the word as a headword,
// or as a form of one (a noun's case, a form its card lists in "forms", the form of its headword
// in its own examples). The same as data/Lemmas.kt; tests/lemmas.json keeps the two in step.
//
// No index of all the forms of a deck is kept: it would take megabytes. A card's words are
// looked up when it is shown, among the cards near them (resolve); the few forms far from their
// headword (сам of бити, мене of ја) are kept once per deck (prepare).

import { fold } from "./search.js";
import { nounForms, CASES } from "./forms.js";
import { strip } from "./data.js";

const LETTER = /[\p{L}\p{M}]/u;
const CYRILLIC = /\p{Script=Cyrillic}/u;
const SR_ONLY = /[јљњћђџЈЉЊЋЂЏ]/;
const RU_ONLY = /[ёйщъыьэюяЁЙЩЪЫЬЭЮЯ]/;
// What ends a clause of a note: a word of the language learned is told from one of the user's
// by the letters of its clause.
const CLAUSE_END = /[«»“”„"()[\]:;.!?—–=+/]|\s-\s|^-|-$/;

const cyrillicLang = lang => lang === "sr" || lang === "ru";

// The words of a text of a card and what lies between them. own: the text is in the language
// learned (an example) rather than in the user's (a note). [x] marks the headword in an
// example (head), {x} words of the other language (other); the marks are not kept. A word is
// letters with their marks and the hyphens inside it; learned says it is in the language
// learned, so a tap on it may open a card; foreign, that it is in the user's, so a tap on it
// may open a card of the other deck (otherDeck).
export function pieces(text, own, target, native) {
    const out = [];
    const ch = [...text];
    let head = false, other = false, buf = "", word = false;
    const flush = () => {
        if (buf) out.push({ text: buf, word, head, other, learned: false });
        buf = "";
    };
    for (let i = 0; i < ch.length; i++) {
        const c = ch[i];
        if (c === "[" || c === "]" || c === "{" || c === "}") {
            flush();
            if (c === "[") head = true;
            else if (c === "]") head = false;
            else if (c === "{") other = true;
            else other = false;
            continue;
        }
        const letter = LETTER.test(c) || (c === "-" && word && buf && LETTER.test(ch[i + 1] ?? ""));
        if (letter !== word) flush();
        word = letter;
        buf += c;
    }
    flush();
    for (const p of out) p.learned = p.word && (own ? !p.other : p.other);
    if (!own) learnedInNote(out, target, native);
    for (const p of out) p.foreign = p.word && !p.learned;
    return out;
}

// The deck a word of the user's language on a card of d opens a card of (all: the decks
// listed): one that teaches that language, the mirror of d first (ru-sr for sr-ru). null when
// there is none, as for English.
export function otherDeck(d, all) {
    if (!d.words) return null;
    return all.find(x => x.words && x.target === d.native && x.native === d.target)
        ?? all.find(x => x.words && x.target === d.native) ?? null;
}

// The words of the language learned outside braces in the user's text: by their script where
// the two languages have different ones. Serbian and Russian share theirs: a word with a letter
// only one of them has is of that language, and a word without one is of the language learned
// only in a clause where such words are and none of the user's. A Serbian word in a Russian
// clause, or a short quote without such a letter, opens nothing: a tap on a Russian word must
// not open a Serbian card.
function learnedInNote(out, target, native) {
    if (cyrillicLang(target) !== cyrillicLang(native)) {
        for (const p of out) if (p.word && !p.other) p.learned = CYRILLIC.test(p.text) === cyrillicLang(target);
        return;
    }
    const own = native === "ru" ? RU_ONLY : SR_ONLY;
    const learned = target === "ru" ? RU_ONLY : SR_ONLY;
    let clause = [];
    const close = () => {
        const is = clause.some(p => learned.test(p.text)) && !clause.some(p => own.test(p.text));
        for (const p of clause) p.learned = learned.test(p.text) || (is && !own.test(p.text));
        clause = [];
    };
    for (const p of out) {
        if (p.other) continue;
        if (p.word) clause.push(p);
        else if (CLAUSE_END.test(p.text)) close();
    }
    close();
}

// --- The forms a card lists ---

// The labels before the forms in "forms" that give forms of the word itself: cases, the
// comparative, the definite and short forms, the past, the future, the negation, variants.
// Aspect partners, the feminine of a noun and other words derived from it are cards of their
// own. Gender labels give forms of a pronoun or an adjective only.
const FORM_TAGS = new Set([
    "ген", "gen", "мн", "pl", "ед", "sg", "дат", "dat", "вин", "acc", "ак", "твор", "тв", "инстр", "instr", "зв", "вок", "зват", "voc",
    "лок", "loc", "предл", "prep", "сравн", "comp", "комп", "превосх", "superl", "опр", "опред", "одр", "def", "прош", "буд", "fut",
    "отр", "neg", "вар", "var", "разг", "colloq", "кратко", "кр", "л", "ч", "р",
]);
const GENDER_TAGS = new Set(["ж", "f", "м", "m", "ср", "с", "n", "жен", "муж"]);
const TAG = /^(?:\d+\.?\s*)?(?:\{([^}]+)\}|([a-z]+)\.)\.?:?\s*(?:\/\s*)?/;
const ONE_WORD = /^[\p{L}\p{M}]+(?:-[\p{L}\p{M}]+)*$/u;

// The forms of the word itself that a card's "forms" lists, as written there: "сам, си, је; нисам"
// of бити, "{ген}./{вин}. мене, ме" of ја, "тог(а)" as тог and тога. Phrases, the words after "+"
// (the case a preposition takes) and those in a bracket of their own say something else.
export function listed(forms, pos = "") {
    const out = [];
    if (!forms) return out;
    const text = forms.replace(/(^|\s)\([^)]*\)/g, "$1;").replace(/([\p{L}\p{M}]+)\(([\p{L}\p{M}]+)\)/gu, "$1/$1$2");
    for (const part of text.split(";")) {
        let ok = true;
        for (const piece of part.split(",")) {
            let rest = piece.trim();
            if (rest.startsWith("+")) {
                ok = false;
                continue;
            }
            const tags = [];
            for (let m; (m = rest.match(TAG));) {
                tags.push((m[1] ?? m[2]).trim());
                rest = rest.slice(m[0].length);
            }
            if (rest.startsWith("кратко ")) rest = rest.slice(7);
            if (tags.length) ok = tags.every(t => FORM_TAGS.has(t) || (pos !== "noun" && GENDER_TAGS.has(t)));
            if (!ok) continue;
            for (const w of rest.split("/")) if (ONE_WORD.test(w.trim())) out.push(w.trim());
        }
    }
    return out;
}

// --- Looking words up ---

// The cards a tap may open: those a card mentions open (Repo.wordByCyr), not the articles.
export const opens = w => w.level > 0 || w.pos === "phrase";

// All the forms by which a card is found besides its headword, folded. A phrase has none: the
// words in [ ] in its examples are its parts, not its forms.
export function formsOf(w, target, data) {
    const out = new Set();
    if (w.pos === "phrase") return out;
    const add = s => out.add(fold(s, target));
    if (target === "sr" && data && w.pos === "noun") {
        const p = nounForms(w, data);
        if (p) for (const r of [p.sg, p.pl]) if (r) for (const c of CASES) for (const f of r[c]) add(f);
    }
    for (const f of listed(w.forms, w.pos)) add(f);
    for (const e of w.examples) {
        for (const m of e.text.matchAll(/\[([^\]]*)\]/g)) if (ONE_WORD.test(strip(m[1]).trim())) add(m[1]);
    }
    // A verb with its се is found by the verb alone: смејати of смејати се.
    const se = /^(\S+) \(?се\)?$/.exec(strip(w.cyr));
    if (se) add(se[1]);
    out.delete("");
    out.delete(fold(w.cyr, target));
    return out;
}

// Whether a form is near its card's headword: they start alike, or a short noun starts with the
// same letter (пас, пса; око, очи). A card whose headword is near none of the words looked up
// need not be looked into.
const shortNoun = (h, w) => h.length <= 4 && w.pos === "noun";
const near = (h, w, f) => f.slice(0, 3) === h.slice(0, 3) || (shortNoun(h, w) && f[0] === h[0]);

// What a deck needs kept for its lookups: its cards by folded headword, in order, and the forms
// far from their headword, by folded form.
export function prepare(words, target, data) {
    const p = preparing(words, target, data);
    p.step(Infinity);
    return p.result();
}

// The same in slices, so that a page can make it between its other tasks: step(ms) goes on for
// about ms milliseconds and tells whether it is done; result() then gives what prepare gives.
// A deck takes a third of a second on a laptop, which in one go would hold up a tap.
export function preparing(words, target, data) {
    const heads = [], short = new Map(), far = new Map();
    let i = 0, sorted = false;
    return {
        step(ms) {
            const end = performance.now() + ms;
            for (; i < words.length; i++) {
                if (i % 32 === 0 && performance.now() > end) return false;
                const w = words[i];
                if (!opens(w)) continue;
                const h = fold(w.cyr, target);
                heads.push({ h, w });
                if (shortNoun(h, w)) {
                    if (!short.has(h[0])) short.set(h[0], []);
                    short.get(h[0]).push({ h, w });
                }
                for (const f of formsOf(w, target, data)) {
                    if (near(h, w, f)) continue;
                    if (!far.has(f)) far.set(f, new Set());
                    far.get(f).add(w);
                }
            }
            if (!sorted) heads.sort((a, b) => (a.h < b.h ? -1 : a.h > b.h ? 1 : 0));
            sorted = true;
            return true;
        },
        result: () => ({ target, data, heads, short, far }),
    };
}

// The cards whose headword starts with p3, the first three letters of a word, or is p3 when the
// word is shorter.
function* startingWith(heads, p3) {
    let lo = 0, hi = heads.length;
    while (lo < hi) {
        const mid = (lo + hi) >> 1;
        if (heads[mid].h < p3) lo = mid + 1;
        else hi = mid;
    }
    for (let i = lo; i < heads.length && heads[i].h.startsWith(p3); i++) if (heads[i].h.slice(0, 3) === p3) yield heads[i];
}

const byRank = (a, b) => a.rank - b.rank || (a.key < b.key ? -1 : a.key > b.key ? 1 : 0);

// The cards each of the words opens, by the word folded (lookupKey): those it is the headword of,
// else those it is a form of. «сам» opens its own card, not бити, which it is a form of too; a
// form of several cards offers them to choose from. The card the words are on opens none of them,
// as a word of its own, when the word is its headword or a form of it. Words without a card are
// left out.
export function resolve(lem, words, self = "") {
    const keys = new Set([...words].map(s => fold(s, lem.target)).filter(Boolean));
    const near3 = new Set([...keys].map(k => k.slice(0, 3)));
    const near1 = new Set([...keys].map(k => k[0]));
    const exact = new Map(), derived = new Map();
    const put = (m, k, w) => {
        if (!m.has(k)) m.set(k, new Set());
        m.get(k).add(w);
    };
    const looked = new Set();
    const look = ({ h, w }) => {
        if (looked.has(w)) return;
        looked.add(w);
        if (keys.has(h)) put(exact, h, w);
        for (const f of formsOf(w, lem.target, lem.data)) if (keys.has(f) && near(h, w, f)) put(derived, f, w);
    };
    for (const p of near3) for (const e of startingWith(lem.heads, p)) look(e);
    for (const c of near1) for (const e of lem.short.get(c) ?? []) look(e);
    const out = new Map();
    for (const k of keys) {
        const found = new Set([...(exact.get(k) ?? []), ...(derived.get(k) ?? []), ...(lem.far.get(k) ?? [])]);
        if (!found.size || [...found].some(w => w.key === self)) continue;
        const heads = exact.get(k);
        out.set(k, [...(heads?.size ? heads : found)].sort(byRank).map(w => w.key));
    }
    return out;
}

// The key a word is looked up by in what resolve gives.
export const lookupKey = (word, target) => fold(word, target);
