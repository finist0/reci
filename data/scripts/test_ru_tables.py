#!/usr/bin/env python3
"""Tests of build_ru_tables.py: the shape and the stress of every row of the committed
forms-ru.json, its headwords against the cards, and the rules on small entries of the dump."""

import json
import re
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
                first = (e.get("sg") or e.get("m") or e.get("pl") or e["short"]).split()[0]
                self.assertTrue(b.same_stress(first, w.get("acc") or w["cyr"]), f"{key}: {first}")

    def test_every_note_has_its_example(self):
        for key, e in self.words.items():
            self.assertIn(e.get("note"), {None, *b.LANG["notes"]}, key)

    def test_every_entry_stands_on_a_line_of_its_own(self):
        lines = b.OUT.read_text(encoding="utf-8").splitlines()
        self.assertEqual(sum(line.startswith('  "') for line in lines), len(self.words))

    def test_the_two_imperatives_of_a_verb_agree(self):
        for key, e in self.words.items():
            if "imp" in e:
                one, more = map(b.plain, e["imp"].split())
                self.assertTrue(more in (one + "те", one[:-2] + "тесь"), f"{key}: {e['imp']}")

    def test_the_accusative_plural_is_that_of_a_thing_or_of_a_living_being(self):
        for key, e in self.words.items():
            if self.cards[key]["pos"] == "noun" and "pl" in e and "f" not in e:
                cells = e["pl"].split()
                self.assertIn(cells[3], (cells[0], cells[1]), key)

    def test_the_list_of_the_words_is_that_of_the_tables(self):
        self.assertEqual(b.KEYS.read_text(encoding="utf-8").split("\n"), [*self.words, ""])

    def test_a_card_and_its_table_agree(self):
        """Every form a card names under a label ({мн}. кни́ги, {ген}. {мн}. книг) is in the row of
        the table, stressed alike."""
        rows = {"ген": "sg", "дат": "sg", "вин": "sg", "мн": "pl", "ген мн": "pl", "кратко": "short", "комп": "comp"}
        compared = 0
        for key, e in self.words.items():
            # The forms after {вар}. are those of the variant (сиде́нье beside сиде́ние).
            named, plural = self.cards[key].get("forms", "").split("{вар}")[0], False
            for labels, forms in re.findall(r"((?:\{[^}]*\}[.: ]*(?:и )?)+)([^{;(]*)", named):
                label = " ".join(re.findall("[а-я]+", labels))
                # слёзы, {ген}. слёз: the genitive after a plural is that of the plural.
                row = "pl" if label == "ген" and plural else rows.get(label)
                plural = plural or label == "мн"
                if row not in e:
                    continue
                table = {f for r in (row, "living") for f in e.get(r, "").replace("/", " ").split()}
                for form in re.findall(f"[а-яё{A}-]+", re.sub("(но )?на ", "", forms)):
                    # ме́ньший of ма́лый is another adjective, not its comparative.
                    if (key, label) != ("малый", "комп"):
                        self.assertIn(b.normal(form), table, f"{key}: {named}")
                        compared += 1
        self.assertGreater(compared, 1000)

    def test_every_fix_names_a_card(self):
        for key in b.read_rows(b.FIXES):
            self.assertIn(key, self.cards)

    def test_every_added_table_is_that_of_a_card_and_wants_no_fix(self):
        added = b.read_rows(b.TABLES)
        self.assertFalse(added.keys() & b.read_rows(b.FIXES).keys())
        for key, rows in added.items():
            self.assertIn(key, self.cards)
            self.assertEqual(self.words[key], rows)

    def test_an_added_verb_has_the_forms_its_card_names(self):
        for key, rows in b.read_rows(b.TABLES).items():
            card = self.cards[key]
            if card["pos"] == "verb":
                own = re.split(r"\{(?:не)?свр\}", card["forms"])[0]
                table = {f for v in rows.values() for f in v.replace("/", " ").split()}
                for form in re.findall(f"[а-яё{A}]{{3,}}", re.sub(r"\{[^}]*\}", "", own)):
                    self.assertIn(b.normal(form), table, f"{key}: {own}")


class Rules(unittest.TestCase):
    def test_one_stress_a_form(self):
        self.assertTrue(b.sound("comp", f"добре{A}е"))
        self.assertTrue(b.sound("ger", "ждав"))
        self.assertTrue(b.sound("comp", "тяжёлее"))
        for wrong in ("добрее", f"до{A}бре{A}е", f"тяжёле{A}е"):
            self.assertFalse(b.sound("comp", wrong), wrong)
        self.assertFalse(b.sound("sg", "дом дома дому"))
        self.assertTrue(b.sound("comp", f"премье{A}р-мини{A}стр"))
        self.assertFalse(b.sound("comp", "премьер-министр"))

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

    def test_a_noun_with_one_form_for_all_cases_has_no_table(self):
        coat = [f"пальто{A}"] * 6
        d = entry("пальто", "noun", cases("singular", *coat) + cases("plural", *coat), head=[(coat[0], "canonical")])
        self.assertIsNone(b.entry({"key": "пальто", "cyr": "пальто", "acc": coat[0], "pos": "noun"}, d))

    def test_the_locative_loses_its_preposition(self):
        d = entry("ад", "noun", cases("singular", "ад", f"а{A}да", f"а{A}ду", "ад", f"а{A}дом", f"а{A}де") + [(f"в аду{A}", "locative singular")])
        self.assertEqual(b.entry({"key": "ад", "cyr": "ад", "pos": "noun"}, d)["sg"].split()[6], f"аду{A}")

    def test_the_forms_the_card_names_choose_between_two_words(self):
        w = {"forms": f"{{мн}}. по{A}воды"}
        reins, reasons = {"pl": f"пово{A}дья"}, {"pl": f"по{A}воды"}
        self.assertEqual(b.choose([reins, reasons], w, {}), reasons)
        self.assertIsNone(b.choose([reins, reasons], {}, {}), "nothing to choose by")
        self.assertEqual(b.choose([reins, reasons], {}, {"entry": "1"}), reins)

    def test_a_fix_tells_a_living_being_from_a_thing(self):
        d = entry("паук", "noun", cases("singular", f"пау{A}к", f"паука{A}", f"пауку{A}", f"пау{A}к", f"пауко{A}м", f"пауке{A}")
                  + cases("plural", f"пауки{A}", f"пауко{A}в", f"паука{A}м", f"пауки{A}", f"паука{A}ми", f"паука{A}х"))
        w = {"key": "паук", "cyr": "паук", "pos": "noun"}
        accusatives = lambda e: [e["sg"].split()[3], e["pl"].split()[3], e.get("living"), e.get("plLiving")]
        self.assertEqual(accusatives(b.entry(w, d, True)), [f"паука{A}", f"пауко{A}в", None, None])
        self.assertEqual(accusatives(b.entry(w, d, False)), [f"пау{A}к", f"пауки{A}", None, None])
        self.assertEqual(accusatives(b.entry(w, d, "both")), [f"пау{A}к", f"пауки{A}", f"паука{A}", f"пауко{A}в"])

    def test_a_living_being_in_a_keeps_its_singular(self):
        d = entry("акула", "noun", cases("singular", f"аку{A}ла", f"аку{A}лы", f"аку{A}ле", f"аку{A}лу", f"аку{A}лой", f"аку{A}ле")
                  + cases("plural", f"аку{A}лы", f"аку{A}л", f"аку{A}лам", f"аку{A}лы", f"аку{A}лами", f"аку{A}лах"),
                  head=[(f"аку{A}ла", "canonical")])
        e = b.entry({"key": "акула", "cyr": "акула", "acc": f"аку{A}ла", "pos": "noun"}, d, True)
        self.assertEqual([e["sg"].split()[3], e["pl"].split()[3]], [f"аку{A}лу", f"аку{A}л"])

    def test_the_comparative_is_stressed_as_the_feminine_short_form(self):
        self.assertEqual(b.suffix_stress(f"но{A}вее", f"нов нова{A} но{A}во но{A}вы"), f"нове{A}е")
        self.assertEqual(b.suffix_stress(f"краси{A}вее", f"краси{A}в краси{A}ва краси{A}во краси{A}вы"), f"краси{A}вее")
        self.assertEqual(b.suffix_stress("тяжёлее", f"тяжёл тяжела{A} тяжело{A} тяжелы{A}"), "тяжёлее")

    def test_a_gerund_is_made_from_its_own_verb(self):
        want = [["хочу"], ["хочешь"], ["хочет"], ["хотим"], ["хотите"], ["хотят"]]
        self.assertIsNone(b.gerund([f"жела{A}я"], f"хоте{A}ть", want, [["хотел"]]))
        self.assertEqual(b.gerund([f"жела{A}я", f"хотя{A}"], f"хоте{A}ть", want, [["хотел"]]), f"хотя{A}")
        come = [["войду"], ["войдёшь"], ["войдёт"], ["войдём"], ["войдёте"], ["войдут"]]
        self.assertEqual(b.gerund([f"войдя{A}"], f"войти{A}", come, [["вошёл"]]), f"войдя{A}")

    def verb(self, forms="", persons=None, imperative=()):
        present = zip(b.PERSONS, (f"тая{A}ю", f"тая{A}ешь", f"та{A}ет", f"тая{A}ем", f"тая{A}ете", f"та{A}ют"))
        rows = [(f, f"{p} {n} present") for (p, n), f in present]
        rows += [("та" + A + e, f"past {g}") for e, g in (("ял", "masculine singular"), ("яла", "feminine singular"),
                                                          ("яло", "neuter singular"), ("яли", "plural"))]
        rows += [(f, f"imperative second-person {n}") for f, n in imperative]
        w = {"key": "таять", "cyr": "таять", "acc": f"та{A}ять", "pos": "verb", "gram": "несвр.", "forms": forms}
        return b.entry(w, entry("таять", "verb", rows, head=[(f"та{A}ять", "canonical")]), persons=persons)

    def test_a_verb_of_the_third_person_has_no_other(self):
        own = ((f"та{A}й", "singular"), (f"та{A}йте", "plural"))
        self.assertEqual(self.verb(f"та{A}ет, та{A}ял", imperative=own)["pres"], f"- - та{A}ет - - та{A}ют")
        self.assertNotIn("imp", self.verb(f"та{A}ет, та{A}ял", imperative=own))
        self.assertEqual(self.verb(f"тая{A}ю, та{A}ет", imperative=own)["pres"].count("-"), 0)
        self.assertEqual(self.verb(f"та{A}ет", "all", own)["pres"].count("-"), 0)

    def test_an_impersonal_verb_has_the_neuter_only(self):
        e = self.verb(persons="none")
        self.assertEqual((e["pres"], e["past"]), (f"- - та{A}ет - - -", f"- - та{A}яло -"))

    def test_the_two_imperatives_are_of_one_kind(self):
        e = self.verb(imperative=((f"вы{A}стави", "singular"), (f"вы{A}ставь", "singular"), (f"вы{A}ставьте", "plural")))
        self.assertEqual(e["imp"], f"вы{A}ставь вы{A}ставьте")


if __name__ == "__main__":
    unittest.main()
