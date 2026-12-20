// Identity is scoped to one family. Repeated GUIDs can carry separate memberships.
export const fieldsOf = c => [c.word,c.meaning,c.example ?? "",c.exampleTranslation ?? "",c.note ?? ""];
export const identity = c => c.guid != null ? "g:" + c.guid : c.noteId != null ? "n:" + c.noteId : "t:" + JSON.stringify(fieldsOf(c));
export function compare(family, preview, mapping) {
    const prior = new Map(family?.cards.map(c => [c.source,c]));
    const section = new Map(family?.sections.map(s => [s.id,s.source]));
    const seen = new Map(), evidence = new Set(), weak = new Set();
    let direction = "same", added = 0, changed = 0, unchanged = 0, partial = false;
    for (const c of preview.cards) {
        const key = identity(c), fields = fieldsOf(c), old = prior.get(key), type = c.notetypeId;
        const names = family?.mapping && Object.hasOwn(family.mapping,type) ? family.mapping[type].slice(0,2) : null;
        const next = mapping[type].slice(0,2);
        const ambiguous = !names || names[0] === names[1] || names.some((n,i) => !n || /^\d+$/.test(n) || n !== next[i]);
        if (ambiguous && (names || !family?.mapping || family.legacy)) weak.add(type);
        if (names && names[0] !== names[1] && names[0] === next[1] && names[1] === next[0]) direction = "reversed";
        if (old) {
            const [a,b] = old.fields;
            if (a !== b && a === c.meaning && b === c.word) direction = "reversed";
            else if (a !== b && a === c.word && b === c.meaning) evidence.add(type);
            else if (ambiguous && direction === "same") direction = "uncertain";
        }
        if (!seen.has(key)) seen.set(key,{fields,sections:new Map()});
        const entry = seen.get(key);
        if (JSON.stringify(entry.fields) !== JSON.stringify(fields)) throw Error("conflictingNotes");
        for (const s of c.sections) entry.sections.set(s.id,s.name);
    }
    const labels = new Map(family?.sections.map(s => [s.source,s.name]));
    for (const [key,entry] of seen) {
        const old = prior.get(key);
        if (!old) { added++; continue; }
        const edges = new Set(old.sections.map(id => section.get(id)));
        if ([...edges].some(id => !entry.sections.has(id))) partial = true;
        if (JSON.stringify(old.fields) === JSON.stringify(entry.fields) &&
            [...entry.sections].every(([id,name]) => edges.has(id) && labels.get(id) === name)) unchanged++;
        else changed++;
    }
    if (family && direction === "same" && [...weak].some(type => !evidence.has(type))) direction = "uncertain";
    const retained = prior.size - changed - unchanged;
    return {added,changed,unchanged,retained,total:seen.size,partial:partial || retained > 0,direction};
}
const primaryAliases = new Map([["iw","he"],["in","id"],["ji","yi"],["mo","ro"]]);
export function canonicalTag(tag) {
    if (typeof tag !== "string" || tag.length > 255 || !tag) throw Error("invalidLanguage");
    if (/^x(?:-[a-z0-9]{1,8})+$/i.test(tag)) return tag.toLowerCase();
    const normalized = tag.replace(/^[a-z]+/i,primary => primaryAliases.get(primary.toLowerCase()) ?? primary);
    try { return Intl.getCanonicalLocales(normalized)[0]; } catch { throw Error("invalidLanguage"); }
}
export function separate(diff,family,learned,translation) {
    return !!family && (diff.direction !== "same" || diff.partial &&
        (canonicalTag(family.learned) !== canonicalTag(learned.trim()) || canonicalTag(family.translation) !== canonicalTag(translation.trim())));
}
export function impact(family,progress) {
    const states = family.cards.map(c => progress.get(c.id));
    return [states.length,states.filter(p => p?.fav).length,states.filter(p => p && (p.seen || p.phase || p.state)).length];
}
