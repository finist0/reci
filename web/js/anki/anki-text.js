import { entities } from "./anki-entities.js";
import { visibleText } from "./anki-html.js";
import { fail } from "./anki-error.js";
const encoder = new TextEncoder();

const trimSpace = s => s.replace(/^\p{White_Space}+|\p{White_Space}+$/gu, "");

export function cleanField(source, html) {
    if (source.length > 65536 || encoder.encode(source).length > 65536) fail("limit");
    let s = source.replace(/\[sound:[^\]\n]*\]/gi, "");
    if (html) {
        s = visibleText(s)
            .replace(/&(#x[\da-f]+|#\d+|[a-z][a-z0-9]*);/gi, (all, name) => {
                if (!name.startsWith("#")) return entities.get(name) ?? all;
                const n = name[1].toLowerCase() === "x" ? parseInt(name.slice(2), 16) : Number(name.slice(1));
                return n > 0 && n <= 0x10ffff && !(n >= 0xd800 && n <= 0xdfff) ? String.fromCodePoint(n) : "\uFFFD";
            });
    }
    return trimSpace(s);
}

export function suggestMapping(fields) {
    const names = fields.map(s => s.trim().toLowerCase());
    const find = (...aliases) => names.findIndex(n => aliases.includes(n));
    let word = find("word", "expression", "term", "front", "слово");
    let meaning = find("meaning", "translation", "definition", "back", "перевод");
    if (word < 0) word = meaning === 0 ? 1 : 0;
    if (meaning < 0) meaning = word === 1 ? 0 : 1;
    const result = { word, meaning };
    for (const [role, i] of [["example", find("example", "sentence", "пример")],
        ["exampleTranslation", find("example translation", "sentence translation")],
        ["note", find("note", "notes", "comment", "extra")]]) {
        if (i >= 0 && i !== word && i !== meaning) result[role] = i;
    }
    return result;
}

export function mapNotes(source, mappings = {}, limits = {}) {
    const cards = [], skipped = { cloze: 0, emptyAfterMedia: 0, emptyRequired: 0, mediaReferences: 0 };
    let total = 0;
    const defaults = new Map(Object.entries(source.types).map(([type, fields]) => [type, suggestMapping(fields.fields)]));
    for (const n of source.notes) {
        const m = Object.hasOwn(mappings, n.notetypeId) ? mappings[n.notetypeId] : defaults.get(n.notetypeId);
        if (!m) continue;
        if (m.word < 0 || m.meaning < 0 || m.word === m.meaning || !Number.isInteger(m.word) || !Number.isInteger(m.meaning)) fail("invalidMapping");
        if (n.cloze || [m.word, m.meaning].some(i => /\{\{c\d+::/i.test(n.fields[i] ?? ""))) {
            skipped.cloze++;
            continue;
        }
        const media = i => {
            const field = n.fields[i] ?? "";
            return (field.match(/\[sound:[^\]\n]*\]/gi) ?? []).length +
                (source.html ? (field.match(/<(?:img|video|audio)\b/gi) ?? []).length : 0);
        };
        for (const i of new Set(Object.values(m))) skipped.mediaReferences += media(i);
        const card = { noteId: n.noteId, notetypeId: n.notetypeId, guid: n.guid, sections: n.sections };
        for (const role of ["word", "meaning", "example", "exampleTranslation", "note"]) {
            const column = m[role];
            if (column == null) continue;
            const text = cleanField(n.fields[column] ?? "", source.html);
            const field = source.types[n.notetypeId].fields[column];
            card[role] = source.readingFields?.[n.notetypeId]?.has(field)
                ? text.replace(/ ?([\u3400-\u9fff\u3005]+)\[[\u3041-\u30ff]+\]/gu, "$1") : text;
        }
        if (!card.word || !card.meaning) {
            if ((!card.word && media(m.word)) || (!card.meaning && media(m.meaning))) skipped.emptyAfterMedia++;
            else skipped.emptyRequired++;
            continue;
        }
        total += encoder.encode(["word", "meaning", "example", "exampleTranslation", "note"].map(k => card[k] ?? "").join("")).length;
        if (cards.length >= Math.min(50000, limits.cards ?? Infinity) || total > Math.min(64 * 1024 * 1024, limits.cleanBytes ?? Infinity)) fail("limit");
        cards.push(card);
    }
    return { cards, skipped };
}

export function readText(bytes, options = {}) {
    if (bytes.length > 64 * 1024 * 1024) fail("limit");
    let s;
    try { s = new TextDecoder("utf-8", { fatal: true }).decode(bytes); } catch { fail("invalidEncoding"); }
    const directives = Object.create(null);
    let offset = 0;
    while (s[offset] === "#") {
        const end = s.indexOf("\n", offset);
        const line = s.slice(offset + 1, end < 0 ? s.length : end).replace(/\r$/, "");
        const split = line.indexOf(":");
        if (split >= 0) {
            const key = trimSpace(line.slice(0, split)).toLowerCase();
            const value = line.slice(split + 1);
            directives[key] = key === "separator" && (value === " " || value === "\t") ? value : trimSpace(value);
        }
        offset = end < 0 ? s.length : end + 1;
    }
    const first = s.slice(offset, s.indexOf("\n", offset) < 0 ? s.length : s.indexOf("\n", offset));
    const delimiters = { tab: "\t", comma: ",", semicolon: ";", pipe: "|", space: " ", colon: ":" };
    const sep = options.separator ?? (directives.separator !== undefined ? (delimiters[directives.separator.toLowerCase()] ?? directives.separator)
        : ["\t", ",", ";"].find(c => first.includes(c)));
    if (sep == null && directives.separator === undefined) fail("needsTwoColumns");
    if (!Object.values(delimiters).includes(sep)) fail("invalidSeparator");
    const metadata = {};
    for (const key of ["guid", "deck", "notetype", "tags"]) metadata[key] = /^[+]?\d+$/.test(directives[key + " column"]?.trim() ?? "") ? Number(directives[key + " column"].trim()) - 1 : -1;
    const columns = row => row.filter((_, i) => !Object.values(metadata).includes(i));
    const notes = [], types = Object.create(null), sections = new Set();
    let typeCount = 0;
    let row = [], field = "", quoted = false, closed = false, header = options.header;
    let names = directives.columns?.split(sep);
    function finishField() {
        if (field.length > 65536 || row.length === 128) fail("limit");
        if (encoder.encode(field).length > 65536) fail("limit");
        row.push(field);
        field = "";
        closed = false;
    }
    function finishRow() {
        finishField();
        if (header) { names = row; header = false; }
        else if (row.length > 1 || row[0]) {
            const type = row[metadata.notetype] || directives.notetype || "Text", fields = columns(row);
            const section = row[metadata.deck] || directives.deck || "Imported deck";
            sections.add(section);
            if (!Object.hasOwn(types, type)) {
                if (++typeCount > 512) fail("limit");
                types[type] = { id: type, name: type, fields: names ? columns(names) : fields.map((_, i) => String(i + 1)) };
            }
            if (sections.size > 512) fail("limit");
            notes.push({ noteId: null, notetypeId: type, fields, sections: [{ id: section, name: section }], guid: row[metadata.guid] || null });
            if (notes.length > Math.min(100000, options.limits?.notes ?? Infinity)) fail("limit");
        }
        row = [];
    }
    for (let i = offset; i < s.length; i++) {
        const c = s[i];
        if (quoted) {
            if (c !== '"') field += c;
            else if (s[i + 1] === '"') { field += c; i++; }
            else { closed = true; quoted = false; }
        } else if (c === sep) finishField();
        else if (c === "\r" || c === "\n") {
            if (c === "\r" && s[i + 1] === "\n") i++;
            finishRow();
        } else if (closed) fail("invalidQuoting");
        else if (c === '"' && !field) quoted = true;
        else field += c;
        if (field.length > 65536) fail("limit");
    }
    if (quoted) fail("invalidQuoting");
    if (row.length || field || closed) finishRow();
    return { notes, types, html: options.html ?? directives.html?.toLowerCase() === "true" };
}
