import { resolveFieldCollation } from "./anki-schema.js";
import { fail } from "./anki-error.js";
import { unzstd } from "./anki-zstd.js";
import { readText, Summary, checkNames } from "./anki-text.js";

const encoder = new TextEncoder();
const MiB = 1024 * 1024;
const columnText = new TextDecoder("utf-8", { ignoreBOM: true });
const decoder = new TextDecoder("utf-8", { fatal: true });

export function directory(bytes,maxEntries = 10000) {
    const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    const u16 = i => dv.getUint16(i, true), u32 = i => dv.getUint32(i, true);
    let end = bytes.length - 22;
    while (end >= Math.max(0, bytes.length - 65557) && (u32(end) !== 0x06054b50 || end + 22 + u16(end + 20) !== bytes.length)) end--;
    if (end < 0 || u32(end) !== 0x06054b50 || u32(end + 4) !== 0) fail("invalidArchive");
    let pos = u32(end + 16);
    const count = u16(end + 10), entries = new Map();
    if (count > maxEntries) fail("limit");
    if (pos + u32(end + 12) !== end) fail("invalidArchive");
    for (let i = 0; i < count; i++) {
        if (u32(pos) !== 0x02014b50 || u16(pos + 8) & 1) fail("invalidArchive");
        const len = u16(pos + 28), local = u32(pos + 42);
        const name = decoder.decode(bytes.subarray(pos + 46, pos + 46 + len));
        if (entries.has(name) || /[\\\/\x00]/.test(name) || name === "..") fail("invalidArchive");
        if (u32(local) !== 0x04034b50) fail("invalidArchive");
        const start = local + 30 + u16(local + 26) + u16(local + 28);
        const finish = start + u32(pos + 20);
        if (finish > u32(end + 16)) fail("invalidArchive");
        entries.set(name, { method: u16(pos + 10), size: u32(pos + 24), crc: u32(pos + 16), start, finish });
        pos += 46 + len + u16(pos + 30) + u16(pos + 32);
    }
    if (pos !== end) fail("invalidArchive");
    return entries;
}

const crcTable = Uint32Array.from({ length: 256 }, (_, value) => {
    for (let k = 0; k < 8; k++) value = (value >>> 1) ^ ((value & 1) ? 0xedb88320 : 0);
    return value;
});

export async function extract(data, entry, limit) {
    if (!entry) fail("missingCollection");
    if (entry.size > limit) fail("limit");
    const input = data.subarray(entry.start, entry.finish);
    const out = new Uint8Array(entry.size);
    let length = 0;
    function append(chunk) {
        if (chunk.length + length > out.length) fail("invalidArchive");
        out.set(chunk, length);
        length += chunk.length;
    }
    if (entry.method === 0) append(input);
    else if (entry.method === 8) {
        const { Inflate } = await import("../vendor/anki/fflate.mjs");
        try {
            const stream = new Inflate(append);
            for (let i = 0; i < input.length; i += 16384) stream.push(input.subarray(i, i + 16384), i + 16384 >= input.length);
        } catch { fail("invalidArchive"); }
    } else fail("invalidArchive");
    let crc = -1;
    for (const b of out) crc = crcTable[(crc ^ b) & 255] ^ (crc >>> 8);
    if (length !== out.length || (~crc >>> 0) !== entry.crc) fail("invalidArchive");
    return out;
}

function rows(db, sql, limit, visit) {
    const stmt = db.prepare(sql);
    try {
        let count = 0;
        while (stmt.step()) {
            if (++count > limit) fail("limit");
            visit(stmt.get());
        }
    } finally { stmt.free(); }
}

function discover(db, modern, facts, limits = {}) {
    db.run("PRAGMA trusted_schema=OFF; PRAGMA query_only=ON");
    const required = new Set(["col", "cards", "notes", ...(modern ? ["notetypes", "fields", "decks", "templates"] : [])]);
    rows(db, "SELECT name,type,sql FROM sqlite_master WHERE type='table'", 512, ([name, type, sql]) => {
        if (type === "table" && /^CREATE TABLE\b/i.test(sql) && !/\b(?:GENERATED|AS\s*\()/i.test(sql)) required.delete(name);
    });
    if (required.size) fail("invalidCollection");
    const versions = db.exec("SELECT CAST(ver AS INTEGER) FROM col LIMIT 2")[0]?.values ?? [];
    facts.schema = versions[0]?.[0];
    if (versions.length !== 1 || facts.schema !== (modern ? 18 : 11)) fail("unsupportedVersion");
    const decks = new Map(), models = new Map();
    const hints = Object.create(null), readingFields = Object.create(null);
    function template(model, text) {
        if (!model || !text) return;
        for (const m of text.matchAll(/\{\{(?:furigana|kana|kanji):([^:{}]+)\}\}/gi))
            (readingFields[model] ??= new Set()).add(m[1].trim());
        for (const m of text.matchAll(/\{\{tts\s+([a-z]{2,8})[^:{}]*:([^{}]+)\}\}/gi)) {
            const fields = hints[model] ??= Object.create(null);
            fields[m[2].trim()] = m[1].toLowerCase();
        }
    }
    if (modern) {
        rows(db, "SELECT CAST(id AS TEXT),CAST(name AS BLOB) FROM decks NOT INDEXED", 512, ([id, name]) => decks.set(id, columnText.decode(name).replaceAll("\x1f", "::")));
        rows(db, "SELECT CAST(id AS TEXT),CAST(name AS BLOB),config FROM notetypes NOT INDEXED", 512, ([id, name, config]) =>
            models.set(id, { name: columnText.decode(name), fields: [], cloze: protoInteger(config, 1) === 1 }));
        rows(db, "SELECT CAST(ntid AS TEXT),ord,CAST(name AS BLOB) FROM fields NOT INDEXED", 65536, ([id, ord, name]) => {
            if (ord < 0 || ord >= 128) fail("invalidCollection");
            if (!models.has(id)) return;
            if (Object.hasOwn(models.get(id).fields, ord)) fail("invalidCollection");
            models.get(id).fields[ord] = columnText.decode(name);
        });
        rows(db, "SELECT CAST(ntid AS TEXT),config FROM templates NOT INDEXED", 65536, ([id, config]) => {
            if (!models.has(id)) return;
            protoInteger(config, 0, (field, value) => {
                if (field === 1 || field === 2) template(id, new TextDecoder().decode(value));
            });
        });
    } else {
        rows(db, "SELECT decks,models FROM col", 1, ([d, m]) => {
            for (const [id, v] of Object.entries(JSON.parse(d))) {
                if (typeof v.name !== "string") fail("invalidCollection");
                decks.set(id, v.name);
            }
            for (const [id, v] of Object.entries(JSON.parse(m))) {
                if (v.flds.length > 128) fail("limit");
                if (v.flds.sort((a,b) => a.ord - b.ord).some((f,i) => f.ord !== i)) fail("invalidCollection");
                models.set(id, { name: v.name, cloze: v.type === 1, fields: v.flds.map(f => f.name) });
                for (const t of v.tmpls ?? []) { template(id, t.qfmt); template(id, t.afmt); }
            }
        });
    }
    if (models.size > 512 || decks.size > 512) fail("limit");
    for (const m of models.values()) if (Object.keys(m.fields).length !== m.fields.length) fail("invalidCollection");
    facts.types = [...models.values()].map(m => m.fields);
    const memberships = new Map();
    rows(db, "SELECT CAST(nid AS TEXT),CAST(did AS TEXT),CAST(odid AS TEXT) FROM cards NOT INDEXED", 250000, ([nid, current, original]) => {
        const did = original !== "0" && decks.has(original) ? original : current;
        if (!decks.has(did)) fail("invalidCollection");
        if (!memberships.has(nid)) memberships.set(nid, new Set());
        memberships.get(nid).add(did);
    });
    for (const [nid, ids] of memberships) memberships.set(nid, [...ids].map(id => ({ id, name: decks.get(id) })).sort((a,b) => a.name < b.name ? -1 : a.name > b.name ? 1 : a.id < b.id ? -1 : a.id > b.id ? 1 : 0));
    const scan = each => rows(db, "SELECT CAST(id AS TEXT),CAST(guid AS BLOB),CAST(mid AS TEXT),CAST(flds AS BLOB) FROM notes NOT INDEXED", Math.min(100000, limits.notes ?? Infinity), ([id, guid, mid, raw]) => {
        const sections = memberships.get(id);
        if (!sections) return;
        const model = models.get(mid);
        if (!model) fail("invalidCollection");
        const fields = columnText.decode(raw).split("\x1f", 129);
        const oversized = fields.some(s => encoder.encode(s).length > 65536);
        if (fields.length > 128) fail("limit");
        each({ noteId: id, guid: columnText.decode(guid), notetypeId: mid, fields:oversized ? [] : fields, oversized, cloze: model.cloze, sections });
    });
    const summary = new Summary();
    facts.notes = 0;
    scan(n => { summary.add(n); facts.notes = summary.size; });
    const types = Object.fromEntries([...models].map(([id,m]) => [id, { id, name: m.name, fields: m.fields }]));
    checkNames(types, summary);
    return { summary, scan, close: () => db.close(), hints, readingFields, html: true, types };
}

function protoInteger(bytes, wanted, visitBytes) {
    let at = 0;
    function integer() {
        let n = 0;
        for (let i = 0; i < 10 && at < bytes.length; i++) {
            const b = bytes[at++];
            if (i === 9 && b > 1) fail("invalidCollection");
            n += (b & 127) * 128 ** i;
            if (b < 128) return n;
        }
        fail("invalidCollection");
    }
    while (at < bytes.length) {
        const key = integer(), wire = key % 8;
        if (key > 0xffffffff) fail("invalidCollection");
        if (!wire) { const value = integer(); if (key >>> 3 === wanted) return value; }
        else if (wire === 2) { const n = integer(); if (n > bytes.length - at) fail("invalidCollection");
            visitBytes?.(key >>> 3, bytes.subarray(at, at + n)); at += n; }
        else if (wire === 1 || wire === 5) at += wire === 1 ? 8 : 4;
        else fail("invalidCollection");
        if (at > bytes.length) fail("invalidCollection");
    }
    return 0;
}

// options.facts takes what is learned of the file on the way, for a report of a failure.
export async function readAnki(name, bytes, options = {}) {
    const facts = options.facts ?? {};
    const collectionLimit = Math.min(64 * MiB, options.limits?.collection ?? Infinity);
    if (bytes.length > Math.min(64 * MiB, options.limits?.input ?? Infinity)) fail("limit");
    if (/\.colpkg$|^collection\.apkg$/i.test(name)) fail("collectionBackup");
    if (/\.(csv|tsv|txt)$/i.test(name)) return readText(bytes, { ...options, facts });
    if (!/\.apkg$/i.test(name)) fail("unsupportedFormat");
    facts.format = "apkg";
    let entries;
    try { entries = directory(bytes); } catch (e) { fail(e.message === "limit" ? "limit" : "invalidArchive"); }
    const version = entries.has("meta") ? protoInteger(await extract(bytes, entries.get("meta"), 4096), 1)
        : entries.has("collection.anki21") ? 2 : 1;
    facts.format += " " + version;
    if (![1, 2, 3].includes(version)) fail("unsupportedVersion");
    const members = ["", "collection.anki2", "collection.anki21", "collection.anki21b"];
    let data = await extract(bytes, entries.get(members[version]), collectionLimit);
    try {
        if (version === 3) data = await unzstd(data, collectionLimit);
        if (decoder.decode(data.subarray(0, 16)) !== "SQLite format 3\x00") fail("invalidCollection");
        // The package contains a checkpointed snapshot without its live WAL.
        if (data[18] === 2 && data[19] === 2) data[18] = data[19] = 1;
        const { default: init } = await import("../vendor/anki/sql-wasm.mjs");
        const SQL = await init({ ...options.sqlite, locateFile: f => new URL("../vendor/anki/" + f, import.meta.url).href });
        if (version === 3) resolveFieldCollation(data);
        // Every pass over the notes steps through this database again, so it
        // stays open until the source is closed.
        const db = new SQL.Database(data);
        try { return discover(db, version === 3, facts, options.limits); } catch (e) { db.close(); throw e; }
    } catch (e) { fail(["limit", "unsupportedVersion"].includes(e.message) ? e.message : "invalidCollection"); }
}
