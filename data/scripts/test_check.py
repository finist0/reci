"""The checks a card passes before it goes into a deck (build_json.check).

Run: cd data/scripts && python -m unittest test_check   (the venv of data/requirements.txt)
"""
import json
import unittest

import build_json

WORDS = [{"sr": "терета̀на", "ru": "тренажёрный зал"}, {"sr": "тѐгови", "ru": "гантели"}]


def article(pos, note, related):
    return {"key": f"{pos}:x", "cyr": "В спортзале", "pos": pos, "rank": 1, "note": note, "related": related}


class ArticleCheckTest(unittest.TestCase):
    def test_a_note_that_lists_words_needs_no_text(self):
        self.assertEqual(build_json.check(article("note", "", WORDS)), [])

    def test_a_note_without_words_needs_its_text(self):
        self.assertEqual(build_json.check(article("note", "", [])), ["missing note"])
        self.assertEqual(build_json.check(article("note", " \n", [])), ["missing note"])
        self.assertEqual(build_json.check(article("note", "Текст.", [])), [])

    def test_a_comparison_always_needs_its_text(self):
        self.assertEqual(build_json.check(article("compare", "", WORDS)), ["missing note"])


def noun(**fields):
    return {"key": "брат", "cyr": "брат", "pos": "noun", "gram": "м. р.", "forms": "мн. браћа", "meanings": ["брат"],
            "topic": "family", "rank": 1, "examples": [{"sr": "Мој [брат] ради.", "ru": "Мой брат работает."}], **fields}


class AnimacyCheckTest(unittest.TestCase):
    def test_a_noun_says_whether_it_names_a_living_being(self):
        self.assertEqual(build_json.check(noun(anim=True)), [])
        self.assertEqual(build_json.check(noun(anim=False)), [])

    def test_a_noun_without_its_animacy_is_refused(self):
        self.assertEqual(build_json.check(noun()), ['noun without "anim": true for a living being, false otherwise'])
        self.assertEqual(build_json.check(noun(anim="yes")), ['noun without "anim": true for a living being, false otherwise'])

    def test_only_a_noun_has_animacy(self):
        verb = {**noun(anim=True), "pos": "verb", "gram": "несов."}
        self.assertEqual(build_json.check(verb), ['"anim" on a card that is not a noun'])


class LevelTest(unittest.TestCase):
    """The levels go by position in the frequency order; a card added later names its own."""

    def levels(self, cards):
        build_json.set_levels(cards)
        return {c["key"]: c["level"] for c in cards}

    def deck(self):
        return [{"key": f"w{i}", "pos": "noun", "rank": i} for i in range(build_json.LEVEL_BOUNDS[-1] + 2)]

    def test_the_levels_change_at_the_bounds(self):
        levels = self.levels(self.deck())
        for level, bound in enumerate(build_json.LEVEL_BOUNDS, 1):
            self.assertEqual((levels[f"w{bound - 1}"], levels[f"w{bound}"]), (level, level + 1))

    def test_a_card_with_its_own_level_moves_no_other_card(self):
        before = self.levels(self.deck())
        added = [{"key": f"new{i}", "pos": "num", "rank": i, "level": 3} for i in range(20)]
        after = self.levels(sorted(self.deck() + added, key=lambda c: (c["rank"], c["key"])))
        self.assertEqual({k: v for k, v in after.items() if k in before}, before)
        self.assertEqual({after[c["key"]] for c in added}, {3})

    def test_phrases_have_no_level_and_take_no_slot(self):
        before = self.levels(self.deck())
        after = self.levels([{"key": "p", "pos": "phrase", "rank": 0}] + self.deck())
        self.assertEqual(after.pop("p"), 0)
        self.assertEqual(after, before)

    def test_only_a_level_of_words_is_accepted(self):
        self.assertEqual(build_json.check(noun(anim=True, level=5)), [])
        for level in (0, 6, "3"):
            self.assertEqual(build_json.check(noun(anim=True, level=level)), [f"level {level!r} is not one of a word"])


class WasCheckTest(unittest.TestCase):
    """A card names in "was" the keys of cards merged into it; the apps move their progress."""

    def test_a_merged_key_is_gone_from_the_deck(self):
        words = {"инјекција": {"key": "инјекција", "was": ["ињекција"]}}
        self.assertEqual(build_json.check_was(words), 0)
        words["ињекција"] = {"key": "ињекција"}
        self.assertEqual(build_json.check_was(words), 1)

    def test_a_merged_key_goes_to_one_card(self):
        words = {"а": {"key": "а", "was": ["в"]}, "б": {"key": "б", "was": ["в"]}}
        self.assertEqual(build_json.check_was(words), 1)

    def test_was_is_a_list_of_keys(self):
        self.assertEqual(build_json.check_was({"а": {"key": "а", "was": "в"}}), 1)
        self.assertEqual(build_json.check_was({"а": {"key": "а", "was": [""]}}), 1)


def ru_card(note="", forms="", **fields):
    """A card of the deck for Serbs as mark_languages() leaves it: its Russian quotes braced."""
    return {"key": "живот", "cyr": "живот", "pos": "noun", "meanings": ["стомак"], "note": note, "forms": forms,
            "examples": [{"ru": "У меня болит [живо́т].", "sr": "Боли ме стомак."}], "related": [], **fields}


class QuoteCheckTest(unittest.TestCase):
    """Every Russian word of two syllables or more that a card for Serbs quotes carries its stress."""

    def test_a_stressed_quote_passes(self):
        for note in ["лажни пријатељ: {живо́т} није живот", "{что ты де́лаешь}? - шта радиш?", "{ещё} и {всё}",
                     "{кому́-то}, {по-ру́сски}", "без наглашених: {в дом}"]:
            self.assertEqual(build_json.quote_errors(ru_card(note)), [], note)

    def test_a_bare_quote_is_refused(self):
        self.assertEqual(build_json.quote_errors(ru_card("+ инстр.: {заниматься спо́ртом}")),
                         ["stress missing or misplaced in the Russian 'заниматься' of '+ инстр.: {заниматься спо́ртом}'"])
        self.assertTrue(build_json.quote_errors(ru_card("", meanings=["{живот} или {жизнь}?"])))
        self.assertTrue(build_json.quote_errors(ru_card("", examples=[{"ru": "[Я]", "sr": "{пожалуйста}"}])))
        self.assertTrue(build_json.quote_errors(ru_card("", related=[{"ru": "дом", "sr": "кућа — {домашний}"}])))
        self.assertTrue(build_json.quote_errors(ru_card("", tips=["{здравствуйте}"])))
        self.assertTrue(build_json.quote_errors({**ru_card(""), "pos": "note", "cyr": "Ићи: {идти} или {е́хать}"}))

    def test_a_misplaced_or_double_mark_is_refused(self):
        self.assertTrue(build_json.quote_errors(ru_card("{рабо́́та}")))
        self.assertTrue(build_json.quote_errors(ru_card("{ры́ба́}")))
        self.assertTrue(build_json.quote_errors(ru_card("{ещё́}")))

    def test_endings_prefixes_and_proclitic_prepositions_take_no_mark(self):
        for note in ["наставци {-ого} и {-его}", "не {полу}-, него примити", "{кое}-: говорник зна", "{обо мне}"]:
            self.assertEqual(build_json.quote_errors(ru_card(note)), [], note)

    def test_a_serbian_word_in_braces_is_refused(self):
        self.assertEqual(build_json.quote_errors(ru_card("у српском ж. р. {хемикалија}")),
                         ["Serbian word 'хемикалија' braced as Russian in 'у српском ж. р. {хемикалија}'"])
        # A Russian word spelt out in Serbian letters keeps the letters only Russian has.
        self.assertEqual(build_json.quote_errors(ru_card("чита се {об-ја́вить}")), [])

    def test_the_russian_of_forms_is_outside_the_braces(self):
        self.assertEqual(build_json.quote_errors(ru_card(forms="{ген}. живота́; {мн}. животы́")), [])
        self.assertEqual(build_json.quote_errors(ru_card(forms="живётся, жи́лось ({безлично})")), [])
        self.assertEqual(build_json.quote_errors(ru_card(forms="{ген}. шторма")),
                         ["stress missing or misplaced in the Russian 'шторма' of '{ген}. шторма'"])
        self.assertTrue(build_json.quote_errors(ru_card(forms="живётся (безлично)")))


class PhraseCheckTest(unittest.TestCase):
    """A phrase for Serbs gives its word-for-word Serbian translation after "дословно:"."""

    def errors(self, forms):
        return build_json.check_ru(ru_card(forms=forms, acc="живо́т", pos="phrase", gram="", topic="body"))

    def test_the_literal_translation_is_serbian(self):
        self.assertFalse([e for e in self.errors("дословно: качити резанце на уши") if "letters" in e])
        self.assertTrue([e for e in self.errors("дословно: вешать лапшу на уши") if "non-Serbian" in e])

    def test_serbian_before_it_is_refused(self):
        self.assertTrue([e for e in self.errors("ђак; дословно: ђак") if "non-Russian" in e])


class TipsTest(unittest.TestCase):
    """Each deck in the user's own language has a file of tips for its cards."""

    def setUp(self):
        self.deck = build_json.DECK

    def tearDown(self):
        build_json.DECK = self.deck

    def add(self, deck, *tips):
        build_json.DECK = build_json.DECKS[deck]
        words = {"дело": {"key": "дело"}}
        return build_json.add_tips(words, [json.dumps(t, ensure_ascii=False) for t in tips]), words

    def test_a_tip_goes_to_its_card(self):
        errs, words = self.add("ru-sr", {"key": "дело", "tip": "Как дела́? - Како си?"})
        self.assertEqual((errs, words["дело"]["tips"]), (0, ["Как дела́? - Како си?"]))

    def test_a_tip_without_its_card_is_refused(self):
        errs, words = self.add("ru-sr", {"key": "делать", "tip": "Шта радиш?"})
        self.assertEqual((errs, words["дело"]), (1, {"key": "дело"}))

    def test_a_serbian_tip_is_in_cyrillic(self):
        errs, words = self.add("ru-sr", {"key": "дело", "tip": "Kako si?"})
        self.assertEqual((errs, words["дело"]), (1, {"key": "дело"}))

    def test_the_english_decks_take_no_tips_of_these(self):
        self.assertTrue(all("tips" not in build_json.DECKS[d] for d in ("sr-en", "ru-en")))
        self.assertNotEqual(build_json.DECKS["sr-ru"]["tips"], build_json.DECKS["ru-sr"]["tips"])

if __name__ == "__main__":
    unittest.main()
