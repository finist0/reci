// Notes on the examples of a card: why a sentence is built the way it is
// (data/scripts/build_example_notes.py). The app does not carry them: the site serves them next
// to the dictionary patches, in small files by card key (shards) with an index of every note.
// The index, fetched once a day, tells which examples have a note before anything else is
// fetched; a shard is fetched when a note in it is asked for. The service worker keeps both for
// later visits, so a shard is taken only when it has the hash the index names, and asked from
// the network past that cache when the copy kept does not. A note belongs to its sentence,
// whatever its place on the card. The same as data/ExampleNotes.kt and ReciCore
// ExampleNotes.swift; tests/example-notes.json keeps the three and the build in step.

const DROPPED = /[\u0300\u0301\u0302\u0304\u030f\u0311[\]{}]/g;
const RETRY = 60 * 60 * 1000;

// The sentence without the brackets and braces of the card and without stress marks.
export const normalize = sentence => sentence.normalize("NFD").replace(DROPPED, "").normalize("NFC");

// 32-bit FNV-1a of the UTF-8 bytes, as the build computes it.
export function fnv(text) {
    let h = 0x811c9dc5;
    for (const b of new TextEncoder().encode(text)) h = Math.imul(h ^ b, 0x01000193) >>> 0;
    return h.toString(16).padStart(8, "0");
}

export const noteId = (key, sentence) => fnv(key + "\n" + normalize(sentence));

export const shardOf = key => fnv(key).slice(0, 2);

const isObject = o => o !== null && typeof o === "object" && !Array.isArray(o);

const parsed = text => {
    try {
        return JSON.parse(text);
    } catch {
        return null;
    }
};

// {shards: Map of shard -> sha256, ids: Set}, or null.
export function parseIndex(text) {
    const o = parsed(text);
    if (!isObject(o) || o.format !== 1 || !isObject(o.shards) || !Array.isArray(o.ids)) return null;
    const shards = Object.entries(o.shards);
    if (shards.some(([, sha]) => typeof sha !== "string") || o.ids.some(id => typeof id !== "string")) return null;
    return { shards: new Map(shards), ids: new Set(o.ids) };
}

// Map of card key -> [{sentence, note}], or null. The sentence of a note is in the field of the
// language learned, as on the cards.
export function parseShard(text, target) {
    const o = parsed(text);
    if (!isObject(o) || o.format !== 1 || !isObject(o.notes)) return null;
    const out = new Map();
    for (const [key, list] of Object.entries(o.notes)) {
        if (!Array.isArray(list) || list.some(n => !isObject(n) || typeof n[target] !== "string" || typeof n.note !== "string")) return null;
        out.set(key, list.map(n => ({ sentence: n[target], note: n.note })));
    }
    return out;
}

export function findNote(shard, key, sentence) {
    const bare = normalize(sentence);
    return shard.get(key)?.find(n => normalize(n.sentence) === bare)?.note ?? null;
}

const sha256 = async text =>
    Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text))), b => b.toString(16).padStart(2, "0")).join("");

const localDay = t => new Date(t).toDateString();

// The notes of the decks the app has asked about. get(url, init) is fetch; base the address of
// dict/notes/.
export function createNotes({ get = (url, init) => fetch(url, init), base = "../dict/notes/", now = Date.now } = {}) {
    const decks = new Map();
    const slot = deck => {
        if (!decks.has(deck.id)) decks.set(deck.id, { index: null, body: null, checkedDay: "", triedAt: -Infinity, checking: false });
        return decks.get(deck.id);
    };
    const text = async (url, init) => {
        try {
            const res = await get(url, init);
            return res.ok ? await res.text() : null;
        } catch {
            return null;
        }
    };

    return {
        // Whether the example has a note, by the index read: false until check() has read it.
        has: (deck, key, sentence) => slot(deck).index?.ids.has(noteId(key, sentence)) ?? false,

        // Fetches the site's index once a local day; a failed fetch is tried again an hour later
        // at the earliest. True when has() may answer otherwise than before.
        async check(deck) {
            const s = slot(deck), t = now();
            if (s.checking || s.checkedDay === localDay(t) || t - s.triedAt < RETRY) return false;
            s.checking = true;
            s.triedAt = t;
            try {
                const body = await text(base + deck.id + "/index.json");
                const index = body === null ? null : parseIndex(body);
                if (!index) return false;
                s.checkedDay = localDay(t);
                if (s.body === body) return false;
                Object.assign(s, { index, body });
                return true;
            } finally {
                s.checking = false;
            }
        },

        // The note on an example, or null when it has none or its shard did not come whole.
        async note(deck, key, sentence) {
            const index = slot(deck).index, shard = shardOf(key);
            const sha = index?.ids.has(noteId(key, sentence)) ? index.shards.get(shard) : undefined;
            if (!sha) return null;
            const url = base + deck.id + "/" + shard + ".json";
            let body = await text(url);
            if (body === null || await sha256(body) !== sha) body = await text(url, { cache: "no-store" });
            if (body === null || await sha256(body) !== sha) return null;
            const notes = parseShard(body, deck.target);
            return notes && findNote(notes, key, sentence);
        },
    };
}
