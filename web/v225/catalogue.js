// The catalogue of Anki decks made by others: dict/catalogue.json on the site, checked by
// data/scripts/check_catalogue.py, so a deck comes or goes without a new version of the app. It is
// fetched when the user opens the catalogue and at no other time; the last good copy is kept for
// when the fetch fails. tests/catalogue.json keeps the platforms in step.
//
// A deck with a "file" may be fetched by the app from its author's address. One without it is
// taken by hand from its page: AnkiWeb lets browsers and approved clients in and nobody else.

import { timeout } from "./net.js";
import { limit } from "./import-inbox.js";

export const PROBLEMS = { load: "Не скачивается", parse: "Не читается", dead: "Ссылка не работает", other: "Другое" };
export const KINDS = { vocabulary: "Слова", phrases: "Фразы", grammar: "Грамматика", course: "Курс", sentences: "Предложения" };
const ROLES = ["word", "meaning", "example", "exampleTranslation", "note"];
// Where a deck may be fetched from. The value tells whether a page of another site may read the
// answer: GitHub does not allow it for the files of a release.
const HOSTS = { "raw.githubusercontent.com": true, "github.com": false };

const isObject = o => o !== null && typeof o === "object" && !Array.isArray(o);
const isText = (s, max) => typeof s === "string" && s.trim() !== "" && s.length <= max;
const isCount = n => Number.isSafeInteger(n) && n > 0;

function link(text) {
    try {
        const url = new URL(text);
        return url.protocol === "https:" && !url.username && !url.password && !url.port ? url : null;
    } catch {
        return null;
    }
}

// Where one picks a deck by hand. It is a link for the browser: the app asks that site for nothing.
export const ANKIWEB = "https://ankiweb.net/shared/decks";

const allowed = file => {
    const url = typeof file === "string" && link(file);
    return !!url && Object.hasOwn(HOSTS, url.hostname) && !url.search && !url.hash;
};

function valid(d) {
    return isObject(d) && /^[a-z0-9-]{1,28}$/.test(d.id) && [d.learn, d.from].every(l => /^[a-z]{2,3}$/.test(l)) &&
        isText(d.title, 256) && isText(d.author, 256) && (d.licence === null || isText(d.licence, 256)) &&
        isObject(d.about) && ["ru", "sr", "en"].every(l => isText(d.about[l], 1000)) &&
        typeof d.page === "string" && !!link(d.page) &&
        (d.cards === undefined || isCount(d.cards)) && (d.size === undefined || isCount(d.size)) &&
        (d.level === undefined || isText(d.level, 40)) &&
        (d.fields === undefined || isObject(d.fields) && ["word", "meaning"].every(r => isText(d.fields[r], 256)) &&
            Object.entries(d.fields).every(([r, name]) => ROLES.includes(r) && isText(name, 256))) &&
        (d.file === undefined || allowed(d.file) && /^[0-9a-f]{64}$/.test(d.sha256) && isCount(d.size) && d.size <= limit);
}

// The decks, or null for a file this version cannot read. A bad entry goes alone.
export function parse(text) {
    let o;
    try {
        o = JSON.parse(text);
    } catch {
        return null;
    }
    if (!isObject(o) || o.format !== 1 || !Array.isArray(o.decks)) return null;
    const seen = new Set();
    return o.decks.filter(d => valid(d) && !seen.has(d.id) && seen.add(d.id));
}

// Whether this page may fetch the deck itself; the phones may fetch every deck with a file.
export const direct = deck => deck.file !== undefined && HOSTS[new URL(deck.file).hostname];

// Where a deck of the catalogue comes from; the library keeps it with the deck imported.
export const source = deck => new URL(deck.file ?? deck.page).href;

// The deck of the catalogue an import is of: by the id kept with its job, or by the address it came
// from when it has none. Two decks may share the address of a page.
export const known = (decks, address, id) => decks.find(d => (id ? d.id === id : source(d) === address));

// The link to begin with when an imported deck may be offered for the catalogue, "" for one taken
// from a file. Null for a deck of the catalogue and for a list made here, which has no origin.
export function own(decks, origin) {
    if (!origin || known(decks, origin)) return null;
    return link(origin)?.href ?? "";
}

// The two filters of the list, {learn, from}: the language learned and that of the translation, each
// a code or ANY. They work together or one alone.
export const ANY = "";
export const NO_FILTER = { learn: ANY, from: ANY };
const fits = (d, { learn, from }) => (learn === ANY || d.learn === learn) && (from === ANY || d.from === from);

// The entries of the menu of a side, "learn" or "from", as [code, count]: any, then the languages by
// their names. Only those with decks under the other filter, so no choice leads to an empty list.
export function languages(decks, side, filter, name, compare) {
    const rest = decks.filter(d => fits(d, { ...filter, [side]: ANY })), counts = new Map();
    for (const d of rest) counts.set(d[side], (counts.get(d[side]) ?? 0) + 1);
    return [[ANY, rest.length], ...[...counts].sort(([a], [b]) => compare(name(a), name(b)))];
}

// The decks the filters let through, by the names of the language learned and then of the
// translation; those of one pair stay in the order of the catalogue.
export const listed = (decks, filter, name, compare) => decks.filter(d => fits(d, filter))
    .sort((a, b) => compare(name(a.learn), name(b.learn)) || compare(name(a.from), name(b.from)));

// The fields of a note type the catalogue names, as numbers by role; null for a type without them.
export function mapping(deck, fields) {
    if (!deck.fields) return null;
    const found = Object.entries(deck.fields).map(([role, name]) => [role, fields.indexOf(name)]).filter(([, i]) => i >= 0);
    const map = Object.fromEntries(found);
    return "word" in map && "meaning" in map ? map : null;
}

// Why a deck of the catalogue is gone for everyone, not for this device alone: "404", "410", or
// "sum" for a file other than the one checked. Null for any other failure: no answer, a refusal or
// a fault of the site says nothing of the link.
export function gone(error, status) {
    if (error === "changedDeck") return "sum";
    return error === "network" && (status === 404 || status === 410) ? String(status) : null;
}

// The answer chosen beforehand when a failed import of the deck is reported.
export const problemOf = (step, reason) => (reason ? "dead" : step === "download" ? "load" : "parse");

// The longest link and comment a message takes: with the lines around them it stays under the
// server's 4000 characters.
export const LONGEST = 1000;

// The messages to the developer. They are for him, so they stay in Russian in every interface.
export function flagText(deck, problem, comment) {
    return ["Каталог колод: проблема с колодой", "Колода: " + deck.id + ", " + deck.title,
        "Что не так: " + PROBLEMS[problem], "Ссылка: " + (deck.file ?? deck.page),
        comment.trim() && "\n" + comment.trim()].filter(Boolean).join("\n");
}

// A language as a person names it, on one line of the message.
export const languageText = typed => [...typed.replace(/\s+/g, " ").trim()].slice(0, 60).join("").trimEnd();

export function offerText({ link, learn, from, comment }) {
    return ["Каталог колод: предложена колода", "Ссылка: " + link, "Языки: " + learn + " → " + from,
        comment.trim() && "\n" + comment.trim()].filter(Boolean).join("\n");
}

export async function sha256(blob) {
    const sum = await crypto.subtle.digest("SHA-256", await blob.arrayBuffer());
    return Array.from(new Uint8Array(sum), b => b.toString(16).padStart(2, "0")).join("");
}

const WAIT = 10_000;
const LIST = "../dict/catalogue.json";

const copies = store => store?.open("reci").catch(() => null);
const copied = async (cache, url) => parse(await cache?.match(url).then(r => r?.text() ?? "", () => "") ?? "");

// The copy of an earlier visit, without asking the site.
export const kept = async ({ store = globalThis.caches, url = LIST } = {}) => await copied(await copies(store), url) ?? [];

// {decks, kept}: kept when the site gave no list this version can read and the copy of an earlier
// visit stands in. Null without either. The copy lives where the service worker keeps the
// dictionaries, and the request goes past that worker, which would answer with the copy first.
export async function load({ get = (url, init) => fetch(url, init), store = globalThis.caches, url = LIST } = {}) {
    const cache = await copies(store);
    try {
        const res = await get(url, { cache: "no-store", signal: timeout(WAIT) });
        const text = res.ok ? await res.text() : "";
        const decks = parse(text);
        if (decks) {
            await cache?.put(url, new Response(text)).catch(() => {});
            return { decks, kept: false };
        }
    } catch {
        // No network or no answer in time: the copy.
    }
    const decks = await copied(cache, url);
    return decks && { decks, kept: true };
}
