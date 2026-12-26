// Translations of a word from Wiktionary, asked only when the user presses the button for it: the
// English edition for a word translated into English, the Russian one into Russian. Ported to
// data/Wiktionary.kt and ReciCore/Wiktionary.swift; tests/school-lists-wiktionary.json checks all three.
import { toLatin } from "./data.js";

const primary = tag => tag.toLowerCase().split("-")[0];
// Serbian has its entries under Serbo-Croatian too, and a Latin spelling in the Russian edition
// is often only under Croatian or Bosnian.
const languages = (learned, kind) => primary(learned) !== "sr" ? [primary(learned)] : kind === "rest" ? ["sh", "sr"] : ["sr", "sh", "hr", "bs"];

// The edition that translates into the language of the pair, or null when none is parsed.
export function source(learned, translation) {
    if (primary(learned) === primary(translation)) return null;
    if (primary(translation) === "en") return {host:"en.wiktionary.org", kind:"rest"};
    if (primary(translation) === "ru") return {host:"ru.wiktionary.org", kind:"wikitext"};
    return null;
}

// The titles asked for a word in turn: a Serbian word in Cyrillic also in Latin letters, which
// the editions use more.
export function titles(word, learned) {
    const latin = primary(learned) === "sr" ? toLatin(word).normalize("NFC") : word;
    return latin === word ? [word] : [word, latin];
}

export const requestURL = (src, title) => src.kind === "rest"
    ? `https://${src.host}/api/rest_v1/page/definition/${encodeURIComponent(title)}`
    : `https://${src.host}/w/api.php?action=parse&format=json&formatversion=2&redirects=1&prop=wikitext%7Crevid&origin=*&page=${encodeURIComponent(title)}`;

export const articleURL = (src, title) => `https://${src.host}/wiki/${encodeURIComponent(title.replaceAll(" ", "_"))}`;

const ENTITIES = {amp:"&", lt:"<", gt:">", quot:"\"", apos:"'", nbsp:" "};
const character = (code, all) => code <= 0x10FFFF ? String.fromCodePoint(code) : all;
const decode = text => text.replace(/&(?:#(\d+)|#x([0-9a-fA-F]+)|([a-z]+));/g, (all, dec, hex, name) =>
    dec ? character(Number(dec), all) : hex ? character(parseInt(hex, 16), all) : ENTITIES[name] ?? all);
const squeeze = text => text.trim().split(/\s+/).filter(Boolean).join(" ");
// A sense is one item of a row, whose senses are parted by semicolons.
const sense = text => squeeze(text.replaceAll(";", ","));

// HTML of the REST answer as text; bold, the word in an example, as the [ ] mark of a card.
function plain(html, mark) {
    const text = mark ? html.replace(/<b>/g, "\u0001").replace(/<\/b>/g, "\u0002") : html;
    return marked(decode(text.replace(/<[^>]*>/g, "")), mark);
}

// Text with the word of an example between \u0001 and \u0002: brackets of the text itself are
// dropped, as a card would show them as a mark.
const marked = (text, mark) => squeeze(text.replace(/[[\]]/g, "")).replace(/\u0001/g, mark ? "[" : "").replace(/\u0002/g, mark ? "]" : "");

// The senses of the first usable entries and the first example among them, or null. A
// definition that only names another form ("first-person singular of …") translates nothing.
function result(found) {
    const senses = [];
    let example = "", exampleTr = "";
    for (const f of found) {
        if (!f.sense || senses.includes(f.sense)) continue;
        senses.push(f.sense);
        if (!example && f.example) [example, exampleTr] = [f.example, f.exampleTr];
        if (senses.length === 3) break;
    }
    return senses.length ? {senses, example, exampleTr} : null;
}

export function parseRest(json, learned) {
    const code = languages(learned, "rest").find(c => Array.isArray(json[c]));
    if (!code) return null;
    const found = [];
    for (const entry of json[code]) for (const d of entry.definitions ?? []) {
        const definition = d.definition ?? "";
        if (definition.includes("form-of-definition")) continue;
        const e = (d.parsedExamples ?? []).find(x => x.example);
        found.push({sense:sense(plain(definition, false)), example:e ? plain(e.example, true) : "", exampleTr:e ? plain(e.translation ?? "", false) : ""});
    }
    return result(found);
}

const LINK = /\[\[(?:[^\]|]*\|)?([^\]]*)\]\]/g;

// Wikitext without templates and links; {{выдел|…}}, the word in an example, as the [ ] mark of
// a card. Links go first, as the marked word is often one.
function clean(wikitext, mark) {
    const text = wikitext.replace(LINK, "$1").replace(/\{\{выдел\|([^{}|]*)\}\}/g, "\u0001$1\u0002");
    let out = "", depth = 0;
    for (let i = 0; i < text.length; i++) {
        if (text.startsWith("{{", i)) { depth++; i++; }
        else if (depth && text.startsWith("}}", i)) { depth--; i++; }
        else if (!depth) out += text[i];
    }
    out = out.replace(/<ref[^>]*\/>|<ref[^>]*>[\s\S]*?<\/ref>|<[^>]*>/g, "").replace(/'{2,}/g, "");
    return marked(decode(out), mark);
}

// The parameters of the template starting at `at`: [positional, named].
function params(text, at) {
    const parts = [];
    let depth = 0, start = at + 2, i = at + 2;
    for (; i < text.length; i++) {
        if (text.startsWith("{{", i) || text.startsWith("[[", i)) { depth++; i++; }
        else if (text.startsWith("}}", i) || text.startsWith("]]", i)) {
            if (!depth && text[i] === "}") break;
            depth--; i++;
        } else if (!depth && text[i] === "|") { parts.push(text.slice(start, i)); start = i + 1; }
    }
    parts.push(text.slice(start, i));
    const positional = [], named = {};
    for (const p of parts.slice(1)) {
        const eq = p.indexOf("=");
        if (eq >= 0 && !p.slice(0, eq).includes("{")) named[p.slice(0, eq).trim()] = p.slice(eq + 1);
        else positional.push(p);
    }
    return [positional, named];
}

const HEADING = /^=\s*\{\{-([a-z]+)-(?:\|[^}]*)?\}\}\s*=\s*$/;

export function parseWikitext(json, learned) {
    if (!json.parse) return null;
    const lines = json.parse.wikitext.split("\n");
    const sections = new Map();
    let current = null;
    for (const line of lines) {
        const h = HEADING.exec(line);
        if (h) { current = sections.has(h[1]) ? null : []; if (current) sections.set(h[1], current); }
        else current?.push(line);
    }
    const code = languages(learned, "wikitext").find(c => sections.has(c));
    if (!code) return null;
    const found = [];
    let meaning = false;
    for (const line of sections.get(code)) {
        if (line.startsWith("=")) { meaning = /^=+\s*Значение\s*=+\s*$/.test(line); continue; }
        const item = meaning && /^#(?![#:*])(.*)$/.exec(line);
        if (!item) continue;
        const at = item[1].indexOf("{{пример");
        const [[text = ""], {перевод: tr = ""}] = at >= 0 ? params(item[1], at) : [[], {}];
        found.push({sense:sense(clean(item[1], false)), example:clean(text, true), exampleTr:clean(tr, false)});
    }
    return result(found);
}

// The translations of a word as {senses, example, exampleTr, url}, or null when the edition has
// none usable. Throws "network" when the site cannot be reached and "busy" when it asks to wait.
export async function lookUp(word, learned, translation, signal, get = fetch) {
    const src = source(learned, translation);
    for (const title of titles(word, learned)) {
        let response;
        try { response = await get(requestURL(src, title), {signal, credentials:"omit", referrerPolicy:"no-referrer"}); }
        catch (error) { if (signal?.aborted) throw error; throw Error("network"); }
        // 400 is a title the site cannot have, as one with a bracket or too long.
        if (response.status === 404 || response.status === 400) continue;
        if (response.status === 429) throw Error("busy");
        if (!response.ok) throw Error("network");
        const json = await response.json();
        // The Russian edition tells of an error in an answer of status 200.
        const code = json.error?.code;
        if (code === "missingtitle" || code === "invalidtitle") continue;
        if (code) throw Error(code === "ratelimited" ? "busy" : "network");
        const found = src.kind === "rest" ? parseRest(json, learned) : parseWikitext(json, learned);
        if (found) return {...found, url:articleURL(src, json.parse?.title ?? title)};
    }
    return null;
}
