import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { mergePreview } from "../js/import-library.js";

const f = JSON.parse(readFileSync(new URL("../../tests/import-library.json", import.meta.url)));
const initial = {id:f.family, name:f.name, learned:f.learned, translation:f.translation, cards:[], sections:[]};

test("a mapped GUID keeps its card and section identities after an update", () => {
    const first = mergePreview(initial, f);
    const second = mergePreview(first, {cards:[{...f.cards[0], word:f.updatedWord}]});
    assert.deepEqual(first.cards.map(c => c.id),second.cards.map(c => c.id));
    assert.deepEqual(first.sections,second.sections);
    assert.equal(first.cards[0].fields[0],f.cards[0].word);
    assert.deepEqual(second.cards.slice(0,1).map(c => c.fields[0]),f.favouritesAfterUpdate);
    assert.throws(() => mergePreview(first,{cards:[f.cards[0],{...f.cards[0],meaning:"duplicate"}]}), /conflictingNotes/);
});

test("a seeded pair migrates once and the learning queue uses its sections and progress", async () => {
    const storage = new Map([["reci.prefs",JSON.stringify({deck:"sr-ru",categories:f.categories})]]);
    globalThis.localStorage = {getItem:k => storage.get(k) ?? null, setItem:(k,v) => storage.set(k,v)};
    globalThis.document = {addEventListener() {}};
    globalThis.fetch = async url => {
        const data = readFileSync(new URL("../" + url,import.meta.url),"utf8");
        return {ok:true, json:async () => JSON.parse(data), text:async () => data};
    };
    let family = mergePreview(initial,f);
    const state = {families:[family],progress:new Map(),selections:new Map(),revision:1};
    const db = {channel:{}, snapshot:async choose => { choose?.(state.families); return structuredClone(state); },
        revision:async () => state.revision,
        initializeSelection:async (l,t,ids) => { await db.select(l,t,ids); return ids; },
        select:async (l,t,ids) => { state.selections.set(JSON.stringify([l,t]),ids); },
        put:async (_,id,p) => { state.progress.set(id,p); }};
    const R = await import("../js/repo.js"), D = await import("../js/decks.js");
    let probes = 0;
    Object.defineProperty(globalThis,"indexedDB",{configurable:true,get() { probes++; throw Error("unexpected database access"); }});
    await R.load();
    assert.equal(probes,0);
    assert.equal(JSON.parse(storage.get("reci.prefs")).learnedTag,undefined);
    delete globalThis.indexedDB;
    await R.load(db);
    assert.equal(D.store("sr-en"),"sr-ru");
    assert.deepEqual(R.categories(),f.categories);
    await R.switchDeck(D.pick(f.learned,f.translation).id);
    assert.ok(D.targets().includes(f.learned));
    const section = family.sections.find(s => s.source === "15").id;
    for (const s of family.sections) assert.equal(R.counts().get(s.id)[0],f.sectionCounts[s.name]);
    R.setCategories(family.sections.map(s => s.id),2);
    for (const word of f.alphaSteps) { R.step(1); assert.equal(R.current()?.cyr,word); }
    await R.refreshLibrary();
    R.step(-1);
    assert.equal(R.current()?.cyr,f.alphaSteps[0]);
    R.setCategories([section],0);
    assert.deepEqual(R.words.filter(w => R.inCategory(w,section)).map(w => w.cyr),f.transitQueue);
    R.step(1);
    assert.equal(R.current()?.cyr,f.transitQueue[0]);
    const search = await import("../js/search.js");
    const ix = search.index(D.current(),R.words);
    assert.deepEqual(search.run([ix],{inText:true},f.cards[0].note)[0].hits,[D.current().id + ":" + R.current().key]);
    assert.ok(R.answer(R.current(),3));
    assert.equal(R.progress(R.current()).phase,R.RECALL);
    await R.refreshLibrary();
    assert.equal(R.answerOf(R.current()),3);
    R.toggleFav(R.current());
    assert.equal(state.revision,f.contentRevision);
    const store = await import("../js/store.js");
    assert.ok(!Object.hasOwn(store.exportData().progress,R.current().key));
    const telemetry = await import("../js/telemetry.js");
    telemetry.useStudyCategories(R.categories);
    const ping = await telemetry.ping("test",0);
    assert.equal(ping.deck,f.publicDeck);
    assert.deepEqual(ping.cats,[]);
    family = mergePreview(family,{cards:[{...f.cards[0],word:f.updatedWord}]});
    state.families = [family]; state.revision++;
    await R.refreshLibrary();
    assert.deepEqual(R.words.filter(w => R.inCategory(w,"M:fav")).map(w => w.cyr),f.favouritesAfterUpdate);
    const other = mergePreview({...initial,id:"second",translation:f.otherTranslation},{cards:[f.cards[1]]});
    state.families.push(other); state.revision++;
    await R.refreshLibrary();
    await R.switchDeck(D.pick(f.learned,f.otherTranslation).id);
    R.setCategories(["M:fav"],0);
    R.step(1);
    assert.equal(R.current()?.translation,f.translation);
    assert.equal(R.current()?.cyr,f.updatedWord);
    await R.switchDeck("sr-ru");
    assert.equal(D.pickLearned(f.learned).native,f.otherTranslation);
    await R.switchDeck(D.pickLearned(f.learned).id);
    state.families = []; state.revision++;
    await R.refreshLibrary();
    assert.equal(D.current().id,"sr-ru");
    assert.equal(D.targets().includes(f.learned),false);
    assert.deepEqual(R.categories(),f.categories);
    assert.ok(!R.words.some(w => w.family));
    const mixed = mergePreview({...initial,...f.mixedPair},f);
    state.families.push(mixed); state.revision++;
    await R.refreshLibrary();
    const travel = mixed.sections.find(s => s.name === f.mixedPair.section);
    R.setCategories([f.mixedPair.builtIn,travel.id],0);
    const eligible = R.words.filter(w => R.categories().some(c => R.inCategory(w,c)));
    assert.ok(eligible.some(w => !w.family));
    assert.deepEqual(eligible.filter(w => w.family).map(w => w.cyr),f.cards.map(c => c.word));
    R.setCategories([f.mixedPair.builtIn,travel.id,"X:phrase"],0);
    for (const kind of f.mixedQueueKinds) {
        R.step(1);
        assert.equal(R.current().pos === "phrase" ? "phrase" : "word",kind);
        R.markShown(R.current());
    }
    R.setCategories([travel.id],0);
    R.step(1);
    const removedKey = R.current().key;
    const privateSelection = await telemetry.ping("test",0);
    assert.equal(privateSelection.deck,f.publicDeck);
    assert.deepEqual(privateSelection.cats,[]);
    state.families = []; state.revision++;
    await R.refreshLibrary();
    assert.notEqual(store.prefs.currentKey,removedKey);
    const alt = f.alternate;
    R.toggleFav(R.word(alt.key));
    state.families.push(mergePreview({...initial,id:"alternate",learned:alt.learned,translation:alt.translation},f));
    state.revision++;
    await R.refreshLibrary();
    await R.switchDeck(D.pick(alt.learned,alt.translation).id);
    R.setCategories(["M:fav"],0);
    R.step(1);
    assert.equal(R.current()?.key,alt.key);
    assert.equal(D.pick(alt.learned,R.current().alternateTranslation).id,alt.source);
    const L = await import("../js/lemmas.js");
    const ru = D.pick("ru","sr");
    assert.equal(L.otherDeck(ru,[D.current()]),null);
    assert.equal(L.otherDeck(ru,D.all)?.id,alt.source);
    await new Promise(resolve => R.holdDeck(ru.id,"links",resolve));
    try {
        R.viewAs(R.heldDeck(ru.id), () => {
            const card = R.word("грязь");
            assert.equal(R.wordByCyr(card.ant[0])?.key,"чистота");
            assert.equal(R.wordByCyr(card.related[0].word)?.key,"грязный");
        });
    } finally { R.releaseDeck(ru.id,"links"); }
    const legacy = JSON.parse(storage.get("reci.prefs"));
    legacy.deck = "ru-sr";
    storage.set("reci.prefs",JSON.stringify(legacy));
    const reopened = await import("../js/store.js?old-app-migration");
    reopened.setCatalogue(D.available);
    assert.equal(reopened.deck(),"ru-sr");
    assert.equal(JSON.parse(storage.get("reci.prefs")).learnedTag,"ru");
    assert.ok(D.all.every(d => d.words));
    const closing = R.load();
    await Promise.all([closing,db.channel.onmessage({data:"study"})]);
    assert.equal(db.channel.onmessage,null);
    assert.equal(D.available,D.all);
    assert.equal(store.deck(),"sr-ru");
    assert.deepEqual(R.importedSections,[]);
    R.setCategories(["L3"],0);
    R.step(1);
    assert.equal(R.current()?.level,3);
    assert.equal(R.words.some(w => w.family || w.alternateTranslation),false);
});
