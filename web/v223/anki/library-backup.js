import {directory,extract} from "./anki-reader.js";
import {Zip,ZipDeflate} from "../vendor/anki/fflate.mjs";
import * as review from "../import-review.js";
import {ImportLibrary,learnedKey,learnedRows} from "../import-library.js";
import {all,languageStore} from "../decks.js";
import {withDate} from "../schedule.js";
import {emptyProgress,validStars,backupReservation,scopedBackup as storedScope,scopeWrites,legacyProjection,prefsWritten,backupTranslations,backupPair,storedCardCount,backupSettings} from "../store.js";

const {clockOffset,fullClockMax,storageTag,maxCleanFieldBytes} = review;
const {residentIdentity} = review;


const encoder = new TextEncoder(), decoder = new TextDecoder("utf-8",{fatal:true});
// JSON can expand a byte of cleaned text to a six-byte escape. Leave
// additional room for card identities, memberships and the shipped scopes.
export const limit = 1792*1024*1024;
const check = ok => { if (!ok) throw Error("invalidBackup"); };
const array = Array.isArray;
const object = v => v !== null && typeof v === "object" && !array(v);
const shape = {families:6,sections:4,cards:8,memberships:2,progress:2,selections:3,cardSections:2};
function validTag(tag) {
    try { return storageTag(tag) === tag; } catch { return false; }
}
const blank = () => Object.fromEntries(Object.keys(shape).map(k => [k,[]]));

// Use section positions in the ordered section table. A card may span pages,
// so a membership union never needs one large ZIP member.
function cardSections(id,sections,index,emit) {
    for (let n = 0; n < sections.length; n += 4096) {
        const ordinals = sections.slice(n,n+4096).map(s => {
            check(index.has(s));
            return index.get(s);
        });
        emit([id,ordinals.join(" ")]);
    }
}

function libraryRows(snapshot) {
    const index = new Map();
    const rows = blank();
    for (const f of snapshot?.families ?? []) {
        rows.families.push([f.id,f.name,f.learned,f.translation,JSON.stringify(f.mapping ?? {}),f.legacy || !f.mapping ? "1" : "0"]);
        for (const s of f.sections) {
            index.set(s.id,index.size);
            rows.sections.push([s.id,f.id,s.source,s.name]);
        }
        for (const c of f.cards) {
            rows.cards.push([c.id,f.id,c.source.startsWith("t:") ? "t:" : c.source,...c.fields]);
            cardSections(c.id,c.sections,index,row => rows.cardSections.push(row));
        }
    }
    for (const [id,p] of snapshot?.progress ?? []) rows.progress.push([id,JSON.stringify(p)]);
    const pairs = new Map(rows.families.map(f => [f[0],JSON.stringify(f.slice(2,4))]));
    const sections = new Map(rows.sections.map(s => [s[0],pairs.get(s[1])]));
    for (const [pair,ids] of snapshot?.selections ?? []) {
        const kept = ids.filter(id => !id.startsWith("S:") || sections.get(id) === pair);
        if (!ids.length || kept.length) rows.selections.push([...JSON.parse(pair),JSON.stringify(kept)]);
    }
    return rows;
}

// JSON.parse rounds Android Longs before a reviver runs on older browsers.
// Only rescan a scope with a wide numeric seed. String tokens are consumed
// whole, so a quoted example or a word named shuffleSeed cannot redirect it.
export function parseScope(text) {
    const file = JSON.parse(text);
    const numeric = file?.prefs?.shuffleSeed;
    if (!Number.isInteger(numeric) || Number.isSafeInteger(numeric)) return file;
    const tokens = /"(?:\\[\s\S]|[^"\\])*"|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?/g;
    const exact = JSON.parse(text.replace(tokens,v => v[0] === '"' ? v : JSON.stringify(v))).prefs.shuffleSeed;
    check(/^-?[0-9]{1,19}$/.test(exact));
    const value = BigInt(exact);
    check(BigInt.asIntN(64,value) === value);
    file.prefs.shuffleSeed = Number(BigInt.asIntN(32,value));
    check(file.shuffleSeed64 === undefined || file.shuffleSeed64 === exact);
    file.shuffleSeed64 = exact;
    return file;
}

export function validateScope(file, clockMax = fullClockMax) {
    check(file?.app === "reci" && (file.format == null || file.format === 1) && object(file.progress) && object(file.prefs ?? {}));
    if (file.shuffleSeed64 !== undefined) {
        check(typeof file.shuffleSeed64 === "string" && /^-?(0|[1-9][0-9]{0,18})$/.test(file.shuffleSeed64));
        const seed = BigInt(file.shuffleSeed64);
        const effective = Number.isSafeInteger(Number(seed)) ? Number(seed) : Number(BigInt.asIntN(32,seed));
        check(seed.toString() === file.shuffleSeed64 && BigInt.asIntN(64,seed) === seed && effective === file.prefs?.shuffleSeed);
    }
    if (file.studyDays !== undefined || file.studyDaysFrom !== undefined) {
        check(object(file.studyDays) && object(file.studyDaysFrom) && Object.keys(file.studyDays).length === 1);
        const [[tag,days]] = Object.entries(file.studyDays), from = file.studyDaysFrom;
        check(Object.keys(from).join() === tag && array(days) && days.length > 0 && Number.isSafeInteger(from[tag]) && from[tag] >= 0);
        check(days.every((d,i) => Number.isSafeInteger(d) && d >= (i ? days[i-1]+1 : from[tag])));
    }
    for (const [key,p] of Object.entries(file.progress)) {
        check(key && !key.startsWith("I:") && object(p));
        for (const [field,value] of Object.entries(p)) {
            if (field === "fav") check(typeof value === "boolean");
            else if (field === "favs") check(validStars(value));
            else {
                const max = {state:3,phase:3,ivl:365,ease:350,due:Number.MAX_SAFE_INTEGER,last:Number.MAX_SAFE_INTEGER,learnedAt:Number.MAX_SAFE_INTEGER,
                    step:2147483647,streak:2147483647,lapses:2147483647,seen:2147483647,showAt:clockMax}[field];
                check(Number.isSafeInteger(value) && value >= 0 && value <= max);
            }
        }
    }
    const bounds = {cardMode:2,activeSize:1000,accentMode:2,order:2,wordSize:100,theme:100,glassDim:100,glassBlur:100,cardCount:clockMax};
    for (const [k,max] of Object.entries(bounds)) if (file.prefs?.[k] != null)
        check(Number.isInteger(file.prefs[k]) && file.prefs[k] >= 0 && file.prefs[k] <= max);
    for (const [key,value] of Object.entries(file.prefs ?? {})) {
        if (key === "uiLang") check(value == null || ["","en","sr","ru"].includes(value));
        else if (key === "categories") check(array(value) && value.every(s => typeof s === "string" && !s.startsWith("S:")));
        else if (["cardMode","activeSize","cardCount","accentMode","theme","wordSize","order","shuffleSeed"].includes(key)) check(Number.isSafeInteger(value));
        else if (["uiLang","themeMode","searchDir","searchOff","searchPair"].includes(key)) check(value === null || typeof value === "string");
        else if (["glassDim","glassBlur"].includes(key)) check(Number.isFinite(value));
        else if (["latinFirst","showBothScripts","autoSpeak","useMarks","typeAnswer","letterTiles","letterSnake","reviewKnown","accentKey","searchKeys","searchInText","searchByMeaning","searchIme"].includes(key)) check(typeof value === "boolean");
    }
}

async function tables(readRows,languages,builtins,stage) {
    const out = blank(), families = new Map(), sections = new Map(), cards = new Map();
    delete out.memberships;
    delete out.cardSections;
    out.metadata = [];
    const parts = [];
    let batch = [], batchSize = 0;
    function flush() {
        if (batch.length) parts.push(new Blob([JSON.stringify(batch)]));
        batch = []; batchSize = 0;
    }
    function add(name,key,value,size = 0) {
        if (stage === "verify") return;
        if (!stage) { out[name].push([key,value]); return; }
        batch.push([name,key,value]); batchSize += size;
        if (batch.length >= 256 || batchSize >= 262144) flush();
    }
    const scopeTags = new Set(languages);
    for await (const [id,name,learned,translation,json,legacy] of readRows("families")) {
        const mapping = JSON.parse(json);
        check(id && name && scopeTags.has(learned) && validTag(translation) && object(mapping) &&
            Object.values(mapping).every(v => array(v) && v.every(x => x === null || typeof x === "string")));
        check(!families.has(id) && ["0","1"].includes(legacy));
        const f = {id,name,learned,translation,mapping,legacy:legacy === "1",size:0,created:families.size};
        families.set(id,f); out.families.push([id,f]);
    }
    const translations = [...new Set([...families.values()].map(f => f.translation))];
    check(new Set(translations.map(residentIdentity)).size === translations.length);
    const sources = new Set();
    for await (const [id,family,source,name] of readRows("sections")) {
        const key = JSON.stringify([family,source]);
        check(!sources.has(key) && id.startsWith("S:") && !id.includes(",") && !sections.has(id) && families.has(family));
        sources.add(key); sections.set(id,family); add("sections",id,{id,family,source,name,ordinal:sections.size});
    }
    const cardSources = new Map();
    let size = 0;
    for await (const [id,family,source,...fields] of readRows("cards")) {
        const localSource = source.startsWith("t:") ? "t:"+JSON.stringify(fields) : source;
        const f = families.get(family);
        const identity = stage && source.startsWith("t:") ?
            "t:"+Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",encoder.encode(localSource))),v => String.fromCharCode(v)).join("") : localSource;
        if (!cardSources.has(family)) cardSources.set(family,new Set());
        const identities = cardSources.get(family);
        check(f && id.startsWith("I:") && !cards.has(id) && !identities.has(identity) && fields[0] && fields[1]);
        identities.add(identity);
        const bytes = fields.map(v => encoder.encode(v).length);
        // Cleaned HTML entities can occupy more bytes than their source spelling.
        check(bytes.every(size => size <= maxCleanFieldBytes));
        const length = bytes.reduce((a,b) => a+b,0);
        size += length; f.size += length;
        const c = {id,family,source:localSource,fields,sections:[],ordinal:cards.size};
        check(cards.size < 250000);
        cards.set(id,stage ? {family,sections:[]} : c);
        if (stage && source.startsWith("t:")) c.source = "t:";
        add("cards",id,c,length);
    }
    check(size <= 256*1024*1024);
    const orderedSections = [...sections.keys()];
    const finished = new Set();
    let previousCard;
    for await (const [card,encoded] of readRows("cardSections")) {
        if (previousCard !== card) {
            check(!finished.has(card));
            finished.add(card);
            previousCard = card;
        }
        const c = cards.get(card);
        check(c);
        for (const token of encoded.split(" ")) {
            check(/^(0|[1-9][0-9]*)$/.test(token));
            const section = orderedSections[Number(token)];
            check(section !== undefined && sections.get(section) === c.family);
            c.sections.push(section);
        }
    }
    for await (const [card,section] of readRows("memberships")) {
        const c = cards.get(card);
        check(c && sections.get(section) === c.family && !c.sections.includes(section)); c.sections.push(section);
    }
    check([...cards.values()].every(c => c.sections.length && new Set(c.sections).size === c.sections.length));
    if (stage === true) for (const [id,c] of cards) add("memberships",id,c.sections);
    const scheduled = new Set(), routes = new Set();
    for await (const [id,json] of readRows("progress")) {
        const p = JSON.parse(json); check(cards.has(id) && !scheduled.has(id)); scheduled.add(id);
        validateScope({app:"reci",progress:{card:p}});
        const {learnedAt,...row} = p;
        add("progress",id,{...emptyProgress,...row});
        if (learnedAt) add("metadata",learnedKey(id),learnedAt);
    }
    for await (const [a,b,json] of readRows("selections")) {
        const ids = JSON.parse(json);
        check(validTag(a) && validTag(b) && array(ids) && ids.every(id => typeof id === "string"));
        const route = JSON.stringify([a,b]);
        check(!routes.has(route) && (builtins.some(d => d.target === a && d.native === b) || [...families.values()].some(f => f.learned === a && f.translation === b)));
        for (const id of ids.filter(id => id.startsWith("S:"))) {
            const family = families.get(sections.get(id));
            check(family && family.learned === a && family.translation === b);
        }
        routes.add(route);
        add("selections",[a,b],ids);
    }
    out.metadata.push(["bytes",size],["count",cards.size]);
    if (stage) { flush(); out.parts = parts; out.count = cards.size; }
    return out;
}

export async function exportLibrary() {
    await prefsWritten();
    const packet = await backupReservation(async () => {
        const db = await ImportLibrary.open(indexedDB,false,true);
        try {
            const collect = (snapshot,settings,ranks) => {
                const languages = [...new Set([...all.map(d => d.target),...(snapshot?.families ?? []).map(f => f.learned)])];
                const active = backupPair(all,snapshot?.families ?? [],settings);
                const translations = backupTranslations(languages,settings);
                for (const [l,t] of Object.entries(translations)) if (!all.some(d => d.target === l && d.native === t) &&
                    !snapshot?.families.some(f => f.learned === l && f.translation === t)) delete translations[l];
                const route = {learned:active.target,translation:active.native,translations};
                return {snapshot,languages,route,scopes:languages.map(l => scopedBackup(languageStore(l),fullClockMax,settings,ranks?.get(l)))};
            };
            if (!db) return collect(null,backupSettings());
            return await db.transaction("readonly",async stores => {
                const parts = [], families = [], owners = new Map(), sectionPairs = new Map();
                const emitters = new Map(), sectionIndex = new Map();
                function emit(table,row) {
                    if (!emitters.has(table)) emitters.set(table,chunker(table,(name,batch) =>
                        parts.push([name,batch.length,new Blob([JSON.stringify(batch)])])));
                    emitters.get(table).add(row);
                }
                async function visit(name,fn,range) {
                    await new Promise((ok,fail) => {
                        const req = stores[name].openCursor(range);
                        req.onerror = () => fail(req.error);
                        req.onsuccess = () => {
                            const c = req.result;
                            if (!c) { ok(); return; }
                            try { fn(c.key,c.value); c.continue(); } catch (e) { fail(e); }
                        };
                    });
                }
                // IDB iterates random local IDs. Retain the presentation order
                // without keeping every word and its text identity in memory.
                async function ordered(name,field,fn) {
                    const order = [];
                    await visit(name,(key,value) => order.push([key,value[field]]));
                    order.sort((a,b) => a[1]-b[1]);
                    for (let at=0;at<order.length;at+=32) {
                        const batch = order.slice(at,at+32);
                        const values = await Promise.all(batch.map(([key]) => new Promise((ok,fail) => {
                            const req = stores[name].get(key);
                            req.onsuccess = () => ok(req.result);
                            req.onerror = () => fail(req.error);
                        })));
                        batch.forEach(([key],n) => fn(key,values[n]));
                    }
                }
                await ordered("families","created",(id,f) => {
                    families.push(f); owners.set(id,JSON.stringify([f.learned,f.translation]));
                    emit("families",[id,f.name,f.learned,f.translation,JSON.stringify(f.mapping ?? {}),f.legacy || !f.mapping ? "1" : "0"]);
                });
                // Queued study writers have finished once the first cursor returns.
                const settings = backupSettings();
                await ordered("sections","ordinal",(id,s) => {
                    sectionIndex.set(id,sectionIndex.size);
                    sectionPairs.set(id,owners.get(s.family));
                    emit("sections",[id,s.family,s.source,s.name]);
                });
                const offsets = new Map(families.map(f => [f.learned,clockOffset(storedCardCount(languageStore(f.learned),settings))]));
                const positions = new Map();
                for (const [tag,offset] of offsets) if (offset) positions.set(tag,new Set());
                const shiftedCards = new Map();
                await ordered("cards","ordinal",(id,c) => {
                    const tag = JSON.parse(owners.get(c.family))[0];
                    if (offsets.get(tag)) shiftedCards.set(id,tag);
                    emit("cards",[id,c.family,c.source.startsWith("t:") ? "t:" : c.source,...c.fields]);
                    cardSections(id,c.sections,sectionIndex,row => emit("cardSections",row));
                });
                if (shiftedCards.size) await visit("progress",(id,p) => {
                    if (p.showAt > 0) positions.get(shiftedCards.get(id))?.add(p.showAt);
                });
                const ranks = new Map();
                for (const [tag,values] of positions) {
                    const scope = storedScope(languageStore(tag),settings);
                    const ordered = retryRanks(scope,values);
                    ranks.set(tag,ordered);
                    offsets.set(tag,clockOffset(scope.prefs.cardCount,fullClockMax,ordered.size));
                }
                const learned = new Map();
                await visit("metadata",(key,value) => learned.set(key,value),learnedRows());
                await visit("progress",(id,p) => {
                    const tag = shiftedCards.get(id);
                    emit("progress",[id,JSON.stringify(projectedProgress(withDate(p,learned.get(learnedKey(id))),offsets.get(tag),fullClockMax,ranks.get(tag)))]);
                });
                await visit("selections",(pair,ids) => {
                    if (!all.some(d => d.target === pair[0] && d.native === pair[1]) && !families.some(f => f.learned === pair[0] && f.translation === pair[1])) return;
                    const kept = ids.filter(id => !id.startsWith("S:") || sectionPairs.get(id) === JSON.stringify(pair));
                    if (kept.length || !ids.length) emit("selections",[...pair,JSON.stringify(kept)]);
                });
                for (const emitter of emitters.values()) emitter.flush();
                const {languages,route,scopes} = collect({families},settings,ranks);
                return {parts,languages,route,scopes};
            });
        } finally { db?.channel?.close(); db?.db.close(); }
    });
    return workerCodec("export",packet);
}

export function encode({snapshot,languages,route,scopes}) {
    const rows = libraryRows(snapshot);
    const chunks = [], entries = {"manifest.json":{app:"reci-library",format:2,languages,route},"library.json":{chunks}};
    for (const [table,records] of Object.entries(rows)) {
        const emitter = chunker(table,(name,batch) => {
            entries["part-"+chunks.length+".json"] = batch;
            chunks.push([name,batch.length]);
        });
        for (const row of records) emitter.add(row);
        emitter.flush();
    }
    return finishEntries(entries,scopes);
}

function chunker(table,emit) {
    let batch = [], chars = 0;
    function flush() {
        if (batch.length) emit(table,batch);
        batch = []; chars = 0;
    }
    return {flush,add(row) {
        const size = row.reduce((n,v) => n+v.length,0);
        if (batch.length === 512 || chars+size > 262144) flush();
        batch.push(row); chars += size;
    }};
}

async function pack({languages,route,scopes,parts}) {
    const zip = compressedArchive(true);
    const chunks = [];
    for (const [table,count,part] of parts) {
        zip.add("part-"+chunks.length+".json",new Uint8Array(await part.arrayBuffer()));
        chunks.push([table,count]);
    }
    return finishEntries({"manifest.json":{app:"reci-library",format:2,languages,route},"library.json":{chunks}},scopes,zip);
}

function finishEntries(entries,scopes,zip = compressedArchive()) {
    // One historic family per language must still fit a classic ZIP directory.
    const grouped = scopes.length > 4096;
    if (grouped) entries["manifest.json"].groupedScopes = true;
    let group = [];
    scopes.forEach((scope,i) => {
        const rows = Object.entries(scope.progress);
        if (rows.length > 512) {
            const pages = Math.ceil(rows.length/512);
            for (let p=0;p<pages;p++) entries[`words-${i}-${p}.json`] = Object.fromEntries(rows.slice(p*512,(p+1)*512));
            scope = {...scope,progress:{},pages};
        }
        const text = grouped ? JSON.stringify(scope) : "";
        if (grouped) group.push(encoder.encode(text).length <= 65536 ? text : null);
        if (!grouped || group.at(-1) === null) entries["scope-"+i+".json"] = scope;
        if (grouped && (group.length === 32 || i+1 === scopes.length)) {
            entries["scopes-"+Math.floor(i/32)+".json"] = group;
            group = [];
        }
    });
    for (const [key,entry] of Object.entries(entries)) zip.add(key,encoder.encode(JSON.stringify(entry)));
    return zip.finish();
}

function compressedArchive(blob = false) {
    const output = [];
    let compressed = 0;
    const zip = new Zip((error,chunk) => {
        if (error) throw error;
        compressed += chunk.length;
        check(compressed <= limit);
        output.push(blob ? new Blob([chunk]) : chunk);
    });
    let total = 0;
    let count = 0;
    function add(key,value) {
        check(++count <= 65534);
        total += value.length+128;
        check(total <= limit && value.length <= (key === "manifest.json" ? 256 : 8)*1024*1024);
        const member = new ZipDeflate(key,{level:1});
        member.mtime = new Date(2000,0,1);
        zip.add(member);
        member.push(value,true);
    }
    function finish() {
        zip.end();
        if (blob) return new Blob(output,{type:"application/zip"});
        const bytes = new Uint8Array(compressed);
        let offset = 0;
        for (const chunk of output) { bytes.set(chunk,offset); offset += chunk.length; }
        return bytes;
    }
    return {add,finish};
}

async function fileDirectory(file) {
    const tail = new DataView(await file.slice(Math.max(0,file.size-65557)).arrayBuffer());
    let end = tail.byteLength-22;
    while (end >= 0 && (tail.getUint32(end,true) !== 0x06054b50 || end+22+tail.getUint16(end+20,true) !== tail.byteLength)) end--;
    check(end >= 0 && tail.getUint32(end+4,true) === 0);
    const count = tail.getUint16(end+10,true), directory = tail.getUint32(end+16,true), size = tail.getUint32(end+12,true);
    check(count <= 65534 && size <= 8*1024*1024 && directory+size === file.size-tail.byteLength+end);
    const buffer = await file.slice(directory,directory+size).arrayBuffer(), dv = new DataView(buffer), entries = new Map();
    let p = 0;
    for (let n=0;n<count;n++) {
        check(dv.getUint32(p,true) === 0x02014b50 && !(dv.getUint16(p+8,true)&1));
        const len = dv.getUint16(p+28,true), name = decoder.decode(new Uint8Array(buffer,p+46,len));
        check(!entries.has(name));
        entries.set(name,{method:dv.getUint16(p+10,true),crc:dv.getUint32(p+16,true),length:dv.getUint32(p+20,true),
            size:dv.getUint32(p+24,true),local:dv.getUint32(p+42,true),directory});
        p += 46+len+dv.getUint16(p+30,true)+dv.getUint16(p+32,true);
    }
    check(p === size);
    return entries;
}

async function decode(bytes,builtins = all,stage = false) {
    const file = bytes instanceof Blob;
    check((file ? bytes.size : bytes.length) <= limit);
    const entries = file ? await fileDirectory(bytes) : directory(bytes,65534);
    check([...entries.values()].reduce((n,e) => n+e.size,0) <= limit);
    async function read(key,max = limit) {
        let entry = entries.get(key), input = bytes;
        check(entry && entry.size <= max);
        if (file) {
            const local = await bytes.slice(entry.local,entry.local+30).arrayBuffer();
            const dv = new DataView(local);
            check(dv.getUint32(0,true) === 0x04034b50 && entry.length <= max+65536);
            const start = entry.local+30+dv.getUint16(26,true)+dv.getUint16(28,true);
            check(start+entry.length <= entry.directory);
            input = new Uint8Array(await bytes.slice(start,start+entry.length).arrayBuffer());
            entry = {...entry,start:0,finish:input.length};
        }
        const json = decoder.decode(await extract(input,entry,max));
        return key.startsWith("scope-") ? parseScope(json) : JSON.parse(json);
    }
    const {app,format,languages,route,groupedScopes = false} = await read("manifest.json",256*1024*1024);
    check(app === "reci-library" && format === 2 && array(languages) && languages.length &&
        languages.every(tag => validTag(tag)) && new Set(languages.map(residentIdentity)).size === languages.length);
    const {chunks} = await read("library.json",8*1024*1024);
    check(array(chunks) && chunks.every(part => array(part) && part.length === 2 && Object.hasOwn(shape,part[0]) &&
        Number.isInteger(part[1]) && part[1] > 0 && part[1] <= 512));
    check(!chunks.some(([name]) => name === "cardSections") || !chunks.some(([name]) => name === "memberships"));
    async function* readRows(name) {
        for (const [n,[table,count]] of chunks.entries()) {
            if (table !== name) continue;
            const batch = await read("part-"+n+".json",8*1024*1024);
            check(array(batch) && batch.length === count);
            for (const row of batch) {
                check(array(row) && row.length === shape[table] && row.every(v => typeof v === "string"));
                yield row;
            }
        }
    }
    let pages = 0;
    const data = await tables(readRows,languages,builtins,stage), scopes = new Map();
    check(typeof groupedScopes === "boolean");
    let group = [], scopeEntries = 0;
    for (const [i,tag] of languages.entries()) {
        if (groupedScopes && i%32 === 0) {
            group = await read("scopes-"+Math.floor(i/32)+".json",8*1024*1024);
            check(array(group) && group.length === Math.min(32,languages.length-i));
            scopeEntries++;
        }
        const item = groupedScopes ? group[i%32] : null;
        check(item === null || typeof item === "string");
        if (item === null) scopeEntries++;
        const file = item === null ? await read("scope-"+i+".json",8*1024*1024) : parseScope(item);
        if ("pages" in file) {
            check(Number.isInteger(file.pages) && file.pages > 0 && file.pages <= 10000 && object(file.progress) && !Object.keys(file.progress).length);
            file.progress = Object.create(null);
            for (let p=0;p<file.pages;p++) {
                const batch = await read(`words-${i}-${p}.json`,8*1024*1024);
                check(object(batch) && Object.keys(batch).length > 0 && Object.keys(batch).length <= 512);
                for (const [k,v] of Object.entries(batch)) { check(!Object.hasOwn(file.progress,k)); file.progress[k] = v; }
            }
            pages += file.pages;
        }
        validateScope(file);
        check(!file.studyDays || Object.hasOwn(file.studyDays,tag));
        scopes.set(tag,file);
    }
    check(entries.size === scopeEntries+2+chunks.length+pages);
    const available = (a,b) => builtins.some(d => d.target === a && d.native === b) ||
        data.families.some(([,f]) => f.learned === a && f.translation === b);
    check(object(route) && available(route.learned,route.translation) && object(route.translations ?? {}) &&
        Object.entries(route.translations ?? {}).every(([a,b]) => available(a,b)));
    return {data,scopes,route};
}

async function checkedExport(packet,builtins) {
    const output = packet.parts ? await pack(packet) : encode(packet);
    await decode(output,builtins,"verify");
    return output;
}

function workerCodec(action,value,stage = false) {
    if (action === "export" && typeof Worker === "undefined") return checkedExport(value,all);
    if (typeof Worker === "undefined") return action === "pack" ? pack(value) : action === "encode" ? encode(value) : decode(value,all,stage);
    return new Promise((resolve,reject) => {
        const worker = new Worker(new URL("./library-backup.js",import.meta.url),{type:"module"});
        worker.onmessage = ({data}) => { worker.terminate(); data.error ? reject(Error("invalidBackup")) : resolve(data.result); };
        worker.onerror = () => { worker.terminate(); reject(Error("invalidBackup")); };
        try { worker.postMessage({action,value,stage,builtins:all.map(({target,native}) => ({target,native}))},action === "decode" && value instanceof Uint8Array ? [value.buffer] : []); }
        catch (error) { worker.terminate(); reject(error); }
    });
}

if (typeof DedicatedWorkerGlobalScope !== "undefined" && globalThis instanceof DedicatedWorkerGlobalScope) {
    globalThis.onmessage = async ({data:{action,value,builtins,stage}}) => {
        try {
            const result = action === "export" ? await checkedExport(value,builtins) : action === "pack" ? await pack(value) : action === "encode" ? encode(value) : await decode(value,builtins,stage);
            postMessage({result},result instanceof Uint8Array ? [result.buffer] : []);
        } catch { postMessage({error:true}); }
    };
}

export async function readLibrary(bytes,stage = false) {
    const {data,scopes,route} = await workerCodec("decode",bytes,stage);
    return {data,route,scopes:new Map([...scopes].map(([tag,file]) => [languageStore(tag),file]))};
}

export async function restoreLibrary({data,scopes,route}) {
    await prefsWritten();
    const db = await ImportLibrary.open();
    try {
        const previous = await db.backupCatalogue();
        for (const tag of [...all.map(d => d.target),...previous.families.map(f => f.learned)]) {
            const key = languageStore(tag);
            if (!scopes.has(key)) scopes.set(key,{progress:{}});
        }
        const pairs = all.map(d => [d.target,d.native]).concat(data.families.map(([,f]) => [f.learned,f.translation]));
        const available = (a,b) => pairs.some(([l,t]) => l === a && t === b);
        const targets = new Set([...pairs.map(p => p[0]),...previous.families.map(f => f.learned)]);
        const routing = route && {...route,active:available(route.learned,route.translation),
            builtin:all.find(d => d.target === route.learned && d.native === route.translation)?.id,
            translations:[...targets].map(l => [l,available(l,route.translations?.[l]) ? route.translations[l] : null])};
        await db.restoreBackup(data,() => scopeWrites(scopes,routing),undefined,previous.revision);
    } finally { db.channel?.close(); db.db.close(); }
}

// A clock is a coordinate, not a counter that can saturate. Preserve
// relative retries and both scheduler slots when projecting it to format 1.
// The lowest distinct deadline gets rank one in both stores of this language.
function retryRanks(scope,positions = new Set()) {
    for (const p of Object.values(scope.progress)) if (p.showAt > 0) positions.add(p.showAt);
    return new Map([...positions].sort((a,b) => a-b).map((at,i) => [at,i+1]));
}
function projectedProgress(p,offset = 0,maximum = fullClockMax,ranks) {
    return p.showAt > 0 && (offset || p.showAt > maximum) ?
        {...p,showAt:Math.min(maximum,Math.max(ranks?.get(p.showAt) ?? 1,p.showAt-offset))} : p;
}
export function scopedBackup(scope, maximum = 2147483647, settings,ranks) {
    return projectScope(storedScope(scope,settings),maximum,ranks);
}

export function projectScope(file,maximum = 2147483647,ranks) {
    if (clockOffset(file.prefs.cardCount,maximum)) ranks ??= retryRanks(file);
    const offset = clockOffset(file.prefs.cardCount,maximum,ranks?.size);
    if (offset) {
        file.prefs.cardCount -= offset;
    }
    if (offset || maximum < fullClockMax) for (const id of Object.keys(file.progress))
        file.progress[id] = projectedProgress(file.progress[id],offset,maximum,ranks);
    return file;
}
export {prefsWritten as ready};
export async function restoreProjection(scope,file) {
    check(file?.app === "reci" && object(file.progress) && all.some(d => languageStore(d.target) === scope));
    file = legacyProjection(file);
    if (Number.isInteger(file.prefs?.shuffleSeed) && !Number.isSafeInteger(file.prefs.shuffleSeed))
        file.prefs = {...file.prefs,shuffleSeed:file.prefs.shuffleSeed | 0};
    validateScope(file,2147483647);
    if (!file.prefs) file.prefs = storedScope(scope).prefs;
    else if (file.prefs.cardCount == null) file.prefs.cardCount = storedCardCount(scope);
    const db = await ImportLibrary.open();
    const learned = all.find(d => languageStore(d.target) === scope).target;
    // The file of another language loaded into this one: its days are not of this one.
    if (file.studyDays && !Object.hasOwn(file.studyDays,learned)) file = {...file,studyDays:undefined,studyDaysFrom:undefined};
    const adjust = file.prefs && {learned,translations:all.filter(d => d.target === learned).map(d => d.native),
        count:file.prefs.cardCount ?? 0,categories:file.prefs.categories};
    try { await db.restoreBackup(null,() => scopeWrites([[scope,file]]),undefined,undefined,adjust); }
    finally { db.channel?.close(); db.db.close(); }
}
