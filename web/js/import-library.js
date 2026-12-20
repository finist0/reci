// The family owns source identities. Schedules refer to local card IDs so an
// edited headword, renamed section or corrected language preserves the answer.
import { canonicalTag, compare, fieldsOf, identity, impact, separate } from "./import-review.js";

const utf8 = new TextEncoder();
const publishing = "reci.libraryRestore";
const uid = prefix => prefix + crypto.randomUUID();
const stores = ["families", "cards", "sections", "progress", "selections", "metadata"];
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
    const delta = storedCardCount(languageStore(to)) - storedCardCount(languageStore(from));
    for (const {id} of cards) {
        const p = await request(s.progress.get(id));
        if (p?.showAt > 0) s.progress.put({...p,showAt:Math.max(0,p.showAt + delta)},id);
    }
    return [languageStore(from),new Set(cards.map(c => c.id))];
}

export class ImportLibrary {
    static async open(factory = indexedDB, create = true) {
        if (!create && factory.databases && !(await factory.databases()).some(d => d.name === "reci-import-library")) return null;
        const req = factory.open("reci-import-library", 1);
        let absent = false;
        req.onupgradeneeded = () => {
            if (!create) { absent = true; req.transaction.abort(); return; }
            for (const s of stores) {
                const store = req.result.createObjectStore(s);
                if (s === "cards" || s === "sections") store.createIndex("family","family");
            }
        };
        try {
            const library = new ImportLibrary(await request(req));
            try { await library.recoverBackup(); return library; }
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
        const recovered = await this.transaction("readwrite",async s => {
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
        const id = crypto.randomUUID();
        const routing = adjust ? await clocks() : null;
        let writes;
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
                for (const [name,entries] of Object.entries(tables))
                    for (const [key,value] of entries) s[name].put(value,key);
            } else {
                if (adjust) {
                    const delta = adjust.count - routing.storedCardCount(routing.languageStore(adjust.learned));
                    const families = await request(s.families.getAll());
                    for (const f of families.filter(f => f.learned === adjust.learned)) {
                        const cards = await request(s.cards.index("family").getAll(f.id));
                        for (const c of cards) {
                            const p = await request(s.progress.get(c.id));
                            if (p?.showAt > 0) s.progress.put({...p,showAt:Math.max(0,p.showAt+delta)},c.id);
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
        localStorage.removeItem(publishing);
    }

    revision() {
        return this.transaction("readonly", async s => await request(s.metadata.get("revision")) ?? 0);
    }
    published(job) {
        return this.transaction("readonly", s => request(s.metadata.get("receipt:" + job)));
    }
    async commit({id = uid(""), name, learned, translation}, preview, expected, review) {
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
                if (separate(compare(candidate,preview,review.mapping),old,learned,translation)) throw Error("invalidMapping");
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
            if (old && sameMeta && result.cards.every((c,i) => c === cards[i]) && result.sections.every((s,i) => s === sections[i])) {
                unchanged();
                return publication ?? id;
            }
            const count = (await request(s.metadata.get("count")) ?? 0) + result.cards.length - cards.length;
            if (count > 250000) throw Error("limit");
            const size = result.cards.reduce((n,c) => n + c.fields.reduce((sum, text) => sum + utf8.encode(text).length,0),0);
            const bytes = (await request(s.metadata.get("bytes")) ?? 0) + size - (old?.size ?? 0);
            if (bytes > 256 * 1024 * 1024) throw Error("limit");
            for (const [list, previous, store] of [[result.sections,sections,s.sections],[result.cards,cards,s.cards]]) {
                list.forEach((row,ordinal) => {
                    if (row !== previous[ordinal]) store.put({...row,family:id,ordinal},row.id);
                });
            }
            s.metadata.put(count, "count");
            s.metadata.put(bytes, "bytes");
            s.families.put({...old,id,name:review ? name : old?.name ?? name,...(review ? {mapping,legacy:!!old && (!old.mapping || old.legacy)} : {}),learned,translation,size,
                created:old?.created ?? await request(s.metadata.get("revision")) ?? 0}, id);
            return publication ?? id;
        }).then(async result => {
            if (moved) await routing.clearMovedCursor(...moved,this.db);
            return result;
        });
    }
    edit(id, expected, fn) {
        return this.change(expected, async s => {
            const f = await request(s.families.get(id));
            if (!f) throw Error("missingFamily");
            fn(f);
            s.families.put(f,id);
        });
    }
    rename(id, name, expected) { return this.edit(id, expected, f => { f.name = name; }); }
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
            s.families.put({...family,learned,translation},id);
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
            for (const key of cards) { s.progress.delete(key); s.cards.delete(key); }
            for (const key of sections) s.sections.delete(key);
            s.families.delete(id);
            s.metadata.put(await request(s.metadata.get("bytes")) - f.size,"bytes");
            s.metadata.put(await request(s.metadata.get("count")) - cards.length, "count");
        });
    }
    async studyWrite(fn) {
        const result = await this.transaction("readwrite", fn);
        this.channel?.postMessage("study");
        return result;
    }
    clearProgress(learned) {
        return this.studyWrite(async s => {
            for (const f of await request(s.families.getAll())) {
                if (f.learned !== learned) continue;
                for (const id of await request(s.cards.index("family").getAllKeys(f.id))) s.progress.delete(id);
            }
        });
    }
    put(family, id, progress, before = {}, operation) {
        return this.studyWrite(async s => {
            if ((await request(s.cards.get(id)))?.family !== family) throw Error("missingCard");
            const saved = await request(s.progress.get(id)) ?? {};
            const merged = {...saved};
            if (operation === "show") {
                merged.seen = (saved.seen ?? 0) + 1;
                merged.last = Math.max(saved.last ?? 0,progress.last);
                if (saved.showAt === before.showAt) merged.showAt = 0;
            } else if (operation === "star") merged.fav = !saved.fav;
            else {
                if (operation === "schedule") {
                    const fields = ["state","phase","step","due","showAt","ivl","ease","lapses","streak"];
                    if (fields.some(key => (saved[key] ?? 0) !== (before[key] ?? 0))) throw Error("staleSchedule");
                    // Undo can restore a schedule from before the word had an interval.
                    for (const key of fields) if (!Object.hasOwn(progress,key)) delete merged[key];
                }
                for (const key of Object.keys(progress)) {
                    if (before[key] !== progress[key]) merged[key] = progress[key];
                }
            }
            s.progress.put(merged,id);
            return merged;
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
            const [cards,sections,keys,values,pairs,categories,revision] = await Promise.all([
                contents(s.cards), contents(s.sections), ...[s.progress.getAllKeys(),s.progress.getAll(),
                    s.selections.getAllKeys(),s.selections.getAll(),s.metadata.get("revision")].map(request)
            ]);
            families.sort((a,b) => a.created - b.created);
            const byFamily = new Map(families.map(f => [f.id,Object.assign(f,{cards:[],sections:[]})]));
            for (const [list,key] of [[cards,"cards"],[sections,"sections"]]) {
                list.sort((a,b) => a.ordinal - b.ordinal);
                for (const row of list) byFamily.get(row.family)[key].push(row);
            }
            const snapshot = {families,progress:new Map(keys.map((k,i) => [k,values[i]])),
                selections:new Map(pairs.map((p,i) => [JSON.stringify(p),categories[i]])), revision:revision ?? 0};
            return project ? project(snapshot) : snapshot;
        });
    }
}
