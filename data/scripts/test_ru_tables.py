#!/usr/bin/env python3
"""Tests of build_ru_tables.py: the shape and the stress of every row of the committed
forms-ru.json, its headwords against the cards, and the rules on small entries of the dump."""

import json
import unittest

import build_ru_tables as b

A = b.ACUTE


def entry(word, pos, rows, head=(), classes=()):
    """An entry as the dump writes it: rows, (form, tags) of its table; head, those before it."""
    forms = [{"form": f, "tags": t.split()} for f, t in head]
    forms += [{"form": c, "tags": ["class"], "source": "declension"} for c in classes]
    forms += [{"form": f, "tags": t.split(), "source": "declension"} for f, t in rows]
    return {"word": word, "pos": pos, "forms": forms}


def cases(number, *forms):
    return [(f, f"{c} {number}") for c, f in zip(b.CASES, forms) if f]


class Asset(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.words = json.loads(b.OUT.read_text(encoding="utf-8"))["words"]
        cls.cards = {w["key"]: w for w in json.loads(b.DECK.read_text(encoding="utf-8"))}

    def test_every_row_has_its_cells_and_every_form_one_stress(self):
        for key, e in self.words.items():
            for row, value in e.items():
                if row != "note":
                    self.assertTrue(b.sound(row, value), f"{key} {row}: {value}")

    def test_every_table_has_a_card_whose_word_it_declines(self):
        for key, e in self.words.items():
            w = self.cards.get(key)
            self.assertIsNotNone(w, key)
            if w["pos"] in ("noun", "adj"):
                first = (e.get("sg") or e.get("m") or e["pl"]).split()[0]
                self.assertTrue(b.same_stress(first, w.get("acc") or w["cyr"]), f"{key}: {first}")

    def test_every_note_has_its_example(self):
        for key, e in self.words.items():
            self.assertIn(e.get("note"), {None, *b.LANG["notes"]}, key)

    def test_every_entry_stands_on_a_line_of_its_own(self):
        lines = b.OUT.read_text(encoding="utf-8").splitlines()
        self.assertEqual(sum(line.startswith('  "') for line in lines), len(self.words))

    def test_every_fix_names_a_card(self):
        for key in b.read_fixes():
            self.assertIn(key, self.cards)


class Rules(unittest.TestCase):
    def test_one_stress_a_form(self):
        self.assertTrue(b.sound("comp", f"добре{A}е"))
        self.assertTrue(b.sound("ger", "ждав"))
        self.assertTrue(b.sound("comp", "тяжёлее"))
        for wrong in ("добрее", f"до{A}бре{A}е", f"тяжёле{A}е"):
            self.assertFalse(b.sound("comp", wrong), wrong)
        self.assertFalse(b.sound("sg", "дом дома дому"))

    def test_a_noun_takes_the_entry_of_its_stress(self):
        castle = entry("замок", "noun", cases("singular", f"за{A}мок", f"за{A}мка", f"за{A}мку", f"за{A}мок", f"за{A}мком", f"за{A}мке"),
                       head=[(f"за{A}мок", "canonical")])
        lock = {"key": "замок", "cyr": "замок", "acc": f"замо{A}к", "pos": "noun"}
        self.assertIsNone(b.entry(lock, castle))
        self.assertEqual(b.entry({**lock, "acc": f"за{A}мок"}, castle),
                         {"sg": f"за{A}мок за{A}мка за{A}мку за{A}мок за{A}мком за{A}мке"})

    def test_a_marked_form_gives_way_to_another_but_not_to_none(self):
        port = f"по{A}рт"
        d = entry("порт", "noun", cases("plural", f"порта{A}", f"порто{A}в", f"порта{A}м", f"порта{A}", f"порта{A}ми", f"порта{A}х")
                  + [(f"по{A}рты", "nominative plural")], head=[(port, "canonical"), (f"порта{A}^*", "nominative plural")])
        w = {"key": "порт", "cyr": "порт", "pos": "noun"}
        self.assertEqual(b.entry(w, d)["pl"].split()[0], f"по{A}рты")
        self.assertEqual(b.entry(w, d)["pl"].split()[3], f"порта{A}")

    def test_dated_forms_and_participles_stay_out(self):
        d = entry("тьма", "noun", cases("singular", "тьма", "тьмы", "тьме", "тьму", f"тьмо{A}ю", "тьме"))
        d["forms"][4]["tags"].append("dated")
        self.assertEqual(b.entry({"key": "тьма", "cyr": "тьма", "pos": "noun"}, d), {"sg": "тьма тьмы тьме тьму - тьме"})

    def test_the_locative_loses_its_preposition(self):
        d = entry("ад", "noun", cases("singular", "ад", f"а{A}да", f"а{A}ду", "ад", f"а{A}дом", f"а{A}де") + [(f"в аду{A}", "locative singular")])
        self.assertEqual(b.entry({"key": "ад", "cyr": "ад", "pos": "noun"}, d)["sg"].split()[6], f"аду{A}")

    def test_the_forms_the_card_names_choose_between_two_words(self):
        w = {"forms": f"{{мн}}. по{A}воды"}
        reins, reasons = {"pl": f"пово{A}дья"}, {"pl": f"по{A}воды"}
        self.assertEqual(b.choose([reins, reasons], w, {}), reasons)
        self.assertIsNone(b.choose([reins, reasons], {}, {}), "nothing to choose by")
        self.assertEqual(b.choose([reins, reasons], {}, {"entry": "1"}), reins)


if __name__ == "__main__":
    unittest.main()
