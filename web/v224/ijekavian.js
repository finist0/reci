// The Ijekavian spellings of our Serbian words, by which the search finds the Ekavian cards:
// vrijeme and вријеме the card време. A list made from a dictionary (assets/ijekavian.txt,
// data/scripts/build_ijekavian.py), as a rule would take prijatelj and nije for such words. The
// same as Ijekavian.kt and Ijekavian.swift; tests/ijekavian.json holds the cases all three run.

import { markless } from "./search.js";

const padded = (s, by) => by + s + by;
const bare = s => s.replace(/ se$/, "");

// The letters of a spelling a query has at least to find it by its start: up to the yat and a
// letter more, so that nije does not find нем (nijem).
function least(twin, head) {
    let n = 0, m = 0;
    while (n < head.length && twin[n] === head[n]) n++;
    while (m < head.length - n && twin[twin.length - 1 - m] === head[head.length - 1 - m]) m++;
    return twin.length - m + 2;
}

const side = (head, twins, forms) => ({ head: padded(head, " "), all: padded([...twins, ...forms].join(","), ","), twins: twins.map(t => [t, least(t, head)]) });

// The list as find() takes it, about half a megabyte.
export function ijekavian(text) {
    const entries = text.split("\n").filter(Boolean).map(line => {
        const [head, t, f] = line.split("\t");
        const twins = t ? t.split(",") : [], forms = f ? f.split(",") : [], own = bare(head);
        return { head, strict: side(own, twins, forms), plain: side(markless(own), twins.map(markless), forms.map(markless)) };
    });
    // The Ekavian headwords a folded Serbian query spells in Ijekavian, each with its tier as
    // titleTier() gives it, a form of the word as its start; null if none. plain: the query is in
    // plain Latin letters. Its dj stays, unlike in a loose key: djela is Ijekavian, dela is not.
    return (query, plain) => {
        const q = bare(query);
        let out = null;
        for (const e of entries) {
            const s = plain ? e.plain : e.strict;
            if (!s.all.includes(q)) continue;
            const word = padded(q, " ");
            let best = s.all.includes(padded(q, ",")) ? 1 : 3;
            for (const [twin, min] of s.twins) {
                if (twin === q) best = 0;
                else if (q.length >= min && twin.startsWith(q)) best = Math.min(best, 1);
                else if (padded(twin, " ").includes(word) && !s.head.includes(word)) best = Math.min(best, 2);
            }
            if (best < 3) (out ??= new Map()).set(e.head, best);
        }
        return out;
    };
}
