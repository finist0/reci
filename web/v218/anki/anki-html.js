const hidden = new Set(["rt", "rp", "script", "style", "head", "title", "template", "iframe", "noscript", "object"]);
const breaks = new Set(["p", "br", "div", "li", "tr"]);
const emphasis = new Set(["b", "strong", "u"]);

// The no-break space an editor writes into an empty cell, before references are decoded.
const noBreak = ["\u00a0", "&nbsp;", "&#160;", "&#xa0;", "&#xA0;"];

// Work on the string itself. Even a detached browser document may resolve
// resource URLs. Quoted '>' is data until its matching quote is closed.
// With tags, the markup of the shown elements stays and only comments and
// hidden elements go, so that a parser of the markup sees what a card shows.
// Without tags, the cells of a table row stay apart: a conjugation table would
// otherwise read "ichbinwar".
// mark(name, close, markup) adds what it returns after each shown element; in a
// new cell it waits for the text of the cell, so that the dot stays out of it.
export const markOpen = "\u0002", markClose = "\u0003";
// The mark that puts bold and underlined text between markOpen and markClose.
export const emphasized = (name, close) => emphasis.has(name) ? (close ? markClose : markOpen) : "";
export function visibleText(s, tags = false, mark = null) {
    const out = [], suppressed = [];
    // The places of the whitespace since the last text, and the marks of a cell without text yet.
    let cell = false, written = false, spaces = [], held = [];
    for (let i = 0; i < s.length;) {
        if (s.startsWith("<!--", i)) {
            const end = s.indexOf("-->", i + 4);
            i = end < 0 ? s.length : end + 3;
            continue;
        }
        const declaration = s.startsWith("<!",i);
        if (!declaration && (s[i] !== "<" || !/[a-z]/i.test(s[i + (s[i + 1] === "/" ? 2 : 1)] ?? ""))) {
            if (!suppressed.length) {
                const space = "\t\n\f\r ".includes(s[i]) ? s[i] : "&\u00a0".includes(s[i]) ? noBreak.find(b => s.startsWith(b, i)) : undefined;
                if (!space) {
                    if (cell) out.push(" \u00b7 ", ...held);
                    cell = false;
                    written = true;
                    spaces = [];
                    held = [];
                    out.push(s[i]);
                } else {
                    if (!cell) spaces.push(out.push(space) - 1);
                    i += space.length;
                    continue;
                }
            }
            i++;
            continue;
        }
        const close = s[i + 1] === "/", at = i;
        i += close ? 2 : 1;
        const start = i;
        while (i < s.length && /[a-z0-9:-]/i.test(s[i])) i++;
        const name = s.slice(start, i).toLowerCase();
        let quote = "";
        while (i < s.length) {
            const c = s[i++];
            if (quote) { if (c === quote) quote = ""; }
            else if (c === "'" || c === '"') quote = c;
            else if (c === ">") break;
        }
        if (hidden.has(name)) {
            if (close && suppressed.at(-1) === name) suppressed.pop();
            if (!close) suppressed.push(name);
        } else if (!suppressed.length) {
            if (tags) out.push(s.slice(at, i));
            else if (breaks.has(name)) {
                out.push(...held, "\n");
                cell = written = false;
                spaces = [];
                held = [];
            } else if (!close && (name === "td" || name === "th")) {
                // The indentation of a pretty-printed row and the blank cells go.
                if (spaces.length) {
                    let to = spaces[0], next = 0;
                    for (let k = to; k < out.length; k++) if (k === spaces[next]) next++; else out[to++] = out[k];
                    out.length = to;
                }
                spaces = [];
                cell = written;
            }
            const text = mark?.(name, close, s.slice(at, i));
            if (text) (cell && (!close || held.length) ? held : out).push(text);
        }
    }
    return out.concat(held).join("");
}
