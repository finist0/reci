// Авто and the palettes by tests/themes.json, which ThemeTest.kt and ReciCore's ThemeTests run too,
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
// A summer day (v219/season.js): in the season of snow a browser that never picked a theme gets a
// winter one, and the tests that ask for the default would follow the day they run on.
const SUMMER = "2026-07-01";
globalThis.reciToday = SUMMER;

const S = await import("../v219/store.js");
const Th = await import("../v219/theme.js");

const file = prefs => ({ app: "reci", format: 1, prefs, progress: {} });
const shown = dark => Th.currentPalette(S.prefs, dark);

// WCAG 2 contrast ratio.
const channels = c => [1, 3, 5].map(i => parseInt(c.slice(i, i + 2), 16));
const luminance = c => {
    const [r, g, b] = channels(c).map(v => v / 255).map(v => (v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4));
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};
const contrast = (a, b) => {
    const [x, y] = [luminance(a), luminance(b)].sort((p, q) => q - p);
    return (x + 0.05) / (y + 0.05);
};

test("winter accents read on the card and white labels on buttons", () => {
    const v = Th.colors(Th.currentPalette({ themeMode: "winter-snow" }, false));
    assert.ok(contrast(v.accent, v.card) >= 4.5);
    assert.ok(contrast("#FFFFFF", v.button) >= 4.5);
    for (const p of Th.palettes) assert.equal(Th.colors(p).button, p[3]);
});

// The dimmed screen under a tip, as .tour-dim in style.css leaves it.
const dimmed = c => "#" + channels(c).map((v, i) => Math.round(0.42 * v + 0.58 * [12, 17, 14][i]).toString(16).padStart(2, "0")).join("");

test("the main button of a tour reads in every theme and the edge of a tip stands out in the dark ones", () => {
    const all = [...Th.palettes, Th.currentPalette({ themeMode: "winter-snow" }, false)];
    assert.deepEqual(all.map(p => p[0]), fixture.tour.map(o => o.name));
    all.forEach((p, i) => {
        const v = Th.colors(p), o = fixture.tour[i];
        assert.deepEqual([v["tour-fill"], v["tour-label"], v["tour-edge"]], [o.fill, o.label, o.edge], o.name);
        assert.ok(contrast(v["tour-label"], v["tour-fill"]) >= 4.5, o.name);
        if (p[6]) for (const under of [v.bg, v.card]) assert.ok(contrast(v["tour-edge"], dimmed(under)) >= 3, o.name);
    });
});

// The faint text (a mark that is off, a hint) on the dark card of the winter themes.
test("winter faint text reads on the card", () => {
    const v = Th.colors(Th.currentPalette({ themeMode: "winter-snow" }, false));
    assert.ok(contrast(v.faint, v.card) >= 3);
});

// The panel of "Полезно знать", the tables and the examples is blue in winter, not the grey of the dark base.
test("winter panels are blue and their text reads", () => {
    const v = Th.colors(Th.currentPalette({ themeMode: "winter-snow" }, false));
    assert.notEqual(v.panel, Th.colors(Th.palettes[7]).panel);
    for (const fg of [v.text, v.link]) assert.ok(contrast(fg, v.panel) >= 4.5, fg);
    assert.ok(contrast(v.secondary, v.panel) >= 3);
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

// Своя тема of 2.14 left its colours in the storage: the next write leaves them out, and the
// palette it stored stays.
test("the colours of Своя тема of 2.14 go from the storage", async () => {
    const before = storage.get("reci.prefs");
    const custom = fixture.choice.find(o => o.prefs.themeMode === "custom" && "customBg" in o.prefs);
    storage.set("reci.prefs", JSON.stringify(custom.prefs));
    try {
        const old = await import("../v219/store.js?custom");
        old.setPrefs({ wordSize: old.prefs.wordSize });
        const kept = JSON.parse(storage.get("reci.prefs"));
        for (const k of Object.keys(custom.prefs).filter(k => k.startsWith("custom"))) assert.equal(k in kept, false, k);
        assert.equal(kept.themeMode, "custom");
        assert.equal(kept.theme, custom.prefs.theme);
    } finally {
        if (before === undefined) storage.delete("reci.prefs"); else storage.set("reci.prefs", before);
    }
});

test("the choice a progress file carries", () => {
    for (const o of fixture.choice) {
        S.importData(file(structuredClone(o.prefs)));
        assert.deepEqual(shown(o.systemDark), Th.palettes[o.palette], o.why);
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
    for (const [pick, theme] of [[{ theme: 2, themeMode: "auto" }, 2], [{ theme: 4, themeMode: "palette" }, 4]]) {
        S.setPrefs(pick);
        const prefs = JSON.parse(JSON.stringify(S.exportData())).prefs;
        assert.equal(prefs.theme, theme);
        assert.ok(Number.isInteger(prefs.theme) && prefs.theme >= 0 && prefs.theme < 8);
    }
});

// Своя тема, gone after 2.14: a file or a browser that kept it shows the palette stored with it
// for older versions, the one nearest to its colours, and its colours go nowhere.
test("Своя тема of an older version gives the palette nearest to it", () => {
    const own = { themeMode: "custom", theme: 5, customDark: true, customBg: "#000000", customCard: "#1E1E1E",
        customAccent: "#F2B84B", customWord: "#FFFFFF" };
    S.importData(file(own));
    assert.equal(shown(false), Th.palettes[5]);
    assert.equal(shown(true), Th.palettes[5]);
    const saved = JSON.parse(JSON.stringify(S.exportData())).prefs;
    assert.equal(saved.theme, 5);
    assert.deepEqual(Object.keys(saved).filter(k => k.startsWith("custom")), []);
    assert.equal(saved.themeMode, "custom", "an older version reads it as before");
});

// tests/progress-sample.json, saved before there were modes, picks Ноћ.
test("an old file replaces the choice", () => {
    S.setPrefs({ theme: 1, themeMode: "palette" });
    S.importData(JSON.parse(readFileSync(resolve(WEB, "../tests/progress-sample.json"), "utf-8")));
    assert.equal(Th.themeMode(S.prefs), "palette");
    assert.equal(shown(false), Th.palettes[5]);
});
