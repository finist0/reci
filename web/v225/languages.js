// The languages a deck may be in, by their names.

import { NAMES } from "./language-names.js";
import { textToLatin } from "./data.js";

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
