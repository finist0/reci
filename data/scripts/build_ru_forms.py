#!/usr/bin/env python3
"""The forms of the Russian words of the decks that teach Russian, from the morphological
dictionary of pymorphy3 (OpenCorpora, CC BY-SA): data/ru-forms.tsv, which the word index of a
deck takes them from (data/scripts/build_index.mjs, web/js/word-index.js).

A line per headword and part of speech: the headword as the card writes it without its stress
marks, its part of speech, and its forms in small letters, as pymorphy3 gives them. The forms are
those of the paradigm whose normal form is the headword and whose part of speech is that of the
card; the participles are left out, as words of their own. A noun also gets the words derived
from it that data/ru-derived.tsv lists and their forms, so that a tap on "дьявольский" opens
"дьявол"; one that has a card of its own is left out. A headword pymorphy3 does not know as such
and with no derived words has no line.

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

# The parts of speech of pymorphy3 that a card's part of speech may be.
POS = {
    "noun": {"NOUN"},
    "verb": {"INFN"},
    "adj": {"ADJF"},
    "adv": {"ADVB"},
    "pron": {"NPRO", "ADJF"},
    "num": {"NUMR", "ADJF"},
}
# Participles are words of their own.
LEFT_OUT = {"PRTF", "PRTS"}
STRESS = "́̀"

HEADER = ("# The forms of the Russian headwords of the decks, made by data/scripts/build_ru_forms.py from\n"
          "# the dictionary of pymorphy3 (OpenCorpora, CC BY-SA 3.0): headword, part of speech, forms.\n")


def plain(s):
    return "".join(c for c in s if c not in STRESS).lower().replace("ё", "е")


def forms_of(morph, word, pos):
    want = POS[pos]
    out = set()
    key = plain(word)
    for p in morph.parse(word.lower()):
        if p.tag.POS not in want or plain(p.normal_form) != key:
            continue
        for f in p.lexeme:
            if f.tag.POS not in LEFT_OUT:
                out.add(f.word)
    out.discard(word.lower())
    return sorted(out)


def headwords():
    decks = json.loads((ASSETS / "decks.json").read_text(encoding="utf-8"))
    seen = set()
    for d in decks:
        if d["target"] != "ru":
            continue
        for w in json.loads((ASSETS / d["words"]).read_text(encoding="utf-8")):
            word = "".join(c for c in w["cyr"] if c not in STRESS)
            if w["pos"] in POS and " " not in word and (word, w["pos"]) not in seen:
                seen.add((word, w["pos"]))
                yield word, w["pos"]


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
    words = sorted(headwords())
    heads = {plain(w) for w, _ in words}
    more = derived()
    lines = []
    for word, pos in words:
        forms = forms_of(morph, word, pos)
        if pos == "noun":
            for d in more.get(word, []):
                if d not in heads:
                    forms = sorted(set(forms) | {d} | set(forms_of(morph, d, "adj")))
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
