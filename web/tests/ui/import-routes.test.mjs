import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync,mkdtempSync,rmSync} from "node:fs";
import {tmpdir} from "node:os";
import {join} from "node:path";
import {execFileSync} from "node:child_process";
import {createServer} from "node:https";
import {createHash,X509Certificate} from "node:crypto";
import {fileURLToPath} from "node:url";
import {launch,serve} from "./chrome.mjs";
import {openSettings} from "./settings-navigation.mjs";

const tsv = new URL("../../../tests/anki/pair.tsv",import.meta.url);
async function app(t,preload) {
    const files = {};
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
    // During a download the «Отмена» of the import left before it stays on screen, disabled.
    await page.tap(dialog+" button:enabled:not([hidden])",text);
}
// Back through all views of the dialog and out of it. A closed dialog stays in the page, out of
// sight, until the browser is back at the entry under it.
async function leave(page) {
    for (;;) {
        await page.waitFor(`!document.querySelector("${dialog}") || document.querySelector("${dialog}[open] header button:enabled")`);
        if (!await page.eval(`!!document.querySelector("${dialog}")`)) return;
        await page.eval(`document.querySelector("${dialog}[open] header button:enabled")?.click()`);
    }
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
    const db = await (await import("./v224/import-library.js")).ImportLibrary.open(indexedDB,false);
    if (!db) return null;
    try { const s = await db.snapshot(); return {families:s.families,progress:[...s.progress],revision:s.revision}; }
    finally { db.channel?.close(); db.db.close(); }
})()`);


test("review names the parent course, selects a possible language and explains skipped cards",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]")');
    assert.match(await page.eval('document.querySelector("dialog").innerText'),/CSV, TSV.*HTTPS/);
    const root = (await page.send("DOM.getDocument")).root.nodeId;
    const {nodeId} = await page.send("DOM.querySelector",{nodeId:root,selector:"dialog input[type=file]"});
    const file = fileURLToPath(new URL("../../../tests/anki/mixed-vocabulary.apkg",import.meta.url));
    await page.send("DOM.setFileInputFiles",{nodeId,files:[file]});
    await button(page,"Предпросмотр");
    await page.waitFor('document.querySelector("dialog")?.innerText.includes("Пропущены записи с очень длинным полем: 2")');
    const fields = await page.eval('Array.from(document.querySelectorAll("dialog input"),el => el.value)');
    assert.ok(fields.includes("Curso"),JSON.stringify(fields));
    assert.ok(fields.some(v => /испанский.*es/i.test(v)),JSON.stringify(fields));
    assert.match(await page.eval('document.querySelector("dialog").innerText'),/Аудио и изображения не импортируются/);
});

test("picker review resumes, swaps the mapped pair and retries study without a second publication",async t => {
    const page = await app(t);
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
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await button(page,"Продолжить");
    await useTsvHeader(page,"bread — pain");
    const options = [];
    for (const name of ["Слово","Перевод"]) options.push([await page.eval(`document.querySelector('[data-menu="${name}"]').value`),
        ...(await page.menuOptions(name)).map(([v]) => v)]);
    assert.ok(!options[0].slice(1).includes(options[1][0]));
    assert.ok(!options[1].slice(1).includes(options[0][0]));
    await button(page,"Поменять поля местами");
    await mappingSample(page,"pain — bread");
    await button(page,"Предпросмотр");
    await value(page,"Название колоды","Cours");
    await value(page,"Учу","fr"); await value(page,"Перевод на","en");
    await page.eval(`import("./v224/import-library.js").then(({ImportLibrary}) => {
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
    assert.equal(await page.eval('import("./v224/decks.js").then(d => d.current().target)'),"sr");
    await page.eval(`import("./v224/import-library.js").then(({ImportLibrary}) => {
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
    const sizes = await page.eval(`(async () => {
        const S = await import("./v224/store.js");
        const style = getComputedStyle(document.querySelector("[data-imported-text] .headword"));
        return [parseFloat(style.fontSize),parseFloat(style.lineHeight),S.prefs.wordSize];
    })()`);
    assert.equal(sizes[0],sizes[2]);
    assert.ok(sizes[1] >= sizes[0]);
    await page.waitFor('document.body.innerText.includes("Не удалось сохранить изменения в колоде")');
    assert.equal(await page.eval('import("./v224/repo.js").then(r => r.progress(r.current()).seen)'),0);
    await page.tap('[data-act="mark"][data-arg="3"]');
    await page.waitFor('import("./v224/repo.js").then(r => r.answerOf(r.current()) === 3 && r.progress(r.current()).seen === 1)');
    await page.eval(`import("./v224/import-library.js").then(({ImportLibrary}) => {
        const put = ImportLibrary.prototype.put;
        ImportLibrary.prototype.put = function() {
            ImportLibrary.prototype.put = put;
            return Promise.reject(Error("injected"));
        };
    })`);
    await page.tap('[data-act="mark"][data-arg="1"]');
    await page.waitFor('document.body.innerText.includes("Не удалось сохранить изменения в колоде")');
    assert.equal(await page.eval('import("./v224/repo.js").then(r => r.answerOf(r.current()))'),3);
    await page.tap('[data-act="fav"]');
    await page.waitFor('import("./v224/repo.js").then(r => r.progress(r.current()).fav)');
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
    const page = await app(t);
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js") && document.querySelector("link[rel=manifest]").href.endsWith("/manifest-import.webmanifest")',60000);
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
    await page.reload();
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog")?.innerText.includes("Загрузка не завершена")');
    await button(page,"Скачать и проверить");
    await button(page,"Предпросмотр");
    assert.equal(calls,2);
    await page.waitFor('document.querySelector("dialog").textContent.includes("Определено автоматически")');
    await leave(page);
    assert.equal(await snapshot(page),null);
    assert.deepEqual(await page.eval('import("./v224/import-inbox.js").then(i => i.jobs())'),[]);
    assert.ok(!(await page.eval('(async () => (await (await caches.open("reci")).keys()).map(r => r.url))()')).includes(address));
});

for (const method of ["add","put"]) test(`cancelling a pasted link during the ${method} write prevents the download`,async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=url]")');
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js")');
    await value(page,"Ссылка HTTPS","https://example.invalid/cards?private=1");
    await page.eval(`(() => {
        const method = ${JSON.stringify(method)};
        const write = IDBObjectStore.prototype[method];
        IDBObjectStore.prototype[method] = function(row,...args) {
            const request = write.call(this,row,...args);
            if (this.name === "jobs" && row.link && (method === "add" || row.attempted)) {
                IDBObjectStore.prototype[method] = write;
                queueMicrotask(() => [...document.querySelectorAll("dialog button")].find(b => b.textContent === "Отмена").click());
            }
            return request;
        };
        const fetch = window.fetch;
        window.fetch = (...args) => {
            if (String(args[0]).includes("private=1")) {
                window.sentPrivateURL = true;
                throw Error("unexpected download");
            }
            return fetch(...args);
        };
    })()`);
    await button(page,"Скачать и проверить");
    await page.waitFor('!document.querySelector("dialog fieldset").disabled && document.querySelector("dialog input[type=url]").value === ""');
    assert.deepEqual(await page.eval('import("./v224/import-inbox.js").then(i => i.jobs())'),[]);
    assert.equal(await page.eval('!!window.sentPrivateURL'),false);
});

test("a shared package reaches the offline worker and a quota failure leaves review open for retry",async t => {
    const page = await app(t);
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js") && document.querySelector("link[rel=manifest]").href.endsWith("/manifest-import.webmanifest")',60000);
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
    await page.eval(`import("./v224/import-library.js").then(({ImportLibrary}) => {
        const save = ImportLibrary.prototype.commit;
        ImportLibrary.prototype.commit = function() {
            ImportLibrary.prototype.commit = save;
            return Promise.reject(new DOMException("quota","QuotaExceededError"));
        };
    })`);
    await button(page,"Сохранить колоду");
    await page.waitFor('document.querySelector("dialog [role=status]").textContent.includes("Недостаточно места")');
    assert.equal(await page.eval('!!document.querySelector("dialog a")'),false);
    assert.deepEqual((await snapshot(page)).families,[]);
    await button(page,"Сохранить колоду");
    await page.waitFor('document.querySelector("dialog fieldset").textContent.includes("Изменения сохранены")');
    assert.equal((await snapshot(page)).families.length,1);
});

test("two connections cannot reuse a receipt or move a subset after another session stars its card",async t => {
    const page = await app(t);
    const result = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./v224/import-library.js");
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
    const page = await app(t);
    await openSettings(page);
    const result = await page.eval(`(async () => {
        const R = await import("./v224/repo.js"), S = await import("./v224/schedule.js");
        const {emptyProgress} = await import("./v224/store.js");
        const {ImportLibrary} = await import("./v224/import-library.js");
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


test("private HTTPS requests require the enabled controller and a retired association keeps POST local",async t => {
    const dir = mkdtempSync(join(tmpdir(),"reci-controller-"));
    t.after(() => rmSync(dir,{recursive:true,force:true}));
    const key = join(dir,"key"),cert = join(dir,"cert");
    execFileSync("openssl",["req","-x509","-newkey","rsa:2048","-nodes","-days","1","-subj","/CN=localhost",
        "-keyout",key,"-out",cert],{stdio:"ignore"});
    const released = name => readFileSync(new URL("./fixtures/"+name+"-v215.txt",import.meta.url),"utf8");
    const files = {"/web/private.php":"first","/web/sw.js":released("sw"),
        "/web/index.html":released("index"),"/handover.html":'<main class="screen"></main>'}, sent = [];
    const server = await serve({files,tls:{key:readFileSync(key),cert:readFileSync(cert)},onRequest:req => {
        if (req.url.startsWith("/web/private.php") || req.method === "POST" && req.url === "/web/receive-deck") sent.push(req.url);
    }});
    t.after(() => server.close());
    const publicKey = new X509Certificate(readFileSync(cert)).publicKey.export({type:"spki",format:"der"});
    const page = await launch({trustedSpki:createHash("sha256").update(publicKey).digest("base64")});
    t.after(() => page.close());
    await page.open(server.url);
    await page.eval('navigator.serviceWorker.register("sw.js")');
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js")');
    const read = token => page.eval(`(async () => {
        const {download} = await import("./v224/import-inbox.js");
        const job = {link:new URL("private.php?token="+${JSON.stringify(token)},location.href).href};
        try { await download(job,undefined,fetch,async () => {}); return await job.file.text(); }
        catch (e) { return e.message; }
    })()`);

    assert.equal(await read("before"),"network");
    assert.deepEqual(sent,[]);
    delete files["/web/index.html"];
    delete files["/web/sw.js"];
    await page.eval('navigator.serviceWorker.getRegistration().then(r => r.update())');
    await page.waitFor('navigator.serviceWorker.getRegistration().then(r => !!r.waiting)',60000);
    await page.open(new URL("/handover.html",server.url).href);
    await page.waitFor('navigator.serviceWorker.getRegistration("/web/").then(r => r?.active?.state === "activated" && !r.waiting)');
    await page.open(server.url);
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js")');

    // A submission to the persistent target must go to its local receiver.
    await page.waitFor('navigator.serviceWorker.getRegistration(new URL("receive-deck",location.href)).then(r => r?.active?.scriptURL.endsWith("/sw-receive.js"))');
    await page.eval(`(() => {
        const form = document.createElement("form");
        Object.assign(form,{method:"POST",action:"receive-deck",enctype:"multipart/form-data"});
        const link = document.createElement("input");
        Object.assign(link,{name:"url",value:"https://example.invalid/old?secret=retired"});
        form.append(link); document.body.append(form); form.submit();
    })()`);
    await page.waitFor('document.querySelector("dialog input[type=url]")?.value === "https://example.invalid/old?secret=retired"');
    assert.deepEqual(sent,[]);
    await page.tap(dialog + " header button");

    assert.equal(await read("a"),"first");
    files["/web/private.php"] = "second";
    assert.equal(await read("b"),"second");
    assert.deepEqual(sent,["/web/private.php?token=a","/web/private.php?token=b"]);
    assert.ok(!(await page.eval('(async () => (await (await caches.open("reci")).keys()).map(r => r.url))()')).some(u => u.includes("private.php")));
    await page.reload();
    await page.waitFor('document.querySelector("link[rel=manifest]").href.endsWith("/manifest-import.webmanifest")');
});

test("another inbox owner cannot discard a leased review and an aborted reservation leaves no job",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.tap(dialog + " header button");
    await page.waitFor('!document.querySelector("dialog.import-dialog")');
    const result = await page.eval(`(async () => {
        const a = await import("./v224/import-inbox.js"), b = await import("./v224/import-inbox.js?other-realm");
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
    const page = await app(t,'Object.defineProperty(navigator,"locks",{value:undefined})');
    await openSettings(page);
    for (const action of ["Сохранить колоду","Назад"]) {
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
            const other = await import("./v224/import-inbox.js?takeover");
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
        if (action === "Сохранить колоду") {
            await button(page,action);
            await page.waitFor('document.querySelector("dialog [role=status]")?.textContent.includes("другой импорт")');
        }
        await leave(page);
        assert.deepEqual((await snapshot(page))?.families ?? [],[]);
        if (action === "Назад") await page.eval(`(async () => {
            const other = await import("./v224/import-inbox.js?takeover");
            const [job] = await other.jobs();
            await other.discard(job.id);
        })()`);
    }
});

test("cancelling a claimed share during catalogue discovery removes its URL",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.eval(`(async () => {
        const inbox = await import("./v224/import-inbox.js");
        await inbox.stage({link:"https://example.invalid/private"},false);
        const {ImportLibrary} = await import("./v224/import-library.js");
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
    assert.deepEqual(await page.eval('import("./v224/import-inbox.js").then(m => m.jobs())'),[]);
});

test("cancelling an opened-file write retires the bytes before mapping",async t => {
    const page = await app(t);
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
    assert.deepEqual(await page.eval('import("./v224/import-inbox.js").then(m => m.jobs())'),[]);
    assert.ok(!(await page.eval('document.querySelector("dialog").innerText')).includes("Поменять поля местами"));
});

// The draft is read from the link: a click would hand it to the mail program of the machine.
const mail = 'document.querySelector("dialog a[href^=\\"mailto:\\"]")';
async function drop(page,expression,name) {
    await page.eval(`(() => {
        const dataTransfer = new DataTransfer();
        dataTransfer.items.add(new File([${expression}],${JSON.stringify(name)}));
        document.querySelector("dialog").dispatchEvent(new DragEvent("drop",{dataTransfer}));
    })()`);
}

test("a damaged deck offers a mail with its diagnostics, which the next import takes away",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]:enabled")');
    assert.equal(await page.eval(`!!${mail}`),false);
    await drop(page,'"PK broken"',"Spanish & Co.apkg");
    await page.waitFor(mail);
    assert.match(await page.eval('document.querySelector("dialog").innerText'),/reci\.serbian\.app@gmail\.com/);
    const url = new URL(await page.eval(`${mail}.href`));
    assert.equal(url.pathname,"reci.serbian.app@gmail.com");
    assert.equal(url.searchParams.get("subject"),"Не удалось импортировать колоду");
    const text = url.searchParams.get("body").replaceAll("\r\n","\n");
    assert.match(text,/^Файл: Spanish & Co\.apkg, 1 KB\nВставьте ссылку на колоду, если она есть:\n\nДиагностика:\nstep: read\nerror: invalidArchive\napp: \d+\.\d+.*\nsystem: web-[a-z]+, .+, Chrome \d+\nformat: apkg$/);
    await page.eval('navigator.clipboard.writeText = text => { window.copiedText = text; return Promise.resolve(); }');
    await button(page,"Скопировать текст письма");
    await page.waitFor('document.querySelector("dialog").innerText.includes("Текст письма скопирован")');
    assert.equal(await page.eval("window.copiedText"),text);
    await drop(page,'"one\\ttwo"',"words.tsv");
    await page.waitFor('document.querySelector("dialog").textContent.includes("Поменять поля местами")');
    assert.equal(await page.eval(`!!${mail}`),false);
});

test("a deck that fails after a download names its link, a cancelled one offers no mail",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=url]:enabled")');
    const link = "https://example.invalid/deck.apkg?token=secret";
    await page.eval(`(() => {
        const input = document.querySelector("dialog input[type=url]");
        input.value = ${JSON.stringify(link)};
        const send = window.fetch;
        let calls = 0;
        window.fetch = (url,options) => {
            if (!String(url).startsWith("https://example.invalid/")) return send(url,options);
            if (++calls === 1) return Promise.resolve(new Response("PK broken"));
            return new Promise((_,no) => {
                window.held = true;
                options.signal.addEventListener("abort",() => no(new DOMException("aborted","AbortError")));
            });
        };
    })()`);
    await button(page,"Скачать и проверить");
    await page.waitFor(mail);
    const text = new URL(await page.eval(`${mail}.href`)).searchParams.get("body");
    assert.match(text,/^Файл: deck\.apkg, 1 KB\r\nСсылка на колоду: https:\/\/example\.invalid\/deck\.apkg\?token=secret\r\n/);
    await page.eval(`document.querySelector("dialog input[type=url]").value = ${JSON.stringify(link)}`);
    await button(page,"Скачать и проверить");
    await page.waitFor("window.held");
    await button(page,"Отмена");
    await page.waitFor('document.querySelector("dialog input[type=url]:enabled")?.value === ""');
    assert.equal(await page.eval(`!!${mail}`),false);
});

test("an import left over opens only from «Мои колоды», where «Отмена» drops it",async t => {
    const page = await app(t);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]")');
    const root = (await page.send("DOM.getDocument")).root.nodeId;
    const {nodeId} = await page.send("DOM.querySelector",{nodeId:root,selector:"dialog input[type=file]"});
    await page.send("DOM.setFileInputFiles",{nodeId,files:[fileURLToPath(tsv)]});
    await page.waitFor('document.querySelector("dialog").textContent.includes("Поменять поля местами")');
    await page.reload();
    assert.ok(await page.stays('!document.querySelector("dialog.import-dialog")',2000));
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog")?.innerText.includes("Незавершённый импорт")');
    await button(page,"Отмена");
    await page.waitFor('!document.querySelector("dialog").innerText.includes("Незавершённый импорт") && document.querySelector("dialog input[type=file]:enabled")');
    assert.deepEqual(await page.eval('import("./v224/import-inbox.js").then(i => i.jobs())'),[]);
});

test("start drops an import older than a day and keeps a fresh one, opening neither",async t => {
    const page = await app(t);
    const ids = `new Promise((ok,no) => {
        const open = indexedDB.open("reci-import-inbox");
        open.onerror = () => no(open.error);
        open.onsuccess = () => {
            const all = open.result.transaction("jobs").objectStore("jobs").getAllKeys();
            all.onsuccess = () => { open.result.close(); ok(all.result); };
        };
    })`;
    const fresh = await page.eval(`(async () => {
        const {stage} = await import("./v224/import-inbox.js");
        const job = await stage({file:new File(["one\\ttwo"],"fresh.tsv")},false);
        await new Promise((ok,no) => {
            const open = indexedDB.open("reci-import-inbox");
            open.onsuccess = () => {
                const tx = open.result.transaction("jobs","readwrite");
                tx.objectStore("jobs").put({...job,id:"old",time:Date.now()-2*86400000});
                tx.oncomplete = () => { open.result.close(); ok(); };
                tx.onabort = () => no(tx.error);
            };
        });
        return job.id;
    })()`);
    assert.equal((await page.eval(ids)).length,2);
    await page.reload();
    await page.waitFor(`${ids}.then(all => all.length === 1)`);
    assert.deepEqual(await page.eval(ids),[fresh]);
    assert.ok(await page.stays('!document.querySelector("dialog.import-dialog")',1000));
});

test("a blocked inbox stays quiet at start and can be retried on entry",async t => {
    const page = await app(t,`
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
    await openSettings(page);
    await page.waitFor("window.probing");
    // Longer than the inbox waits for the list.
    assert.ok(await page.stays('!window.alertText && !document.querySelector("dialog.import-dialog")',5000));
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('window.alertText?.includes("Не удалось")');
    await page.eval("restoreProbe()");
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]")');
});

test("a pending multipart body reserves capacity before another share can read",async t => {
    const page = await app(t);
    const state = await page.eval(`(async () => {
        const inbox = await import("./v224/import-inbox.js");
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
    const page = await app(t);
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

test("a file of new words without field names is saved into its deck",async t => {
    const page = await app(t);
    const {stored,file} = JSON.parse(readFileSync(new URL("../../../tests/anki/new-words.json",import.meta.url))).cases[0];
    const drop = rows => page.eval(`(() => {
        const dataTransfer = new DataTransfer();
        dataTransfer.items.add(new File([${JSON.stringify(rows.map(r => r.join("\t")).join("\n"))}],"words.tsv"));
        document.querySelector("dialog").dispatchEvent(new DragEvent("drop",{dataTransfer}));
    })()`);
    await openSettings(page);
    await page.tap('[data-act="importdeck"]');
    await page.waitFor('document.querySelector("dialog input[type=file]")');
    await drop(stored);
    await button(page,"Предпросмотр");
    await value(page,"Название колоды","Words");
    await value(page,"Учу","sr"); await value(page,"Перевод на","en");
    await button(page,"Сохранить колоду");
    await button(page,"Мои колоды");
    const [first] = (await snapshot(page)).families;
    await familyButton(page,"Words");
    await drop(file);
    await button(page,"Предпросмотр");
    await value(page,"Название колоды","Words");
    const shown = await page.eval('document.querySelector("dialog").innerText');
    assert.ok(shown.includes(`Новых: ${file.length},`) && !shown.includes("новой колоде"),shown);
    await button(page,"Сохранить колоду");
    await button(page,"Мои колоды");
    const {families} = await snapshot(page);
    assert.deepEqual(families.map(f => [f.id,f.cards.length]),[[first.id,stored.length + file.length]]);
});

test("a deprecated language scope keeps its stars when another family uses the canonical name",async t => {
    const page = await app(t);
    const result = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./v224/import-library.js");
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
    const page = await app(t);
    const result = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./v224/import-library.js");
        const a = await ImportLibrary.open(), b = await ImportLibrary.open();
        try {
            const {languageStore} = await import("./v224/decks.js");
            const pair = {id:"source",name:"Source",learned:"ja",translation:"ru"};
            const cards = [{guid:"stable",word:"ねこ",meaning:"кошка",sections:[{id:"s",name:"S"}]}];
            await a.commit(pair,{cards},0);
            const [family] = (await a.snapshot()).families;
            const card = family.cards[0].id, src = languageStore("ja")+".", dst = languageStore("ko")+".";
            await a.put(pair.id,card,{showAt:5});
            const prefs = JSON.parse(localStorage.getItem("reci.prefs"));
            Object.assign(prefs,{[src+"cardCount"]:2,[dst+"cardCount"]:3,[src+"currentKey"]:card,[src+"pendingAnswer"]:{key:card}});
            localStorage.setItem("reci.prefs",JSON.stringify(prefs));
            const stale = await import("./v224/store.js?second-tab");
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
    const page = await app(t);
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

test("one deck pill controls its sections and its card uses the study layout",async t => {
    const page = await app(t);
    const senseStyle = () => page.eval(`(() => {
        const row = getComputedStyle(document.querySelector(".meaning"));
        const block = getComputedStyle(document.querySelector(".meanings-box"));
        return [row.fontSize, row.lineHeight, row.gap, block.marginTop];
    })()`);
    await page.waitFor('document.querySelector(".meanings-box .meaning")');
    const shipped = await senseStyle();
    const mapping = JSON.parse(readFileSync(new URL("../../../tests/anki/german-review.json",import.meta.url)));
    const card = {notetypeId:"grammar",guid:"rule",noteId:"1",word:"Welche Form?",
        meaning:mapping.senseCases[0][0],example:"Dem Kind",exampleTranslation:"To the child",note:"Dativ",
        sections:[{id:"a",name:"German::Kapitel_ 10"},{id:"b",name:"German::Kapitel_12"}]};
    await page.eval(`(async card => {
        const {ImportLibrary} = await import("./v224/import-library.js");
        const db = await ImportLibrary.open();
        try {
            await db.commit({id:"course",name:"German",learned:"de",translation:"en"},
                {cards:[card]},await db.revision());
            const f = (await db.snapshot()).families.find(f => f.id === "course");
            await (await import("./v224/repo.js")).importChanged({...f,sections:f.sections.map(s => s.id)});
        } finally { db.channel?.close(); db.db.close(); }
    })(${JSON.stringify(card)})`);
    await page.waitFor('document.querySelector("[data-imported-text] .headword")?.textContent === "Welche Form?"');
    assert.deepEqual(await senseStyle(),shipped);
    assert.deepEqual(await page.eval('[...document.querySelectorAll(".meaning .num")].map(el => el.textContent)'),["1","2","3"]);
    assert.equal(await page.eval('document.querySelector(".example .ru").textContent'),card.exampleTranslation);
    assert.ok(await page.eval('document.querySelector(".useful").textContent.includes("Dativ")'));
    await openSettings(page);
    await page.tap('[data-act="categories"]');
    await page.waitFor('document.querySelector("[data-act=familyToggle]")');
    assert.equal(await page.eval('document.querySelector("[data-act=familyToggle]").textContent.trim()'),"German · 1");
    assert.equal(await page.eval('document.querySelectorAll(".deck-section").length'),0);
    assert.ok(await page.eval('(() => { const r = document.querySelector("[data-act=familyExpand]").getBoundingClientRect(); return r.width >= 48 && r.height >= 48; })()'));
    await page.tap('[data-act="familyExpand"]');
    await page.waitFor('document.querySelectorAll(".deck-section").length === 2');
    const ink = await page.eval(`(() => {
        const group = document.querySelector(".deck-family");
        const colours = ["rgb(30, 31, 36)", "rgb(235, 238, 243)"].map(colour => {
            group.style.setProperty("--text",colour);
            return getComputedStyle(group.querySelector(".deck-section")).color;
        });
        group.style.removeProperty("--text");
        return colours;
    })()`);
    assert.deepEqual(ink,["rgb(30, 31, 36)", "rgb(235, 238, 243)"]);
    assert.match(await page.eval('document.querySelector(".deck-family").innerText'),/Kapitel 10/);
    await page.tap('[data-act="familyToggle"]');
    await page.waitFor('[...document.querySelectorAll(".deck-section")].every(el => el.getAttribute("aria-checked") === "false")');
    await page.tap(".deck-section");
    await page.waitFor('document.querySelectorAll(".deck-section[aria-checked=true]").length === 1');
});

test("a dictionary card numbers its glosses and hides their Serbian notes until reveal",async t => {
    const page = await app(t);
    await page.eval(`(async () => {
        const {ImportLibrary} = await import("./v224/import-library.js");
        const S = await import("./v224/store.js");
        S.setPref("cardMode",1);
        const db = await ImportLibrary.open();
        try {
            const card = {guid:"da",word:"da",meaning:"yes\\n\\u0001conjunction\\nthat\\u0001да",sections:[{id:"s",name:"Dictionary"}]};
            await db.commit({id:"course",name:"Dictionary",learned:"sr",translation:"en"},
                {cards:[card]},await db.revision());
            const [family] = (await db.snapshot()).families;
            await (await import("./v224/repo.js")).importChanged({...family,sections:family.sections.map(s => s.id)});
        } finally { db.channel?.close(); db.db.close(); }
    })()`);
    await page.waitFor('document.querySelector("[data-imported-text] [data-act=reveal]")');
    assert.match(await page.eval('document.querySelector("[data-imported-text]").innerText'),/that/);
    assert.deepEqual(await page.eval('[...document.querySelectorAll("[data-imported-text] .meanings > *")].map(el => [el.className, el.textContent])'),
        [["meaning","1yes"],["label","conjunction"],["meaning","2that"]]);
    await page.tap('[data-act="reveal"]');
    await page.waitFor('document.querySelector("[data-imported-text] .sense-note")?.textContent === "да"');
    assert.deepEqual(await page.eval('[...document.querySelectorAll("[data-imported-text] .meanings > *")].map(el => el.className)'),["meaning","label","meaning","sense-note"]);
});
