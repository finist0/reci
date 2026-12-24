import json
import unittest

import check_catalogue as check

SHARED = json.loads((check.ROOT / "tests" / "catalogue.json").read_text(encoding="utf-8"))
RAW = "https://raw.githubusercontent.com/ana/deck/"


class CheckCatalogueTest(unittest.TestCase):
    def test_the_published_catalogue_is_in_order(self):
        self.assertEqual(check.problems(json.loads(check.CATALOGUE.read_text(encoding="utf-8"))), [])

    def test_the_entries_the_apps_take_are_in_order(self):
        self.assertEqual(check.problems({"format": 1, "decks": SHARED["good"]}), [])

    # The apps drop these without a word.
    def test_every_entry_the_apps_drop_is_named(self):
        for case in SHARED["bad"]:
            entry = {k: v for k, v in {**SHARED["good"][0], **case["change"]}.items() if v is not None}
            with self.subTest(case["name"]):
                self.assertNotEqual(check.entry_problems(entry), [])

    def test_a_file_must_stay_the_one_checked(self):
        for file, right in {
            RAW + "0123456789abcdef0123456789abcdef01234567/a.apkg": True,
            RAW + "main/a.apkg": False,
            "https://github.com/ana/deck/releases/download/v1/a.apkg": True,
            "https://github.com/ana/deck/releases/download/latest/a.apkg": False,
            "https://github.com/ana/deck/releases/latest/download/a.apkg": False,
            "https://github.com/ana/deck/raw/main/a.apkg": False,
            "https://ankiweb.net/shared/downloadDeck/1": False,
        }.items():
            with self.subTest(file):
                self.assertEqual(check.file_problem(file) is None, right)

    def test_a_repeated_id_an_unknown_field_and_another_format_are_named(self):
        deck = SHARED["good"][2]
        self.assertEqual(check.problems({"format": 1, "decks": [deck, deck]}), ["sr-ru-hand: the id is taken"])
        self.assertEqual(check.entry_problems({**deck, "licnce": "MIT"}), ["unknown field: licnce"])
        self.assertEqual(len(check.problems({"format": 2, "decks": [deck]})), 1)


if __name__ == "__main__":
    unittest.main()
