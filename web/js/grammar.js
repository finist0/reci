// The reference of a deck: how its text is shown, the same on every platform (data/Grammar.kt,
// ReciCore Grammar.swift). Pure functions of the deck's languages and the settings, checked
// against tests/grammar-text.json.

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
