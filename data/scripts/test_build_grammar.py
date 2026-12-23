#!/usr/bin/env python3
"""Tests of build_grammar.py. Run: python3 -m unittest discover -s data/scripts -p 'test_*.py'"""
import json
import tempfile
import unittest
from pathlib import Path

import build_grammar as bg

ROOT = Path(__file__).resolve().parents[2]
SR_RU = {"id": "sr-ru", "target": "sr", "native": "ru"}
SR_EN = {"id": "sr-en", "target": "sr", "native": "en"}
RU_SR = {"id": "ru-sr", "target": "ru", "native": "sr"}
RU_EN = {"id": "ru-en", "target": "ru", "native": "en"}


def topic(tid, *blocks, title="Тема", group="Група"):
    return {"id": tid, "group": group, "title": title, "blocks": list(blocks)}


def p(text):
    return {"type": "p", "text": text}


def filler(deck, tid, *blocks, **kw):
    en = deck["native"] == "en"
    kw.setdefault("title", "T" if en else "Т")
    kw.setdefault("group", "G" if en else "Г")
    return topic(tid, *(blocks or [p("Text." if en else "Текст.")]), **kw)


def ref(deck, tid, *blocks, **kw):
    """A reference whose topic tid has these blocks: a full one for Serbian, which has a fixed
    list of topics, that topic alone for another language."""
    ids = bg.IDS.get(deck["target"], [tid])
    return [filler(deck, i, *blocks, **kw) if i == tid else filler(deck, i) for i in ids]


def errors(deck, *blocks, **kw):
    return bg.check(deck, ref(deck, "numbers", *blocks, **kw))


def sr_errors(deck, *blocks, **kw):
    return bg.check(deck, ref(deck, "alphabet", *blocks, **kw))


class Repository(unittest.TestCase):
    """The references in the repository."""

    def test_every_reference_is_valid_and_its_asset_up_to_date(self):
        files, errs, _ = bg.build(ROOT)
        self.assertEqual(errs, [])
        self.assertEqual(bg.stale(files, ROOT), [])

    def test_the_sr_ru_asset_keeps_its_name(self):
        files, _, _ = bg.build(ROOT)
        self.assertIn("grammar.json", files)
        sr_ru = next(d for d in bg.decks(ROOT) if d["id"] == "sr-ru")
        self.assertEqual(sr_ru["grammar"], "grammar.json")

    def test_every_deck_with_a_reference_has_a_source(self):
        for d in bg.decks(ROOT):
            if d["grammar"]:
                with self.subTest(d["id"]):
                    self.assertTrue((ROOT / bg.SRC / f"{d['id']}.json").exists())

    def test_the_topics_the_apps_link_to_are_in_the_serbian_list(self):
        for tid in bg.linked(ROOT)["sr"]:
            self.assertIn(tid, bg.IDS["sr"])

    def test_the_ios_app_carries_every_file_of_a_deck(self):
        project = (ROOT / "ios" / "project.yml").read_text(encoding="utf-8")
        for d in bg.decks(ROOT):
            for f in (d["words"], d["grammar"]):
                if f:
                    with self.subTest(f):
                        self.assertIn(f"assets/{f}\n", project)

    def test_the_web_app_keeps_every_reference_offline(self):
        sw = (ROOT / "web" / "sw-import.js").read_text(encoding="utf-8")
        for d in bg.decks(ROOT):
            if d["grammar"]:
                with self.subTest(d["grammar"]):
                    self.assertIn(f'"assets/{d["grammar"]}"', sw)


class Letters(unittest.TestCase):
    def test_a_clean_text_passes(self):
        self.assertEqual(errors(SR_RU, p("Слово {кућа|ом}, **жирно**.")), [])

    def test_latin_inside_serbian_braces(self):
        self.assertTrue(any("Latin" in e for e in errors(SR_RU, p("Слово {kuća}."))))

    def test_russian_letters_inside_serbian_braces(self):
        self.assertTrue(any("Russian-only" in e for e in errors(SR_RU, p("Слово {щука}."))))

    def test_serbian_letters_inside_russian_braces(self):
        self.assertTrue(any("Serbian-only" in e for e in errors(RU_SR, p("Реч {ја}."))))

    def test_serbian_letters_outside_braces_in_russian(self):
        self.assertTrue(any("outside braces" in e for e in errors(SR_RU, p("На «Који је датум?»"))))

    def test_russian_letters_outside_braces_in_serbian(self):
        for word in ("быть", "день", "яблоко", "юг", "мой"):
            with self.subTest(word):
                self.assertTrue(any("Russian letters outside" in e for e in errors(RU_SR, p(f"Реч {word}."))))

    def test_serbian_without_russian_letters_passes(self):
        self.assertEqual(errors(RU_SR, p("Руски глагол {бы́ть} нема облик „је“.")), [])

    def test_cyrillic_outside_braces_in_english(self):
        self.assertTrue(any("Cyrillic" in e for e in errors(SR_EN, p("The word кућа."))))
        self.assertTrue(any("Cyrillic" in e for e in errors(RU_EN, p("The word дом."))))

    def test_the_letter_table_of_the_alphabet_may_show_both_scripts(self):
        table = {"type": "table", "head": ["Cyr.", "Lat.", "Sound"], "rows": [["Ђ ђ", "Đ đ", "soft {ђ}"]]}
        self.assertEqual(sr_errors(SR_EN, table), [])
        self.assertTrue(any("Cyrillic" in e for e in errors(SR_EN, table)))

    def test_a_title_and_a_group_are_checked_too(self):
        self.assertTrue(any("title" in e for e in errors(SR_EN, p("Text."), title="Падежи", group="G")))
        self.assertTrue(any("group" in e for e in errors(SR_EN, p("Text."), title="T", group="Падежи")))
        self.assertTrue(any("Latin" in e for e in errors(SR_EN, p("Text."), title="The {kuća}", group="G")))
        self.assertEqual(errors(RU_SR, p("Текст."), title="Глагол {бы́ть}", group="Глаголи"), [])

    def test_unbalanced_braces(self):
        for s in ("Слово {кућа.", "Слово кућа}.", "Слово }кућа{."):
            with self.subTest(s):
                self.assertTrue(any("unbalanced" in e for e in errors(SR_RU, p(s))))


class RussianStress(unittest.TestCase):
    def test_a_russian_word_of_two_syllables_needs_a_mark(self):
        self.assertTrue(any("no stress mark on 'молоко'" in e for e in errors(RU_SR, p("Реч {молоко}."))))

    def test_marked_words_one_syllable_and_yo_pass(self):
        self.assertEqual(errors(RU_SR, p("{молоко́}, {дом}, {ещё}, {сестёр}, {я}")), [])

    def test_a_word_whose_stress_the_one_before_takes_passes(self):
        self.assertEqual(errors(RU_SR, p("{Его́ не́ было.}, {на́ ночь}, {не́ были}")), [])
        for s in ("{не было}", "{не́ было тепло}", "{никто́ было}"):
            with self.subTest(s):
                self.assertTrue(any("no stress mark" in e for e in errors(RU_SR, p(s))))

    def test_an_ending_is_not_a_word(self):
        self.assertEqual(errors(RU_SR, p("{-ов}, {-ешь}, {-ами}")), [])

    def test_a_stem_and_its_ending_are_one_word(self):
        self.assertEqual(errors(RU_SR, p("{кни́г|ами}")), [])
        self.assertTrue(any("no stress mark" in e for e in errors(RU_SR, p("{книг|ами}"))))

    def test_examples_of_a_russian_deck_need_marks(self):
        ex = {"type": "ex", "ru": "Я [читаю].", "sr": "Ја читам."}
        self.assertTrue(any("no stress mark on 'читаю'" in e for e in errors(RU_SR, ex)))

    def test_serbian_braces_are_not_checked_for_stress(self):
        self.assertEqual(errors(SR_RU, p("{млеко}")), [])


class Examples(unittest.TestCase):
    def test_an_example_has_the_two_languages_of_its_deck(self):
        self.assertEqual(errors(SR_EN, {"type": "ex", "sr": "[Кућа].", "en": "A house."}), [])
        self.assertEqual(errors(SR_RU, {"type": "ex", "sr": "[Кућа].", "ru": "Дом."}), [])
        self.assertEqual(errors(RU_EN, {"type": "ex", "ru": "[Дом].", "en": "A house."}), [])

    def test_an_example_with_another_language(self):
        for b in ({"type": "ex", "sr": "Кућа.", "ru": "Дом."}, {"type": "ex", "sr": "Кућа."},
                  {"type": "ex", "sr": "Кућа.", "en": "House.", "ru": "Дом."}):
            with self.subTest(b):
                self.assertTrue(any("an example has" in e for e in errors(SR_EN, b)))

    def test_the_letters_of_both_lines(self):
        self.assertTrue(any("Latin" in e for e in errors(SR_EN, {"type": "ex", "sr": "Kuća.", "en": "A house."})))
        self.assertTrue(any("Cyrillic" in e for e in errors(SR_EN, {"type": "ex", "sr": "Кућа.", "en": "A кућа."})))
        self.assertTrue(any("Russian letters" in e for e in errors(RU_SR, {"type": "ex", "ru": "Я [чита́ю].", "sr": "Я читаю."})))

    def test_no_braces_in_an_example(self):
        self.assertTrue(any("braces" in e for e in errors(SR_EN, {"type": "ex", "sr": "{Кућа}.", "en": "A house."})))
        self.assertTrue(any("braces" in e for e in errors(SR_EN, {"type": "ex", "sr": "Кућа.", "en": "A {house}."})))


class Topics(unittest.TestCase):
    def test_a_full_serbian_reference_passes(self):
        self.assertEqual(bg.check(SR_RU, ref(SR_RU, "alphabet")), [])
        self.assertEqual(bg.check(SR_EN, ref(SR_EN, "alphabet")), [])

    def test_a_missing_and_an_unknown_topic(self):
        topics = [topic(i, p("Текст.")) for i in bg.IDS["sr"][1:]] + [topic("extra", p("Текст."))]
        errs = bg.check(SR_RU, topics)
        self.assertIn("missing topic alphabet", errs)
        self.assertIn("unknown topic extra", errs)

    def test_a_topic_twice(self):
        topics = [topic(i, p("Текст.")) for i in bg.IDS["sr"]] + [topic("stress", p("Текст."))]
        self.assertIn("topic stress twice", bg.check(SR_RU, topics))

    def test_a_language_with_no_list_needs_the_topics_the_apps_link_to(self):
        de_ru = {"id": "de-ru", "target": "de", "native": "ru"}
        errs = bg.check(de_ru, [topic("aspect", p("Текст."))], linked=["aspect", "motion"])
        self.assertEqual(errs, ["missing topic motion, the apps link to it"])

    def test_the_shape_of_the_blocks(self):
        errs = errors(SR_RU, {"type": "quote", "text": "x"}, {"type": "p"},
                      {"type": "table", "head": ["a", "b"], "rows": [["1"]]})
        self.assertTrue(any("bad block type 'quote'" in e for e in errs))
        self.assertTrue(any("missing text" in e for e in errs))
        self.assertTrue(any("row width 1 != head width 2" in e for e in errs))

    def test_a_topic_without_a_title(self):
        self.assertTrue(any("missing title" in e for e in errors(SR_RU, p("Текст."), title="")))


class Translation(unittest.TestCase):
    def original(self):
        return [topic("cases", p("Падеж {кућ|е}."), {"type": "ex", "sr": "Прво.", "ru": "1"},
                      {"type": "ex", "sr": "Друго.", "ru": "2"})]

    def test_a_faithful_translation_has_no_differences(self):
        en = [topic("cases", p("Case {кућ|е}."), {"type": "ex", "sr": "Прво.", "en": "1"},
                    {"type": "ex", "sr": "Ново.", "en": "new"}, {"type": "ex", "sr": "Друго.", "en": "2"})]
        self.assertEqual(bg.differences(self.original(), en, "sr"), [])

    def test_a_missing_example_a_reordered_one_and_a_new_fragment(self):
        en = [topic("cases", p("Case {кућ|ом}."), {"type": "ex", "sr": "Друго.", "en": "2"},
                    {"type": "ex", "sr": "Прво.", "en": "1"})]
        found = bg.differences(self.original(), en, "sr")
        self.assertIn("cases: no example 'Друго.' in this order", found)
        self.assertIn("cases: {кућ|ом} is not in the original", found)

    def test_a_dropped_example(self):
        en = [topic("cases", p("Case {кућ|е}."), {"type": "ex", "sr": "Прво.", "en": "1"})]
        self.assertEqual(bg.differences(self.original(), en, "sr"), ["cases: no example 'Друго.'"])


class Build(unittest.TestCase):
    """build() against a throwaway checkout."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / bg.ASSETS).mkdir(parents=True)
        (self.root / bg.SRC).mkdir(parents=True)

    def tearDown(self):
        self.tmp.cleanup()

    def decks(self, *decks):
        (self.root / bg.ASSETS / "decks.json").write_text(json.dumps(list(decks)))

    def source(self, deck, topics):
        (self.root / bg.SRC / f"{deck}.json").write_text(json.dumps(topics, ensure_ascii=False), encoding="utf-8")

    def test_each_deck_with_a_file_gets_its_asset(self):
        self.decks({**RU_SR, "words": "w.json", "grammar": "grammar-ru-sr.json"},
                   {**RU_EN, "words": "w2.json", "grammar": ""})
        ru_sr = ref(RU_SR, "aspect", p("Текст {вид}."))
        self.source("ru-sr", ru_sr)
        self.source("ru-en", ref(RU_EN, "aspect", p("Text {вид} here.")))
        files, errs, _ = bg.build(self.root)
        self.assertEqual(errs, [])
        self.assertEqual(list(files), ["grammar-ru-sr.json"])
        self.assertEqual(files["grammar-ru-sr.json"], bg.dump(ru_sr))

    def test_a_source_of_a_deck_without_a_reference_is_still_checked(self):
        self.decks({**RU_EN, "words": "w.json", "grammar": ""})
        self.source("ru-en", [topic("aspect", p("Text дом."), title="T", group="G")])
        _, errs, _ = bg.build(self.root)
        self.assertTrue(any(e.startswith("ru-en: ") and "Cyrillic" in e for e in errs))

    def test_the_linked_topics_are_asked_for_when_the_reference_is_on(self):
        de_ru = {"id": "de-ru", "target": "de", "native": "ru", "words": "w.json"}
        (self.root / bg.LINKS).parent.mkdir()
        (self.root / bg.LINKS).write_text(json.dumps({"topics": {"de": ["aspect", "motion"]}}))
        self.source("de-ru", [topic("aspect", p("Текст."))])
        for grammar, expected in (("", []), ("g.json", ["de-ru: missing topic motion, the apps link to it"])):
            with self.subTest(grammar):
                self.decks({**de_ru, "grammar": grammar})
                self.assertEqual(bg.build(self.root)[1], expected)

    def test_a_deck_with_a_reference_and_no_source(self):
        self.decks({**RU_SR, "words": "w.json", "grammar": "grammar-ru-sr.json"})
        _, errs, _ = bg.build(self.root)
        self.assertEqual(errs, ["ru-sr: no data/grammar/ru-sr.json"])

    def test_a_stale_or_missing_asset(self):
        self.decks({**RU_SR, "words": "w.json", "grammar": "grammar-ru-sr.json"})
        self.source("ru-sr", [topic("aspect", p("Текст."))])
        files, _, _ = bg.build(self.root)
        self.assertEqual(bg.stale(files, self.root), ["grammar-ru-sr.json"])
        (self.root / bg.ASSETS / "grammar-ru-sr.json").write_bytes(files["grammar-ru-sr.json"])
        self.assertEqual(bg.stale(files, self.root), [])
        (self.root / bg.ASSETS / "grammar-ru-sr.json").write_bytes(b"[]")
        self.assertEqual(bg.stale(files, self.root), ["grammar-ru-sr.json"])

    def test_a_translation_is_compared_with_its_original(self):
        self.decks({**SR_RU, "words": "w.json", "grammar": "grammar.json"},
                   {**SR_EN, "words": "w2.json", "grammar": "grammar-sr-en.json"})
        ru = [topic(i, p("Текст.")) for i in bg.IDS["sr"]]
        ru[0]["blocks"].append({"type": "ex", "sr": "Прво.", "ru": "1"})
        en = [topic(i, p("Text."), title="T", group="G") for i in bg.IDS["sr"]]
        self.source("sr-ru", ru)
        self.source("sr-en", en)
        files, errs, notes = bg.build(self.root, verbose=True)
        self.assertEqual(errs, [])
        self.assertEqual(sorted(files), ["grammar-sr-en.json", "grammar.json"])
        self.assertIn("  sr-en: alphabet: no example 'Прво.'", notes)

    def test_bad_json(self):
        self.decks({**RU_SR, "words": "w.json", "grammar": "grammar-ru-sr.json"})
        (self.root / bg.SRC / "ru-sr.json").write_text("[{")
        _, errs, _ = bg.build(self.root)
        self.assertEqual(len(errs), 1)
        self.assertTrue(errs[0].startswith("ru-sr: "))


if __name__ == "__main__":
    unittest.main()
