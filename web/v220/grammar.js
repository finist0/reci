// The reference of a deck: how its text is shown and which topics a word card links to, the
// same on every platform (data/Grammar.kt, ReciCore Grammar.swift). Pure functions of the
// deck's languages and the settings, checked against tests/grammar-text.json and
// tests/grammar-links.json.

import { toLatin, showAccents, strip } from "./data.js";

// The language learned: the stress marks as the setting wants them, unless the article keeps
// them (the topic on stress), then Latin letters for Serbian.
const learned = (s, target, latin, accentMode, keep) => {
    const x = keep ? s : showAccents(s, accentMode);
    return latin && target === "sr" ? toLatin(x) : x;
};

// The deck's own language: Latin letters only where it is Serbian. Serbian quoted outside the
// braces (the Cyrillic column of the alphabet table in sr-en) stays as written.
const own = (s, native, latin) => (latin && native === "sr" ? toLatin(s) : s);

// A text of the reference as segments: k "p" for the deck's own language, "t" for the language
// learned ({...}), "e" for an ending ({stem|ending}); b for bold (**...**). An unclosed brace or
// bold runs to the end; empty segments are left out.
export function segments(text, target, native, latin, accentMode, keep) {
    const s = text ?? "", out = [];
    let bold = false, i = 0;
    const add = (k, t) => t && out.push({ k, t, b: bold });
    while (i < s.length) {
        if (s.startsWith("**", i)) {
            bold = !bold;
            i += 2;
        } else if (s[i] === "{") {
            let end = s.indexOf("}", i);
            if (end < 0) end = s.length;
            const inner = s.slice(i + 1, end), bar = inner.indexOf("|");
            const stem = bar < 0 ? inner : inner.slice(0, bar), ending = bar < 0 ? "" : inner.slice(bar + 1);
            add("t", learned(stem, target, latin, accentMode, keep));
            add("e", learned(ending, target, latin, accentMode, keep));
            i = end + 1;
        } else {
            const cands = [s.indexOf("**", i), s.indexOf("{", i)].filter(x => x >= 0);
            const next = cands.length ? Math.min(...cands) : s.length;
            add("p", own(s.slice(i, next), native, latin));
            i = next;
        }
    }
    return out;
}

// Titles of topics and groups as plain text: they may quote the language learned in braces.
export const title = (text, target, native, latin, accentMode, keep = false) =>
    segments(text, target, native, latin, accentMode, keep).map(x => x.t).join("");

// The two lines of an example: the field of the language learned, [...] kept for the
// highlight, then that of the deck's own language. A field of another deck is not read.
export const exLines = (block, target, native, latin, accentMode, keep) => [
    learned(block[target] ?? "", target, latin, accentMode, keep),
    own(block[native] ?? "", native, latin),
];

// What an example reads out: the line of the language learned as written, never in Latin
// letters, since the voice is that of the language learned.
export const say = (block, target) => strip((block[target] ?? "").replace(/[[\]]/g, ""));

// The gender of a noun from its grammar label, in the labels of any deck: m, f, n, pl for a
// plural-only noun of whatever gender, or "" when the label names none.
export function gender(gram) {
    const g = (gram ?? "").trim();
    if (g.endsWith("мн.") || g.endsWith("pl.")) return "pl";
    // The letters up to the first other sign: "свр." is an aspect, not "с." for neuter.
    const first = g.match(/^\p{L}*/u)[0];
    return first === "м" || first === "m" ? "m" : first === "ж" || first === "f" ? "f"
        : first === "ср" || first === "с" || first === "n" ? "n" : "";
}

function nounTopic(target, w) {
    const g = gender(w.gram);
    if (target === "ru") return g === "m" || g === "n" ? "noun-m-n" : g === "f" ? "noun-f" : "cases";
    return g === "m" ? "noun-m" : g === "n" ? "noun-n" : g === "f" && (w.cyr ?? "").endsWith("а") ? "noun-f-a"
        : g === "f" ? "noun-f-cons" : "cases";
}

const MOTION = new Set(["идти", "ходить", "ехать", "ездить", "нести", "носить", "вести", "водить", "везти", "возить",
    "бежать", "бегать", "лететь", "летать", "плыть", "плавать"]);

function serbian(w, table) {
    switch (w.pos) {
        case "noun": return table ? [] : [nounTopic("sr", w), "prepositions"];
        case "verb": return w.key === "бити" && !table ? ["biti", "perfect"] : [];
        case "prep": return ["prepositions", "cases"];
        case "pron": return table ? [] : ["pronouns", "clitics"];
        case "adj": return table ? [] : ["adjectives", "comparison"];
        case "num": return ["numbers"];
        case "part": case "conj": return ["clitics", "questions"];
        default: return [];
    }
}

function russian(w, table) {
    switch (w.pos) {
        case "noun": return table ? [] : [nounTopic("ru", w), "gen-plural"];
        case "verb": {
            if (w.key === "быть") return table ? [] : ["byt", "past"];
            const cyr = w.cyr ?? "";
            return [...(MOTION.has(w.key) ? ["motion"] : []), ...(cyr.endsWith("ся") || cyr.endsWith("сь") ? ["reflexive"] : [])];
        }
        case "prep": return ["prepositions", "cases"];
        case "pron": return table ? [] : ["pronouns", "possessive"];
        case "adj": return table ? [] : ["adjectives", "comparison"];
        case "num": return ["numbers"];
        case "part": case "conj": return w.key === "не" || w.key === "ни" ? ["negation"] : w.key === "ли" ? ["questions"] : [];
        default: return [];
    }
}

// The topics a word card links to, by the language learned: inline on the grammar line itself
// (the aspect of a verb), links under it, most specific first, and formsLinks under the table
// of forms of a noun. A word with a table (a noun, an adjective, a pronoun, бити, быть) links its
// topics from there. Only the topics the deck's reference has (has); a language with no rules links nothing.
export function links(target, w, table, has) {
    if (target !== "sr" && target !== "ru") return { inline: null, links: [], formsLinks: [] };
    const be = target === "sr" ? "бити" : "быть";
    const inline = w.pos === "verb" && w.key !== be && has("aspect") ? "aspect" : null;
    const ids = target === "sr" ? serbian(w, table) : russian(w, table);
    const forms = [...new Set([nounTopic(target, w), "cases", "prepositions"])];
    return { inline, links: ids.filter(has), formsLinks: forms.filter(has) };
}
