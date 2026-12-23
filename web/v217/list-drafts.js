// The unsaved word list of each pair of languages, {pair, name, text, rows}: kept in the browser, so
// that it outlives its dialog and a reload, and dropped when it is saved or its loss is confirmed.
const key = pair => "reci.listDraft." + pair;
// The lists the browser had no room for: they live as long as the page.
const unwritten = new Map();

export function keep(draft) {
    try {
        localStorage.setItem(key(draft.pair), JSON.stringify(draft));
        unwritten.delete(draft.pair);
    } catch { unwritten.set(draft.pair, draft); }
}

const texts = (o, ...names) => names.every(n => typeof o[n] === "string");
const whole = d => texts(d, "name", "text") &&
    d.rows.every(r => texts(r, "word", "example", "exampleTr", "note", "origin") && r.meanings.every(m => typeof m === "string"));

// The list left in this pair; a new one when there is none or its record cannot be read.
export function open(pair) {
    if (unwritten.has(pair)) return unwritten.get(pair);
    try {
        const kept = JSON.parse(localStorage.getItem(key(pair)));
        if (whole(kept)) return {...kept, pair};
    } catch {}
    return {pair, name:"", text:"", rows:[]};
}

export function drop(pair) {
    unwritten.delete(pair);
    try { localStorage.removeItem(key(pair)); } catch {}
}
