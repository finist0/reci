// The palettes of the three apps (ui/Theme.kt, web/v219/theme.js, ReciCore/Themes.swift) are one, and
// every word that is a link reads at 4.5:1 at least, a speaker icon at 3:1, on every background.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../..");
const read = path => readFileSync(resolve(ROOT, path), "utf-8");

const hex = s => s.slice(-6).toUpperCase();
const android = [...read("app/app/src/main/java/org/kostja/reci/ui/Theme.kt").matchAll(/Palette\("(\S+)", (.*?)\),?\n/g)]
    .map(([, name, rest]) => [name, ...[...rest.matchAll(/0xFF([0-9A-Fa-f]{6})/g)].map(m => hex(m[1])), /true/.test(rest)]);
const web = [...read("web/v219/theme.js").split("const palettes = [")[1].split("];")[0].matchAll(/\["(\S+)", (".*?)\],\n/g)]
    .map(([, name, rest]) => [name, ...[...rest.matchAll(/"#([0-9A-Fa-f]{6})"/g)].map(m => hex(m[1])), /true/.test(rest)]);
const ios = [...read("ios/ReciCore/Sources/ReciCore/Themes.swift").matchAll(/ThemeColors\("(\S+)", (.*?)\),?\n/g)]
    .map(([, name, rest]) => [name, ...[...rest.matchAll(/0x([0-9A-Fa-f]{6})/g)].map(m => hex(m[1])), /true/.test(rest)]);

function luminance(h) {
    const [r, g, b] = [0, 2, 4].map(i => parseInt(h.slice(i, i + 2), 16) / 255)
        .map(c => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4));
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
const contrast = (a, b) => {
    const [x, y] = [luminance(a), luminance(b)].sort((p, q) => q - p);
    return (x + 0.05) / (y + 0.05);
};

test("the three apps share their palettes", () => {
    assert.equal(android.length, 8);
    assert.deepEqual(web, android);
    assert.deepEqual(ios, android);
});

test("links and speakers read well on every background of every theme", () => {
    for (const p of android) {
        const [name, bg, card, accent, , hl] = p;
        const dark = p.at(-1), link = p.length === 8 ? p[6] : accent;
        const panel = dark ? "262A32" : "F3EDE3";
        const secondary = dark ? "A3A7AF" : "6E6A64";
        for (const back of [bg, card, panel, hl]) {
            assert.ok(contrast(link, back) >= 4.5, `${name}: link ${link} on ${back} ${contrast(link, back).toFixed(2)}`);
            assert.ok(contrast(secondary, back) >= 3, `${name}: speaker on ${back}`);
        }
    }
});
