// The languages a deck may be in: their names and the search in the menus of "My decks".

import { NAMES } from "./language-names.js";
import { textToLatin, toLatin } from "./data.js";

const COLUMNS = ["ru", "en", "sr"];
let table = null;
const rows = () => table ??= new Map(NAMES.trim().split("\n").map(line => line.split("|")).map(([tag, ...names]) => [tag, names]));

// The name of a language in a language of the interface or in itself. The browser may have a name
// for a tag with a country or a script; one unknown to it stays as it is.
export function nameOf(tag, locale) {
    const [base, script] = locale.split("-"), at = COLUMNS.indexOf(base), names = rows().get(tag);
    const name = at >= 0 ? names?.[at] || names?.[1] : base === tag ? names?.[3] : "";
    if (name) return script === "Latn" ? textToLatin(name) : name;
    try { return new Intl.DisplayNames([locale], { type: "language" }).of(tag) ?? tag; } catch { return tag; }
}

// [tag, name] of each, by the names.
export function languageNames(locale) {
    const { compare } = new Intl.Collator(locale);
    return [...rows().keys()].map(tag => [tag, nameOf(tag, locale)]).sort((a, b) => compare(a[1], b[1]));
}

// The tags of the entries [tag, name] that a query finds by the name, by the language's own name or
// by the code: first the code itself, then the names that start with it. Marks over letters do not
// count, and with the interface in Serbian neither does its script.
export function findLanguages(entries, query, locale) {
    const serbian = locale.startsWith("sr");
    const key = s => (serbian ? toLatin(s) : s).normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();
    const wanted = key(query.trim());
    const rank = ([tag, name]) => {
        const names = [name, rows().get(tag)?.[3] ?? ""].map(key), code = tag.toLowerCase();
        if (code === wanted) return 0;
        if (names.some(n => n.startsWith(wanted))) return 1;
        return names.some(n => n.includes(wanted)) || code.startsWith(wanted) ? 2 : 3;
    };
    const ranks = entries.map(entry => [entry[0], rank(entry)]);
    return [0, 1, 2].flatMap(at => ranks.filter(r => r[1] === at).map(r => r[0]));
}
