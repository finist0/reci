import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {readLibrary,exportLibrary,scopedBackup} from "../js/anki/library-backup.js";
import {legacyProjection,scopeWrites,importData} from "../js/store.js";

const fixture = name => readFileSync(new URL("../../tests/"+name,import.meta.url));
const storage = new Map();
globalThis.localStorage = {
    getItem:k => storage.get(k) ?? null,
    setItem:(k,v) => storage.set(k,v),
    removeItem:k => storage.delete(k)
};

test("a full backup preserves repeated source GUIDs, memberships and both translation stars",async () => {
    const {data,scopes,route} = await readLibrary(fixture("library-backup/sample.recibackup"));
    assert.deepEqual(route,{learned:"fr",translation:"en",translations:{fr:"ru"}});
    assert.equal(data.families.length,2);
    assert.deepEqual(data.cards.map(([,c]) => [c.source,c.fields[1],c.sections]),[
        ["g:abc","bread",["S:1","S:2"]],["g:abc","хлеб",["S:3"]]
    ]);
    assert.deepEqual(data.progress.map(([id,p]) => [id,p.fav,p.ivl,p.showAt]),[
        ["I:1",true,21,undefined],["I:2",true,undefined,13]
    ]);
    assert.deepEqual(data.selections,[[["fr","en"],["S:1"]],[["fr","ru"],["S:3"]]]);
    const compatible = JSON.parse(fixture("library-backup/compatible.json"));
    assert.deepEqual(scopes.get("sr-ru"),compatible);
    assert.throws(() => JSON.parse(fixture("library-backup/sample.recibackup")));
    assert.equal(importData(compatible),1);
    for (const name of ["cross-family","future","wrong-count"])
        await assert.rejects(readLibrary(fixture("library-backup/"+name+".recibackup")));
    await assert.rejects(readLibrary(fixture("library-backup/compatible.json")));
});

test("scoped JSON carries shipped progress and keeps device settings on the receiving installation",async () => {
    storage.clear();
    storage.set("reci.prefs",JSON.stringify({todayCount:7,lockMode:2,telemetryId:"device",currentKey:"old"}));
    storage.set("ru-sr.reci.progress",'{"ru":{"fav":true}}');
    const file = legacyProjection(JSON.parse(fixture("progress-schedule-broken.json")));
    file.prefs = {cardCount:19,todayCount:88,lockMode:1};
    for (const [k,v] of scopeWrites([["sr-ru",file]])) storage.set(k,v);
    const restored = JSON.parse(storage.get("reci.prefs"));
    assert.ok(restored.backupGeneration);
    delete restored.backupGeneration;
    assert.deepEqual(restored,{todayCount:7,lockMode:2,telemetryId:"device",cardCount:19});
    assert.equal(scopedBackup("ru-sr").progress.ru.fav,true);
    const out = scopedBackup("sr-ru");
    assert.equal(out.prefs.todayCount,undefined);
    assert.equal(out.progress["бити"].ivl,undefined);
    assert.equal(out.progress["бити"].lapses,2);
    assert.equal(importData(out),3);
    globalThis.indexedDB = {databases:async () => []};
    const roundTrip = await readLibrary(await exportLibrary());
    assert.deepEqual(roundTrip.scopes.get("sr-ru").progress,out.progress);
    assert.deepEqual(roundTrip.data.families,[]);
});

// Abort discards the transaction's copies. The storage outside that
// transaction survives between connections as it does on a page restart.
test("the journal recovers old or committed generations at each callback",async () => {
    const {ImportLibrary} = await import("../js/import-library.js");
    const image = await readLibrary(fixture("library-backup/sample.recibackup"));
    for (const stop of ["prepared","library","publishing","reci.progress","reci.prefs","committed"]) {
        storage.clear();
        storage.set("reci.progress",'{"before":{"seen":1}}');
        storage.set("reci.prefs",'{"lockMode":2}');
        const names = ["families","cards","sections","progress","selections","metadata"];
        let disk = Object.fromEntries(names.map(n => [n,new Map()]));
        function connect() {
            const db = Object.create(ImportLibrary.prototype);
            db.transaction = async (_,fn) => {
                const tx = structuredClone(disk);
                const stores = Object.fromEntries(names.map(n => [n,{
                    get(key) {
                        const req = {result:tx[n].get(JSON.stringify(key))};
                        queueMicrotask(() => req.onsuccess());
                        return req;
                    },
                    put:(v,k) => tx[n].set(JSON.stringify(k),v),
                    add:(v,k) => tx[n].set(JSON.stringify(k),v),
                    delete:k => tx[n].delete(JSON.stringify(k)),
                    clear:() => tx[n].clear()
                }]));
                const result = await fn(stores);
                disk = tx;
                return result;
            };
            return db;
        }
        const before = new Map(storage);
        await assert.rejects(connect().publishBackup(image.data,() => scopeWrites(image.scopes),
            p => { if (p === stop) throw Error("interrupted"); }),/interrupted/);
        await connect().recoverBackup();
        await connect().recoverBackup();
        assert.equal(storage.has("reci.libraryRestore"),false,stop);
        if (stop === "committed") {
            assert.equal(disk.cards.size,2);
            assert.ok(JSON.parse(storage.get("reci.progress")).stari.fav);
            assert.equal(JSON.parse(storage.get("reci.prefs")).lockMode,2);
        } else {
            assert.deepEqual(storage,before,stop);
            assert.equal(disk.cards.size,0,stop);
        }
    }
});
