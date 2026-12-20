import test from "node:test";
import assert from "node:assert/strict";
import {registerHooks} from "node:module";
import {readFileSync} from "node:fs";
import {mergePreview} from "../js/import-library.js";

test("selection, showings, answers and stars become visible only after their private writes commit",async t => {
    const hooks = registerHooks({load(url,context,next) {
        if (!url.endsWith("/web/js/decks.js")) return next(url,context);
        const source = readFileSync(new URL(url),"utf8").replace("ANKI_IMPORT_ENABLED = false","ANKI_IMPORT_ENABLED = true");
        return {format:"module",source,shortCircuit:true};
    }});
    t.after(() => hooks.deregister());
    const fixture = JSON.parse(readFileSync(new URL("../../tests/import-library.json",import.meta.url)));
    const family = mergePreview({...fixture,id:fixture.family,sections:[],cards:[]},fixture);
    const state = {families:[family],revision:1,progress:new Map(),selections:new Map()};
    const storage = new Map([["reci.prefs",JSON.stringify({deck:"sr-ru",categories:["L2"]})]]);
    globalThis.localStorage = {getItem:key => storage.get(key),setItem:(key,v) => storage.set(key,v)};
    globalThis.fetch = async url => {
        const text = readFileSync(new URL("../"+url,import.meta.url),"utf8");
        return {json:async () => JSON.parse(text),text:async () => text};
    };
    const db = {
        channel:{},revision:async () => state.revision,
        snapshot:async choose => { choose(state.families); return structuredClone(state); },
        initializeSelection:async (a,b,ids) => { state.selections.set(JSON.stringify([a,b]),ids); return ids; },
        put:async (family,id,p) => { state.progress.set(id,p); },
        selectPublication:async () => { throw Error("storage full"); }
    };
    const R = await import("../js/repo.js"), D = await import("../js/decks.js"), S = await import("../js/store.js");
    assert.ok(D.ANKI_IMPORT_ENABLED);
    await R.load(db);
    const previous = S.deck(), route = storage.get("reci.prefs");
    const publication = {...family,sections:family.sections.map(s => s.id)};
    await assert.rejects(R.importChanged(publication),/storage full/);
    assert.equal(S.deck(),previous);
    assert.equal(storage.get("reci.prefs"),route);
    let starts = 0;
    db.selectPublication = async p => {
        starts++;
        state.selections.set(JSON.stringify([p.learned,p.translation]),p.sections);
    };
    await Promise.all([R.importChanged(publication),R.importChanged({...publication})]);
    assert.equal(starts,1);
    R.step(1);
    const w = R.current();
    assert.equal(w.family,family.id);
    db.selectPublication = async () => { throw Error("selection failed"); };
    const privateRoute = S.deck(), lastShipped = JSON.parse(storage.get("reci.prefs")).deck;
    await assert.rejects(R.importChanged({...publication,learned:"ru",translation:"sr"}),/selection failed/);
    assert.equal(S.deck(),privateRoute);
    const reopened = await import("../js/store.js?shipping-after-rejection");
    assert.equal(reopened.deck(),lastShipped);
    assert.equal(lastShipped,previous);
    assert.deepEqual(await Promise.all([R.markShown(w),R.markShown(w)]),[true,false]);
    assert.equal(R.progress(w).seen,1);
    assert.equal(await R.answer(w,3),true);
    const graded = {...R.progress(w)};
    assert.deepEqual(await Promise.all([R.answer(w,1),R.answer(w,3)]),[true,true]);
    assert.equal(R.answerOf(w),3);
    assert.deepEqual(state.progress.get(w.key),graded);
    assert.equal(S.prefs.pendingAnswer.state,3);
    assert.deepEqual(await Promise.all([R.setLearned(w),R.setLearned(w)]),[true,true]);
    assert.deepEqual(state.progress.get(w.key),R.progress(w));
    const before = {...R.progress(w)}, pending = S.prefs.pendingAnswer;
    db.put = async () => { throw Error("quota"); };
    assert.equal(await R.answer(w,1),false);
    assert.equal(await R.toggleFav(w),false);
    assert.equal(await R.setLearned(w,true),false);
    assert.equal(R.answerOf(w),3);
    assert.deepEqual(R.progress(w),before);
    assert.deepEqual(S.prefs.pendingAnswer,pending);
    assert.ok(S.libraryWriteFailed);
    // Another tab moved this family and cleared its cursor after this Store loaded.
    const persisted = JSON.parse(storage.get("reci.prefs"));
    const prefix = D.languageStore(family.learned) + ".";
    delete persisted[prefix+"currentKey"];
    persisted[prefix+"cardCount"] = 91;
    storage.set("reci.prefs",JSON.stringify(persisted));
    S.setPref("wordSize",38);
    const merged = JSON.parse(storage.get("reci.prefs"));
    assert.equal(merged[prefix+"currentKey"],undefined);
    assert.equal(merged[prefix+"cardCount"],91);
    assert.deepEqual(JSON.parse(storage.get("reci.prefs")).categories,["L2"]);
});
