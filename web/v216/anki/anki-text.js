import { entities } from "./anki-entities.js";
import { visibleText, markOpen, markClose } from "./anki-html.js";
import { fail } from "./anki-error.js";
const encoder = new TextEncoder();

const trimSpace = s => s.replace(/^\p{White_Space}+|\p{White_Space}+$/gu, "");

// With marks, the bold and underlined words stay between markOpen and markClose.
export function cleanField(source, html, marks = false) {
    if (source.length > 65536 || encoder.encode(source).length > 65536) fail("limit");
    let s = source.replace(/\[sound:[^\]\n]*\]/gi, "");
    if (marks) s = s.replace(unmark, "");
    if (html) {
        s = visibleText(s, false, marks)
            .replace(/&(#x[\da-f]+|#\d+|[a-z][a-z0-9]*);/gi, (all, name) => {
                if (!name.startsWith("#")) return entities.get(name) ?? all;
                const n = name[1].toLowerCase() === "x" ? parseInt(name.slice(2), 16) : Number(name.slice(1));
                // U+0001 to U+0003 are the reader's own marks.
                if (n >= 1 && n <= 3) return "";
                return n > 0 && n <= 0x10ffff && !(n >= 0xd800 && n <= 0xdfff) ? String.fromCodePoint(n) : "\uFFFD";
            });
    }
    // U+0001 marks the structure of a dictionary entry (importedSenses): only the reader writes it.
    s = s.replaceAll("\u0001", "");
    return trimSpace(html ? s.replace(/(?:\r?\n[ \t]*){2,}/g,"\n") : s);
}

const flat = (html, marks = false) => cleanField(html, true, marks).replace(/\s*\n\s*/g, " ");
const unmark = /[\u0002\u0003]/g;
const starred = s => s.replace(/\*([^*\s](?:[^*]*[^*\s])?)\*/g, markOpen + "$1" + markClose);
// Each example of a dictionary entry stands alone: a mark it leaves open closes at its end.
function balanced(s) {
    let depth = 0, out = "";
    for (const c of s) {
        if (c === markClose && !depth) continue;
        if (c === markOpen) depth++;
        else if (c === markClose) depth--;
        out += c;
    }
    return out + markClose.repeat(depth);
}
const escapeMarks = s => s.replace(/[\\[\]]/g, "\\$&");
const wordChar = /[\p{L}\p{M}\p{N}]/u;
const wordAt = (s, i) => i >= 0 && i < s.length && wordChar.test(String.fromCodePoint(s.codePointAt(i)));

// An example marks the headword as built-in cards do, "[x]": where the deck made it bold,
// underlined or *starred*, and in a line without such marks where the headword stands as it is,
// a whole word in any case. The deck's own brackets and backslashes are escaped.
export function markExamples(text, head) {
    const word = escapeMarks(head).toLowerCase();
    // A mark across a line break goes on in the next line: an example a line.
    let depth = 0;
    return text.split("\n").map(line => {
        let out = "", inner = "", marked = false;
        const flush = () => {
            const core = trimSpace(inner), at = inner.indexOf(core);
            out += core ? inner.slice(0, at) + "[" + core + "]" + inner.slice(at + core.length) : inner;
            marked ||= !!core;
            inner = "";
        };
        for (const c of starred(line)) {
            if (c === markOpen) depth++;
            else if (c === markClose) { if (depth && !--depth) flush(); }
            else if (depth) inner += escapeMarks(c);
            else out += escapeMarks(c);
        }
        if (depth) flush();
        // A deck that sets the whole example in bold marks no word in it.
        const whole = markedParts(out);
        if (whole.length === 1 && whole[0][1]) out = escapeMarks(whole[0][0]);
        else if (marked) return out;
        if (!word) return out;
        for (let i = 0; i + word.length <= out.length; i++) {
            const before = i > 0 && wordAt(out, i - (i > 1 && /[\udc00-\udfff]/.test(out[i - 1]) ? 2 : 1));
            if (!before && !wordAt(out, i + word.length) && out.slice(i, i + word.length).toLowerCase() === word)
                return out.slice(0, i) + "[" + out.slice(i, i + word.length) + "]" + out.slice(i + word.length);
        }
        return out;
    }).join("\n");
}

const inside = (html, tag) => [...html.matchAll(new RegExp("<" + tag + "\\b[^>]*>([\\s\\S]*?)</" + tag + ">", "gi"))].map(m => m[1]);

// A meaning keeps the structure of a dictionary entry in its lines, marked by
// a control character no deck editor types: a line that starts with it names
// the part of speech of the senses below, and a sense line that has it inside
// ends with a note, shown under the sense. A meaning without it is split into
// senses at line breaks, semicolons and sense numbers. Numbers count only in a
// list that starts with "1." or "1)" on a line of its own: "Pos. 2)" or a year
// inside a rule or sentence is text.
const senseMark = "\u0001";
export function importedSenses(text) {
    if (!text.includes(senseMark)) {
        const separator = /(?:^|\n)[ \t]*1[.)]\s/.test(text) ? /(?:(?:^|[;\s]+)\d{1,2}[.)]\s+|[;\n]+)/u : /[;\n]+/u;
        const senses = text.split(separator).map(s => s.trim()).filter(Boolean);
        return (senses.length ? senses : [text]).map(s => ({text:s, label:"", note:""}));
    }
    const senses = [];
    let label = "";
    for (const line of text.split("\n")) {
        const at = line.indexOf(senseMark);
        if (at === 0) { label = line.slice(1); continue; }
        senses.push(at < 0 ? {text:line, label, note:""} : {text:line.slice(0, at), label, note:line.slice(at + 1)});
        label = "";
    }
    return senses;
}
// "[x]" marks the headword inside an example sentence, as [text, marked] parts. A backslash keeps
// the next character as it is: an imported example escapes its own brackets so.
export function markedParts(text) {
    const parts = [];
    let part = "", marked = false;
    const close = from => {
        for (let i = from; i < text.length; i++) {
            if (text[i] === "\\") i++;
            else if (text[i] === "]") return true;
        }
        return false;
    };
    for (let i = 0; i < text.length; i++) {
        const c = text[i];
        if (c === "\\" && i + 1 < text.length) part += text[++i];
        else if (!marked && c === "[" && close(i + 1) || marked && c === "]") {
            if (part || marked) parts.push([part, marked]);
            part = "";
            marked = !marked;
        } else part += c;
    }
    if (part) parts.push([part, false]);
    return parts;
}

export const plainExample = text => markedParts(text).map(p => p[0]).join("");

// The names of the card roles, in the order of a mapping's fields.
export const roleLabels = ["Слово","Перевод","Пример","Перевод примера","Примечание"];

// The note as the deck holds it, for a report of a card read wrong: each field after its name,
// without the control characters the feedback server refuses. A longer note keeps its start and
// its end, where a dictionary export has its glosses and its examples.
export const rawLimit = 16384;
export function rawNote(names, fields) {
    const text = fields.map((f, i) => (names[i] ?? String(i + 1)) + ": " + f).join("\n")
        .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, "");
    if (text.length <= rawLimit) return text;
    const head = text.slice(0, 12288).replace(/[\ud800-\udbff]$/, "");
    return head + "\n…\n" + text.slice(text.length - (rawLimit - 12288 - 3)).replace(/^[\udc00-\udfff]/, "");
}

// The senses on one line, as a preview of the deck shows them.
export const senseLine = text => importedSenses(text).map(s => s.text).join("; ");

// The gloss block of a dictionary export: a main gloss, then part-of-speech
// lines, each followed by bold glosses and a line of Cyrillic synonyms, then
// the headword underlined and its glosses again.
function glosses(block) {
    const main = [], groups = [];
    let group = null, gloss = false;
    for (const line of block.split("\n")) {
        const plain = flat(line), bold = inside(line, "b").map(flat).filter(Boolean);
        if (!plain || /<u\b/i.test(line) && !bold.length) { if (plain) group = null; gloss = false; continue; }
        if (bold.length) {
            if (group) group.push(plain);
            else for (const b of bold) if (!main.some(m => m.toLowerCase() === b.toLowerCase())) main.push(b);
            gloss = true;
            continue;
        }
        if (!/[\u0400-\u052f]/.test(plain)) groups.push(group = [senseMark + plain]);
        else if (gloss && group) group[group.length - 1] += senseMark + plain;
        gloss = false;
    }
    return [...(main.length ? [main.join(", ")] : []), ...groups.filter(g => g.length > 1).flat()];
}

// A dictionary export (a gloss block in <pre>, a Wiktionary page, a list of
// "sentence (translation)" lines, parted by rules) cleaned line by line numbers
// every heading, headword and example as a sense. Keep the glosses as senses,
// the usage examples as [sentence, translation] pairs and drop the rest.
// Wiktionary definitions count only without a gloss block; its second copy, in
// the other script, is left out. Null for a field without rules or these parts.
function dictionaryEntry(field) {
    if (!/<hr\b/i.test(field)) return null;
    const source = visibleText(field, true);
    if (!/<hr\b/i.test(source)) return null;
    // A gloss block ends with its underlined headword; a code block between
    // rules is no gloss block and reads as before.
    const pre = inside(source, "pre")[0], start = source.indexOf("mw-parser-output");
    const block = pre !== undefined && /<u\b/i.test(pre) ? pre : undefined;
    let wiki = "";
    if (start >= 0) {
        const end = source.slice(start).search(/<hr\b/i);
        wiki = source.slice(start, end < 0 ? source.length : start + end);
    }
    const senses = block === undefined ? [] : glosses(block);
    if (!senses.length) senses.push(...inside(wiki, "ol").flatMap(ol => inside(ol, "li")).map(li => flat(li.replace(/<dl\b[\s\S]*?<\/dl>/gi, ""))).filter(Boolean));
    if (!senses.length) return null;
    const examples = [];
    for (const dd of inside(wiki, "dd")) {
        const [sentence, translation] = flat(dd, true).split("\u2015").map(trimSpace);
        if (sentence && translation) examples.push([balanced(sentence), translation.replace(unmark, "")]);
    }
    const cut = [...source.matchAll(/<hr\b/gi)].at(-1)?.index ?? -1, tail = cut < 0 ? "" : source.slice(cut);
    if (cut >= 0 && !tail.includes("mw-parser-output")) {
        for (const li of inside(tail, "li")) {
            const m = /^(.*?\S)\s*\(([^()]+)\)\s*([.!?\u2026\u0002\u0003]*)$/u.exec(starred(flat(li, true)).replaceAll("*", ""));
            if (m) examples.push([balanced(m[1].replace(/^(\u0002?)["\u201c\u201e]\s*|\s*["\u201d](\u0003?)$/gu, "$1$2")), trimSpace(m[2].replace(unmark, "")) + m[3].replace(unmark, "")]);
        }
    }
    return {senses, examples};
}

// Language names by tag, in English, German, Serbian, Russian and the language
// itself: they name a field, a deck or a text-to-speech hint.
export const aliases = {
    en: "english englisch engleski английский",
    fr: "french français francuski французский",
    de: "german deutsch nemački немецкий",
    ru: "russian russisch русский ruski",
    sr: "serbian српски srpski сербский",
    bs: "bosnian bosanski боснийский",
    hr: "croatian hrvatski хорватский",
    bg: "bulgarian български болгарский",
    uk: "ukrainian українська украинский",
    es: "spanish español španski испанский",
    it: "italian italiano итальянский",
    pt: "portuguese português португальский",
    pl: "polish polski польский",
    tr: "turkish türkçe турецкий",
};
const languageNames = new Map(Object.entries(aliases).flatMap(([tag, names]) => names.split(" ").map(name => [name, tag])));
const roleWords = new Map(Object.entries({word: "word", wort: "word", term: "word", vocab: "word", vocabulary: "word",
    meaning: "meaning", translation: "meaning", definition: "meaning",
    ex: "example", example: "example", examples: "example", sentence: "example", sentences: "example", satz: "example", beispiel: "example"}));

// The language and role a field name states: "de1", "German", "WordDE",
// "Example_EN", "English Translation". Null when a word of the name is neither.
function fieldLanguage(name) {
    const tokens = [];
    let token = "", lower = false;
    for (const c of name.trim()) {
        if ("\t\n\r _-".includes(c)) { tokens.push(token); token = ""; lower = false; continue; }
        const upper = c !== c.toLowerCase();
        if (upper && lower) { tokens.push(token); token = ""; }
        token += c;
        lower = c !== c.toUpperCase();
    }
    tokens.push(token);
    let lang = "", role = "";
    for (const t of tokens.map(t => t.toLowerCase().replace(/[0-9]+$/, "")).filter(Boolean)) {
        const l = languageNames.get(t) ?? (Object.hasOwn(aliases, t) ? t : "");
        if (l && !lang) lang = l;
        else if (roleWords.has(t) && (!role || role === roleWords.get(t))) role = roleWords.get(t);
        else return null;
    }
    return lang || role ? {lang, role} : null;
}

// Roles from the languages field names state. The learned language is the one
// of a word field, else the other one of a meaning field, else the other one of
// the only tagged example beside an untagged one, else the first of several
// tagged examples, else the first of several tagged plain fields. A tagged
// meaning field beside a plain one of its language translates the example.
function languageRoles(fields, usable) {
    const info = fields.map(fieldLanguage);
    const tagged = info.flatMap((f, i) => f?.lang ? [i] : []);
    const langs = list => [...new Set(list.map(i => info[i].lang))];
    const examples = tagged.filter(i => info[i].role === "example"), plain = tagged.filter(i => info[i].role !== "example");
    const untagged = info.findIndex(f => f && !f.lang && f.role === "example");
    let learned = info[tagged.find(i => info[i].role === "word")]?.lang ?? "";
    let native = info[tagged.find(i => info[i].role === "meaning")]?.lang ?? "";
    if (!learned && !native) {
        if (langs(examples).length === 1 && untagged >= 0) native = langs(examples)[0];
        else if (langs(examples).length > 1) learned = langs(examples)[0];
        else if (langs(plain).length > 1) learned = langs(plain)[0];
    }
    if (learned === native) native = "";
    learned ||= native ? langs(tagged).find(l => l !== native) ?? "" : "";
    native ||= learned ? langs(tagged).find(l => l !== learned) ?? "" : "";
    const find = (lang, roles, ok = () => true) => {
        for (const role of roles) {
            const i = lang ? tagged.find(i => info[i].lang === lang && info[i].role === role && ok(i)) : undefined;
            if (i !== undefined) return i;
        }
        return -1;
    };
    const word = find(learned, ["word", ""], i => usable.includes(i)), meaning = find(native, ["", "meaning"], i => usable.includes(i));
    let example = find(learned, ["example"]), translation = find(native, ["example"]);
    if (example < 0 && translation >= 0) example = untagged;
    if (translation < 0) translation = find(native, ["meaning"], i => i !== meaning);
    return {word, meaning, example, exampleTranslation: example < 0 ? -1 : translation};
}

export function suggestMapping(fields, sample = [], rows = []) {
    const names = fields.map(s => s.trim().toLowerCase().replace(/^example1_/,"example_"));
    const find = (...aliases) => aliases.filter(Boolean).map(n => names.indexOf(n)).find(i => i >= 0) ?? -1;
    let word = find("word", "expression", "term", "question", "front", "palabra", "单词", "слово");
    let meaning = find("meaning", "translation", "definition", "answer", "rule", "back", "significado", "释义", "释意", "中文", "解释", "перевод");
    const code = i => /^[a-z]{2}[0-9]*$/.test(names[i]) ? names[i].replace(/[0-9]+$/,"") : "";
    const usable = names.map((_,i) => i).filter(i =>
        !/^(?:id$|guid|note.?id|card.?id|chapter|kapitel|tag$|tags$|source|unit|lesson|audio|pos|ipa|example|ejemplo|phon|pinyin)/.test(names[i]) &&
        !/^[a-z]+[-_]?\d{3,}$/i.test((sample[i] ?? "").trim()) &&
        !(i !== word && i !== meaning && rows.length >= 8 && new Set(rows.map(r => r[i])).size <= rows.length / 4));
    if (!usable.includes(meaning)) meaning = -1;
    const stated = languageRoles(fields, usable);
    if (!usable.includes(word) && stated.word >= 0 && stated.word !== meaning) word = stated.word;
    if (meaning < 0 && stated.meaning >= 0 && stated.meaning !== word) meaning = stated.meaning;
    if (!usable.includes(word)) word = usable.find(i => i !== meaning && code(i)) ?? usable.find(i => i !== meaning) ?? -1;
    if (meaning < 0) {
        const script = s => /[\u3400-\u9fff]/.test(s) ? 2 : /[\u0400-\u052f]/.test(s) ? 3 : /[a-z]/i.test(s) ? 1 : 0;
        const from = script((sample[word] ?? "").slice(0,256));
        const rank = i => {
            const text = (sample[i] ?? "").slice(0,256).trim();
            if (/phon|pinyin|音标|音標|拼音|posabbr|^pos|audio|example|ejemplo|ipa|pronunciation/.test(names[i])) return -1;
            return (code(i) ? 8 : 0) + (from && script(text) && script(text) !== from ? 4 : 0) +
                (text.split(/\s+/).length > 2 ? 1 : 0);
        };
        meaning = usable.filter(i => i !== word).sort((a,b) => rank(b)-rank(a))[0] ?? -1;
    }
    const examples = names.filter(n => /^example_[a-z]{2}$/.test(n));
    const result = { word, meaning }, named = stated.example >= 0 && stated.example !== word && stated.example !== meaning;
    for (const [role, i] of [["example", named ? stated.example : find("example_"+code(word),"example", "sentence", "ejemplo", "пример",examples.find(n => n !== "example_"+code(meaning)))],
        ["exampleTranslation", named ? stated.exampleTranslation : find("example_"+code(meaning),"example translation", "sentence translation", "ejemplozh", "examplezh", "例句翻译",examples.find(n => n !== (code(word) ? "example_"+code(word) : examples[0])))],
        ["note", find("note", "notes", "comment", "extra")]]) {
        if (i >= 0 && i !== word && i !== meaning) result[role] = i;
    }
    return result;
}

// What the review screens show before any note is converted: the sections, and
// per note type the number of notes and the first rows for field suggestions.
export class Summary {
    sections = new Map();
    notes = new Map();
    rows = new Map();
    size = 0;
    add(n) {
        this.size++;
        for (const s of n.sections) this.sections.set(s.id, s.name);
        this.notes.set(n.notetypeId, (this.notes.get(n.notetypeId) ?? 0) + 1);
        if (!this.rows.has(n.notetypeId)) this.rows.set(n.notetypeId, []);
        const rows = this.rows.get(n.notetypeId);
        if (!n.oversized && rows.length < 32) rows.push(n.fields);
    }
}

export function suggestType(source,type) {
    const rows = source.summary.rows.get(type.id) ?? [];
    return suggestMapping(type.fields,rows[0],rows);
}

// Converts the notes one at a time. select() may drop a note or narrow its
// sections; each() sees every selected note with its card, or null when skipped.
// Without keep the cards are not collected.
export function mapNotes(source, mappings = {}, limits = {}, progress, { select = n => n, each, keep = true } = {}) {
    const cards = [], skipped = { cloze: 0, emptyAfterMedia: 0, emptyRequired: 0, mediaReferences: 0 };
    let total = 0, count = 0;
    const defaults = new Map(Object.entries(source.types).filter(([id]) => !Object.hasOwn(mappings,id)).map(([type, fields]) => [type, suggestType(source,fields)]));
    let done = 0;
    const size = source.summary.size;
    function convert(n) {
        const m = Object.hasOwn(mappings, n.notetypeId) ? mappings[n.notetypeId] : defaults.get(n.notetypeId);
        if (!m) return null;
        if (n.oversized) { skipped.oversized = (skipped.oversized ?? 0)+1; return null; }
        if (m.word < 0 || m.meaning < 0 || m.word === m.meaning || !Number.isInteger(m.word) || !Number.isInteger(m.meaning)) fail("invalidMapping");
        if (n.cloze || [m.word, m.meaning].some(i => /\{\{c\d+::/i.test(n.fields[i] ?? ""))) {
            skipped.cloze++;
            return null;
        }
        const media = i => {
            const field = n.fields[i] ?? "";
            return (field.match(/\[sound:[^\]\n]*\]/gi) ?? []).length +
                (source.html ? (field.match(/<(?:img|video|audio)\b/gi) ?? []).length : 0);
        };
        for (const i of new Set(Object.values(m))) skipped.mediaReferences += media(i);
        const card = { noteId: n.noteId, notetypeId: n.notetypeId, guid: n.guid, sections: n.sections };
        const entry = source.html ? dictionaryEntry(n.fields[m.meaning] ?? "") : null;
        for (const role of ["word", "meaning", "example", "exampleTranslation", "note"]) {
            const column = m[role];
            if (column == null || entry && role === "meaning") continue;
            const text = cleanField(n.fields[column] ?? "", source.html, role === "example");
            const field = source.types[n.notetypeId].fields[column];
            card[role] = source.readingFields?.[n.notetypeId]?.has(field)
                ? text.replace(/ ?([\u3400-\u9fff\u3005]+)\[[\u3041-\u30ff]+\]/gu, "$1") : text;
        }
        // German textbooks mark an umlaut plural as "der Bahnhof, ¨-e"; decks typed
        // without the ¨ key put a straight quote there.
        card.word = card.word.replace(/(,[ \t]*)"-/g, "$1\u00a8-");
        if (entry) {
            card.meaning = entry.senses.join("\n");
            if (m.example == null && m.exampleTranslation == null && entry.examples.length) {
                card.example = entry.examples.map(e => e[0]).join("\n");
                card.exampleTranslation = entry.examples.map(e => e[1]).join("\n");
            }
        }
        if (card.example) card.example = markExamples(card.example, card.word);
        if (!card.word || !card.meaning) {
            if ((!card.word && media(m.word)) || (!card.meaning && media(m.meaning))) skipped.emptyAfterMedia++;
            else skipped.emptyRequired++;
            return null;
        }
        total += encoder.encode(["word", "meaning", "example", "exampleTranslation", "note"].map(k => card[k] ?? "").join("")).length;
        if (count++ >= Math.min(50000, limits.cards ?? Infinity) || total > Math.min(64 * 1024 * 1024, limits.cleanBytes ?? Infinity)) fail("limit");
        return card;
    }
    source.scan(original => {
        if (++done % 256 === 0 || done === size) progress?.(done,size);
        const n = select(original);
        if (!n) return;
        const card = convert(n);
        if (card && keep) cards.push(card);
        each?.(n, card);
    });
    return { cards, skipped };
}

// The first pass checks the text and summarises it; every later pass parses the
// decoded text again and hands over one note at a time.
export function readText(bytes, options = {}) {
    if (bytes.length > 64 * 1024 * 1024) fail("limit");
    let s;
    try { s = new TextDecoder("utf-8", { fatal: true }).decode(bytes); } catch { fail("invalidEncoding"); }
    const summary = new Summary();
    const { types, html } = parseText(s, options, n => summary.add(n));
    return { summary, types, html, scan: each => parseText(s, options, each) };
}

function parseText(s, options, each) {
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
    const types = Object.create(null), sections = new Set();
    let typeCount = 0, notes = 0, kept = 0;
    let row = [], field = "", quoted = false, closed = false, header = options.header;
    let names = directives.columns?.split(sep);
    let oversized = false;
    function append(c) { if (field.length <= 65536) field += c; }
    function finishField() {
        if (row.length === 128) fail("limit");
        if (field.length > 65536 || encoder.encode(field).length > 65536) {
            oversized = true;
            row.push("");
        } else row.push(field);
        field = "";
        closed = false;
    }
    function finishRow() {
        finishField();
        if (header) { if (oversized) fail("limit"); names = row; header = false; }
        else if (oversized || row.length > 1 || row[0]) {
            const type = row[metadata.notetype] || directives.notetype || "Text", fields = columns(row);
            const section = row[metadata.deck] || directives.deck || "Imported deck";
            sections.add(section);
            if (!Object.hasOwn(types, type)) {
                if (++typeCount > 512) fail("limit");
                types[type] = { id: type, name: type, fields: names ? columns(names) : fields.map((_, i) => String(i + 1)) };
            }
            if (sections.size > 512) fail("limit");
            if (!oversized) kept++;
            if (++notes > Math.min(100000, options.limits?.notes ?? Infinity)) fail("limit");
            each({ noteId: null, notetypeId: type, fields:oversized ? [] : fields, oversized, sections: [{ id: section, name: section }], guid: row[metadata.guid] || null });
        }
        oversized = false;
        row = [];
    }
    for (let i = offset; i < s.length; i++) {
        const c = s[i];
        if (quoted) {
            if (c !== '"') append(c);
            else if (s[i + 1] === '"') { append(c); i++; }
            else { closed = true; quoted = false; }
        } else if (c === sep) finishField();
        else if (c === "\r" || c === "\n") {
            if (c === "\r" && s[i + 1] === "\n") i++;
            finishRow();
        } else if (closed) fail("invalidQuoting");
        else if (c === '"' && !field) quoted = true;
        else append(c);
    }
    if (quoted) fail("invalidQuoting");
    if (row.length || field || closed) finishRow();
    if (notes && !kept) fail("limit");
    return { types, html: options.html ?? directives.html?.toLowerCase() === "true" };
}
