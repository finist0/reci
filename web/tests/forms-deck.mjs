// The line tests/forms-deck.json keeps for a paradigm; FormsTest.kt and ReciCore's FormsTests make
// the same. Run as a script, it writes the file from what web/js/forms.js gives every noun of the
// Serbian deck; do so after a change of the rules or of assets/forms.json and read the diff:
//   node web/tests/forms-deck.mjs

import { readFileSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

globalThis.localStorage ??= { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document ??= { addEventListener() {}, visibilityState: "visible" };

const { nounForms, CASES } = await import("../js/forms.js");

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

if (process.argv[1] === fileURLToPath(import.meta.url)) {
    const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
    const read = path => JSON.parse(readFileSync(resolve(ROOT, path), "utf-8"));
    const data = read("app/app/src/main/assets/forms.json").nouns;
    const nouns = read("app/app/src/main/assets/words.json").filter(w => w.pos === "noun");
    const comment = "The forms of every noun of the Serbian deck, by key: gender | a for a living being | I for "
        + "an irregular word, with its special cell | C for a collective plural | the singular and the plural in the cases nom gen dat acc voc ins loc, variants "
        + "joined by /, - for a form or a number the noun lacks | нов in the nominative of each number | 1, "
        + "2-4 and 5 of it, (двојица) where men are counted so. null: no table. Written by "
        + "web/tests/forms-deck.mjs.";
    const lines = nouns.map(w => `  ${JSON.stringify(w.key)}: ${JSON.stringify(deckLine(nounForms(w, data)))}`);
    writeFileSync(resolve(ROOT, "tests/forms-deck.json"), `{\n "comment": ${JSON.stringify(comment)},\n "nouns": {\n${lines.join(",\n")}\n }\n}\n`);
}
