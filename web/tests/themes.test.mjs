// Авто and Своя тема by tests/themes.json, which ThemeTest.kt and ReciCore's ThemeTests run too,
// and how the choice travels to the versions before it.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/themes.json"), "utf-8"));
const winter = JSON.parse(readFileSync(resolve(WEB, "../tests/winter-themes.json"), "utf-8"));

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
// A summer day (js/season.js): in the season of snow a browser that never picked a theme gets a
// winter one, and the tests that ask for the default would follow the day they run on.
const SUMMER = "2026-07-01";
globalThis.reciToday = SUMMER;

const S = await import("../js/store.js");
const Th = await import("../js/theme.js");

const file = prefs => ({ app: "reci", format: 1, prefs, progress: {} });
const shown = dark => Th.currentPalette(S.prefs, dark);

test("the swatches are the shared ones", () => {
    assert.deepEqual(Th.swatches, fixture.swatches);
});

// The editor starts from the palette on screen.
test("every palette is among the swatches of its base", () => {
    for (const p of Th.palettes) {
        const sw = Th.swatches[p[6] ? "dark" : "light"];
        const c = Th.customOf(p);
        assert.ok(sw.bg.includes(c.bg) && sw.card.includes(c.card) && sw.accent.includes(c.accent) && sw.word.includes(c.word), p[0]);
    }
});

// A swatch twice would be two circles picked at once.
test("no swatch repeats", () => {
    for (const sw of Object.values(Th.swatches)) for (const colors of Object.values(sw)) assert.equal(new Set(colors).size, colors.length, colors);
});

// A dark card stands out of the background in the same place of its row.
test("a dark card is lighter than its background", () => {
    const { bg, card } = Th.swatches.dark;
    assert.equal(bg.length, card.length);
    bg.forEach((b, i) => assert.ok(Th.luminance(card[i]) > Th.luminance(b), card[i]));
});

test("the editor offers the colours applied before", () => {
    for (const o of fixture.offers) {
        const sw = Th.swatches[o.dark ? "dark" : "light"];
        const want = Object.fromEntries(Object.entries(sw).map(([role, colors]) => [role, [...(o.extra[role] ? [o.extra[role]] : []), ...colors]]));
        assert.deepEqual(Th.offers(Th.customOf(Th.palettes[o.dark ? 7 : 2]), o.kept), want, o.why);
    }
});

test("derived colours are the shared ones", () => {
    for (const o of fixture.custom) {
        const c = { dark: o.dark, bg: o.bg, card: o.card, accent: o.accent, word: o.word };
        const p = Th.customPalette(c);
        assert.equal(p[5], o.highlight, JSON.stringify(o));
        assert.equal(p[7], o.link, JSON.stringify(o));
        assert.equal(Th.nearest(c), o.nearest, JSON.stringify(o));
        assert.deepEqual(Th.warnings(c), o.warnings, JSON.stringify(o));
    }
});

// The link at 4.5:1 on all its backgrounds, as palettes.test.mjs asks of the palettes, the text
// at 4.5:1 and a speaker icon at 3:1, whatever swatches are picked.
test("every choice of swatches reads", () => {
    for (const [base, sw] of Object.entries(Th.swatches)) {
        const dark = base === "dark";
        for (const bg of sw.bg) for (const card of sw.card) for (const accent of sw.accent) {
            const v = Th.colors(Th.customPalette({ dark, bg, card, accent, word: sw.word[0] }));
            for (const back of [v.bg, v.card, v.panel, v.hl]) {
                const name = `${bg} ${card} ${accent} on ${back}`;
                assert.ok(Th.contrast(v.link, back) >= 4.5, name);
                assert.ok(Th.contrast(v.text, back) >= 4.5, name);
                assert.ok(Th.contrast(v.secondary, back) >= 3, name);
            }
        }
    }
});

test("winter accents read on the card and white labels on buttons", () => {
    const v = Th.colors(Th.currentPalette({ themeMode: "winter-snow" }, false));
    assert.ok(Th.contrast(v.accent, v.card) >= 4.5);
    assert.ok(Th.contrast("#FFFFFF", v.button) >= 4.5);
    for (const p of Th.palettes) assert.equal(Th.colors(p).button, p[3]);
});

// The faint text (a mark that is off, a hint) on the dark card of the winter themes.
test("winter faint text reads on the card", () => {
    const v = Th.colors(Th.currentPalette({ themeMode: "winter-snow" }, false));
    assert.ok(Th.contrast(v.faint, v.card) >= 3);
});

// The panel of "Полезно знать", the tables and the examples is blue in winter, not the grey of the dark base.
test("winter panels are blue and their text reads", () => {
    const v = Th.colors(Th.currentPalette({ themeMode: "winter-snow" }, false));
    assert.notEqual(v.panel, Th.colors(Th.palettes[7]).panel);
    for (const fg of [v.text, v.link]) assert.ok(Th.contrast(fg, v.panel) >= 4.5, fg);
    assert.ok(Th.contrast(v.secondary, v.panel) >= 3);
});

test("the winter themes are the shared ones", () => {
    assert.deepEqual(Object.keys(Th.winterThemes), winter.modes);
    assert.deepEqual(Object.values(Th.winterThemes), winter.titles);
    const p = winter.palette;
    const v = Th.colors(Th.currentPalette({ themeMode: "winter-snow" }, false));
    assert.equal(Th.currentPalette({ themeMode: "winter-snow" }, false)[0], p.name);
    assert.deepEqual([v.bg, v.card, v.accent, v.word, v.hl, v.button], [p.bg, p.card, p.accent, p.word, p.highlight, p.button]);
    assert.equal(p.dark, true);
    for (const mode of winter.modes) assert.equal(Th.winterArtwork(mode).replace(/^.*assets\//, ""), winter.artwork.replace("<mode>", mode));
    assert.deepEqual(Th.winterTile, winter.tile);
    assert.deepEqual(winter.modes.map(mode => Th.winterGlassFocus[mode]), winter.glassFocus);
});

test("a winter mode travels with a progress file and an unknown one is Мастило", () => {
    for (const mode of winter.modes) {
        S.setPrefs({ theme: winter.fallback, themeMode: mode });
        const saved = JSON.parse(JSON.stringify(S.exportData()));
        S.setPrefs({ theme: 2, themeMode: "auto" });
        S.importData(saved);
        assert.equal(Th.themeMode(S.prefs), mode);
        assert.equal(Th.winterTheme(S.prefs), mode);
        assert.equal(S.prefs.theme, winter.fallback);
        assert.equal(shown(false)[0], winter.palette.name);
        assert.equal(shown(true)[0], winter.palette.name);
    }
    // A file of a later version names a mode this one does not know.
    S.importData(file({ theme: winter.fallback, themeMode: "winter-future" }));
    assert.equal(Th.winterTheme(S.prefs), null);
    assert.equal(shown(false), Th.palettes[winter.fallback]);
    assert.equal(shown(true), Th.palettes[winter.fallback]);
});

// In the season of snow a browser that never picked a theme gets the fir branch; a theme picked
// is kept, and with the snow gone it follows the system again.
test("a browser that never picked gets the fir branch in winter", t => {
    t.after(() => {
        globalThis.reciToday = SUMMER;
        S.setPrefs({ theme: 2, themeMode: "auto" });
    });
    S.setPrefs({ theme: 2, themeMode: null });
    globalThis.reciToday = "2026-12-20";
    assert.equal(Th.themeMode(S.prefs), Th.WINTER_DEFAULT);
    assert.equal(Th.WINTER_DEFAULT, "winter-fir");
    assert.equal(Th.winterTheme(S.prefs), "winter-fir");
    assert.equal(shown(false)[0], winter.palette.name);
    assert.equal(Th.statTheme(S.prefs), winter.statBase + winter.modes.indexOf("winter-fir"));
    // The switch of the seasonal look of older versions turns nothing off.
    S.setPrefs({ seasonal: false });
    assert.equal(Th.themeMode(S.prefs), Th.WINTER_DEFAULT);
    assert.equal("seasonal" in S.exportData().prefs, false);
    globalThis.reciToday = "2027-03-01";
    assert.equal(Th.themeMode(S.prefs), "auto");
    globalThis.reciToday = "2027-02-01";
    // A palette picked before there were modes stays.
    S.setPrefs({ theme: 5, themeMode: null });
    assert.equal(Th.themeMode(S.prefs), "palette");
    S.setPrefs({ theme: 2, themeMode: "auto" });
    assert.equal(Th.themeMode(S.prefs), "auto");
});

test("the choice a progress file carries", () => {
    for (const o of fixture.choice) {
        S.importData(file(structuredClone(o.prefs)));
        const want = o.palette === "custom" ? Th.customPalette(Th.storedCustom(S.prefs)) : Th.palettes[o.palette];
        assert.deepEqual(shown(o.systemDark), want, o.why);
    }
});

test("a picked palette stays whatever the system", () => {
    S.setPrefs({ theme: 2, themeMode: "palette" });
    assert.equal(shown(true), Th.palettes[2]);
    S.setPrefs({ theme: 6, themeMode: "palette" });
    assert.equal(shown(false), Th.palettes[6]);
    S.setPrefs({ theme: 2, themeMode: "auto" });
    assert.equal(shown(true), Th.palettes[7]);
});

// What any version reads from a file this one saves: theme, a number of one of the eight
// palettes. A string there would break the import of the iPhone app and every later start of
// the Android one, which reads it with getInt.
test("a saved file gives older versions a palette", () => {
    const custom = { dark: false, bg: "#E9EEF6", card: "#FFFFFF", accent: "#2F5DA8", word: "#1F3A5F" };
    const picks = [[{ theme: 2, themeMode: "auto" }, 2], [{ theme: 4, themeMode: "palette" }, 4],
        [{ themeMode: "custom", theme: Th.nearest(custom), customDark: false, customBg: custom.bg, customCard: custom.card,
            customAccent: custom.accent, customWord: custom.word }, 1]];
    for (const [pick, theme] of picks) {
        S.setPrefs(pick);
        const prefs = JSON.parse(JSON.stringify(S.exportData())).prefs;
        assert.equal(prefs.theme, theme);
        assert.ok(Number.isInteger(prefs.theme) && prefs.theme >= 0 && prefs.theme < 8);
    }
});

test("a saved file brings the choice back", () => {
    S.setPrefs({ themeMode: "custom", theme: 5, customDark: true, customBg: "#000000", customCard: "#1E1E1E",
        customAccent: "#F2B84B", customWord: "#FFFFFF" });
    const saved = JSON.parse(JSON.stringify(S.exportData()));
    S.setPrefs({ theme: 2, themeMode: "auto" });
    S.importData(saved);
    assert.equal(Th.themeMode(S.prefs), "custom");
    assert.deepEqual(shown(false), Th.customPalette({ dark: true, bg: "#000000", card: "#1E1E1E", accent: "#F2B84B", word: "#FFFFFF" }));
});

// tests/progress-sample.json, saved before there were modes, picks Ноћ: it replaces Своя.
test("an old file replaces the choice", () => {
    S.setPrefs({ themeMode: "custom", theme: 1, customDark: false, customBg: "#E9EEF6", customCard: "#FFFFFF",
        customAccent: "#2F5DA8", customWord: "#1F3A5F" });
    S.importData(JSON.parse(readFileSync(resolve(WEB, "../tests/progress-sample.json"), "utf-8")));
    assert.equal(Th.themeMode(S.prefs), "palette");
    assert.equal(shown(false), Th.palettes[5]);
});

test("broken colours are no theme", () => {
    const c = { customDark: false, customBg: "#FFFFFF", customCard: "#FFFFFF", customAccent: "#2F5DA8", customWord: "#000000" };
    assert.ok(Th.storedCustom(c));
    assert.equal(Th.storedCustom({ ...c, customWord: null }), null);
    assert.equal(Th.storedCustom({ ...c, customCard: "white" }), null);
    assert.equal(Th.storedCustom({ ...c, customCard: "#FFFFFFF" }), null);
});
