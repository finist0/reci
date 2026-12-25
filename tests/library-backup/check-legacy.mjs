import {readFileSync} from "node:fs";
import {resolve} from "node:path";
import {pathToFileURL} from "node:url";
import assert from "node:assert/strict";
const base = Date;
globalThis.Date = class extends base { constructor(...args) { super(...(args.length ? args : [1700000000000])); } };
const disk = new Map();
globalThis.localStorage = {getItem:k => disk.get(k) ?? null,setItem:(k,v) => disk.set(k,v),removeItem:k => disk.delete(k)};
const old = await import(pathToFileURL(resolve(process.argv[2])));
const now = await import(pathToFileURL(resolve("web/v224/store.js")));
const full = readFileSync("tests/library-backup/sample.recibackup");
for (const name of ["progress-sample.json","progress-schedule.json","progress-schedule-broken.json"]) {
    const sample = JSON.parse(readFileSync("tests/"+name));
    old.importData(sample);
    now.importData(sample);
    const was = old.exportData(), is = structuredClone(now.exportData());
    // Settings added since that release are not in its export.
    for (const key of Object.keys(is.prefs)) if (!(key in was.prefs)) delete is.prefs[key];
    // That release copies a field of a record it does not know, a broken day too, which is dropped now.
    for (const [key,p] of Object.entries(was.progress)) if (!("learnedAt" in is.progress[key])) delete p.learnedAt;
    assert.equal(JSON.stringify(was),JSON.stringify(is),name);
}
const fixture = JSON.parse(readFileSync("tests/library-backup/compatible.json"));
now.importData(fixture);
const projection = now.scopedBackup("sr-ru");
assert.equal(old.importData(projection),1);
assert.equal(old.getProgress("stari").fav,true);
const before = JSON.stringify(old.exportData());
assert.throws(() => old.importData(full.toString("utf8")),/not a progress file/);
assert.equal(before,JSON.stringify(old.exportData()));
console.log("Released reader matched all three compatible progress exports and restored the scoped projection; ZIP refusal preserved state.");
