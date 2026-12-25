"""A build that would drop a card of the deck fails and names it (build_json.lost_cards, main).

Run: cd data/scripts && python -m unittest test_lost_cards   (the venv of data/requirements.txt)
"""
import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import build_json

BROTHER = {"key": "брат", "cyr": "брат", "pos": "noun", "gram": "м. р.", "forms": "", "anim": True, "meanings": ["брат"],
           "topic": "family", "rank": 1, "examples": [{"sr": "Мој [брат] ради.", "ru": "Мой брат работает."}]}
CITY = {"key": "град", "cyr": "град", "pos": "noun", "gram": "м. р.", "forms": "", "anim": False, "meanings": ["город"],
        "topic": "city", "rank": 2, "examples": [{"sr": "Велик [град].", "ru": "Большой город."}]}
CITY_EN = {"key": "град", "meanings": ["city"], "examples": [{"sr": "Велик [град].", "en": "A big city."}], "related": []}
BROTHER_EN = {"key": "брат", "meanings": ["brother"], "examples": [{"sr": "Мој [брат] ради.", "en": "My brother works."}],
              "related": []}
WORRIED = {"key": "озабоченный", "cyr": "озабоченный", "acc": "озабо́ченный", "pos": "adj", "gram": "", "forms": "",
           "meanings": ["забринут"], "topic": "emotions", "rank": 1, "note": "",
           "examples": [{"ru": "Он был [озабо́чен].", "sr": "Био је забринут."}]}
HOUSE = {"key": "дом", "cyr": "дом", "acc": "дом", "pos": "noun", "gram": "м. р.", "forms": "", "meanings": ["кућа"],
         "topic": "home", "rank": 2, "examples": [{"ru": "Наш [дом].", "sr": "Наша кућа."}]}


class LostCardsTest(unittest.TestCase):
    def build(self, deck, before, cards, en=None):
        """What stops the check of a deck that had the cards of before, or None: cards and en are its
        sources now."""
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            lines = lambda cards: "".join(json.dumps(c, ensure_ascii=False) + "\n" for c in cards)
            for name, content in (("words", cards), ("en", en or [])):
                (tmp / name).mkdir()
                (tmp / name / "a.jsonl").write_text(lines(content), encoding="utf-8")
            (tmp / "data").mkdir()
            (tmp / "data/removed-keys.tsv").write_text("град\tnot a word\n", encoding="utf-8")
            out = tmp / "words.json"
            out.write_text(json.dumps([{"key": c["key"]} for c in before]), encoding="utf-8")
            d = {k: v for k, v in build_json.DECKS[deck].items() if k != "tips"}
            if en is not None:
                d["en"] = tmp / "en"
            with mock.patch.multiple(build_json, ROOT=tmp, DECK=d, SRC=tmp / "words", OUT=out, check_stress=lambda paths: None), \
                    mock.patch("sys.argv", ["build_json.py", "--check"]), \
                    contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
                try:
                    build_json.main()
                except SystemExit as e:
                    return e.code
        return None

    def test_a_deck_that_keeps_its_cards_passes(self):
        self.assertIsNone(self.build("sr-ru", [BROTHER], [BROTHER, CITY]))
        self.assertIsNone(self.build("sr-en", [BROTHER], [BROTHER, CITY], [BROTHER_EN]), "a card that never had an English side")
        self.assertIsNone(self.build("ru-sr", [WORRIED, HOUSE], [WORRIED, HOUSE]))

    def test_a_refused_card_is_named_with_the_reason(self):
        said = self.build("sr-ru", [BROTHER, CITY], [{**BROTHER, "topic": "kin"}, CITY])
        self.assertIn("брат: bad topic 'kin'", said)
        # The Russian a Serbian translation quotes has no stress mark: found last, when the deck is made.
        said = self.build("ru-sr", [WORRIED, HOUSE], [{**WORRIED, "note": "није „{озабоченность}“"}, HOUSE])
        self.assertIn("озабоченный: stress missing or misplaced in the Russian 'озабоченность'", said)

    def test_the_list_of_removed_keys_does_not_excuse_a_refused_card(self):
        self.assertIn("град: bad topic", self.build("sr-ru", [BROTHER, CITY], [BROTHER, {**CITY, "topic": "town"}]))

    def test_a_new_card_that_is_refused_stops_the_build_too(self):
        self.assertIn("not built", self.build("sr-ru", [BROTHER], [BROTHER, {**CITY, "topic": "town"}]))

    def test_two_cards_of_one_key_stop_the_build(self):
        self.assertIn("not built", self.build("sr-ru", [BROTHER, CITY], [BROTHER, CITY, {**CITY, "meanings": ["крепость"]}]))

    def test_some_files_only_are_checked_and_never_built(self):
        with mock.patch("sys.argv", ["build_json.py", "--files", "a.jsonl"]), self.assertRaises(SystemExit) as stop:
            build_json.main()
        self.assertIn("--check", stop.exception.code)

    def test_an_english_side_that_no_longer_fits_is_named(self):
        for en, why in ([BROTHER_EN], "no English side"), ([BROTHER_EN, {**CITY_EN, "examples": []}], "examples changed"):
            self.assertIn(f"град: {why}", self.build("sr-en", [BROTHER, CITY], [BROTHER, CITY], en))
        self.assertIsNone(self.build("sr-en", [BROTHER, CITY], [BROTHER, CITY], [BROTHER_EN, {"key": "град", "skip": "why"}]))

    def test_a_card_gone_from_the_sources_needs_a_word_about_it(self):
        self.assertIn("брат: no card in the sources", self.build("sr-ru", [BROTHER, CITY], [CITY]))
        self.assertIsNone(self.build("sr-ru", [BROTHER, CITY], [BROTHER]), "removed-keys.tsv has it")
        self.assertIsNone(self.build("sr-ru", [BROTHER, CITY], [{**CITY, "was": ["брат"]}]))


if __name__ == "__main__":
    unittest.main()
