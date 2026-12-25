// The dictionary and the learning rules, ported from data/Repo.kt; keep the two in step.

import { lists, strip } from "./data.js";
import { nounForms, nounTable, adjForms, adjTable, verbForms, verbTable, pronounTable, russianTable } from "./forms.js";
import * as Lemmas from "./lemmas.js";
import * as WordIndex from "./word-index.js";
import { serbian as teachesSerbian } from "./search.js";
import * as G from "./grammar.js";
import * as Decks from "./decks.js";
import * as Schedule from "./schedule.js";
import * as Store from "./store.js";
import { studyStats, studyDays, journalAfter } from "./study-stats.js";
import { importedSenses } from "./anki/anki-text.js";
import { plainText, ImportedIndex } from "./anki/anki-markup.js";
import { fold, stemmer } from "./search.js";
import { prefs, setPref, setPrefs, getProgress, putProgress, dropProgress, clearProgress, emptyProgress, starOf, withStar, importData, useDeck, NEW, DONT_KNOW, UNSURE, KNOWN } from "./store.js";

// Whether there may be own decks that this page could not open.
let libraryUnread = false;

// A blocked browser database must not hold the dictionary on its loading screen.
async function openLibrary() {
    libraryUnread = false;
    let timeout;
    let expired = false, interrupted = false;
    try {
        try { interrupted = !!globalThis.localStorage?.getItem("reci.libraryRestore"); } catch {}
        if (interrupted) {
            const {ImportLibrary} = await import("./import-library.js");
            const db = await ImportLibrary.open(indexedDB,false);
            if (!db) throw Error("restorePending");
            return db;
        }
        if (!globalThis.indexedDB) return null;
        return await Promise.race([
            import("./import-library.js").then(({ImportLibrary}) => ImportLibrary.open(indexedDB, false)).then(db => {
                if (!db) libraryUnread = false;
                if (!expired || !db) return db;
                db.channel?.close();
                db.db.close();
                return null;
            }),
            new Promise(resolve => { timeout = setTimeout(() => { expired = libraryUnread = true; resolve(null); }, 800); })
        ]);
    } catch {
        if (interrupted) throw Error("restorePending");
        libraryUnread = true;
        return null;
    }
    finally { clearTimeout(timeout); }
}

let library;
let ownsLibrary = false;
let snapshot;
let pending = Promise.resolve();
let builtinWords = [];
export let importedSections = [];
// What a report of an imported card offers to send (ImportLibrary.report).
export const importedReport = key => library.report(key);
// A reader keeps several examples as parallel lines of the example and its translation.
export function importedExamples(text, tr) {
    if (!text && !tr) return [];
    const texts = text.split("\n"), trs = tr.split("\n");
    return texts.length > 1 && texts.length === trs.length ? texts.map((t,i) => ({text:t, tr:trs[i]})) : [{text, tr}];
}

export const sectionFamilies = () => familiesOf(Decks.current(), snapshot);
const pairKey = d => JSON.stringify([d.target, d.native]);
const ownSelection = d => !!library && !!snapshot?.selections.has(pairKey(d));

// The selection of the pair, or null when it has none or its decks are all gone.
function pairCategories(d) {
    if (!ownSelection(d)) return null;
    const saved = snapshot.selections.get(pairKey(d));
    const available = new Set(importedSections.map(([id]) => id));
    const valid = saved.filter(id => !id.startsWith("S:") || available.has(id));
    return saved.length && !valid.length ? null : valid;
}
export function categories() {
    const d = Decks.current();
    return pairCategories(d) ?? (d.words || !ownSelection(d) ? prefs.categories : importedSections.map(([id]) => id));
}

const familiesOf = (d, state) => (state?.families ?? []).filter(f => f.learned === d.target && f.translation === d.native);

function projectImports(d) {
    const families = familiesOf(d, snapshot);
    importedSections = families.flatMap(f => f.sections.map(s => [s.id, f.name === s.name ? s.name : f.name + " · " + s.name]));
    return importedCards(d, families);
}

function importedCards(d, families) {
    const extra = [];
    for (const f of families) {
        for (const c of f.cards) {
            const [word, meaning, example, gloss, note] = c.fields;
            const senses = importedSenses(meaning);
            // Search, lists and the lock screen read the plain text; only the card shows the marks.
            extra.push({...parse({key:c.id, cyr:word, meanings:senses.map(s => plainText(s.text)), senses, level:-1, topic:"", pos:"imported", note:plainText(note)}, d),
                richNote:note,
                family:f.id, learned:f.learned, translation:f.translation, sections:c.sections,
                examples:importedExamples(example,gloss)});
        }
    }
    return extra;
}

// A focus notification can arrive while the new pair is still fetching its
// dictionary. Publish complete projections in request order.
let projection = Promise.resolve();
function changeProjection(work) {
    const result = projection.then(work);
    projection = result.catch(() => {});
    return result;
}

const startingStudy = new Map();
export function importChanged(publication) {

    if (!publication) return changeProjection(() => applyImport());
    const key = JSON.stringify([publication.id,publication.learned,publication.translation,publication.sections]);
    if (!startingStudy.has(key)) {
        const task = changeProjection(() => applyImport(publication)).finally(() => startingStudy.delete(key));
        startingStudy.set(key,task);
    }
    return startingStudy.get(key);
}
async function applyImport(publication) {
    if (!library) {
        library = await openLibrary();
        if (!library) throw Error("libraryUnavailable");
        ownsLibrary = true;
        Store.coordinatePrefs(library.db);
        library.studyGeneration = Store.studyGeneration();
        observeLibrary();
    }
    await refresh();
    if (!publication) return;
    const d = Decks.pick(publication.learned,publication.translation);
    if (d?.target !== publication.learned || d.native !== publication.translation) throw Error("staleRevision");
    const [cards,grammar] = await fetchDeck(d);
    const target = await loadSnapshot(() => d.target);
    await library.selectPublication(publication,target.revision);
    target.selections.set(pairKey(d),publication.sections);
    snapshot = target;
    useDeck(d.id);
    if (d.words) Store.publishCourse(d.id,publication.sections);
    install(cards,grammar);
    resetPosition();
    await Store.prefsWritten();
}

export const refreshLibrary = () => changeProjection(refresh);

async function refresh() {
    try { await refreshCatalogue(); }
    catch (e) {
        if (snapshot) snapshot.revision = -1;
        throw e;
    }
}

async function refreshCatalogue() {
    if (!library) return;
    await pending;
    if (library.revision && await library.revision() === snapshot?.revision) return;
    const previous = Decks.current();
    await readLibrary(families => {
        Decks.includePairs(families);
        return Decks.current().target;
    });
    const d = Decks.current();
    if (d.id !== previous.id) useDeck(d.id);
    await migratePair(d);
    const [cards, grammar] = d.id === previous.id ? [builtinWords,topics] : await fetchDeck(d);
    install(cards,grammar,d.id === previous.id);
    Store.changed();
}

export const ASSETS = "../app/app/src/main/assets/";

export let words = [];
let byKey = new Map();
export let topics = [];

// The word lists of the noun, adjective and verb forms (forms.json), the same for every deck that
// teaches Serbian.
let formsData = null;
let adjData = null;
let verbData = null;
// The whole of forms.json, which the tables of pronouns and numerals come from.
let allForms = null;
// The tables of the decks that teach Russian: the keys of the words with one come with the cards
// of such a deck, so a card is whole from its first drawing; the tables, large, come after it.
let russianKeys = null;
let russianForms = null;
let russianLoad = null;

export const load = privateLibrary => changeProjection(() => loadDecks(privateLibrary));

async function loadDecks(privateLibrary) {
    if (library) {
        globalThis.removeEventListener?.("focus", refreshLibrary);
        if (library.channel) library.channel.onmessage = null;
        await pending;
        if (ownsLibrary) {
            library.channel?.close();
            library.db.close();
        }
        library = null;
        snapshot = null;
        importedSections = [];
    }
    const [decks, ui, forms] = await Promise.all([
        fetch(ASSETS + "decks.json").then(r => r.json()).catch(() => null),
        fetch(ASSETS + "ui.json").then(r => r.json()).catch(() => ({})),
        fetch(ASSETS + "forms.json").then(r => r.json()).catch(() => null),
    ]);
    formsData = forms?.nouns ?? null;
    adjData = forms?.adjectives ?? null;
    verbData = forms?.verbs ?? null;
    allForms = forms;
    library = privateLibrary ?? (await openLibrary());
    ownsLibrary = !!library && !privateLibrary;
    Store.coordinatePrefs(library?.db);
    if (library) library.studyGeneration = Store.studyGeneration();
    globalThis.addEventListener?.("storage",prefsStored);
    if (!library) Decks.init(decks, ui);
    else await readLibrary(families => {
        Decks.init(decks, ui, families);
        return Decks.current().target;
    });
    // The word index of the deck learned comes with its cards, that of the deck a tap on a word of
    // the user's language opens a card of in an idle moment after.
    if (Decks.current().words) wordIndex(Decks.current());
    const d = Decks.current();
    if (library) await migratePair(d);
    const [cards, grammar] = await fetchDeck(d);
    install(cards, grammar);
    const other = Lemmas.otherDeck(Decks.current(), Decks.all);
    if (other) idle(() => wordIndex(other));
    if (library) observeLibrary();
}

function prefsStored(event) {
    // Kept as it was read at the start, the old progress would come back with the next answer here:
    // the stars another tab has cleared, too.
    if (event.key !== "reci.prefs") return void Store.rereadProgress(event.key).then(read => {
        if (!read) return;
        queueKey = "";
        Store.changed();
    });
    if (JSON.parse(event.newValue)?.backupGeneration !== Store.studyGeneration()) location.reload();
    else pending.then(() => { if (Store.rereadFavBefore()) Store.changed(); });
}

function observeLibrary() {
    globalThis.addEventListener?.("focus", refreshLibrary);
    const source = library;
    if (source.channel) source.channel.onmessage = event =>
        changeProjection(async () => {
            if (library !== source) return;
            if (event.data === "restored") { location.reload(); return; }
            await pending;
            Store.rereadFavBefore();
            if (event.data !== "study") return refresh();
            const d = Decks.current();
            if (await library.revision() !== snapshot.revision) return refresh();
            const revision = snapshot.revision;
            await readLibrary(() => d.target);
            if (revision !== snapshot.revision) {
                snapshot.revision = -1;
                return refresh();
            }
            words = builtinWords.concat(projectImports(d));
            byKey = new Map(words.map(w => [w.key,w]));
            shuffledList = [];
            queueKey = "";
            Store.changed();
        });
}

// Examples and related words are keyed by language: the learned text, its translation and, for
// a related word, the learned word with stress marks.
export function parse(x, d = Decks.current()) {
    return {
        acc: "", gram: "", ruGram: "", ruNoun: "", forms: "", meanings: [], level: 1, topic: "basic", rank: 0,
        syn: [], ant: [], synAcc: [], antAcc: [], formsAcc: [], note: "", tips: [], ...x,
        examples: (x.examples ?? []).map(e => ({ text: e[d.target] ?? "", tr: e[d.native] ?? "" })),
        related: (x.related ?? []).map(r => ({ word: r[d.target] ?? "", tr: r[d.native] ?? "", acc: r.acc ?? "" })),
    };
}

async function fetchDeck(d) {
    if (!d.words) return [[], []];
    const [w, g] = await Promise.all([
        fetch(ASSETS + d.words).then(r => r.json()),
        d.grammar ? fetch(ASSETS + d.grammar).then(r => r.json()).catch(() => []) : [],
        d.target === "ru" && !russianKeys ? fetch(ASSETS + "forms-ru-keys.txt").then(r => (r.ok ? r.text() : ""))
            .then(s => { if (s) russianKeys = new Set(s.trim().split("\n")); }).catch(() => {}) : null,
    ]);
    if (d.target === "ru") idle(() => loadTables().catch(() => {}));
    return [w.map(x => parse(x, d)), g];
}

// Resolves once the tables of the Russian words are in; a load that failed is tried again by the
// next call.
export const loadTables = () => (russianLoad ??= fetch(ASSETS + "forms-ru.json").then(r => r.json())
    .then(f => { russianForms = f; }).catch(e => { russianLoad = null; throw e; }));

async function readLibrary(chooseTarget) {
    if (!library) { chooseTarget([]); return; }
    snapshot = await loadSnapshot(chooseTarget);
}
async function loadSnapshot(chooseTarget) {
    const state = await library.snapshot(chooseTarget);
    for (const [key,value] of state.progress) state.progress.set(key,{...emptyProgress,...value});
    return state;
}

async function migratePair(d,state = snapshot) {
    const imported = familiesOf(d, state);
    if (!state?.families.length) return;
    const saved = state.selections.get(pairKey(d));
    if (saved) {
        if (d.words) {
            let ids = saved;
            if (Store.legacyCourseEdited(d.id)) {
                ids = [...Store.shippedCourse(d.id),...saved.filter(id => id.startsWith("S:"))];
                await library.select(d.target,d.native,ids);
                state.selections.set(pairKey(d),ids);
                Store.keepFavBefore(d.id,d.native,Store.favBefore(d.id,""));
            }
            Store.publishCourse(d.id,ids,Store.favBefore(d.id,d.native));
        }
        return;
    }
    const ids = d.words ? [...Store.shippedCourse(d.id)] : imported.flatMap(f => f.sections.map(s => s.id));
    const winner = await library.initializeSelection(d.target,d.native,ids);
    state.selections.set(pairKey(d),winner);
    if (!d.words) return;
    Store.keepFavBefore(d.id,d.native,Store.favBefore(d.id,""));
    Store.publishCourse(d.id,winner,Store.favBefore(d.id,d.native));
}

function install(w,g,keepHistory = false) {
    builtinWords = w;
    words = library ? w.concat(projectImports(Decks.current())) : w;
    byKey = new Map(words.map(x => [x.key, x]));
    topics = g;
    byCyr = null;
    compareIndex = null;
    shuffledList = [];
    queueKey = "";
    adoptRenamed();
    if (library && prefs.pendingAnswer?.key?.startsWith("I:") && !byKey.has(prefs.pendingAnswer.key)) setPref("pendingAnswer",null);
    if (library && prefs.currentKey?.startsWith("I:")) {
        const w = byKey.get(prefs.currentKey);
        if (!w || !categories().some(id => inCategory(w,id))) setPrefs({currentKey:null,pendingAnswer:null});
    }
    if (keepHistory) {
        for (const list of [history,forward]) {
            for (let i = list.length-1; i >= 0; i--) if (!byKey.has(list[i])) list.splice(i,1);
        }
        for (const map of [answers,ticked]) for (const key of map.keys()) if (!byKey.has(key)) map.delete(key);
        exhausted = false;
    } else restart();
}

// Switches to another deck: its cards, its progress and its place in the cards. The cards come
// in before the deck changes, so that nothing is drawn with the cards of the other one.
export const switchDeck = id => changeProjection(() => activateDeck(id));

async function activateDeck(id) {
    const d = Decks.available.find(x => x.id === id);
    if (!d || d === Decks.current()) return;
    const [w, g] = await fetchDeck(d);
    if (!library) {
        useDeck(id);
        install(w,g);
        return;
    }
    await pending;
    const target = await loadSnapshot(() => d.target);
    await migratePair(d,target);
    snapshot = target;
    useDeck(id);
    install(w,g);
}

// --- Another deck, shown but not learned ---

// The cards of other decks, loaded only while something holds them: the search holds the deck
// searched along with the current one (search.js pairedDeck) and lets it go when it is left, so
// that a second deck is not kept for good. id -> { deck, words, forms, stemmer, byKey, topics,
// holders, ready }; forms and stemmer: what the search index takes for its imported cards.
const others = new Map();

// Holds the cards of deck id for `holder` and loads them, unless held already; `then` runs once
// they are in, or once their load has failed. A load that fails leaves the deck out, and one
// that ends after the last holder let go is dropped.
export function holdDeck(id, holder, then) {
    const d = Decks.all.find(x => x.id === id);
    if (!d?.words) return;
    let o = others.get(id);
    if (!o) {
        o = { deck: d, words: [], forms: undefined, stemmer: null, byKey: new Map(), topics: [], byCyr: null, compareIndex: null, lem: null, lemThens: null, holders: new Set(), ready: false, thens: [] };
        others.set(id, o);
        // Its cards only, with those imported for its pair of languages: a card of the deck opens no
        // topic of its reference.
        Promise.all([fetch(ASSETS + d.words).then(r => r.json()), heldImports(d)]).then(([list, imports]) => {
            if (others.get(id) !== o) return;
            const w = list.map(x => parse(x, d)).concat(imports.cards);
            Object.assign(o, { words: w, forms: imports.forms, stemmer: imports.stemmer });
            o.byKey = new Map(w.map(x => [x.key, x]));
            o.ready = true;
            for (const f of o.thens) f();
            o.thens = [];
        }).catch(() => {
            if (others.get(id) !== o) return;
            others.delete(id);
            for (const f of o.thens) f();
        });
    }
    o.holders.add(holder);
    if (then) {
        if (o.ready) then();
        else o.thens.push(then);
    }
}

// The cards imported for the pair of a deck held, and what the search index takes for them: the
// forms and the stemmer. The library holds the cards of the language learned only, so those of
// another are read now. None if they cannot be read: the deck is of use without them.
async function heldImports(d) {
    if (!familiesOf(d, snapshot).length) return { cards: [] };
    try {
        const cards = importedCards(d, familiesOf(d, await library.snapshot(() => d.target)));
        const forms = await new Promise(resolve => searchForms(d, cards, resolve));
        return { cards, forms, stemmer: await stemmer(d.target) };
    } catch {
        return { cards: [] };
    }
}

export function releaseDeck(id, holder) {
    const o = others.get(id);
    if (!o) return;
    o.holders.delete(holder);
    if (!o.holders.size) others.delete(id);
}

// The word index of each deck by id (word-index.js), fetched once: the deck learned at the start,
// the deck a word of the user's language opens on the first tap. Each word of a card is looked up
// in it, with no lookup made of the cards: { look, thens }, look null until it is in, false if it
// failed, which leaves the lookup made of the cards.
const indexes = new Map();

function indexLookup(ix) {
    const by = WordIndex.lookup(ix);
    return { resolve: (words, self = "") => WordIndex.resolve(ix, by, words, self), forms: k => WordIndex.forms(ix, by, k) };
}

// Gives `then` the lookup of the words of deck d in its index, or null if there is none.
export function wordIndex(d, then) {
    if (!d.words) { then?.(null); return null; }
    let e = indexes.get(d.id);
    if (!e) {
        e = { look: null, thens: [] };
        indexes.set(d.id, e);
        fetch(ASSETS + `index-${d.target}.txt`).then(r => (r.ok ? r.text() : null)).catch(() => null).then(text => {
            const ix = text && WordIndex.read(text, d);
            e.look = ix ? indexLookup(ix) : false;
            for (const f of e.thens) f(e.look || null);
            e.thens = [];
        });
    }
    if (e.look !== null) then?.(e.look || null);
    else if (then) e.thens.push(then);
    return e.look || null;
}

// Gives `then` the forms of a headword for search.js index of deck d, whose cards are words, from
// the index of our deck that teaches Serbian: d itself, else the first one listed, as a deck of
// imported cards has no index. undefined, at once, when no imported card needs them; also when
// there is no index.
export function searchForms(d, words, then) {
    const from = !teachesSerbian(d.target) || !words.some(w => w.family) ? null : d.target === "sr" && d.words ? d : Decks.all.find(x => x.target === "sr");
    if (!from) return void then(undefined);
    wordIndex(from, look => then(look?.forms));
}

// The lookup of the words of a deck held (lemmas.js), for a tap on a word of the user's language
// on a card: made once while the deck is held, in slices as that of the deck learned, though
// not in idle moments, as a finger waits for it; `then` gets it. A deck let go meanwhile stops
// it: nothing waits for it then.
export function heldLemmas(o, then) {
    if (o.lem) return void then(o.lem);
    // Its index, if it has one: no lookup made of its cards.
    const ix = indexes.get(o.deck.id);
    if (ix?.look) return void then(ix.look);
    if (o.lemThens) return void o.lemThens.push(then);
    o.lemThens = [then];
    const held = () => others.get(o.deck.id) === o || void (o.lemThens = null);
    sliced(o.words, o.deck.target, held, soon, lem => {
        o.lem = lem;
        for (const f of o.lemThens) f(lem);
        o.lemThens = null;
    });
}

// The cards of a deck held and loaded, else null.
export const heldDeck = id => (others.get(id)?.ready ? others.get(id) : null);

// Whether the cards of a deck held are still on their way: not once they are in or have failed.
export const loadingDeck = id => others.get(id)?.ready === false;

// Whether the screen shows a card of another deck (viewAs): no answer, star or progress of the
// deck learned is to touch it.
export let viewing = false;
// The deck held whose card is drawn, while viewing.
let viewed = null;

// Runs fn with the cards and the languages of another deck held as those of the current one, to
// draw a card of it or act on its screen. Nothing in fn may wait: the deck learned is back as
// soon as fn returns.
export function viewAs(o, fn) {
    const own = { words, byKey, topics, byCyr, compareIndex, viewing, viewed };
    words = o.words;
    byKey = o.byKey;
    topics = o.topics;
    byCyr = o.byCyr;
    compareIndex = o.compareIndex;
    viewing = true;
    viewed = o;
    try {
        return Decks.viewAs(o.deck, fn);
    } finally {
        o.byCyr = byCyr;
        o.compareIndex = compareIndex;
        ({ words, byKey, topics, byCyr, compareIndex, viewing, viewed } = own);
    }
}

export const word = key => byKey.get(key);
export const topic = id => topics.find(t => t.id === id);

// Whether a card links to another card: a synonym, an antonym or a related word with a card of its
// own, which the card shows in the link colour.
export const linksOut = w => [...w.syn, ...w.ant, ...w.related.map(r => r.word)].some(s => {
    const c = wordByCyr(s);
    return c && c.key !== w.key;
});

let byCyr = null;

// The card for a word mentioned elsewhere (a synonym, an antonym), if the dictionary has one.
export function wordByCyr(cyr) {
    if (!byCyr) {
        byCyr = new Map();
        for (const w of words) if ((w.level > 0 || w.pos === "phrase") && !byCyr.has(w.cyr)) byCyr.set(w.cyr, w);
    }
    return byCyr.get(cyr);
}

let compareIndex = null;

// Comparison cards that discuss this word, for the links under its grammar line.
export function comparesFor(w) {
    if (w.pos === "compare") return [];
    if (!compareIndex) {
        compareIndex = new Map();
        for (const c of words) {
            if (c.pos !== "compare") continue;
            for (const r of c.related) {
                if (!compareIndex.has(r.word)) compareIndex.set(r.word, []);
                compareIndex.get(r.word).push(c);
            }
        }
    }
    return (compareIndex.get(w.cyr) ?? []).slice(0, 2);
}

// What the words of cards are looked up by (lemmas.js), made once per dictionary, as it takes a
// while: null until then, and `then` runs once it is there. It is made in slices of a few
// milliseconds: in one go it would hold up a tap or a hold for a third of a second, more on a
// slow phone. It starts in an idle moment, and the slices then follow each other at once, with
// what came meanwhile in between: waiting for an idle moment before each would spread it over
// as long as the page is busy, a minute on a slow one, and the words of the card on screen
// would become links when the user is long at something else.
let lookup = null;
let looking = null;
const SLICE_MS = 12;

const idle = f => (globalThis.requestIdleCallback ? requestIdleCallback(f, { timeout: 500 }) : setTimeout(f));

// Makes the lookup of words of a deck teaching target in slices of SLICE_MS, the first started by
// start, the others soon after; gives it to done, unless alive() turns false before.
function sliced(words, target, alive, start, done) {
    const p = Lemmas.preparing(words, target, target === "sr" ? formsData : null);
    const slice = () => {
        if (!alive()) return;
        if (!p.step(SLICE_MS)) return void soon(slice);
        const lem = p.result();
        done({ resolve: (asked, self = "") => Lemmas.resolve(lem, asked, self) });
    };
    start(slice);
}

// Runs f as a task of its own, after what is waiting already: a timeout of 0 would be held back
// to 4 ms once nested.
const soon = (() => {
    if (!globalThis.MessageChannel) return f => setTimeout(f);
    const ch = new MessageChannel(), queue = [];
    ch.port1.onmessage = () => queue.shift()?.();
    // Node, which runs the tests, would wait for the channel before it exits.
    ch.port1.unref?.();
    return f => {
        queue.push(f);
        ch.port2.postMessage(0);
    };
})();

// The lookup of the words of the cards drawn: of the deck learned, or, for a card of another deck
// only looked at (viewAs), of that deck, in its index, else in its cards (heldLemmas). null until
// it is there, and `then` runs once it is. The lookup of the deck learned is not touched by it.
export function cardLookup(then) {
    if (!viewing) return lemmaLookup(then);
    const o = viewed;
    const ix = indexes.get(o.deck.id);
    if (!ix || ix.look === null) {
        wordIndex(o.deck, look => (look ? then?.() : heldLemmas(o, () => then?.())));
        return null;
    }
    if (ix.look) return ix.look;
    if (o.lem) return o.lem;
    heldLemmas(o, () => then?.());
    return null;
}

export function lemmaLookup(then) {
    // The lookup of a card of another deck is cardLookup's: it would replace the one of the deck
    // learned.
    if (viewing) return null;
    const d = Decks.current();
    // Its index, once in; until it is, null, and `then` runs once it is there.
    const ix = indexes.get(d.id);
    if (!ix || ix.look === null) {
        wordIndex(d, look => (look ? then?.() : lemmaLookup(then)));
        return null;
    }
    if (ix.look) return ix.look;
    if (lookup?.words === words) return lookup.lem;
    if (looking !== words) {
        const ws = words;
        looking = ws;
        sliced(ws, Decks.current().target, () => looking === ws, idle, lem => {
            lookup = { words: ws, lem };
            looking = null;
            if (ws === words) then?.();
        });
    }
    return null;
}

// The cards of the imported decks by their headwords, for the words that open them: null until
// they are there, and `then` runs once they are. Made as lemmaLookup's, once per list of cards.
const importedIndexes = new WeakMap();
export function importedLookup(then) {
    if (importedIndexes.has(words)) return importedIndexes.get(words);
    const ws = words, index = new ImportedIndex(ws, Decks.current().target, fold);
    importedIndexes.set(ws, null);
    const slice = () => {
        if (!index.step(SLICE_MS)) return void soon(slice);
        importedIndexes.set(ws, index);
        then?.();
    };
    idle(slice);
    return null;
}

// The forms of a noun, an adjective or a verb of a deck that teaches Serbian (data/Forms.kt), or
// null where it has no table, and the rows of their tables. A card of another deck has none: the
// table is a screen of the deck learned.
const serbian = () => !viewing && Decks.current().target === "sr";
export const formsOf = w => (formsData && serbian() ? nounForms(w, formsData) : null);
export const formsTable = p => nounTable(p, formsData);
// An ordinal numeral (трећи) is declined as an adjective.
export const adjFormsOf = w => (adjData && serbian() ? adjForms(w.pos === "num" ? { ...w, pos: "adj" } : w, adjData) : null);
export const verbFormsOf = w => (verbData && serbian() ? verbForms(w, verbData) : null);
export const adjTableOf = a => adjTable(a, adjData);
export const verbTableOf = (v, w) => verbTable(v, verbData, strip(w.cyr).replace(/ се$/, ""));
const russian = () => !viewing && Decks.current().target === "ru";
// The table stored whole of a Serbian pronoun or numeral or of a Russian word, or null: also for a
// Russian word whose table is not in yet (loadTables), which hasTable tells.
export const storedOf = w => (serbian() ? allForms?.stored && pronounTable(w, allForms)
    : russian() && russianForms ? russianTable(w, russianForms) : null);

// Whether the word has a table of forms, and so a way to it from its card.
export const hasTable = w => (russian() ? !!russianKeys?.has(w.key) : !!(formsOf(w) ?? adjFormsOf(w) ?? verbFormsOf(w) ?? storedOf(w)));

// The topics of a word card by the rules of the language learned (grammar.js, Grammar.kt), only
// those the deck's reference has.
const linksOf = w => G.links(Decks.current().target, w, hasTable(w), id => !!topic(id));

// The topic shown on the grammar line itself, next to the part of speech.
export const inlineLinkFor = w => linksOf(w).inline;

// The topics under the table of forms of a noun: its declension, the cases and the prepositions.
export const formsLinksFor = w => linksOf(w).formsLinks;

// The topics under a stored table: those its card would link without one.
export const storedLinksFor = w => G.links(Decks.current().target, w, false, id => !!topic(id)).links;

// Topics worth opening from a word card, most specific first. A noun, an adjective or бити with a
// table of forms links them from there.
export const linksFor = w => linksOf(w).links;

const stateOf = w => w.family ? snapshot.progress.get(w.key) : getProgress(w.key);
export const progress = w => stateOf(w) ?? emptyProgress;
// An imported card belongs to one pair and keeps the plain star.
export const starred = w => starOf(stateOf(w), Decks.current().native);

// A card merged into another one, such as a misspelt twin of a word, leaves the deck, and the
// card that takes it over names the old key in "was". The progress kept under the old key moves
// to that card, so a word learned under the old spelling stays learned. Renamed.kt and ReciCore
// do the same; tests/renamed.json checks all three.
// cards: [key, keys it took over]; get: key -> progress or undefined. Returns the new progress
// of the cards that took keys over and the old keys to drop.
export function renamedMoves(cards, get) {
    const live = new Set(cards.map(([key]) => key));
    const put = new Map();
    const drop = new Set();
    for (const [key, was] of cards) {
        for (const old of was ?? []) {
            // A key that is still a card keeps its own progress; one is taken over only once.
            if (live.has(old) || drop.has(old)) continue;
            const p = get(old);
            if (!p) continue;
            const kept = put.get(key) ?? get(key);
            put.set(key, kept ? mergeProgress(kept, p) : p);
            drop.add(old);
        }
    }
    return { put, drop };
}

// Both keys were studied: the record further along wins whole (order: tests/renamed.json), but the
// word was learned on the earlier of the days known.
function mergeProgress(kept, old) {
    kept = { ...emptyProgress, ...kept };
    old = { ...emptyProgress, ...old };
    // A word learned again after a failed check keeps the interval it had.
    const weight = p => [p.phase, p.phase === LEARNED ? Schedule.ivl(p) : p.ivl ?? 0,
        p.phase === LEARNED ? p.due : 0, -(p.lapses ?? 0), p.streak, p.last];
    const a = weight(old), b = weight(kept);
    const d = a.map((x, i) => x - b[i]).find(x => x !== 0) ?? 0;
    const w = d > 0 ? old : kept;
    const out = { ...w, fav: kept.fav || old.fav, seen: Math.min(2147483647, kept.seen + old.seen), last: Math.max(kept.last, old.last) };
    const learnedAt = Math.min(...[kept, old].map(Schedule.firstLearned).filter(Boolean));
    if (Number.isFinite(learnedAt) && learnedAt !== Schedule.firstLearned(w)) out.learnedAt = learnedAt;
    const natives = new Set([...Object.keys(kept.favs ?? {}), ...Object.keys(old.favs ?? {})]);
    if (natives.size) out.favs = Object.fromEntries([...natives].sort().map(n => [n, starOf(kept, n) || starOf(old, n)]));
    return out;
}

function adoptRenamed() {
    if (!words.some(w => w.was?.length)) return;
    const { put, drop } = renamedMoves(words.map(w => [w.key, w.was]), getProgress);
    for (const k of drop) dropProgress(k);
    for (const [k, p] of put) putProgress(k, p);
    // A changed answer would bring back the record the card had before the move.
    const moved = k => put.has(k) || drop.has(k);
    for (const k of [...answers.keys()]) if (moved(k)) answers.delete(k);
    for (const k of [...ticked.keys()]) if (moved(k)) ticked.delete(k);
    if (prefs.pendingAnswer && moved(prefs.pendingAnswer.key)) setPref("pendingAnswer", null);
}

// Loads a progress file in place of the progress; a file saved before a card was merged into
// another one still has the old key. Returns the number of words in the file.
export function importProgress(data) {
    const n = importData(data);
    adoptRenamed();
    return n;
}

function saveLibrary(write) {
    pending = write.then(() => Store.librarySaved(true), error => {
        if (error.message !== "missingCard") Store.librarySaved(false);
        snapshot.revision = -1;
        queueMicrotask(refreshLibrary);
    });
}

// Study actions can arrive while the preceding showing is still committing.
// A quiet write changes nothing on the screen, unless it ends the notice of a failed one.
function privateWrite(work,onFailure = false,quiet = false) {
    const result = pending.then(work).then(value => {
        if (!quiet || Store.libraryWriteFailed) Store.librarySaved(true);
        return value;
    }, () => {
        Store.librarySaved(false);
        return onFailure;
    });
    pending = result;
    return result;
}

function durable(w, transform, publish,operation = "schedule") {
    const source = library;
    return privateWrite(async () => {
        if (library !== source || word(w.key) !== w) return false;
        const before = progress(w), value = transform({...before});
        if (!value) return false;
        let saved;
        try { saved = await source.put(w.family,w.key,value,before,operation); }
        catch (error) {
            if (error.message === "staleSchedule") {
                answers.delete(w.key);
                ticked.delete(w.key);
                if (prefs.pendingAnswer?.key === w.key) setPref("pendingAnswer",null);
                snapshot.revision = -1;
                queueMicrotask(refreshLibrary);
            }
            throw error;
        }
        snapshot.progress.set(w.key,{...emptyProgress,...(saved ?? value)});
        queueKey = "";
        publish?.();
        await Store.prefsWritten();
        return true;
    },operation === "show" ? null : false,operation === "show");
}

function update(w, f) {
    if (w.family) return durable(w,f);
    const before = progress(w);
    const value = f({ ...before });
    putProgress(w.key, value);
}

// Tests move time forward to make checks due.
export const clock = { now: () => Date.now() };

// A word goes: not started -> INTRO (word and translation shown) -> RECALL (translation
// only, the user names the word) -> LEARNED, then comes back for checks.
export const INTRO = 1, RECALL = 2, LEARNED = 3;
const INTRO_STREAK = 1, RECALL_STREAK = 3;

// A word answered «Не знаю» comes back this many cards later, while it is still fresh.
const RETRY_AFTER = 5;

const learned = (p, long) => Schedule.learned({ ...p, phase: LEARNED, streak: 0, state: KNOWN }, clock.now(), long);

export const isArticle = w => w.pos === "compare" || w.pos === "note";

export const isDue = p => !!p && p.phase === LEARNED && prefs.reviewKnown && p.due >= 1 && p.due <= clock.now();

// Whether the card should hide the Serbian side so the user recalls it.
export function asksRecall(w) {
    if (isArticle(w)) return false;
    if (prefs.cardMode === 1) return true;
    if (prefs.cardMode === 2) return false;
    const p = shownProgress(w);
    return p.phase === RECALL || isDue(p);
}

// Answers to recently shown cards with the progress they were given on, so an answer can
// be changed, also after going back to the card.
const answers = new Map();

// What a word had before its first tick or untick in the list open now: its progress, the
// answer its card gave it and whether that answer was the one kept over a reload.
const ticked = new Map();

export const answerOf = w => answers.get(w.key)?.state ?? null;

// The progress the card was shown with, before it was answered.
export const shownProgress = w => answers.get(w.key)?.before ?? progress(w);

// KNOWN or DONT_KNOW; learnedNow skips the stages for a word the user already knows, and on a
// learned word passes its check. A new answer to the same card replaces the previous one.
// False when it repeats the last answer.
export function answer(w, a, learnedNow = false) {
    const old = answers.get(w.key);
    if (!(w.family) && old && old.state === a && old.learned === learnedNow) return false;
    let receipt, records = [];
    const { id, target } = Decks.current(), at = clock.now();
    const showing = prefs.cardCount, cursor = prefs.currentKey;
    const calculate = cur => {
        const previous = answers.get(w.key);
        if (previous && previous.state === a && previous.learned === learnedNow) return null;
        const before = previous?.before ?? cur;
        // Asked before the answer changes its record, which may tell a day.
        if (!Store.studied(target,id)) records = [dayRecords(),savedRecords()];
        receipt = { before, state: a, learned: learnedNow };
        const p = {
            ...cur, state: before.state, phase: before.phase, streak: before.streak, step: before.step,
            due: before.due, showAt: before.showAt ?? 0, ivl: before.ivl ?? 0, ease: before.ease ?? 0, lapses: before.lapses ?? 0,
            learnedAt: before.learnedAt ?? 0,
        };
        if (!learnedNow) return advance(w, p, a, showing);
        return p.phase === LEARNED ? Schedule.passed(p, clock.now()) : learned(p, true);
    };
    // Once the card is saved, which for an imported one may be after a reset or in another language.
    const keepDay = () => {
        const [cards = [],others] = records;
        Store.keepStudied(target,journalAfter(Store.studied(target,id),cards,at,others),id);
    };
    const publish = () => {
        ticked.delete(w.key);
        // Left meanwhile and shown again as a card of its own, the word waits for a new answer.
        if (prefs.currentKey !== w.key || prefs.cardCount === showing) answers.set(w.key,receipt);
        keepDay();
        if (!w.family || prefs.currentKey === cursor && prefs.cardCount === showing) setPref("pendingAnswer",{key:w.key,...receipt});
    };
    if (w.family) return durable(w,calculate,publish);
    ticked.delete(w.key);
    update(w,cur => {
        const value = calculate(cur);
        answers.set(w.key,receipt);
        return value;
    });
    keepDay();
    setPref("pendingAnswer",{key:w.key,...receipt});
    return true;
}

// The answer to the card on screen outlives a reload, so that a changed answer still replaces
// the first one instead of adding to it.
function restorePending() {
    const a = prefs.pendingAnswer;
    if (a && a.key === prefs.currentKey) answers.set(a.key, { before: { ...emptyProgress, ...a.before }, state: a.state, learned: a.learned });
}

// What a reload forgets; the tests use it to stand for one.
export function restart() {
    history.length = 0;
    forward.length = 0;
    answers.clear();
    ticked.clear();
    revisit = false;
    exhausted = false;
    restorePending();
}

// n: the number of the card, which may have been left before an imported one is saved.
function advance(w, p, a, n) {
    // «Не показывать» hides an article for good; «Перечитать позже» leaves it in the round.
    if (isArticle(w)) {
        return a === KNOWN ? { ...p, state: KNOWN, phase: LEARNED, streak: 0, step: 0, due: 0 }
            : { ...p, state: NEW, phase: 0, streak: 0, due: 0 };
    }
    // A forgotten learned word skips the introduction and is asked again a full round later.
    if (p.phase === LEARNED) {
        return a === KNOWN ? Schedule.passed(p, clock.now())
            : Schedule.failed({ ...p, phase: RECALL, streak: 0, state: a, showAt: n + prefs.activeSize });
    }
    if (p.phase === RECALL) {
        if (a === KNOWN) return p.streak + 1 >= RECALL_STREAK ? learned(p, false) : { ...p, streak: p.streak + 1, state: NEW };
        // A word once known is asked again, not shown: the count of «Знаю» starts over.
        if (a === UNSURE) return { ...p, streak: 0, state: a };
        return { ...Schedule.missed(p), streak: 0, state: DONT_KNOW, showAt: n + RETRY_AFTER };
    }
    if (a === KNOWN) {
        return p.streak + 1 >= INTRO_STREAK ? { ...p, phase: RECALL, streak: 0, state: NEW }
            : { ...p, phase: INTRO, streak: p.streak + 1, state: NEW };
    }
    return { ...p, phase: INTRO, streak: 0, state: a, showAt: n + RETRY_AFTER };
}

export function toggleFav(w) {
    if (w.family) return durable(w,p => ({...p,fav:!p.fav}),null,"star");
    const native = Decks.current().native;
    update(w,p => withStar(p,native,!starOf(p,native)));
    if (categories().includes("M:fav")) queueKey = "";
}

// The star off the cards with these keys, for the pair learned only; the progress stays. The own
// decks come first: a library that refuses the write leaves every star as it was.
export function clearFavs(keys) {
    const native = Decks.current().native, own = keys.filter(k => word(k)?.family);
    const shared = keys.filter(k => word(k) && !word(k).family);
    const clearShared = () => {
        Store.putRecords(shared.map(k => [k, withStar({ ...emptyProgress, ...getProgress(k) }, native, false)]));
        queueKey = "";
        return true;
    };
    if (!own.length) return clearShared();
    const source = library, deck = Decks.current().id;
    return privateWrite(async () => {
        if (library !== source || Decks.current().id !== deck) return false;
        await source.clearStars(own);
        for (const k of own) if (snapshot.progress.has(k)) snapshot.progress.set(k, { ...snapshot.progress.get(k), fav: false });
        clearShared();
        await Store.prefsWritten();
        return true;
    });
}

// A list with ticks opened: a tap there takes back only what was tapped since.
export const listOpened = () => ticked.clear();

// The tick of a word in a list. Ticked, the word is learned as by a long press on «Знаю».
// Unticked, it is not known after all but no longer new either: it is recalled from the
// translation again, from no «Знаю» on, and learned anew it gets the first check of a new
// word. Articles have no tick: for them «learned» means «Не показывать». An answer the
// card gave the word before is forgotten, so that changing it on the card does not bring
// back the progress the tick replaced. False when nothing changes.
//
// A tap that brings the tick back to where it was when the list opened takes a slip back
// instead: the word gets its progress and its card's answer from before the first tap, so
// a new word is new again and a learned one keeps the interval of its checks. The star and
// the showings are left as they are now: the tick never changes them.
export function setLearned(w, on) {
    const cur = progress(w);
    if (isArticle(w)) return false;
    if (w.family) {
        let first, restore;
        return durable(w,p => {
            on ??= p.state !== KNOWN;
            if ((p.state === KNOWN) === on) return null;
            first = ticked.get(w.key) ?? {before:{...p},answer:answers.get(w.key),pending:prefs.pendingAnswer?.key === w.key};
            restore = (first.before.state === KNOWN) === on;
            if (restore) return {...first.before,fav:p.fav,seen:p.seen,last:p.last};
            return on ? (p.phase === LEARNED ? Schedule.passed({...p,state:KNOWN},clock.now()) : learned(p,true))
                : {...p,state:NEW,phase:RECALL,streak:0,step:0,due:0,ivl:0,showAt:0,learnedAt:0};
        },() => {
            ticked.set(w.key,first);
            answers.delete(w.key);
            if (prefs.pendingAnswer?.key === w.key) setPref("pendingAnswer",null);
            if (restore && first.answer) {
                answers.set(w.key,first.answer);
                if (first.pending && !prefs.pendingAnswer) setPref("pendingAnswer",{key:w.key,...first.answer});
            }
        });
    }
    on ??= cur.state !== KNOWN;
    if ((cur.state === KNOWN) === on) return false;
    if (!ticked.has(w.key)) ticked.set(w.key, { before: { ...cur }, answer: answers.get(w.key), pending: prefs.pendingAnswer?.key === w.key });
    const first = ticked.get(w.key);
    answers.delete(w.key);
    if (prefs.pendingAnswer?.key === w.key) setPref("pendingAnswer", null);
    if ((first.before.state === KNOWN) === on) {
        const b = first.before;
        update(w, p => ({
            ...p, state: b.state, phase: b.phase, streak: b.streak, step: b.step, due: b.due, showAt: b.showAt ?? 0,
            ivl: b.ivl ?? 0, ease: b.ease ?? 0, lapses: b.lapses ?? 0, learnedAt: b.learnedAt ?? 0,
        }));
        if (first.answer) answers.set(w.key, first.answer);
        // Unless another answer was kept since.
        if (first.pending && first.answer && !prefs.pendingAnswer) setPref("pendingAnswer", { key: w.key, ...first.answer });
        return true;
    }
    update(w, p => {
        if (!on) return { ...p, state: NEW, phase: RECALL, streak: 0, step: 0, due: 0, ivl: 0, showAt: 0, learnedAt: 0 };
        return p.phase === LEARNED ? Schedule.passed({ ...p, state: KNOWN }, clock.now()) : learned(p, true);
    });
    return true;
}

function today() {
    const d = new Date();
    return d.getFullYear() * 10000 + (d.getMonth() + 1) * 100 + d.getDate();
}

export const todayCount = () => (prefs.todayDate === today() ? prefs.todayCount : 0);

// A reload shows the same card again, and a showing must count once. True when it counted. That of
// an imported card is saved some time after the card is drawn, which is not drawn anew for it: a
// press or a selection begun meanwhile would be lost.
export function markShown(w) {
    const showing = `${w.key}#${prefs.cardCount}`;
    if (revisit || prefs.lastShown === showing) return false;
    const record = p => ({...p,seen:Math.min(2147483647, p.seen+1),last:clock.now(),showAt:0});
    const counted = () => {
        const t = today();
        return {todayDate:t,todayCount:prefs.todayDate === t ? prefs.todayCount+1 : 1,lastShown:showing};
    };
    if (w.family) return durable(w,p => prefs.lastShown === showing ? null : record(p),() => Store.keepPrefs(counted()),"show");
    update(w,record);
    Store.setPrefsWithProgress(counted());
    return true;
}

// The numbers of «Мой прогресс», of the cards of the pair learned now.
export function progressStats() {
    const cats = categories();
    return studyStats(words.filter(w => !isArticle(w)).map(w => ({ word: w, p: progress(w), chosen: learnable(w, cats) })), clock.now(), prefs.reviewKnown);
}

const dayRecords = () => words.map(w => ({ p: progress(w), article: isArticle(w) }));

// The records of all languages and own decks; null when those decks cannot be read.
const savedRecords = () => (libraryUnread ? null :
    [...Store.recordsOf(Decks.available.map(d => d.id)),...(snapshot?.progress.values() ?? [])]);

export function progressDays() {
    return studyDays(dayRecords(), clock.now(), Store.studied(Decks.current().target));
}

export function resetAll() {
    if (snapshot?.families.some(f => f.learned === Decks.current().target)) {
        const target = Decks.current().target;
        return privateWrite(async () => {
            await library.clearProgress(target);
            for (const f of snapshot.families) {
                if (f.learned === target) for (const c of f.cards) snapshot.progress.delete(c.id);
            }
            queueKey = "";
            answers.clear(); ticked.clear();
            setPref("pendingAnswer",null);
            clearProgress();
            return true;
        });
    }
    answers.clear();
    ticked.clear();
    setPref("pendingAnswer", null);
    const learned = Decks.current().target;
    if (snapshot?.families.some(f => f.learned === learned)) {
        for (const f of snapshot.families) {
            if (f.learned === learned) for (const c of f.cards) snapshot.progress.delete(c.id);
        }
        saveLibrary(library.clearProgress(learned));
        queueKey = "";
    }
    clearProgress();
}

export function inCategory(w, id) {
    const p = stateOf(w);
    if (w.family && !id.startsWith("M:")) return w.sections.includes(id);
    if (id.startsWith("L")) return Number(id.slice(1)) === w.level;
    if (id.startsWith("T:")) return id.slice(2) === w.topic;
    if (id.startsWith("X:")) return id.slice(2) === w.pos;
    // UNSURE is left over from the removed «Почти» answer.
    if (id === "M:dontknow") return p?.state === DONT_KNOW || p?.state === UNSURE;
    if (id === "M:known") return p?.state === KNOWN;
    if (id === "M:fav") return starOf(p, Decks.current().native);
    return false;
}

// Per category: all words and words marked known, in one pass.
export function counts() {
    const out = new Map();
    const add = (id, known) => {
        const a = out.get(id) ?? [0, 0];
        a[0]++;
        if (known) a[1]++;
        out.set(id, a);
    };
    const listIds = lists().map(([id]) => id);
    for (const w of words) {
        const known = stateOf(w)?.state === KNOWN;
        if (w.family) { for (const s of w.sections) add(s, known); }
        else if (w.level > 0) add("L" + w.level, known);
        else add("X:" + w.pos, known);
        if (!w.family) add("T:" + w.topic, known);
        for (const id of listIds) if (inCategory(w, id)) add(id, known);
    }
    return out;
}

// mulberry32: the browser has no seeded random.
function rng(seed) {
    let a = seed >>> 0;
    return () => {
        a = (a + 0x6D2B79F5) >>> 0;
        let t = a;
        t = Math.imul(t ^ (t >>> 15), t | 1);
        t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
        return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
}

let shuffledList = [];
let shuffledSeed = 0;

// The whole dictionary is shuffled once per seed, so the order stays stable as words move on.
function shuffled(seed) {
    if (!shuffledList.length || seed !== shuffledSeed) {
        const r = rng(seed);
        shuffledList = [...words];
        for (let i = shuffledList.length - 1; i > 0; i--) {
            const j = Math.floor(r() * (i + 1));
            [shuffledList[i], shuffledList[j]] = [shuffledList[j], shuffledList[i]];
        }
        shuffledSeed = seed;
    }
    return shuffledList;
}

// Words and phrases are learned; comparisons and notes are only read and checked.
function learnable(w, cats) {
    if (isArticle(w)) return false;
    if (w.pos === "phrase") return cats.includes("X:phrase") || cats.some(c => c.startsWith("M:") && inCategory(w, c));
    return cats.some(c => !c.startsWith("X:") && inCategory(w, c));
}

let queueKey = "";
let queueCache = [];

// Everything learnable in the chosen order; every fifth item is a phrase when both are chosen.
function queue() {
    const cats = categories(), order = prefs.order, seed = prefs.shuffleSeed;
    const key = JSON.stringify([cats, order, seed, words.length]);
    if (key === queueKey) return queueCache;
    const chosen = (order === 1 ? shuffled(seed) : words).filter(w => learnable(w, cats));
    const phrases = shuffled(seed).filter(w => w.pos === "phrase" && learnable(w, cats));
    let plain = chosen.filter(w => w.pos !== "phrase");
    if (order === 2) {
        let coll = new Intl.Collator("sr");
        if (plain.some(w => w.family)) {
            try { coll = new Intl.Collator(Decks.current().target); } catch { coll = new Intl.Collator(); }
        }
        plain = [...plain].sort((a, b) => coll.compare(a.cyr, b.cyr));
    }
    const out = [];
    let ph = 0;
    plain.forEach((w, i) => {
        out.push(w);
        if (i % 4 === 3 && ph < phrases.length) out.push(phrases[ph++]);
    });
    out.push(...phrases.slice(ph));
    queueKey = key;
    queueCache = out;
    return out;
}

const phaseOf = w => stateOf(w)?.phase ?? 0;
const lastOf = w => stateOf(w)?.last ?? 0;
const showAtOf = w => stateOf(w)?.showAt ?? 0;
const untouched = w => {
    const p = stateOf(w);
    return !!p && p.phase === INTRO && p.state === NEW && (p.showAt ?? 0) === 0;
};

// The words being learned now; topped up from the queue when some were learned.
function activeSet() {
    const q = queue();
    const active = q.filter(w => phaseOf(w) === INTRO || phaseOf(w) === RECALL);
    const missing = prefs.activeSize - active.length;
    if (missing < 0) {
        // A smaller set takes effect at once: words that were only shown, never answered,
        // give way from the end of the queue.
        const drop = new Set(active.filter(untouched).slice(missing));
        for (const w of drop) update(w, p => ({ ...p, phase: 0 }));
        return active.filter(w => !drop.has(w));
    }
    if (missing === 0) return active;
    const fresh = [];
    for (const w of q) {
        if (fresh.length >= missing) break;
        if (phaseOf(w) === 0 && stateOf(w)?.state !== KNOWN) fresh.push(w);
    }
    for (const w of fresh) update(w, p => ({ ...p, phase: INTRO, streak: 0 }));
    return [...active, ...fresh];
}

function minBy(list, f) {
    let best = null, bestV = Infinity;
    for (const x of list) {
        const v = f(x);
        if (v < bestV) [best, bestV] = [x, v];
    }
    return best;
}

// The article shown longest ago, a comparison and a note in turn while both are left.
function articleFor(exclude) {
    const cats = categories();
    const pool = words.filter(w => isArticle(w) && cats.includes("X:" + w.pos) && w.key !== exclude && phaseOf(w) !== LEARNED);
    let latest = null;
    for (const w of words) if (isArticle(w) && lastOf(w) > 0 && (!latest || lastOf(w) > lastOf(latest))) latest = w;
    const other = pool.filter(w => w.pos !== latest?.pos);
    return minBy(other.length ? other : pool, lastOf);
}

// Articles of one kind ("compare" or "note") hidden with «Не показывать».
export const hiddenArticles = pos => words.filter(w => w.pos === pos && phaseOf(w) === LEARNED).length;

export function showArticlesAgain(pos) {
    for (const w of words) {
        if (w.pos === pos && phaseOf(w) === LEARNED) update(w, p => ({ ...p, state: NEW, phase: 0, step: 0, due: 0, last: 0 }));
    }
}

const dueFor = exclude => minBy(queue().filter(w => w.key !== exclude && isDue(stateOf(w))), w => stateOf(w).due);

// Next card: a word whose return after «Не знаю» is due, every fifth an article, every fourth
// a check of a learned word when one is due, otherwise the active word shown longest ago.
function pickNext(exclude) {
    const n = prefs.cardCount;
    const active = activeSet();
    const back = minBy(active.filter(w => w.key !== exclude && showAtOf(w) >= 1 && showAtOf(w) <= n), showAtOf);
    if (back) return back;
    if (n % 5 === 4) {
        const a = articleFor(exclude);
        if (a) return a;
    }
    if (n % 4 === 3) {
        const d = dueFor(exclude);
        if (d) return d;
    }
    return minBy(active.filter(w => w.key !== exclude && showAtOf(w) <= n), lastOf) ?? active[0] ?? dueFor(exclude) ?? articleFor(exclude);
}

const history = [];

// Cards left by going back, shown again in the same order by going forward.
const forward = [];

// The card on screen was reached by going back or forward, so it was already counted.
let revisit = false;

// Set when nothing is left to show for the chosen sections.
export let exhausted = false;

const onlyFav = ids => ids.length === 1 && ids[0] === "M:fav";
// Where the selection of the pair is the shared course, so is what the favourites replaced.
const favSlot = d => (pairCategories(d) ? d.native : "");

// True while the favourites alone are learned.
export const learnsFavOnly = () => onlyFav(categories());

// The sections «Учить только их» replaced, without those of decks deleted since; empty when there
// is nothing to go back to.
export function favSaved() {
    if (!learnsFavOnly()) return [];
    const d = Decks.current(), available = new Set(importedSections.map(([id]) => id));
    return Store.favBefore(d.id,favSlot(d)).filter(id => !id.startsWith("S:") || available.has(id));
}

// «Учить только их»: the favourites become the whole selection, the one they replace is kept.
export const learnFavOnly = () => setCategories(["M:fav"],prefs.order,true);

// The words being learned then come back too: only their sections were left out meanwhile.
// A second tap finds nothing kept any more.
export function learnFavSaved() {
    const ids = favSaved();
    return ids.length > 0 && setCategories(ids,prefs.order);
}

// What the favourites replaced stays only while they alone are learned: a new order of them keeps
// it, other sections drop it.
function nextFavBefore(d, ids, keep) {
    if (!onlyFav(ids)) return [];
    if (learnsFavOnly()) return Store.favBefore(d.id,favSlot(d));
    return keep ? categories() : [];
}

// keepReplaced: the sections learned now can be brought back (learnFavSaved).
export function setCategories(ids, order, keepReplaced = false) {
    const d = Decks.current();
    if (ownSelection(d)) {
        return privateWrite(async () => {
            const before = nextFavBefore(d,ids,keepReplaced);
            // On disk before the selection, which other tabs hear of: they read it then. Kept
            // without the favourites alone being learned, it counts for nothing.
            if (before.length) {
                Store.keepFavBefore(d.id,d.native,before);
                await Store.prefsWritten();
            }
            await library.select(d.target,d.native,ids);
            snapshot.selections.set(pairKey(d),ids);
            Store.keepFavBefore(d.id,d.native,before);
            if (d.words) Store.publishCourse(d.id,ids,before);
            setPref("order",order);
            resetPosition();
            return true;
        });
    }
    const before = nextFavBefore(d,ids,keepReplaced);
    if (before.length) Store.keepFavBefore(d.id,"",before);
    setPrefs({ categories: ids, order });
    Store.keepFavBefore(d.id,"",before);
    resetPosition();
}

export function resetPosition() {
    history.length = 0;
    forward.length = 0;
    answers.clear();
    ticked.clear();
    exhausted = false;
    setPrefs({ currentKey: null, shuffleSeed: Math.floor(Math.random() * 2 ** 31), pendingAnswer: null });
}

export const current = () => (prefs.currentKey ? word(prefs.currentKey) ?? null : null);

export function step(delta) {
    const cur = prefs.currentKey;
    if (delta < 0) {
        const prev = history.pop();
        if (prev === undefined) return;
        if (cur) forward.push(cur);
        revisit = true;
        setPref("currentKey", prev);
        return;
    }
    if (cur) {
        history.push(cur);
        if (history.length > 100) history.shift();
    }
    const fwd = forward.pop();
    if (fwd !== undefined) {
        revisit = true;
        setPref("currentKey", fwd);
        return;
    }
    revisit = false;
    prefs.cardCount++;
    const next = pickNext(cur);
    exhausted = !next;
    // A fresh showing of a card takes a fresh answer, also after a reload.
    if (next) {
        answers.delete(next.key);
        if (prefs.pendingAnswer?.key === next.key) setPref("pendingAnswer", null);
    }
    const keep = new Set([...history, next?.key]);
    for (const k of [...answers.keys()]) if (!keep.has(k)) answers.delete(k);
    setPrefs({ cardCount: prefs.cardCount, currentKey: next?.key ?? null });
}

