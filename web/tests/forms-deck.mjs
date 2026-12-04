// The line tests/forms-deck.json keeps for a paradigm of a noun or the forms of an adjective;
// FormsTest.kt and ReciCore's FormsTests make the same. Run as a script, it writes the file from
// what web/js/forms.js gives every noun and adjective of the Serbian deck; do so after a change of
// the rules or of assets/forms.json and read the diff:
//   node web/tests/forms-deck.mjs

import { readFileSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

globalThis.localStorage ??= { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document ??= { addEventListener() {}, visibilityState: "visible" };

const { nounForms, adjForms, CASES } = await import("../js/forms.js");

const row = r => CASES.map(c => r[c].join("/") || "-").join(" ");

export function deckLine(p) {
    if (!p) return null;
    const count = p.count && [p.count.one, p.count.few, p.count.many].join(" ") + (p.count.collective ? " (двојица)" : "");
    return [
        p.gender, p.animate ? "a" : "-", p.irregular ? "I" + (p.special ? " " + p.special : "") : "-", p.pluralCollective ? "C" : "-",
        p.sg ? row(p.sg) : "-", p.pl ? row(p.pl) : "-",
        p.sgAdj?.nom[0] ?? "-", p.plAdj?.nom[0] ?? "-", count || "-",
    ].join(" | ");
}

const list = a => a?.join("/") ?? "-";

export function adjLine(a) {
    if (!a) return null;
    return [
        a.short ?? "-", a.long ?? "-", a.possessive ? "P" : "-", row(a.sg.m), row(a.sg.n), row(a.sg.f), list(a.accLiving),
        row(a.pl.m), row(a.pl.n), row(a.pl.f), list(a.comp), list(a.sup), list(a.adverb), list(a.adverbComp),
    ].join(" | ");
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
    const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
    const read = path => JSON.parse(readFileSync(resolve(ROOT, path), "utf-8"));
    const forms = read("app/app/src/main/assets/forms.json");
    const data = forms.nouns;
    const words = read("app/app/src/main/assets/words.json");
    const nouns = words.filter(w => w.pos === "noun");
    const adjectives = words.filter(w => w.pos === "adj");
    const comment = "The forms of every noun of the Serbian deck, by key: gender | a for a living being | I for "
        + "an irregular word, with its special cell | C for a collective plural | the singular and the plural in the cases nom gen dat acc voc ins loc, variants "
        + "joined by /, - for a form or a number the noun lacks | нов in the nominative of each number | 1, "
        + "2-4 and 5 of it, (двојица) where men are counted so. And of every adjective: the indefinite | the "
        + "definite nom. sg. m. | P for a possessive | the singular m., n., f. in the cases nom gen dat acc voc ins loc "
        + "(acc. m. of a lifeless noun) | acc. sg. m. of a living being | the plural m., n., f. | comparative | "
        + "superlative | adverb | its comparative; - for what it lacks. null: no table. Written by "
        + "web/tests/forms-deck.mjs.";
    const lines = nouns.map(w => `  ${JSON.stringify(w.key)}: ${JSON.stringify(deckLine(nounForms(w, data)))}`);
    const adj = adjectives.map(w => `  ${JSON.stringify(w.key)}: ${JSON.stringify(adjLine(adjForms(w, forms.adjectives)))}`);
    writeFileSync(resolve(ROOT, "tests/forms-deck.json"), `{\n "comment": ${JSON.stringify(comment)},\n "nouns": {\n${lines.join(",\n")}\n },\n`
        + ` "adjectives": {\n${adj.join(",\n")}\n }\n}\n`);
}
