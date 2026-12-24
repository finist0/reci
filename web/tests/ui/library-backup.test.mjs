import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {serve,launch} from "./chrome.mjs";
import {openSettings} from "./settings-navigation.mjs";

async function app(t,inert = false) {
    const files = {};
    if (inert) files["/web/observer.html"] = "<main class=screen>Backup observer</main>";
    const server = await serve({files});
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.open(inert ? server.url+"observer.html" : server.url);
    return page;
}

test("export waiting behind the first restore reads one complete generation without enumeration",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const B = await import("./v219/anki/library-backup.js");
        const bytes = await (await fetch("/tests/library-backup/sample.recibackup")).arrayBuffer();
        const image = await B.readLibrary(new Uint8Array(bytes),true);
        Object.defineProperty(indexedDB,"databases",{value:undefined});
        const request = navigator.locks.request.bind(navigator.locks);
        // Publish on the other side of the exporter's first reservation.
        navigator.locks.request = async (...args) => {
            navigator.locks.request = request;
            await B.restoreLibrary(image);
            return request(...args);
        };
        const saved = await B.readLibrary(await B.exportLibrary());
        return [saved.data.families.length,saved.scopes.get("sr-ru").progress.stari.fav,saved.route.learned];
    })()`);
    assert.deepEqual(result,[2,true,"fr"]);
});

test("a membership-only reimport checks the aggregate exchange budget",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const B = await import("./v219/anki/library-backup.js"), {ImportLibrary} = await import("./v219/import-library.js");
        const {mapNotes,readText} = await import("./v219/anki/anki-text.js");
        const file = async name => new Uint8Array(await (await fetch("/tests/library-backup/"+name)).arrayBuffer());
        await B.restoreLibrary(await B.readLibrary(await file("edge-budget.recibackup"),true));
        const preview = mapNotes(readText(await file("edge-update.tsv")));
        const db = await ImportLibrary.open();
        try {
            const revision = await db.revision();
            let rejected;
            try { await db.commit({id:"sample",name:"Cours",learned:"fr",translation:"en"},preview,revision); }
            catch (e) { rejected = e.message; }
            const state = await db.snapshot();
            return [rejected,revision === state.revision,state.families.find(f => f.id === "sample").cards[0].sections];
        } finally { db.channel?.close(); db.db.close(); }
    })()`);
    assert.deepEqual(result,["limit",true,["S:1","S:2"]]);
});

test("the IDB writer groups memberships across archive pages",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const B = await import("./v219/anki/library-backup.js"), {ImportLibrary} = await import("./v219/import-library.js");
        const {directory,extract} = await import("./v219/anki/anki-reader.js");
        const sections = Array.from({length:21},(_,n) => ({id:String(n),name:"Week "+n}));
        const cards = Array.from({length:513},(_,n) => ({guid:String(n),word:"pain"+n,meaning:"bread",sections}));
        const db = await ImportLibrary.open();
        try { await db.commit({id:"course",name:"Cours",learned:"fr",translation:"en"},{cards}); }
        finally { db.channel?.close(); db.db.close(); }
        const output = await B.exportLibrary();
        const bytes = new Uint8Array(await output.arrayBuffer());
        const index = JSON.parse(new TextDecoder().decode(await extract(bytes,directory(bytes).get("library.json"),1048576)));
        const pages = index.chunks.filter(([table]) => table === "memberships" || table === "cardSections");
        const saved = await B.readLibrary(output);
        return [pages.length,saved.data.cards.length,saved.data.cards.every(([,c]) => c.sections.length === 21)];
    })()`);
    assert.deepEqual(result,[2,513,true]);
});

test("a fresh connection recovers every interrupted publication",async t => {
    const page = await app(t,true);
    const checked = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./v219/import-library.js");
        const {readLibrary} = await import("./v219/anki/library-backup.js");
        const {scopeWrites} = await import("./v219/store.js");
        const bytes = await (await fetch("/tests/library-backup/sample.recibackup")).arrayBuffer();
        const {data,scopes} = await readLibrary(new Uint8Array(bytes));
        const makeWrites = () => scopeWrites(scopes);
        const stops = ["prepared","library","publishing",...makeWrites().map(([k]) => k),"committed"];
        for (const stop of stops) {
            const factory = {open:(name,v) => indexedDB.open(name+"-test-"+stop,v)};
            const db = await ImportLibrary.open(factory);
            localStorage.setItem("reci.progress",'{"before":{"seen":1}}');
            localStorage.setItem("reci.prefs",'{"todayCount":17}');
            const old = makeWrites().map(([k]) => [k,localStorage.getItem(k)]);
            let interrupted = false;
            try { await db.publishBackup(data,makeWrites,p => { if (p === stop) throw Error("interrupt"); }); }
            catch (e) { if (e.message !== "interrupt") throw e; interrupted = true; }
            db.channel?.close(); db.db.close();
            const fresh = await ImportLibrary.open(factory);
            const state = await fresh.snapshot(), done = stop === "committed";
            if (!interrupted || state.revision !== Number(done) || state.families.length !== (done ? 2 : 0))
                throw Error("private generation at "+stop);
            if (!done && old.some(([k,v]) => localStorage.getItem(k) !== v)) throw Error("legacy generation at "+stop);
            if (done && (!JSON.parse(localStorage.getItem("reci.progress")).stari?.fav ||
                JSON.parse(localStorage.getItem("reci.prefs")).todayCount !== 17)) throw Error("device preferences at "+stop);
            fresh.channel?.close(); fresh.db.close();
        }
        return stops;
    })()`);
    assert.ok(checked.includes("reci.prefs") && checked.includes("reci.progress"));
});

test("an imported expanded field survives IDB publication, export and replacement",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const {mapNotes,readText} = await import("./v219/anki/anki-text.js");
        const {ImportLibrary} = await import("./v219/import-library.js");
        const B = await import("./v219/anki/library-backup.js");
        const bytes = await (await fetch("/tests/library-backup/expanded.tsv")).arrayBuffer();
        const preview = mapNotes(readText(new Uint8Array(bytes)));
        const db = await ImportLibrary.open();
        try {
            await db.commit({id:"one",name:"Words",learned:"srp",translation:"ru"},preview,await db.revision());
            const output = await B.exportLibrary();
            await db.delete("one",await db.revision());
            await B.restoreLibrary(await B.readLibrary(output,true));
            const family = (await db.snapshot()).families[0];
            return [family.learned,family.cards[0].fields[0] === preview.cards[0].word,
                new TextEncoder().encode(family.cards[0].fields[0]).length];
        } finally { db.channel?.close(); db.db.close(); }
    })()`);
    assert.deepEqual(result,["srp",true,66000]);
});

test("a private retry at the full clock limit moves with its learned scope",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const B = await import("./v219/anki/library-backup.js"), D = await import("./v219/decks.js");
        const source = await fetch("/tests/library-backup/coordinate-extremes.recibackup");
        await B.restoreLibrary(await B.readLibrary(new Uint8Array(await source.arrayBuffer()),true));
        const restored = await B.readLibrary(await B.exportLibrary());
        const scope = restored.scopes.get(D.languageStore("fr"));
        const p = restored.data.progress.find(([id]) => id === "I:1")[1];
        return [p.showAt === scope.prefs.cardCount, p.seen, scope.shuffleSeed64];
    })()`);
    assert.deepEqual(result,[true,2147483647,"9223372036854775807"]);
});

test("shown progress survives the full IDB export and replacement",async t => {
    const page = await app(t,true);
    const state = await page.eval(`(async () => {
        const B = await import("./v219/anki/library-backup.js"), S = await import("./v219/store.js");
        const R = await import("./v219/repo.js");
        const bytes = await (await fetch("/tests/library-backup/counter.recibackup")).arrayBuffer();
        await B.restoreLibrary(await B.readLibrary(new Uint8Array(bytes),true));
        if (!R.markShown({key:"stari",pos:"noun"})) throw Error("showing was ignored");
        const archive = await B.exportLibrary();
        await B.restoreLibrary(await B.readLibrary(archive,true));
        const {ImportLibrary} = await import("./v219/import-library.js"), db = await ImportLibrary.open();
        try {
            const revision = await db.revision();
            let rejected;
            try { await db.rename("sample","a".repeat(262145),revision); } catch (e) { rejected = e.message; }
            return [S.getProgress("stari").seen,(await db.snapshot()).families.length,rejected,await db.revision() === revision];
        } finally { db.channel?.close(); db.db.close(); }
    })()`);
    assert.deepEqual(state,[2147480001,2,"limit",true]);
});

test("the upgraded root worker saves and restores compatible files offline",async t => {
    const sample = readFileSync(new URL("../../../tests/progress-sample.json",import.meta.url),"utf8");
    const files = {"/web/index.html":readFileSync(new URL("./fixtures/index-v215.txt",import.meta.url),"utf8"),
        "/web/sw.js":readFileSync(new URL("./fixtures/sw-v215.txt",import.meta.url),"utf8")};
    let blockBackup = true, rejected = 0;
    const server = await serve({files,intercept(req,res) {
        if (!blockBackup || req.url !== "/web/v219/anki/library-backup.js") return false;
        rejected++;
        res.writeHead(503); res.end();
        return true;
    }});
    t.after(() => server.close());
    const page = await launch({storage:{
        "reci.prefs":JSON.stringify({deck:"sr-ru"}),
        "reci.progress":JSON.stringify({"бити":{fav:true,seen:4}}),
        "ru-sr.reci.progress":JSON.stringify({"друг":{fav:true}})
    }});
    t.after(() => page.close());
    await page.open(server.url);
    await page.eval('navigator.serviceWorker.register("sw.js")');
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js")');
    const legacy = await page.eval('import("./js/store.js").then(S => S.exportData().progress["бити"].fav)');
    assert.equal(legacy,true);
    delete files["/web/index.html"];
    delete files["/web/sw.js"];
    const state = await page.eval(`(async () => {
        const reg = await navigator.serviceWorker.getRegistration();
        const failed = new Promise(resolve => reg.addEventListener("updatefound",() => {
            const worker = reg.installing;
            const changed = () => {
                if (worker.state === "redundant" || worker.state === "activated") resolve(worker.state);
            };
            worker.addEventListener("statechange",changed);
            changed();
        },{once:true}));
        await reg.update();
        return failed;
    })()`);
    assert.ok(rejected > 0,"the installation requested the lazy backup module");
    assert.equal(state,"redundant");
    assert.equal(await page.eval('import("./js/store.js").then(S => S.exportData().progress["бити"].seen)'),4);
    blockBackup = false;
    await page.eval('navigator.serviceWorker.getRegistration().then(r => r.update())');
    await page.waitFor('navigator.serviceWorker.getRegistration().then(r => !!r.waiting)',60000);
    await page.eval(`(() => {
        const frame = document.createElement("iframe");
        frame.id = "secondClient"; frame.hidden = true; frame.src = "./";
        document.body.append(frame);
    })()`);
    await page.waitFor(`document.getElementById("secondClient").contentWindow.performance.getEntriesByType("resource")
        .some(e => new URL(e.name).pathname.endsWith("/js/app.js"))`);
    const answered = await page.eval('import("./js/repo.js").then(R => R.current().key)');
    await page.tap(".mark","Знаю");
    const phase = await page.eval(`import("./js/store.js").then(S => S.exportData().progress[${JSON.stringify(answered)}].phase)`);
    assert.ok(phase > 0);
    assert.equal(await page.eval('navigator.serviceWorker.getRegistration().then(r => r.waiting?.state)'),"installed");
    // Leave the scope so the browser can retire the last released writer.
    const outside = new URL("/handover.html",server.url).href;
    files["/handover.html"] = '<div class="screen"></div>';
    await page.open(outside);
    await page.waitFor(`location.pathname === "/handover.html" && navigator.serviceWorker.getRegistration(${JSON.stringify(server.url)}).then(r => r?.active?.state === "activated" && !r.waiting)`);
    await page.offline(true);
    await page.open(server.url);
    await openSettings(page,"data");
    await page.eval(`(() => {
        Object.defineProperty(navigator,"canShare",{value:() => false});
        URL.createObjectURL = file => { window.savedFile = file; return "blob:test"; };
        HTMLAnchorElement.prototype.click = function() {};
    })()`);
    await page.tap('[data-act="export"]');
    await page.waitFor("window.savedFile?.name.endsWith('.json')");
    const saved = await page.eval("window.savedFile.text().then(JSON.parse)");
    assert.equal(saved.format,1);
    assert.equal(saved.progress["бити"].fav,true);
    assert.equal(saved.progress["бити"].seen,4);
    assert.equal(saved.progress[answered].phase,phase,"the last legacy answer survives the handover");
    assert.equal(saved.progress["друг"],undefined);
    assert.equal(await page.eval("!!document.querySelector('[data-input=backupLanguage], [data-act=fullRestore]')"),true);

    await page.eval(`(async () => {
        const store = await import("./v219/store.js");
        store.dropProgress("бити");
        store.exportData();
        window.pickSavedFile = () => {
            const transfer = new DataTransfer(), input = document.querySelector("[data-input=importfile]");
            transfer.items.add(new File([JSON.stringify(${sample})],"old.json"));
            input.files = transfer.files;
            input.dispatchEvent(new Event("change",{bubbles:true}));
        };
        window.confirm = text => { window.cancelledRestore = text; return false; };
        window.pickSavedFile();
    })()`);
    await page.waitFor('window.cancelledRestore && !JSON.parse(localStorage.getItem("reci.progress"))["бити"]');
    await page.eval("window.confirm = () => true; window.pickSavedFile()");
    await page.waitFor('JSON.parse(localStorage.getItem("reci.progress"))["бити"]?.seen === 9');
    assert.equal(await page.eval('JSON.parse(localStorage.getItem("ru-sr.reci.progress"))["друг"].fav'),true);
});

test("a released page opened by a forced refresh reloads into the new graph on activation",async t => {
    const old = name => readFileSync(new URL("./fixtures/"+name+"-v215.txt",import.meta.url),"utf8");
    const files = {"/web/index.html":old("index"),"/web/sw.js":old("sw")};
    const server = await serve({files});
    t.after(() => server.close());
    const page = await launch({storage:{"reci.progress":JSON.stringify({"бити":{seen:4}})}});
    t.after(() => page.close());
    await page.open(server.url);
    await page.eval('navigator.serviceWorker.register("sw.js")');
    await page.waitFor('navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js")');
    await page.forceReload();
    assert.equal(await page.eval("!!navigator.serviceWorker.controller"),false);
    const answered = await page.eval('import("./js/repo.js").then(R => R.current().key)');
    await page.tap(".mark","Знаю");
    const phase = await page.eval(`import("./js/store.js").then(S => S.exportData().progress[${JSON.stringify(answered)}].phase)`);
    assert.ok(phase > 0);
    delete files["/web/index.html"];
    delete files["/web/sw.js"];
    await page.eval('window.reciOld = true; navigator.serviceWorker.getRegistration().then(r => r.update())');
    await page.waitFor(`!window.reciOld && navigator.serviceWorker.controller?.scriptURL.endsWith("/sw.js") &&
        performance.getEntriesByType("resource").some(e => new URL(e.name).pathname.endsWith("/v219/app.js"))`,60000);
    await page.waitFor('document.querySelector(".screen")',60000);
    const handed = await page.eval(`import("./v219/store.js").then(S => [S.getProgress("бити")?.seen,S.getProgress(${JSON.stringify(answered)})?.phase])`);
    assert.deepEqual(handed,[4,phase]);
});

test("the document actions confirm replacement and filter the two file types",async t => {
    const page = await app(t);
    await openSettings(page,"data");
    assert.equal(await page.eval('document.querySelector("[data-input=libraryfile]").accept'),".recibackup");
    assert.match(await page.eval('document.querySelector("[data-input=importfile]").accept'),/json/);
    await page.eval(`(async () => {
        window.confirm = text => { window.backupQuestion = text; return false; };
        const bytes = await (await fetch("/tests/library-backup/sample.recibackup")).arrayBuffer();
        const transfer = new DataTransfer();
        transfer.items.add(new File([bytes],"sample.recibackup"));
        const input = document.querySelector("[data-input=libraryfile]");
        input.files = transfer.files;
        input.dispatchEvent(new Event("change",{bubbles:true}));
    })()`);
    await page.waitFor("window.backupQuestion?.includes('2')");
    assert.equal(await page.eval('(async () => (await indexedDB.databases()).some(d => d.name === "reci-import-library"))()'),false);
    await page.eval('window.confirm = () => true; document.querySelector("[data-input=libraryfile]").dispatchEvent(new Event("change",{bubbles:true}))');
    await page.waitFor('!window.backupQuestion && document.querySelector(".screen") && JSON.parse(localStorage.getItem("reci.progress") ?? "{}").stari?.fav');
    const durable = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./v219/import-library.js");
        const db = await ImportLibrary.open();
        try { const s = await db.snapshot(); return [s.revision,s.families.length,s.progress.get("I:1")?.fav]; }
        finally { db.channel?.close(); db.db.close(); }
    })()`);
    assert.deepEqual(durable,[1,2,true]);
});


test("a compatible restore keeps the private star and its relative retry",async t => {
    // The shipping page has no subscriber that navigates during the test's
    // restore. Exercise the enabled store directly against real IndexedDB.
    const page = await app(t,false);
    const retry = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./v219/import-library.js");
        const {readLibrary,exportLibrary,restoreLibrary,restoreProjection} = await import("./v219/anki/library-backup.js");
        const {scopeWrites} = await import("./v219/store.js");
        const bytes = await (await fetch("/tests/library-backup/sample.recibackup")).arrayBuffer();
        const image = await readLibrary(new Uint8Array(bytes));
        const db = await ImportLibrary.open();
        try {
            await db.restoreBackup(image.data,() => scopeWrites(image.scopes));
            await db.select("sr","ru",["S:removed"]);
            await db.select("ru","sr",[]);
            const archived = await readLibrary(await exportLibrary());
            await db.transaction("readwrite",s => { s.metadata.put({id:"second"},"receipt:local"); });
            await db.delete("sample",await db.revision());
            await restoreLibrary(archived);
            await restoreLibrary(archived);
            const restored = await db.snapshot();
            if (restored.selections.has(JSON.stringify(["sr","ru"])) ||
                restored.selections.get(JSON.stringify(["ru","sr"]))?.length !== 0) throw Error("lost course fallback");
            if (!(await db.published("local"))) throw Error("local receipt lost");
            if (restored.families.length !== 2 || !restored.progress.get("I:1")?.fav ||
                restored.families.find(f => f.id === "sample").cards[0].sections.length !== 2) throw Error("library round trip");
            await db.correct("second","sr","ru",await db.revision());
            await db.select("sr","ru",["L3","S:3"]);
            const old = await (await fetch("/tests/progress-sample.json")).json();
            await restoreProjection("sr-ru",old);
            const state = await db.snapshot();
            return [state.progress.get("I:2"),state.selections.get(JSON.stringify(["sr","ru"]))];
        } finally { db.channel?.close(); db.db.close(); }
    })()`);
    assert.equal(retry[0].fav,true);
    assert.equal(retry[0].showAt,124);
    assert.ok(retry[1].includes("S:3") && retry[1].includes("L2"));
});

test("a rejected activated share falls back to the prepared download",async t => {
    const page = await app(t);
    await openSettings(page,"data");
    await page.eval(`navigator.canShare = () => true;
        navigator.share = async () => { throw new Error("provider"); };
        HTMLAnchorElement.prototype.click = function () { window.downloaded = this.download; };
        document.querySelector('[data-act="fullExport"]').click()`);
    await page.waitFor("document.querySelector('dialog[open] button')");
    await page.eval("document.querySelector('dialog[open] button').click()");
    await page.waitFor('window.downloaded === "reci.recibackup"');
});

test("closing the writer tab mid-publication leaves one recoverable generation",async t => {
    let reached, held;
    const writer = `<script type="module">
        import {ImportLibrary} from "./v219/import-library.js";
        import {scopeWrites} from "./v219/store.js";
        import {readLibrary} from "./v219/anki/library-backup.js";
        const stop = new URL(location.href).searchParams.get("stop");
        const factory = {open:(name,v) => indexedDB.open(name+"-cut-"+stop,v)};
        const bytes = await (await fetch("/tests/library-backup/sample.recibackup")).arrayBuffer();
        const image = await readLibrary(new Uint8Array(bytes));
        const db = await ImportLibrary.open(factory);
        await db.publishBackup(image.data,() => scopeWrites(image.scopes),p => {
            if (p !== stop) return;
            // Hold this stack frame until the browser destroys its document.
            const hold = new XMLHttpRequest();
            hold.open("GET","/backup-boundary",false);
            hold.send();
        });
    </script>`;
    const server = await serve({files:{"/web/backup-writer.html":writer,"/web/backup-observer.html":"<!doctype html><main class=screen>Backup observer</main>"},intercept(req,res) {
        if (req.url !== "/backup-boundary") return false;
        held = res; reached();
        return true;
    }});
    t.after(() => { held?.destroy(); server.close(); });
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url+"backup-observer.html");
    const privateScope = await page.eval('(async () => (await import("./v219/decks.js")).languageStore("fr"))()');
    const stops = ["prepared","library","publishing","reci.progress",privateScope+".reci.progress","reci.prefs","committed"];
    for (const stop of stops) {
        await page.eval('localStorage.setItem("reci.progress",\'{"before":{"seen":1}}\');localStorage.setItem("reci.prefs",\'{"todayCount":17}\')');
        let timer;
        const cut = new Promise((ok,fail) => {
            reached = ok;
            timer = setTimeout(() => fail(Error("writer did not reach "+stop)),20000);
        });
        const {targetId} = await page.send("Target.createTarget",{url:server.url+"backup-writer.html?stop="+encodeURIComponent(stop)});
        try {
            await cut;
            await Promise.race([page.send("Target.closeTarget",{targetId}),new Promise((_,fail) => {
                clearTimeout(timer); timer = setTimeout(() => fail(Error("writer did not close at "+stop)),20000);
            })]);
        } finally { clearTimeout(timer); }
        const state = await Promise.race([page.eval(`(async stop => {
            const {ImportLibrary} = await import("./v219/import-library.js");
            const db = await ImportLibrary.open({open:(name,v) => indexedDB.open(name+"-cut-"+stop,v)});
            try {
                const snapshot = await db.snapshot();
                const progress = JSON.parse(localStorage.getItem("reci.progress"));
                return [snapshot.families.length,!!progress.before,!!progress.stari?.fav,
                    JSON.parse(localStorage.getItem("reci.prefs")).todayCount,localStorage.getItem("reci.libraryRestore")];
            } finally { db.channel?.close(); db.db.close(); }
        })(${JSON.stringify(stop)})`),new Promise((_,fail) => {
            timer = setTimeout(() => fail(Error("reopen timed out at "+stop)),20000);
        })]).finally(() => clearTimeout(timer));
        assert.deepEqual(state,stop === "committed" ? [2,false,true,17,null] : [0,true,false,17,null],stop);
        held?.destroy(); held = null;
    }
});

test("a live tab cannot replay a buffered showing or star into a restored generation",async t => {
    const observer = "<main class=screen>Study writer</main>";
    const writer = `<script type=module>
        import {restoreLibrary,readLibrary} from "./v219/anki/library-backup.js";
        const file = await (await fetch("/tests/library-backup/sample.recibackup")).arrayBuffer();
        await restoreLibrary(await readLibrary(new Uint8Array(file),true));
        localStorage.setItem("finished",location.search);
    </script>`;
    const server = await serve({files:{"/web/observer.html":observer,"/web/restore.html":writer}});
    t.after(() => server.close());
    const page = await launch(); t.after(() => page.close());
    for (const cycle of [1,2]) {
        await page.open(server.url+"observer.html?case="+cycle);
        await page.eval(`(async () => {
            const S = await import("./v219/store.js"), {ImportLibrary} = await import("./v219/import-library.js");
            window.db = await ImportLibrary.open(indexedDB,false);
            if (!!db !== ${cycle === 2}) throw Error("wrong initial library");
            S.coordinatePrefs(db?.db);
            if (db) db.studyGeneration = S.studyGeneration();
            const original = window.setTimeout;
            window.setTimeout = (fn,ms,...args) => {
                if (ms === 300) { window.flushOldShowing = fn; return 12345; }
                return original(fn,ms,...args);
            };
            S.putProgress("obsolete",{seen:200});
            window.setTimeout = original;
        })()`);
        const {targetId} = await page.send("Target.createTarget",{url:server.url+"restore.html?"+cycle});
        await page.waitFor(`localStorage.getItem("finished") === "?${cycle}"`);
        if (cycle === 2) assert.equal(await page.eval(`db.put("sample","I:1",{fav:false},{fav:true},"star")
            .then(() => "saved",e => e.message)`),"staleRevision");
        await page.eval("setTimeout(flushOldShowing,0)");
        await page.waitFor("typeof window.flushOldShowing === 'undefined'");
        const actual = await page.eval(`(async () => {
            const {ImportLibrary} = await import("./v219/import-library.js");
            const db = await ImportLibrary.open(), s = await db.snapshot();
            db.channel?.close(); db.db.close();
            const p = JSON.parse(localStorage.getItem("reci.progress"));
            return [s.progress.get("I:1").fav,!!p.obsolete,p.stari.fav];
        })()`);
        assert.deepEqual(actual,[true,false,true]);
        await page.send("Target.closeTarget",{targetId});
    }
});

test("overdue order spans private and shipped progress in the same learned scope",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const B = await import("./v219/anki/library-backup.js"), D = await import("./v219/decks.js");
        const res = await fetch("/tests/library-backup/overdue-order.recibackup");
        await B.restoreLibrary(await B.readLibrary(new Uint8Array(await res.arrayBuffer()),true));
        const {scopes,data} = await B.readLibrary(await B.exportLibrary());
        const rows = scopes.get(D.languageStore("fr")).progress, privateRows = new Map(data.progress);
        return [privateRows.get("I:2").showAt,rows.tied.showAt,rows.middle.showAt,privateRows.get("I:1").showAt];
    })()`);
    const [first,tied,middle,last] = result;
    assert.ok(first > 0 && first === tied && first < middle && middle < last,JSON.stringify(result));
});

test("the day an imported card was learned is kept apart, survives a backup and goes with a reset",async t => {
    const page = await app(t,true);
    const result = await page.eval(`(async () => {
        const B = await import("./v219/anki/library-backup.js"), {ImportLibrary} = await import("./v219/import-library.js");
        const old = await import("./v217/anki/library-backup.js"), {emptyProgress} = await import("./v219/store.js");
        const bytes = await (await fetch("/tests/library-backup/sample.recibackup")).arrayBuffer();
        await B.restoreLibrary(await B.readLibrary(new Uint8Array(bytes),true));
        const with_ = async fn => {
            const db = await ImportLibrary.open();
            try { return await fn(db); } finally { db.channel?.close(); db.db.close(); }
        };
        const day = db => db.snapshot().then(s => [...s.progress.values()].map(p => p.learnedAt ?? 0).sort());
        const raw = db => db.transaction("readonly",s => new Promise(ok => { const r = s.progress.getAll(); r.onsuccess = () => ok(r.result.some(p => "learnedAt" in p)); }));
        const out = [];
        await with_(async db => {
            const {families,progress} = await db.snapshot();
            const card = families.flatMap(f => f.cards.map(c => [f.id,c.id]))[0];
            const before = progress.get(card[1]) ?? emptyProgress;
            const learned = {...before,state:3,phase:3,ivl:7,due:1767830000000,learnedAt:1767225200000};
            await db.put(...card,learned,before,"schedule");
            await db.put(...card,learned,learned,"show");
            out.push(await day(db),await raw(db));
        });
        out.push((await old.readLibrary(await old.exportLibrary())).data.families.length);
        const saved = await B.readLibrary(await B.exportLibrary(),true);
        await with_(db => db.clearProgress("fr"));
        out.push(await with_(day));
        await B.restoreLibrary(saved);
        out.push(await with_(day),await with_(raw));
        return out;
    })()`);
    assert.deepEqual(result,[[0,1767225200000],false,2,[],[0,1767225200000],false]);
});
