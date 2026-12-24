import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path

import check_ru_stress as c

DUMP = [{"word": "жалкий", "forms": [{"form": "жа́лкая"}, {"form": "žálkaja", "tags": ["romanization"]}]},
        {"word": "замок", "forms": [{"form": "за́мок"}, {"form": "замо́к"}]},
        {"word": "мятеж", "forms": [{"form": "мяте́ж"}]},
        {"word": "метод", "senses": [{"tags": ["masculine"]}], "forms": [{"form": "ме́тод"}]},
        {"word": "метод", "senses": [{"tags": ["form-of", "genitive"]}], "forms": [{"form": "мето́д"}]},
        {"word": "здоровый", "senses": [{}], "forms": [{"form": "здоро́вый"}, {"form": "здоро́ва"}]},
        {"word": "здорова", "forms": [{"form": "здорова́"}]},
        {"word": "сад", "senses": [{}], "forms": [{"form": "са́ду"}, {"form": "в саду́", "tags": ["locative"]}]},
        {"word": "край", "forms": [{"form": "кра́ю"}]},
        {"word": "кое-что", "forms": [{"form": "ко́е-что́"}]}]


class Stress(unittest.TestCase):
    def compare(self, card, allowed=(), dump=DUMP):
        with tempfile.TemporaryDirectory() as d:
            paths = Path(d, "ru.jsonl"), Path(d, "cards.jsonl")
            for path, rows in zip(paths, (dump, [{"key": "k", **card}])):
                path.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
            return c.compare(paths[0], [paths[1]], allowed)

    def check(self, card, allowed=()):
        return [(w, right) for _, _, w, right in self.compare(card, allowed)[0]]

    def test_every_text_of_a_card_is_compared(self):
        for card in ({"acc": "жалка́я"}, {"note": "то је {жалка́я}"}, {"examples": [{"ru": "[Жалка́я] попытка"}]},
                     {"related": [{"ru": "жалка́я", "sr": "јадна"}]}):
            self.assertEqual(self.check(card), [("жалка́я", ["жа́лкая"])])

    def test_right_and_unknown_words_pass(self):
        self.assertEqual(self.check({"note": "жа́лкая, за́мок, замо́к, хемингуэ́й, жалкая", "was": ["мятёж"]}), [])

    def test_a_secondary_stress_may_be_left_out(self):
        self.assertEqual(self.check({"note": "ко́е-что́, кое-что́"}), [])
        self.assertEqual([w for w, _ in self.check({"note": "ко́е-что"})], ["ко́е-что"])

    def test_a_word_of_the_card_needs_its_own_stress(self):
        for card in ({"acc": "мето́д"}, {"syn": ["мето́д"]}, {"ant": ["мето́д"]}, {"related": [{"ru": "мето́д", "sr": "метод"}]}):
            self.assertEqual(self.check(card), [("мето́д", ["ме́тод"])])
        self.assertEqual(self.check({"note": "нема {мето́д}", "examples": [{"ru": "много [мето́д]"}]}), [])
        self.assertEqual(self.check({"related": [{"ru": "много мето́д", "sr": "много метода"}]}), [])

    def test_the_forms_of_a_card_are_those_of_its_headword(self):
        self.assertEqual(self.check({"key": "здоровый", "forms": "здорова́"}), [("здорова́", ["здоро́ва"])])
        self.assertEqual(self.check({"key": "здоровый", "note": "здорова́"}), [])
        self.assertEqual(self.check({"key": "сад", "forms": "са́ду, у {саду́}"}), [])

    def test_e_and_yo_are_told_apart(self):
        self.assertEqual(self.check({"note": "мятёж"}), [("мятёж", ["мяте́ж"])])

    def test_a_compound_is_compared_by_its_parts(self):
        self.assertEqual(self.check({"note": "мето́д-мяте́ж, ме́тод-мяте́ж"}), [])
        self.assertEqual([w for w, _ in self.check({"note": "ме́тод-мя́теж"})], ["ме́тод-мя́теж"])

    def test_the_words_the_dump_lacks_are_listed(self):
        self.assertEqual(self.compare({"note": "хемингуэ́й, жа́лкая"})[1], [("cards.jsonl", "k", "хемингуэ́й")])

    def test_a_dump_without_the_words_fails(self):
        for dump in ([], [{"word": "dog", "forms": [{"form": "dogs"}]}]):
            with self.assertRaises(ValueError):
                self.compare({"note": "жа́лкая"}, dump=dump)
        with tempfile.TemporaryDirectory() as d, self.assertRaises(OSError):
            c.compare(Path(d, "none.jsonl"), [], ())

    def test_run_tells_whether_all_is_right(self):
        with tempfile.TemporaryDirectory() as d, contextlib.redirect_stdout(io.StringIO()) as out:
            dump, cards = Path(d, "ru.jsonl"), Path(d, "cards.jsonl")
            dump.write_text(json.dumps(DUMP[0]) + "\n", encoding="utf-8")
            for word, ok in (("жа́лкая", True), ("жалка́я", False)):
                cards.write_text(json.dumps({"key": "k", "note": word}) + "\n", encoding="utf-8")
                self.assertEqual(c.run(dump, [cards]), ok)
        self.assertIn("WRONG STRESS\tcards.jsonl\tk\tжалка́я", out.getvalue())

    def test_the_allowed_forms_pass(self):
        self.assertEqual([w for w, _ in self.check({"note": "краю́"})], ["краю́"])
        self.assertEqual(self.check({"note": "краю́"}, {"краю́"}), [])


if __name__ == "__main__":
    unittest.main()
