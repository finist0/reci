// The voice for the words of an imported deck (tests/speech-voices.json), apart from
// speech.js so that node tests can load it: the counterpart of data/Voices.kt.

import { primaryAliases } from "./import-review.js";

const aliases = new Map([...primaryAliases, ["no", "nb"]]);
const cantonese = new Set(["HK", "MO"]);
// Croatian and Bosnian voices read Serbian in Latin letters.
const fallbacks = { sr: ["hr", "bs"] };
// The region of a deck that names none, for the languages whose voices come in several accents.
const regions = { bn: "BD", de: "DE", en: "US", es: "ES", fr: "FR", nl: "NL", pt: "BR" };

function parse(tag, wanted) {
    const [first, ...rest] = tag.replace(/_/g, "-").split("-");
    let lang = aliases.get(first.toLowerCase()) ?? first.toLowerCase();
    let script = rest.find(p => /^[a-z]{4}$/i.test(p));
    script &&= script[0].toUpperCase() + script.slice(1).toLowerCase();
    let region = rest.find(p => /^(?:[a-z]{2}|\d{3})$/i.test(p))?.toUpperCase();
    // The Chinese of Hong Kong and Macau, and their voices, are Cantonese.
    if (lang === "zh" && cantonese.has(region)) lang = "yue";
    // Chinese voices name a region, which tells their script; a deck of Chinese alone is simplified.
    if (lang === "zh") {
        script ??= region ? (region === "TW" ? "Hant" : "Hans") : wanted ? "Hans" : undefined;
        if (wanted) region ??= script === "Hant" ? "TW" : "CN";
    }
    if (wanted) region ??= regions[lang];
    return { lang, script, region };
}

// Whether the browser tells the voices of the device from those of a server. Browsers on Android do
// not: they speak in whichever voice the engine has for the language, and Chromium calls each of
// them local. A page asked for as the desktop site hides Android in the user agent, but Chromium
// there still writes "de_DE", where other systems have "de-DE", and Firefox names its engine.
export const tellsDeviceVoices = (voices, ua) => !/Android/.test(ua) &&
    !voices.some(v => v.lang.includes("_") || v.voiceURI.startsWith("moz-tts:android:"));

// voices: [{name, lang, local}]. The voice picked and whether it reads Latin only, else null.
export function pickVoice(tag, voices) {
    const want = parse(tag, true);
    if (!/^(?:[a-z]{2,3}|[a-z]{5,8})$/.test(want.lang) || want.lang === "und") return null;
    const local = voices.filter(v => v.local).map(v => ({ voice: v, tag: parse(v.lang, false) }));
    for (const [i, lang] of [want.lang, ...(fallbacks[want.lang] ?? [])].entries()) {
        let best = null, score = -1;
        for (const c of local) {
            if (c.tag.lang !== lang) continue;
            const s = (want.script && c.tag.script === want.script ? 2 : 0) + (want.region && c.tag.region === want.region ? 1 : 0);
            if (s > score) [best, score] = [c.voice, s];
        }
        if (best) return { voice: best, latin: i > 0 };
    }
    return null;
}

// What is said of the headword of an imported card: up to the sense mark, without the
// other control characters and the target of a link they mark, a leftover tag as a space.
export const spokenHeadword = text => text.split("\u0001")[0].replace(/\u0006[^\u001f]*\u001f|[\u0000-\u0008\u000e-\u001f\u007f]/g, "")
    .replace(/<[^>]*>/g, " ").replace(/\s+/g, " ").trim();
