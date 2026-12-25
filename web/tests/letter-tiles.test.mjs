// The tiles a word is built from: the cases all ports are to run, then every word of the decks;
// node --test web/tests/letter-tiles.test.mjs

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const L = await import("../v225/letter-tiles.js");
const A = await import("../v225/typed-answer.js");
const { toLatin } = await import("../v225/data.js");
const { fold } = await import("../v225/search.js");

const read = path => JSON.parse(readFileSync(new URL(path, import.meta.url), "utf-8"));
const fx = read("../../tests/letter-tiles.json");
const ASSETS = "../../app/app/src/main/assets/";
const decks = read(ASSETS + "decks.json");

const row = s => s.tiles.map(x => x?.text ?? "").join(" ");
const same = text => text.replaceAll("ё", "е");

function begin({ seed, columns, deck, ...o }) {
    return L.start(deck ? { ...o, pool: fx.decks[deck].map(([word]) => word) } : o, seed);
}

test("a seed and the taps give the same tiles", () => {
    for (const [text, seed] of fx.seeds) assert.equal(L.seedOf(text), seed, text);
    for (const { start, tiles, taps, verdict } of fx.cases) {
        let s = begin(start);
        assert.equal(row(s), tiles, start.answer);
        for (const [place, how, built, after] of taps) {
            const [next, was] = L.tap(s, s.tiles[place].id, start.columns);
            assert.deepEqual([was, L.built(next), row(next)], [how, built, after], start.answer);
            s = next;
        }
        assert.equal(L.done(s), true);
        const v = L.verdict(s);
        assert.deepEqual([v.kind, v.hint, v.diff], verdict, start.answer);
    }
});

// Builds a word to its end, taking now one, now another of the tiles that fit; what holds on the way.
function build(options, seed, columns = 4) {
    let s = L.start(options, seed);
    const what = `${options.answer} (${seed})`, count = options.count ?? 8;
    assert.ok(s, what);
    const also = [A.accepted(options.answer, options.lang), options.others ?? []].flat()
        .map(a => same((options.latin ? toLatin(a) : a).toLowerCase().replace(/[^\p{L}\p{M}]/gu, "")));
    // A tile is right where it ends with a letter of the word: "l" is none in zemlja.
    const whole = same(s.word.units.join("")), ends = s.word.units.map((_, i, all) => same(all.slice(0, i + 1).join("")).length), stats = { steps: 0, came: 0, swaps: 0 };
    for (let step = 0; !L.done(s); step++) {
        const texts = s.tiles.map(x => x?.text), left = whole.slice(same(s.word.units.slice(0, s.at).join("")).length);
        assert.equal(texts.filter(Boolean).length, count, what);
        assert.equal(new Set(texts.map(same)).size, count, `${what}: ${texts}`);
        const from = whole.length - left.length;
        const right = s.tiles.filter(x => left.startsWith(same(x.text)) && ends.includes(from + x.text.length));
        assert.ok(right.length, `${what}: nothing fits in ${texts}`);
        for (const x of s.tiles) {
            const at = right.includes(x);
            assert.equal(L.fits(s, x.text), at, `${what}: ${x.text}`);
            const goes = whole.slice(0, from) + same(x.text);
            assert.ok(at || !also.some(a => a.startsWith(goes) && !/^(?:[jž]|\p{M})/u.test(a.slice(goes.length))), `${what}: ${x.text} is right elsewhere`);
        }
        const x = right[step % right.length], slot = s.tiles.indexOf(x);
        const [next, how] = L.tap(s, x.id, columns);
        assert.equal(how, "right", what);
        assert.ok(L.built(next).length > L.built(s).length, what);
        if (!L.done(next)) {
            const changed = next.tiles.map((y, i) => (y.id === s.tiles[i].id ? -1 : i)).filter(i => i >= 0);
            assert.ok(changed.includes(slot) && changed.length <= 2, `${what}: ${row(s)} -> ${row(next)}`);
            stats.steps++;
            if (L.fits(next, next.tiles[slot].text)) stats.came++;
            if (changed.length === 2) stats.swaps++;
        }
        s = next;
    }
    assert.equal(L.verdict(s).kind, A.RIGHT);
    return { built: L.built(s), stats };
}

for (const d of decks) {
    test(`every word of the deck ${d.id} can be built`, () => {
        const words = read(ASSETS + d.words).filter(w => A.typeable(w.cyr, w.pos, d.target));
        const pool = words.filter((_, i) => i % 40 === 0).map(w => w.cyr);
        const all = { steps: 0, came: 0, swaps: 0 };
        words.forEach((w, i) => {
            const latin = d.target === "sr" && i % 2 === 1, count = [6, 8, 9][i % 3];
            const { built, stats } = build({ answer: w.cyr, lang: d.target, native: d.native, meanings: w.meanings, latin, pool, count }, L.seedOf(w.key), count === 8 ? 4 : 3);
            // In the letters of the card, with its spaces: what is typed so passes too.
            assert.equal(A.check(built, w.cyr, d.target).kind, A.RIGHT, `${w.cyr} -> ${built}`);
            for (const k in all) all[k] += stats[k];
        });
        // The tile that has just come tells nothing: it is neither always the next one nor never.
        assert.ok(all.came / all.steps > 0.15 && all.came / all.steps < 0.4, `${all.came} of ${all.steps}`);
        assert.ok(all.swaps / all.steps < 0.4, `${all.swaps} of ${all.steps}`);
    });
}

test("words of other languages can be built, in the letters of their deck", () => {
    for (const [lang, cards] of Object.entries(fx.decks)) {
        const pool = cards.map(([word]) => word), known = new Set(pool.join("").toLowerCase());
        for (const [word, meaning] of cards) {
            for (let seed = 0; seed < 20; seed++) {
                const o = { answer: word, lang, native: "en", meanings: [meaning], pool };
                build(o, seed);
                for (const x of L.start(o, seed).tiles) for (const ch of x.text) assert.ok(known.has(ch), `${word}: ${x.text}`);
            }
        }
    }
});

test("a deck of a few words gives no tiles", () => {
    assert.equal(L.start({ answer: "ねこ", lang: "ja", pool: ["ねこ", "みず"] }, 1), null);
    assert.equal(L.start({ answer: "123", lang: "sr" }, 1), null);
    // Letters enough, but most of them start a synonym.
    assert.equal(L.start({ answer: "lama", lang: "de", others: [..."bcdefghijk"].map(c => c + "o"), pool: ["abcdefg", "hijklmno"] }, 1), null);
});

const seeds = Array.from({ length: 200 }, (_, i) => i);
const tilesOf = (o, seed) => L.start(o, seed).tiles.map(x => x.text);

test("the wrong tiles are the slips of a learner", () => {
    const often = (o, texts) => seeds.filter(seed => tilesOf(o, seed).some(x => texts.includes(x))).length / seeds.length;
    const sr = (answer, ...meanings) => ({ answer, lang: "sr", native: "ru", meanings });
    const ru = (answer, ...meanings) => ({ answer, lang: "ru", native: "sr", meanings });
    // The word as the sister language has it, in short words by its next letter.
    assert.ok(often(sr("млеко", "молоко"), ["оло", "мол", "мо", "о"]) > 0.6);
    assert.ok(often(ru("город", "град"), ["гра", "гр", "ра", "ад", "р", "а"]) > 0.6);
    assert.ok(often(sr("ћуп", "горшок"), ["ч"]) > 0.6);
    assert.ok(often({ ...sr("ћуп", "горшок"), latin: true }, ["č"]) > 0.6);
    assert.ok(often(sr("џеп", "карман"), ["ђ"]) > 0.6);
    assert.ok(often(ru("щи", "чорба"), ["ш", "сч"]) > 0.6);
});

test("the word is cut anew each time, a short one letter by letter", () => {
    const cuts = answer => new Set(seeds.map(seed => {
        const s = L.start({ answer, lang: "sr" }, seed);
        return s.ends.join();
    }));
    assert.ok(cuts("пробудити").size > 20);
    assert.deepEqual([...cuts("кућа")], ["1,2,3,4"]);
    // Letters alone and longer pieces both come.
    assert.ok(cuts("пробудити").has("1,2,3,4,5,6,7,8,9"));
});

test("lj, nj and dž stay whole, and н with ј in two words of one is not њ", () => {
    const units = (answer, lang = "sr", latin = true) => L.start({ answer, lang, latin, pool: [] }, 1).word.units.join(" ");
    assert.equal(units("љубав"), "lj u b a v");
    assert.equal(units("Џеп"), "dž e p");
    assert.equal(units("конјугација"), "k o n j u g a c i j a");
    assert.equal(units("ljubav", "sr-Latn"), "lj u b a v");
    assert.equal(units("kuća", "sr-Latn"), "k u ć a");
    assert.equal(units("ку̏ћа", "sr", false), "к у ћ а");
});

test("a part of a letter is no right tile", () => {
    // The first cut letter by letter, up to the letter asked about.
    const upTo = (o, before) => seeds.map(seed => L.start(o, seed)).filter(s => s.single).map(s => {
        while (L.built(s) !== before) [s] = L.tap(s, s.tiles.find(x => L.fits(s, x.text)).id, 4);
        return s;
    });
    const deck = lang => fx.decks[lang].map(([word]) => word);
    for (const [answer, lang, before, whole, part] of [
        ["земља", "sr", "zem", "lj", "l"], ["polje", "hr", "po", "lj", "l"], ["पानी", "hi", "पा", "नी", "न"],
        ["น้ำ", "th", "", "น้", "น"], ["بَيْت", "ar", "بَ", "يْ", "ي"], ["בַּיִת", "he", "", "בַּ", "ב"],
    ]) {
        const all = upTo({ answer, lang, latin: lang === "sr", pool: lang === "sr" ? [] : deck(lang) }, before);
        assert.equal(L.fits(all[0], whole.normalize("NFC")), true, whole);
        assert.equal(L.fits(all[0], part), false, part);
        // Such a part is a slip like any other.
        if (lang === "sr") assert.ok(all.some(s => s.tiles.some(x => x.text === part)), part);
    }
});

test("one wrong tile leaves the answer to the user, two are «Не знаю»", () => {
    let s = L.start({ answer: "кућа", lang: "sr" }, 1);
    const bad = () => s.tiles.filter(x => !L.fits(s, x.text));
    const [first, second] = bad();
    let how;
    [s, how] = L.tap(s, first.id, 4);
    assert.equal(how, "wrong");
    assert.equal(L.built(s), "");
    // The same tile again is one mistake still.
    [s, how] = L.tap(s, first.id, 4);
    assert.equal(how, "again");
    assert.equal(A.knows(L.verdict(s).kind), null);
    assert.equal(L.verdict(s).hint, L.TILE);
    [s, how] = L.tap(s, second.id, 4);
    assert.equal(A.knows(L.verdict(s).kind), false);
    assert.equal(L.tap(s, 999, 4)[1], null);
});

test("letters of a keyboard take the tiles", () => {
    const base = L.start({ answer: "кућа", lang: "sr" }, 1);
    const of = (...texts) => ({ ...base, tiles: texts.map((text, i) => ({ id: i + 1, text })) });
    assert.deepEqual(L.type(of("ку", "ч", "ћ"), "", "ч"), { take: 2, held: "", again: false });
    // Either script, and without the mark where one tile only is meant.
    assert.deepEqual(L.type(of("ку", "ч", "ћ"), "", "ć"), { take: 3, held: "", again: false });
    assert.deepEqual(L.type(of("ку", "ћ", "а"), "", "c"), { take: 2, held: "", again: false });
    assert.equal(L.type(of("ку", "ч", "ћ"), "", "c").take, null);
    // A piece takes all its letters; a letter that starts none is dropped.
    assert.deepEqual(L.type(of("ку", "ч"), "", "к"), { take: null, held: "k", again: false });
    assert.deepEqual(L.type(of("ку", "ч"), "k", "у"), { take: 1, held: "", again: false });
    assert.deepEqual(L.type(of("ку", "ч"), "", "x"), { take: null, held: "", again: false });
    // "l" may be the start of "lj": the next letter or a pause tells.
    assert.deepEqual(L.type(of("л", "љ", "а"), "", "l"), { take: null, held: "l", again: false });
    assert.deepEqual(L.type(of("л", "љ", "а"), "l", "j"), { take: 2, held: "", again: false });
    assert.deepEqual(L.type(of("л", "љ", "а"), "l", "a"), { take: 1, held: "", again: true });
    assert.equal(L.typed(of("л", "љ", "а"), fold("л", "sr")), 1);
});

test("a tile flies and a finished snake is seen for the same time in the three apps", () => {
    const time = (path, of) => {
        const found = readFileSync(new URL("../../" + path, import.meta.url), "utf-8").match(of);
        assert.ok(found, `${path}: ${of}`);
        return Number(found[1]);
    };
    const kotlin = "app/app/src/main/java/org/kostja/reci/ui/", swift = "ios/App/";
    const fly = [time("web/v225/ui.js", /\bFLY_MS = (\d+)/), time(kotlin + "TileAnswer.kt", /\bFLY_MS = (\d+)/), time(swift + "LetterTilesView.swift", /\bflyTime = ([\d.]+)/) * 1000];
    const landed = [time("web/v225/ui.js", /\bLANDED_MS = (\d+)/), time(kotlin + "SnakeAnswer.kt", /\bLANDED_MS = (\d+)/), time(swift + "LetterSnakeView.swift", /\blandedTime = .*?([\d.]+)\n/) * 1000];
    assert.deepEqual(fly, [400, 400, 400]);
    assert.deepEqual(landed, [800, 800, 800]);
});
