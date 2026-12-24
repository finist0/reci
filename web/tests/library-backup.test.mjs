import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {readLibrary,exportLibrary,scopedBackup,validateScope} from "../v220/anki/library-backup.js";
import {legacyProjection,scopeWrites,importData} from "../v220/store.js";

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
        ["I:1",true,21,0],["I:2",true,undefined,13]
    ]);
    assert.deepEqual(data.selections,[[["fr","en"],["S:1"]],[["fr","ru"],["S:3"]]]);
    const compatible = JSON.parse(fixture("library-backup/compatible.json"));
    assert.deepEqual(scopes.get("sr-ru"),compatible);
    assert.throws(() => JSON.parse(fixture("library-backup/sample.recibackup")));
    assert.equal(importData(compatible),1);
    for (const name of ["cross-family","alias-collision","seed-mismatch","wide-seed-mismatch","primary","duplicate-page","future","wrong-count","bad-language","bad-count","bad-schedule","bad-selection","bad-route","comma-section","case-alias","unsafe-shipped","bad-translation"])
        await assert.rejects(readLibrary(fixture("library-backup/"+name+".recibackup")));
    await assert.rejects(readLibrary(fixture("library-backup/compatible.json")));
});

test("the days words were learned survive a full backup, a file without them opens as before",async () => {
    const S = await import("../v220/store.js");
    globalThis.indexedDB = {databases:async () => []};
    storage.clear();
    storage.set("reci.progress",'{"вода":{"state":3,"phase":3,"ivl":7},"кућа":{"state":3,"phase":3,"ivl":7}}');
    storage.set("reci.learnedAt",'{"вода":1767225200000}');
    const {scopes} = await readLibrary(await exportLibrary());
    assert.equal(scopes.get("sr-ru").progress["вода"].learnedAt,1767225200000);
    storage.clear();
    storage.set("reci.learnedAt",'{"кућа":1}');
    const russian = {app:"reci",progress:{"вода":{state:3,phase:3,learnedAt:1766000000000}}};
    for (const [key,value] of scopeWrites([...scopes,["ru-sr",russian]])) storage.set(key,value);
    S.rereadBackup();
    assert.equal(S.getProgress("вода").learnedAt,1767225200000);
    assert.equal(S.getProgress("кућа").learnedAt,undefined);
    assert.equal(JSON.parse(storage.get("reci.progress"))["вода"].learnedAt,undefined);
    assert.deepEqual(JSON.parse(storage.get("ru-sr.reci.learnedAt")),{"вода":1766000000000});
    assert.equal(importData({app:"reci",progress:{"вода":{state:3,phase:3,ivl:7}}}),1);
    assert.equal(S.getProgress("вода").learnedAt,undefined);
    S.exportData();
    assert.equal(storage.get("reci.learnedAt"),"{}");
});

test("Android Long shuffle seeds retain their decimal identity and effective browser seed",async () => {
    const {parseScope} = await import("../v220/anki/library-backup.js");
    const file = parseScope('{"app":"reci","prefs":{"shuffleSeed":9504000000000001},"progress":{}}');
    assert.equal(file.shuffleSeed64,"9504000000000001");
    assert.equal(file.prefs.shuffleSeed,Number(BigInt.asIntN(32,9504000000000001n)));
    for (const [key,value] of scopeWrites([["sr-ru",file]])) localStorage.setItem(key,value);
    assert.equal(scopedBackup("sr-ru").shuffleSeed64,file.shuffleSeed64);
});

test("a sparse shipped record can be shown and graded immediately after a full restore",async () => {
    const S = await import("../v220/store.js"), R = await import("../v220/repo.js");
    const {scopes} = await readLibrary(fixture("library-backup/sample.recibackup"));
    for (const [key,value] of scopeWrites(scopes)) localStorage.setItem(key,value);
    S.rereadBackup();
    const card = {key:"stari",pos:"noun"};
    R.markShown(card);
    R.answer(card,S.KNOWN);
    S.exportData();
    S.rereadBackup();
    assert.equal(S.getProgress("stari").phase,R.RECALL);
    assert.equal(S.getProgress("stari").streak,0);
    assert.equal(S.getProgress("stari").seen,2);
    for (const row of [null,3,true,[]])
        assert.throws(() => legacyProjection({app:"reci",progress:{stari:row}}));
});

test("a showing at the exchange boundary survives export and restore",async () => {
    const S = await import("../v220/store.js"), R = await import("../v220/repo.js");
    const {scopes} = await readLibrary(fixture("library-backup/counter.recibackup"));
    globalThis.indexedDB = {databases:async () => []};
    assert.equal(scopes.get("sr-ru").progress.stari.seen,2147480000);
    for (const [key,value] of scopeWrites(scopes)) localStorage.setItem(key,value);
    S.rereadBackup();
    assert.ok(R.markShown({key:"stari",pos:"noun"}));
    const saved = await readLibrary(await exportLibrary());
    for (const [key,value] of scopeWrites(saved.scopes)) localStorage.setItem(key,value);
    S.rereadBackup();
    assert.equal(S.getProgress("stari").seen,2147480001);
});

test("full export refuses local progress outside the restore domain",async () => {
    const S = await import("../v220/store.js");
    globalThis.indexedDB = {databases:async () => []};
    localStorage.setItem("reci.progress",'{"stale":{"seen":-1}}');
    S.rereadBackup();
    await assert.rejects(exportLibrary(),/invalidBackup/);
});

test("the star of each translation is a boolean in a backup and in a progress file",() => {
    validateScope({app:"reci",progress:{kuca:{fav:true,favs:{en:false,ru:true}}}});
    for (const favs of [{en:1},[true],"en",null]) {
        assert.throws(() => validateScope({app:"reci",progress:{kuca:{favs}}}),/invalidBackup/);
        assert.throws(() => importData({app:"reci",progress:{kuca:{favs}}}),/not a progress file/);
    }
});

test("compatible restore rejects a forged decimal before publication",async () => {
    const {restoreProjection} = await import("../v220/anki/library-backup.js");
    for (const raw of ["bad","10"]) {
        const file = {app:"reci",prefs:{shuffleSeed:9},shuffleSeed64:raw,progress:{}};
        await assert.rejects(restoreProjection("sr-ru",file),/invalidBackup/);
    }
});

test("database discovery without enumeration already owns the file reservation",async t => {
    const previous = Object.getOwnPropertyDescriptor(navigator,"locks");
    let reserved = false, opens = 0;
    Object.defineProperty(navigator,"locks",{configurable:true,value:{request:async (_,fn) => {
        assert.equal(reserved,false,"recursive reservation");
        reserved = true;
        try { return await fn(); } finally { reserved = false; }
    }}});
    t.after(() => { if (previous) Object.defineProperty(navigator,"locks",previous); else delete navigator.locks; });
    const original = globalThis.indexedDB;
    t.after(() => { globalThis.indexedDB = original; });
    globalThis.indexedDB = {open() {
        assert.ok(reserved,"discovered the library before obtaining the reservation");
        opens++;
        const req = {transaction:{abort() { queueMicrotask(() => req.onerror()); }}};
        queueMicrotask(() => req.onupgradeneeded({oldVersion:0}));
        return req;
    }};
    storage.clear();
    const file = await readLibrary(await exportLibrary());
    assert.equal(opens,1);
    assert.deepEqual(file.data.families,[]);
});

test("language aliases keep one historical spelling per scope",async () => {
    const {encode} = await import("../v220/anki/library-backup.js");
    const file = {app:"reci",progress:{}};
    const make = tags => encode({languages:["sr",...tags],scopes:[file,...tags.map(() => file)],
        route:{learned:"sr",translation:"ru"}});
    await assert.rejects(readLibrary(make(["a"])));
    await assert.rejects(readLibrary(make(["iw","he"])));
    const single = await readLibrary(make(["iw"]));
    assert.equal(single.scopes.size,2);
});

test("installed language scopes retain their independent clocks and progress",async () => {
    const {languageStore} = await import("../v220/decks.js");
    const {scopes,data} = await readLibrary(fixture("library-backup/resident-scopes.recibackup"));
    assert.deepEqual(scopes,(await readLibrary(fixture("library-backup/grouped-scopes.recibackup"))).scopes);
    for (const [i,tag] of ["sr","srp","sh","sr-Latn"].entries()) {
        const file = scopes.get(languageStore(tag));
        assert.equal(file.prefs.cardCount,i+7);
        assert.equal(file.progress.shared.seen,i+1);
    }
    assert.deepEqual(data.families.map(([,f]) => f.learned),["srp","sh","sr-Latn"]);
});

test("a text-derived identity survives HTML entity expansion and exchange",async () => {
    const {mapNotes,readText} = await import("../v220/anki/anki-text.js");
    const {mergePreview} = await import("../v220/import-library.js");
    const {encode} = await import("../v220/anki/library-backup.js");
    const preview = mapNotes(readText(fixture("library-backup/expanded.tsv")));
    const family = mergePreview({id:"one",name:"Words",learned:"fr",translation:"en",sections:[],cards:[]},preview);
    const word = family.cards[0].fields[0];
    assert.equal(Buffer.byteLength(word),66000);
    const result = await readLibrary(encode({snapshot:{families:[family]},languages:["sr","fr"],
        route:{learned:"fr",translation:"en"},scopes:Array(2).fill({app:"reci",progress:{}})}));
    assert.equal(result.data.cards[0][1].fields[0],word);
    assert.equal(result.data.cards[0][1].source,family.cards[0].source);
});

test("one private schedule can carry every counter maximum and either signed seed limit",async () => {
    const {data,scopes} = await readLibrary(fixture("library-backup/coordinate-extremes.recibackup"));
    const p = data.progress.find(([id]) => id === "I:1")[1];
    assert.deepEqual([p.showAt,p.last,p.due,p.seen,p.step,p.lapses,p.streak],
        [2**48-1,Number.MAX_SAFE_INTEGER,Number.MAX_SAFE_INTEGER,...Array(4).fill(2**31-1)]);
    assert.deepEqual([...scopes.values()].map(s => s.shuffleSeed64),["-9223372036854775808","9223372036854775807"]);
});

test("scoped JSON carries shipped progress and keeps device settings on the receiving installation",async () => {
    storage.clear();
    storage.set("reci.prefs",JSON.stringify({todayCount:7,lockMode:2,telemetryId:"device",currentKey:"old"}));
    storage.set("ru-sr.reci.progress",'{"ru":{"fav":true,"favs":{"en":false}}}');
    const file = legacyProjection(JSON.parse(fixture("progress-schedule-broken.json")));
    file.prefs = {cardCount:19,todayCount:88,lockMode:1};
    for (const [k,v] of scopeWrites([["sr-ru",file]])) storage.set(k,v);
    const restored = JSON.parse(storage.get("reci.prefs"));
    assert.ok(restored.backupGeneration);
    delete restored.backupGeneration;
    assert.deepEqual(restored,{todayCount:7,lockMode:2,telemetryId:"device",cardCount:19});
    assert.deepEqual(scopedBackup("ru-sr").progress.ru,{fav:true,favs:{en:false}});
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
    globalThis.IDBKeyRange ??= {bound:() => undefined};
    const {ImportLibrary} = await import("../v220/import-library.js");
    const image = await readLibrary(fixture("library-backup/sample.recibackup"));
    for (const stop of ["prepared","library","publishing","reci.progress","reci.prefs","committed","successor"]) {
        storage.clear();
        storage.set("reci.progress",'{"before":{"seen":1}}');
        storage.set("reci.prefs",'{"lockMode":2}');
        for (const key of image.scopes.keys()) if (key !== "sr-ru") storage.set(key+".reci.progress",'{"before":{"fav":true}}');
        const names = ["families","cards","sections","progress","selections","metadata","notes"];
        let disk = Object.fromEntries(names.map(n => [n,new Map()]));
        function connect() {
            const db = Object.create(ImportLibrary.prototype);
            db.transaction = async (_,fn) => {
                const tx = structuredClone(disk);
                const stores = Object.fromEntries(names.map(n => [n,{
                    getAllKeys() {
                        const req = {result:[]};
                        queueMicrotask(() => req.onsuccess());
                        return req;
                    },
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
        if (stop === "successor") {
            await connect().publishBackup(image.data,() => scopeWrites(image.scopes),p => {
                if (p === "committed") localStorage.setItem("reci.libraryRestore","new-owner");
            });
            assert.equal(localStorage.getItem("reci.libraryRestore"),"new-owner");
            continue;
        }
        const before = new Map(storage);
        await assert.rejects(connect().publishBackup(image.data,() => scopeWrites(image.scopes),
            p => { if (p === stop) throw Error("interrupted"); }),/interrupted/);
        if (stop === "reci.prefs") {
            await assert.rejects(connect().recoverReserved(key => {
                if (key === "reci.progress") throw Error("interrupted recovery");
            }),/interrupted recovery/);
        }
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

test("a queued study writer publishes the exported clock and retry together",async t => {
    const {ImportLibrary} = await import("../v220/import-library.js");
    storage.clear();
    storage.set("reci.prefs",'{"cardCount":10}');
    const store = {openCursor() {
        const req = {};
        queueMicrotask(() => {
            storage.set("reci.prefs",'{"cardCount":11}');
            storage.set("reci.progress",'{"queued":{"showAt":16}}');
            req.onsuccess();
        });
        return req;
    }};
    t.mock.method(ImportLibrary,"open",async () => ({
        db:{close() {}},transaction:(_,read) => read(Object.fromEntries(
            ["families","sections","cards","progress","selections","metadata"].map(name => [name,store])))
    }));
    const image = await readLibrary(await exportLibrary());
    const scope = image.scopes.get("sr-ru");
    assert.equal(scope.prefs.cardCount,11);
    assert.equal(scope.progress.queued.showAt,16);
});

test("full export keeps overdue retries ordered at the clock boundary",async () => {
    const {fullClockMax} = await import("../v220/import-review.js");
    storage.clear();
    storage.set("reci.prefs",JSON.stringify({cardCount:fullClockMax}));
    storage.set("reci.progress",'{"first":{"showAt":50},"second":{"showAt":10}}');
    const {progress} = scopedBackup("sr-ru",fullClockMax);
    assert.ok(progress.second.showAt > 0 && progress.second.showAt < progress.first.showAt);
});

test("compatible export preserves overdue order at the signed clock limit",() => {
    storage.clear();
    storage.set("reci.prefs",JSON.stringify({cardCount:2147483647}));
    storage.set("reci.progress",'{"first":{"showAt":10},"second":{"showAt":50},"tied":{"showAt":10}}');
    const {progress} = scopedBackup("sr-ru");
    assert.ok(progress.first.showAt > 0 && progress.first.showAt < progress.second.showAt);
    assert.equal(progress.first.showAt,progress.tied.showAt);
});
