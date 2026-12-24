import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {resolve} from "node:path";
import {readLibrary} from "../../web/v220/anki/library-backup.js";

import * as Decks from "../../web/v220/decks.js";
const storage = new Map();
globalThis.localStorage = {getItem:k => storage.get(k) ?? null,setItem:(k,v) => storage.set(k,v)};
Decks.init(JSON.parse(readFileSync(new URL("../../app/app/src/main/assets/decks.json",import.meta.url))),{},[]);
const original = await readLibrary(readFileSync(new URL("web-producer.recibackup",import.meta.url)));
for (const producer of ["android","iphone"]) {
    const bytes = readFileSync(resolve(process.env.RECI_BACKUP_EXCHANGE,producer+".recibackup"));
    const {data,scopes} = await readLibrary(bytes);
    for (const [tag,scope] of original.scopes) {
        for (const [key,value] of Object.entries(scope.prefs))
            assert.deepEqual(scopes.get(tag)?.prefs[key],value,producer+" "+tag+" "+key);
    }
    assert.equal(data.cards.length,3);
    assert.deepEqual(data.progress.map(([id,p]) => [id,p.fav]).sort(),[["I:0",true],["I:other",false]]);
    assert.equal(data.cards.find(([id]) => id === "I:0")[1].fields[0],data.cards.find(([id]) => id === "I:other")[1].fields[0]);
    for (const [,card] of data.cards) assert.equal(card.source,"t:"+JSON.stringify(card.fields));
}
