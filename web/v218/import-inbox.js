export const limit = 64 * 1024 * 1024;
export function address(text) {
    if (typeof text !== "string" || text.length > 8192 || new TextEncoder().encode(text).length > 8192) throw Error("invalidURL");
    let url;
    try { url = new URL(text); } catch { throw Error("invalidURL"); }
    if (!/^https:\/\//i.test(text.trim()) || url.protocol !== "https:" || url.username || url.password || /\s/.test(text.trim())) throw Error("invalidURL");
    url.hash = "";
    return url.href;
}
// The last part of the link's path, readable: a name in Cyrillic comes percent-encoded.
export function linkName(url) {
    const name = new URL(url).pathname.split("/").pop();
    try {
        const text = decodeURIComponent(name);
        return /[\/\\\x00-\x1f]/.test(text) ? name : text;
    } catch { return name; }
}

const request = r => new Promise((resolve,reject) => {
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error);
});

const leaseMs = 90000;
const owner = crypto.randomUUID();
async function transact(fn,create = true) {
    if (!create && indexedDB.databases && !(await indexedDB.databases()).some(d => d.name === "reci-import-inbox")) return [];
    const locks = await globalThis.navigator?.locks?.query?.().catch(() => null);
    const reviewer = locks?.held.find(lock => lock.name === "reci-import-review")?.clientId;
    const open = indexedDB.open("reci-import-inbox",1);
    let absent = false;
    open.onupgradeneeded = () => {
        if (create) open.result.createObjectStore("jobs",{keyPath:"id"});
        else { absent = true; open.transaction.abort(); }
    };
    let db;
    let timer;
    try {
        db = await Promise.race([request(open),new Promise((_,reject) => {
            timer = setTimeout(() => reject(Error("storage")),3000);
            open.onblocked = () => reject(Error("storage"));
        })]);
    } catch (e) {
        open.onsuccess = () => open.result.close();
        if (absent) return [];
        throw e;
    } finally { clearTimeout(timer); }
    try {
        const tx = db.transaction("jobs","readwrite"), store = tx.objectStore("jobs");
        const complete = new Promise((ok,no) => {
            tx.oncomplete = ok; tx.onabort = () => no(tx.error ?? Error("aborted"));
        });
        try {
            const result = await fn(store,reviewer);
            await complete;
            return result;
        } catch (error) {
            try { tx.abort(); } catch {}
            await complete.catch(() => {});
            throw error;
        }
    } finally { db.close(); }
}
async function live(store,reviewer) {
    const jobs = await request(store.getAll());
    const cutoff = Date.now()-86400000;
    for (const j of jobs) if (j.reserved && j.time < Date.now()-180000) { store.delete(j.id); j.time = 0; j.until = 0; }
    const retained = j => j.time >= cutoff || j.until > Date.now() || reviewer && j.reviewer === reviewer;
    for (const j of jobs) if (!retained(j)) store.delete(j.id);
    return jobs.filter(retained).sort((a,b) => a.time-b.time);
}
export function stage({file,link,name,origin,deck,target,reserved},owned = true) {
    if (file && file.size > limit) throw Error("limit");
    const job = {id:crypto.randomUUID(),time:Date.now(),target,name};
    if (deck) job.deck = deck;
    if (reserved) job.reserved = true;
    if (owned) Object.assign(job,{owner,locked:!!globalThis.navigator?.locks,until:Date.now()+leaseMs});
    if (file) Object.assign(job,{file,name:name || file.name,origin});
    else if (link) job.link = address(link);
    return transact(async (s,reviewer) => {
        const active = await live(s,reviewer);
        if (owned && !reserved) job.reviewer = reviewer;
        if (active.length >= 4 || reserved && active.some(row => row.reserved)) throw Error("busy");
        s.add(job);
        return job;
    });
}
export async function jobs() {
    let timer;
    try {
        return await Promise.race([transact(live,false),new Promise((_,reject) => {
            timer = setTimeout(() => reject(Error("storage")),4000);
        })]);
    } finally { clearTimeout(timer); }
}
export const claim = (id,locked = false) => transact(async (store,reviewer) => {
    const row = await request(store.get(id));
    if (!row || row.reserved) throw Error("busy");
    const held = reviewer && reviewer === row.reviewer;
    if (row.owner && row.owner !== owner && (held || row.until > Date.now()) && !(locked && row.locked)) throw Error("busy");
    Object.assign(row,{owner,locked,reviewer,until:Date.now()+leaseMs});
    store.put(row);
    return row;
});
async function owned(store,id) {
    const row = await request(store.get(id));
    if (!row || row.owner !== owner) throw Object.assign(Error("busy"),{code:"lostReview"});
    return row;
}
export const renew = id => transact(async store => {
    const row = await owned(store,id);
    store.put({...row,until:Date.now()+leaseMs});
});
export const discard = id => transact(async store => { await owned(store,id); store.delete(id); });
export const replace = job => transact(async store => {
    await owned(store,job.id);
    store.put({...job,time:Date.now(),until:Date.now()+leaseMs});
});

async function bypassesPrivateRequests(controller,workers) {
    const channel = new MessageChannel();
    try {
        return await new Promise(resolve => {
            const timer = setTimeout(() => resolve(false),2000);
            channel.port1.onmessage = ({data}) => {
                clearTimeout(timer);
                resolve(data === true && workers.controller === controller);
            };
            controller.postMessage("bypass-private-download", [channel.port2]);
        });
    } finally { channel.port1.close(); }
}

export async function download(job,signal,transport = fetch,persist = replace) {
    const url = address(job.link);
    async function restart() {
        await persist({...job,partial:undefined,etag:undefined});
        delete job.partial; delete job.etag;
    }
    for (let attempt=0; attempt<2; attempt++) {
        const prior = job.partial, start = prior?.size || 0;
        const headers = start ? {Range:"bytes=" + start + "-", "If-Range":job.etag} : {};
        headers.Accept = "application/vnd.anki";
        if (globalThis.location?.origin === new URL(url).origin) {
            const workers = navigator.serviceWorker, controller = workers?.controller;
            if (controller && !await bypassesPrivateRequests(controller,workers)) throw Error("network");
        }
        let response;
        try { response = await transport(url,{headers,mode:"cors",credentials:"omit",cache:"no-store",redirect:"error",referrerPolicy:"no-referrer",signal}); }
        catch (e) {
            if (!start || signal?.aborted) throw e;
            await restart();
            continue;
        }
        const tag = response.headers.get("ETag");
        const range = /^bytes (\d+)-(\d+)\/(\d+)$/.exec(response.headers.get("Content-Range"));
        const resumed = response.status === 206;
        const encoding = response.headers.get("Content-Encoding");
        const byteRangeSafe = encoding === "identity" || (!encoding && response.type !== "cors");
        if (response.status === 416 || resumed && (!start || !range || !byteRangeSafe || +range[1] !== start || +range[2]+1 !== +range[3] || tag !== job.etag)) {
            await response.body?.cancel();
            if (!start) throw Error("network");
            await restart();
            continue;
        }
        if (response.status !== 200 && !resumed || !response.body) throw Object.assign(Error("network"),{status:response.status});
        if (!resumed && start) {
            await restart();
        }
        if (/^(?:text\/html|application\/xhtml\+xml)(?:;|$)/i.test(response.headers.get("Content-Type") ?? "")) {
            await response.body.cancel();
            throw Error("unsupportedFormat");
        }
        const parts = resumed ? [prior] : [];
        let size = resumed ? start : 0;
        const length = response.headers.get("Content-Length");
        if (Number(length) + size > limit || resumed && +range[3] > limit) { await response.body.cancel(); throw Error("limit"); }
        const reader = response.body.getReader();
        const resumable = /^"[^"]+"$/.test(tag) && byteRangeSafe;
        let checkpoint = resumed ? start : 0;
        async function checkpointBytes() {
            const partial = new Blob(parts);
            await persist({...job,partial,etag:tag});
            Object.assign(job,{partial,etag:tag});
            parts.splice(0,parts.length,partial);
            checkpoint = size;
        }
        try {
            while (true) {
                const {value,done} = await reader.read();
                if (done) break;
                size += value.byteLength;
                if (size > limit) { await reader.cancel(); throw Error("limit"); }
                parts.push(value);
                if (resumable && size-checkpoint >= 4*1024*1024) await checkpointBytes();
            }
            if (resumed ? size !== +range[3] : length !== null && byteRangeSafe && size !== Number(length)) throw Error("network");
        } catch (error) {
            await reader.cancel().catch(() => {});
            // Cross-origin servers must expose the validator and encoding for byte retries.
            if (resumable && size > checkpoint && error.name !== "QuotaExceededError" && error.message !== "limit") await checkpointBytes();
            throw error;
        }
        const disposition = response.headers.get("Content-Disposition") ?? "";
        let filename = /(?:^|;)\s*filename="([^"/\\]+)"/i.exec(disposition)?.[1];
        const extended = /(?:^|;)\s*filename\*=utf-8'[^']*'([^;\s]+)/i.exec(disposition)?.[1];
        if (extended) {
            try {
                const decoded = decodeURIComponent(extended);
                if (!/[\/\\\x00-\x1f]/.test(decoded)) filename = decoded;
            } catch {}
        }
        filename ??= /(?:^|;)\s*filename=([a-z0-9._-]+)(?:;|$)/i.exec(disposition)?.[1];
        const endpoint = linkName(url);
        const name = /\.colpkg$|^collection\.apkg$/i.test(endpoint) ? endpoint : filename || endpoint;
        // A report of a card names the link without its query and fragment: tokens live there.
        const origin = new URL(url);
        origin.search = "";
        const completed = {...job,file:new Blob(parts),name,origin:origin.href};
        delete completed.partial; delete completed.etag; delete completed.link;
        await persist(completed);
        delete job.partial; delete job.etag; delete job.link;
        Object.assign(job,completed);
        return;
    }
    throw Error("network");
}

export async function receiveShare(req,base,enqueue) {
    let reservation,reader,timer,overBudget = false;
    try {
        if (req.method !== "POST" || !/^multipart\/form-data\s*;/i.test(req.headers.get("Content-Type") ?? "")) throw Error("unsupportedFormat");
        const budget = limit + 65536;
        if (!req.body || Number(req.headers.get("Content-Length")) > budget) throw Error("limit");
        if (!enqueue) {
            reservation = await stage({target:null,reserved:true});
        }
        reader = req.body.getReader();
        timer = setTimeout(() => { overBudget = true; void reader.cancel().catch(() => {}); },120000);
        let size = 0;
        const bounded = new ReadableStream({
            async pull(controller) {
                const {value,done} = await reader.read();
                if (overBudget) throw Error("limit");
                if (done) { controller.close(); return; }
                size += value.byteLength;
                if (size > budget) { overBudget = true; throw Error("limit"); }
                controller.enqueue(value);
            },
            cancel: reason => reader.cancel(reason)
        });
        const form = await new Response(bounded,{headers:{"Content-Type":req.headers.get("Content-Type")}}).formData();
        const files = form.getAll("files");
        if (files.length > 1) throw Error("unsupportedFormat");
        const file = files[0], link = form.get("url") || form.get("text");
        if (file ? !(file instanceof Blob) : typeof link !== "string" || !link) throw Error("unsupportedFormat");
        let job;
        if (enqueue) job = await enqueue({file,link});
        else {
            if (file?.size > limit) throw Error("limit");
            job = {...reservation,owner:null,reserved:false,until:0,...(file ? {file,name:file.name} : {link:address(link)})};
            await transact(async store => { await owned(store,job.id); store.put(job); });
            reservation = null;
        }
        return Response.redirect(new URL("./#import=" + job.id,base),303);
    } catch (e) {
        const code = overBudget ? "limit" : e.name === "QuotaExceededError" ? "quota" : ["limit","busy","invalidURL"].includes(e.message) ? e.message : "unsupportedFormat";
        return Response.redirect(new URL("./#import-error=" + code,base),303);
    } finally {
        clearTimeout(timer);
        await reader?.cancel().catch(() => {});
        if (reservation) await discard(reservation.id).catch(() => {});
    }
}
