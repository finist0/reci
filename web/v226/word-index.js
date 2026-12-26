// The word index of a deck, made with the dictionary rather than on the device: for each card a
// tap may open, the forms by which it is found besides its headword. A tap on a word looks the
// word up here instead of in a lookup made of the whole deck (Lemmas.prepare), which took seconds
// on a phone. The same as data/WordIndex.kt and ReciCore WordIndex.swift; tests/word-index.json
// keeps the three and the build (data/scripts/build_index.mjs) in step.
//
// The forms of a card (cardForms) are those Lemmas finds it by (formsOf: the forms its card lists,
// a noun's cases, its form in its own examples) and the forms made for it (generated): a Serbian
// adjective's and verb's from forms.json, a Russian word's from the table of Russian forms
// (data/ru-forms.tsv, made from a morphological dictionary). A form made for a card that is the
// headword of another card of the deck is left to that card: добро, the adverb of добар, opens
// the card добро alone, as before.
//
// The index as a file, one for the decks that teach the same language, which differ in a few
// cards only: a first line "reci-index <VERSION> <language> <deck>", then the index of that deck,
// a line per card in the order the cards are offered in (rank, then key): its key, its headword
// folded where that is not the key folded, and its forms, each as the number of letters it shares
// with the start of the headword and the rest: "кућа\t\t3е,3и,3у". Then, for each other deck, a
// line "@<deck>" and how its index differs from the first: "-<key>" leaves a card out, "=<card
// line>" replaces the card of that key, "+<key before>\t<card line>" puts a card after the card
// of the key before it ("" for the first place), in the order of that deck.

import { fold } from "./search.js";
import { opens, formsOf } from "./lemmas.js";
import { adjForms, verbForms } from "./forms.js";

export const VERSION = 2;
const HEADER = "reci-index";
const ONE_WORD = /^[\p{L}\p{M}]+(?:-[\p{L}\p{M}]+)*$/u;

const byRank = (a, b) => a.rank - b.rank || (a.key < b.key ? -1 : a.key > b.key ? 1 : 0);

// The single words among the strings of a value made by forms.js, in order.
function words(x, out) {
    if (typeof x === "string") {
        if (ONE_WORD.test(x)) out.push(x);
    } else if (Array.isArray(x)) {
        for (const y of x) words(y, out);
    } else if (x && typeof x === "object") {
        for (const y of Object.values(x)) words(y, out);
    }
    return out;
}

// The parts of the forms of a Serbian adjective and verb that are forms of the word itself: not
// the aspect and the like, nor the phrases of the negation.
const ADJ_PARTS = ["short", "long", "sg", "accLiving", "pl", "comp", "sup", "adverb", "adverbComp"];
const VERB_PARTS = ["pres", "lp", "fut", "imp", "adv", "aor"];

// The forms made for a card, as written: forms holds forms.json (Serbian); table(w), if given,
// those of a card from a table of forms (the Russian of ru-forms.tsv by headword and part of
// speech at the build, the forms of the same headword in the deck the app carries for a deck of
// one's own).
export function generated(w, target, forms, table) {
    const out = [];
    if (target === "sr" && forms) {
        const a = forms.adjectives && adjForms(w, forms.adjectives);
        if (a) for (const k of ADJ_PARTS) words(a[k], out);
        const v = forms.verbs && verbForms(w, forms.verbs);
        if (v) for (const k of VERB_PARTS) words(v[k], out);
    }
    if (table) for (const f of table(w) ?? []) out.push(f);
    return out;
}

// The table of ru-forms.tsv as table(w) takes it: the forms of a headword and part of speech.
export function readTable(text, target) {
    const by = new Map();
    for (const line of text.split("\n")) {
        if (!line || line.startsWith("#")) continue;
        const [word, pos, forms] = line.split("\t");
        by.set(fold(word, target) + "\t" + pos, forms.split(" "));
    }
    return w => by.get(fold(w.cyr, target) + "\t" + w.pos) ?? null;
}

// The forms of a card folded, without its headword, in order. heads: the headwords of the cards of
// the deck that a tap may open, folded.
export function cardForms(w, target, forms, table, heads) {
    const h = fold(w.cyr, target);
    const out = formsOf(w, target, forms?.nouns ?? null);
    for (const f of generated(w, target, forms, table)) {
        const k = fold(f, target);
        if (k && k !== h && !heads.has(k)) out.add(k);
    }
    return [...out].sort();
}

// The index of a deck: { deck, target, cards: [{ key, head, forms }] } in the order the cards are
// offered in.
export function build(deck, cards, forms, table) {
    const target = deck.target;
    const open = cards.filter(opens).sort(byRank);
    const heads = new Set(open.map(w => fold(w.cyr, target)));
    return {
        deck: deck.id,
        target,
        cards: open.map(w => ({ key: w.key, head: fold(w.cyr, target), forms: cardForms(w, target, forms, table, heads) })),
    };
}

// The length of the start two folded words share, in UTF-16 units.
function shared(a, b) {
    let n = 0;
    while (n < a.length && n < b.length && a[n] === b[n]) n++;
    return n;
}

function lineOf(c, target) {
    const head = c.head === fold(c.key, target) ? "" : c.head;
    const forms = c.forms.map(f => {
        const n = shared(c.head, f);
        return n + f.slice(n);
    });
    return `${c.key}\t${head}\t${forms.join(",")}`;
}

function cardOf(line, target) {
    const [key, h, list] = line.split("\t");
    const head = h || fold(key, target);
    const forms = list ? list.split(",").map(e => {
        const m = /^(\d+)(.*)$/s.exec(e);
        return head.slice(0, Number(m[1])) + m[2];
    }) : [];
    return { key, head, forms };
}

// How the index of a deck differs from the first one's, as the lines of its part of the file.
function delta(base, ix) {
    const target = ix.target;
    const inBase = new Map(base.cards.map(c => [c.key, c]));
    const inIx = new Set(ix.cards.map(c => c.key));
    const kept = base.cards.filter(c => inIx.has(c.key)).map(c => c.key).join("\n");
    if (ix.cards.filter(c => inBase.has(c.key)).map(c => c.key).join("\n") !== kept) {
        throw new Error(`the cards of ${ix.deck} are in another order than those of ${base.deck}`);
    }
    const out = [];
    for (const c of base.cards) if (!inIx.has(c.key)) out.push("-" + c.key);
    ix.cards.forEach((c, i) => {
        const b = inBase.get(c.key);
        if (!b) out.push("+" + (i ? ix.cards[i - 1].key : "") + "\t" + lineOf(c, target));
        else if (lineOf(b, target) !== lineOf(c, target)) out.push("=" + lineOf(c, target));
    });
    return out;
}

// The file of the indexes of decks that teach the same language, the first one whole.
export function writeAll(ixs) {
    const [base] = ixs;
    const lines = [`${HEADER} ${VERSION} ${base.target} ${base.deck}`];
    for (const c of base.cards) {
        if (c.key.startsWith("@")) throw new Error("a key starts with @: " + c.key);
        lines.push(lineOf(c, base.target));
    }
    for (const ix of ixs.slice(1)) {
        if (ix.target !== base.target) throw new Error(`${ix.deck} teaches another language than ${base.deck}`);
        lines.push("@" + ix.deck, ...delta(base, ix));
    }
    return lines.join("\n") + "\n";
}

// The file of the index of one deck.
export const write = ix => writeAll([ix]);

// The index of deck from the file, null for a file of another version or language, or without
// that deck.
export function read(text, deck) {
    const lines = text.split("\n");
    const head = lines[0].split(" ");
    if (head.length !== 4 || head[0] !== HEADER || head[1] !== String(VERSION) || head[2] !== deck.target) return null;
    let i = 1;
    const cards = [];
    for (; i < lines.length && !lines[i].startsWith("@"); i++) if (lines[i]) cards.push(cardOf(lines[i], deck.target));
    if (head[3] !== deck.id) {
        while (i < lines.length && lines[i] !== "@" + deck.id) i++;
        if (i === lines.length) return null;
        for (i++; i < lines.length && !lines[i].startsWith("@"); i++) {
            const l = lines[i];
            if (!l) continue;
            if (l[0] === "-") {
                cards.splice(cards.findIndex(c => c.key === l.slice(1)), 1);
            } else if (l[0] === "=") {
                const c = cardOf(l.slice(1), deck.target);
                cards[cards.findIndex(x => x.key === c.key)] = c;
            } else {
                const tab = l.indexOf("\t"), after = l.slice(1, tab);
                cards.splice(after ? cards.findIndex(c => c.key === after) + 1 : 0, 0, cardOf(l.slice(tab + 1), deck.target));
            }
        }
    }
    return { deck: deck.id, target: deck.target, cards };
}

// The cards by form folded, headwords too: the places of the cards in ix.cards, in order.
export function lookup(ix) {
    const by = new Map();
    const put = (k, i) => {
        const l = by.get(k);
        if (!l) by.set(k, [i]);
        else if (l[l.length - 1] !== i) l.push(i);
    };
    ix.cards.forEach((c, i) => {
        put(c.head, i);
        for (const f of c.forms) put(f, i);
    });
    return by;
}

// The forms of the cards whose headword is the folded k, homonyms together, folded.
export function forms(ix, by, k) {
    const out = new Set();
    for (const i of by.get(k) ?? []) if (ix.cards[i].head === k) for (const f of ix.cards[i].forms) out.add(f);
    return [...out];
}

// The cards each of the words opens, as Lemmas.resolve gives them: by the word folded
// (Lemmas.lookupKey), in the order they are offered in, the cards it is the headword of if any,
// else those it is a form of; a word of the card self opens none.
export function resolve(ix, by, words, self = "") {
    const out = new Map();
    for (const s of words) {
        const k = fold(s, ix.target);
        if (!k || out.has(k)) continue;
        const found = by.get(k);
        if (!found) continue;
        const all = [...new Set(found)].sort((a, b) => a - b);
        if (all.some(i => ix.cards[i].key === self)) continue;
        const heads = all.filter(i => ix.cards[i].head === k);
        out.set(k, (heads.length ? heads : all).map(i => ix.cards[i].key));
    }
    return out;
}
