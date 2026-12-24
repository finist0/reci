#!/usr/bin/env python3
"""Compare the stress marks of the Russian decks with Wiktionary (the kaikki.org Russian dump).

Usage: check_ru_stress.py <ru.jsonl> [cards.jsonl ...]
Lists every stressed Russian word the dump gives only with another stress, in any text of a card. A
headword, synonym, antonym or related word is compared as a word of its own: "мето́д", a form of
"мето́да", is not the synonym "ме́тод". The words of "forms" are compared with the forms of the
headword. A word with е for ё, or ё for е, is compared too. A note or an example is looser: there any
word with that stress will do, "реки́" for "ре́ки", so reading them stays necessary.
Exits with 1 if there is a difference, or if the dump knows no word of the cards. The words data/ru-stress-allowed.tsv names are right although the dump lacks them.
The stressed words the dump does not have are listed too: nothing vouches for them but a reader.
Without files, data/ru-sr and data/en/ru are checked. build_json.py runs this for a Russian deck.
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
    """The word as it is looked up: no stress, and ё as е, which it is often taken for."""
    return w.replace(ACUTE, "").lower().replace("ё", "е")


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


def dictionary_words(card):
    """The words a card gives in their dictionary form: the headword and the words it links to."""
    if card.get("pos") in ("phrase", "compare", "note"):
        return
    for text in [card.get("acc", ""), *card.get("syn", []), *card.get("ant", []),
                 *(r["ru"] for r in card.get("related", []) if "ru" in r)]:
        if " " not in text:
            yield from stressed_words(text)


def main_only(w):
    """The word without its secondary stresses, which come before the main one."""
    *first, last = w.split(ACUTE)
    return "".join(first) + ACUTE + last if first else w


def read_dump(path, need):
    """The stressed forms the dump gives for each bare word of need, also with the main stress alone:
    of any word, of the words listed on their own and not as a form of another, and of each headword
    of need."""
    known, own, lemma = defaultdict(set), defaultdict(set), defaultdict(set)
    with open(path, encoding="utf-8") as dump:
        for line in dump:
            e = json.loads(line)
            headword = bare(e.get("word", ""))
            listed = not all("form-of" in s.get("tags", []) for s in e.get("senses", []))
            for f in e.get("forms", []) + [{"form": e.get("word", ""), "tags": ["canonical"]}]:
                text, tags = f.get("form", ""), f.get("tags", [])
                if "locative" in tags:
                    text = text.split(" ")[-1]  # "в саду́", unlike the dative "са́ду"
                if " " in text or "romanization" in tags:
                    continue
                for w in stressed_words(text):
                    if bare(w) in need:
                        known[bare(w)] |= {w, main_only(w)}
                        if headword in need and listed:
                            lemma[headword, bare(w)] |= {w, main_only(w)}
                        if listed and bare(w) == headword:
                            own[headword] |= {w, main_only(w)}
    return known, own, lemma


def compare(dump, paths, allowed):
    """(file, key, word, the forms of the dump) of each word the dump stresses otherwise, and
    (file, key, word) of each word it does not have."""
    found = []
    for p in paths:
        for card in map(json.loads, p.read_text(encoding="utf-8").splitlines()):
            linked = set(dictionary_words(card))
            forms = set(stressed_words(card.get("forms", "")))
            found += [(p.name, card["key"], w, w in linked, w in forms) for s in strings(card) for w in stressed_words(s)]
    # A compound the dump may lack, "же́нщина-врач", is looked up by its parts too.
    known, own, lemma = read_dump(dump, {bare(w) for _, key, word, *_ in found for w in (key, word, *word.split("-"))})
    if found and not known:
        raise ValueError(f"{dump} has none of the words of the cards: not the Russian dump, or an empty one")
    wrong, unknown = [], []
    for name, key, w, linked, form in dict.fromkeys(found):
        right = (own[bare(w)] if linked else None) or (lemma[bare(key), bare(w)] if form else None) or known[bare(w)]
        if not right and "-" in w:
            parts = [(p, known[bare(p)]) for p in w.split("-") if stressed_words(p)]
            if all(known[bare(p)] for p, _ in parts):
                right = {w} if all(p in forms for p, forms in parts) else {f for _, forms in parts for f in forms}
        if w in allowed or w in right:
            continue
        if right:
            wrong.append((name, key, w, sorted(right)))
        else:
            unknown.append((name, key, w))
    return wrong, unknown


def run(dump, paths):
    """Print what compare() finds. True if no stress differs."""
    allowed = {line.split("\t")[0] for line in ALLOWED.read_text(encoding="utf-8").splitlines()}
    wrong, unknown = compare(dump, paths, allowed)
    for name, key, w in unknown:
        print(f"not in the dump\t{name}\t{key}\t{w}")
    for name, key, w, right in wrong:
        print(f"WRONG STRESS\t{name}\t{key}\t{w}\t{' / '.join(right)}")
    print(f"stress: {len(wrong)} wrong, {len(unknown)} not in the dump")
    return not wrong


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    paths = [Path(a) for a in sys.argv[2:]] or \
        [p for d in ("ru-sr", "ru-sr/words", "en/ru") for p in sorted((DATA / d).glob("*.jsonl"))]
    try:
        ok = run(sys.argv[1], paths)
    except (OSError, ValueError) as err:
        sys.exit(f"check_ru_stress.py: {err}")
    sys.exit(not ok)


if __name__ == "__main__":
    main()
