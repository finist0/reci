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


if __name__ == "__main__":
    unittest.main()
