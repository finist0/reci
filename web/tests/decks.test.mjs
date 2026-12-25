// Language pairs: each deck its own cards and progress, the interface in the deck's native
// language, cards read by the deck's languages. The counterpart of DeckTest.kt.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const WEB = resolve(dirname(fileURLToPath(import.meta.url)), "..");

const storage = new Map();
globalThis.localStorage = {
    getItem: k => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k),
};
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
const browser = { language: "ru-RU", languages: ["ru-RU"] };
Object.defineProperty(globalThis, "navigator", { configurable: true, value: browser });
globalThis.fetch = async url => {
    const text = readFileSync(resolve(WEB, url), "utf-8");
    return { ok: true, json: async () => JSON.parse(text), text: async () => text };
};

const R = await import("../v223/repo.js");
const S = await import("../v223/store.js");
const Decks = await import("../v223/decks.js");
const D = await import("../v223/data.js");
const { t, plural } = Decks;
await R.load();

const srRu = Decks.all.find(d => d.id === "sr-ru");
const ruSr = Decks.all.find(d => d.id === "ru-sr");

function inLanguage(l, f) {
    Decks.i18n.override = l;
    try {
        return f();
    } finally {
        Decks.i18n.override = null;
    }
}

test("a first start learns Serbian, unless the browser speaks Serbian or a close language", () => {
    assert.equal(Decks.current().id, "sr-ru");
    for (const l of ["sr-RS", "sr-Latn", "hr", "bs-BA", "mk", "sl", "cnr"]) assert.equal(Decks.guess([l]), "ru-sr", l);
    assert.equal(Decks.guess(["ru-RU"]), "sr-ru");
});

test("the tables of a deck that teaches Russian come after its cards, and only for it", async () => {
    const asked = [];
    const real = globalThis.fetch;
    let release;
    const gate = new Promise(r => (release = r));
    let broken = true;
    globalThis.fetch = async url => {
        asked.push(String(url));
        if (!url.endsWith("forms-ru.json")) return real(url);
        await gate;
        if (broken) throw Error("offline");
        return real(url);
    };
    try {
        assert.equal(R.storedOf(R.word("дом") ?? { key: "дом", pos: "noun", cyr: "дом" }), null, "a Serbian noun has the table of rules");
        assert.ok(!asked.some(u => u.includes("forms-ru")));
        await R.switchDeck("ru-sr");
        const house = R.word("дом");
        assert.ok(R.hasTable(house), "the card is whole before the tables");
        assert.ok(!R.hasTable(R.word("кофе")), "a word not declined has no way to a table");
        assert.equal(R.storedOf(house), null);
        const failed = R.loadTables();
        release();
        await assert.rejects(failed);
        broken = false;
        asked.length = 0;
        await Promise.all([R.loadTables(), R.loadTables()]);
        assert.equal(asked.filter(u => u.endsWith("forms-ru.json")).length, 1, "tried again, once for both");
        assert.equal(R.storedOf(house).sections[0].rows[1].cells[1].lines[0].text, "домо\u0301в");
        assert.equal(R.formsOf(house), null);
        assert.deepEqual(R.storedLinksFor(house).filter(id => !R.topic(id)), []);
        await R.switchDeck("sr-ru");
        await R.switchDeck("ru-sr");
        await R.loadTables();
        assert.equal(asked.filter(u => u.endsWith("forms-ru.json")).length, 1, "read once");
    } finally {
        globalThis.fetch = real;
        await R.switchDeck("sr-ru");
    }
});

test("switching decks brings the other cards and keeps the progress of each apart", async () => {
    R.resetAll();
    R.step(1);
    const sr = R.current();
    R.answer(sr, S.KNOWN);
    assert.equal(R.progress(sr).phase, R.RECALL);

    await R.switchDeck("ru-sr");
    assert.equal(Decks.current(), ruSr);
    assert.equal(S.prefs.currentKey, null);
    assert.equal(S.hasProgress(), false);
    assert.ok(R.word("хотеть"), "no Russian card");
    assert.equal(R.word("бити"), undefined);
    R.step(1);
    const ru = R.current();
    R.answer(ru, S.DONT_KNOW);
    assert.equal(R.progress(ru).state, S.DONT_KNOW);

    await R.switchDeck("sr-ru");
    assert.equal(S.prefs.currentKey, sr.key);
    assert.equal(R.current().cyr, sr.cyr);
    assert.equal(R.progress(sr).phase, R.RECALL);
    assert.notEqual(S.getProgress(ru.key)?.state, S.DONT_KNOW);

    // The first deck keeps the names it had before there were others.
    assert.ok(JSON.parse(storage.get("reci.progress"))[sr.key]);
    assert.ok(JSON.parse(storage.get("ru-sr.reci.progress"))[ru.key]);
    const prefs = JSON.parse(storage.get("reci.prefs"));
    assert.equal(prefs.currentKey, sr.key);
    assert.equal(prefs["ru-sr.currentKey"], ru.key);
    assert.equal(prefs.deck, "sr-ru");
});

test("cards read examples and related words by the deck's languages", () => {
    const card = {
        key: "хотеть", cyr: "хотеть", acc: "хоте́ть", pos: "verb", meanings: ["хтети"],
        examples: [{ ru: "Я [хочу́] пить.", sr: "Хоћу да пијем." }],
        syn: ["желать"], synAcc: ["жела́ть"], ant: ["мочь"],
        related: [{ ru: "хотеться", sr: "хтети се", acc: "хоте́ться" }, { ru: "охота", sr: "жеља" }],
    };
    const w = R.parse(card, ruSr);
    assert.deepEqual(w.examples, [{ text: "Я [хочу́] пить.", tr: "Хоћу да пијем." }]);
    assert.deepEqual(w.related, [{ word: "хотеться", tr: "хтети се", acc: "хоте́ться" }, { word: "охота", tr: "жеља", acc: "" }]);
    assert.deepEqual(w.synAcc, ["жела́ть"]);
    assert.deepEqual(w.antAcc, []);
    assert.equal(w.note, "");

    const back = R.parse(card, srRu);
    assert.deepEqual(back.examples, [{ text: "Хоћу да пијем.", tr: "Я [хочу́] пить." }]);
    assert.equal(back.related[0].word, "хтети се");

    // The built-in Serbian dictionary reads the same way.
    const biti = R.word("бити");
    assert.ok(biti.examples.every(e => e.text && e.tr));
    assert.ok(biti.related.some(r => r.acc));
});

test("the Serbian interface, in either script", () => {
    inLanguage("sr", () => {
        assert.equal(t("Настройки"), "Подешавања");
        assert.equal(t("Учить %d %s", 3, plural(3, "карточку", "карточки", "карточек")), "Учи 3 картице");
        assert.equal(D.category("L1"), "A1 · Почетни");
        assert.equal(D.pos("noun"), "имен.");
        assert.equal(D.orders()[0], t("По частоте"));
        assert.equal(Decks.name("ru"), "Руски");
        S.setPref("latinFirst", true);
        assert.equal(t("Настройки"), "Podešavanja");
        assert.equal(Decks.name("ru"), "Ruski");
        S.setPref("latinFirst", false);
    });
    assert.equal(Decks.name("sr"), "Сербский");
});

test("the English interface", () => {
    inLanguage("en", () => {
        assert.equal(t("Настройки"), "Settings");
        assert.equal(t("Загружен прогресс по %d %s.", 1, plural(1, "слову", "словам", "словам")), "Loaded progress for 1 word.");
        assert.equal(D.category("M:known"), "Know");
    });
    assert.equal(t("Настройки"), "Настройки");
    // A string the table lacks shows as it is.
    assert.equal(inLanguage("en", () => t("Нет такой строки %d", 5)), "Нет такой строки 5");
});

test("a first start takes the interface language from the browser; an earlier user keeps the deck's", () => {
    assert.equal(Decks.guessUi(["ru-RU"]), "ru");
    assert.equal(Decks.guessUi(["sr-Latn-RS"]), "sr");
    assert.equal(Decks.guessUi(["hr-HR"]), "sr");
    assert.equal(Decks.guessUi(["de-DE"]), "en");
    for (const l of ["uk-UA", "be-BY"]) assert.equal(Decks.guessUi([l]), "ru", "Russian translations, Russian interface");
    for (const l of ["hr-HR", "bs", "sl-SI", "sr-Latn-RS", "cnr"]) assert.ok(Decks.guessLatin([l]), l);
    for (const l of ["sr-RS", "sr-Cyrl-RS", "mk", "ru-RU", "en-US"]) assert.ok(!Decks.guessLatin([l]), l);

    const ui = JSON.parse(readFileSync(resolve(WEB, R.ASSETS, "ui.json"), "utf-8"));
    const start = (lang, stored = "") => {
        browser.languages = [lang];
        S.setPref("uiLang", stored);
        Decks.init(Decks.all, ui);
        return S.prefs.uiLang;
    };
    try {
        R.resetAll();
        S.setPref("currentKey", null);
        assert.equal(start("ru-RU"), "ru");
        assert.equal(start("sr-RS"), "sr");
        assert.equal(start("hr-HR"), "sr");
        assert.equal(start("de-DE"), "en");
        assert.equal(t("Настройки"), "Settings");
        assert.equal(start("ru-RU", "en"), "en", "the stored language stays");
        S.setPref("currentKey", "бити");
        assert.equal(start("en-US"), "ru", "an earlier user keeps the interface of the deck");
    } finally {
        browser.languages = ["ru-RU"];
        S.setPref("currentKey", null);
        S.setPref("uiLang", "ru");
    }
});

test("the interface language is chosen apart from the deck and stays over a deck switch", async () => {
    assert.equal(S.prefs.uiLang, "ru");
    S.setPref("uiLang", "en");
    assert.equal(t("Настройки"), "Settings");
    assert.equal(plural(5, "карточку", "карточки", "карточек"), "cards");
    // The cards stay in the language of the deck: the search of translations asks for Russian.
    assert.equal(Decks.meaningHint(), "word in Russian");

    await R.switchDeck("ru-sr");
    assert.equal(t("Настройки"), "Settings");
    assert.equal(S.prefs.uiLang, "en");
    assert.equal(Decks.meaningHint(), "word in Serbian");
    await R.switchDeck("sr-ru");

    S.setPref("uiLang", "sr");
    assert.equal(inLanguage("en", () => t("Настройки")), "Settings");
    assert.equal(t("Настройки"), "Подешавања");
    assert.equal(Decks.lang(), "sr");
    S.setPref("uiLang", "ru");
});

// What the settings do on a tap of the language learned.
const learn = target => R.switchDeck(Decks.pick(target, Decks.current().native).id);

test("the language learned picks the deck, and each deck keeps its progress", async () => {
    assert.deepEqual(Decks.targets(), ["sr", "ru"]);
    assert.equal(Decks.natives("sr")[0], "ru");
    assert.equal(Decks.natives("ru")[0], "sr");
    R.resetAll();
    R.step(1);
    const sr = R.current();
    R.answer(sr, S.KNOWN);

    await learn("ru");
    assert.equal(Decks.current(), ruSr);
    R.step(1);
    const ru = R.current();
    R.answer(ru, S.DONT_KNOW);

    await learn("sr");
    assert.equal(Decks.current(), srRu);
    assert.equal(R.word("хотеть"), undefined);
    assert.equal(R.progress(sr).phase, R.RECALL);
    await learn("ru");
    assert.equal(R.progress(ru).state, S.DONT_KNOW);
    await learn("sr");
});

test("the translations follow the language learned and stay where a deck has them", () => {
    const decks = Decks.all;
    const ui = JSON.parse(readFileSync(resolve(WEB, R.ASSETS, "ui.json"), "utf-8"));
    const srEn = { id: "sr-en", target: "sr", native: "en", words: "words.json", grammar: "" };
    Decks.init([srRu, ruSr, srEn], ui);
    try {
        assert.deepEqual(Decks.targets(), ["sr", "ru"]);
        assert.deepEqual(Decks.natives("sr"), ["ru", "en"]);
        assert.deepEqual(Decks.natives("ru"), ["sr"]);
        assert.equal(Decks.pick("sr", "en"), srEn, "English translations stay");
        assert.equal(Decks.pick("sr", "ru"), srRu);
        assert.equal(Decks.pick("sr", "sr"), srRu, "no Serbian deck translates into Serbian");
        assert.equal(Decks.pick("ru", "en"), ruSr, "no Russian deck translates into English");
        assert.equal(inLanguage("en", () => Decks.name("en")), "English");
    } finally {
        Decks.init(decks, ui);
    }
});

test("plural forms in Russian, Serbian and English", () => {
    const forms = l => inLanguage(l, () => [1, 2, 5, 11, 12, 21, 22, 25, 111, 112].map(n => plural(n, "карточку", "карточки", "карточек")));
    assert.deepEqual(forms("ru"), ["карточку", "карточки", "карточек", "карточек", "карточек", "карточку", "карточки", "карточек", "карточек", "карточек"]);
    assert.deepEqual(forms("sr"), ["картицу", "картице", "картица", "картица", "картица", "картицу", "картице", "картица", "картица", "картица"]);
    assert.deepEqual(forms("en"), ["card", "cards", "cards", "cards", "cards", "cards", "cards", "cards", "cards", "cards"]);
});

test("the learned language and the native one each follow the script setting where they are Serbian", async () => {
    S.setPref("latinFirst", true);
    assert.equal(Decks.primary("реч"), "reč");
    assert.equal(Decks.native("реч"), "реч");
    await R.switchDeck("ru-sr");
    assert.equal(Decks.primary("слово"), "слово");
    assert.equal(Decks.native("реч"), "reč");
    assert.equal(inLanguage("sr", Decks.howToSay), "Kako se kaže na ruskom");
    await R.switchDeck("sr-ru");
    S.setPref("latinFirst", false);
});

test("braces keep the words of the other language in their own script", async () => {
    S.setPref("latinFirst", true);
    try {
        assert.equal(Decks.primary("{мн.} паре ({деньги})"), "мн. pare (деньги)");
        assert.equal(Decks.native("сказать — то же, что {рећи}"), "сказать — то же, что reći");
        await R.switchDeck("ru-sr");
        assert.equal(Decks.native("{на мой взгляд} = по мом мишљењу"), "на мой взгляд = po mom mišljenju");
        assert.equal(Decks.native("{живот} или {жизнь}?"), "живот ili жизнь?");
        assert.equal(Decks.native("{живо́т} или {жизнь}?"), "живо́т ili жизнь?", "stress marks stay with the Russian");
        assert.equal(Decks.native("обући нешто на себе — {наде́ть пальто́}"), "obući nešto na sebe — наде́ть пальто́");
        assert.equal(Decks.primary("{ген}. взгля́да"), "gen. взгля́да");
        assert.equal(Decks.native("{ничего"), "{ničego", "an unclosed brace is text");
        S.setPref("latinFirst", false);
        assert.equal(Decks.native("{на мой взгляд} = по мом мишљењу"), "на мой взгляд = по мом мишљењу");
        assert.equal(Decks.primary("{ген}. взгля́да"), "ген. взгля́да");
        // The words of a comparison in braces of its translation are found as its own headwords.
        const SC = await import("../v223/search.js");
        const cmp = R.word("cmp:живот-жизнь");
        const hits = SC.run([SC.index(Decks.current(), [cmp])], { learn: "ru", dir: "ru" }, "жизнь").flatMap(x => x.hits);
        assert.deepEqual(hits, ["ru-sr:cmp:живот-жизнь"]);
    } finally {
        await R.switchDeck("sr-ru");
        S.setPref("latinFirst", false);
    }
});

// Decks with English translations over the cards the app carries in any case: their own assets
// may not be built yet.
const srEn = { id: "sr-en", target: "sr", native: "en", words: "words.json", grammar: "" };
const ruEn = { id: "ru-en", target: "ru", native: "en", words: "words-ru-sr.json", grammar: "" };

async function withEnglish(f) {
    const decks = Decks.all;
    const ui = JSON.parse(readFileSync(resolve(WEB, R.ASSETS, "ui.json"), "utf-8"));
    Decks.init([srRu, ruSr, srEn, ruEn], ui);
    try {
        await f();
    } finally {
        await R.switchDeck("sr-ru");
        Decks.init(decks, ui);
        S.setPref("latinFirst", false);
    }
}

test("a first start in a browser in another language learns Serbian with English", async () => {
    await withEnglish(() => {
        assert.equal(Decks.guess(["ru-RU"]), "sr-ru");
        assert.equal(Decks.guess(["sr-RS"]), "ru-sr");
        for (const l of ["en-US", "de", ""]) assert.equal(Decks.guess([l]), "sr-en", l);
        for (const l of ["uk-UA", "be-BY"]) assert.equal(Decks.guess([l]), "sr-ru", l);
    });
    const decks = Decks.all;
    Decks.init([srRu, ruSr], {});
    try {
        assert.equal(Decks.guess(["en-US"]), "sr-ru", "without English translations the first deck");
    } finally {
        Decks.init(decks, JSON.parse(readFileSync(resolve(WEB, R.ASSETS, "ui.json"), "utf-8")));
    }
});

test("the decks of one language learned share the progress and the place in the cards", async () => {
    await withEnglish(async () => {
        assert.equal(Decks.store("sr-en"), "sr-ru");
        assert.equal(Decks.store("ru-en"), "ru-sr");
        R.resetAll();
        R.step(1);
        const sr = R.current();
        R.answer(sr, S.KNOWN);
        S.setPref("categories", ["L1", "L2"]);

        await R.switchDeck("sr-en");
        assert.equal(Decks.current(), srEn);
        assert.equal(S.prefs.currentKey, sr.key);
        assert.deepEqual(S.prefs.categories, ["L1", "L2"]);
        assert.equal(R.progress(R.word(sr.key)).phase, R.RECALL);
        const voda = R.word("вода");
        R.answer(voda, S.DONT_KNOW);

        await learn("ru");
        assert.equal(Decks.current(), ruEn);
        R.answer(R.word("дом"), S.KNOWN);
        await R.switchDeck("ru-sr");
        assert.equal(R.progress(R.word("дом")).phase, R.RECALL, "Russian with Serbian shares it too");

        await R.switchDeck("sr-ru");
        assert.equal(R.progress(R.word("вода")).state, S.DONT_KNOW);
        assert.ok(![...storage.keys()].some(k => k.startsWith("sr-en.") || k.startsWith("ru-en.")));
        assert.ok(!Object.keys(JSON.parse(storage.get("reci.prefs"))).some(k => k.startsWith("sr-en.") || k.startsWith("ru-en.")));
        S.setPref("categories", ["L3", "L4", "X:phrase", "X:compare", "X:note"]);
    });
});

test("Serbian words in English text follow the script setting, Russian ones do not", async () => {
    await withEnglish(async () => {
        const note = "«да» + present tense: хоћу да идем";
        S.setPref("latinFirst", true);
        assert.equal(Decks.native(note), note, "Russian translations stay in Cyrillic");
        await R.switchDeck("sr-en");
        assert.ok(Decks.hasSerbian());
        assert.equal(Decks.native(note), "«da» + present tense: hoću da idem");
        assert.equal(Decks.primary("кућа"), "kuća");
        await R.switchDeck("ru-en");
        assert.equal(Decks.native("«дом» is a house"), "«дом» is a house");
        assert.equal(Decks.primary("дом"), "дом");
    });
});

test("a verb links its aspect from the grammar line and no longer the present tense", () => {
    const verb = R.word("погинути");
    assert.equal(R.inlineLinkFor(verb), "aspect");
    assert.deepEqual(R.linksFor(verb), []);
    assert.equal(R.inlineLinkFor(R.word("бити")), null);
    // бити has a table of forms, which links its topics.
    assert.deepEqual(R.linksFor(R.word("бити")), []);
    assert.equal(R.verbTableOf(R.verbFormsOf(R.word("бити")), R.word("бити"))[0].topic, "biti");
    assert.equal(R.inlineLinkFor(R.word("кућа")), null);
});

test("an adjective with a table of forms links its topics from the table, one without from its card", () => {
    assert.deepEqual(R.linksFor(R.word("нов")), []);
    assert.ok(R.adjFormsOf(R.word("нов")));
    const indecl = R.words.find(w => w.pos === "adj" && !R.adjFormsOf(w));
    assert.deepEqual(R.linksFor(indecl), ["adjectives", "comparison"], indecl.key);
});

test("search offers the letters of the language learned that the keyboard lacks", async () => {
    await withEnglish(async () => {
        assert.deepEqual(Decks.searchLetters().map(([a, l]) => [a, l.join("")]), [["ћирилица", "ђјљњћџ"], ["latinica", "čćđšž"]]);
        S.setPref("latinFirst", true);
        assert.deepEqual(Decks.searchLetters().map(([a]) => a), ["latinica", "ћирилица"]);
        S.setPref("latinFirst", false);
        await R.switchDeck("ru-sr");
        assert.deepEqual(Decks.searchLetters().map(([a, l]) => [a, l.join("")]), [["кириллица", "ёйщъыьэюя"]]);
    });
});

test("the hint and the letters of the search go by the pair picked there, the deck learned stays", async () => {
    await withEnglish(async () => {
        assert.deepEqual([Decks.searched().id, Decks.wordHint()], ["sr-ru", "реч, reč"]);
        const own = Decks.meaningHint();
        S.setPref("searchPair", "ru-en");
        assert.deepEqual([Decks.searched().id, Decks.current().id, Decks.wordHint()], ["ru-en", "sr-ru", "слово"]);
        assert.notEqual(Decks.meaningHint(), own);
        assert.deepEqual(Decks.searchLetters().map(([a]) => a), ["кириллица"]);
        S.setPref("searchPair", null);
        await R.switchDeck("ru-sr");
        assert.equal(Decks.searched().id, "ru-sr", "none picked: the search follows the deck learned");
    });
});

test("a deck without a reference links to no topic", async () => {
    await withEnglish(async () => {
        assert.deepEqual(R.formsLinksFor(R.word("кућа")), ["noun-f-a", "cases", "prepositions"]);
        assert.deepEqual(R.linksFor(R.word("кућа")), [], "a noun with a table links the topics from it");
        assert.deepEqual(R.linksFor(R.word("сафари")), ["noun-m", "prepositions"]);
        await R.switchDeck("sr-en");
        assert.deepEqual(R.topics, []);
        assert.ok(R.formsOf(R.word("кућа")));
        assert.deepEqual(R.formsLinksFor(R.word("кућа")), []);
        assert.deepEqual(R.linksFor(R.word("сафари")), []);
        assert.equal(R.inlineLinkFor(R.word("погинути")), null);
    });
});

// Whichever decks of decks.json have a reference: the test holds before and after a deck gets one.
test("every deck of decks.json has topics and links exactly when it has a reference", async () => {
    const decks = JSON.parse(readFileSync(resolve(WEB, R.ASSETS, "decks.json"), "utf-8"));
    assert.deepEqual(Decks.all.map(d => d.id), decks.map(d => d.id));
    try {
        for (const d of decks) {
            await R.switchDeck(d.id);
            assert.equal(R.topics.length > 0, !!d.grammar, d.id);
            const prep = R.words.find(w => w.pos === "prep");
            assert.equal(R.linksFor(prep).length > 0, !!d.grammar, `${d.id}: ${prep.key}`);
            if (d.target !== "sr") assert.equal(R.topic("biti"), undefined, `${d.id} never gets the Serbian reference`);
        }
    } finally {
        await R.switchDeck("sr-ru");
    }
});

test("a plural-only noun of the Serbian deck links the cases, not the masculine", () => {
    const w = R.word("наводници");
    assert.equal(w.gram, "мн.");
    assert.equal(R.formsOf(w), null);
    assert.deepEqual(R.linksFor(w), ["cases", "prepositions"]);
    assert.deepEqual(R.formsLinksFor(w), ["cases", "prepositions"]);
});

// A reference for a deck that teaches Russian, with every topic the rules may link to.
test("a deck that teaches Russian links the topics of its own reference", async () => {
    const { topics } = JSON.parse(readFileSync(resolve(WEB, "../tests/grammar-links.json"), "utf-8"));
    const reference = topics.ru.map(id => ({ id, group: "Группа", title: id, blocks: [] }));
    const decks = Decks.all, real = globalThis.fetch;
    const ui = JSON.parse(readFileSync(resolve(WEB, R.ASSETS, "ui.json"), "utf-8"));
    globalThis.fetch = async url => (url.endsWith("/grammar-ru-test.json") ? { ok: true, json: async () => reference } : real(url));
    Decks.init([srRu, { ...ruSr, grammar: "grammar-ru-test.json" }], ui);
    try {
        await R.switchDeck("ru-sr");
        assert.equal(R.topics.length, topics.ru.length);
        const card = key => {
            const w = R.word(key);
            return [R.inlineLinkFor(w), R.linksFor(w), R.hasTable(w) ? R.storedLinksFor(w) : null];
        };
        // A word with a table of forms links the topics of its forms from there.
        assert.deepEqual(card("идти"), ["aspect", ["motion"], ["motion"]]);
        assert.deepEqual(card("учиться"), ["aspect", ["reflexive"], ["reflexive"]]);
        assert.deepEqual(card("быть"), [null, [], ["byt", "past"]]);
        assert.deepEqual(card("стол"), [null, [], ["noun-m-n", "gen-plural"]]);
        assert.deepEqual(card("ночь"), [null, [], ["noun-f", "gen-plural"]]);
        assert.deepEqual(card("деньги"), [null, [], ["cases", "gen-plural"]]);
        assert.deepEqual(card("не"), [null, ["negation"], null]);
        assert.deepEqual(card("ли"), [null, ["questions"], null]);
        assert.deepEqual(card("мой"), [null, [], ["pronouns", "possessive"]]);
        assert.deepEqual(card("в"), [null, ["prepositions", "cases"], null]);
        assert.equal(R.formsOf(R.word("стол")), null, "the rules are those of Serbian");
    } finally {
        await R.switchDeck("sr-ru");
        Decks.init(decks, ui);
        globalThis.fetch = real;
    }
});

test("the texts of the English decks", async () => {
    await withEnglish(async () => {
        await R.switchDeck("sr-en");
        inLanguage("en", () => {
            assert.equal(Decks.shareText(), "NERodnaya rech: Serbian words for English speakers, cards with stress marks and examples. Free.");
            assert.equal(Decks.meaningHint(), "word in English");
        });
        assert.equal(Decks.accentSamples().length, 3);
        await R.switchDeck("ru-en");
        inLanguage("en", () => {
            assert.equal(Decks.shareText(), "NERodnaya rech: Russian words for English speakers, cards with stress marks and examples. Free.");
        });
        assert.equal(Decks.accentSamples().length, 2);
    });
});

test("English translations are found in Latin letters, as Serbian Latin is", async () => {
    const SC = await import("../v223/search.js");
    const ix = SC.index(srEn, [R.parse({ key: "реч", cyr: "реч", meanings: ["word", "speech"] }, srEn)]);
    // With «Перевод», which looks in the translations too.
    const found = (q, dir) => SC.run([ix], { learn: "sr", dir, inText: true }, q).map(s => s.lang + ":" + s.hits.join());
    assert.deepEqual(found("speech", "en"), ["en:sr-en:реч"]);
    assert.deepEqual(found("wor", "en"), ["en:sr-en:реч"]);
    assert.deepEqual(found("reč", "sr"), ["sr:sr-en:реч"], "Serbian Latin");
    assert.deepEqual(found("ре", "sr"), ["sr:sr-en:реч"]);
    assert.deepEqual(found("word", "sr"), [], "an English word is not a Serbian one");
    assert.deepEqual(found("reč", "en"), []);
});

test("a hidden word has its own meanings that do not give it away", () => {
    assert.deepEqual(R.word("пробудити").recall, ["разбудить", "проснуться (…)"]);
    assert.equal(R.word("мама").recall, undefined);
});

test("an alias star migrates offline and a star of another deck loads nothing",async () => {
    await R.switchDeck("sr-ru");
    storage.set("reci.progress",JSON.stringify({"валјда":{fav:true}}));
    const fetch = globalThis.fetch;
    let attempts = 0;
    globalThis.fetch = (path,...args) => {
        if (String(path).endsWith("words-sr-en.json")) { attempts++; throw Error("offline"); }
        return fetch(path,...args);
    };
    try {
        await R.load();
        assert.equal(R.starred(R.word("ваљда")),true);
        S.putProgress("absent-star",{...S.emptyProgress,favs:{en:true}});
        S.exportData();
        await R.load();
        assert.ok(R.word("ваљда"));
        assert.equal(attempts,0);
        assert.equal(R.word("absent-star"),undefined);
        assert.equal(S.getProgress("absent-star").favs.en,true);
    } finally { globalThis.fetch = fetch; }
});

const stars = JSON.parse(readFileSync(resolve(WEB, "../tests/pair-stars.json"), "utf-8"));
for (const c of stars.read) test("stars: " + c.name, () => {
    for (const [native, on] of Object.entries(c.stars)) assert.equal(S.starOf(c.record, native), on, native);
});
for (const c of stars.toggles) test("stars: " + c.name, () => {
    assert.deepEqual(S.withStar(c.record, c.native, !S.starOf(c.record, c.native)), c.expect);
});

test("the starred cards learned on their own in one pair are not those of the other",async () => {
    const {key, first, second} = stars.deck;
    await R.switchDeck(first);
    S.clearProgress();
    const categories = R.categories();
    R.toggleFav(R.word(key));
    await R.setCategories(["M:fav"],0);
    R.step(1);
    assert.equal(R.current()?.key,key);
    // The place in the cards is shared: the card on screen stays until the next one is drawn.
    await R.switchDeck(second);
    R.step(1);
    assert.equal(R.current()?.key,undefined);
    assert.equal(S.prefs.currentKey,null);
    await R.switchDeck(first);
    await R.setCategories(categories,0);
    S.clearProgress();
});

test("each pair of one language learned keeps its own favourites, the rest of the progress is shared",async () => {
    const {key, first, second, legacyKey} = stars.deck;
    const favourites = () => R.words.filter(w => R.inCategory(w,"M:fav")).map(w => w.key);
    await R.switchDeck(first);
    S.clearProgress();
    S.putProgress(legacyKey,{...S.emptyProgress,fav:true});
    R.toggleFav(R.word(key));
    R.setLearned(R.word(key),true);
    assert.deepEqual(favourites().sort(),[key,legacyKey].sort());
    await R.switchDeck(second);
    assert.equal(R.starred(R.word(key)),false);
    assert.equal(R.progress(R.word(key)).state,S.KNOWN);
    assert.deepEqual(favourites(),[legacyKey]);
    R.toggleFav(R.word(legacyKey));
    assert.deepEqual(favourites(),[]);
    R.toggleFav(R.word(key));
    assert.equal(R.counts().get("M:fav")?.[0],1);
    await R.switchDeck(first);
    assert.deepEqual(favourites().sort(),[key,legacyKey].sort());
    R.toggleFav(R.word(key));
    assert.deepEqual(favourites(),[legacyKey]);
    S.saveProgress();
    assert.deepEqual(JSON.parse(storage.get("reci.progress"))[key].favs,{ru:false,en:true});
    await R.switchDeck(second);
    assert.deepEqual(favourites(),[key]);
    await R.switchDeck(first);
    S.clearProgress();
});
