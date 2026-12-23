// Word lists to learn for a lesson: the words of a pasted text or of the favourites, translated
// from the dictionary of the pair where it has them, saved as a private deck of the library.
// Ported to data/SchoolList.kt and ReciCore/SchoolList.swift; tests/school-lists.json checks all three.
import { fold } from "./search.js";

const LIST_MARK = /^(?:\d+[.)]|[-–—•*])\s+/;
const PAIR_MARK = /\t| [-–—] /;

const squeeze = text => text.trim().split(/\s+/).filter(Boolean).join(" ");
const parts = (text, by) => text.split(by).map(squeeze).filter(Boolean);

// The entries of a pasted text, each {word, meanings}: meanings are the translation typed after a
// dash or a tab on the word's line, else empty. Repeats by the search key keep the first.
export function splitWords(text, lang) {
    const seen = new Set(), out = [];
    const add = (word, meanings) => {
        const key = fold(word, lang);
        if (!key || seen.has(key)) return;
        seen.add(key);
        out.push({word, meanings});
    };
    for (const raw of text.split(/\r\n|[\r\n]/)) {
        const line = raw.trim().replace(LIST_MARK, "");
        const pair = PAIR_MARK.exec(line);
        if (pair) add(squeeze(line.slice(0, pair.index)), parts(line.slice(pair.index + pair[0].length), /[,;]/));
        else for (const part of line.split(/[,;]/)) add(squeeze(part), []);
    }
    return out;
}

// The built-in cards of a pair by the search key of their headword, the first in dictionary order
// for a headword several cards share. Comparisons, notes and private cards are not words to look up.
export function dictionaryIndex(words, lang) {
    const index = new Map();
    for (const w of words) {
        if (w.family || w.alternateTranslation || w.pos === "compare" || w.pos === "note") continue;
        const key = fold(w.cyr, lang);
        if (key && !index.has(key)) index.set(key, w);
    }
    return index;
}

const ownRow = (w, origin) => ({word:w.cyr, meanings:w.meanings.slice(0, 3), example:w.examples[0]?.text ?? "",
    exampleTr:w.examples[0]?.tr ?? "", note:"", origin});

// A row of the draft: {word, meanings, example, exampleTr, note, origin}, where origin is "deck"
// for a card of our dictionary, "own" for a translation typed by the user, "private" for a private
// card of the pair, "" for a word still without a translation.
export function rowsOf(entries, index, lang) {
    return entries.map(({word, meanings}) => {
        const w = index.get(fold(word, lang));
        if (!w) return {word, meanings, example:"", exampleTr:"", note:"", origin:meanings.length ? "own" : ""};
        return meanings.length ? {...ownRow(w, "own"), meanings} : ownRow(w, "deck");
    });
}

// The starred cards of the deck as rows: {rows, skipped}, skipped the comparisons and notes, and
// the cards of another pair whose headword this pair lacks.
export function favouriteRows(favourites, index, pair, lang) {
    const rows = [];
    let skipped = 0;
    for (const w of favourites) {
        if (w.pos === "compare" || w.pos === "note") skipped++;
        else if (w.family) {
            if (w.learned === pair.learned && w.translation === pair.translation) rows.push(ownRow(w, "private"));
            else skipped++;
        } else {
            const own = w.alternateTranslation ? index.get(fold(w.cyr, lang)) : w;
            if (own) rows.push(ownRow(own, "deck"));
            else skipped++;
        }
    }
    return {rows, skipped};
}

// Rows added to a draft: a word already in it stays as it is.
export function merge(draft, rows, lang) {
    const keys = new Set(draft.map(r => fold(r.word, lang)));
    return draft.concat(rows.filter(r => {
        const key = fold(r.word, lang);
        if (keys.has(key)) return false;
        keys.add(key);
        return true;
    }));
}

// A translation typed into a row of the draft, which shows its senses parted by semicolons.
export function retyped(row, text) {
    const meanings = parts(text, ";");
    return {...row, meanings, origin:meanings.length ? "own" : ""};
}

export const needsTranslation = rows => rows.filter(r => !r.meanings.length).length;

// The draft as the preview the library publishes: one section named as the list, each row a card
// of its own GUID, so that a corrected row keeps its star and progress.
export function previewOf(rows, name, guid = () => crypto.randomUUID()) {
    return {cards:rows.map(r => ({guid:guid(), word:r.word, meaning:r.meanings.join("; "), example:r.example,
        exampleTranslation:r.exampleTr, note:r.note, sections:[{id:"list", name}]}))};
}

// The rows of a private deck studied in columns and in the exercises: {key, word, meanings,
// example, exampleTr}, in the deck's order.
export const columnRows = (family, senses) => family.cards.map(c => ({key:c.id, word:c.fields[0], meanings:senses(c.fields[1]),
    example:c.fields[2], exampleTr:c.fields[3]}));

// The card a long press opens for a row: the dictionary's card of the headword, else the row's own.
export const cardKey = (row, index, lang) => index.get(fold(row.word, lang))?.key ?? row.key;

// The row order shuffled (Fisher-Yates); random gives a number in [0, 1).
export function shuffled(order, random = Math.random) {
    const out = [...order];
    for (let i = out.length - 1; i > 0; i--) {
        const j = Math.floor(random() * (i + 1));
        [out[i], out[j]] = [out[j], out[i]];
    }
    return out;
}
