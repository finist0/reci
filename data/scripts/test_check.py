"""The checks a card passes before it goes into a deck (build_json.check).

Run: cd data/scripts && python -m unittest test_check   (the venv of data/requirements.txt)
"""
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


if __name__ == "__main__":
    unittest.main()
