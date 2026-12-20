import {directory,extract} from "./anki-reader.js";
import {zipSync} from "../../vendor/anki/fflate.mjs";
import {ImportLibrary,canonicalTag} from "../import-library.js";
import {all,languageStore,learned} from "../decks.js";
import {scopedBackup,scopeWrites,legacyProjection,prefsWritten,backupTranslations} from "../store.js";

const encoder = new TextEncoder(), decoder = new TextDecoder("utf-8",{fatal:true});
export const limit = 384*1024*1024;
const check = ok => { if (!ok) throw Error("invalidBackup"); };
const array = Array.isArray;
const object = v => v !== null && typeof v === "object" && !array(v);
const shape = {families:6,sections:4,cards:8,memberships:2,progress:2,selections:3};
const blank = () => Object.fromEntries(Object.keys(shape).map(k => [k,[]]));

function libraryRows(snapshot) {
    const rows = blank();
    for (const f of snapshot?.families ?? []) {
        rows.families.push([f.id,f.name,f.learned,f.translation,JSON.stringify(f.mapping ?? {}),f.legacy || !f.mapping ? "1" : "0"]);
        for (const s of f.sections) rows.sections.push([s.id,f.id,s.source,s.name]);
        for (const c of f.cards) {
            rows.cards.push([c.id,f.id,c.source,...c.fields]);
            for (const s of c.sections) rows.memberships.push([c.id,s]);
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

export function validateScope(file) {
    check(file?.app === "reci" && (file.format == null || file.format === 1) && object(file.progress) && object(file.prefs ?? {}));
    for (const [key,p] of Object.entries(file.progress)) {
        check(key && !key.startsWith("I:") && object(p));
        for (const [field,value] of Object.entries(p)) {
            if (field === "fav") check(typeof value === "boolean");
            else check(Number.isSafeInteger(value) && value >= 0);
        }
    }
    check(file.prefs?.cardCount == null || (file.prefs.cardCount >= 0 && file.prefs.cardCount <= 2147483647));
    for (const [key,value] of Object.entries(file.prefs ?? {})) {
        if (key === "categories") check(array(value) && value.every(s => typeof s === "string" && !s.startsWith("S:")));
        else if (["cardMode","activeSize","cardCount","accentMode","theme","wordSize","order","shuffleSeed"].includes(key)) check(Number.isSafeInteger(value));
        else if (["uiLang","themeMode","searchDir","searchOff"].includes(key)) check(value === null || typeof value === "string");
        else if (["glassDim","glassBlur"].includes(key)) check(Number.isFinite(value));
        else if (["latinFirst","showBothScripts","autoSpeak","useMarks","reviewKnown","accentKey","searchKeys","searchInText","searchByMeaning"].includes(key)) check(typeof value === "boolean");
    }
}

function tables(rows,languages) {
    const out = blank(), families = new Map(), sections = new Map(), cards = new Map();
    delete out.memberships;
    out.metadata = [];
    for (const [table,n] of Object.entries(shape)) check(array(rows[table]) && rows[table].every(row =>
        array(row) && row.length === n && row.every(v => typeof v === "string")));
    check(rows.cards.length <= 250000);
    for (const [id,name,learned,translation,json,legacy] of rows.families) {
        const mapping = JSON.parse(json);
        check(id && name && languages.includes(learned) && canonicalTag(translation) && object(mapping) &&
            Object.values(mapping).every(v => array(v) && v.every(x => x === null || typeof x === "string")));
        check(!families.has(id) && ["0","1"].includes(legacy));
        const f = {id,name,learned,translation,mapping,legacy:legacy === "1",size:0,created:families.size};
        families.set(id,f); out.families.push([id,f]);
    }
    const sources = new Set();
    for (const [id,family,source,name] of rows.sections) {
        const key = JSON.stringify([family,source]);
        check(!sources.has(key) && id.startsWith("S:") && !sections.has(id) && families.has(family));
        sources.add(key); sections.set(id,family); out.sections.push([id,{id,family,source,name,ordinal:sections.size}]);
    }
    sources.clear();
    let size = 0;
    for (const [id,family,source,...fields] of rows.cards) {
        const localSource = source.startsWith("t:") ? "t:"+JSON.stringify(fields) : source;
        const f = families.get(family), key = JSON.stringify([family,localSource]);
        check(f && id.startsWith("I:") && !cards.has(id) && !sources.has(key) && fields[0] && fields[1]);
        sources.add(key);
        const bytes = fields.map(v => encoder.encode(v).length);
        check(bytes.every(n => n <= 65536));
        const length = bytes.reduce((a,b) => a+b,0);
        size += length; f.size += length;
        const c = {id,family,source:localSource,fields,sections:[],ordinal:cards.size};
        cards.set(id,c); out.cards.push([id,c]);
    }
    check(size <= 256*1024*1024);
    for (const [card,section] of rows.memberships) {
        const c = cards.get(card);
        check(c && sections.get(section) === c.family && !c.sections.includes(section)); c.sections.push(section);
    }
    check([...cards.values()].every(c => c.sections.length));
    const scheduled = new Set(), routes = new Set();
    for (const [id,json] of rows.progress) {
        const p = JSON.parse(json); check(cards.has(id) && !scheduled.has(id)); scheduled.add(id);
        validateScope({app:"reci",progress:{card:p}}); out.progress.push([id,p]);
    }
    for (const [a,b,json] of rows.selections) {
        const ids = JSON.parse(json);
        check(canonicalTag(a) && canonicalTag(b) && array(ids) && ids.every(id => typeof id === "string"));
        const route = JSON.stringify([a,b]);
        check(!routes.has(route));
        for (const id of ids.filter(id => id.startsWith("S:"))) {
            const family = families.get(sections.get(id));
            check(family && family.learned === a && family.translation === b);
        }
        routes.add(route);
        out.selections.push([[a,b],ids]);
    }
    out.metadata.push(["bytes",size],["count",cards.size]);
    return out;
}

export async function exportLibrary() {
    await prefsWritten();
    const db = await ImportLibrary.open(indexedDB,false);
    try {
        const collect = snapshot => {
            const languages = [...new Set([...all.map(d => d.target),...(snapshot?.families ?? []).map(f => f.learned)])];
            const active = learned();
            const route = {learned:active.target,translation:active.native,translations:backupTranslations(languages)};
            return {snapshot,languages,route,scopes:languages.map(l => scopedBackup(languageStore(l)))};
        };
        const packet = db ? await db.snapshot(undefined,collect) : collect(null);
        return await workerCodec("encode",packet);
    } finally { db?.channel?.close(); db?.db.close(); }
}

function encode({snapshot,languages,route,scopes}) {
    const rows = libraryRows(snapshot);
    const chunks = [], entries = {"manifest.json":{app:"reci-library",format:2,languages,route},"library.json":{chunks}};
    for (const [table,records] of Object.entries(rows)) {
        let batch = [], chars = 0;
        function flush() {
            if (!batch.length) return;
            entries["part-"+chunks.length+".json"] = batch;
            chunks.push([table,batch.length]); batch = []; chars = 0;
        }
        for (const row of records) {
            const size = row.reduce((n,v) => n+v.length,0);
            if (batch.length === 512 || chars+size > 262144) flush();
            batch.push(row); chars += size;
        }
        flush();
    }
    scopes.forEach((scope,i) => { entries["scope-"+i+".json"] = scope; });
    check(Object.keys(entries).length <= 10000);
    const files = {};
    let total = 0;
    for (const [key,entry] of Object.entries(entries)) {
        const value = encoder.encode(JSON.stringify(entry));
        total += value.length+128;
        check(total <= limit && (!key.startsWith("part-") || value.length <= 8*1024*1024));
        files[key] = value;
    }
    const bytes = zipSync(files,{level:0});
    check(bytes.length <= limit);
    return bytes;
}

async function decode(bytes) {
    check(bytes.length <= limit);
    const entries = directory(bytes);
    check([...entries.values()].reduce((n,e) => n+e.size,0) <= limit);
    const read = async (key,max = limit) => JSON.parse(decoder.decode(await extract(bytes,entries.get(key),max)));
    const {app,format,languages,route} = await read("manifest.json",1024*1024);
    check(app === "reci-library" && format === 2 && array(languages) && languages.length &&
        languages.every(tag => canonicalTag(tag)) && new Set(languages).size === languages.length);
    const {chunks} = await read("library.json",1024*1024), rows = blank();
    check(array(chunks) && entries.size === languages.length+2+chunks.length);
    for (const [n,part] of chunks.entries()) {
        check(array(part) && part.length === 2 && Object.hasOwn(shape,part[0]) && Number.isInteger(part[1]) && part[1] > 0 && part[1] <= 512);
        const batch = await read("part-"+n+".json",8*1024*1024);
        check(array(batch) && batch.length === part[1]);
        rows[part[0]].push(...batch);
    }
    const data = tables(rows,languages), scopes = new Map();
    for (const [i,tag] of languages.entries()) {
        const file = await read("scope-"+i+".json");
        validateScope(file); scopes.set(tag,file);
    }
    if (route) check(canonicalTag(route.learned) && canonicalTag(route.translation) && object(route.translations ?? {}));
    return {data,scopes,route};
}

function workerCodec(action,value) {
    if (typeof Worker === "undefined") return action === "encode" ? encode(value) : decode(value);
    return new Promise((resolve,reject) => {
        const worker = new Worker(new URL("./library-backup.js",import.meta.url),{type:"module"});
        worker.onmessage = ({data}) => { worker.terminate(); data.error ? reject(Error("invalidBackup")) : resolve(data.result); };
        worker.onerror = () => { worker.terminate(); reject(Error("invalidBackup")); };
        try { worker.postMessage({action,value},action === "decode" ? [value.buffer] : []); }
        catch (error) { worker.terminate(); reject(error); }
    });
}

if (typeof DedicatedWorkerGlobalScope !== "undefined" && globalThis instanceof DedicatedWorkerGlobalScope) {
    globalThis.onmessage = async ({data:{action,value}}) => {
        try {
            const result = action === "encode" ? encode(value) : await decode(value);
            postMessage({result},action === "encode" ? [result.buffer] : []);
        } catch { postMessage({error:true}); }
    };
}

export async function readLibrary(bytes) {
    const {data,scopes,route} = await workerCodec("decode",bytes);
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

export {scopedBackup,prefsWritten as ready};
export async function restoreProjection(scope,file) {
    check(file?.app === "reci" && object(file.progress) && all.some(d => languageStore(d.target) === scope));
    file = legacyProjection(file);
    if (!file.prefs) file.prefs = scopedBackup(scope).prefs;
    validateScope(file);
    const db = await ImportLibrary.open();
    const learned = all.find(d => languageStore(d.target) === scope).target;
    const adjust = file.prefs && {learned,translations:all.filter(d => d.target === learned).map(d => d.native),
        count:file.prefs.cardCount ?? 0,categories:file.prefs.categories};
    try { await db.restoreBackup(null,() => scopeWrites([[scope,file]]),undefined,undefined,adjust); }
    finally { db.channel?.close(); db.db.close(); }
}
