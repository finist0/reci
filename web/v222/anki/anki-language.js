import { fail } from "./anki-error.js";
import { importedSenses, aliases } from "./anki-text.js";
import { plainText } from "./anki-markup.js";

const distinctive = [["ur","ٹڈڑںے"],["fa","پچژگ"],["sr","ђћ"],["uk","їєґ"],["ru","ыэё"]];
const endings = {
    "und-sl": ["ški", "ška", "ško"],
    "und-nl": ["en", "lijk", "heid", "tje", "baar"],
    "und-sv": ["ning", "het", "ande", "igt"],
    fr: ["er", "oir", "eux", "euse", "ement", "ique"],
    it: ["are", "ere", "ire", "zione", "zioni", "ando", "endo"],
    es: ["ar", "er", "ir", "ción", "iendo", "ado"],
    pt: ["ar", "er", "ir", "ção", "ções", "ando", "ado"],
    de: ["ung", "ungen", "chen", "lich", "keit", "heit", "ieren"],
    en: ["ing", "ness", "less", "ful", "ly", "tion"],
    pl: ["ać", "ić", "ość", "owy"],
    tr: ["mak", "mek", "lar", "ler", "lık", "lik"],
};
const latin = [["de","ßäöü"],["es","ñ¿¡"],["pt","ãõ"],["fr","œèêë"],["it","ìò"],["pl","łśźżęą"],["tr","ğşı"],["bs hr sr","đčć"]];

// Close languages of one script that a short list mixes up: a few Serbian verbs read as
// Ukrainian more often than as Serbian. Each has the letters of the others that it lacks: a
// sample with them is not in that language. Serbian is written in both scripts.
const confusable = {
    cy: { ru: "ъіїєґђјљњћџ", uk: "ыэёъђјљњћџ", bg: "ыэёіїєґђјљњћџ", sr: "ыэёъьйщюяіїєґ" },
    la: { sr: "ąęłńśźżwy", hr: "ąęłńśźżwy", bs: "ąęłńśźżwy", pl: "čđšžv" },
};
// Russian writes a hard sign only before these vowels, Bulgarian mostly elsewhere.
const russianHardSign = /ъ(?=[еёюя])/g;
const foreign = (word, tag, lacks) => [...(tag === "ru" ? word.replace(russianHardSign, "") : word)].filter(c => lacks[tag].includes(c));
const named = (tag, labels) => labels.has(tag) || (aliases[tag] ?? "").split(" ").some(name => labels.has(name));

// Russian learning material often marks stress. Keep accents in other scripts.
const cyrillicStress = /([\u0400-\u052f])[\u0300\u0301]+/gu;
function words(text) {
    const normalized = text.normalize("NFC").toLowerCase().replaceAll("ς", "σ")
        .replaceAll("ѐ", "е").replaceAll("ѝ", "и").replace(cyrillicStress, "$1");
    return normalized.match(/\p{L}[\p{L}\p{M}]*/gu) ?? [];
}
// Trigrams use Unicode scalars. Sampling and stem prefixes use UTF-16 units.
function grams(tokens) {
    const counts = new Map();
    for (const token of tokens) {
        const chars = Array.from("^" + token + "$");
        for (let i = 2; i < chars.length; i++) {
            const g = chars.slice(i - 2, i + 1).join("");
            counts.set(g, (counts.get(g) ?? 0) + 1);
        }
    }
    return counts;
}

function scriptOf(text) {
    const rules = [["ko", /[\uac00-\ud7a3\u1100-\u11ff]/u], ["ja", /[\u3041-\u30ff]/u], ["zh", /[\u3400-\u9fff]/u], ["el", /[\u0370-\u03ff\u1f00-\u1fff]/u], ["he", /[\u05d0-\u05ea]/u], ["ar", /[\u0600-\u06ff]/u], ["hi", /[\u0900-\u097f]/u], ["th", /[\u0e01-\u0e5b]/u], ["ka", /[\u10d0-\u10ff]/u], ["hy", /[\u0531-\u0587]/u], ["cy", /[\u0400-\u04ff]/u], ["la", /[a-z\u00c0-\u024f]/u]];
    const histogram = new Map();
    let total = 0;
    for (const c of text) {
        if (!/\p{L}/u.test(c)) continue;
        total++;
        const hit = rules.find(([,re]) => re.test(c));
        if (hit) histogram.set(hit[0], (histogram.get(hit[0]) ?? 0) + 1);
    }
    const n = tag => histogram.get(tag) ?? 0;
    if (n("ja") && (n("ja") + n("zh")) * 4 >= total * 3) return "ja";
    if (n("cy") && n("la") && (n("cy") + n("la")) * 4 >= total * 3 &&
        n("cy") * 4 < total * 3 && n("la") * 4 < total * 3 && /[ђћ]/u.test(text)) return "sr";
    for (const [tag,count] of histogram) if (count * 4 >= total * 3) return tag;
    return "";
}

// Up to 200 evenly spaced distinct values with letters, their words and their script; null
// for fewer than three.
function sampled(values) {
    const unique = new Set();
    const count = Math.min(200, values.length);
    for (let i = 0; i < count; i++) {
        const value = values[Math.floor(i * values.length / count)].normalize("NFC").replace(/https?:\/\/\S+/giu, "");
        if (/\p{L}/u.test(value)) unique.add(value);
    }
    if (unique.size < 3) return null;
    const tokens = words([...unique].join(" ").slice(0, 16000));
    return { unique, tokens, script: scriptOf(tokens.join("")) };
}

function preferCourse(guess, values, hint, order, other) {
    if (guess.confidence !== "possible" || named(guess.tag, new Set(words(hint)))) return guess;
    const { tokens, script } = sampled(values), lacks = confusable[script] ?? {};
    if (!(guess.tag in lacks)) return guess;
    // One word speaks for the guess when its language has the letter. A letter that it lacks as
    // well may come with a loan word, as in "hobby", so only the second such word counts.
    const fits = c => {
        const strange = tokens.map(w => foreign(w, c, lacks)).filter(letters => letters.length);
        return strange.length < 2 && strange.every(letters => letters.every(l => lacks[guess.tag].includes(l)));
    };
    const tag = order.find(c => c in lacks && c !== other && fits(c));
    return tag ? { tag, confidence: "possible" } : guess;
}

// Evenly spaced cards of a pass whose length is known only at its end: every
// stride-th card, and the stride doubles whenever the sample fills up.
export class Sample {
    words = [];
    meanings = [];
    #seen = 0;
    #stride = 1;
    #title = null;
    #shared = true;
    get sharedTitle() { return this.#shared && this.#title ? this.#title : ""; }
    add(card) {
        this.#title ??= card.sections[0]?.name.split("::")[0] ?? "";
        const title = this.#title;
        this.#shared &&= card.sections.every(s => s.name === title || s.name.startsWith(title + "::"));
        if (this.#seen++ % this.#stride) return;
        this.words.push(card.word);
        // The notes of a dictionary entry are in the learned language.
        this.meanings.push(importedSenses(card.meaning).map(s => plainText(s.text)).join("\n"));
        if (this.words.length < 400) return;
        this.words = this.words.filter((_, i) => i % 2 === 0);
        this.meanings = this.meanings.filter((_, i) => i % 2 === 0);
        this.#stride *= 2;
    }
}

// What the word and meaning fields say about their languages: the field names,
// their text-to-speech languages and the lang attributes of the first 200
// notes of each note type.
export class Hints {
    #source; #mappings; #tags = new Map(); #seen = new Map();
    constructor(source, mappings) {
        this.#source = source;
        this.#mappings = mappings;
    }
    add(n) {
        const type = n.notetypeId, m = this.#mappings[type];
        if (!m) return;
        if (!this.#tags.has(type)) {
            const fields = this.#source.types[type].fields;
            this.#tags.set(type, [m.word, m.meaning].map(i => new Set([fields[i], this.#source.hints?.[type]?.[fields[i]] ?? ""])));
        }
        const seen = this.#seen.get(type) ?? 0;
        if (!this.#source.html || seen >= 200) return;
        this.#seen.set(type, seen + 1);
        [m.word, m.meaning].forEach((i, side) => {
            const lang = /<[a-z][^<>]*?\s(?:xml:)?lang\s*=\s*["']?([a-z]{2,8})\b/i.exec(n.fields[i] ?? "");
            if (lang) this.#tags.get(type)[side].add(lang[1]);
        });
    }
    #joined(side) { return [...this.#tags.values()].map(tags => [...tags[side]].join(" ")).join(" "); }
    get learned() { return this.#joined(0); }
    get translation() { return this.#joined(1); }
}

export class AnkiLanguages {
    constructor(profiles) {
        this.profiles = new Map();
        this.weights = new Map();
        this.stems = new Map();
        for (const [tag,text] of Object.entries(profiles)) {
            const tokens = words(text), counts = grams(tokens);
            // Cyrillic stems would give Serbian a bonus unavailable to its neighbours.
            if (["bs","hr","sr"].includes(tag)) for (const token of tokens) {
                if (token.length < 4 || !/^[a-z\u00c0-\u024f]+$/u.test(token)) continue;
                const stem = token.slice(0, 4), owners = this.stems.get(stem) ?? new Set();
                this.stems.set(stem, owners.add(tag));
            }
            this.profiles.set(tag, {tokens:new Set(tokens),counts});
            for (const g of counts.keys()) this.weights.set(g, (this.weights.get(g) ?? 0) + 1);
        }
        for (const [g,n] of this.weights) this.weights.set(g, Math.floor(100 / n));
    }
    // The preview already reflects skipped notes and the user's field mapping.
    // Supplying a different mapping can therefore swap the two suggestions.
    // course is the pair learned now, [learned, translation]: within a confusable group a
    // "possible" guess gives way to its language of the same role, else to the other one, but
    // never to the language of the other column or one the letters rule out. A guess that a
    // field or the deck names stays: many right guesses are only "possible".
    pair(sample, { learnedHint = "", translationHint = "", course = [] } = {}) {
        const word = this.guess(sample.words, learnedHint, sample.sharedTitle), meaning = this.guess(sample.meanings, translationHint);
        const learned = preferCourse(word, sample.words, learnedHint + " " + sample.sharedTitle, course, meaning.tag);
        return { learned, translation: preferCourse(meaning, sample.meanings, translationHint, [...course].reverse(), learned.tag) };
    }
    guess(values, hint = "", title = "") {
        const sample = sampled(values);
        if (!sample) return { tag: null, confidence: "unknown" };
        const { unique, tokens, script } = sample, counts = grams(tokens);
        if (!counts.size) return { tag: null, confidence: "unknown" };

        const labels = new Set(words(hint)), textWords = tokens.join("");
        const direct = tag => ({ tag, confidence: tag === "zh" || unique.size < 5 ? "possible" : "likely" });
        if ((textWords.includes("і") && /[ыэ]/u.test(textWords)) || /[ѓќѕўәқңөұүһғĉĝĥĵŝŭ]/u.test(textWords)) return { tag: null, confidence: "unknown" };
        if (script === "zh" && ["ja","japanese","日本語","японский"].some(h => labels.has(h))) return { tag: "ja", confidence: "possible" };
        for (const [tag, chars] of distinctive) {
            const arabic = tag === "ur" || tag === "fa";
            if (script !== (arabic ? "ar" : "cy")) continue;
            const hits = tokens.filter(w => [...chars].some(c => w.includes(c))).length;
            if (hits >= (arabic ? 1 : 2)) return direct(tag);
        }
        if (!script) return { tag: null, confidence: "unknown" };
        if (script !== "la" && script !== "cy") return direct(script);
        const candidates = script === "cy" ? ["ru","bg","sr","uk","und-be","und-mk"] : ["en","de","fr","it","es","pt","tr","pl","bs","hr","sr","und-nl","und-sv","und-sl","und-cs","und-sk","und-eo"];
        // Compare integer evidence in hundredths. Inverse document frequency gives
        // a distinctive trigram more weight than one shared across Latin languages.
        const ranks = candidates.map(tag => {
            const p = this.profiles.get(tag);
            if (!p) fail("invalidMapping");
            let weighted = 0, evidence = 0;
            for (const [g,n] of counts) {
                const w = n * (this.weights.get(g) ?? 100);
                evidence += w;
                if (p.counts.has(g)) weighted += w;
            }
            const bonus = latin.some(([tags,chars]) => tags.split(" ").includes(tag) && [...chars].some(c => textWords.includes(c))) ? 16 : 0;
            const matches = tokens.filter(t => p.tokens.has(t)).length;
            const morphology = tokens.filter(t => (endings[tag] ?? []).some(e => t.endsWith(e))).length;
            const distinctiveRoots = tokens.filter(t => {
                const owners = this.stems.get(t.slice(0, 4));
                return owners?.size === 1 && owners.has(tag);
            }).length;
            const hinted = named(tag, labels);
            const score = Math.floor(180 * distinctiveRoots / tokens.length) + Math.floor(90 * morphology / tokens.length)
                + Math.floor(100 * weighted / evidence) + Math.floor(180 * matches / tokens.length) + bonus;
            return {tag, score, matches, hinted};
        }).sort((a,b) => b.score - a.score);
        const [best,next] = ranks, margin = best.score - next.score;
        // Field metadata can corroborate the text leader. Shared vocabulary alone
        // needs both a clear lead and broad lexical coverage for high confidence.
        const regional = ["bs","hr","sr"].includes(best.tag);
        const sr = ranks.find(r => r.tag === "sr");
        if (regional && margin < 12 && script === "la" && unique.size >= 5 && sr.matches >= 2 && best.score - sr.score < 12 &&
            ranks.filter(r => best.score - r.score < 18).every(r => ["sr","bs","hr"].includes(r.tag)) &&
            words(title.split("::")[0]).some(w => aliases.sr.split(" ").includes(w))) return {tag:"sr",confidence:"possible"};
        // A deck title that names one language outweighs a close language we do not
        // support: a list of German infinitives reads almost as well as Dutch.
        const titleWords = words(title.split("::")[0]);
        const titled = ranks.filter(r => (aliases[r.tag] ?? "").split(" ").some(name => titleWords.includes(name)));
        if (titled.length === 1 && titled[0].score >= 15 && best.score - titled[0].score < 18 &&
            ranks.some(r => r.tag.startsWith("und-") && best.score - r.score < 18) &&
            ranks.filter(r => best.score - r.score < 18).every(r => r.tag === titled[0].tag || r.tag.startsWith("und-"))) return {tag:titled[0].tag,confidence:"possible"};
        const minimum = regional ? 12 : best.hinted ? 2 : 4;
        if (ranks.some(r => r.tag.startsWith("und-") && best.score - r.score < 18) || best.score < 15 || margin < minimum ||
            (unique.size < 5 && regional)) return { tag: null, confidence: "unknown" };
        const likely = unique.size >= 5 && margin >= 60 && best.matches * 3 >= tokens.length * 2;
        return { tag: best.tag, confidence: likely ? "likely" : "possible" };
    }
}
