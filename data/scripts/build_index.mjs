// The word index of each deck the app carries (web/v217/word-index.js), from its cards, forms.json
// and, for a deck that teaches Russian, data/ru-forms.tsv (build_ru_forms.py): a file for the
// decks that teach the same language, assets/index-<language>.txt, the first deck of decks.json
// whole and how the others differ from it. Run after the decks change.
// Usage: node data/scripts/build_index.mjs [--check]
// --check: exit 1 if an index is not what it would write.

import { readFileSync, writeFileSync, existsSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

// The labels in data.js are translated, which reaches the settings in the browser storage.
globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const ASSETS = resolve(ROOT, "app/app/src/main/assets");
const X = await import("../../web/v217/word-index.js");
const { parse } = await import("../../web/v217/repo.js");

const read = path => readFileSync(path, "utf-8");
const decks = JSON.parse(read(resolve(ASSETS, "decks.json")));
const forms = JSON.parse(read(resolve(ASSETS, "forms.json")));
const ru = read(resolve(ROOT, "data/ru-forms.tsv"));
const check = process.argv.includes("--check");

const byTarget = new Map();
for (const d of decks) {
    const cards = JSON.parse(read(resolve(ASSETS, d.words))).map(w => parse(w, d));
    const table = d.target === "ru" ? X.readTable(ru, "ru") : null;
    const ix = X.build(d, cards, d.target === "sr" ? forms : null, table);
    byTarget.set(d.target, [...(byTarget.get(d.target) ?? []), ix]);
}

let stale = 0;
for (const [target, ixs] of byTarget) {
    const text = X.writeAll(ixs);
    // Each deck reads its index back from the file as it was made.
    for (const ix of ixs) {
        const back = X.read(text, { id: ix.deck, target });
        if (JSON.stringify(back) !== JSON.stringify(ix)) throw new Error(`the index of ${ix.deck} reads back otherwise`);
    }
    const out = resolve(ASSETS, `index-${target}.txt`);
    if (check) {
        if (!existsSync(out) || read(out) !== text) {
            console.error(`${out} is not what build_index.mjs makes: run it`);
            stale++;
        }
    } else {
        writeFileSync(out, text);
        console.log(`${out}: ${Buffer.byteLength(text)} bytes`);
    }
}
if (stale) process.exit(1);
