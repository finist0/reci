#!/usr/bin/env python3
"""Compare the stress marks of the Russian decks with Wiktionary (the kaikki.org Russian dump).

Usage: check_ru_stress.py <ru.jsonl> [cards.jsonl ...]
Lists every stressed Russian word the dump gives only with another stress, in any text of a card, and
exits with 1 if there is one. The forms data/ru-stress-allowed.tsv names are right although the dump
lacks them. Without files, data/ru-sr/words and data/en/ru are checked.
"""
import json
import re
import sys
import unicodedata
from collections import defaultdict
from pathlib import Path

DATA = Path(__file__).resolve().parents[1]
ALLOWED = DATA / "ru-stress-allowed.tsv"
ACUTE = "\u0301"
WORD = re.compile(rf"[А-Яа-яЁё{ACUTE}]+(?:-[А-Яа-яЁё{ACUTE}]+)*")


def bare(w):
    return w.replace(ACUTE, "").lower()


def stressed_words(text):
    """The words of text with a stress, lower-cased: an acute, or ё, which is always stressed."""
    return [w for w in WORD.findall(unicodedata.normalize("NFC", text).lower()) if ACUTE in w or "ё" in w]


def strings(value):
    """Every text of a card but its keys: they carry no stress, and "was" keeps old spellings."""
    if isinstance(value, str):
        yield value
    elif isinstance(value, dict):
        for k, v in value.items():
            if k not in ("key", "was"):
                yield from strings(v)
    elif isinstance(value, list):
        for v in value:
            yield from strings(v)


def main_only(w):
    """The word without its secondary stresses, which come before the main one."""
    *first, last = w.split(ACUTE)
    return "".join(first) + ACUTE + last if first else w


def read_dump(path, need):
    """The stressed forms the dump gives for each bare word of need, also with the main stress alone."""
    known = defaultdict(set)
    with open(path, encoding="utf-8") as dump:
        for line in dump:
            e = json.loads(line)
            for f in e.get("forms", []) + [{"form": e.get("word", "")}]:
                if " " in f.get("form", "") or "romanization" in f.get("tags", []):
                    continue
                for w in stressed_words(f.get("form", "")):
                    if bare(w) in need:
                        known[bare(w)] |= {w, main_only(w)}
    return known


def mismatches(dump, paths, allowed):
    """(file, key, word, the forms of the dump) of each word the dump stresses otherwise."""
    found = [(p.name, card["key"], w)
             for p in paths for card in map(json.loads, p.read_text(encoding="utf-8").splitlines())
             for s in strings(card) for w in stressed_words(s)]
    known = read_dump(dump, {bare(w) for _, _, w in found})
    return [(name, key, w, sorted(known[bare(w)])) for name, key, w in dict.fromkeys(found)
            if known[bare(w)] and w not in known[bare(w)] and w not in allowed]


def main():
    paths = [Path(a) for a in sys.argv[2:]] or \
        [p for d in ("ru-sr/words", "en/ru") for p in sorted((DATA / d).glob("*.jsonl"))]
    allowed = {line.split("\t")[0] for line in ALLOWED.read_text(encoding="utf-8").splitlines()}
    bad = mismatches(sys.argv[1], paths, allowed)
    for name, key, w, right in bad:
        print(f"{name}\t{key}\t{w}\t{' / '.join(right)}")
    sys.exit(bool(bad))


if __name__ == "__main__":
    main()
