const hidden = new Set(["rt", "rp", "script", "style", "head", "title", "template", "iframe", "noscript", "object"]);
const breaks = new Set(["p", "br", "div", "li", "tr"]);
const emphasis = new Set(["b", "strong", "u"]);

// Work on the string itself. Even a detached browser document may resolve
// resource URLs. Quoted '>' is data until its matching quote is closed.
// With tags, the markup of the shown elements stays and only comments and
// hidden elements go, so that a parser of the markup sees what a card shows.
// With marks, bold and underlined text is put between markOpen and markClose.
// Without tags, the cells of a table row stay apart: a conjugation table would
// otherwise read "ichbinwar".
export const markOpen = "\u0002", markClose = "\u0003";
export function visibleText(s, tags = false, marks = false) {
    const out = [], suppressed = [];
    let cell = false, written = false;
    for (let i = 0; i < s.length;) {
        if (s.startsWith("<!--", i)) {
            const end = s.indexOf("-->", i + 4);
            i = end < 0 ? s.length : end + 3;
            continue;
        }
        const declaration = s.startsWith("<!",i);
        if (!declaration && (s[i] !== "<" || !/[a-z]/i.test(s[i + (s[i + 1] === "/" ? 2 : 1)] ?? ""))) {
            if (!suppressed.length && !(cell && "\t\n\f\r ".includes(s[i]))) {
                if (cell) out.push(" \u00b7 ");
                cell = false;
                out.push(s[i]);
                written ||= !"\t\n\f\r ".includes(s[i]);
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
            else if (breaks.has(name)) { out.push("\n"); cell = written = false; }
            else if (!close && (name === "td" || name === "th") && written) {
                // The indentation between the cells of a pretty-printed row goes.
                while ("\t\n\f\r ".includes(out.at(-1))) out.pop();
                cell = true;
            } else if (marks && emphasis.has(name)) {
                // A cell that starts in bold keeps its separator out of the mark.
                if (!close && cell) { out.push(" \u00b7 "); cell = false; }
                out.push(close ? markClose : markOpen);
            }
        }
    }
    return out.join("");
}
