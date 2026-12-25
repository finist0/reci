import test from "node:test";
import assert from "node:assert/strict";
import {execFileSync} from "node:child_process";
import {readFileSync} from "node:fs";
import {fileURLToPath} from "node:url";

const notes = 1000, heap = 48;

// A made-up dictionary export shaped like a Wiktionary page, about 50 KB, made
// mostly of usage examples that stay in the cleaned card.
function back(i) {
    let s = `<html><body><pre style="x"><b>wobble ${i}</b>\n\nnoun\n    <b>a small drum</b>\n    тамбур\n<u>vrel${i}</u> <b>wobble</b></pre><hr />` +
        `<div class="mw-parser-output"><h3>Noun</h3><p><b>vrel${i}</b> (Cyrillic spelling врел)</p>` +
        `<ol><li>a small drum<dl><dd>Vrel zvoni. ― The drum rings.</dd></dl></li></ol></div><hr /><ol>`;
    for (let k = 0; k < 250; k++) s += `<li>*Vrel* ${i}.${k} stoji na stolu pored prozora dok pada kisa i duva vetar preko polja i reke. ` +
        `(The drum ${i}.${k} stands on the table by the window while rain falls and wind blows over the field.)</li>`;
    return s + `</ol>`;
}

async function child() {
    const asset = path => readFileSync(new URL(path,import.meta.url));
    const sqlite = {wasmBinary:asset("../v225/vendor/anki/sql-wasm-browser.wasm")};
    const {default: init} = await import("../v225/vendor/anki/sql-wasm.mjs");
    const {zipSync} = await import("../v225/vendor/anki/fflate.mjs");
    const {describe,review} = await import("../v225/import-worker.js");
    const db = new (await init(sqlite)).Database();
    db.run("CREATE TABLE col (id INTEGER PRIMARY KEY, ver INTEGER, decks TEXT, models TEXT)");
    db.run("CREATE TABLE notes (id INTEGER PRIMARY KEY, guid TEXT, mid INTEGER, flds TEXT)");
    db.run("CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER, did INTEGER, odid INTEGER)");
    db.run(`INSERT INTO col VALUES(1,11,'{"1":{"name":"Synthetic"}}','{"7":{"name":"Basic","type":0,"flds":[{"name":"Front","ord":0},{"name":"Back","ord":1}]}}')`);
    db.run("BEGIN");
    for (let i = 1; i <= notes; i++) {
        db.run("INSERT INTO notes VALUES(?,?,7,?)",[i,"guid" + i,`vrel${i}\x1f${back(i)}`]);
        db.run("INSERT INTO cards VALUES(?,?,1,0)",[i,i]);
    }
    db.run("COMMIT");
    const deck = zipSync({"collection.anki2": db.export()});
    db.close();
    const {types,sections} = await describe(new Blob([deck]),"synthetic.apkg",{sqlite});
    const profiles = JSON.parse(asset("../../app/app/src/main/assets/anki-languages.json"));
    const reviewed = review({[types[0].id]:types[0].mapping},sections.map(([id]) => id),profiles);
    assert.equal(reviewed.count,notes);
    let first, count = 0;
    reviewed.replay(card => { first ??= card; count++; });
    assert.equal(count,notes);
    assert.equal(first.meaning.split("\n")[0],"wobble 1");
    assert.equal(first.example.split("\n").length,251);
}

if (process.env.RECI_ANKI_MEMORY) await child();
else test("a deck larger than the heap imports because the reader keeps one note at a time",() => {
    // The raw fields alone take more than this heap, and so do the cleaned cards.
    execFileSync(process.execPath,[`--max-old-space-size=${heap}`,fileURLToPath(import.meta.url)],
        {env:{...process.env,RECI_ANKI_MEMORY:"1"},stdio:"inherit"});
});
