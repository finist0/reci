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
        const {ImportLibrary} = await import("./js/import-library.js");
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
        await db.correct(id,f.correction,f.translation,await rev());
        const saved = await db.snapshot();
        await db.delete(id,saved.revision);
        const empty = await db.snapshot();
        return [stale,rollback,saved.families[0].learned,saved.families[0].cards[0].fields[0],saved.progress.get(card),empty.families.length,empty.progress.size];
    })(${JSON.stringify(f)})`);
    assert.deepEqual(result,[true,true,f.correction,f.updatedWord,f.progress,0,0]);
});
