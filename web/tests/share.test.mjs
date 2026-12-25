// "Поделиться приложением": the links against tests/share-app.json, which ShareAppTest.kt and
// ReciCore's ShareAppTests check too, and the QR codes of v225/qrcodegen.js against ZXing's in
// tests/qr.json and against a reader of their own (qr-reader.mjs).
// Usage: node --test web/tests/share.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { decode, matrixOfSvg } from "./qr-reader.mjs";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
Object.defineProperty(globalThis, "navigator", { configurable: true, value: { language: "ru-RU", languages: ["ru-RU"] } });
globalThis.fetch = async url => {
    const text = readFileSync(resolve(WEB, url), "utf-8");
    return { ok: true, json: async () => JSON.parse(text), text: async () => text };
};

const R = await import("../v225/repo.js");
const Decks = await import("../v225/decks.js");
const S = await import("../v225/share.js");
await R.load();

const fixture = JSON.parse(readFileSync(resolve(WEB, "../tests/share-app.json"), "utf-8"));
const codes = JSON.parse(readFileSync(resolve(WEB, "../tests/qr.json"), "utf-8")).codes;
const rowsOf = c => c.rows.map(r => [...r].map(b => b === "1"));

function inLanguage(l, f) {
    Decks.i18n.override = l;
    try {
        return f();
    } finally {
        Decks.i18n.override = null;
    }
}

test("the tiles hold the shared links in their order", () => {
    assert.deepEqual(S.targets().map(x => ({ id: x.id, url: x.url })), fixture.links);
    assert.deepEqual(S.targets().map(x => x.id), ["play", "appstore", "apk", "web"]);
    assert.equal(S.target("apk").url, S.APK);
    assert.equal(S.target("nowhere"), null);
});

test("the links are of production and of the latest release", () => {
    assert.equal(S.PLAY, "https://play.google.com/store/apps/details?id=org.kostja.reci");
    assert.equal(S.APP_STORE, "https://apps.apple.com/app/id6831608708");
    assert.equal(S.APK, "https://github.com/finist0/reci/releases/latest/download/reci-release.apk");
    assert.equal(S.WEB, "https://finist0.github.io/reci/web/");
    for (const x of S.targets()) {
        assert.match(x.url, /^https:\/\/[\x21-\x7e]+$/);
        assert.doesNotMatch(x.url, /testing/);
    }
});

test("each tile says what it opens, in every interface language", () => {
    for (const l of ["ru", "en", "sr"]) {
        inLanguage(l, () => {
            for (const x of S.targets()) assert.ok(x.title && x.summary && x.about && x.icon, `${l} ${x.id}`);
        });
    }
    inLanguage("en", () => assert.deepEqual(S.targets().map(x => x.title), ["Google Play", "App Store", "APK file", "Web app"]));
    inLanguage("sr", () => assert.equal(S.target("web").about, "Апликација у прегледачу, на телефону или рачунару"));
});

// Google Play for Android, the App Store for an iPhone, the web version for a computer.
test("the text with all the links", () => {
    for (const l of ["ru", "en", "sr"]) {
        inLanguage(l, () => assert.equal(S.shareText(), Decks.shareText() + fixture.shareTail[l]));
    }
    assert.match(S.shareText(), /^НЕРодная речь/);
});

test("the reader reads ZXing's codes of tests/qr.json", () => {
    for (const c of codes) {
        const r = decode(rowsOf(c));
        assert.equal(r.text, c.text);
        assert.equal(r.version, c.version);
        assert.equal(r.mask, c.mask);
    }
    // The fixture covers every link, the three modes, and a version with the version blocks.
    for (const l of fixture.links) assert.ok(codes.some(c => c.text === l.url), l.url);
    const modes = new Set(codes.flatMap(c => decode(rowsOf(c)).modes));
    assert.deepEqual([...modes].sort(), [1, 2, 4]);
    assert.ok(codes.some(c => c.version >= 7));
});

// A broken module, a broken pattern: the reader is no rubber stamp.
test("the reader refuses a damaged code", () => {
    const m = rowsOf(codes[0]);
    const flip = (x, y) => m.map((row, j) => row.map((b, i) => (i === x && j === y ? !b : b)));
    const n = m.length;
    assert.throws(() => decode(flip(n - 1, n - 1)), /Reed-Solomon/);
    assert.throws(() => decode(flip(3, 3)), /finder/);
    assert.throws(() => decode(flip(10, 6)), /timing/);
    assert.throws(() => decode(flip(8, 0)), /format/);
});

test("each code reads back as its text, of the version ZXing picks", () => {
    for (const c of codes) {
        const q = S.qrMatrix(c.text);
        assert.equal(q.version, c.version, c.text);
        assert.equal(q.rows.length, 17 + 4 * c.version);
        const r = decode(q.rows);
        assert.equal(r.text, c.text);
        assert.equal(r.mask, q.mask);
    }
});

// With ZXing's mask, the very same modules: the same data, error correction, format and version
// bits in the same places.
test("with ZXing's mask the code is ZXing's, module for module", () => {
    for (const c of codes) assert.deepEqual(S.qrMatrix(c.text, c.mask).rows, rowsOf(c), c.text);
});

test("the SVG holds the code in black on white with the quiet zone around", () => {
    for (const x of S.targets()) {
        const svg = S.qrSvg(x.url, `QR-код: ${x.url}`);
        const { rows } = S.qrMatrix(x.url);
        const n = rows.length + 2 * S.QUIET;
        assert.equal(S.QUIET, 4);
        assert.match(svg, new RegExp(`^<svg class="qr-code" viewBox="0 0 ${n} ${n}" role="img"`));
        assert.match(svg, /shape-rendering="crispEdges"/);
        assert.match(svg, new RegExp(`<rect width="${n}" height="${n}" fill="#fff"/><path d="[^"]*" fill="#000"/></svg>$`));
        assert.deepEqual(matrixOfSvg(svg), rows);
        assert.equal(decode(matrixOfSvg(svg)).text, x.url);
        assert.ok(svg.includes(`aria-label="QR-код: ${x.url}"`));
    }
    assert.match(S.qrSvg("x", 'a "b" <c> & d'), /aria-label="a &#34;b&#34; &#60;c&#62; &#38; d"/);
});
