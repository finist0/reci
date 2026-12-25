// Each interface language has the manifest of its language, with the description of ui.json.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const read = name => readFileSync(resolve(WEB, name), "utf-8");

globalThis.localStorage = { getItem: () => null, setItem() {}, removeItem() {} };
Object.defineProperty(globalThis, "navigator", { configurable: true, value: { language: "ru-RU", languages: ["ru-RU"] } });

const P = await import("../v225/page-lang.js");
const ui = JSON.parse(read("../app/app/src/main/assets/ui.json"));

test("each interface language has the manifest of its language, with and without shared decks", () => {
    const base = JSON.parse(read("manifest.webmanifest")), receiving = JSON.parse(read("manifest-import.webmanifest"));
    for (const lang of ["ru", "sr", "en"]) {
        const description = lang === "ru" ? P.DESCRIPTION : ui[P.DESCRIPTION][lang];
        for (const [shares, like] of [[false, base], [true, receiving]]) {
            const m = JSON.parse(read(P.manifestFor(lang, shares)));
            assert.deepEqual(m, { ...like, lang, description }, `${lang} ${shares}`);
        }
    }
    assert.equal(P.manifestFor("ru", true), "manifest-import.webmanifest");
});

test("the page shows the description of the interface language", () => {
    assert.equal(read("index.html").match(/<meta name="description" content="([^"]*)"/)[1], P.DESCRIPTION);
});
