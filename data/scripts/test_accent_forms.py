"""The words accent_forms.py looks at in the forms of a card.

Run: cd data/scripts && python -m unittest test_accent_forms
"""
import json
import unicodedata
import unittest

import accent_forms
import accent_rest

MARKS = "\u0300\u0301\u0304\u030f\u0311"


class ListedTest(unittest.TestCase):
    def test_forms_after_their_labels(self):
        self.assertEqual(accent_forms.listed("мн. другари"), ["другари"])
        self.assertEqual(accent_forms.listed("ген. човека; мн. људи"), ["човека", "људи"])
        self.assertEqual(accent_forms.listed("ген. чизме; ген. мн. чизама"), ["чизме", "чизама"])

    def test_variants_after_one_label(self):
        self.assertEqual(accent_forms.listed("мн. браћа, браћо"), ["браћа", "браћо"])
        self.assertEqual(accent_forms.listed("мн. стручњаци/стручњака"), ["стручњаци", "стручњака"])

    def test_words_that_are_no_form_stay_out(self):
        self.assertEqual(accent_forms.listed("ж. предавачица"), [])
        self.assertEqual(accent_forms.listed("ген. пута; два пута"), ["пута"])
        self.assertEqual(accent_forms.listed("бежим, беже; сов. побећи"), [])
        self.assertEqual(accent_forms.listed("мн. два пута"), [])

    def test_every_card_formsacc_is_a_stressed_word_of_its_forms(self):
        for path in sorted((accent_forms.ROOT / "data" / "words").glob("*.jsonl")):
            for line in path.read_text(encoding="utf-8").splitlines():
                c = json.loads(line) if line.strip() else {}
                for a in c.get("formsAcc", []):
                    bare = unicodedata.normalize("NFC", "".join(ch for ch in unicodedata.normalize("NFD", a) if ch not in MARKS))
                    self.assertNotEqual(bare, a, c["key"])
                    self.assertIn(bare, accent_forms.listed(c["forms"]), c["key"])


class HeadwordTest(unittest.TestCase):
    # A syllabic l, which the check does not count, and two words that stay unstressed.
    EXCEPT = {"бицикл", "титл", "но", "сем"}

    def test_every_headword_keeps_the_rules_of_stress(self):
        lines = (accent_forms.ROOT / "data" / "accents.tsv").read_text(encoding="utf-8").splitlines()
        broken = [line for line in lines if not accent_rest.words_ok(line.split("\t")[1])]
        self.assertEqual({line.split("\t")[0] for line in broken} - self.EXCEPT, set())


if __name__ == "__main__":
    unittest.main()
