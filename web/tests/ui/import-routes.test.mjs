import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync,mkdtempSync,rmSync} from "node:fs";
import {tmpdir} from "node:os";
import {join} from "node:path";
import {execFileSync} from "node:child_process";
import {createServer} from "node:https";
import {createHash,X509Certificate} from "node:crypto";
import {gunzipSync} from "node:zlib";
import {fileURLToPath} from "node:url";
import {launch,serve} from "./chrome.mjs";
import {openSettings} from "./settings-navigation.mjs";

const decks = readFileSync(new URL("../../js/decks.js",import.meta.url),"utf8");
const tsv = new URL("../../../tests/anki/pair.tsv",import.meta.url);
async function app(t,enabled,preload) {
    const files = enabled ? {"/web/js/decks.js":decks.replace("ANKI_IMPORT_ENABLED = false","ANKI_IMPORT_ENABLED = true")} : {};
    const server = await serve({files});
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    if (preload) await page.send("Page.addScriptToEvaluateOnNewDocument",{source:preload});
    await page.open(server.url);
    return page;
}
const dialog = "dialog.import-dialog";
async function button(page,text) {
    await page.waitFor(`[...document.querySelectorAll("dialog button")].some(b => b.textContent === ${JSON.stringify(text)} && !b.hidden && !b.matches(":disabled"))`);
    await page.tap(dialog+" button",text);
}
async function value(page,title,value) {
    const field = `[...document.querySelectorAll("dialog[open] label")].find(label =>
        label.textContent === ${JSON.stringify(title)} && label.control?.matches("input:enabled"))?.control`;
    // Preview reads the worker result before it creates the editable fields.
    try { await page.waitFor(field); }
    catch (error) {
        const shown = await page.eval('document.querySelector("dialog[open]")?.innerText');
        throw new Error(`Expected editable field "${title}". Open dialog: ${shown ?? "(none)"}`,{cause:error});
    }
    await page.eval(`(() => {
        const input = ${field};
        input.value = ${JSON.stringify(value)};
        input.dispatchEvent(new Event("input",{bubbles:true}));
    })()`);
}
async function mappingSample(page,expected) {
    const fieldset = "dialog.import-dialog[open] fieldset:enabled";
    try {
        await page.waitFor(`[...document.querySelectorAll(${JSON.stringify(fieldset+" p")})]
            .some(p => p.textContent === ${JSON.stringify(expected)})`);
    } catch (error) {
        const state = await page.eval(`(() => {
            const dialog = document.querySelector("dialog[open]");
            const header = Array.from(dialog?.querySelectorAll("label") ?? [])
                .find(l => l.textContent === "Первая строка содержит названия полей")?.control;
            return {text:dialog?.innerText,headerChecked:header?.checked,busy:dialog?.querySelector("fieldset")?.disabled};
        })()`);
        throw new Error(`Expected mapping sample "${expected}". Dialog: ${JSON.stringify(state)}`,{cause:error});
    }
}
async function useTsvHeader(page,expected) {
    // Continue leaves its old controls on screen while the worker reads the file.
    await mappingSample(page,"French — Word");
    await page.eval(`(() => {
        const label = [...document.querySelectorAll("dialog[open] fieldset:enabled label")]
            .find(l => l.textContent === "Первая строка содержит названия полей");
        const input = label?.control;
        if (!input?.matches('input[type="checkbox"]:enabled') || input.checked) throw Error("Expected unchecked TSV header");
        input.click();
    })()`);
    await mappingSample(page,expected);
}
async function familyButton(page,name) {
    await page.waitFor(`[...document.querySelectorAll("dialog button")].some(b => b.textContent.startsWith(${JSON.stringify(name+" · ")}))`);
    await page.tap("dialog button",name);
}
const snapshot = page => page.eval(`(async () => {
    const db = await (await import("./js/import-library.js")).ImportLibrary.open(indexedDB,false);
    if (!db) return null;
    try { const s = await db.snapshot(); return {families:s.families,progress:[...s.progress],revision:s.revision}; }
    finally { db.channel?.close(); db.db.close(); }
})()`);

test("the shipping app registers its ordinary worker and has no import row, database or cached reader",async t => {
    const page = await app(t,false,`
        window.privateOpens = 0;
        const open = IDBFactory.prototype.open;
        IDBFactory.prototype.open = function(name,...args) {
            if (name.startsWith("reci-import")) window.privateOpens++;
            return open.call(this,name,...args);
        };
    `);
    await openSettings(page);
    assert.equal(await page.eval("privateOpens"),0);
    assert.equal(await page.eval('!!document.querySelector("[data-act=importdeck]")'),false);
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js")',60000);
    const state = await page.eval(`(async () => ({
        manifest:await fetch(document.querySelector('link[rel=manifest]').href).then(r => r.json()),
        worker:(await navigator.serviceWorker.ready).active.scriptURL,
        names:(await indexedDB.databases()).map(db => db.name),
        cached:(await (await caches.open("reci")).keys()).map(r => r.url),
        fetched:performance.getEntriesByType("resource").map(r => r.name)
    }))()`);
    await page.tap('[data-act="categories"]');
    assert.equal(await page.eval('!!document.querySelector("[data-act=importdeck]")'),false);
    assert.equal(state.manifest.share_target,undefined);
    assert.match(state.worker,/\/sw\.js$/);
    assert.ok(!state.names.some(n => n.startsWith("reci-import")));
    assert.ok(![...state.cached,...state.fetched].some(url => /import-(screen|library|worker|inbox)|vendor\/anki/.test(url)));
});

test("picker review resumes, swaps the mapped pair and retries study without a second publication",async t => {
    const page = await app(t,true);
    await openSettings(page);
    const order = await page.eval('[...document.querySelectorAll(".setting")].map(e => e.dataset.act)');
    assert.equal(order[order.indexOf("importdeck")+1],"categories");
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]")');
    const root = (await page.send("DOM.getDocument")).root.nodeId;
    const {nodeId} = await page.send("DOM.querySelector",{nodeId:root,selector:"dialog input[type=file]"});
    await page.send("DOM.setFileInputFiles",{nodeId,files:[fileURLToPath(tsv)]});
    await page.waitFor('document.querySelector("dialog").textContent.includes("Поменять поля местами")');
    await page.reload();
    await button(page,"Продолжить");
    await useTsvHeader(page,"bread — pain");
    await button(page,"Поменять поля местами");
    await mappingSample(page,"pain — bread");
    await button(page,"Предпросмотр");
    await value(page,"Название колоды","Cours");
    await value(page,"Учу","fr"); await value(page,"Перевод на","en");
    await page.eval(`import("./js/import-library.js").then(({ImportLibrary}) => {
        const select = ImportLibrary.prototype.selectPublication;
        ImportLibrary.prototype.selectPublication = function() {
            ImportLibrary.prototype.selectPublication = select;
            return Promise.reject(Error("injected"));
        };
    })`);
    await button(page,"Сохранить и учить");
    await page.waitFor('document.querySelector("dialog [role=status]").textContent.includes("Не удалось")');
    const published = (await snapshot(page)).families;
    assert.equal(published.length,1);
    assert.equal(await page.eval('import("./js/decks.js").then(d => d.current().target)'),"sr");
    await page.eval(`import("./js/import-library.js").then(({ImportLibrary}) => {
        const put = ImportLibrary.prototype.put;
        ImportLibrary.prototype.put = function(...args) {
            if (args[4] !== "show") return put.apply(this,args);
            ImportLibrary.prototype.put = put;
            return Promise.reject(Error("failed first showing"));
        };
    })`);
    await button(page,"Сохранить и учить");
    await page.waitFor('!document.querySelector("dialog") && document.querySelector(".headword")');
    const saved = await snapshot(page);
    assert.equal(saved.families.length,1);
    assert.equal(saved.families[0].id,published[0].id);
    assert.equal(saved.families[0].learned,"fr");
    assert.equal(saved.families[0].translation,"en");
    assert.ok(saved.families[0].cards.some(c => c.fields[0] === "pain" && c.fields[1] === "bread"));
    const head = await page.eval('document.querySelector(".headword").textContent');
    assert.ok(saved.families[0].cards.some(c => c.fields[0] === head),head);
    await page.waitFor('document.body.innerText.includes("Не удалось сохранить изменения в колоде")');
    assert.equal(await page.eval('import("./js/repo.js").then(r => r.progress(r.current()).seen)'),0);
    await page.tap('[data-act="mark"][data-arg="3"]');
    await page.waitFor('import("./js/repo.js").then(r => r.answerOf(r.current()) === 3 && r.progress(r.current()).seen === 1)');
    await page.eval(`import("./js/import-library.js").then(({ImportLibrary}) => {
        const put = ImportLibrary.prototype.put;
        ImportLibrary.prototype.put = function() {
            ImportLibrary.prototype.put = put;
            return Promise.reject(Error("injected"));
        };
    })`);
    await page.tap('[data-act="mark"][data-arg="1"]');
    await page.waitFor('document.body.innerText.includes("Не удалось сохранить изменения в колоде")');
    assert.equal(await page.eval('import("./js/repo.js").then(r => r.answerOf(r.current()))'),3);
    await page.tap('[data-act="fav"]');
    await page.waitFor('import("./js/repo.js").then(r => r.progress(r.current()).fav)');
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await familyButton(page,"Cours");
    await value(page,"Название колоды","<b>Renamed</b>");
    await button(page,"Переименовать");
    await page.waitFor('document.querySelector("dialog").textContent.includes("Renamed")');
    assert.equal(await page.eval('!!document.querySelector("dialog button b")'),false);
    await familyButton(page,"<b>Renamed</b>");
    await page.eval(`(() => {
        const file = new File([${JSON.stringify(readFileSync(tsv,"utf8"))}],"pair.export");
        const dataTransfer = new DataTransfer(); dataTransfer.items.add(file);
        document.querySelector("dialog").dispatchEvent(new DragEvent("drop",{dataTransfer}));
    })()`);
    await useTsvHeader(page,"pain — bread");
    await button(page,"Предпросмотр");
    await page.waitFor('document.querySelector("dialog").textContent.includes("Без изменений: 6")');
    await button(page,"Сохранить колоду");
    await button(page,"Мои колоды");
    assert.equal((await snapshot(page)).families[0].id,saved.families[0].id);
    await familyButton(page,"<b>Renamed</b>");
    await value(page,"Перевод на","de");
    await page.eval("window.confirm = () => true");
    await button(page,"Изменить языки");
    await page.waitFor('document.querySelector("dialog").textContent.includes("fr → de")');
    assert.equal((await snapshot(page)).progress.filter(([,p]) => p.fav).length,1);
    await familyButton(page,"<b>Renamed</b>");
    await button(page,"Удалить колоду");
    await page.waitFor('document.querySelector("dialog [role=status]").textContent.includes("Изменения сохранены")');
    assert.equal((await snapshot(page)).families.length,0);
});

test("the enabled share target stages a link before navigation and downloads only on confirmation",async t => {
    const page = await app(t,true);
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw-import.js") && document.querySelector("link[rel=manifest]").href.endsWith("/manifest-import.webmanifest")',60000);
    const action = await page.eval('fetch(document.querySelector("link[rel=manifest]").href).then(r => r.json()).then(m => m.share_target.action)');
    assert.equal(action,"receive-deck");
    // Exercise the browser's CORS check on a second origin. Only this fresh
    // test browser trusts the short-lived, loopback-only fixture certificate.
    const dir = mkdtempSync(join(tmpdir(),"reci-cors-"));
    t.after(() => rmSync(dir,{recursive:true,force:true}));
    const key = join(dir,"key.pem"), cert = join(dir,"cert.pem");
    execFileSync("openssl",["req","-x509","-newkey","rsa:2048","-nodes","-days","1","-subj","/CN=localhost",
        "-keyout",key,"-out",cert],{stdio:"ignore"});
    let calls = 0;
    const origin = await page.eval("location.origin");
    const remote = createServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res) => {
        if (++calls > 1) res.setHeader("Access-Control-Allow-Origin",origin);
        res.setHeader("Content-Type","text/tab-separated-values");
        res.end(readFileSync(tsv));
    });
    await new Promise((ok,no) => remote.once("error",no).listen(0,"127.0.0.1",ok));
    t.after(() => remote.close());
    await page.send("Security.enable");
    await page.send("Security.setIgnoreCertificateErrors",{ignore:true});
    const address = "https://127.0.0.1:" + remote.address().port + "/cards.tsv?token=private";
    await page.eval(`(() => {
        const form = document.createElement("form");
        Object.assign(form,{method:"post",action:${JSON.stringify(action)},enctype:"multipart/form-data"});
        const input = document.createElement("input");
        Object.assign(input,{name:"url",value:${JSON.stringify(address)}});
        form.append(input); document.body.append(form); form.submit();
    })()`);
    await page.waitFor(`document.querySelector('dialog input[type=url]')?.value === ${JSON.stringify(address)}`);
    assert.ok(!(await page.eval("performance.getEntriesByType('resource').map(e => e.name)")).includes(address));
    assert.equal(calls,0);
    await button(page,"Скачать и проверить");
    await page.waitFor('document.querySelector("dialog [role=status]").textContent.includes("CORS")');
    await button(page,"Скачать и проверить");
    await button(page,"Предпросмотр");
    assert.equal(calls,2);
    await page.waitFor('document.querySelector("dialog").textContent.includes("Определено автоматически")');
    await button(page,"Закрыть");
    assert.equal(await snapshot(page),null);
    assert.deepEqual(await page.eval('import("./js/import-inbox.js").then(i => i.jobs())'),[]);
    assert.ok(!(await page.eval('(async () => (await (await caches.open("reci")).keys()).map(r => r.url))()')).includes(address));
});

test("cancelling a pasted link during the staging transaction also retires the signed URL",async t => {
    const page = await app(t,true);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=url]")');
    await value(page,"Ссылка HTTPS","https://example.invalid/cards?private=1");
    await page.eval(`(() => {
        const add = IDBObjectStore.prototype.add;
        IDBObjectStore.prototype.add = function(row,...args) {
            const request = add.call(this,row,...args);
            if (this.name === "jobs" && row.link) {
                IDBObjectStore.prototype.add = add;
                queueMicrotask(() => [...document.querySelectorAll("dialog button")].find(b => b.textContent === "Отмена").click());
            }
            return request;
        };
        const fetch = window.fetch;
        window.fetch = (...args) => {
            if (String(args[0]).includes("private=1")) window.sentPrivateURL = true;
            return fetch(...args);
        };
    })()`);
    await button(page,"Скачать и проверить");
    await page.waitFor('!document.querySelector("dialog fieldset").disabled && document.querySelector("dialog input[type=url]").value === ""');
    assert.deepEqual(await page.eval('import("./js/import-inbox.js").then(i => i.jobs())'),[]);
    assert.equal(await page.eval('!!window.sentPrivateURL'),false);
});

test("a shared package reaches the offline worker and a quota failure leaves review open for retry",async t => {
    const page = await app(t,true);
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw-import.js") && document.querySelector("link[rel=manifest]").href.endsWith("/manifest-import.webmanifest")',60000);
    const bytes = readFileSync(new URL("../../../tests/anki/modern.apkg",import.meta.url)).toString("base64");
    await page.offline(true);
    await page.eval(`(() => {
        const form = document.createElement("form");
        Object.assign(form,{method:"post",action:"receive-deck",enctype:"multipart/form-data"});
        const input = document.createElement("input"), dt = new DataTransfer();
        Object.assign(input,{type:"file",name:"files"});
        const bytes = Uint8Array.from(atob(${JSON.stringify(bytes)}),s => s.charCodeAt(0));
        dt.items.add(new File([bytes],"modern.apkg")); input.files = dt.files;
        form.append(input); document.body.append(form); form.submit();
    })()`);
    await button(page,"Предпросмотр");
    await page.waitFor('document.querySelector("dialog").textContent.includes("ねこ")');
    assert.ok(await page.eval(`[...document.querySelectorAll("dialog h4")].some(h =>
        h.textContent === "Vocabulary · Карточек: 1" && h.nextElementSibling?.textContent.includes("ねこ"))`));
    await value(page,"Учу","ja"); await value(page,"Перевод на","ru");
    await page.eval(`import("./js/import-library.js").then(({ImportLibrary}) => {
        const save = ImportLibrary.prototype.commit;
        ImportLibrary.prototype.commit = function() {
            ImportLibrary.prototype.commit = save;
            return Promise.reject(new DOMException("quota","QuotaExceededError"));
        };
    })`);
    await button(page,"Сохранить колоду");
    await page.waitFor('document.querySelector("dialog [role=status]").textContent.includes("Недостаточно места")');
    assert.deepEqual((await snapshot(page)).families,[]);
    await button(page,"Сохранить колоду");
    await page.waitFor('document.querySelector("dialog fieldset").textContent.includes("Изменения сохранены")');
    assert.equal((await snapshot(page)).families.length,1);
});

test("two connections cannot reuse a receipt or move a subset after another session stars its card",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./js/import-library.js");
        const a = await ImportLibrary.open(), b = await ImportLibrary.open();
        try {
            const pair = {id:"stable",name:"A",learned:"fr",translation:"en"};
            const first = {id:"A",name:"A"}, second = {id:"B",name:"B"};
            const card = {notetypeId:"Text",guid:"one",word:"pain",meaning:"bread",sections:[first,second]};
            const full = {cards:[card]}, review = {job:"first",mapping:{Text:["Front","Back"]}};
            const [p,q] = await Promise.allSettled([a.commit(pair,full,0,review),b.commit(pair,full,0,review)]);
            const before = await b.snapshot(), id = before.families[0].cards[0].id;
            const receipt = await b.published("first");
            await b.put("stable",id,{seen:1,fav:true,state:3,due:321,phase:3});
            const observed = await a.put("stable",id,{seen:1,last:10,state:0},{seen:0,state:0},"show");
            if (observed.seen !== 2 || observed.state !== 3 || observed.due !== 321 || !observed.fav) throw Error("lost durable answer");
            const failure = async task => { try { await task; return "saved"; } catch (e) { return e.message; } };
            const stale = await failure(a.delete("stable",1,[1,0,0]));
            const subset = {cards:[{...card,sections:[first]}]};
            const partial = await failure(a.commit({...pair,translation:"de"},subset,1,{...review,job:"partial",impact:[1,1,1]}));
            const repeated = await a.commit(pair,subset,1,{...review,job:"unchanged"});
            const reverse = {cards:[{...card,word:"bread",meaning:"pain"}]};
            const unsafe = await failure(b.commit(pair,reverse,1,{...review,job:"reverse"}));
            const after = await a.snapshot();
            return {wins:[p,q].filter(v => v.status === "fulfilled").length,receipt,stale,partial,unsafe,
                rev:after.revision,star:after.progress.get(id).fav,selected:repeated.sections,edges:after.families[0].cards[0].sections};
        } finally {
            for (const db of [a,b]) { db.channel?.close(); db.db.close(); }
        }
    })()`);
    assert.equal(result.wins,1);
    assert.equal(result.receipt.id,"stable");
    assert.equal(result.stale,"staleRevision");
    assert.equal(result.partial,"invalidMapping");
    assert.equal(result.unsafe,"invalidMapping");
    assert.equal(result.rev,1);
    assert.equal(result.star,true);
    assert.equal(result.selected.length,1);
    assert.deepEqual(result.edges,result.receipt.sections);
});

test("undoing a private tick restores the next interval and keeps a concurrent showing and star",async t => {
    const page = await app(t,true);
    await openSettings(page);
    const result = await page.eval(`(async () => {
        const R = await import("./js/repo.js"), S = await import("./js/schedule.js");
        const {emptyProgress} = await import("./js/store.js");
        const {ImportLibrary} = await import("./js/import-library.js");
        const db = await ImportLibrary.open();
        // Hold broadcasts so undo must merge the other writer's durable changes.
        db.channel?.close(); db.channel = null;
        try {
            const family = {id:"undo",name:"Undo",learned:"ja",translation:"de"};
            const cards = [{guid:"one",word:"ねこ",meaning:"Katze",notetypeId:"Text",sections:[{id:"A",name:"A"}]}];
            const publication = await db.commit(family,{cards},0,{job:"undo",mapping:{Text:["Front","Back"]}});
            await R.importChanged(publication);
            const card = R.words.find(w => w.family === family.id);
            const before = {...R.progress(card)};
            if (!await R.setLearned(card)) throw Error("first tick rejected");
            const ticked = R.progress(card);
            await db.put(family.id,card.key,{last:123},before,"show");
            await db.put(family.id,card.key,{},before,"star");
            if (!await R.setLearned(card)) throw Error("undo rejected");
            const restored = {...emptyProgress,...(await db.snapshot()).progress.get(card.key)};
            return {before,restored,long:ticked.ivl,next:S.learned(restored,0,false).ivl};
        } finally { db.db.close(); }
    })()`);
    assert.equal(result.long,21);
    assert.deepEqual(result.restored,{...result.before,fav:true,seen:result.before.seen+1,last:Math.max(result.before.last,123)});
    assert.equal(result.next,7);
});

test("an installed shipping profile survives an update check and a partial offline module refresh",async t => {
    // Immutable install/update responses from git show d64a008a:<path>.
    // Keep them with the test so a shallow CI checkout can upgrade offline.
    const files = JSON.parse(gunzipSync(readFileSync(new URL("./fixtures/upgrade-d64a008a.json.gz",import.meta.url))));
    const baselineRepo = files["/web/js/repo.js"];
    const installs = [];
    const server = await serve({files,onRequest:req => { if (req.url === "/web/privacy.html") installs.push(req.url); }});
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js")',60000);
    const count = installs.length;
    assert.ok(count > 0);
    for (const path of Object.keys(files)) delete files[path];
    assert.equal(await page.eval(`(async () => {
        const reg = await navigator.serviceWorker.ready;
        let found = false;
        reg.onupdatefound = () => { found = true; };
        await reg.update();
        return found || !!reg.installing || !!reg.waiting;
    })()`),false);
    assert.equal(installs.length,count);
    const cacheModule = (name,source) => page.eval(`caches.open("reci").then(c =>
        c.put(${JSON.stringify("./js/"+name)},new Response(${JSON.stringify(source)},{headers:{"Content-Type":"text/javascript"}})))`);
    await cacheModule("repo.js",readFileSync(new URL("../../js/repo.js",import.meta.url),"utf8"));
    await page.offline(true);
    assert.equal(await page.eval(`fetch("privacy.html?offline",{cache:"no-store",headers:{Accept:"application/vnd.anki"}}).then(r => r.ok)`),true);
    await page.reload();
    await page.waitFor('document.querySelector(".headword")');
    assert.equal(await page.eval('import("./js/decks.js").then(d => d.ANKI_IMPORT_ENABLED)'),false);

    await cacheModule("repo.js",baselineRepo);
    await cacheModule("ui.js",readFileSync(new URL("../../js/ui.js",import.meta.url),"utf8"));
    await page.reload();
    await page.tap('[data-act="categories"]');
    await page.tap('[data-act="list"][data-arg="L1"]');
    await page.waitFor('document.querySelector(".screen.list .row-tick")');
    const key = await page.eval(`import("./js/repo.js").then(R => [...document.querySelectorAll(".row-tick")]
        .map(el => el.dataset.arg).find(key => !R.progress(R.word(key)).seen && !R.progress(R.word(key)).state))`);
    assert.ok(key,"Expected a fresh shipped word");
    const tick = ".row-tick[data-arg="+JSON.stringify(key)+"]";
    const progress = () => page.eval(`import("./js/repo.js").then(R => R.progress(R.word(${JSON.stringify(key)})))`);
    const before = await progress();
    await page.tap(tick);
    const learned = await progress();
    assert.deepEqual([learned.state,learned.phase,learned.ivl],[3,3,21]);
    await page.tap(tick);
    assert.deepEqual(await progress(),before);
});

test("private HTTPS requests require the enabled controller and a retired association keeps POST local",async t => {
    const dir = mkdtempSync(join(tmpdir(),"reci-controller-"));
    t.after(() => rmSync(dir,{recursive:true,force:true}));
    const key = join(dir,"key"),cert = join(dir,"cert");
    execFileSync("openssl",["req","-x509","-newkey","rsa:2048","-nodes","-days","1","-subj","/CN=localhost",
        "-keyout",key,"-out",cert],{stdio:"ignore"});
    const files = {"/web/private.php":"first"}, sent = [];
    const server = await serve({files,tls:{key:readFileSync(key),cert:readFileSync(cert)},onRequest:req => {
        if (req.url.startsWith("/web/private.php") || req.method === "POST" && req.url === "/web/receive-deck") sent.push(req.url);
    }});
    t.after(() => server.close());
    const publicKey = new X509Certificate(readFileSync(cert)).publicKey.export({type:"spki",format:"der"});
    const page = await launch({trustedSpki:createHash("sha256").update(publicKey).digest("base64")});
    t.after(() => page.close());
    await page.open(server.url);
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js")');
    const read = token => page.eval(`(async () => {
        const {download} = await import("./js/import-inbox.js");
        const job = {link:new URL("private.php?token="+${JSON.stringify(token)},location.href).href};
        try { await download(job,undefined,fetch,async () => {}); return await job.file.text(); }
        catch (e) { return e.message; }
    })()`);
    assert.equal(await read("a"),"network");
    assert.deepEqual(sent,[]);
    files["/web/js/decks.js"] = decks.replace("ANKI_IMPORT_ENABLED = false","ANKI_IMPORT_ENABLED = true");
    await page.eval('navigator.serviceWorker.register("sw-import.js")');
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw-import.js")');
    assert.equal(await read("a"),"first");
    files["/web/private.php"] = "second";
    assert.equal(await read("b"),"second");
    assert.deepEqual(sent,["/web/private.php?token=a","/web/private.php?token=b"]);
    assert.ok(!(await page.eval('(async () => (await (await caches.open("reci")).keys()).map(r => r.url))()')).some(u => u.includes("private.php")));
    await page.reload();
    await page.waitFor('document.querySelector("link[rel=manifest]").href.endsWith("/manifest-import.webmanifest")');
    delete files["/web/js/decks.js"];
    await page.eval('navigator.serviceWorker.register("sw.js")');
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js")');
    // Update the installed receiver with the disabled release before using the old association.
    await page.eval(`(async () => {
        const reg = await navigator.serviceWorker.getRegistration("receive-deck");
        window.enabledReceiver = reg.active;
        await reg.update();
    })()`);
    await page.waitFor(`navigator.serviceWorker.getRegistration("receive-deck").then(r =>
        r.active && r.active !== window.enabledReceiver && r.active.state === "activated")`);
    await page.eval(`(() => {
        const form = document.createElement("form");
        Object.assign(form,{method:"post",action:"receive-deck",enctype:"multipart/form-data"});
        const input = document.createElement("input");
        Object.assign(input,{name:"url",value:"https://example.invalid/retired?token=c"});
        form.append(input); document.body.append(form); window.beforeRollback = true; form.submit();
    })()`);
    await page.waitFor('!window.beforeRollback && location.pathname.endsWith("/web/")');
    assert.ok(!sent.includes("/web/receive-deck"));
    assert.deepEqual(await page.eval('import("./js/import-inbox.js").then(i => i.jobs())'),[]);
});

test("another inbox owner cannot discard a leased review and an aborted reservation leaves no job",async t => {
    const page = await app(t,true);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Закрыть");
    await page.waitFor('!document.querySelector("dialog.import-dialog")');
    const result = await page.eval(`(async () => {
        const a = await import("./js/import-inbox.js"), b = await import("./js/import-inbox.js?other-realm");
        const j = await a.stage({link:"https://example.invalid/owned"});
        const db = await new Promise(ok => { const r = indexedDB.open("reci-import-inbox"); r.onsuccess = () => ok(r.result); });
        await new Promise(ok => { const tx = db.transaction("jobs","readwrite"); tx.objectStore("jobs").put({...j,time:0}); tx.oncomplete = ok; });
        db.close();
        const blocked = async fn => { try { await fn(); return false; } catch (e) { return e.message === "busy"; } };
        const lease = await blocked(() => b.claim(j.id)) && await blocked(() => b.discard(j.id)) &&
            await blocked(() => b.replace(j)) && (await a.jobs()).some(row => row.id === j.id);
        await a.discard(j.id);
        const suspended = await navigator.locks.request("reci-import-review",async () => {
            const frozen = await a.stage({link:"https://example.invalid/held"});
            const db = await new Promise(ok => { const r = indexedDB.open("reci-import-inbox"); r.onsuccess = () => ok(r.result); });
            await new Promise(ok => {
                const tx = db.transaction("jobs","readwrite");
                tx.objectStore("jobs").put({...frozen,time:0,until:0});
                tx.oncomplete = ok;
            });
            db.close();
            const kept = (await b.jobs()).some(row => row.id === frozen.id) && await blocked(() => b.claim(frozen.id));
            await a.discard(frozen.id);
            return kept;
        });
        const add = IDBObjectStore.prototype.add;
        IDBObjectStore.prototype.add = function(...args) {
            const r = add.apply(this,args); this.transaction.abort(); return r;
        };
        let aborted = false;
        try { await a.stage({link:"https://example.invalid/abort"}); } catch { aborted = true; }
        finally { IDBObjectStore.prototype.add = add; }
        return {lease,suspended,aborted,remaining:(await a.jobs()).length};
    })()`);
    assert.deepEqual(result,{lease:true,suspended:true,aborted:true,remaining:0});
});

test("a resumed fallback review cannot publish or discard another owner's job",async t => {
    const page = await app(t,true,'Object.defineProperty(navigator,"locks",{value:undefined})');
    await openSettings(page);
    for (const action of ["Сохранить колоду","Закрыть"]) {
        await page.tap('[data-act="importdeck"]');
        await page.waitFor('document.querySelector("dialog input[type=file]:enabled")');
        await page.eval(`(() => {
            const dataTransfer = new DataTransfer();
            dataTransfer.items.add(new File(["one\\ttwo"],"held.tsv"));
            document.querySelector("dialog").dispatchEvent(new DragEvent("drop",{dataTransfer}));
        })()`);
        await button(page,"Предпросмотр");
        await value(page,"Учу","en"); await value(page,"Перевод на","fr");
        await page.eval(`(async () => {
            const other = await import("./js/import-inbox.js?takeover");
            const [job] = await other.jobs();
            const db = await new Promise(ok => { const r = indexedDB.open("reci-import-inbox"); r.onsuccess = () => ok(r.result); });
            await new Promise(ok => {
                const tx = db.transaction("jobs","readwrite");
                tx.objectStore("jobs").put({...job,until:0}); tx.oncomplete = ok;
            });
            db.close();
            await other.claim(job.id);
            if (${JSON.stringify(action)} === "Сохранить колоду") await other.discard(job.id);
        })()`);
        await button(page,action);
        if (action === "Сохранить колоду") {
            await page.waitFor('document.querySelector("dialog [role=status]")?.textContent.includes("другой импорт")');
            await button(page,"Закрыть");
        }
        await page.waitFor('!document.querySelector("dialog.import-dialog")');
        assert.deepEqual((await snapshot(page))?.families ?? [],[]);
        if (action === "Закрыть") await page.eval(`(async () => {
            const other = await import("./js/import-inbox.js?takeover");
            const [job] = await other.jobs();
            await other.discard(job.id);
        })()`);
    }
});

test("cancelling a claimed share during catalogue discovery removes its URL",async t => {
    const page = await app(t,true);
    await openSettings(page);
    await page.eval(`(async () => {
        const inbox = await import("./js/import-inbox.js");
        await inbox.stage({link:"https://example.invalid/private"},false);
        const {ImportLibrary} = await import("./js/import-library.js");
        const open = ImportLibrary.open;
        ImportLibrary.open = async function(...args) {
            ImportLibrary.open = open;
            await new Promise(ok => { window.releaseCatalogue = ok; });
            return open.apply(this,args);
        };
    })()`);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor("window.releaseCatalogue");
    await button(page,"Отмена");
    await page.eval("releaseCatalogue()");
    await page.waitFor('document.querySelector("dialog input[type=url]")?.value === ""');
    assert.deepEqual(await page.eval('import("./js/import-inbox.js").then(m => m.jobs())'),[]);
});

test("cancelling an opened-file write retires the bytes before mapping",async t => {
    const page = await app(t,true);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]")');
    await page.eval(`(() => {
        const put = IDBObjectStore.prototype.put;
        IDBObjectStore.prototype.put = function(row,...args) {
            const written = put.call(this,row,...args);
            if (this.name === "jobs" && row.opened) {
                IDBObjectStore.prototype.put = put;
                queueMicrotask(() => [...document.querySelectorAll("dialog button")].find(b => b.textContent === "Отмена").click());
            }
            return written;
        };
        const dataTransfer = new DataTransfer();
        dataTransfer.items.add(new File(["one\\ttwo"],"held.tsv"));
        document.querySelector("dialog").dispatchEvent(new DragEvent("drop",{dataTransfer}));
    })()`);
    await page.waitFor('!document.querySelector("dialog fieldset").disabled');
    assert.deepEqual(await page.eval('import("./js/import-inbox.js").then(m => m.jobs())'),[]);
    assert.ok(!(await page.eval('document.querySelector("dialog").innerText')).includes("Поменять поля местами"));
});

test("blocked inbox discovery allows study navigation and explicit entry can retry",async t => {
    const page = await app(t,true,`
        const databases = IDBFactory.prototype.databases;
        let calls = 0;
        IDBFactory.prototype.databases = function() {
            if (++calls === 1) return databases.call(this);
            window.probing = true;
            return new Promise(() => {});
        };
        window.restoreProbe = () => { IDBFactory.prototype.databases = databases; };
        window.alert = msg => { window.alertText = msg; };
    `);
    await page.waitFor("window.probing");
    await openSettings(page);
    assert.ok(await page.eval('!!document.querySelector("[data-act=importdeck]")'));
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('window.alertText?.includes("Не удалось")');
    await page.eval("restoreProbe()");
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]")');
});

test("a pending multipart body reserves capacity before another share can read",async t => {
    const page = await app(t,true);
    const state = await page.eval(`(async () => {
        const inbox = await import("./js/import-inbox.js");
        const slot = await inbox.stage({reserved:true});
        const form = new FormData();
        form.append("url","https://example.invalid/file");
        const req = new Request(new URL("receive-deck",location.href),{method:"POST",body:form});
        const reply = await inbox.receiveShare(req,location.href);
        await inbox.discard(slot.id);
        return [new URL(reply.headers.get("Location")).hash,req.bodyUsed,(await inbox.jobs()).length];
    })()`);
    assert.deepEqual(state,["#import-error=busy",false,0]);
});

test("a subset with padded language tags previews and saves to its original family",async t => {
    const page = await app(t,true);
    const bytes = readFileSync(new URL("../../../tests/anki/modern.apkg",import.meta.url)).toString("base64");
    const drop = () => page.eval(`(() => {
        const dataTransfer = new DataTransfer();
        dataTransfer.items.add(new File([Uint8Array.from(atob(${JSON.stringify(bytes)}),v => v.charCodeAt(0))],"vocab.apkg"));
        document.querySelector("dialog").dispatchEvent(new DragEvent("drop",{dataTransfer}));
    })()`);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]")');
    await drop();
    await button(page,"Предпросмотр");
    await value(page,"Название колоды","Subset");
    await value(page,"Учу","ja"); await value(page,"Перевод на","ru");
    await button(page,"Сохранить колоду");
    await button(page,"Мои колоды");
    const [first] = (await snapshot(page)).families;
    await familyButton(page,"Subset");
    await drop();
    await page.waitFor('Array.from(document.querySelectorAll("dialog label")).some(l => l.textContent.endsWith("Japanese"))');
    await page.tap("dialog label","Japanese");
    await button(page,"Предпросмотр");
    await value(page,"Учу","ja ");
    const shown = await page.eval('document.querySelector("dialog").innerText');
    assert.ok(!shown.includes("будут сохранены в новой колоде"),shown);
    assert.match(shown,/Новых: 0,/);
    await button(page,"Сохранить колоду");
    await button(page,"Мои колоды");
    assert.deepEqual((await snapshot(page)).families.map(f => f.id),[first.id]);
});

test("a deprecated language scope keeps its stars when another family uses the canonical name",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./js/import-library.js");
        const db = await ImportLibrary.open();
        try {
            const pair = {id:"old",name:"Old",learned:"he",translation:"en"};
            const cards = [{guid:"one",word:"a",meaning:"b",sections:[{id:"s",name:"S"}]}];
            await db.commit(pair,{cards},0);
            const [family] = (await db.snapshot()).families;
            const card = family.cards[0].id;
            await db.put(pair.id,card,{fav:true});
            // Reproduce the literal scope persisted by the earlier validator.
            await db.transaction("readwrite",s => {
                const r = s.families.get(pair.id);
                r.onsuccess = () => s.families.put({...r.result,learned:"iw"},pair.id);
            });
            await db.commit({...pair,id:"new"},{cards},1);
            const data = await db.snapshot(() => "iw");
            return [data.families.map(f => [f.learned,f.cards.length]),data.progress.get(card).fav];
        } finally { db.channel?.close(); db.db.close(); }
    })()`);
    assert.deepEqual(result,[[["iw",1],["iw",1]],true]);
});

test("a stale settings writer cannot put a moved cursor or an older clock back",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./js/import-library.js");
        const a = await ImportLibrary.open(), b = await ImportLibrary.open();
        try {
            const {languageStore} = await import("./js/decks.js");
            const pair = {id:"source",name:"Source",learned:"ja",translation:"ru"};
            const cards = [{guid:"stable",word:"ねこ",meaning:"кошка",sections:[{id:"s",name:"S"}]}];
            await a.commit(pair,{cards},0);
            const [family] = (await a.snapshot()).families;
            const card = family.cards[0].id, src = languageStore("ja")+".", dst = languageStore("ko")+".";
            await a.put(pair.id,card,{showAt:5});
            const prefs = JSON.parse(localStorage.getItem("reci.prefs"));
            Object.assign(prefs,{[src+"cardCount"]:2,[dst+"cardCount"]:3,[src+"currentKey"]:card,[src+"pendingAnswer"]:{key:card}});
            localStorage.setItem("reci.prefs",JSON.stringify(prefs));
            const stale = await import("./js/store.js?second-tab");
            stale.coordinatePrefs?.(b.db);
            stale.setCatalogue([{id:"sr-ru",target:"sr",native:"ru",words:"words.json"}]);
            await b.revision();
            const latest = JSON.parse(localStorage.getItem("reci.prefs"));
            latest[dst+"cardCount"] = 12;
            localStorage.setItem("reci.prefs",JSON.stringify(latest));
            await a.correct(pair.id,"ko","ru",1);
            stale.setPref("wordSize",39);
            await b.revision();
            const saved = JSON.parse(localStorage.getItem("reci.prefs"));
            return [saved[src+"currentKey"] ?? null,saved[src+"pendingAnswer"] ?? null,saved[dst+"cardCount"],saved.wordSize,
                (await a.snapshot()).progress.get(card).showAt];
        } finally { for (const db of [a,b]) { db.channel?.close(); db.db.close(); } }
    })()`);
    assert.deepEqual(result,[null,null,12,39,15]);
});

test("literal field and section markup stays text through review and study",async t => {
    const page = await app(t,true);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]")');
    const source = "#separator:Tab\n#html:false\n#deck:<b>Section</b>\n<b>Word</b>\t<b>Gloss</b>";
    await page.eval(`(() => {
        const dataTransfer = new DataTransfer();
        dataTransfer.items.add(new File([${JSON.stringify(source)}],"literal.tsv"));
        document.querySelector("dialog").dispatchEvent(new DragEvent("drop",{dataTransfer}));
    })()`);
    await page.waitFor('document.querySelector("dialog")?.innerText.includes("<b>Section</b>")');
    assert.equal(await page.eval('!!document.querySelector("dialog label b")'),false);
    await button(page,"Предпросмотр");
    await value(page,"Учу","en"); await value(page,"Перевод на","fr");
    await page.waitFor('document.querySelector("dialog").innerText.includes("<b>Word</b>")');
    await button(page,"Сохранить и учить");
    await page.waitFor('document.querySelector(".headword")?.textContent === "<b>Word</b>"');
    assert.equal(await page.eval('!!document.querySelector("[data-imported-text] b")'),false);
});
