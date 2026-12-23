// Speech through the browser's voices; the counterpart of data/Speaker.kt.

import { toLatin } from "./data.js";
import { current, locale, noVoice as noVoiceOfDeck, t } from "./decks.js";
import { pickVoice, spokenHeadword, tellsDeviceVoices } from "./voices.js";

const synth = window.speechSynthesis;
let voice = null;
let latinOnly = false;
// The language the voice was picked for: another deck speaks another language.
let voiceFor = null;

// Croatian and Bosnian voices read Serbian Latin text well enough. Any voice of the browser says
// the shipped decks; the language of an imported deck only one of the device (onDevice).
const candidates = { ru: [["ru", false]], en: [["en", false]], sr: [["sr", false], ["hr", true], ["bs", true]] };
const fallback = { ru: "ru-RU", en: "en-US", sr: "sr-RS" };

// A voice of the device for the language tag, which the text of an imported deck never leaves
// for a speech server: {voice, latin}, else null.
function onDevice(tag) {
    const voices = synth?.getVoices() ?? [];
    if (!tellsDeviceVoices(voices, navigator.userAgent)) return null;
    const picked = pickVoice(tag, voices.map(v => ({ v, name: v.name, lang: v.lang, local: v.localService === true })));
    return picked && { voice: picked.voice.v, latin: picked.latin };
}

function pick() {
    voice = null;
    latinOnly = false;
    voiceFor = current().target;
    if (!synth) return null;
    const list = candidates[voiceFor];
    if (!list) {
        const found = onDevice(voiceFor);
        if (found) ({ voice, latin: latinOnly } = found);
        return voice;
    }
    const voices = synth.getVoices();
    for (const [tag, latin] of list) {
        const v = voices.find(v => v.lang.toLowerCase().replace("_", "-").split("-")[0] === tag);
        if (v) {
            voice = v;
            latinOnly = latin;
            return v;
        }
    }
    return null;
}

const ready = () => (voiceFor === current().target && voice) || pick();

const listeners = new Set();
export const onVoices = f => listeners.add(f);

if (synth) {
    pick();
    synth.addEventListener?.("voiceschanged", () => {
        pick();
        listeners.forEach(f => f());
    });
}

// The language of the voice in use, in the user's language, or null when there is none.
export function voiceName() {
    const v = ready();
    if (!v) return null;
    try {
        return new Intl.DisplayNames([locale()], { type: "language" }).of(v.lang.replace("_", "-"));
    } catch {
        return v.lang;
    }
}

// What the settings say without a voice.
export const noVoice = () => (candidates[current().target] || tellsDeviceVoices(synth.getVoices(), navigator.userAgent) ? noVoiceOfDeck()
    : t("В этом браузере слова импортированных колод не произносятся"));

export const canSpeak = () => !!synth;

function utter(text, v, lang) {
    const u = new SpeechSynthesisUtterance(text);
    u.voice = v;
    u.lang = v?.lang ?? lang;
    synth.cancel();
    synth.speak(u);
}

// Must run inside a tap handler: iOS refuses speech that no gesture started.
export function speak(cyr) {
    if (!synth) return;
    const v = ready(), lang = fallback[current().target];
    if (v || lang) utter(latinOnly ? toLatin(cyr) : cyr, v, lang);
}

// The headword of an imported card, said in a voice of the device for the language of its deck:
// {voice, latin, text}, else null and no speaker.
export function importedVoice(w) {
    const text = spokenHeadword(w.cyr);
    const found = text && onDevice(w.learned);
    return found ? { ...found, text } : null;
}

export function sayImported(w) {
    const found = importedVoice(w);
    if (found) utter(found.latin ? toLatin(found.text) : found.text, found.voice);
}
