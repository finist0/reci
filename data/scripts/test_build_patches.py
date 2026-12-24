#!/usr/bin/env python3
"""Tests of build_patches.py. Run: python3 -m unittest discover -s data/scripts -p 'test_*.py'"""
import hashlib
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

import build_patches as bp

FIXTURE = json.loads((Path(__file__).resolve().parents[2] / "tests" / "dict-patches.json").read_text())
# git sets GIT_DIR, GIT_INDEX_FILE and others for the commands it runs (rebase --exec, hooks).
# They win over "git -C <temporary repository>", so the test repositories would be the real one.
OUTER_GIT = {}


def setUpModule():
    OUTER_GIT.update((k, v) for k, v in os.environ.items() if k.startswith("GIT_"))
    for k in OUTER_GIT:
        del os.environ[k]


def tearDownModule():
    os.environ.update(OUTER_GIT)


def card(key, rank, meanings):
    return {"key": key, "cyr": key, "pos": "noun", "meanings": meanings, "level": 1, "topic": "basic", "rank": rank}


class Shared(unittest.TestCase):
    def test_the_shared_cases(self):
        for c in FIXTURE["cases"]:
            with self.subTest(c["name"]):
                words, grammar = bp.apply(FIXTURE["base"], FIXTURE["grammar"], c["patch"])
                self.assertEqual([w["key"] for w in words], c["keys"])
                for k, meanings in c["changed"].items():
                    self.assertEqual(next(w for w in words if w["key"] == k)["meanings"], meanings)
                self.assertEqual(grammar[0]["blocks"][0]["text"], c["grammar"])


class Patch(unittest.TestCase):
    def test_a_patch_holds_only_what_changed(self):
        base = [card("а", 1, ["a"]), card("б", 2, ["b"]), card("в", 3, ["c"])]
        now = [card("а", 1, ["a"]), card("б", 2, ["bb"]), card("г", 4, ["d"])]
        p = bp.patch(base, [], now, [])
        self.assertEqual([w["key"] for w in p["words"]], ["б", "г"])
        self.assertEqual(p["removed"], ["в"])
        self.assertIsNone(p["grammar"])
        self.assertEqual(bp.apply(base, [], p), (now, []))

    def test_an_unchanged_dictionary_gives_an_empty_patch(self):
        base = [card("а", 1, ["a"])]
        p = bp.patch(base, [{"id": "x"}], base, [{"id": "x"}])
        self.assertEqual((p["words"], p["removed"], p["grammar"]), ([], [], None))

    def test_the_shared_base_id(self):
        b = FIXTURE["baseId"]
        self.assertEqual(bp.base_id(b["words"].encode(), b["grammar"].encode()), b["id"])

    def test_the_shared_base_id_of_a_deck_without_a_reference(self):
        b = FIXTURE["baseIdNoGrammar"]
        self.assertEqual(bp.base_id(b["words"].encode(), b["grammar"].encode()), b["id"])

    def test_the_shared_patch_of_another_deck(self):
        o = FIXTURE["otherDeck"]
        words, grammar = bp.apply(o["base"], o["grammar"], o["patch"])
        self.assertEqual([w["key"] for w in words], o["keys"])
        self.assertEqual({w["key"]: [w["examples"][0]["ru"], w["examples"][0]["sr"]] for w in words}, o["examples"])
        self.assertEqual([t["id"] for t in grammar], o["topics"])

    def test_the_updater_says_it_looks_for_every_deck(self):
        updater = Path(__file__).resolve().parents[2] / bp.UPDATER
        self.assertIn(bp.EVERY_DECK, updater.read_text(encoding="utf-8"))

    def test_the_updater_says_it_takes_the_word_index(self):
        updater = Path(__file__).resolve().parents[2] / bp.UPDATER
        self.assertIn(bp.INDEX, updater.read_text(encoding="utf-8"))

    def test_the_base_id_covers_both_files(self):
        self.assertNotEqual(bp.base_id(b"[1]", b"[]"), bp.base_id(b"[1]", b"[2]"))
        self.assertEqual(len(bp.base_id(b"", b"")), 32)


class Releases(unittest.TestCase):
    """Against a throwaway repository with releases of different ages."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.old = (bp.ROOT, bp.OUT)
        bp.ROOT, bp.OUT = self.root, self.root / "dict"
        self.git("init", "-q", "-b", "main")
        self.git("config", "user.email", "t@example.org")
        self.git("config", "user.name", "T")

    def tearDown(self):
        bp.ROOT, bp.OUT = self.old
        self.tmp.cleanup()

    def git(self, *args, date=None):
        env = {**os.environ}
        if date:
            env.update(GIT_AUTHOR_DATE=date, GIT_COMMITTER_DATE=date)
        subprocess.run(["git", "-C", str(self.root), *args], check=True, capture_output=True, env=env)

    def commit(self, words, date, updater=True, grammar=None, strip=None, braces=None, recall=False, anim=False,
               decks=None, every=False, was=False, index=False):
        """decks: {id: (cards, reference or None)} of decks after sr-ru, listed in decks.json; every:
        the updater looks for the patch of every deck, and the app hides marks and reads braces
        unless told otherwise."""
        strip = every if strip is None else strip
        braces = every if braces is None else braces
        assets = self.root / bp.ASSETS
        assets.mkdir(parents=True, exist_ok=True)
        (assets / "words.json").write_text(json.dumps(words, ensure_ascii=False))
        (assets / "grammar.json").write_text(json.dumps(grammar or []))
        for f in assets.glob("*-*.json"):
            f.unlink()
        if decks is not None:
            listed = [{"id": "sr-ru", "target": "sr", "native": "ru", "words": "words.json", "grammar": "grammar.json"}]
            for did, (cards, ref) in decks.items():
                (assets / f"words-{did}.json").write_text(json.dumps(cards, ensure_ascii=False))
                if ref is not None:
                    (assets / f"grammar-{did}.json").write_text(json.dumps(ref, ensure_ascii=False))
                listed.append({"id": did, "target": did[:2], "native": did[3:], "words": f"words-{did}.json",
                               "grammar": f"grammar-{did}.json" if ref is not None else ""})
            (assets / "decks.json").write_text(json.dumps(listed))
        elif (assets / "decks.json").exists():
            (assets / "decks.json").unlink()
        upd = self.root / bp.UPDATER
        if updater:
            upd.parent.mkdir(parents=True, exist_ok=True)
            upd.write_text("// updater" + (f"\n// {bp.EVERY_DECK}: build_patches.py\n" if every else "")
                           + (f"\n// {bp.INDEX}: build_patches.py\n" if index else ""))
        elif upd.exists():
            upd.unlink()
        acc = self.root / bp.ACCENTS
        acc.parent.mkdir(parents=True, exist_ok=True)
        acc.write_text("fun strip(text: String)" if strip else "fun placeOnly(acc: String)")
        tr = self.root / bp.TRANSLIT
        tr.write_text("fun mixed(text: String)" if braces else "fun toLatin(text: String)")
        wj = self.root / bp.WORDJSON
        wj.write_text(('"recall" -> recall = strings(r)\n' if recall else '"tips" -> tips = strings(r)\n')
                      + ('"anim" -> anim = r.nextBoolean()\n' if anim else "")
                      + ('"was" -> was = strings(r)\n' if was else ""))
        # The word index of the decks of each language, as build_index.mjs writes it: here the keys.
        for target in ("sr", "ru"):
            listed = [w["key"] for w in words] if target == "sr" else [w["key"] for cards, _ in (decks or {}).values() for w in cards]
            (assets / f"index-{target}.txt").write_text("reci-index 2 " + target + "\n" + "\n".join(listed) + "\n")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "c", date=date)

    def tag(self, name, date):
        self.git("tag", "-a", name, "-m", name, date=date)

    def test_recent_releases_with_the_updater_get_patches(self):
        self.commit([card("а", 1, ["a"])], "2026-01-01T20:00:00+01:00", updater=False)
        self.tag("v0.9", "2026-01-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a1"])], "2026-02-01T20:00:00+01:00")
        self.tag("v1.0", "2026-02-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a2"])], "2026-07-01T20:00:00+01:00")
        self.tag("v1.1", "2026-07-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a3"])], "2026-09-01T20:00:00+01:00")
        self.tag("v1.2", "2026-09-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a4"])], "2026-10-01T20:00:00+01:00")
        # v0.9 cannot update, v1.0 is older than six months before HEAD.
        self.assertEqual([t for t, _ in bp.releases()], ["v1.2", "v1.1"])
        files = bp.build()
        manifest = json.loads(files["manifest.json"])
        self.assertEqual(sorted(e["release"] for e in manifest["patches"].values()), ["v1.1", "v1.2"])
        for bid, e in manifest["patches"].items():
            p = json.loads(files[e["file"]])
            self.assertEqual(p["base"], bid)
            self.assertEqual(p["words"][0]["meanings"], ["a4"])

    def test_the_newest_release_always_gets_a_patch(self):
        self.commit([card("а", 1, ["a"])], "2025-01-01T20:00:00+01:00")
        self.tag("v1.0", "2025-01-01T20:00:00+01:00")
        self.commit([card("а", 1, ["b"])], "2026-10-01T20:00:00+01:00")
        self.assertEqual([t for t, _ in bp.releases()], ["v1.0"])

    def test_a_release_with_the_current_dictionary_gets_no_patch(self):
        self.commit([card("а", 1, ["a"])], "2026-09-01T20:00:00+01:00")
        self.tag("v1.0", "2026-09-01T20:00:00+01:00")
        self.commit([card("а", 1, ["b"])], "2026-10-01T20:00:00+01:00")
        self.tag("v1.1", "2026-10-01T20:00:00+01:00")
        # Right after tagging, dict/ written before the tag is still up to date.
        manifest = json.loads(bp.build()["manifest.json"])
        self.assertEqual([e["release"] for e in manifest["patches"].values()], ["v1.0"])

    def test_no_release_with_the_updater_gives_an_empty_manifest(self):
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", updater=False)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.assertEqual(json.loads(bp.build()["manifest.json"]), {"format": 1, "patches": {}})

    def test_the_base_id_is_the_one_of_the_release_files(self):
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", grammar=[{"id": "g"}])
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        w = (self.root / bp.ASSETS / "words.json").read_bytes()
        g = (self.root / bp.ASSETS / "grammar.json").read_bytes()
        self.commit([card("а", 1, ["b"])], "2026-10-02T20:00:00+01:00", grammar=[{"id": "g2"}])
        manifest = json.loads(bp.build()["manifest.json"])
        self.assertEqual(list(manifest["patches"]), [bp.base_id(w, g)])
        p = json.loads(bp.build()[manifest["patches"][bp.base_id(w, g)]["file"]])
        self.assertEqual(p["grammar"], [{"id": "g2"}])

    def test_only_releases_that_hide_marks_get_them_in_examples_and_notes(self):
        marked = {**card("а", 1, ["a"]), "note": "ку̏ћа", "examples": [{"sr": "[ку̏ћа̄] у сѐлу", "ru": "дом"}]}
        self.commit([{**marked, "note": "кућа", "examples": [{"sr": "[кућа]", "ru": "дом"}]}],
                    "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([{**marked, "note": "кућа", "examples": [{"sr": "[кућа]", "ru": "дом"}], "meanings": ["c"]}],
                    "2026-10-02T20:00:00+01:00", strip=True)
        self.tag("v1.1", "2026-10-02T20:00:00+01:00")
        self.commit([{**marked, "meanings": ["b"]}], "2026-10-03T20:00:00+01:00", strip=True)
        files = bp.build()
        got = {e["release"]: json.loads(files[e["file"]])["words"][0]
               for e in json.loads(files["manifest.json"])["patches"].values()}
        self.assertEqual((got["v1.0"]["note"], got["v1.0"]["examples"][0]["sr"]), ("кућа", "[кућа] у селу"))
        self.assertEqual((got["v1.1"]["note"], got["v1.1"]["examples"][0]["sr"]), ("ку̏ћа", "[ку̏ћа̄] у сѐлу"))

    def test_a_shared_dictionary_gets_the_marks_only_when_every_release_hides_them(self):
        base = {**card("а", 1, ["a"]), "note": "кућа", "examples": []}
        self.commit([base], "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([base], "2026-10-02T20:00:00+01:00", strip=True)
        self.tag("v1.1", "2026-10-02T20:00:00+01:00")
        self.commit([{**base, "note": "ку̏ћа", "meanings": ["b"]}], "2026-10-03T20:00:00+01:00", strip=True)
        files = bp.build()
        [e] = json.loads(files["manifest.json"])["patches"].values()
        self.assertEqual(json.loads(files[e["file"]])["words"][0]["note"], "кућа")

    def test_only_releases_that_read_braces_get_them(self):
        base = card("а", 1, ["a"])
        self.commit([base], "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        # v1.1 reads braces, but shares its dictionary and so its patch with v1.0.
        self.commit([base], "2026-10-02T20:00:00+01:00", braces=True)
        self.tag("v1.1", "2026-10-02T20:00:00+01:00")
        braced = {**base, "forms": "{мн.} паре ({деньги})", "related": [{"sr": "пара", "ru": "{пара}"}]}
        self.commit([braced], "2026-10-03T20:00:00+01:00", braces=True)
        files = bp.build()
        [e] = json.loads(files["manifest.json"])["patches"].values()
        got = json.loads(files[e["file"]])["words"][0]
        self.assertEqual((got["forms"], got["related"][0]["ru"]), ("мн. паре (деньги)", "пара"))
        # A release of its own dictionary that reads them gets them.
        self.commit([card("а", 1, ["b"])], "2026-10-04T20:00:00+01:00", braces=True)
        self.tag("v1.2", "2026-10-04T20:00:00+01:00")
        self.commit([braced], "2026-10-05T20:00:00+01:00", braces=True)
        files = bp.build()
        got = {e["release"]: json.loads(files[e["file"]])["words"][0]
               for e in json.loads(files["manifest.json"])["patches"].values()}
        self.assertEqual(got["v1.2"]["forms"], "{мн.} паре ({деньги})")

    def test_only_releases_that_read_recall_get_it(self):
        base = card("а", 1, ["a"])
        self.commit([base], "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["b"])], "2026-10-02T20:00:00+01:00", recall=True)
        self.tag("v1.1", "2026-10-02T20:00:00+01:00")
        self.commit([{**base, "meanings": ["a (а се)"], "recall": ["a (…)"]}], "2026-10-03T20:00:00+01:00", recall=True)
        files = bp.build()
        got = {e["release"]: json.loads(files[e["file"]])["words"][0]
               for e in json.loads(files["manifest.json"])["patches"].values()}
        self.assertNotIn("recall", got["v1.0"])
        self.assertEqual(got["v1.1"]["recall"], ["a (…)"])

    def test_only_releases_that_read_animacy_get_it(self):
        base = card("а", 1, ["a"])
        self.commit([base], "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["b"])], "2026-10-02T20:00:00+01:00", anim=True)
        self.tag("v1.1", "2026-10-02T20:00:00+01:00")
        self.commit([{**base, "meanings": ["c"], "anim": True}], "2026-10-03T20:00:00+01:00", anim=True)
        files = bp.build()
        got = {e["release"]: json.loads(files[e["file"]])["words"][0]
               for e in json.loads(files["manifest.json"])["patches"].values()}
        self.assertNotIn("anim", got["v1.0"])
        self.assertIs(got["v1.1"]["anim"], True)

    def entries(self, files):
        return {(e["release"], e["deck"]): json.loads(files[e["file"]])
                for e in json.loads(files["manifest.json"])["patches"].values()}

    def test_a_release_before_the_updater_of_every_deck_gets_the_first_deck_only(self):
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", decks={"ru-sr": ([card("б", 1, ["b"])], None)})
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a2"])], "2026-10-02T20:00:00+01:00", decks={"ru-sr": ([card("б", 1, ["b2"])], None)})
        self.assertEqual(list(self.entries(bp.build())), [("v1.0", "sr-ru")])

    def test_a_release_with_the_updater_of_every_deck_gets_a_patch_per_deck(self):
        ru = [card("б", 1, ["b"])]
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", decks={"ru-sr": (ru, None), "ru-en": (ru, None)},
                    every=True)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        released = (self.root / bp.ASSETS / "words-ru-sr.json").read_bytes()
        self.commit([card("а", 1, ["a2"])], "2026-10-02T20:00:00+01:00",
                    decks={"ru-sr": ([card("б", 1, ["b2"])], None), "ru-en": (ru, None)}, every=True)
        files = bp.build()
        got = self.entries(files)
        # ru-en has not changed since the release: no patch for it.
        self.assertEqual(sorted(got), [("v1.0", "ru-sr"), ("v1.0", "sr-ru")])
        p = got[("v1.0", "ru-sr")]
        self.assertEqual(p["base"], bp.base_id(released, b""))
        self.assertEqual((p["words"][0]["meanings"], p["removed"], p["grammar"]), (["b2"], [], None))
        self.assertEqual(json.loads(files["manifest.json"])["patches"][p["base"]]["deck"], "ru-sr")

    def test_a_patch_switches_on_a_reference_for_a_deck_released_without_one(self):
        ru = [card("б", 1, ["b"])]
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", decks={"ru-sr": (ru, None)}, every=True)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        ref = [{"id": "aspect", "group": "Г", "title": "Т", "blocks": []}]
        self.commit([card("а", 1, ["a"])], "2026-10-02T20:00:00+01:00", decks={"ru-sr": (ru, ref)}, every=True)
        got = self.entries(bp.build())
        self.assertEqual(list(got), [("v1.0", "ru-sr")])
        self.assertEqual((got[("v1.0", "ru-sr")]["words"], got[("v1.0", "ru-sr")]["grammar"]), ([], ref))

    def test_a_deck_the_release_lacks_gets_no_patch(self):
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", decks={"ru-sr": ([card("б", 1, ["b"])], None)},
                    every=True)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a"])], "2026-10-02T20:00:00+01:00",
                    decks={"ru-sr": ([card("б", 1, ["b"])], None), "ru-en": ([card("в", 1, ["c"])], None)}, every=True)
        self.assertEqual(json.loads(bp.build()["manifest.json"])["patches"], {})

    def test_the_first_deck_gets_the_same_patch_with_other_decks_around(self):
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a2"])], "2026-10-02T20:00:00+01:00")
        alone = bp.build()
        self.commit([card("а", 1, ["a2"])], "2026-10-03T20:00:00+01:00", decks={"ru-sr": ([card("б", 1, ["b"])], None)},
                    every=True)
        with_others = bp.build()
        self.assertEqual({k: v for k, v in with_others.items() if k != "manifest.json"},
                         {k: v for k, v in alone.items() if k != "manifest.json"})

    def test_another_deck_gets_its_texts_as_they_are(self):
        marked = {**card("б", 1, ["b"]), "note": "{ку̏ћа}", "examples": [{"ru": "[дом]", "sr": "ку̏ћа"}]}
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", decks={"ru-sr": ([card("б", 1, ["b"])], None)},
                    every=True, strip=True, braces=True, recall=True, anim=True)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a"])], "2026-10-02T20:00:00+01:00", decks={"ru-sr": ([marked], None)},
                    every=True, strip=True, braces=True, recall=True, anim=True)
        self.assertEqual(self.entries(bp.build())[("v1.0", "ru-sr")]["words"], [marked])

    def test_another_deck_of_a_release_that_strips_its_texts_stops_the_build(self):
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", decks={"ru-sr": ([card("б", 1, ["b"])], None)},
                    every=True, strip=False)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a"])], "2026-10-02T20:00:00+01:00", decks={"ru-sr": ([card("б", 1, ["b2"])], None)},
                    every=True)
        with self.assertRaises(SystemExit):
            bp.build()

    def test_two_decks_with_one_dictionary_stop_the_build(self):
        same = [card("б", 1, ["b"])]
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", decks={"ru-sr": (same, None), "ru-en": (same, None)},
                    every=True)
        with self.assertRaises(SystemExit):
            bp.build()

    def test_only_releases_that_move_merged_progress_get_was(self):
        self.commit([card("а", 1, ["a"]), card("аа", 2, ["a"])], "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["b"]), card("аа", 2, ["a"])], "2026-10-02T20:00:00+01:00", was=True)
        self.tag("v1.1", "2026-10-02T20:00:00+01:00")
        self.commit([{**card("а", 1, ["c"]), "was": ["аа"]}], "2026-10-03T20:00:00+01:00", was=True)
        files = bp.build()
        got = {e["release"]: json.loads(files[e["file"]])
               for e in json.loads(files["manifest.json"])["patches"].values()}
        self.assertNotIn("was", got["v1.0"]["words"][0])
        self.assertEqual(got["v1.1"]["words"][0]["was"], ["аа"])
        # The merged card leaves both.
        self.assertEqual(got["v1.0"]["removed"], ["аа"])
        self.assertEqual(got["v1.1"]["removed"], ["аа"])

    def test_a_card_of_a_release_cannot_go_without_a_trace(self):
        self.commit([card("а", 1, ["a"]), card("б", 2, ["b"])], "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a"])], "2026-10-02T20:00:00+01:00")
        with self.assertRaises(SystemExit) as e:
            bp.build()
        self.assertIn("б", str(e.exception.code))
        (self.root / bp.REMOVED).parent.mkdir(parents=True, exist_ok=True)
        (self.root / bp.REMOVED).write_text("б\tnot a word\n")
        self.assertIn("manifest.json", bp.build())

    def test_a_card_merged_twice_names_every_key_a_release_had(self):
        self.commit([card("а", 1, ["a"]), card("в", 3, ["c"])], "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([{**card("б", 2, ["b"]), "was": ["а"]}, card("в", 3, ["c"])], "2026-10-02T20:00:00+01:00", was=True)
        self.tag("v1.1", "2026-10-02T20:00:00+01:00")
        self.commit([{**card("в", 3, ["c"]), "was": ["б"]}], "2026-10-03T20:00:00+01:00", was=True)
        with self.assertRaises(SystemExit) as e:
            bp.build()
        self.assertIn("а", str(e.exception.code))
        self.commit([{**card("в", 3, ["c"]), "was": ["а", "б"]}], "2026-10-04T20:00:00+01:00", was=True)
        self.assertIn("manifest.json", bp.build())

    def test_a_card_of_any_deck_counts_and_one_deck_of_a_language_may_leave_it(self):
        ru, sr = [card("б", 1, ["b"]), card("в", 2, ["c"])], [card("а", 1, ["a"]), card("г", 2, ["d"])]
        self.commit(sr, "2026-10-01T20:00:00+01:00", decks={"ru-sr": (ru, None), "sr-en": (sr, None)}, every=True)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit(sr, "2026-10-02T20:00:00+01:00", decks={"ru-sr": (ru[:1], None), "sr-en": (sr[:1], None)}, every=True)
        with self.assertRaises(SystemExit) as e:
            bp.build()
        self.assertEqual(str(e.exception.code).split(": ", 1)[1], "в")

    def test_a_release_that_reads_the_word_index_gets_it_with_its_patch(self):
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", every=True, recall=True, anim=True, was=True, index=True)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a2"]), card("б", 2, ["b"])], "2026-10-02T20:00:00+01:00", every=True, recall=True, anim=True,
                    was=True, index=True)
        files = bp.build()
        entry = next(iter(json.loads(files["manifest.json"])["patches"].values()))
        index = (self.root / bp.ASSETS / "index-sr.txt").read_bytes()
        self.assertEqual(entry["index"], {"file": f"index-sr-{hashlib.sha256(index).hexdigest()[:16]}.txt",
                                          "sha256": hashlib.sha256(index).hexdigest(), "size": len(index)})
        self.assertEqual(files[entry["index"]["file"]], index)
        # A new index replaces the old one in dict/.
        bp.write()
        old = entry["index"]["file"]
        self.commit([card("а", 1, ["a3"]), card("б", 2, ["b"]), card("в", 3, ["c"])], "2026-10-03T20:00:00+01:00", every=True,
                    recall=True, anim=True, was=True, index=True)
        # Kept by hand, not made here.
        (bp.OUT / "catalogue.json").write_text("{}")
        bp.write()
        names = sorted(f.name for f in bp.OUT.iterdir())
        self.assertNotIn(old, names)
        self.assertIn("catalogue.json", names)
        self.assertEqual(len([n for n in names if n.startswith("index-")]), 1)
        self.assertEqual(bp.build(), bp.current())

    def test_a_release_that_does_not_read_the_word_index_gets_none(self):
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", every=True)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["a2"])], "2026-10-02T20:00:00+01:00", every=True)
        files = bp.build()
        self.assertNotIn("index", next(iter(json.loads(files["manifest.json"])["patches"].values())))
        self.assertEqual([n for n in files if n.startswith("index-")], [])

    def test_a_release_that_reads_the_word_index_but_gets_its_cards_changed_stops_the_build(self):
        # It reads no "recall", so its cards would come without it, unlike those the index is of.
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00", every=True, index=True)
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([{**card("а", 1, ["a2"]), "recall": ["x"]}], "2026-10-02T20:00:00+01:00", every=True, index=True)
        with self.assertRaises(SystemExit) as e:
            bp.build()
        self.assertIn("reads the word index", str(e.exception))

    def test_latin_letters_keep_their_marks(self):
        self.assertEqual(bp.bare("ćevapi, с́, ку̏ћа, ср̏це"), "ćevapi, с́, кућа, срце")

    def test_check_finds_a_stale_dict_and_writing_fixes_it(self):
        self.commit([card("а", 1, ["a"])], "2026-10-01T20:00:00+01:00")
        self.tag("v1.0", "2026-10-01T20:00:00+01:00")
        self.commit([card("а", 1, ["b"])], "2026-10-02T20:00:00+01:00")
        run = lambda *a: subprocess.run(["python3", bp.__file__, *a], capture_output=True, text=True,
                                        env={**os.environ, "RECI_ROOT": str(self.root)})
        self.assertNotEqual(run("--check").returncode, 0)
        self.assertEqual(run().returncode, 0)
        self.assertEqual(run("--check").returncode, 0)
        (self.root / "dict" / "patch-stale.json").write_text("{}")
        self.assertNotEqual(run("--check").returncode, 0)
        run()
        self.assertFalse((self.root / "dict" / "patch-stale.json").exists())


if __name__ == "__main__":
    unittest.main()
