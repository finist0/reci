// Settings and progress kept in the browser, the counterpart of Prefs and ProgressDb.

import { withDate } from "./schedule.js";
import { BUTTONS, START, upgraded } from "./answer-ways.js";

const PREFS = "reci.prefs";
const PROGRESS = "reci.progress";
// key -> when the word was learned first (learnedAt of its record), under a name of its own: a page
// of 2.17 still open refuses to save the library once a record has a field it does not know.
const DATES = "reci.learnedAt";
// The days with an answer, {studyDays: {sr: [20812]}, studyDaysFrom: {sr: 20812}} by the language
// learned: up to the second day some may be missing, 0 when none is. A backup has the same.
const JOURNAL = "reci.studyDays";

// The deck learned before there were others (decks.js).
export const FIRST = "sr-ru";

// The setting «Размер шрифта»: the size of the headword of a card, in CSS pixels, which the rest of
// the text of the card follows (cardScale). tests/font-size.json holds the same rule, which the
// Android and iPhone apps keep too. A phrase's headword is the size times phrase: it is several
// words long and would wrap badly at the headword size.
export const WORD_SIZE = Object.freeze({ default: 42, min: 28, max: 72, phrase: 0.72 });

// The factor of every other text of a card: 1 at the default size, so the card stays as it was
// drawn before the setting reached past the headword. A size from an old backup is kept within
// the range of the slider.
export function cardScale(size) {
    const n = Number(size);
    const s = Number.isFinite(n) ? Math.min(Math.max(n, WORD_SIZE.min), WORD_SIZE.max) : WORD_SIZE.default;
    return s / WORD_SIZE.default;
}

// The least share of its size the headword shrinks to.
export const HEAD_SHRINK = 0.6;

// The share of the line a shrunk headword's widest word is fitted to: the glyphs do not grow quite
// in step with the size, and a word fitted to the line exactly could still break.
export const HEAD_ROOM = 0.98;

// The size of a headword whose widest word is widest wide at size, on a line room wide: smaller so
// that the word fits rather than breaks inside, down to HEAD_SHRINK of the size; a word wider than
// that still breaks. Nothing measured yet (0) leaves the size.
export function headSize(size, widest, room) {
    return widest <= room || widest <= 0 || room <= 0 ? size : Math.max(size * HEAD_SHRINK, size * room * HEAD_ROOM / widest);
}

// The setting «Матовость стекла»: how strongly the winter themes blur the picture under the card and
// the pills, from 0 to 100, in CSS pixels. The middle is a light frost, middleRadius; each half grows
// from its start as the square (curve) of its share, to middleRadius and on to maxRadius, so the
// steps next to the middle and to 0 are fine; 0 means no blur at all. tests/glass.json holds the
// same rule, which the Android and iPhone apps keep too. A value from an old backup is kept within
// the range of the slider.
export const GLASS = Object.freeze({ default: 50, min: 0, max: 100, maxRadius: 24, middleRadius: 1.88, curve: 2 });

export function glassRadius(value) {
    const n = typeof value === "number" || (typeof value === "string" && value.trim() !== "") ? Number(value) : NaN;
    const v = Number.isFinite(n) ? Math.min(Math.max(Math.round(n), GLASS.min), GLASS.max) : GLASS.default;
    const mid = (GLASS.min + GLASS.max) / 2;
    if (v <= mid) return (v / mid) ** GLASS.curve * GLASS.middleRadius;
    return GLASS.middleRadius + ((v - mid) / (GLASS.max - mid)) ** GLASS.curve * (GLASS.maxRadius - GLASS.middleRadius);
}

// The value of backdrop-filter: none at 0, so the browser does not even make the layer. The
// saturation stays with the blur, as the glass was drawn before the setting.
export function glassFilter(value) {
    const r = glassRadius(value);
    return r > 0 ? `blur(${+r.toFixed(2)}px) saturate(1.1)` : "none";
}

// The setting «Затемнение карточки»: how dark the tint of the winter card and pills is, from 0 to
// 100. At 0 the card is clear glass; at 50 every alpha a of a tint is middle times a; above it the
// alpha grows straight to 1, which is full at 100. tests/glass-dim.json holds the same rule, which
// the Android and iPhone apps keep too.
export const GLASS_DIM = Object.freeze({ default: 50, min: 0, max: 100, middle: 0.61 });

// The alpha of a tint is a * mul + add (style.css): the one form of both halves of the rule.
export function glassDim(value) {
    const n = typeof value === "number" || (typeof value === "string" && value.trim() !== "") ? Number(value) : NaN;
    const v = Number.isFinite(n) ? Math.min(Math.max(Math.round(n), GLASS_DIM.min), GLASS_DIM.max) : GLASS_DIM.default;
    const mid = (GLASS_DIM.min + GLASS_DIM.max) / 2;
    const r = x => Math.round(x * 1e6) / 1e6;
    if (v <= mid) return { mul: r((GLASS_DIM.middle * v) / mid), add: 0 };
    const t = (v - mid) / (GLASS_DIM.max - mid);
    return { mul: r(GLASS_DIM.middle * (1 - t)), add: r(t) };
}

// States in the same order as the Android enum, so exported progress means the same there.
export const NEW = 0, DONT_KNOW = 1, UNSURE = 2, KNOWN = 3;

const defaults = {
    // The interface language: "ru", "sr" or "en"; "" speaks the native language of the deck.
    uiLang: "",
    latinFirst: false,
    showBothScripts: true,
    autoSpeak: false,
    cardMode: 0,
    activeSize: 20,
    cardCount: 0,
    useMarks: true,
    // The ways of answering that are on where a card hides the word (answer-ways.js).
    answerWays: BUTTONS,
    reviewKnown: true,
    accentMode: 1,
    accentKey: true,
    // The palette of theme.js, all that the versions before Авто read; themeMode tells the one
    // on screen (theme.js themeMode).
    theme: 2,
    themeMode: null,
    wordSize: WORD_SIZE.default,
    glassBlur: GLASS.default,
    glassDim: GLASS_DIM.default,
    order: 0,
    shuffleSeed: 1,
    currentKey: null,
    // B1, B2 and the sections of data.js, which imports this module through decks.js.
    categories: ["L3", "L4", "X:phrase", "X:compare", "X:note"],
    todayDate: 0,
    todayCount: 0,
    lastShown: "",
    pendingAnswer: null,
    // The search as left last time: the letters a phone keyboard lacks pulled out or hidden, the
    // language of the query ("" for either; null until chosen), the types left out (names parted
    // by commas), whether the text of the cards is searched too. searchByMeaning is the choice of
    // an older version, read while searchDir is null: true was the native language. searchIme:
    // whether the keyboard of a phone comes up with the search, false once the user put it away
    // there, true once they called it again. searchPair: the deck of the pair of languages
    // searched, null for the one learned.
    searchKeys: true,
    searchIme: true,
    searchPair: null,
    searchDir: null,
    searchOff: "",
    searchInText: false,
    searchByMeaning: false,
};

function read(key) {
    try {
        return JSON.parse(localStorage.getItem(key)) ?? {};
    } catch {
        return {};
    }
}

const listeners = new Set();
export const onChange = f => listeners.add(f);
export const changed = () => listeners.forEach(f => f());

// The storage keys the browser refused to write (storage full or blocked). The app keeps
// working, but what this session changed there is lost on a reload unless it is saved to a
// file. A later write of the same key that succeeds takes it off.
const refused = new Set();

export let libraryWriteFailed = false;
export function librarySaved(ok) {
    libraryWriteFailed = !ok;
    changed();
}

// True while some settings or progress are kept in memory only.
export const unsaved = () => refused.size > 0;

function write(key, value) {
    const was = unsaved();
    try {
        localStorage.setItem(key, JSON.stringify(value));
        refused.delete(key);
    } catch {
        refused.add(key);
    }
    if (unsaved() !== was) changed();
}

const stored = read(PREFS);
let previousPrefs = {...stored};
let prefsDatabase, lastPrefsWrite, privatePreferences = false;
export function coordinatePrefs(db) {
    if (!privatePreferences) initialGeneration = stored.backupGeneration;
    privatePreferences = true;
    prefsDatabase = db;
}
let lastProgressWrite;
let initialGeneration;
export const prefsWritten = () => {
    if (saveTimer) saveProgress();
    return Promise.all([lastPrefsWrite,lastProgressWrite]);
};

export function backupReservation(fn) {
    if (globalThis.navigator?.locks) return navigator.locks.request("reci-library-files",fn);
    if (!globalThis.document || !globalThis.indexedDB?.open) return fn();
    return new Promise((resolve,reject) => {
        const open = indexedDB.open("reci-file-reservation",1);
        open.onupgradeneeded = () => open.result.createObjectStore("mutex");
        open.onerror = () => reject(open.error);
        open.onsuccess = () => {
            const db = open.result, tx = db.transaction("mutex","readwrite"), store = tx.objectStore("mutex");
            let finished = false, started = false, value, failure;
            tx.oncomplete = () => { db.close(); failure ? reject(failure) : resolve(value); };
            tx.onabort = () => { db.close(); reject(tx.error ?? Error("storage")); };
            function reserve() {
                store.get(0).onsuccess = () => {
                    if (finished) return;
                    if (!started) {
                        started = true;
                        Promise.resolve().then(fn).then(v => { value = v; },e => { failure = e; }).finally(() => { finished = true; });
                    }
                    reserve();
                };
            }
            reserve();
        };
    });
}
export const studyGeneration = () => privatePreferences ? initialGeneration : stored.backupGeneration;
function currentGeneration(expected) {
    if (read(PREFS).backupGeneration === expected) return true;
    globalThis.location?.reload();
    return false;
}

// A readwrite transaction on the library serializes preference patches with
// other tabs and with language corrections, even without the Web Locks API.
function withPrefsLock(apply,db = prefsDatabase) {
    if (!db) return privatePreferences ? backupReservation(apply) : apply();
    return new Promise((resolve,reject) => {
        const tx = db.transaction("metadata","readwrite");
        tx.objectStore("metadata").get("revision").onsuccess = apply;
        tx.oncomplete = resolve;
        tx.onabort = () => reject(tx.error ?? Error("storage"));
    });
}

const retryPrefs = new Map();
// The edits whose turn has not come: the storage does not have them yet.
const waitingPrefs = new Set();
// A write under the library lock: apply runs in its turn, failed when the lock is refused. Null
// when the write is done at once.
function prefsWrite() {
    if (!privatePreferences && !catalogue.length) { write(PREFS,stored); return null; }
    const patch = new Map();
    for (const key of new Set([...Object.keys(previousPrefs),...Object.keys(stored)])) {
        if (JSON.stringify(previousPrefs[key]) !== JSON.stringify(stored[key])) patch.set(key,stored[key]);
    }
    previousPrefs = {...stored};
    // Capture each edit before yielding. Never replay a stale whole snapshot.
    const generation = studyGeneration();
    waitingPrefs.add(patch);
    const remember = () => {
        waitingPrefs.delete(patch);
        for (const [key,value] of patch) retryPrefs.set(key,value);
    };
    const apply = () => {
        remember();
        if (!retryPrefs.size) return;
        const latest = read(PREFS);
        if (localStorage.getItem("reci.libraryRestore") !== null) return;
        if (!currentGeneration(generation)) return;
        for (const [key,value] of retryPrefs) {
            if (value === undefined) delete latest[key];
            else latest[key] = value;
        }
        write(PREFS,latest);
        if (!refused.has(PREFS)) retryPrefs.clear();
    };
    return {apply,failed:() => { remember(); refused.add(PREFS); changed(); }};
}
function writePrefs() {
    const w = prefsWrite();
    if (w) lastPrefsWrite = withPrefsLock(w.apply)?.catch(w.failed);
}
// The hints went with the tours, and the switch of the seasonal look of 2.11..2.14 and the colours
// of Своя тема of 2.14 went too: what an older version kept of them goes with the next write. A
// progress file that has them loads, and they are left out.
for (const k of ["hintDone", "newKnownCount", "favHints", "favHintAt", "seasonal",
    "customDark", "customBg", "customCard", "customAccent", "customWord"]) delete stored[k];

// The way of answering chosen in 2.25 or before. Written at once: a backup reads what is stored.
const OLD_WAYS = ["typeAnswer", "letterTiles", "letterSnake"];
const hasOldWays = p => OLD_WAYS.some(k => k in p);
// The settings of a progress file, which may be of such a version too.
const withWays = p => (hasOldWays(p) ? { answerWays: upgraded(p), ...p } : p);
if (hasOldWays(stored)) {
    stored.answerWays ??= upgraded(stored);
    for (const k of OLD_WAYS) delete stored[k];
    write(PREFS, stored);
    previousPrefs = { ...stored };
}

// The turn of the ways of answering (answer-ways.js turn). It is of this browser alone and in no
// backup; where it cannot be stored, a reload begins the turns anew.
const TURN = "reci.answerTurn";
let answerTurn = { ...START, ...read(TURN) };
export const answersTurn = () => answerTurn;
export function keepAnswersTurn(state) {
    answerTurn = state;
    try {
        localStorage.setItem(TURN, JSON.stringify(state));
    } catch {}
}

// The deck in use; null until decks.js picks one on a first start.
let catalogue = [];
let privateTargets = new Set();
export const lastTranslation = target => privateTargets.has(target) ? stored["translationFor." + target] : null;
export const deck = () => (catalogue.length ? catalogue.find(d => d.target === stored.learnedTag && d.native === stored.translationTag && (d.words ? d.id === stored.deck : stored.lastBuiltin === stored.deck))?.id : null) ?? stored.deck ?? null;

export function setCatalogue(list, imported = []) {
    catalogue = list;
    privateTargets = new Set(imported.map(f => f.learned));
    const d = list.find(d => d.id === deck());
    if (d && (d.target !== stored.learnedTag || d.native !== stored.translationTag)) {
        stored.learnedTag = d.target;
        stored.translationTag = d.native;
        writePrefs();
    }
}

// The deck whose storage a deck uses; decks.js tells, as the decks of one language learned
// share their progress.
let storeOf = id => id;

// Storage names of what belongs to the language learned: the first deck keeps the old names.
const scoped = (name, id = deck()) => {
    const s = id && storeOf(id);
    return !s || s === FIRST ? name : `${s}.${name}`;
};

// The place in the cards goes with the progress, as the card numbers in it do.
const PER_LANGUAGE = new Set(["cardCount", "shuffleSeed", "currentKey", "categories", "lastShown", "pendingAnswer"]);

// The settings under their plain names, those of the language learned read from its storage.
export const prefs = {};
for (const name of Object.keys(defaults)) {
    const key = () => (PER_LANGUAGE.has(name) ? scoped(name) : name);
    Object.defineProperty(prefs, name, {
        enumerable: true,
        get: () => stored[key()] ?? defaults[name],
        set: v => (stored[key()] = v),
    });
}

// For a change the screen already shows: no redraw, which would stop its animation.
export function keepPref(name, value) {
    prefs[name] = value;
    writePrefs();
}

export function clearMovedCursor(scope, keys, db) {
    return withPrefsLock(() => forgetMovedCursor(scope,keys),db);
}

function forgetMovedCursor(scope,keys) {
    const prefix = scope === FIRST ? "" : scope + ".";
    const latest = read(PREFS) ?? {};
    let dirty = false;
    for (const field of ["currentKey","pendingAnswer"]) {
        const name = prefix + field;
        const key = value => field === "currentKey" ? value : value?.key;
        if (keys.has(key(stored[name]))) {
            delete stored[name];
            delete previousPrefs[name];
            retryPrefs.delete(name);
        }
        if (keys.has(key(latest[name]))) { delete latest[name]; dirty = true; }
    }
    // Future saves from this tab must keep the counters used by the correction.
    for (const name of Object.keys(latest)) {
        if (name === "cardCount" || name.endsWith(".cardCount")) previousPrefs[name] = stored[name] = latest[name];
    }
    if (dirty) write(PREFS,latest);
}

export function storedCardCount(scope,saved = read(PREFS)) {
    return (saved ?? {})[scope === FIRST ? "cardCount" : scope + ".cardCount"] ?? 0;
}

export const shippedCourse = id => stored[scoped("categories",id)] ?? defaults.categories;

export function legacyCourseEdited(id) {
    return stored[scoped("courseSnapshot", id)] !== undefined &&
        JSON.stringify(stored[scoped("courseSnapshot", id)]) !== JSON.stringify(shippedCourse(id));
}

// What «Учить только их» in the favourites replaced: the sections learned before, for each pair
// under its native language. A course that all pairs of a language share has its own under "".
// A key for each: tabs with different pairs open write whole keys.
export const favBefore = (id, native) => stored[scoped("favBefore."+native,id)] ?? [];

export function keepFavBefore(id, native, ids) {
    stored[scoped("favBefore."+native,id)] = ids;
    writePrefs();
}

const favBeforeKeys = (o, prefix) => Object.keys(o).filter(k => k.startsWith(prefix+"favBefore."));

// Takes up what another tab kept; true when it was not known here. What this one has yet to write
// stays.
export function rereadFavBefore() {
    const latest = read(PREFS), id = deck(), prefix = scoped("",id);
    const own = new Set([...retryPrefs.keys(),...[...waitingPrefs].flatMap(patch => [...patch.keys()])]);
    let dirty = false;
    for (const key of new Set([...favBeforeKeys(stored,prefix),...favBeforeKeys(latest,prefix)])) {
        if (own.has(key) || JSON.stringify(stored[key]) === JSON.stringify(latest[key])) continue;
        for (const o of [stored,previousPrefs]) {
            if (key in latest) o[key] = latest[key]; else delete o[key];
        }
        dirty = true;
    }
    return dirty;
}

export function publishCourse(id, ids, before = []) {
    const key = scoped("categories", id);
    const shipped = ids.filter(s => !s.startsWith("S:"));
    if (shipped.length || !ids.length) {
        stored[key] = shipped;
        keepFavBefore(id,"",before);
    }
    stored[scoped("courseSnapshot", id)] = stored[key] ?? defaults.categories;
    writePrefs();
}

export function setPref(name, value) {
    keepPref(name, value);
    changed();
}

export function setPrefs(values) {
    keepPrefs(values);
    changed();
}

// As keepPref, for several at once.
export function keepPrefs(values) {
    for (const [k, v] of Object.entries(values)) if (k in defaults) prefs[k] = v;
    writePrefs();
}

// The progress, then the settings, in one turn of the library lock: a page closed between two
// turns keeps what one says without the other (repo.js markShown).
export function setPrefsWithProgress(values) {
    for (const [k, v] of Object.entries(values)) if (k in defaults) prefs[k] = v;
    const writes = [progressWrite(),prefsWrite()].filter(Boolean);
    if (writes.length) lastPrefsWrite = lastProgressWrite = withPrefsLock(() => { for (const w of writes) w.apply(); })?.catch(() => { for (const w of writes) w.failed(); });
    changed();
}

// key -> {state, fav, seen, last, due, step, phase, streak, showAt} and the schedule of a word
// (schedule.js) when it has one; only words that were touched. Each
// language learned keeps its own: Russian вода and Serbian вода are different cards, Serbian
// вода with Russian or English translations is one.
let progressKey = scoped(PROGRESS), datesKey = scoped(DATES);
const progress = new Map(Object.entries(withDates(read(progressKey), read(datesKey))));

function loadProgress() {
    progress.clear();
    progressKey = scoped(PROGRESS);
    datesKey = scoped(DATES);
    for (const [k, v] of Object.entries(withDates(read(progressKey), read(datesKey)))) progress.set(k, v);
}

function withDates(records, dates) {
    return Object.fromEntries(Object.entries(records).map(([k, p]) => [k, withDate(p, dates[k])]));
}

// The records as they are stored, and the dates.
function splitDates(records) {
    const plain = {}, dates = {};
    for (const [k, { learnedAt, ...p }] of Object.entries(records)) {
        plain[k] = p;
        if (learnedAt) dates[k] = learnedAt;
    }
    return [plain, dates];
}

export function setStores(f) {
    storeOf = f;
    loadProgress();
}

// showAt: the card number from which a word answered «Не знаю» is shown again; 0 when none.
export const emptyProgress = { state: NEW, fav: false, seen: 0, last: 0, due: 0, step: 0, phase: 0, streak: 0, showAt: 0 };

// The decks of one language learned share a record, but each translation keeps its own star in
// favs. A record without one for this translation, as 2.15 saved them all, has the star of fav.
export const starOf = (p, native) => p?.favs?.[native] ?? p?.fav === true;
export const withStar = (p, native, on) => ({ ...p, favs: { ...p.favs, [native]: on } });
// What a progress file or a backup may hold as favs: a star, true or false, for each translation.
export const validStars = favs => favs !== null && typeof favs === "object" && !Array.isArray(favs) &&
    Object.values(favs).every(v => typeof v === "boolean");
export const getProgress = key => progress.get(key);

// The schedule fields at 0 are left out: most words never get them, and the storage is small.
// What is not a positive whole number, as a broken progress file may have, counts as 0.
const SPARSE = ["ivl", "ease", "lapses", "learnedAt"];

function sparse(p) {
    const out = { ...p };
    for (const k of SPARSE) if (!(Number.isInteger(out[k]) && out[k] > 0)) delete out[k];
    return out;
}

// Another tab wrote this key: false when it is not the progress on screen, or when this tab has
// answers of its own to write, which take the whole record with them.
export async function rereadProgress(key) {
    if (key !== progressKey && key !== datesKey) return false;
    await lastProgressWrite;
    if (saveTimer || refused.has(progressKey)) return false;
    loadProgress();
    return true;
}

// Nothing touched yet: a fresh start rather than an update.
export const hasProgress = () => progress.size > 0;

let saveTimer = 0;

// The write of the progress, as prefsWrite.
function progressWrite() {
    clearTimeout(saveTimer);
    saveTimer = 0;
    const key = progressKey, dated = datesKey, [values, dates] = splitDates(Object.fromEntries(progress));
    const store = () => {
        write(key,values);
        write(dated,dates);
        for (const [k,journal] of unwritten) putJournal(k,journal);
    };
    if (!privatePreferences) { store(); return null; }
    const generation = studyGeneration();
    return {apply:() => { if (localStorage.getItem("reci.libraryRestore") === null && currentGeneration(generation)) store(); },
        failed:() => { refused.add(key); changed(); }};
}
export function saveProgress() {
    const w = progressWrite();
    if (w) lastProgressWrite = withPrefsLock(w.apply)?.catch(w.failed);
}

// Switches the settings of the cards and the progress to another deck.
export function useDeck(id) {
    if (saveTimer) saveProgress();
    const left = progressKey, leftDates = datesKey, leftJournal = scoped(JOURNAL);
    if (!catalogue.length) stored.deck = id;
    else {
        const previous = catalogue.find(d => d.id === deck());
        if (previous && privateTargets.has(previous.target)) stored["translationFor." + previous.target] = previous.native;
        const chosen = catalogue.find(d => d.id === id);
        stored.learnedTag = chosen?.target;
        stored.translationTag = chosen?.native;
        if (chosen && privateTargets.has(chosen.target)) stored["translationFor." + chosen.target] = chosen.native;
        if (!id.startsWith("pair.")) stored.deck = id;
        else stored.lastBuiltin = stored.deck;
    }
    writePrefs();
    // The decks of one language learned share the progress: the one in memory stays, which may
    // be all there is when the browser refuses to store it. The progress of another language
    // is read anew, and what was not stored of the one left is gone.
    if (scoped(PROGRESS) !== left) {
        refused.delete(left);
        refused.delete(leftDates);
        refused.delete(leftJournal);
        unwritten.delete(leftJournal);
        loadProgress();
    }
    changed();
}

export const putProgress = (key, p) => putRecords([[key, p]]);

export function putRecords(records) {
    for (const [key, p] of records) progress.set(key, sparse(p));
    // A burst of updates (a new active set) is written once.
    if (!saveTimer) saveTimer = setTimeout(saveProgress, 300);
    changed();
}

export function dropProgress(key) {
    if (!progress.delete(key)) return;
    if (!saveTimer) saveTimer = setTimeout(saveProgress, 300);
    changed();
}

// The two keys of a saved journal: one language, its days in order and studyDaysFrom.
export function validJournal({ studyDays, studyDaysFrom } = {}) {
    const plain = o => o !== null && typeof o === "object" && !Array.isArray(o);
    if (!plain(studyDays) || !plain(studyDaysFrom)) return false;
    const [[tag, days] = [], ...others] = Object.entries(studyDays), from = studyDaysFrom[tag];
    return !others.length && Object.keys(studyDaysFrom).join() === tag && Array.isArray(days) && days.length > 0 &&
        [from, ...days].every(d => Number.isSafeInteger(d) && d >= 0) && days.every((d, i) => !i || d > days[i - 1]);
}

const journalIn = file => (validJournal(file) ? { studyDays: file.studyDays, studyDaysFrom: file.studyDaysFrom } : {});

// key -> the journal the browser refused to write: read from here and written again with the progress.
const unwritten = new Map();
const savedJournal = key => journalIn(unwritten.get(key) ?? read(key));

function putJournal(key, value) {
    write(key, value);
    if (refused.has(key)) unwritten.set(key, value);
    else unwritten.delete(key);
}

// As the other writes: not from a page that a restore has overtaken.
function writeJournal(value, id) {
    if (privatePreferences && (localStorage.getItem("reci.libraryRestore") !== null || !currentGeneration(studyGeneration()))) return;
    putJournal(scoped(JOURNAL, id), value);
}

// The journal of the language learned in deck id, null when there is none. Read anew each time:
// another tab writes it too.
export function studied(target, id) {
    const { studyDays, studyDaysFrom } = savedJournal(scoped(JOURNAL, id));
    return studyDays?.[target] ? { days: studyDays[target], from: studyDaysFrom[target] } : null;
}

export const keepStudied = (target, { days, from }, id) => writeJournal({ studyDays: { [target]: days }, studyDaysFrom: { [target]: from } }, id);

// The records of the languages of these decks: those learned now from memory, as they are saved later.
export const recordsOf = ids => [...new Set(ids.map(id => scoped(PROGRESS, id)))]
    .flatMap(key => (key === progressKey ? [...progress.values()] : Object.values(read(key))));

export function clearProgress() {
    progress.clear();
    writeJournal({});
    saveProgress();
    changed();
}

// iOS may stop the page at any moment once it is hidden.
globalThis.document?.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "hidden" && saveTimer) saveProgress();
});

export function exportData() {
    if (saveTimer) saveProgress();
    return { app: "reci", format: 1, exported: new Date().toISOString(), prefs, ...savedJournal(scoped(JOURNAL)), progress: Object.fromEntries(progress) };
}

export function importData(data) {
    if (data?.app !== "reci" || typeof data.progress !== "object" ||
        Object.values(data.progress).some(p => p?.favs !== undefined && !validStars(p.favs))) throw new Error("not a progress file");
    progress.clear();
    for (const [k, v] of Object.entries(data.progress)) progress.set(k, sparse({ ...emptyProgress, ...v }));
    writeJournal(journalIn(data));
    saveProgress();
    if (data.prefs) {
        for (const key of favBeforeKeys(stored,scoped(""))) delete stored[key];
        setPrefs({ ...defaults, ...withWays(data.prefs), currentKey: null, lastShown: "", pendingAnswer: null });
    } else changed();
    return progress.size;
}

// A compatibility file addresses one learned-language store, independently
// of the translation currently displayed in Settings.
const localPrefs = new Set(["todayDate","todayCount","lastShown","pendingAnswer","currentKey"]);
const portable = Object.keys(defaults).filter(k => !localPrefs.has(k));
const slot = (scope,name) => scope === FIRST ? name : scope+"."+name;
export function backupSettings() {
    return JSON.parse(localStorage.getItem(PREFS)) ?? {};
}
export function unsavedBackup() {
    const projection = Object.fromEntries(portable.map(key => [key,prefs[key]]));
    projection.categories = projection.categories.filter(id => !id.startsWith("S:"));
    const origin = stored[scoped("seedOrigin")];
    return {app:"reci",format:1,exported:new Date().toISOString(),prefs:projection,
        ...(origin?.value === projection.shuffleSeed ? {shuffleSeed64:origin.raw} : {}),
        ...savedJournal(scoped(JOURNAL)),progress:Object.fromEntries(progress)};
}

export function scopedBackup(scope,saved = backupSettings()) {
    if (saveTimer) saveProgress();
    if (unsaved()) throw Error("storage");
    const projection = Object.fromEntries(portable.map(k =>
        [k,saved[PER_LANGUAGE.has(k) ? slot(scope,k) : k] ?? defaults[k]]));
    projection.categories = projection.categories.filter(k => !k.startsWith("S:"));
    return {app:"reci",format:1,exported:new Date().toISOString(),prefs:projection,
        ...(saved[slot(scope,"seedOrigin")]?.value === projection.shuffleSeed ? {shuffleSeed64:saved[slot(scope,"seedOrigin")].raw} : {}),
        ...savedJournal(slot(scope,JOURNAL)),progress:withDates(JSON.parse(localStorage.getItem(slot(scope,PROGRESS))) ?? {},read(slot(scope,DATES)))};
}

export function legacyProjection(file) {
    if (file?.app !== "reci" || !file.progress || typeof file.progress !== "object" || Array.isArray(file.progress)) throw Error("invalidBackup");
    if (Object.values(file.progress).some(p => !p || typeof p !== "object" || Array.isArray(p))) throw Error("invalidBackup");
    return {...file,progress:Object.fromEntries(Object.entries(file.progress).map(([key,p]) =>
        [key,sparse({...emptyProgress,...p})]))};
}

export function backupPair(builtins,families,saved = backupSettings()) {
    if (families.some(f => f.learned === saved.learnedTag && f.translation === saved.translationTag))
        return {target:saved.learnedTag,native:saved.translationTag};
    return builtins.find(d => d.id === saved.deck) ?? builtins[0];
}

export function backupTranslations(languages,p = backupSettings()) {
    return Object.fromEntries(languages.filter(l => typeof p["translationFor."+l] === "string").map(l => [l,p["translationFor."+l]]));
}

export function scopeWrites(scopes,route) {
    const latest = JSON.parse(localStorage.getItem(PREFS)) ?? {}, writes = [];
    for (const [scope,file] of scopes) {
        const prefs = withWays(file.prefs ?? {});
        for (const k of portable) {
            const value = prefs?.[k];
            if (file.prefs == null && !PER_LANGUAGE.has(k)) continue;
            const key = PER_LANGUAGE.has(k) ? slot(scope,k) : k;
            if (value == null) delete latest[key]; else latest[key] = value;
        }
        if (file.shuffleSeed64 != null) latest[slot(scope,"seedOrigin")] = {raw:file.shuffleSeed64,value:file.prefs.shuffleSeed};
        else delete latest[slot(scope,"seedOrigin")];
        for (const k of ["lastShown","pendingAnswer","currentKey","courseSnapshot"]) delete latest[slot(scope,k)];
        for (const key of favBeforeKeys(latest,slot(scope,""))) delete latest[key];
        const [records,dates] = splitDates(legacyProjection({app:"reci",progress:file.progress}).progress);
        writes.push([slot(scope,PROGRESS),JSON.stringify(records)],[slot(scope,DATES),JSON.stringify(dates)],[slot(scope,JOURNAL),JSON.stringify(journalIn(file))]);
    }
    if (route) {
        if (route.active) {
            latest.deck = route.builtin ?? latest.deck ?? FIRST;
            latest.lastBuiltin = latest.deck;
            latest.learnedTag = route.learned;
            latest.translationTag = route.translation;
        }
        for (const [tag,next] of route.translations) {
            if (next) latest["translationFor."+tag] = next;
            else delete latest["translationFor."+tag];
        }
    }
    latest.backupGeneration = crypto.randomUUID();
    writes.push([PREFS,JSON.stringify(latest)]);
    return writes;
}

export function rereadBackup() {
    clearTimeout(saveTimer); saveTimer = 0;
    for (const key of Object.keys(stored)) delete stored[key];
    Object.assign(stored,read(PREFS));
    previousPrefs = {...stored};
    retryPrefs.clear();
    loadProgress();
}
