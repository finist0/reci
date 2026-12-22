// Identity is scoped to one family. Repeated GUIDs can carry separate memberships.
// A named HTML reference can decode to two Unicode scalars.
export const maxCleanFieldBytes = 2 * 65536;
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
// Storage keys must survive changes to the host's locale database.
const languageTag = /^(?:(?:[A-Za-z]{2,3}|[A-Za-z]{5,8})(?:-[A-Za-z]{4})?(?:-(?:[A-Za-z]{2}|[0-9]{3}))?(?:-(?:[A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}))*(?:-[0-9A-WY-Za-wy-z](?:-[A-Za-z0-9]{2,8})+)*(?:-[Xx](?:-[A-Za-z0-9]{1,8})+)?|[Xx](?:-[A-Za-z0-9]{1,8})+)$/;
export function storageTag(tag) {
    if (typeof tag !== "string" || tag.length > 255 || !languageTag.test(tag) || tag.trim() !== tag) throw Error("invalidLanguage");
    let extension = false;
    return tag.toLowerCase().split("-").map((part,i) => {
        extension ||= part.length === 1;
        if (!i || extension) return part;
        if (/^[a-z]{4}$/.test(part)) return part[0].toUpperCase()+part.slice(1);
        return part.length === 2 ? part.toUpperCase() : part;
    }).join("-");
}
export function residentIdentity(tag) {
    return storageTag(tag).replace(/^[a-z]+/,primary => primaryAliases.get(primary) ?? primary);
}
export function canonicalTag(tag) {
    const normalized = residentIdentity(tag);
    const variants = new Set(), extensions = new Set();
    let inExtension = false;
    for (const part of normalized.split("-").slice(normalized.startsWith("x-") ? 0 : 1)) {
        if (part === "x") break;
        if (part.length === 1) {
            if (extensions.has(part)) throw Error("invalidLanguage");
            extensions.add(part);
            inExtension = true;
        } else if (!inExtension && (part.length >= 5 || /^\d...$/.test(part))) {
            if (variants.has(part)) throw Error("invalidLanguage");
            variants.add(part);
        }
    }
    return normalized;
}
export function separate(diff,family,learned,translation) {
    return !!family && (diff.direction !== "same" || diff.partial &&
        (residentIdentity(family.learned) !== canonicalTag(learned.trim()) || residentIdentity(family.translation) !== canonicalTag(translation.trim())));
}
export function impact(family,progress) {
    const states = family.cards.map(c => progress.get(c.id));
    return [states.length,states.filter(p => p?.fav).length,states.filter(p => p && (p.seen || p.phase || p.state)).length];
}

// Twenty showings contain complete article and review cycles.
export const fullClockMax = 2**48-1;
export function clockOffset(n, maximum = fullClockMax, positions = 0) {
    return n <= maximum-1000 ? 0 : Math.floor((n-Math.max(100000,positions+1))/20)*20;
}
