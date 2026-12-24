import { plainText } from "./anki/anki-markup.js";
import { umlautPlural } from "./anki/anki-text.js";

// Identity is scoped to one family. Repeated GUIDs can carry separate memberships.
// A named HTML reference can decode to two Unicode scalars.
export const maxCleanFieldBytes = 2 * 65536;
// The roles of the fields of a note, in the order fieldsOf keeps them.
export { roleLabels } from "./anki/anki-text.js";
export const fieldsOf = c => [c.word,c.meaning,c.example ?? "",c.exampleTranslation ?? "",c.note ?? ""];
export const identity = c => c.guid != null ? "g:" + c.guid : c.noteId != null ? "n:" + c.noteId : "t:" + JSON.stringify(fieldsOf(c));
// A 64-bit hash, so that the comparison of a large deck keeps no cleaned text
// per card.
function hash(text) {
    let a = 0xdeadbeef, b = 0x41c6ce57;
    for (let i = 0; i < text.length; i++) {
        const c = text.charCodeAt(i);
        a = Math.imul(a ^ c, 2654435761);
        b = Math.imul(b ^ c, 1597334677);
    }
    a = Math.imul(a ^ (a >>> 16), 2246822507) ^ Math.imul(b ^ (b >>> 13), 3266489909);
    b = Math.imul(b ^ (b >>> 16), 2246822507) ^ Math.imul(a ^ (a >>> 13), 3266489909);
    return (b >>> 0).toString(36) + "." + (a >>> 0).toString(36);
}

// Compares converted cards one at a time with the family they update. mapping
// gives the field names of a type no later than its first card.
export class Comparison {
    #family; #prior; #section; #mapping;
    #seen = new Map(); #sides = new Map(); #weak = new Set(); #types = new Set(); #kept = new Set();
    #direction = "same";
    constructor(family, mapping) {
        this.#family = family;
        this.#mapping = mapping;
        this.#prior = new Map(family?.cards.map(c => [c.source,c]));
        this.#section = new Map(family?.sections.map(s => [s.id,s.source]));
    }
    add(c) {
        const family = this.#family, key = identity(c), fields = fieldsOf(c), old = this.#prior.get(key), type = c.notetypeId;
        const names = family?.mapping && Object.hasOwn(family.mapping,type) ? family.mapping[type].slice(0,2) : null;
        const next = this.#mapping[type].slice(0,2);
        const ambiguous = !names || names[0] === names[1] || names.some((n,i) => !n || /^\d+$/.test(n) || n !== next[i]);
        this.#types.add(type);
        if (names && !family.legacy && names[0] !== names[1] && names.every((n,i) => n && n === next[i])) this.#kept.add(type);
        if (ambiguous && (names || !family?.mapping || family.legacy)) this.#weak.add(type);
        if (names && names[0] !== names[1] && names[0] === next[1] && names[1] === next[0]) this.#direction = "reversed";
        if (old) {
            // An earlier version stored some texts otherwise: without their formatting, a table
            // without its dots or a plural with the quote of its deck. One equal side is enough to see
            // that the sides were not exchanged.
            // An author may write a card anew: the cards that keep a side outvote those.
            const [word,b] = old.fields.map(plainText), a = umlautPlural(word), meaning = plainText(c.meaning);
            if (a !== b && a === umlautPlural(meaning) && b === c.word) this.#direction = "reversed";
            else {
                if (!this.#sides.has(type)) this.#sides.set(type,{kept:0,lost:0,words:0});
                const sides = this.#sides.get(type);
                if (a !== c.word && b !== meaning) { if (ambiguous) sides.lost++; }
                else if (a !== b) sides.kept++;
                // Under another name, or a mere number, the word may be that of another language:
                // the cards tell.
                if (a !== b && (names?.[0] !== next[0] || !next[0] || /^\d+$/.test(next[0]))) sides.words += a === c.word ? 1 : -1;
            }
        }
        // A text card's identity is its whole text.
        const id = key.startsWith("t:") ? hash(key) : key, signature = hash(JSON.stringify(fields));
        if (!this.#seen.has(id)) this.#seen.set(id,{old,signature,sections:new Map()});
        const entry = this.#seen.get(id);
        if (entry.signature !== signature) throw Error("conflictingNotes");
        for (const s of c.sections) entry.sections.set(s.id,s.name);
    }
    // sameLanguages: both columns of the file read as the languages of the family (sameLanguages below).
    result(sameLanguages = false) {
        const family = this.#family, labels = new Map(family?.sections.map(s => [s.source,s.name]));
        let direction = this.#direction, added = 0, changed = 0, unchanged = 0, partial = false;
        for (const {old,signature,sections} of this.#seen.values()) {
            if (!old) { added++; continue; }
            const edges = new Set(old.sections.map(id => this.#section.get(id)));
            if ([...edges].some(id => !sections.has(id))) partial = true;
            if (hash(JSON.stringify(old.fields)) === signature &&
                [...sections].every(([id,name]) => edges.has(id) && labels.get(id) === name)) unchanged++;
            else changed++;
        }
        // New cards alone show nothing of the direction, their languages do. They are read off the
        // whole file, so they speak for its only note type, and under the names it had.
        const vouched = type => sameLanguages && this.#types.size === 1 && this.#kept.has(type) && !this.#sides.has(type);
        if (family && direction === "same" && ([...this.#weak].some(type => !this.#sides.get(type)?.kept && !vouched(type)) ||
            [...this.#sides.values()].some(s => s.lost > s.kept || s.words < 0))) direction = "uncertain";
        const retained = this.#prior.size - changed - unchanged;
        return {added,changed,unchanged,retained,total:this.#seen.size,partial:partial || retained > 0,direction};
    }
}

export function compare(family, preview, mapping, sameLanguages) {
    const comparison = new Comparison(family,mapping);
    for (const c of preview.cards) comparison.add(c);
    return comparison.result(sameLanguages);
}
export const primaryAliases = new Map([["iw","he"],["in","id"],["ji","yi"],["mo","ro"]]);
// Storage keys must survive changes to the host's locale database.
const languageTag = /^(?:(?:[A-Za-z]{2,3}|[A-Za-z]{5,8})(?:-[A-Za-z]{4})?(?:-(?:[A-Za-z]{2}|[0-9]{3}))?(?:-(?:[A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}))*(?:-[0-9A-WY-Za-wy-z](?:-[A-Za-z0-9]{2,8})+)*(?:-[Xx](?:-[A-Za-z0-9]{1,8})+)?|[Xx](?:-[A-Za-z0-9]{1,8})+)$/;
export function storageTag(tag) {
    if (typeof tag !== "string" || tag.length > 255 || !languageTag.test(tag) || tag.trim() !== tag) throw Error("invalidLanguage");
    let extension = false;
    return tag.toLowerCase().split("-").map((part,i) => {
        extension ||= part.length === 1;
        if (!i || extension) return part;
        if (/^[a-z]{4}$/.test(part)) return part[0].toUpperCase()+part.slice(1);
        return part.length === 2 ? part.toUpperCase() : part;
    }).join("-");
}
export function residentIdentity(tag) {
    return storageTag(tag).replace(/^[a-z]+/,primary => primaryAliases.get(primary) ?? primary);
}
export function canonicalTag(tag) {
    const normalized = residentIdentity(tag);
    const variants = new Set(), extensions = new Set();
    let inExtension = false;
    for (const part of normalized.split("-").slice(normalized.startsWith("x-") ? 0 : 1)) {
        if (part === "x") break;
        if (part.length === 1) {
            if (extensions.has(part)) throw Error("invalidLanguage");
            extensions.add(part);
            inExtension = true;
        } else if (!inExtension && (part.length >= 5 || /^\d...$/.test(part))) {
            if (variants.has(part)) throw Error("invalidLanguage");
            variants.add(part);
        }
    }
    return normalized;
}
// guess: what the languages of the two columns read as. A column not recognised vouches for nothing, nor
// do two columns of one language: exchanged, they read the same.
export function sameLanguages(guess,family) {
    const primary = tag => residentIdentity(tag).split("-")[0];
    return primary(family.learned) !== primary(family.translation) && ["learned","translation"].every(role => guess[role].tag && primary(guess[role].tag) === primary(family[role]));
}
export function separate(diff,family,learned,translation) {
    return !!family && (diff.direction !== "same" || diff.partial &&
        (residentIdentity(family.learned) !== canonicalTag(learned.trim()) || residentIdentity(family.translation) !== canonicalTag(translation.trim())));
}
export function impact(family,progress) {
    const states = family.cards.map(c => progress.get(c.id));
    return [states.length,states.filter(p => p?.fav).length,states.filter(p => p && (p.seen || p.phase || p.state)).length];
}

// Twenty showings contain complete article and review cycles.
export const fullClockMax = 2**48-1;
export function clockOffset(n, maximum = fullClockMax, positions = 0) {
    return n <= maximum-1000 ? 0 : Math.floor((n-Math.max(100000,positions+1))/20)*20;
}
