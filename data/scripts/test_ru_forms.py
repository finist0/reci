"""The forms of the Russian headwords in data/ru-forms.tsv (build_ru_forms.py), which the word index
of a deck teaching Russian opens cards by.

Run: cd data/scripts && python -m unittest test_ru_forms   (the venv of data/requirements.txt)
"""
import unittest
from pathlib import Path

TSV = Path(__file__).resolve().parents[1] / "ru-forms.tsv"


def cards_of():
    """Each form and the headwords it opens."""
    out = {}
    for line in TSV.read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            head, _pos, forms = line.split("\t")
            for f in [head] + forms.split():
                out.setdefault(f, set()).add(head)
    return out


class DerivedWordsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.cards = cards_of()

    def test_a_derived_word_without_a_card_opens_its_noun(self):
        self.assertEqual(self.cards["дьявольский"], {"дьявол"})
        self.assertEqual(self.cards["столового"], {"стол"})

    def test_a_form_of_another_card_opens_that_card_alone(self):
        for word, card in [("столовой", "столовая"), ("столовую", "столовая"), ("мастерской", "мастерская"),
                           ("сборной", "сборная")]:
            self.assertEqual(self.cards[word], {card}, word)

    def test_a_noun_known_only_as_an_adjective_or_a_participle_opens_by_its_forms(self):
        for card, stem in [("подчинённый", "подчинённ"), ("заключённый", "заключённ")]:
            for end in ["ого", "ому", "ым", "ом", "ая", "ой", "ую", "ые", "ых", "ыми"]:
                self.assertEqual(self.cards[stem + end], {card}, stem + end)
        for word in ["служащего", "служащему", "служащая", "служащие", "служащими"]:
            self.assertEqual(self.cards[word], {"служащий"}, word)
        # Neither the neuter nor other forms of the verb.
        for word in ["подчинённое", "заключил", "заключивший", "служил", "служивший"]:
            self.assertNotIn("подчинённый", self.cards.get(word, set()), word)
            self.assertNotIn("заключённый", self.cards.get(word, set()), word)
            self.assertNotIn("служащий", self.cards.get(word, set()), word)

    def test_a_form_of_the_table_opens_the_card_where_the_dictionary_has_none(self):
        # Under another headword (счастие, деньга), a participle, a noun said to have no plural.
        for word, card in [("счастьем", "счастье"), ("деньгами", "деньги"), ("кроссовками", "кроссовка"),
                           ("потрясающего", "потрясающий"), ("уверены", "уверенный"), ("ожерелий", "ожерелье")]:
            self.assertEqual(self.cards[word], {card}, word)

    def test_a_form_of_the_table_that_opens_a_card_already_opens_no_second_one(self):
        for word, card in [("поезжай", "поехать"), ("нулём", "нуль"), ("достигну", "достигнуть"), ("старше", "старший")]:
            self.assertEqual(self.cards[word], {card}, word)

    def test_a_first_name_is_no_form_of_a_verb(self):
        self.assertNotIn("маша", self.cards)

    def test_a_form_that_is_another_word_in_most_texts_opens_no_card(self):
        for word in ["клёв", "клёва"]:
            self.assertNotIn("клёвый", self.cards.get(word, set()), word)

    def test_the_short_forms_of_an_adjective_like_a_participle_open_it(self):
        for word in ["напряжённа", "напряжённы", "напряжён"]:
            self.assertIn("напряжённый", self.cards[word], word)

    def test_an_adverb_with_a_card_keeps_it_alone(self):
        # The adverb has no forms and so no line: the index opens its card by the headword.
        self.assertNotIn("абсурдно", self.cards)
        self.assertEqual(self.cards["абсурдный"], {"абсурд"})

    def test_comparatives_with_po_of_a_derived_word_are_left_out(self):
        self.assertEqual(self.cards["победнее"], {"бедный"})
        self.assertEqual(self.cards["пояснее"], {"ясный"})
        self.assertNotIn("постоловее", self.cards)


if __name__ == "__main__":
    unittest.main()
