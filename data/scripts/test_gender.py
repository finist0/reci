"""The gender of the Serbian translation that build_json marks on the nouns of the ru-sr deck.

Run: cd data/scripts && python -m unittest test_gender   (the venv of data/requirements.txt)
"""
import unittest

import build_json

GENDERS = {"станица": "femn", "проблем": "masc", "кафе": "masc", "лампа": "femn", "џепна": None}
NOUN_ONLY = {"станица": True, "проблем": True, "кафе": False, "лампа": True, "џепна": True}


class SerbianNounTest(unittest.TestCase):
    def test_a_one_word_meaning_is_the_noun(self):
        self.assertEqual(build_json.sr_noun("проблем", GENDERS, NOUN_ONLY), ("проблем", "masc"))
        self.assertEqual(build_json.sr_noun("кафе (локал)", GENDERS, NOUN_ONLY), ("кафе", "masc"))

    def test_a_phrase_takes_its_first_noun(self):
        self.assertEqual(build_json.sr_noun("железничка станица", GENDERS, NOUN_ONLY), ("станица", "femn"))
        self.assertEqual(build_json.sr_noun("џепна лампа", GENDERS, NOUN_ONLY), ("џепна", None))

    def test_a_phrase_whose_first_noun_is_something_else_too_has_none(self):
        self.assertEqual(build_json.sr_noun("кафе и станица", GENDERS, NOUN_ONLY), (None, None))

    def test_the_sr_ru_cards_give_the_genders(self):
        genders, noun_only = build_json.serbian_nouns()
        self.assertEqual(genders["проблем"], "masc")
        self.assertEqual(genders["панда"], "masc")
        self.assertTrue(noun_only["проблем"])


if __name__ == "__main__":
    unittest.main()
