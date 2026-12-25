// Writes the names of the languages a deck may be in (language-names.js of the web version), from
// the Unicode CLDR data of Node. A browser may have few of them: Chrome keeps the names of the
// languages of its own settings only.
// Usage: node data/scripts/build_language_names.mjs web/vNNN/language-names.js   (Node with full ICU)

import { writeFileSync } from "node:fs";

const LETTERS = [..."abcdefghijklmnopqrstuvwxyz"];
const two = LETTERS.flatMap(a => LETTERS.map(b => a + b));
// No languages: several ones, one not known, no words at all, drawings.
const NONE = ["mul", "und", "mis", "zxx", "zbl"];
// Second codes of Akan and Bhojpuri.
const TWINS = ["tw", "bh"];

const [ru, en, sr] = ["ru", "en", "sr-Cyrl"].map(l => new Intl.DisplayNames([l], { type: "language", fallback: "none" }));
const own = tag => {
    if (!Intl.DisplayNames.supportedLocalesOf([tag]).length) return "";
    const names = new Intl.DisplayNames([tag], { type: "language", fallback: "none" });
    return names.resolvedOptions().locale.split("-")[0] === tag ? names.of(tag) ?? "" : "";
};
const rows = [];
for (const tag of [...two, ...two.flatMap(a => LETTERS.map(b => a + b))]) {
    // A code that only stands for another one is left out.
    if (NONE.includes(tag) || TWINS.includes(tag) || !en.of(tag) || Intl.getCanonicalLocales(tag)[0] !== tag) continue;
    rows.push([tag, ...[ru.of(tag), en.of(tag), sr.of(tag), own(tag)].map(name => name ?? "")].join("|"));
}
writeFileSync(process.argv[2], `// Built by data/scripts/build_language_names.mjs from Unicode CLDR.
// The code of a language, its names in Russian, English and Serbian and its own name for itself;
// empty where there is none.
export const NAMES = \`
${rows.join("\n")}
\`;
`);
