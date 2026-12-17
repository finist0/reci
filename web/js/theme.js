// The palettes, Авто and Своя тема: ui/Theme.kt and ui/CustomTheme.kt. Colours are "#RRGGBB".

import { current as season } from "./season.js";

// name, bg, card, accent, word, highlight, dark, link: the palettes of ui/Theme.kt.
export const palettes = [
    ["Кајмак", "#F5EFE6", "#FFFCF7", "#C2502D", "#2B2D42", "#F6DDD2", false, "#A54426"],
    ["Дунав", "#EAF1F2", "#FFFFFF", "#1F7A8C", "#103B52", "#D3E9EE", false, "#1B6B7B"],
    ["Липа", "#EEF2E6", "#FFFFFB", "#4F7F34", "#263D1A", "#DCE9CF", false, "#446D2D"],
    ["Шљива", "#F3EDF2", "#FFFCFE", "#8A3D6E", "#3E1834", "#EFDCE9", false],
    ["Сунцокрет", "#FAF4E3", "#FFFDF6", "#B87A00", "#4A3400", "#F6E6B8", false, "#8A5C00"],
    ["Ноћ", "#14161B", "#1D2027", "#D48F4E", "#F3E7D9", "#3A2C20", true],
    ["Мастило", "#0E1626", "#172238", "#66AAC9", "#E2EEF7", "#1E3A4D", true],
    ["Шума", "#111612", "#1A211B", "#7EAF63", "#E6F0E0", "#26382A", true],
];

export const winterThemes = {
    "winter-snow": "Снегопад",
    "winter-flurries": "Крупные снежинки",
    "winter-fir": "Еловая ветка",
    "winter-frost": "Замёрзшее стекло",
    "winter-drifts": "Сугробы",
    "winter-aurora": "Северное сияние",
};
const winterPalette = ["Зимняя ночь", "#061122", "#0D233B", "#80C8F8", "#F0F7FF", "#1E3A53", true];

export function winterTheme(prefs) {
    const mode = themeMode(prefs);
    return Object.hasOwn(winterThemes, mode) ? mode : null;
}

// The theme as the statistics count it: the palettes 0..7 by their number, each winter theme as
// 8 plus its place in the list (tests/winter-themes.json, statBase).
export const statTheme = prefs => {
    const mode = winterTheme(prefs);
    return mode ? 8 + Object.keys(winterThemes).indexOf(mode) : prefs.theme;
};

// Where the picture of each winter theme is busiest on the right, in percent from the top: the
// vertical object-position of the preview of the glass frosting in the settings, where the small
// card sits at the right, so there is detail under it to blur.
export const winterGlassFocus = { "winter-snow": 0, "winter-flurries": 0, "winter-fir": 0, "winter-frost": 0, "winter-drifts": 100, "winter-aurora": 8 };

export const winterArtwork = mode => `../app/app/src/main/assets/winter/${mode}.webp`;

// The tile of a theme in the settings shows a corner of its picture, share of its width, in the
// proportions of the tile: the right top one, where the themes draw their subject, or the right
// bottom one for the themes of bottom, whose subject lies at the foot of the screen. The whole
// screen shrunk to a tile shows nothing.
export const winterTile = { share: 0.5, bottom: ["winter-drifts"] };

// The colours Своя тема offers on each base, the same as ui/CustomTheme.kt.
const lightSurfaces = ["#F5EFE6", "#FFFCF7", "#EAF1F2", "#FFFFFF", "#EEF2E6", "#FFFFFB", "#F3EDF2", "#FFFCFE", "#FAF4E3", "#FFFDF6",
    "#F2F2EF", "#E9EEF6", "#F7ECEB", "#EFEAF6", "#E6F2EC", "#F4EEDD", "#FCF3EA", "#EBEBE4", "#F0F5F9", "#FAF0F4"];

export const swatches = {
    light: {
        bg: lightSurfaces,
        card: lightSurfaces,
        accent: ["#C2502D", "#1F7A8C", "#4F7F34", "#8A3D6E", "#B87A00", "#B23A3A", "#C8611E", "#7A7A1F", "#2E8A4E", "#0E7C7B",
            "#0A72A0", "#2F5DA8", "#4B4FB5", "#7445A8", "#A63D8C", "#C23A6E", "#8C5A2B", "#4E6378", "#555A63", "#D99A1E"],
        word: ["#2B2D42", "#103B52", "#263D1A", "#3E1834", "#4A3400", "#1E1F24", "#3A2A1E", "#1F3A5F", "#4A1C1C", "#2E2A4F",
            "#0F3D3A", "#3B3B3B", "#5A2D0C", "#2D4A2B", "#45304A", "#5C4033", "#5C6B7A", "#7B6F63", "#6E5A8A", "#8A6A3C"],
    },
    // Near black, only hue sets colours apart: graphite, navy, forest, black, wine, brown, teal,
    // purple, olive and blue, each card a lighter shade of the background of the same place.
    dark: {
        bg: ["#14161B", "#0E1626", "#111612", "#000000", "#2E0F1A", "#2A1A0F", "#0B2529", "#21123A", "#24260F", "#0B2245"],
        card: ["#1D2027", "#172238", "#1A211B", "#2C2C2C", "#3D1824", "#362417", "#123236", "#2C1D45", "#30331A", "#14305A"],
        accent: ["#D48F4E", "#66AAC9", "#7EAF63", "#DF7262", "#C89B22", "#CDBB4F", "#51B296", "#719BE0", "#9082DF", "#B780D8",
            "#D880B6", "#98A2B1"],
        word: ["#F3E7D9", "#E2EEF7", "#E6F0E0", "#FFFFFF", "#FFE4A8", "#FFD3C7", "#E3D4FF", "#C4EEE2", "#F7C9DA", "#A9B4C2", "#8E96A3"],
    },
};

// The swatches the editor offers for each colour of c: those of its base, and first the colour
// of kept, the theme applied before, that is not among them, one picked from an older set of
// swatches, so that it shows picked and can be picked back.
export function offers(c, kept) {
    const sw = swatches[c.dark ? "dark" : "light"];
    const old = kept?.dark === c.dark ? kept : null;
    return Object.fromEntries(["bg", "card", "accent", "word"].map(role =>
        [role, !old || sw[role].includes(old[role]) ? sw[role] : [old[role], ...sw[role]]]));
}

const channels = c => [1, 3, 5].map(i => parseInt(c.slice(i, i + 2), 16));

// Rounded half up on every platform, so the three apps derive the same colours.
export function mix(a, b, t) {
    const y = channels(b);
    return "#" + channels(a).map((x, i) => Math.floor(x + (y[i] - x) * t + 0.5).toString(16).padStart(2, "0")).join("").toUpperCase();
}

// WCAG 2 relative luminance and contrast ratio.
export function luminance(c) {
    const [r, g, b] = channels(c).map(v => v / 255).map(v => (v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4));
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

export function contrast(a, b) {
    const [x, y] = [luminance(a), luminance(b)].sort((p, q) => q - p);
    return (x + 0.05) / (y + 0.05);
}

// What a palette takes from its base alone.
const base = dark => ({
    text: dark ? "#F1EFEC" : "#1E1F24",
    secondary: dark ? "#A3A7AF" : "#6E6A64",
    faint: dark ? "#6F737B" : "#A8A29A",
    divider: dark ? "#2B2E35" : "#EAE3D8",
    panel: dark ? "#262A32" : "#F3EDE3",
    title: dark ? "#E5574A" : "#B8322A",
});

// The Know mark is always green: the accent where it is green itself, the Lipa green elsewhere.
function known(accent, dark) {
    const [r, g, b] = channels(accent);
    if (g > r && g > b) return accent;
    return dark ? "#5B9440" : "#4F7F34";
}

// Своя тема, {dark, bg, card, accent, word}, as a palette. The link goes toward black, or white
// on a dark base, as the light palettes darken theirs by hand, until it reads at 4.5:1 on every
// background it may sit on.
export function customPalette(c) {
    const hl = mix(c.card, c.accent, c.dark ? 0.15 : 0.2);
    const backs = [c.bg, c.card, base(c.dark).panel, hl];
    const steps = Array.from({ length: 21 }, (_, i) => mix(c.accent, c.dark ? "#FFFFFF" : "#000000", i / 20));
    const link = steps.find(l => backs.every(b => contrast(l, b) >= 4.5)) ?? steps[20];
    return ["Своя", c.bg, c.card, c.accent, c.word, hl, c.dark, link];
}

// What the editor warns about: "word" reads poorly on the card, "accent" hardly shows on it.
// The text colours of the base read on every surface swatch.
export const warnings = c => [contrast(c.word, c.card) < 4.5 && "word", contrast(c.accent, c.card) < 3 && "accent"].filter(Boolean);

// The palette of the same base closest in its four colours: the one stored as the theme for the
// versions without Своя.
export function nearest(c) {
    const distance = (a, b) => channels(a).reduce((s, x, i) => s + (x - channels(b)[i]) ** 2, 0);
    let best = -1, min = Infinity;
    palettes.forEach(([, bg, card, accent, word, , dark], i) => {
        if (dark !== c.dark) return;
        const d = distance(c.bg, bg) + distance(c.card, card) + distance(c.accent, accent) + distance(c.word, word);
        if (d < min) [best, min] = [i, d];
    });
    return best;
}

const HEX = /^#[0-9A-Fa-f]{6}$/;

// Своя тема as last applied; null until then, or with a colour missing or broken.
export function storedCustom(prefs) {
    const c = { dark: prefs.customDark, bg: prefs.customBg, card: prefs.customCard, accent: prefs.customAccent, word: prefs.customWord };
    return [c.bg, c.card, c.accent, c.word].every(h => HEX.test(h)) ? c : null;
}

// Opening the editor on a palette starts from its colours: each one is among the swatches.
export const customOf = ([, bg, card, accent, word, , dark]) => ({ dark, bg, card, accent, word });

// The winter theme a browser that never picked one gets in winter: Еловая ветка.
export const WINTER_DEFAULT = "winter-fir";

// "auto" follows the system between Липа and Шума, "custom" is Своя тема, anything else, a mode
// of a later version too, the palette of theme. Without a mode, from a version before them,
// Липа, the default then, stands for Авто, and so does a browser that never picked a theme; in
// the season of snow (with «Сезонное оформление» on) both get the fir branch instead.
export function themeMode(prefs) {
    if (prefs.themeMode != null) return prefs.themeMode;
    if (prefs.theme !== 2) return "palette";
    return season(prefs.seasonal) ? WINTER_DEFAULT : "auto";
}

// The palette on screen; with the colours of Своя broken the palette stored for older versions
// stands in.
export function currentPalette(prefs, systemDark) {
    if (winterTheme(prefs)) return winterPalette;
    const picked = palettes[prefs.theme] ?? palettes[2];
    switch (themeMode(prefs)) {
        case "auto": return palettes[systemDark ? 7 : 2];
        case "custom": return storedCustom(prefs) ? customPalette(storedCustom(prefs)) : picked;
        default: return picked;
    }
}

// The CSS colours of a palette.
export function colors(palette) {
    const [, bg, card, accent, word, hl, dark, link = accent] = palette;
    const button = palette === winterPalette ? "#2879AF" : accent;
    const panel = palette === winterPalette ? { panel: "#142B44" } : {};
    return { bg, card, accent, button, word, hl, link, known: known(accent, dark), ...base(dark), ...panel };
}
