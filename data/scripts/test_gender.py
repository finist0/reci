"""The gender of the Serbian translation that build_json marks on the nouns of the ru-sr deck.

Run: cd data/scripts && python -m unittest test_gender   (the venv of data/requirements.txt)
"""
import unittest

import build_json


class SerbianNounTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.cards = build_json.serbian_nouns()

    def head(self, meaning):
        return build_json.sr_noun(meaning, *self.cards)

    def test_a_one_word_meaning_is_the_noun(self):
        self.assertEqual(self.head("проблем"), ("проблем", "masc"))
        self.assertEqual(self.head("висина (човека)"), ("висина", "femn"))
        self.assertEqual(self.head("око"), ("око", "neut"))

    def test_a_phrase_takes_the_noun_after_its_adjectives(self):
        self.assertEqual(self.head("железничка станица"), ("станица", "femn"))
        self.assertEqual(self.head("дуга чарапа (женска)"), ("чарапа", "femn"))
        self.assertEqual(self.head("храна за животиње"), ("храна", "femn"))

    def test_a_head_without_a_card_is_not_skipped(self):
        for meaning in ("кутијица за накит", "кутијица накита", "чакља, трн"):
            self.assertIsNone(self.head(meaning)[1], meaning)

    def test_a_synonym_after_a_comma_is_not_the_head(self):
        self.assertNotEqual(self.head("допуна, додатак")[0], "додатак")
        self.assertEqual(self.head("шала, штос"), ("шала", "femn"))

    def test_a_noun_of_common_gender_has_none(self):
        for word in ("будала", "варалица", "скитница", "улизица", "избеглица"):
            self.assertIsNone(self.head(word)[1], word)

    def test_every_noun_of_common_gender_is_a_card(self):
        self.assertEqual(sorted(build_json.SR_COMMON_GENDER - set(self.cards[0])), [])


class LooksAlikeTest(unittest.TestCase):
    def test_cognates_look_alike(self):
        for sr, ru in (("проблем", "проблема"), ("бол", "боль"), ("кафа", "кофе"), ("година", "год"), ("химна", "гимн"),
                       ("доказ", "доказательство"), ("чоколада", "шоколад"), ("посета", "посещение")):
            self.assertTrue(build_json.looks_alike(sr, ru), f"{sr} {ru}")

    def test_a_few_common_letters_are_no_likeness(self):
        for sr, ru in (("чело", "лоб"), ("ред", "очередь"), ("казна", "наказание"), ("покушај", "попытка"), ("део", "доля")):
            self.assertFalse(build_json.looks_alike(sr, ru), f"{sr} {ru}")


if __name__ == "__main__":
    unittest.main()
