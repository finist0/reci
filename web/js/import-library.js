// The family owns source identities. Schedules refer to local card IDs so an
// edited headword, renamed section or corrected language preserves the answer.
const utf8 = new TextEncoder();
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
        const fields = [c.word, c.meaning, c.example ?? "", c.exampleTranslation ?? "", c.note ?? ""];
        const source = c.guid != null ? "g:" + c.guid : c.noteId != null ? "n:" + c.noteId : "t:" + JSON.stringify(fields);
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

function canonicalTag(tag) {
    if (typeof tag !== "string" || tag.length > 255 || !/^[A-Za-z]{1,8}(?:-[A-Za-z0-9]{1,8})*$/.test(tag) || /\s/.test(tag)) throw Error("invalidLanguage");
    let extension = false;
    return tag.toLowerCase().split("-").map((part,i) => {
        if (part.length === 1) extension = true;
        if (!i || extension) return part;
        if (/^[a-z]{4}$/.test(part)) return part[0].toUpperCase() + part.slice(1);
        return part.length === 2 ? part.toUpperCase() : part;
    }).join("-");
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
        try { return new ImportLibrary(await request(req)); }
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
    revision() {
        return this.transaction("readonly", async s => await request(s.metadata.get("revision")) ?? 0);
    }
    commit({id = uid(""), name, learned, translation}, preview, expected) {
        learned = canonicalTag(learned); translation = canonicalTag(translation);
        return this.change(expected, async (s,unchanged) => {
            const old = await request(s.families.get(id));
            if (old && (old.learned !== learned || old.translation !== translation)) throw Error("pairMismatch");
            const [cards, sections] = await Promise.all([s.cards, s.sections].map(store => request(store.index("family").getAll(id))));
            cards.sort((a,b) => a.ordinal - b.ordinal);
            sections.sort((a,b) => a.ordinal - b.ordinal);
            const result = mergePreview({cards,sections}, preview);
            if (old && result.cards.every((c,i) => c === cards[i]) && result.sections.every((s,i) => s === sections[i])) {
                unchanged();
                return id;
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
            s.families.put({...old,id,name:old?.name ?? name,learned,translation,size,
                created:old?.created ?? await request(s.metadata.get("revision")) ?? 0}, id);
            return id;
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
    async correct(id, learned, translation, expected) {
        learned = canonicalTag(learned);
        translation = canonicalTag(translation);
        const {languageStore} = await import("./decks.js");
        const {storedCardCount,clearMovedCursor} = await import("./store.js");
        let moved;
        await this.change(expected, async s => {
            const family = await request(s.families.get(id));
            if (!family) throw Error("missingFamily");
            if (family.learned !== learned) {
                const delta = storedCardCount(languageStore(learned)) - storedCardCount(languageStore(family.learned));
                const keys = await request(s.cards.index("family").getAllKeys(id));
                moved = [languageStore(family.learned),new Set(keys)];
                for (const key of keys) {
                    const p = await request(s.progress.get(key));
                    if (p?.showAt > 0) s.progress.put({...p,showAt:Math.max(0,p.showAt + delta)},key);
                }
            }
            s.families.put({...family,learned,translation},id);
        });
        if (moved) clearMovedCursor(...moved);
    }
    delete(id, expected) {
        return this.change(expected, async s => {
            const f = await request(s.families.get(id));
            if (!f) return;
            const cards = await request(s.cards.index("family").getAllKeys(id));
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
    put(family, id, progress, before = {}) {
        return this.studyWrite(async s => {
            if ((await request(s.cards.get(id)))?.family !== family) throw Error("missingCard");
            const saved = await request(s.progress.get(id)) ?? {};
            // An answer replaces a complete schedule. A star from another tab can
            // arrive between showing the card and committing that answer.
            const fields = new Set([...Object.keys(before), ...Object.keys(progress)]);
            const answered = [...fields].some(k => k !== "fav" && progress[k] !== before[k]);
            const merged = answered ? {...progress} : saved;
            merged.fav = before.fav === progress.fav ? saved.fav ?? false : progress.fav;
            s.progress.put(merged,id);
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
    select(learned, translation, categories) {
        return this.studyWrite(s => { s.selections.put(categories,[learned,translation]); });
    }
    snapshot(chooseTarget) {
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
            return {families,progress:new Map(keys.map((k,i) => [k,values[i]])),
                selections:new Map(pairs.map((p,i) => [JSON.stringify(p),categories[i]])), revision:revision ?? 0};
        });
    }
}
