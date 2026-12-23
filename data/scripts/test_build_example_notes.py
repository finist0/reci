#!/usr/bin/env python3
"""Tests of build_example_notes.py. Run: python3 -m unittest discover -s data/scripts -p 'test_*.py'"""
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

import build_example_notes as bn

REPO = Path(__file__).resolve().parents[2]
FIXTURE = json.loads((REPO / "tests" / "example-notes.json").read_text(encoding="utf-8"))


class Shared(unittest.TestCase):
    def test_the_shared_normalization(self):
        for given, want in FIXTURE["normalize"]:
            self.assertEqual(bn.normalize(given), want)

    def test_the_shared_ids_and_shards(self):
        for c in FIXTURE["ids"]:
            self.assertEqual(bn.note_id(c["key"], c["sentence"]), c["id"])
            self.assertEqual(bn.shard(c["key"]), c["shard"])

    def test_the_shared_index_names_its_shards(self):
        index = json.loads(FIXTURE["index"])
        self.assertEqual(index["shards"], {s: hashlib.sha256(t.encode()).hexdigest() for s, t in FIXTURE["shards"].items()})
        notes = {(k, bn.normalize(n["sr"])): n["note"] for t in FIXTURE["shards"].values() for k, ns in json.loads(t)["notes"].items() for n in ns}
        self.assertEqual(sorted(bn.note_id(k, s) for k, s in notes), index["ids"])
        for c in FIXTURE["lookups"]:
            self.assertEqual(notes.get((c["key"], bn.normalize(c["sentence"]))), c["note"])


class Note(unittest.TestCase):
    def check(self, text):
        return bn.check_note(text, "sr", "ru")

    def test_a_good_note(self):
        self.assertIsNone(self.check("Прошедшее время: «{си}» + «{био}», ещё ёж."))

    def test_serbian_letters_outside_braces(self):
        self.assertIn("outside", self.check("Будущее время: ће + инфинитив."))

    def test_russian_letters_inside_braces(self):
        self.assertIn("inside", self.check("Это «{быть}»."))

    def test_latin_letters(self):
        self.assertIn("outside", self.check("Это perfekat."))

    def test_braces(self):
        for text in ("«{си» и", "си}", "«{си {је}}»", "«{ - }»"):
            self.assertIsNotNone(self.check(text), text)

    def test_stress_marks_and_brackets(self):
        self.assertIsNotNone(self.check("«{би̏о}»"))
        self.assertIsNotNone(self.check("«[{био}]»"))

    def test_length(self):
        self.assertIsNotNone(self.check(""))
        self.assertIsNotNone(self.check("а" * (bn.MAX_NOTE + 1)))
        self.assertIsNone(self.check("а" * bn.MAX_NOTE))


class Build(unittest.TestCase):
    """build() over a checkout of two cards."""

    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        assets = self.root / "app" / "app" / "src" / "main" / "assets"
        assets.mkdir(parents=True)
        (assets / "decks.json").write_text(json.dumps([
            {"id": "sr-ru", "target": "sr", "native": "ru", "words": "words.json", "grammar": ""},
            {"id": "ru-sr", "target": "ru", "native": "sr", "words": "words-ru-sr.json", "grammar": ""}]))
        cards = [{"key": "бити", "examples": [{"sr": "Где си [би̏о] јуче?", "ru": "Где ты был вчера?"},
                                              {"sr": "Ја [сам] ту.", "ru": "Я здесь."}]},
                 {"key": "да", "examples": [{"sr": "Хоћу [да] идем.", "ru": "Я хочу пойти."}]}]
        (assets / "words.json").write_text(json.dumps(cards, ensure_ascii=False), encoding="utf-8")
        (self.root / "data" / "example-notes").mkdir(parents=True)

    def run_build(self, *lines, check=False):
        (self.root / "data" / "example-notes" / "sr-ru.jsonl").write_text(
            "".join(json.dumps(x, ensure_ascii=False) + "\n" for x in lines), encoding="utf-8")
        env = dict(os.environ, RECI_ROOT=str(self.root))
        return subprocess.run([sys.executable, str(Path(bn.__file__)), *(["--check"] if check else [])],
                              env=env, capture_output=True, text=True)

    def test_files_by_shard_with_their_index(self):
        r = self.run_build({"key": "бити", "sr": "Где си [би̏о] јуче?", "note": "Прошедшее время."},
                           {"key": "да", "sr": "Хоћу [да] идем.", "note": "«{да}» + настоящее."},
                           {"key": "бити", "sr": "Ја [сам] ту.", "note": "Связка."})
        self.assertEqual(r.returncode, 0, r.stderr)
        out = self.root / "dict" / "notes" / "sr-ru"
        index = json.loads((out / "index.json").read_text())
        self.assertEqual(set(index["shards"]), {bn.shard("бити"), bn.shard("да")})
        for s, sha in index["shards"].items():
            self.assertEqual(hashlib.sha256((out / f"{s}.json").read_bytes()).hexdigest(), sha)
        self.assertEqual(index["ids"], sorted([bn.note_id("бити", "Где си био јуче?"), bn.note_id("бити", "Ја сам ту."),
                                               bn.note_id("да", "Хоћу да идем.")]))
        notes = json.loads((out / f"{bn.shard('бити')}.json").read_text())["notes"]["бити"]
        self.assertEqual([n["note"] for n in notes], ["Прошедшее время.", "Связка."])
        self.assertFalse((self.root / "dict" / "notes" / "ru-sr").exists())
        self.assertEqual(self.run_build({"key": "бити", "sr": "Где си [би̏о] јуче?", "note": "Прошедшее время."},
                                        {"key": "да", "sr": "Хоћу [да] идем.", "note": "«{да}» + настоящее."},
                                        {"key": "бити", "sr": "Ја [сам] ту.", "note": "Связка."}, check=True).returncode, 0)

    def test_a_dropped_shard_is_deleted(self):
        self.run_build({"key": "да", "sr": "Хоћу [да] идем.", "note": "Да."}, {"key": "бити", "sr": "Ја [сам] ту.", "note": "Связка."})
        self.assertNotEqual(self.run_build({"key": "бити", "sr": "Ја [сам] ту.", "note": "Связка."}, check=True).returncode, 0)
        self.run_build({"key": "бити", "sr": "Ја [сам] ту.", "note": "Связка."})
        self.assertFalse((self.root / "dict" / "notes" / "sr-ru" / f"{bn.shard('да')}.json").exists())

    def test_the_stress_marks_of_an_example_do_not_count(self):
        r = self.run_build({"key": "бити", "sr": "Где си [би́о] јуче?", "note": "Прошедшее время."})
        self.assertEqual(r.returncode, 0, r.stderr)

    def test_a_note_on_a_reworded_example_stops_the_build(self):
        r = self.run_build({"key": "бити", "sr": "Где си био данас?", "note": "Прошедшее время."})
        self.assertIn("has no example", r.stderr)

    def test_a_note_on_a_missing_card_stops_the_build(self):
        self.assertIn("no card", self.run_build({"key": "нема", "sr": "Ја [сам] ту.", "note": "Связка."}).stderr)

    def test_two_notes_on_one_example_stop_the_build(self):
        r = self.run_build({"key": "бити", "sr": "Ја [сам] ту.", "note": "Связка."}, {"key": "бити", "sr": "Ја сам ту.", "note": "Ещё."})
        self.assertIn("second note", r.stderr)

    def test_a_bad_note_stops_the_build(self):
        r = self.run_build({"key": "бити", "sr": "Ја [сам] ту.", "note": "Связка је."})
        self.assertIn("outside braces", r.stderr)

    def test_a_note_without_its_fields_stops_the_build(self):
        self.assertIn("fields", self.run_build({"key": "бити", "ru": "Я здесь.", "note": "Связка."}).stderr)


class Repo(unittest.TestCase):
    def test_dict_notes_is_up_to_date(self):
        old = bn.current()
        self.assertEqual(old, bn.build(), "run data/scripts/build_example_notes.py")
        self.assertTrue(old, "dict/notes/ is empty")


if __name__ == "__main__":
    unittest.main()
