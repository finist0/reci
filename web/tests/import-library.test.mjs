import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { ImportLibrary, mergePreview } from "../v221/import-library.js";
import { importedSenses } from "../v221/anki/anki-text.js";

const f = JSON.parse(readFileSync(new URL("../../tests/import-library.json", import.meta.url)));
test("opening an absent library for study never creates its database", async () => {
    let opens = 0;
    const factory = {databases: async () => [], open() { opens++; }};
    assert.equal(await ImportLibrary.open(factory, false), null);
    assert.equal(opens, 0);
});

const initial = {id:f.family, name:f.name, learned:f.learned, translation:f.translation, cards:[], sections:[]};

test("a mapped GUID keeps its card and section identities after an update", () => {
    const first = mergePreview(initial, f);
    const subset = mergePreview(first,{cards:[{...f.cards[0],sections:f.cards[0].sections.slice(0,1)}]});
    assert.deepEqual(subset.cards[0].sections,first.cards[0].sections);
    const second = mergePreview(first, {cards:[{...f.cards[0], word:f.updatedWord}]});
    assert.deepEqual(first.cards.map(c => c.id),second.cards.map(c => c.id));
    assert.deepEqual(first.sections,second.sections);
    assert.equal(first.cards[0].fields[0],f.cards[0].word);
    assert.deepEqual(second.cards.slice(0,1).map(c => c.fields[0]),f.favouritesAfterUpdate);
    assert.throws(() => mergePreview(first,{cards:[f.cards[0],{...f.cards[0],meaning:"duplicate"}]}), /conflictingNotes/);
});

test("a seeded pair migrates once and the learning queue uses its sections and progress", async () => {
    const storage = new Map([["reci.prefs",JSON.stringify({deck:"sr-ru",categories:["L1"]})]]);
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
        initializeSelection:async (l,t,ids) => {
            // Another tab creates the first pair between the snapshot and insert.
            const winner = l === "sr" && t === "ru" ? f.categories : ids;
            await db.select(l,t,winner);
            return winner;
        },
        select:async (l,t,ids) => { state.selections.set(JSON.stringify([l,t]),ids); },
        put:async (_,id,p) => { state.progress.set(id,p); }};
    const R = await import("../v221/repo.js"), D = await import("../v221/decks.js");
    await R.load(db);
    assert.equal(D.sectionOnCard(["S:first","S:next"],["S:next"]),"S:next");
    assert.equal(D.sectionOnCard(["S:first","M:fav"],["S:next"]),"M:fav");
    assert.equal(D.sectionOnCard(["S:private"],[]),undefined);
    assert.equal(D.store("sr-en"),"sr-ru");
    assert.deepEqual(JSON.parse(storage.get("reci.prefs")).categories,f.categories);
    assert.deepEqual(R.categories(),f.categories);
    await R.switchDeck("sr-en");
    await R.setCategories(["L5"],0);
    await R.switchDeck("sr-ru");
    assert.deepEqual(R.categories(),f.categories);
    await R.switchDeck(D.pick(f.learned,f.translation).id);
    assert.ok(D.targets().includes(f.learned));
    for (const [field,...senses] of JSON.parse(readFileSync(new URL("../../tests/anki/german-review.json",import.meta.url))).senseCases)
        assert.deepEqual(importedSenses(field).map(s => s.text),senses);
    assert.deepEqual(R.sectionFamilies().map(row => row.id),[family.id]);
    const section = family.sections.find(s => s.source === "15").id;
    for (const s of family.sections) assert.equal(R.counts().get(s.id)[0],f.sectionCounts[s.name]);
    await R.setCategories(family.sections.map(s => s.id),2);
    for (const word of f.alphaSteps) { R.step(1); assert.equal(R.current()?.cyr,word); }
    await R.refreshLibrary();
    R.step(-1);
    assert.equal(R.current()?.cyr,f.alphaSteps[0]);
    await R.setCategories([section],0);
    assert.deepEqual(R.words.filter(w => R.inCategory(w,section)).map(w => w.cyr),f.transitQueue);
    R.step(1);
    assert.equal(R.current()?.cyr,f.transitQueue[0]);
    const search = await import("../v221/search.js");
    const ix = search.index(D.current(),R.words);
    assert.deepEqual(search.run([ix],{learn:f.learned,inText:true},f.cards[0].note)[0].hits,[D.current().id + ":" + R.current().key]);
    assert.ok(await R.answer(R.current(),3));
    assert.equal(R.progress(R.current()).phase,R.RECALL);
    await R.refreshLibrary();
    assert.equal(R.answerOf(R.current()),3);
    await R.toggleFav(R.current());
    assert.equal(state.revision,f.contentRevision);
    const store = await import("../v221/store.js");
    assert.ok(!Object.hasOwn(store.exportData().progress,R.current().key));
    const telemetry = await import("../v221/telemetry.js");
    telemetry.useStudyCategories(R.categories);
    const ping = await telemetry.ping("test",0);
    assert.equal(ping.deck,f.publicDeck);
    const diagnostic = JSON.stringify([ping,telemetry.environment()]);
    for (const privateValue of [f.family,f.name,f.cards[0].guid,f.cards[0].word,f.cards[0].meaning]) {
        assert.ok(!diagnostic.includes(privateValue),privateValue);
    }
    assert.deepEqual(ping.cats,[]);
    family = mergePreview(family,{cards:[{...f.cards[0],word:f.updatedWord}]});
    state.families = [family]; state.revision++;
    await R.refreshLibrary();
    assert.deepEqual(R.words.filter(w => R.inCategory(w,"M:fav")).map(w => w.cyr),f.favouritesAfterUpdate);
    const other = mergePreview({...initial,id:"second",translation:f.otherTranslation},{cards:[f.cards[1]]});
    state.families.push(other); state.revision++;
    await R.refreshLibrary();
    await R.switchDeck(D.pick(f.learned,f.otherTranslation).id);
    // A star belongs to the pair it was set in.
    assert.equal(R.words.some(w => w.family && w.translation !== f.otherTranslation),false);
    assert.deepEqual(R.words.filter(w => R.inCategory(w,"M:fav")),[]);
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
    mixed.name = travel.name;
    await R.load(db);
    assert.equal(R.importedSections.find(([id]) => id === travel.id)[1],travel.name);
    await R.setCategories([f.mixedPair.builtIn,travel.id],0);
    await Promise.resolve();
    assert.deepEqual(store.prefs.categories,[f.mixedPair.builtIn]);
    const select = db.select;
    let rejectWrite;
    db.select = () => new Promise((_,reject) => { rejectWrite = reject; });
    const failing = R.setCategories(["L5"],0);
    await Promise.resolve();
    assert.deepEqual(JSON.parse(storage.get("reci.prefs")).categories,[f.mixedPair.builtIn]);
    rejectWrite(Error("missingCard"));
    assert.equal(await failing,false);
    await new Promise(resolve => setTimeout(resolve,0));
    await R.refreshLibrary();
    assert.deepEqual(store.prefs.categories,[f.mixedPair.builtIn]);
    db.select = select;
    store.setPref("categories",["L4"]);
    await R.load(db);
    assert.deepEqual(R.categories(),["L4",travel.id]);
    await R.switchDeck("sr-en");
    await R.setCategories(["L1"],0);
    await R.switchDeck("sr-ru");
    assert.deepEqual(R.categories(),["L4",travel.id]);
    await R.load();
    await R.switchDeck("sr-en");
    await R.setCategories(["L3"],0);
    await R.load(db);
    assert.equal(D.current().id,"sr-en");
    assert.deepEqual(R.categories(),["L3"]);
    await R.switchDeck("sr-ru");
    assert.deepEqual(R.categories(),["L4",travel.id]);
    await R.setCategories([f.mixedPair.builtIn,travel.id],0);
    await Promise.resolve();
    const eligible = R.words.filter(w => R.categories().some(c => R.inCategory(w,c)));
    assert.ok(eligible.some(w => !w.family));
    assert.deepEqual(eligible.filter(w => w.family).map(w => w.cyr),f.cards.map(c => c.word));
    await R.setCategories([f.mixedPair.builtIn,travel.id,"X:phrase"],0);
    for (const kind of f.mixedQueueKinds) {
        R.step(1);
        assert.equal(R.current().pos === "phrase" ? "phrase" : "word",kind);
        await R.markShown(R.current());
    }
    await R.setCategories([travel.id],0);
    await Promise.resolve();
    const legacyStore = await import("../v221/store.js?rollback");
    assert.deepEqual(legacyStore.prefs.categories,[f.mixedPair.builtIn,"X:phrase"]);
    R.step(1);
    const removedKey = R.current().key;
    const privateSelection = await telemetry.ping("test",0);
    assert.equal(privateSelection.deck,f.publicDeck);
    assert.deepEqual(privateSelection.cats,[]);
    state.families = []; state.revision++;
    await R.refreshLibrary();
    assert.notEqual(store.prefs.currentKey,removedKey);
    store.setPref("pendingAnswer",{key:removedKey});
    await R.load(db);
    assert.equal(store.prefs.pendingAnswer,null);
    const alt = f.alternate;
    await R.toggleFav(R.word(alt.key));
    state.families.push(mergePreview({...initial,id:"alternate",learned:alt.learned,translation:alt.translation},f));
    state.revision++;
    await R.refreshLibrary();
    await R.switchDeck(D.pick(alt.learned,alt.translation).id);
    assert.equal(R.word(alt.key),undefined);
    assert.deepEqual(R.words.filter(w => R.inCategory(w,"M:fav")),[]);
    const L = await import("../v221/lemmas.js");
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
    const reopened = await import("../v221/store.js?old-app-migration");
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
    await R.setCategories(["L3"],0);
    R.step(1);
    assert.equal(R.current()?.level,3);
    assert.equal(R.words.some(w => w.family),false);
    storage.set("reci.prefs",JSON.stringify({deck:"sr-ru",categories:[]}));
    const repair = await import("../v221/store.js?unmarked-course");
    repair.publishCourse("sr-ru",["S:private"]);
    assert.deepEqual(repair.prefs.categories,[]);
    repair.publishCourse("sr-ru",[]);
    repair.publishCourse("sr-ru",["S:private"]);
    assert.deepEqual(repair.prefs.categories,[]);
    const latest = JSON.parse(storage.get("reci.prefs"));
    latest["ja.cardCount"] = 2;
    latest["ko.cardCount"] = 12;
    latest["ja.currentKey"] = "I:moved";
    latest["ja.pendingAnswer"] = {key:"I:moved"};
    storage.set("reci.prefs",JSON.stringify(latest));
    repair.clearMovedCursor("ja",new Set(["I:moved"]));
    assert.equal(JSON.parse(storage.get("reci.prefs"))["ja.currentKey"],undefined);
    repair.setPref("autoSpeak",true);
    const saved = JSON.parse(storage.get("reci.prefs"));
    assert.equal(saved["ja.pendingAnswer"],undefined);
    assert.equal(saved["ko.cardCount"],12);
});
