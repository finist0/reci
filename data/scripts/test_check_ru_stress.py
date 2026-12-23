import json
import tempfile
import unittest
from pathlib import Path

import check_ru_stress as c

DUMP = [{"word": "жалкий", "forms": [{"form": "жа́лкая"}, {"form": "žálkaja", "tags": ["romanization"]}]},
        {"word": "замок", "forms": [{"form": "за́мок"}, {"form": "замо́к"}]},
        {"word": "мятеж", "forms": [{"form": "мяте́ж"}]},
        {"word": "край", "forms": [{"form": "кра́ю"}]},
        {"word": "кое-что", "forms": [{"form": "ко́е-что́"}]}]


class Stress(unittest.TestCase):
    def check(self, card, allowed=()):
        with tempfile.TemporaryDirectory() as d:
            dump, cards = Path(d, "ru.jsonl"), Path(d, "cards.jsonl")
            for path, rows in ((dump, DUMP), (cards, [{"key": "k", **card}])):
                path.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
            return [(w, right) for _, _, w, right in c.mismatches(dump, [cards], allowed)]

    def test_every_text_of_a_card_is_compared(self):
        for card in ({"acc": "жалка́я"}, {"note": "то је {жалка́я}"}, {"examples": [{"ru": "[Жалка́я] попытка"}]},
                     {"related": [{"ru": "жалка́я", "sr": "јадна"}]}):
            self.assertEqual(self.check(card), [("жалка́я", ["жа́лкая"])])

    def test_right_and_unknown_words_pass(self):
        self.assertEqual(self.check({"note": "жа́лкая, за́мок, замо́к, хемингуэ́й, жалкая", "was": ["мятёж"]}), [])

    def test_a_secondary_stress_may_be_left_out(self):
        self.assertEqual(self.check({"note": "ко́е-что́, кое-что́"}), [])
        self.assertEqual([w for w, _ in self.check({"note": "ко́е-что"})], ["ко́е-что"])

    def test_the_allowed_forms_pass(self):
        self.assertEqual([w for w, _ in self.check({"note": "краю́"})], ["краю́"])
        self.assertEqual(self.check({"note": "краю́"}, {"краю́"}), [])


if __name__ == "__main__":
    unittest.main()
