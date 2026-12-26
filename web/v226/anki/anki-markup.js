// The simple formatting an imported card keeps (AnkiMarkup.kt, AnkiMarkup.swift).
// The meaning and the note of a card store it as control characters no deck
// editor types: bold and italic open and close, a link is its target, its text
// and an end, and a line of the note may start as an item of a list: BULLET, or
// the number of the item in binary, NUMBERED for 1 and BULLET for 0. Only the
// card itself shows them; everything else reads plainText().
export const BOLD = "\u0002", UNBOLD = "\u0003", ITALIC = "\u0004", UNITALIC = "\u0005";
export const LINK = "\u0006", LINK_TEXT = "\u001f", LINK_END = "\u0007", BULLET = "\u0010", NUMBERED = "\u0011";
export const MARKERS = /[\u0002-\u0007\u0010\u0011\u001f]/;

const isMarker = c => MARKERS.test(c);

// The text a card shows, without its marks and link targets.
export function plainText(s) {
    if (!MARKERS.test(s)) return s;
    let out = "", target = false;
    for (let i = 0; i < s.length; i++) {
        const c = s[i];
        if (c === LINK) target = true;
        else if (c === LINK_TEXT) target = false;
        else if (!target && !isMarker(c)) out += c;
    }
    return out;
}

// s with only the shown characters of want left, want being what is left of
// its plain text once characters are taken out of it. The marks stay where they
// were among the characters kept.
export function keepShown(s, want) {
    let out = "", j = 0, target = false;
    for (let i = 0; i < s.length; i++) {
        const c = s[i];
        if (c === LINK) target = true;
        else if (c === LINK_TEXT) target = false;
        if (target || isMarker(c)) out += c;
        else if (j < want.length && want[j] === c) { out += c; j++; }
    }
    return out;
}

// The runs of one line: each with its text, its style and the target of its link.
export function textRuns(s) {
    const runs = [];
    let bold = false, italic = false, link = null, target = null, text = "";
    const flush = () => {
        if (text) runs.push({text, bold, italic, link});
        text = "";
    };
    for (let i = 0; i < s.length; i++) {
        const c = s[i];
        if (target !== null && c !== LINK_TEXT) { target += c; continue; }
        switch (c) {
        case BOLD: case UNBOLD: flush(); bold = c === BOLD; break;
        case ITALIC: case UNITALIC: flush(); italic = c === ITALIC; break;
        case LINK: flush(); target = ""; break;
        case LINK_TEXT: link = target; target = null; break;
        case LINK_END: flush(); link = null; break;
        case BULLET: case NUMBERED: break;
        default: text += c;
        }
    }
    flush();
    return runs;
}

const itemMark = /^[\u0010\u0011]+/;
export const numbered = n => n.toString(2).replaceAll("1", NUMBERED).replaceAll("0", BULLET);

// The items of the lists of a note with their bullets and numbers as text.
export function listed(s) {
    return s.split("\n").map(line => {
        const item = itemMark.exec(line)?.[0];
        if (!item) return line;
        const n = [...item].reduce((n, c) => n * 2 + (c === NUMBERED ? 1 : 0), 0);
        return (item[0] === BULLET ? "• " : n + ". ") + line.slice(item.length).replace(/^[ \t]+/, "");
    }).join("\n");
}

// s, whose styles close in each line, with the marks of its blank lines gone,
// but for that of an item whose text starts in a line below, as <li><p> does.
export function withoutBlankMarks(s) {
    let item = "";
    return s.split("\n").map(line => {
        const own = itemMark.exec(line)?.[0] ?? "", plain = plainText(line);
        item = own || item;
        if (!/\P{White_Space}/u.test(plain)) return plain;
        const out = item + line.slice(own.length);
        item = "";
        return out;
    }).join("\n");
}

// s with one character for each whole link, and the links.
function maskedLinks(s) {
    const links = [];
    let out = "", at = 0;
    for (let i = s.indexOf(LINK); i >= 0; i = s.indexOf(LINK, at)) {
        const mid = s.indexOf(LINK_TEXT, i), end = mid < 0 ? -1 : s.indexOf(LINK_END, mid);
        if (end < 0) break;
        out += s.slice(at, i) + "\u0012";
        links.push(s.slice(i, at = end + 1));
    }
    return [out + s.slice(at), links];
}

const uncut = (s, cuts) => [...cuts, [s.length]].map(([end], i) => s.slice(i ? cuts[i - 1][1] : 0, end));

// Splits a meaning into its senses where cutsOf(text) cuts its plain text, as
// [start, end) in order, so a mark around a sense number does not hide it: a link is never cut,
// and a style open at the end of a sense goes on in the next one. Each sense
// closes its styles.
export function splitRich(s, cutsOf) {
    if (!MARKERS.test(s)) return uncut(s, cutsOf(s));
    // Earlier versions stored a deck's own U+0012, which is no link here.
    const [masked, links] = maskedLinks(s.replaceAll("\u0012", ""));
    const cuts = cutsOf(masked.replace(/[\u0002-\u0005]/g, ""));
    const parts = [];
    let piece = "", bold = false, italic = false, inBold = false, inItalic = false, at = 0, cut = 0, link = 0;
    // Writes the marks between the style of the text written last and this one.
    const style = (b, i) => {
        piece += (inItalic && !i ? UNITALIC : "") + (inBold && !b ? UNBOLD : "") + (b && !inBold ? BOLD : "") + (i && !inItalic ? ITALIC : "");
        inBold = b;
        inItalic = i;
    };
    const close = () => { style(false, false); parts.push(piece); piece = ""; };
    for (const c of masked.split("")) {
        if (c === BOLD || c === UNBOLD) { bold = c === BOLD; continue; }
        if (c === ITALIC || c === UNITALIC) { italic = c === ITALIC; continue; }
        if (at === cuts[cut]?.[0]) close();
        const text = !(at >= cuts[cut]?.[0]);
        at++;
        if (at === cuts[cut]?.[1]) cut++;
        if (!text) continue;
        style(bold, italic);
        if (c !== "\u0012") { piece += c; continue; }
        const whole = links[link++];
        piece += whole;
        for (const m of whole) {
            if (m === BOLD || m === UNBOLD) bold = inBold = m === BOLD;
            else if (m === ITALIC || m === UNITALIC) italic = inItalic = m === ITALIC;
        }
    }
    close();
    return parts;
}

// The key a word is found by among the headwords of an imported deck: the
// headword up to a comma, a semicolon, a bracket or a slash, folded. An
// inflected form or a word without the article of its headword is no match.
export const headKey = (word, lang, fold) => fold(word.split(/[,;(/]/)[0], lang);

// The words of an example: letters with their marks and the hyphens inside a
// word, as Lemmas.pieces takes them, each with where it is in the text.
export function textWords(s) {
    const out = [], letter = /[\p{L}\p{M}]/u;
    let start = -1;
    for (let i = 0; i < s.length;) {
        const cp = s.codePointAt(i), size = cp > 0xffff ? 2 : 1, ch = s.slice(i, i + size);
        const inside = letter.test(ch) || ch === "-" && start >= 0 && letter.test(String.fromCodePoint(s.codePointAt(i + 1) ?? 32));
        if (inside && start < 0) start = i;
        if (!inside && start >= 0) { out.push({start, end: i, word: s.slice(start, i)}); start = -1; }
        i += size;
    }
    if (start >= 0) out.push({start, end: s.length, word: s.slice(start)});
    return out;
}

// The cards of each imported deck by headKey, for its links and the words of
// its examples. A word opens the first card it is the headword of, never the
// card it is on. It is made in slices, as folding the headwords of a large deck
// in one go would hold up a tap: step(ms) goes on for about ms milliseconds and
// tells whether it is done.
export class ImportedIndex {
    #decks = new Map();
    #words;
    #next = 0;
    constructor(words, lang, fold) {
        this.lang = lang;
        this.fold = fold;
        this.#words = words;
    }

    step(ms) {
        const end = performance.now() + ms;
        for (; this.#next < this.#words.length; this.#next++) {
            if (this.#next % 32 === 0 && performance.now() > end) return false;
            const w = this.#words[this.#next];
            if (!w.family) continue;
            const key = headKey(w.cyr, this.lang, this.fold);
            if (!key) continue;
            let deck = this.#decks.get(w.family);
            if (!deck) this.#decks.set(w.family, deck = new Map());
            const keys = deck.get(key);
            if (keys) { if (keys.length < 2) keys.push(w.key); } else deck.set(key, [w.key]);
        }
        return true;
    }

    open(family, word, self) {
        const keys = this.#decks.get(family)?.get(headKey(word, this.lang, this.fold));
        return keys?.find(k => k !== self) ?? null;
    }
}
