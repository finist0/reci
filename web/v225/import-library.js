// The family owns source identities. Schedules refer to local card IDs so an
// edited headword, renamed section or corrected language preserves the answer.
import { maxCleanFieldBytes, fullClockMax, clockOffset, canonicalTag, compare, fieldsOf, identity, impact, separate } from "./import-review.js";
import { withDate } from "./schedule.js";
import { revised, renamed } from "./deck-edits.js";

const utf8 = new TextEncoder();
const publishing = "reci.libraryRestore";
const uid = prefix => prefix + crypto.randomUUID();
// notes: what a report of a card read wrong sends along, by family and source identity, and the
// family's origin under its id alone; no backup carries them.
const stores = ["families", "cards", "sections", "progress", "selections", "metadata", "notes"];
const contentBytes = cards => {
    let size = 0;
    for (const c of cards) for (const field of c.fields) {
        const bytes = utf8.encode(field).length;
        if (bytes > maxCleanFieldBytes) throw Error("limit");
        size += bytes;
    }
    return size;
};
const notesOf = family => IDBKeyRange.bound(family + "\n", family + "\u000b", false, true);
// When a card was learned first (learnedAt of its record) is a row of metadata: a page of 2.17
// still open refuses to save the library once a record has a field it does not know, and it could
// not open a database of a newer version with a store for them.
export const learnedKey = card => "learned:" + card;
export const learnedRows = () => IDBKeyRange.bound("learned:","learned;",false,true);
const request = req => new Promise((resolve, reject) => {
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
});

export function mergePreview(family, preview) {
    if (!preview.cards.length || preview.cards.length > 50000) throw Error("limit");
    const sections = new Map(family.sections.map(s => [s.source, s]));
    const cards = new Map(family.cards.map(c => [c.source, c]));
    const seen = new Map();
    for (const c of preview.cards) {
        const fields = fieldsOf(c), source = identity(c);
        const signature = JSON.stringify(fields);
        if (seen.has(source) && seen.get(source) !== signature) throw Error("conflictingNotes");
        const memberships = [...(cards.get(source)?.sections ?? [])];
        for (const s of c.sections) {
            const id = sections.get(s.id)?.id ?? uid("S:");
            if (sections.get(s.id)?.name !== s.name) sections.set(s.id, {id, source: s.id, name: s.name});
            if (!memberships.includes(id)) memberships.push(id);
        }
        const prior = cards.get(source);
        if (!prior || JSON.stringify(prior.fields) !== signature || memberships.length !== prior.sections.length) cards.set(source, {id: cards.get(source)?.id ?? uid("I:"), source, fields, sections: memberships});
        seen.set(source, signature);
    }
    return {...family, sections: [...sections.values()], cards: [...cards.values()]};
}

export {canonicalTag};

// Older libraries may already have a scope named with a deprecated alias.
async function existingTags(s,learned,translation) {
    const families = await request(s.families.getAll());
    const spelling = (tag,role) => families.find(f => {
        try { return canonicalTag(f[role]) === tag; } catch { return false; }
    })?.[role] ?? tag;
    return [spelling(learned,"learned"),spelling(translation,"translation")];
}

function rowBudget(name,row) {
    const section = name === "sections";
    const text = section ? row.source + row.name : row.source.startsWith("t:") ? "" : row.source;
    const bytes = utf8.encode(text).length;
    if (bytes > 262144) throw Error("limit");
    return 6 * bytes + (section ? 1280 : 448 + 8 * row.sections.length);
}

const rowsBudget = ({sections,cards}) => sections.reduce((n,r) => n + rowBudget("sections",r),0)
    + cards.reduce((n,r) => n + rowBudget("cards",r),0);

async function storedRowBudget(s,family) {
    let bytes = 0;
    for (const name of ["sections","cards"]) {
        await new Promise((ok,fail) => {
            const req = s[name].index("family").openCursor(family);
            req.onerror = () => fail(req.error);
            req.onsuccess = () => {
                const cursor = req.result;
                if (!cursor) { ok(); return; }
                try {
                    bytes += rowBudget(name,cursor.value);
                    cursor.continue();
                } catch (error) { fail(error); }
            };
        });
    }
    return bytes;
}

// Keep the budget with each family. Older rows are measured once in the
// same write transaction, so an interrupted backfill never publishes a sum.
async function checkCatalogueSize(s,next) {
    let total = 0;
    const others = (await request(s.families.getAll())).filter(f => f.id !== next.id);
    for (const f of [next,...others]) {
        if (f.rowBudget === undefined) {
            f.rowBudget = await storedRowBudget(s,f.id);
            if (f !== next) s.families.put(f,f.id);
        }
        const names = utf8.encode(f.name + JSON.stringify(f.mapping ?? {})).length;
        total += 262144 + 6 * (names + utf8.encode(f.id + f.learned + f.translation).length) + f.rowBudget;
        if (names > 262144 || total > 224 * 1024 * 1024) throw Error("limit");
    }
}

async function clocks() {
    const [{languageStore},{storedCardCount,clearMovedCursor}] = await Promise.all([import("./decks.js"),import("./store.js")]);
    return {languageStore,storedCardCount,clearMovedCursor};
}

async function checkImpact(s,cards,shown) {
    if (!shown) return;
    const totals = [0,0,0];
    for (let i=0; i<cards.length; i+=128) {
        const batch = cards.slice(i,i+128);
        const states = await Promise.all(batch.map(async c => [c.id,await request(s.progress.get(c.id))]));
        impact({cards:batch},new Map(states)).forEach((count,k) => { totals[k] += count; });
    }
    if (totals.some((count,k) => count !== shown[k])) throw Error("staleRevision");
}

async function moveProgress(s,cards,from,to,{languageStore,storedCardCount}) {
    if (from === to) return;
    const clock = storedCardCount(languageStore(to));
    const delta = clock - storedCardCount(languageStore(from));
    for (const {id} of cards) {
        const p = await request(s.progress.get(id));
        if (p?.showAt > 0) s.progress.put({...p,showAt:Math.min(fullClockMax + clockOffset(clock),Math.max(0,p.showAt + delta))},id);
    }
    return [languageStore(from),new Set(cards.map(c => c.id))];
}

export class ImportLibrary {
    static async open(factory = indexedDB, create = true, reserved = false) {
        if (!create && factory.databases && !(await factory.databases()).some(d => d.name === "reci-import-library")) return null;
        const req = factory.open("reci-import-library", 2);
        let absent = false;
        req.onupgradeneeded = e => {
            if (!create && !e.oldVersion) { absent = true; req.transaction.abort(); return; }
            for (const s of stores) {
                if (req.result.objectStoreNames.contains(s)) continue;
                const store = req.result.createObjectStore(s);
                if (s === "cards" || s === "sections") store.createIndex("family","family");
            }
        };
        try {
            const library = new ImportLibrary(await request(req));
            try { await (reserved ? library.recoverReserved() : library.recoverBackup()); return library; }
            catch (error) { library.channel?.close(); library.db.close(); throw error; }
        }
        catch (error) { if (absent) return null; throw error; }
    }
    constructor(db) {
        this.db = db;
        this.channel = globalThis.BroadcastChannel ? new BroadcastChannel(db.name) : null;
        db.onversionchange = () => { this.channel?.close(); db.close(); };
    }
    async transaction(mode, fn) {
        const tx = this.db.transaction(stores, mode);
        const done = new Promise((resolve, reject) => {
            tx.oncomplete = resolve;
            tx.onabort = () => reject(tx.error ?? Error("aborted"));
        });
        try {
            const result = await fn(Object.fromEntries(stores.map(k => [k, tx.objectStore(k)])));
            await done;
            return result;
        } catch (e) {
            try { tx.abort(); } catch {}
            await done.catch(() => {});
            throw e;
        }
    }
    change(expected, fn) {
        return this.transaction("readwrite", async s => {
            const revision = await request(s.metadata.get("revision")) ?? 0;
            if (expected != null && revision !== expected) throw Error("staleRevision");
            let changed = true;
            const value = await fn(s, () => { changed = false; });
            if (changed) s.metadata.put(revision + 1, "revision");
            return {value,changed};
        }).then(({value,changed}) => {
            if (changed) this.channel?.postMessage("changed");
            return value;
        });
    }
    async recoverBackup() {
        const {backupReservation} = await import("./store.js");
        return backupReservation(() => this.recoverReserved());
    }

    async recoverReserved(boundary = () => {}) {
        const recovered = await this.transaction("readwrite",async s => {
            const orphaned = await request(s.metadata.getAllKeys(IDBKeyRange.bound("backupStage:","backupStage;")));
            for (const key of orphaned) s.metadata.delete(key);
            const journal = await request(s.metadata.get("backupUndo"));
            if (!journal || localStorage.getItem(publishing) !== journal.id) {
                if (journal) s.metadata.delete("backupUndo");
                // The private generation may have committed just before tab termination.
                if (localStorage.getItem(publishing) !== null) localStorage.removeItem(publishing);
                return false;
            }
            // Free the new generation's space before restoring larger old values.
            for (const [key] of journal.before) localStorage.removeItem(key);
            for (const [key,value] of journal.before) {
                if (value === null) localStorage.removeItem(key);
                else localStorage.setItem(key,value);
                boundary(key);
            }
            s.metadata.delete("backupUndo");
            localStorage.removeItem(publishing);
            return true;
        });
        if (recovered) (await import("./store.js")).rereadBackup();
    }

    async restoreBackup(tables,makeWrites,boundary,expected,adjust) {
        try { await this.publishBackup(tables,makeWrites,boundary,expected,adjust); }
        catch (error) { await this.recoverBackup(); throw error; }
        (await import("./store.js")).rereadBackup();
        this.channel?.postMessage("restored");
    }

    async publishBackup(tables,makeWrites,boundary = () => {},expected,adjust) {
        const {backupReservation} = await import("./store.js");
        return backupReservation(() => this.publishReserved(tables,makeWrites,boundary,expected,adjust));
    }

    async publishReserved(tables,makeWrites,boundary,expected,adjust) {
        const id = crypto.randomUUID();
        const routing = adjust ? await clocks() : null;
        let writes;
        // Decode each prepared page before opening its transaction. Publication
        // then needs only IDB requests and can commit all pages together.
        const staged = [];
        for (const part of tables?.parts ?? []) {
            const key = "backupStage:"+id+":"+staged.length;
            const page = JSON.parse(await part.text());
            await this.transaction("readwrite",s => { s.metadata.put(page,key); });
            staged.push(key);
        }
        await this.transaction("readwrite",async s => {
            if (await request(s.metadata.get("backupUndo"))) throw Error("busy");
            if (expected != null && (await request(s.metadata.get("revision")) ?? 0) !== expected) throw Error("staleRevision");
            writes = makeWrites();
            s.metadata.put({id,before:writes.map(([key]) => [key,localStorage.getItem(key)])},"backupUndo");
        });
        boundary("prepared");
        await this.transaction("readwrite",async s => {
            const journal = await request(s.metadata.get("backupUndo"));
            if (journal?.id !== id || journal.before.some(([key,old]) => localStorage.getItem(key) !== old)) throw Error("staleRevision");
            const revision = await request(s.metadata.get("revision")) ?? 0;
            if (expected != null && revision !== expected) throw Error("staleRevision");
            if (tables) {
                // Receipts retire staged jobs on this device, even if their family
                // has since been replaced. Restoring must not publish those jobs again.
                for (const name of stores) if (name !== "metadata") s[name].clear();
                s.metadata.delete("backupUndo");
                s.metadata.delete(learnedRows());
                for (const [name,entries] of Object.entries(tables)) if (stores.includes(name))
                    for (const [key,value] of entries) s[name].put(value,key);
                for (const page of staged) {
                    for (const [name,key,value] of await request(s.metadata.get(page))) {
                        if (name === "memberships") {
                            const card = await request(s.cards.get(key));
                            card.sections = value;
                            s.cards.put(card,key);
                        } else {
                            if (name === "cards" && value.source === "t:") value.source += JSON.stringify(value.fields);
                            s[name].put(value,key);
                        }
                    }
                    s.metadata.delete(page);
                }
            } else {
                if (adjust) {
                    const delta = adjust.count - routing.storedCardCount(routing.languageStore(adjust.learned));
                    const families = await request(s.families.getAll());
                    for (const f of families.filter(f => f.learned === adjust.learned)) {
                        const ids = await request(s.cards.index("family").getAllKeys(f.id));
                        for (const id of ids) {
                            const p = await request(s.progress.get(id));
                            if (p?.showAt > 0) s.progress.put({...p,showAt:Math.min(fullClockMax + clockOffset(adjust.count),Math.max(0,p.showAt+delta))},id);
                        }
                    }
                    if (adjust.categories) for (const translation of adjust.translations) {
                        const pair = [adjust.learned,translation], ids = await request(s.selections.get(pair));
                        if (ids) s.selections.put([...new Set([...adjust.categories,...ids.filter(k => k.startsWith("S:"))])],pair);
                    }
                }
                s.metadata.delete("backupUndo");
            }
            s.metadata.put(revision+1,"revision");
            boundary("library");
            localStorage.setItem(publishing,id);
            boundary("publishing");
            for (const [key,value] of writes) { localStorage.setItem(key,value); boundary(key); }
        });
        boundary("committed");
        await this.transaction("readwrite",async s => {
            await request(s.metadata.get("revision"));
            if (localStorage.getItem(publishing) === id) localStorage.removeItem(publishing);
        });
    }

    revision() {
        return this.transaction("readonly", async s => await request(s.metadata.get("revision")) ?? 0);
    }
    published(job) {
        return this.transaction("readonly", s => request(s.metadata.get("receipt:" + job)));
    }
    async commit({id = uid(""), name, learned, translation, origin}, preview, expected, review) {
        learned = canonicalTag(learned); translation = canonicalTag(translation);
        const routing = review ? await clocks() : null;
        let moved;
        return this.change(expected, async (s,unchanged) => {
            if (review && await request(s.metadata.get("receipt:" + review.job))) throw Error("alreadySaved");
            [learned,translation] = await existingTags(s,learned,translation);
            const old = await request(s.families.get(id));
            const moving = old && (old.learned !== learned || old.translation !== translation);
            if (moving && !review) throw Error("pairMismatch");
            const [cards, sections] = await Promise.all([s.cards, s.sections].map(store => request(store.index("family").getAll(id))));
            cards.sort((a,b) => a.ordinal - b.ordinal);
            sections.sort((a,b) => a.ordinal - b.ordinal);
            if (old && review) {
                const candidate = {...old,cards,sections};
                if (separate(compare(candidate,preview,review.mapping,review.sameLanguages),old,learned,translation)) throw Error("invalidMapping");
                if (moving) {
                    await checkImpact(s,cards,review.impact);
                    moved = await moveProgress(s,cards,old.learned,learned,routing);
                }
            }
            const mapping = {...old?.mapping,...review?.mapping};
            const sameMeta = !review || !moving && old?.name === name && JSON.stringify(mapping) === JSON.stringify(old?.mapping);
            const result = mergePreview({cards,sections}, preview);
            let publication;
            if (review) {
                const included = new Set(preview.cards.flatMap(c => c.sections.map(v => v.id)));
                publication = {id,learned,translation,sections:result.sections.filter(v => included.has(v.source)).map(v => v.id)};
                const receipts = (await request(s.metadata.get("receipts")) ?? []).filter(r => {
                    if (Date.now() - r.time < 86400000) return true;
                    s.metadata.delete("receipt:" + r.job);
                    return false;
                });
                s.metadata.put(publication,"receipt:" + review.job);
                s.metadata.put([...receipts,{job:review.job,time:Date.now()}],"receipts");
            }
            if (origin) s.notes.put({origin},id + "\n");
            for (const c of preview.cards) if (c.report) s.notes.put(c.report,id + "\n" + identity(c));
            if (old && sameMeta && result.cards.every((c,i) => c === cards[i]) && result.sections.every((s,i) => s === sections[i])) {
                unchanged();
                return publication ?? id;
            }
            const count = (await request(s.metadata.get("count")) ?? 0) + result.cards.length - cards.length;
            if (count > 250000) throw Error("limit");
            const size = contentBytes(result.cards);
            const bytes = (await request(s.metadata.get("bytes")) ?? 0) + size - (old?.size ?? 0);
            if (bytes > 256 * 1024 * 1024) throw Error("limit");
            for (const [list, previous, store] of [[result.sections,sections,s.sections],[result.cards,cards,s.cards]]) {
                list.forEach((row,ordinal) => {
                    if (row !== previous[ordinal]) store.put({...row,family:id,ordinal},row.id);
                });
            }
            s.metadata.put(count, "count");
            s.metadata.put(bytes, "bytes");
            const family = {...old,id,name:review ? name : old?.name ?? name,...(review ? {mapping,legacy:!!old && (!old.mapping || old.legacy)} : {}),learned,translation,size,
                rowBudget:rowsBudget(result),created:old?.created ?? await request(s.metadata.get("revision")) ?? 0};
            await checkCatalogueSize(s,family);
            s.families.put(family,id);
            return publication ?? id;
        }).then(async result => {
            if (moved) await routing.clearMovedCursor(...moved,this.db);
            return result;
        });
    }
    rename(id, name, expected) {
        return this.change(expected, async s => {
            const f = await request(s.families.get(id));
            if (!f) throw Error("missingFamily");
            const sections = await request(s.sections.index("family").getAll(id));
            const next = {...f,name};
            for (const row of renamed(sections,f.name,name)) {
                s.sections.put(row,row.id);
                if (f.rowBudget !== undefined) next.rowBudget += rowBudget("sections",row) - rowBudget("sections",sections.find(v => v.id === row.id));
            }
            await checkCatalogueSize(s,next);
            s.families.put(next,id);
        });
    }
    // Corrects, adds and removes words of a deck (deck-edits.js). Gives how many words were added.
    revise(id, edits, expected) {
        return this.change(expected, async (s,unchanged) => {
            const f = await request(s.families.get(id));
            if (!f) throw Error("staleRevision");
            const [cards,sections] = await Promise.all([s.cards,s.sections].map(store => request(store.index("family").getAll(id))));
            for (const list of [cards,sections]) list.sort((a,b) => a.ordinal - b.ordinal);
            const next = revised({cards,sections},edits,f.learned), before = new Set(cards);
            const written = next.cards.filter(c => !before.has(c));
            if (!written.length && !next.gone.length) { unchanged(); return 0; }
            const count = (await request(s.metadata.get("count")) ?? 0) + next.cards.length - cards.length;
            const size = contentBytes(next.cards), bytes = (await request(s.metadata.get("bytes")) ?? 0) + size - f.size;
            if (next.cards.length > 50000 && next.added || count > 250000 || bytes > 256 * 1024 * 1024) throw Error("limit");
            for (const c of written) s.cards.put({...c,family:id},c.id);
            for (const key of next.gone) {
                s.progress.delete(key); s.metadata.delete(learnedKey(key)); s.cards.delete(key);
                s.notes.delete(id + "\n" + cards.find(c => c.id === key).source);
            }
            for (const key of next.emptied) s.sections.delete(key);
            for (const [from,to] of next.sources) {
                const note = await request(s.notes.get(id + "\n" + from));
                if (note) s.notes.put(note,id + "\n" + to);
                s.notes.delete(id + "\n" + from);
            }
            s.metadata.put(count,"count");
            s.metadata.put(bytes,"bytes");
            const family = {...f,size,rowBudget:rowsBudget(next)};
            await checkCatalogueSize(s,family);
            s.families.put(family,id);
            return next.added;
        });
    }
    async correct(id, learned, translation, expected, shown) {
        learned = canonicalTag(learned);
        translation = canonicalTag(translation);
        const routing = await clocks();
        let moved;
        await this.change(expected, async s => {
            [learned,translation] = await existingTags(s,learned,translation);
            const family = await request(s.families.get(id));
            if (!family) throw Error("missingFamily");
            const cards = await request(s.cards.index("family").getAll(id));
            await checkImpact(s,cards,shown);
            moved = await moveProgress(s,cards,family.learned,learned,routing);
            const next = {...family,learned,translation};
            await checkCatalogueSize(s,next);
            s.families.put(next,id);
        });
        if (moved) await routing.clearMovedCursor(...moved,this.db);
    }
    delete(id, expected, shown) {
        return this.change(expected, async s => {
            const f = await request(s.families.get(id));
            if (!f) return;
            const cards = await request(s.cards.index("family").getAllKeys(id));
            await checkImpact(s,cards.map(id => ({id})),shown);
            const sections = await request(s.sections.index("family").getAllKeys(id));
            for (const key of cards) { s.progress.delete(key); s.metadata.delete(learnedKey(key)); s.cards.delete(key); }
            for (const key of sections) s.sections.delete(key);
            s.notes.delete(notesOf(id));
            s.families.delete(id);
            s.metadata.put(await request(s.metadata.get("bytes")) - f.size,"bytes");
            s.metadata.put(await request(s.metadata.get("count")) - cards.length, "count");
        });
    }
    // How many cards each family has, by its id, without reading them.
    sizes() {
        return this.transaction("readonly", async s => {
            const ids = await request(s.families.getAllKeys()), cards = s.cards.index("family");
            const counts = await Promise.all(ids.map(id => request(cards.count(id))));
            return new Map(ids.map((id,i) => [id,counts[i]]));
        });
    }
    // The file or link each family came from, by its id; a list made in the app has none.
    origins() {
        return this.transaction("readonly", async s => {
            const ids = await request(s.families.getAllKeys());
            const notes = await Promise.all(ids.map(id => request(s.notes.get(id + "\n"))));
            return new Map(ids.map((id,i) => [id,notes[i]?.origin]).filter(([,origin]) => origin));
        });
    }
    // What a report of an imported card offers to send: the source identity of its note, the deck,
    // the file or link it came from, the note type with its fields and the note as the deck holds
    // it. Null for a card no longer in the library.
    async report(card) {
        const found = await this.transaction("readonly", async s => {
            const c = await request(s.cards.get(card));
            if (!c) return null;
            const [family,origin,note] = await Promise.all([s.families.get(c.family),s.notes.get(c.family + "\n"),
                s.notes.get(c.family + "\n" + c.source)].map(request));
            return {key:c.source,deck:family.name,origin:origin?.origin ?? "",note};
        });
        if (!found?.note) return found && {...found,note:null};
        const {inflateSync} = await import("./vendor/anki/fflate.mjs");
        return {...found,note:{...found.note,raw:new TextDecoder().decode(inflateSync(found.note.raw))}};
    }
    async studyWrite(fn) {
        const result = await this.transaction("readwrite",async s => {
            await request(s.metadata.get("revision"));
            if (Object.hasOwn(this,"studyGeneration") &&
                (JSON.parse(localStorage.getItem("reci.prefs"))?.backupGeneration !== this.studyGeneration ||
                localStorage.getItem(publishing) !== null)) throw Error("staleRevision");
            return fn(s);
        });
        this.channel?.postMessage("study");
        return result;
    }
    clearProgress(learned) {
        return this.studyWrite(async s => {
            for (const f of await request(s.families.getAll())) {
                if (f.learned !== learned) continue;
                for (const id of await request(s.cards.index("family").getAllKeys(f.id))) {
                    s.progress.delete(id);
                    s.metadata.delete(learnedKey(id));
                }
            }
        });
    }
    put(family, id, progress, before = {}, operation) {
        return this.studyWrite(async s => {
            if ((await request(s.cards.get(id)))?.family !== family) throw Error("missingCard");
            const saved = withDate(await request(s.progress.get(id)) ?? {},await request(s.metadata.get(learnedKey(id))));
            const merged = {...saved};
            if (operation === "show") {
                merged.seen = Math.min(2147483647, (saved.seen ?? 0) + 1);
                merged.last = Math.max(saved.last ?? 0,progress.last);
                if (saved.showAt === before.showAt) merged.showAt = 0;
            } else if (operation === "star") merged.fav = !saved.fav;
            else {
                if (operation === "schedule") {
                    const fields = ["state","phase","step","due","showAt","ivl","ease","lapses","streak"];
                    if (fields.some(key => (saved[key] ?? 0) !== (before[key] ?? 0))) throw Error("staleSchedule");
                    // Undo can restore a schedule from before the word had an interval or a date.
                    for (const key of [...fields,"learnedAt"]) if (!Object.hasOwn(progress,key)) delete merged[key];
                }
                for (const key of Object.keys(progress)) {
                    if (before[key] !== progress[key]) merged[key] = progress[key];
                }
            }
            const {learnedAt,...row} = merged;
            s.progress.put(row,id);
            if (learnedAt) s.metadata.put(learnedAt,learnedKey(id)); else s.metadata.delete(learnedKey(id));
            return merged;
        });
    }
    // The star off these cards, all or none; a card deleted meanwhile has no record.
    clearStars(ids) {
        return this.studyWrite(async s => {
            for (const id of ids) {
                const saved = await request(s.progress.get(id));
                if (saved?.fav) s.progress.put({...saved,fav:false},id);
            }
        });
    }
    initializeSelection(learned, translation, initial) {
        return this.studyWrite(async s => {
            const key = [learned,translation];
            const saved = await request(s.selections.get(key));
            if (saved) return saved;
            s.selections.put(initial,key);
            return initial;
        });
    }
    selectPublication({id,learned,translation,sections}, expected) {
        return this.studyWrite(async s => {
            if (expected != null && (await request(s.metadata.get("revision")) ?? 0) !== expected) throw Error("staleRevision");
            const family = await request(s.families.get(id));
            if (!family || family.learned !== learned || family.translation !== translation || !sections.length) throw Error("staleRevision");
            const available = new Set(await request(s.sections.index("family").getAllKeys(id)));
            if (!sections.every(key => available.has(key))) throw Error("staleRevision");
            s.selections.put(sections,[learned,translation]);
        });
    }
    select(learned, translation, categories) {
        return this.studyWrite(s => { s.selections.put(categories,[learned,translation]); });
    }
    backupCatalogue() {
        return this.transaction("readonly",async s => ({
            families:await request(s.families.getAll()),revision:await request(s.metadata.get("revision")) ?? 0
        }));
    }

    snapshot(chooseTarget,project) {
        return this.transaction("readonly", async s => {
            const families = await request(s.families.getAll());
            const learned = chooseTarget?.(families);
            const selected = families.filter(f => learned === undefined || f.learned === learned);
            const contents = async store => (await Promise.all(selected.map(f => request(store.index("family").getAll(f.id))))).flat();
            const [cards,sections,keys,values,pairs,categories,revision,dated,dates] = await Promise.all([
                contents(s.cards), contents(s.sections), ...[s.progress.getAllKeys(),s.progress.getAll(),
                    s.selections.getAllKeys(),s.selections.getAll(),s.metadata.get("revision"),s.metadata.getAllKeys(learnedRows()),s.metadata.getAll(learnedRows())].map(request)
            ]);
            families.sort((a,b) => a.created - b.created);
            const byFamily = new Map(families.map(f => [f.id,Object.assign(f,{cards:[],sections:[]})]));
            for (const [list,key] of [[cards,"cards"],[sections,"sections"]]) {
                list.sort((a,b) => a.ordinal - b.ordinal);
                for (const row of list) byFamily.get(row.family)[key].push(row);
            }
            const days = new Map(dated.map((k,i) => [k,dates[i]]));
            const snapshot = {families,progress:new Map(keys.map((k,i) => [k,withDate(values[i],days.get(learnedKey(k)))])),
                selections:new Map(pairs.map((p,i) => [JSON.stringify(p),categories[i]])), revision:revision ?? 0};
            return project ? project(snapshot) : snapshot;
        });
    }
}
