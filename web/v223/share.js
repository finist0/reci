// Where a friend gets the app, for "Поделиться приложением" (data/ShareApp.kt): the tiles in the
// order of their grid, row by row, and the QR code of a link. tests/share-app.json holds the same
// links, which the Android and iPhone apps keep too.

import { t, shareText as deckText } from "./decks.js";
import qrcodegen from "./qrcodegen.js";

// Production, which anyone can open: a link to the testing track would not work for a friend.
export const PLAY = "https://play.google.com/store/apps/details?id=org.kostja.reci";
export const APP_STORE = "https://apps.apple.com/app/id6831608708";
// Each GitHub release carries the APK under this name, so the link always gets the latest one.
export const APK = "https://github.com/finist0/reci/releases/latest/download/reci-release.apk";
export const WEB = "https://finist0.github.io/reci/web/";

// about: what the link opens, under its QR code. Plain icons, not the stores' logos.
export const targets = () => [
    { id: "play", icon: "phone_android", title: "Google Play", summary: "Android", about: t("Страница приложения в Google Play, для Android"), url: PLAY },
    { id: "appstore", icon: "phone_iphone", title: "App Store", summary: t("iPhone и iPad"), about: t("Страница приложения в App Store, для iPhone и iPad"), url: APP_STORE },
    { id: "apk", icon: "download", title: t("APK-файл"), summary: t("Android без Google Play"), about: t("Файл для установки на Android без Google Play"), url: APK },
    { id: "web", icon: "language", title: t("Веб-версия"), summary: t("В браузере"), about: t("Приложение в браузере, на телефоне или компьютере"), url: WEB },
];

export const target = id => targets().find(x => x.id === id) ?? null;

// The text with all the links, for the share icon over the tiles.
export const shareText = () => deckText() + `\nAndroid: ${PLAY}\niPhone: ${APP_STORE}\n` + t("Компьютер:") + ` ${WEB}`;

// The white modules around the code that the standard asks for.
export const QUIET = 4;

// The modules of the QR code of the text, row by row, true for dark, without the quiet zone:
// error correction level M, as on Android and the iPhone, not raised where the version would
// allow more. `mask`: the mask to use, by default the one the standard's penalty picks.
export function qrMatrix(text, mask = -1) {
    const Q = qrcodegen.QrCode;
    const code = Q.encodeSegments(qrcodegen.QrSegment.makeSegments(text), Q.Ecc.MEDIUM, 1, 40, mask, false);
    const rows = [];
    for (let y = 0; y < code.size; y++) {
        const row = [];
        for (let x = 0; x < code.size; x++) row.push(code.getModule(x, y));
        rows.push(row);
    }
    return { version: code.version, mask: code.mask, rows };
}

// The code as an SVG: black modules on white with the quiet zone around, in a dark theme too, as
// scanners need; crisp edges, no smoothing between the modules. `label` is what a screen reader
// says.
export function qrSvg(text, label) {
    const { rows } = qrMatrix(text);
    const n = rows.length + 2 * QUIET;
    let d = "";
    rows.forEach((row, y) => row.forEach((dark, x) => {
        if (dark) d += `M${x + QUIET} ${y + QUIET}h1v1h-1z`;
    }));
    return `<svg class="qr-code" viewBox="0 0 ${n} ${n}" role="img" aria-label="${label.replace(/[&<>"]/g, c => `&#${c.charCodeAt(0)};`)}" shape-rendering="crispEdges">` +
        `<rect width="${n}" height="${n}" fill="#fff"/><path d="${d}" fill="#000"/></svg>`;
}
