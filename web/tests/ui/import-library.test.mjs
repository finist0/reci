import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { serve, launch } from "./chrome.mjs";

test("IndexedDB publishes a mapped family, its progress and corrections atomically", async t => {
    const server = await serve();
    t.after(() => server.close());
    const page = await launch();
    t.after(() => page.close());
    await page.open(server.url);
    const f = JSON.parse(readFileSync(new URL("../../../tests/import-library.json",import.meta.url)));
    const result = await page.eval(`(async f => {
        const {ImportLibrary} = await import("./v216/import-library.js");
        const absentName = "absent-study-fixture";
        const probe = await ImportLibrary.open({open: () => indexedDB.open(absentName,1)},false);
        if (probe || (await indexedDB.databases()).some(d => d.name === absentName)) throw Error("study created a database");
        const db = await ImportLibrary.open({open: (name, version) => indexedDB.open(name + "-fixture", version)});
        const rev = async () => (await db.snapshot()).revision;
        const id = await db.commit({...f,id:f.family}, f, await rev());
        const card = (await db.snapshot()).families[0].cards[0].id;
        await db.put(id,card,f.progress);
        const before = await rev();
        if (before !== f.contentRevision) throw Error("study write advanced content revision");
        let stale = false;
        try { await db.rename(id,"Stale",before - 1); }
        catch (e) { stale = e.message === "staleRevision" && await rev() === before; }
        let rollback = false;
        try { await db.commit({...f,id}, {cards:[f.cards[0],{...f.cards[0],word:"conflict"}]},before); }
        catch { rollback = await rev() === before; }
        await db.commit({...f,id}, {cards:[{...f.cards[0],word:f.updatedWord}]},before);
        await db.rename(id,"Updated",await rev());
        const {languageStore} = await import("./v216/decks.js");
        const store = await import("./v216/store.js");
        const oldPrefs = JSON.parse(localStorage.getItem("reci.study.prefs") ?? "{}");
        oldPrefs[languageStore(f.learned) + ".currentKey"] = card;
        oldPrefs[languageStore(f.learned) + ".pendingAnswer"] = {key:card};
        oldPrefs[languageStore(f.learned) + ".cardCount"] = 2;
        oldPrefs[languageStore(f.correction) + ".cardCount"] = 12;
        localStorage.setItem("reci.study.prefs",JSON.stringify(oldPrefs));
        await db.correct(id,f.correction,f.translation,await rev());
        if (JSON.parse(localStorage.getItem("reci.study.prefs"))[languageStore(f.learned) + ".currentKey"]) throw Error("stale cursor");
        store.setPref("autoSpeak",true);
        const prefs = JSON.parse(localStorage.getItem("reci.study.prefs"));
        if (prefs[languageStore(f.learned) + ".currentKey"] || prefs[languageStore(f.learned) + ".pendingAnswer"] ||
            prefs[languageStore(f.correction) + ".cardCount"] !== 12) throw Error("stale correction preferences");
        const saved = await db.snapshot();
        await db.delete(id,saved.revision);
        const empty = await db.snapshot();
        return [stale,rollback,saved.families[0].learned,saved.families[0].cards[0].fields[0],saved.progress.get(card),empty.families.length,empty.progress.size];
    })(${JSON.stringify(f)})`);
    assert.deepEqual(result,[true,true,f.correction,f.updatedWord,{...f.progress,showAt:f.progress.showAt+10},0,0]);
});
