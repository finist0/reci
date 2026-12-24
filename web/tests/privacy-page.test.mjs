// The Serbian privacy policy says what the Russian one says, and the interface links the policy
// in its language, as the Android and iOS tests check too.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const read = name => readFileSync(resolve(WEB, name), "utf-8");

globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
Object.defineProperty(globalThis, "navigator", { configurable: true, value: { language: "ru-RU", languages: ["ru-RU"] } });

const T = await import("../v220/telemetry.js");

test("the interface links the policy in its language, the Russian one in English", () => {
    assert.deepEqual(["ru", "sr", "en"].map(T.privacyPage), ["privacy.html", "privacy-sr.html", "privacy.html"]);
});

test("the Serbian policy has every section, item, row and link of the Russian one", () => {
    const shape = page => ({
        tags: [...page.matchAll(/<(h1|h2|p|li|tr|td|th|ol|ul|table|b)\b/g)].map(m => m[1]).join(),
        links: [...page.matchAll(/href="([^"]+)"/g)].map(m => m[1]),
        version: page.match(/\d+\.\d+/)[0],
        latin: [...page.matchAll(/\b(Android|iPhone|Card Wallpaper|GitHub Pages|Cloudflare Workers|Gmail|Anki|HTTPS)\b/g)].length,
    });
    const ru = read("privacy.html"), sr = read("privacy-sr.html");
    assert.deepEqual(shape(sr), shape(ru));
    assert.match(sr, /<html lang="sr">/);
    assert.doesNotMatch(sr.replace(/<[^>]*>/g, ""), /[ыэъёщЫЭЪЁЩ]/);
});
