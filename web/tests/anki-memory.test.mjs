import test from "node:test";
import assert from "node:assert/strict";
import {execFileSync} from "node:child_process";
import {readFileSync} from "node:fs";
import {fileURLToPath} from "node:url";

const notes = 1500, heap = 48;

// A made-up dictionary export shaped like a Wiktionary page, about 30 KB.
function back(i) {
    let s = `<html><body><pre style="x"><b>wobble ${i}</b>\n\nnoun\n    <b>a small drum</b>\n    тамбур\n<u>vrel${i}</u> <b>wobble</b></pre><hr />` +
        `<div class="mw-parser-output"><h3>Noun</h3><p><b>vrel${i}</b> (Cyrillic spelling врел)</p>` +
        `<ol><li>a small drum<dl><dd>Vrel zvoni. ― The drum rings.</dd></dl></li></ol>`;
    while (s.length < 30000) s += `<p>filler ${i} about nothing in particular &amp; more</p>\n\n`;
    return s + `</div><hr /><ol><li>*Vrel* je mali. (The drum is small.)</li></ol>`;
}

async function child() {
    const asset = path => readFileSync(new URL(path,import.meta.url));
    const sqlite = {wasmBinary:asset("../v216/vendor/anki/sql-wasm-browser.wasm")};
    const {default: init} = await import("../v216/vendor/anki/sql-wasm.mjs");
    const {zipSync} = await import("../v216/vendor/anki/fflate.mjs");
    const {describe,review} = await import("../v216/import-worker.js");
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
    const {preview} = review({[types[0].id]:types[0].mapping},sections.map(([id]) => id),profiles);
    assert.equal(preview.cards.length,notes);
    assert.equal(preview.cards[0].meaning.split("\n")[0],"wobble 1");
}

if (process.env.RECI_ANKI_MEMORY) await child();
else test("a deck larger than the heap imports because the reader keeps one note at a time",() => {
    // The raw fields alone take more than this heap; held as a list they run out of it.
    execFileSync(process.execPath,[`--max-old-space-size=${heap}`,fileURLToPath(import.meta.url)],
        {env:{...process.env,RECI_ANKI_MEMORY:"1"},stdio:"inherit"});
});
