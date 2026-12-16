#!/usr/bin/env python3
"""Put stress marks on the forms a card lists ("мн. другари"), as its formsAcc field.

Usage: accent_forms.py <sh.jsonl> [--dry-run]

The forms of a card stay bare, which the search and the tables of forms work with; formsAcc
lists the words of forms that have marks, and the apps show them under the accent setting.
A form gets marks only when nothing leaves doubt where the stress falls (accent_examples.py):
- data/form-accents.tsv, checked by hand, comes first: key, the form, the form with its marks;
- else the inflection tables of the card's own word in the Wiktionary (kaikki.org) dump give
  the form with one stressed syllable, and all of them agree on the syllable and the kind of
  stress. A form that two cases write alike but stress differently (дана, gen. sg. and gen.
  pl.) stays bare.
Only the words after ген., мн., зв. and the like on the card of a noun are looked at; the
other words, such as "два пута" that counts or a partner of another gender, are left bare. The field is made again each run. Changed files are rewritten in place;
the counts go to stderr.
"""
import json
import re
import sys
import unicodedata
from collections import Counter, defaultdict
from pathlib import Path

import accent_examples as ae

ROOT = Path(__file__).resolve().parents[2]
LABEL = re.compile(r"^\s*(?:ген\.\s*мн\.|ген\.|мн\.|зв\.|дат\.|вин\.|лок\.|инстр\.)\s*")
CYR_WORD = re.compile(r"^[а-яђјљњћџ]+$")


def listed(forms):
    """The single words a line of forms gives as forms of the word itself: ["другари"]."""
    out = []
    for part in forms.split(";"):
        piece_label = False
        for piece in part.split(","):
            m = LABEL.match(piece)
            if m:
                piece_label = True
                piece = piece[m.end():]
            elif not piece_label:
                continue
            for w in piece.split("/"):
                w = w.strip()
                if CYR_WORD.match(w):
                    out.append(w)
    return out


def manual():
    path = ROOT / "data" / "form-accents.tsv"
    out = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            k, form, acc = line.split("\t")
            assert ae.nfd(acc).replace("̄", "") != ae.nfd(form) and ae.key(acc) == ae.key(form), line
            out[(k, form)] = unicodedata.normalize("NFC", acc)
    return out


def main():
    dump = sys.argv[1]
    dry = "--dry-run" in sys.argv
    by_lemma, _ = ae.index(dump)
    by_key = defaultdict(list)
    for (lem, pos), d in by_lemma.items():
        by_key[lem].append((pos, d))
    hand = manual()
    stat = Counter()
    for path in sorted((ROOT / "data" / "words").glob("*.jsonl")):
        lines = path.read_text(encoding="utf-8").splitlines()
        changed = False
        for n, line in enumerate(lines):
            if not line.strip():
                continue
            card = json.loads(line)
            if card.get("pos") != "noun" or not card.get("forms"):
                continue
            head = card["cyr"][:-3] if card["cyr"].endswith(" се") else card["cyr"]
            own = [d for p, d in by_key.get(ae.key(head), []) if p == ae.POS.get(card["pos"])]
            acc = []
            for w in listed(card["forms"]):
                stat["words"] += 1
                a = hand.get((card["key"], w))
                if a is None:
                    a = ae.pick([f for d in own for f in d.get(ae.key(w), [])])
                    a = a and ae.apply(w, a)
                if a and a not in acc:
                    acc.append(a)
                    stat["marked"] += 1
            if acc:
                stat["cards"] += 1
            old = card.get("formsAcc", [])
            if acc != old:
                card.pop("formsAcc", None)
                if acc:
                    card = {k: v for kv in card.items() for k, v in ([kv] + ([("formsAcc", acc)] if kv[0] == "forms" else []))}
                lines[n] = json.dumps(card, ensure_ascii=False, separators=(",", ":"))
                changed = True
        if changed and not dry:
            path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(dict(stat), file=sys.stderr)


if __name__ == "__main__":
    main()
