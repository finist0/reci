// The palettes, Авто and the winter themes: ui/Theme.kt. Colours are "#RRGGBB".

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

const channels = c => [1, 3, 5].map(i => parseInt(c.slice(i, i + 2), 16));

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

// The winter theme a browser that never picked one gets in winter: Еловая ветка.
export const WINTER_DEFAULT = "winter-fir";

// "auto" follows the system between Липа and Шума, anything else, a mode of a later version too,
// the palette of theme. So does "custom", Своя тема of the versions up to 2.14: its colours are
// no longer read, and theme holds the palette nearest to them. Without a mode, from a version
// before them, Липа, the default then, stands for Авто, and so does a browser that never picked
// a theme; in the season of snow both get the fir branch instead.
export function themeMode(prefs) {
    if (prefs.themeMode != null) return prefs.themeMode;
    if (prefs.theme !== 2) return "palette";
    return season() ? WINTER_DEFAULT : "auto";
}

// The palette on screen.
export function currentPalette(prefs, systemDark) {
    if (winterTheme(prefs)) return winterPalette;
    if (themeMode(prefs) === "auto") return palettes[systemDark ? 7 : 2];
    return palettes[prefs.theme] ?? palettes[2];
}

// WCAG 2 relative luminance.
function luminance(c) {
    const [r, g, b] = channels(c).map(v => v / 255).map(v => (v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4));
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

// What is filled with the colour of the theme and has a label on it: a button, a chip that is on, a
// tick. The label reads at 4.5:1. It is dark on the pale accents of the dark palettes and white
// elsewhere, on the link shade where the accent is too light. On the green of Know, and on the grey of an
// article to read later, it is dark in every dark theme.
function filled(palette, link) {
    const [, bg, , accent, , , dark] = palette;
    const winter = palette === winterPalette;
    return {
        button: winter ? "#2879AF" : dark || 1.05 / (luminance(accent) + 0.05) >= 4.5 ? accent : link,
        "button-label": dark && !winter ? bg : "#FFFFFF",
        "mark-label": dark ? bg : "#FFFFFF",
    };
}

// The edge of a chosen cell of the letter snake: its fill, taken three fifths of the way to the
// colour of words, so darker than the fill in a light theme and lighter in a dark one.
function edge(fill, word) {
    const [a, b] = [channels(fill), channels(word)];
    return "#" + a.map((v, i) => Math.round((2 * v + 3 * b[i]) / 5).toString(16).padStart(2, "0")).join("").toUpperCase();
}

// The CSS colours of a palette.
export function colors(palette) {
    const [, bg, card, accent, word, hl, dark, link = accent] = palette;
    const { faint, divider } = base(dark);
    const panel = palette === winterPalette ? { panel: "#142B44" } : {};
    const fills = filled(palette, link), green = known(accent, dark);
    return {
        bg, card, accent, word, hl, link, known: green, ...base(dark), ...panel, ...fills,
        "button-edge": edge(fills.button, word), "known-edge": edge(green, word),
        // The edge of the tip of a tour: the divider of a dark theme is lost on the dimmed screen.
        "tour-edge": dark ? faint : divider,
    };
}
