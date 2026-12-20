import test from "node:test";
import assert from "node:assert/strict";
import {registerHooks} from "node:module";
import {readFileSync} from "node:fs";

test("two Next actions on one word advance the clock, reset the answer and preserve its retry",async t => {
    const hooks = registerHooks({load(url,context,next) {
        if (!url.endsWith("/web/js/decks.js")) return next(url,context);
        const source = readFileSync(new URL(url),"utf8").replace("ANKI_IMPORT_ENABLED = false","ANKI_IMPORT_ENABLED = true");
        return {format:"module",source,shortCircuit:true};
    }});
    t.after(() => hooks.deregister());
    const disk = new Map();
    globalThis.localStorage = {getItem:k => disk.get(k) ?? null,setItem:(k,v) => disk.set(k,v),removeItem:k => disk.delete(k)};
    globalThis.indexedDB = {databases:async () => []};
    globalThis.fetch = async url => {
        if (url.endsWith("words.json")) return {json:async () => [{key:"single",cyr:"single",level:3,pos:"noun"},{key:"article",cyr:"article",level:0,pos:"note"}]};
        const text = readFileSync(new URL("../"+url,import.meta.url),"utf8");
        return {json:async () => JSON.parse(text),text:async () => text};
    };
    const S = await import("../js/store.js"), B = await import("../js/anki/library-backup.js");
    const R = await import("../js/repo.js");
    for (const [name,start] of [["max-clock",2**31-1],["max-full-clock",2**48-1]]) {
        const {scopes} = await B.readLibrary(readFileSync(new URL("../../tests/library-backup/"+name+".recibackup",import.meta.url)));
        scopes.get("sr-ru").progress.single = {seen:2147483647};
        if (name === "max-clock") {
            for (const [key,value] of S.scopeWrites(scopes)) disk.set(key,value);
            S.rereadBackup();
            await R.load();
        } else {
            R.resetPosition();
            S.setPref("cardCount",scopes.get("sr-ru").prefs.cardCount);
        }
        for (const turn of [1,2]) {
            R.step(1);
            const word = R.current();
            assert.equal(word?.key,"single");
            assert.equal(S.prefs.cardCount,start+turn);
            assert.equal(R.answerOf(word),null);
            assert.ok(R.markShown(word));
            assert.ok(R.answer(word,S.DONT_KNOW));
            assert.equal(S.getProgress(word.key).showAt,S.prefs.cardCount+5);
        }
        const saved = (await B.readLibrary(await B.exportLibrary())).scopes.get("sr-ru");
        if (start === 2**31-1) assert.equal(saved.prefs.cardCount,start+2);
        assert.equal(saved.prefs.cardCount % 20,S.prefs.cardCount % 20);
        assert.equal(saved.progress.single.showAt,saved.prefs.cardCount+5);
        assert.equal(saved.progress.single.seen,2147483647);
        if (name === "max-clock") {
            R.setCategories(["L3","X:note"],0);
            S.setPref("cardCount",start);
            R.step(1);
            assert.equal(R.current()?.key,"single");
            R.step(1);
            assert.equal(R.current()?.key,"article");
            R.setCategories(["L3"],0);
        }
        if (name === "max-full-clock") {
            for (const [key,value] of S.scopeWrites([["sr-ru",saved]])) disk.set(key,value);
            S.rereadBackup();
            assert.equal(S.getProgress("single").seen,2147483647);
        }
    }
});
