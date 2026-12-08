"""Checks of assets/tutorial.json, the texts of the tour, the hints and the help.

- The fields hold only what the apps know: platforms, languages, needs, the tour a section of
  the help shows on screen.
- The help is cards: each a question with an answer, in sections; nothing obvious in it.
- A button or setting named in quotes is named as the interface names it, in every language.
- A hint fits a strip over the answer buttons of a narrow phone.
- Numbers are words, and the words agree with the learning rules in the code.

Usage: python3 -m unittest discover -s data/scripts -p 'test_tutorial.py'
"""
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app" / "app" / "src" / "main" / "assets"
DATA = ROOT / "app" / "app" / "src" / "main" / "java" / "org" / "kostja" / "reci" / "data"

PLATFORMS = {"android", "ios", "web"}
TARGETS = {"sr", "ru"}
# What a deck or the settings may have; each app tells which of them it has.
NEEDS = {"reference", "forms", "marks", "review", "lock", "articles", "favs", "otherDeck"}
# The platforms that have the tours of assets/tours.json: only there a section of the help links
# to its tour («Показать на экране ›»). Add a platform here when its tours land.
TOURS_ON = {"android", "ios", "web"}
# What the help must not tell, as the user asked (WISHES 1): the buttons back and forward, that
# an answer can be changed, buttons that say what they do.
OBVIOUS = [
    re.compile(r"«‹»|«‹ ›»|«Дальше»|«Назад»|\bвперёд\b"),
    re.compile(r"ответ\w*[^.]*\b(можно|можете)\s+(по|из)мен"),
    re.compile(r"«Показать (слово|перевод)»"),
]
HINT_MAX = 90
CYR = re.compile(r"[А-Яа-яЁё]")
# The closing quote of each language around a name from the interface.
QUOTES = {"en": ("“", "”"), "sr": ("„", "”")}

# A number in a text, as a word, and the constant of the rules it tells.
NUMBERS = [
    (re.compile(r"\bпять карточек|\bчерез пять\b"), "Repo.kt", "RETRY_AFTER", 5),
    (re.compile(r"\bтр(и|ёх) «Знаю»|\bтри раза\b|\bтрижды\b"), "Repo.kt", "RECALL_STREAK", 3),
    (re.compile(r"\bчерез неделю\b"), "Schedule.kt", "FIRST_IVL", 7),
    (re.compile(r"\bтри недели\b"), "Schedule.kt", "LONG_IVL", 21),
]
# Digits that are not counts.
NOT_COUNTS = re.compile(r"Shift\+F10|A1|A2|B1|B2|C1|C2")
# A text that names a button or speaks of a thing only some settings have needs them: the
# «Не показывать» of an article is one of the answer buttons, and a check of a learned word comes
# only with «Проверять выученные слова».
NAMED_NEEDS = {"Не показывать": "marks"}
CHECK = re.compile(r"проверк", re.IGNORECASE)
# The number of steps of the tour depends on the settings.
COUNT_WORDS = re.compile(r"\b(два|две|три|четыре|пять|шесть|семь|восемь|девять|десять)\b", re.IGNORECASE)


def load():
    return json.loads((ASSETS / "tutorial.json").read_text(encoding="utf-8"))


def cards(data):
    return [card for section in data.get("help", []) for card in section.get("cards", [])]


def items(data):
    """Every item with a text: hints, lines of the tour, lines of the answers of the help."""
    out = list(data.get("hints", []))
    if "invite" in data:
        out.append(data["invite"])
    for step in data.get("tour", []):
        out += step.get("lines", [])
    for card in cards(data):
        out += card.get("lines", [])
    return out


def with_needs(data):
    """Every item with a text and what it needs; a line of the tour needs what its step needs too."""
    for hint in data.get("hints", []):
        yield hint, set(as_list(hint.get("needs")))
    for step in data.get("tour", []):
        for line in step.get("lines", []):
            yield line, set(as_list(step.get("needs"))) | set(as_list(line.get("needs")))
    for card in cards(data):
        for line in card.get("lines", []):
            yield line, set(as_list(card.get("needs"))) | set(as_list(line.get("needs")))


def texts(data):
    for step in data.get("tour", []):
        yield step["title"]
    for section in data.get("help", []):
        yield section["title"]
    for card in cards(data):
        yield card["title"]
    for item in items(data):
        yield item["text"]
        if "reader" in item:
            yield item["reader"]


def constant(file, name):
    m = re.search(rf"\b{name}\s*=\s*(\d+)", (DATA / file).read_text(encoding="utf-8"))
    return int(m.group(1))


def as_list(v):
    return [] if v is None else [v] if isinstance(v, str) else v


class TutorialTest(unittest.TestCase):
    def setUp(self):
        self.data = load()
        self.table = json.loads((ASSETS / "ui.json").read_text(encoding="utf-8"))

    def test_fields_hold_what_the_apps_know(self):
        links = [s["show"] for s in self.data["help"] if "show" in s]
        for item in items(self.data) + self.data.get("tour", []) + cards(self.data) + links:
            self.assertTrue(set(as_list(item.get("only"))) <= PLATFORMS, item)
            self.assertIn(item.get("target", "sr"), TARGETS, item)
            self.assertTrue(set(as_list(item.get("needs"))) <= NEEDS, item)
        steps = [s["id"] for s in self.data.get("tour", [])]
        hints = [h["id"] for h in self.data["hints"]]
        self.assertEqual(len(steps), len(set(steps)))
        self.assertEqual(len(hints), len(set(hints)))
        self.assertEqual(set(self.data["limits"]), {"hintGap", "seenWords", "inviteLater", "inviteIgnored"})

    def test_the_help_is_questions_with_answers_in_sections(self):
        self.assertGreater(len(self.data["help"]), 5)
        for section in self.data["help"]:
            self.assertTrue(set(section) <= {"title", "show", "revise", "cards"}, section["title"])
            self.assertTrue(section["cards"], section["title"])
            for card in section["cards"]:
                self.assertTrue(set(card) <= {"title", "lines", "only", "target", "needs"}, card["title"])
                self.assertTrue(card["title"].endswith("?"), f"{card['title']!r} is no question")
                self.assertTrue(card["lines"], card["title"])
                for line in card["lines"]:
                    self.assertTrue(set(line) <= {"text", "reader", "only", "target", "needs"}, line["text"])
                    self.assertRegex(line["text"], r"[.?!]$", "an answer is a sentence")
        # The walkers of this test and of ui_strings.py see the cards.
        self.assertGreater(len(cards(self.data)), 20)
        self.assertTrue(set(c["title"] for c in cards(self.data)) <= set(texts(self.data)))

    # A section links to the tour of its screen («Показать на экране ›») only where the tours are:
    # the other platforms get the link by adding themselves to `only`.
    def test_a_link_shows_a_tour_of_a_platform_with_tours(self):
        tours = json.loads((ASSETS / "tours.json").read_text(encoding="utf-8"))
        ids = {t["id"] for t in tours["tours"]}
        linked = []
        for section in self.data["help"]:
            show = section.get("show")
            if not show:
                continue
            self.assertTrue(set(show) <= {"tour", "only", "target", "needs"}, section["title"])
            self.assertIn(show["tour"], ids, section["title"])
            self.assertTrue(show.get("only"), section["title"])
            self.assertTrue(set(show["only"]) <= TOURS_ON, section["title"])
            linked.append(show["tour"])
        self.assertEqual(len(linked), len(set(linked)))
        self.assertIn("card", linked)
        # The tour of the reference has no step without a reference, the favourites none
        # without a starred card: no link there to a screen with nothing to show.
        needs = {s["show"]["tour"]: set(as_list(s["show"].get("needs"))) for s in self.data["help"] if "show" in s}
        self.assertIn("reference", needs.get("reference", {"reference"}))
        self.assertIn("favs", needs.get("favourites", {"favs"}))

    # The three apps search alike (both decks, the marks, one row of letters): the help of the
    # search is the same on each.
    def test_the_search_section_is_the_same_on_every_app(self):
        search = [s for s in self.data["help"] if s.get("show", {}).get("tour") == "search"]
        self.assertEqual(len(search), 1)
        for card in search[0]["cards"]:
            self.assertNotIn("only", card, card["title"])
            for line in card["lines"]:
                self.assertNotIn("only", line, line["text"])

    # The help only: the tour of 2.8 the iPhone app still shows goes with its tours.
    def test_nothing_obvious_in_the_help(self):
        help_texts = [s["title"] for s in self.data["help"]]
        for card in cards(self.data):
            help_texts.append(card["title"])
            for line in card["lines"]:
                help_texts += [line["text"], line.get("reader", "")]
        self.assertGreater(len(help_texts), 40)
        for text in help_texts:
            for pattern in OBVIOUS:
                self.assertNotRegex(text, pattern, "obvious, the user asked to leave it out")

    # Every card is shown somewhere: its filters and those of its lines leave some platform and
    # some language learned, with everything the settings may have.
    def test_every_card_is_shown_somewhere(self):
        for card in cards(self.data):
            seen = False
            for platform in PLATFORMS:
                for target in TARGETS:
                    def ok(o):
                        return ((not o.get("only") or platform in o["only"]) and o.get("target", target) == target)
                    if ok(card) and any(ok(line) for line in card["lines"]):
                        seen = True
            self.assertTrue(seen, card["title"])

    def test_hints_fit_a_narrow_phone(self):
        for h in self.data["hints"]:
            self.assertLessEqual(len(h["text"]), HINT_MAX, h["id"])
            for lang in QUOTES:
                self.assertLessEqual(len(self.table[h["text"]][lang]), HINT_MAX * 1.3, (h["id"], lang))

    def test_names_in_quotes_are_the_interface_names_in_every_language(self):
        for text in texts(self.data):
            for name in re.findall(r"«([^»]+)»", text):
                if not CYR.search(name):
                    continue
                self.assertIn(name, self.table, f"«{name}» in {text!r} is no name of the interface")
                for lang, (left, right) in QUOTES.items():
                    self.assertIn(f"{left}{self.table[name][lang]}{right}", self.table[text][lang],
                                  f"{lang} of {text!r} does not name «{name}» as the interface does")

    def test_the_word_of_the_tour_links_to_other_cards_in_every_deck(self):
        decks = json.loads((ASSETS / "decks.json").read_text(encoding="utf-8"))
        for deck in decks:
            key = self.data["demo"][deck["target"]]
            words = json.loads((ASSETS / deck["words"]).read_text(encoding="utf-8"))
            heads = {w.get("cyr", w["key"]) for w in words} | {w["key"] for w in words}
            word = next((w for w in words if w["key"] == key), None)
            self.assertIsNotNone(word, f"{key} is not in {deck['id']}")
            mentioned = word.get("syn", []) + word.get("ant", []) + [r.get(deck["target"], "") for r in word.get("related", [])]
            self.assertTrue([m for m in mentioned if m != key and m in heads], f"{key} links to no card in {deck['id']}")

    def test_a_text_about_a_setting_shows_only_with_it(self):
        for item, needs in with_needs(self.data):
            for text in [item["text"], item.get("reader", "")]:
                for name, need in NAMED_NEEDS.items():
                    if f"«{name}»" in text:
                        self.assertIn(need, needs, f"{text!r} names «{name}»")
                if CHECK.search(text):
                    self.assertIn("review", needs, f"{text!r} speaks of a check")

    def test_the_invitation_names_no_count_of_steps(self):
        if "invite" in self.data:
            self.assertNotRegex(self.data["invite"]["text"], COUNT_WORDS)

    def test_numbers_are_words_that_agree_with_the_rules(self):
        for text in texts(self.data):
            self.assertNotRegex(NOT_COUNTS.sub("", text), r"\d", f"a number in digits: {text!r}")
            for pattern, file, name, value in NUMBERS:
                if pattern.search(text):
                    self.assertEqual(constant(file, name), value, f"{text!r} no longer agrees with {name}")


if __name__ == "__main__":
    unittest.main()
