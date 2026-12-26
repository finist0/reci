// The page in the language of the interface: its lang, the description search engines show and
// the manifest an install takes its description from. The manifest that also takes shared decks
// is linked once the worker receiving them runs.

import { lang, t } from "./decks.js";

export const DESCRIPTION = "Сербские и русские слова с переводом на русский, сербский или английский";

let receives = false;

export const manifestFor = (language, shares) => `manifest${shares ? "-import" : ""}${language === "ru" ? "" : "-" + language}.webmanifest`;

export function showLanguage() {
    document.documentElement.lang = lang();
    const link = document.querySelector('link[rel="manifest"]');
    const href = manifestFor(lang(), receives);
    // Chrome fetches the manifest again whenever the link changes.
    if (link.getAttribute("href") !== href) link.setAttribute("href", href);
    document.querySelector('meta[name="description"]').content = t(DESCRIPTION);
}

export function receiveShares() {
    receives = true;
    showLanguage();
}
