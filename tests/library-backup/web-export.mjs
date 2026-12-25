// Run with Node to regenerate the web producer sample used by all three ports.
import {readFileSync,writeFileSync} from "node:fs";
import assert from "node:assert/strict";
import {encode,readLibrary,exportLibrary} from "../../web/v224/anki/library-backup.js";

if (process.argv.includes("--showing")) {
    const NativeDate = Date, time = 1767225600000;
    globalThis.Date = class extends NativeDate {
        constructor(...args) { super(...(args.length ? args : [time])); }
        static now() { return time; }
    };
    const disk = new Map();
    globalThis.localStorage = {getItem:k => disk.get(k) ?? null,setItem:(k,v) => disk.set(k,v),removeItem:k => disk.delete(k)};
    globalThis.indexedDB = {databases:async () => []};
    const store = await import("../../web/v224/store.js"), repo = await import("../../web/v224/repo.js");
    const {scopes} = await readLibrary(readFileSync(new URL("counter.recibackup",import.meta.url)));
    for (const [key,value] of store.scopeWrites(scopes)) localStorage.setItem(key,value);
    store.rereadBackup();
    assert.ok(repo.markShown({key:"бити",pos:"verb"}));
    const bytes = await exportLibrary();
    assert.equal((await readLibrary(bytes)).scopes.get("sr-ru").progress["бити"].seen,2147480001);
    const file = new URL("after-show.recibackup",import.meta.url);
    if (process.argv.includes("--check")) assert.deepEqual(bytes,new Uint8Array(readFileSync(file)));
    else writeFileSync(file,bytes);
    process.exit(0);
}

if (process.argv.includes("--scopes")) {
    const languages = Array.from({length:10000},(_,n) => "x-"+n);
    const families = languages.map((learned,n) => ({
        id:"f"+n,name:"Words",learned,translation:"en",
        sections:[{id:"S:"+n,name:"Words",source:"1"}],
        cards:[{id:"I:"+n,source:"g:one",fields:["pain","bread","","",""],sections:["S:"+n]}]
    }));
    const scopes = languages.map((_,n) => ({app:"reci",prefs:{cardCount:n},progress:{}}));
    const bytes = encode({snapshot:{families},languages,route:{learned:languages[0],translation:"en"},scopes});
    const image = await readLibrary(new Blob([bytes]));
    assert.equal(image.data.cards.length,languages.length);
    assert.deepEqual([...image.scopes.values()].map(s => s.prefs.cardCount),scopes.map(s => s.prefs.cardCount));
    if (process.env.RECI_BACKUP_EXCHANGE) writeFileSync(process.env.RECI_BACKUP_EXCHANGE+"/scopes.recibackup",bytes);
    console.log("Round-tripped 10000 one-card language scopes.");
    process.exit(0);
}

if (process.argv.includes("--memberships")) {
    const families = Array.from({length:5},(_,f) => {
        const sections = Array.from({length:21},(_,s) => ({id:"S:"+f+"-"+s,source:String(s),name:"Week "+s}));
        const ids = sections.map(s => s.id);
        const cards = Array.from({length:50000},(_,c) => ({
            id:"I:"+f+"-"+c,source:"g:"+c,fields:["pain","bread","","",""],sections:ids
        }));
        return {id:String(f),name:"Course",learned:"fr",translation:"en",sections,cards};
    });
    const output = encode({snapshot:{families},languages:["fr"],route:{learned:"fr",translation:"en"},
        scopes:[{app:"reci",progress:{}}]});
    families.length = 0;
    const image = await readLibrary(new Blob([output]));
    assert.equal(image.data.cards.length,250000);
    assert.ok(image.data.cards.every(([,c]) => c.sections.length === 21 &&
        c.sections.every((s,n) => s === "S:"+c.family+"-"+n)));
    console.log("Round-tripped 250000 cards with 5250000 memberships.");
    process.exit(0);
}

const large = process.argv.includes("--large");
const fields = ["pain","bread","","",""];
const cards = Array.from({length:large ? 3300 : 2},(_,n) => {
    const words = [fields[0]+n,...fields.slice(1)];
    if (large) words[4] = "a".repeat(65536);
    return {id:"I:"+n,source:"t:"+JSON.stringify(words),fields:words,sections:["S:1"]};
});
const f = {id:"sample",name:"Cours",learned:"fr",translation:"en",mapping:{},cards,
    sections:[{id:"S:1",source:"1",name:"Words"}]};
const scope = JSON.parse(readFileSync(new URL("compatible.json",import.meta.url)));
Object.assign(scope.prefs,{latinFirst:true,showBothScripts:false,autoSpeak:true,cardMode:2,activeSize:27,
    useMarks:false,reviewKnown:true,accentMode:2,accentKey:false,theme:1,themeMode:"palette",wordSize:49,
    glassBlur:47,glassDim:19,order:1,shuffleSeed:1981,searchKeys:false,searchDir:"sr",searchOff:"notes",
    searchInText:true,searchByMeaning:true,searchIme:false,searchPair:"ru-en"});
const second = {...f,id:"other",learned:"sr",sections:[{id:"S:2",source:"1",name:"Words"}],
    cards:[{...cards[0],id:"I:other",sections:["S:2"]}]};
const bytes = encode({snapshot:{families:[f,second],progress:[["I:0",{fav:true}],["I:other",{fav:false}]]},
    languages:["fr","sr"],route:{learned:"fr",translation:"en"},scopes:[scope,scope]});
const count = cards.length+1, last = second.cards[0].source;
cards.length = 0;
if (large && process.env.RECI_BACKUP_EXCHANGE)
    writeFileSync(process.env.RECI_BACKUP_EXCHANGE+"/large.recibackup",bytes);
const staged = await readLibrary(new Blob([bytes]),true);
assert.equal(staged.data.count,count);
assert.ok(staged.data.parts.length > 0);
const image = await readLibrary(bytes);
assert.equal(image.data.cards.length,count);
assert.equal(image.data.cards.at(-1)[1].source,last);
if (!large) {
    const path = new URL("web-producer.recibackup",import.meta.url);
    if (process.argv.includes("--check")) assert.deepEqual(bytes,new Uint8Array(readFileSync(path)));
    else writeFileSync(path,bytes);
}
