import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {serve,launch} from "./chrome.mjs";
import {openSettings} from "./settings-navigation.mjs";

async function app(t,enabled) {
    const decks = readFileSync(new URL("../../js/decks.js",import.meta.url),"utf8");
    const files = enabled ? {"/web/js/decks.js":decks.replace("ANKI_IMPORT_ENABLED = false","ANKI_IMPORT_ENABLED = true")} : {};
    const server = await serve({files});
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    return page;
}

test("a fresh connection recovers every interrupted publication",async t => {
    const page = await app(t,true);
    const checked = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./js/import-library.js");
        const {readLibrary} = await import("./js/anki/library-backup.js");
        const {scopeWrites} = await import("./js/store.js");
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

test("the document actions confirm replacement and filter the two file types",async t => {
    const page = await app(t,true);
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
    await page.waitFor('JSON.parse(localStorage.getItem("reci.progress") ?? "{}").stari?.fav');
});

test("the shipping Data settings only offer the existing JSON actions",async t => {
    const page = await app(t,false);
    await openSettings(page,"data");
    assert.equal(await page.eval('!!document.querySelector("[data-input=libraryfile],[data-act=fullExport],[data-input=backupLanguage]")'),false);
});

test("a compatible restore keeps the private star and its relative retry",async t => {
    // The shipping page has no subscriber that navigates during the test's
    // restore. Exercise the enabled store directly against real IndexedDB.
    const page = await app(t,false);
    const retry = await page.eval(`(async () => {
        const {ImportLibrary} = await import("./js/import-library.js");
        const {readLibrary,exportLibrary,restoreLibrary,restoreProjection} = await import("./js/anki/library-backup.js");
        const {scopeWrites} = await import("./js/store.js");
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

test("closing the writer tab mid-publication leaves one recoverable generation",async t => {
    let reached, held;
    const writer = `<script type="module">
        import {ImportLibrary} from "./js/import-library.js";
        import {scopeWrites} from "./js/store.js";
        import {readLibrary} from "./js/anki/library-backup.js";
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
    const server = await serve({files:{"/web/backup-writer.html":writer},intercept(req,res) {
        if (req.url !== "/backup-boundary") return false;
        held = res; reached();
        return true;
    }});
    t.after(() => { held?.destroy(); server.close(); });
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    const privateScope = await page.eval('(async () => (await import("./js/decks.js")).languageStore("fr"))()');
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
            await page.send("Target.closeTarget",{targetId});
        } finally { clearTimeout(timer); }
        const state = await page.eval(`(async stop => {
            const {ImportLibrary} = await import("./js/import-library.js");
            const db = await ImportLibrary.open({open:(name,v) => indexedDB.open(name+"-cut-"+stop,v)});
            try {
                const snapshot = await db.snapshot();
                const progress = JSON.parse(localStorage.getItem("reci.progress"));
                return [snapshot.families.length,!!progress.before,!!progress.stari?.fav,
                    JSON.parse(localStorage.getItem("reci.prefs")).todayCount,localStorage.getItem("reci.libraryRestore")];
            } finally { db.channel?.close(); db.db.close(); }
        })(${JSON.stringify(stop)})`);
        assert.deepEqual(state,stop === "committed" ? [2,false,true,17,null] : [0,true,false,17,null],stop);
        held?.destroy(); held = null;
    }
});
