#!/usr/bin/env python3
"""The forms of the Russian words of the decks that teach Russian, from the morphological
dictionary of pymorphy3 (OpenCorpora, CC BY-SA): data/ru-forms.tsv, which the word index of a
deck takes them from (data/scripts/build_index.mjs, web/js/word-index.js).

A line per headword and part of speech: the headword as the card writes it without its stress
marks, its part of speech, and its forms in small letters, as pymorphy3 gives them. The forms are
those of the paradigm whose normal form is the headword and whose part of speech is that of the
card; the participles are left out, as words of their own. A noun also gets the words derived
from it that data/ru-derived.tsv lists and their forms, so that a tap on "дьявольский" opens
"дьявол". A form of a derived word that is a word of another card is left out (столовой of
столовая, абсурдно the adverb), as a derived word that has a card of its own is, and so are its
comparatives with по- (победнее). A noun pymorphy3 knows only as an adjective or a participle
(подчинённый, заключённый) gets the forms of a man, a woman and several of that one. A form of the
table the card shows (assets/forms-ru.json) that would open no card is added (счастьем: pymorphy3
has it under счастие), so build_ru_tables.py runs before this. A headword without any forms has no
line.

Usage: python data/scripts/build_ru_forms.py [--check]
--check: exit 1 if data/ru-forms.tsv is not what it would write.
"""

import json
import sys
from pathlib import Path

import pymorphy3

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/app/src/main/assets"
OUT = ROOT / "data/ru-forms.tsv"
DERIVED = ROOT / "data/ru-derived.tsv"
TABLES = ASSETS / "forms-ru.json"

# The parts of speech of pymorphy3 that a card's part of speech may be.
POS = {
    "noun": {"NOUN"},
    "verb": {"INFN"},
    "adj": {"ADJF"},
    "adv": {"ADVB"},
    "pron": {"NPRO", "ADJF"},
    "num": {"NUMR", "ADJF"},
}
# Forms pymorphy3 gives wrong: it has the short forms of the participle for the adjective.
ADDED = {("напряжённый", "adj"): ["напряжённа", "напряжённо", "напряжённы"]}
# Forms of a table that are another word in nearly every text: клёв, клёва (of клёвый) is a bite of fish.
OTHER_WORDS = {"клёв", "клёва"}
# Participles are words of their own.
LEFT_OUT = {"PRTF", "PRTS"}
STRESS = "́̀"

HEADER = ("# The forms of the Russian headwords of the decks, made by data/scripts/build_ru_forms.py from\n"
          "# the dictionary of pymorphy3 (OpenCorpora, CC BY-SA 3.0): headword, part of speech, forms.\n")


def plain(s):
    return "".join(c for c in s if c not in STRESS).lower().replace("ё", "е")


def forms_of(morph, word, pos, derived=False):
    """derived: a word derived from a noun, whose comparatives with по- (победнее of победный) are
    those of another word (бедный)."""
    want = POS[pos]
    out = set()
    key = plain(word)
    for p in morph.parse(word.lower()):
        if p.tag.POS not in want or plain(p.normal_form) != key:
            continue
        for f in p.lexeme:
            if f.tag.POS not in LEFT_OUT and not (derived and "Cmp2" in f.tag):
                out.add(f.word)
    out.discard(word.lower())
    return sorted(out)


def forms_as_adjective(morph, word):
    """The full forms of a person's name pymorphy3 has as an adjective (служащий) or a participle
    (заключённый) alone: masculine, feminine and plural. The lexeme of a participle is that of its
    whole verb, so only the forms of the same participle are taken."""
    same = ("POS", "tense", "voice", "aspect")
    for p in sorted(morph.parse(word.lower()), key=lambda p: p.tag.POS != "ADJF"):
        if p.tag.POS in {"ADJF", "PRTF"} and p.word == word.lower() and "masc" in p.tag:
            return sorted({f.word for f in p.lexeme if f.tag.gender != "neut" and "Supr" not in f.tag
                           and all(getattr(f.tag, a) == getattr(p.tag, a) for a in same)} - {word.lower()})
    return []


def is_name(morph, form):
    """Whether the form is a first name as well. An unknown form is guessed at and often taken for one."""
    return any(p.is_known and {"Name", "nomn"} in p.tag for p in morph.parse(form))


def tables():
    """The forms in the tables of the apps, by the key of the card, without their stress."""
    out = {}
    for key, rows in json.loads(TABLES.read_text(encoding="utf-8"))["words"].items():
        cells = " ".join(v for row, v in rows.items() if row != "note").replace("/", " ").split()
        out[key] = {"".join(c for c in f if c not in STRESS) for f in cells} - {"-"}
    return out


def headwords():
    decks = json.loads((ASSETS / "decks.json").read_text(encoding="utf-8"))
    seen = {}
    for d in decks:
        if d["target"] != "ru":
            continue
        for w in json.loads((ASSETS / d["words"]).read_text(encoding="utf-8")):
            word = "".join(c for c in w["cyr"] if c not in STRESS)
            if w["pos"] in POS and " " not in word:
                seen.setdefault((word, w["pos"]), set()).add(w["key"])
    return seen


# The derived words of each noun, from data/ru-derived.tsv.
def derived():
    out = {}
    for line in DERIVED.read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            noun, words = line.split("\t")
            out[noun] = words.split()
    return out


def table():
    morph = pymorphy3.MorphAnalyzer()
    keys, shown = headwords(), tables()
    words = sorted(keys)
    own = {(w, pos): sorted({*forms_of(morph, w, pos), *ADDED.get((w, pos), [])}) for w, pos in words}
    for (w, pos), forms in own.items():
        # A noun with no paradigm of its own ends in -ый, -ий or -ой when it is such a word.
        if pos == "noun" and not forms and w.endswith(("ый", "ий", "ой")):
            own[w, pos] = forms = forms_as_adjective(morph, w)
    # The cards each word is the headword or a form of.
    cards = {}
    for card, forms in own.items():
        for f in [card[0].lower()] + forms:
            cards.setdefault(plain(f), set()).add(card)
    # A form pymorphy3 gives no card is taken from the table the card shows (счастьем, which it has
    # under счастие). One that opens another card already keeps opening that alone, and a first
    # name (Маша) does not open the card of a verb (махать).
    for (w, pos), forms in own.items():
        extra = {f for k in keys[w, pos] for f in shown.get(k, ())
                 if not cards.get(plain(f)) and f not in OTHER_WORDS and not is_name(morph, f)}
        own[w, pos] = sorted(extra.union(forms))
    for card, forms in own.items():
        for f in forms:
            cards.setdefault(plain(f), set()).add(card)
    more = derived()
    lines = []
    for word, pos in words:
        forms = own[(word, pos)]
        if pos == "noun":
            for d in more.get(word, []):
                # A word of another card keeps opening that card alone: столовой of столовая,
                # абсурдно the adverb.
                dforms = {f for f in [d] + forms_of(morph, d, "adj", derived=True)
                          if not cards.get(plain(f), set()) - {(word, pos)}}
                forms = sorted(set(forms) | dforms)
        if forms:
            lines.append(f"{word}\t{pos}\t{' '.join(forms)}\n")
    return HEADER + "".join(lines)


def write(text=None):
    text = text or table()
    OUT.write_text(text, encoding="utf-8")
    print(f"{OUT}: {text.count(chr(10)) - 2} headwords")


def main():
    text = table()
    if "--check" in sys.argv[1:]:
        if OUT.read_text(encoding="utf-8") != text:
            sys.exit(f"{OUT} is not what build_ru_forms.py makes: run it")
        return
    write(text)


if __name__ == "__main__":
    main()
