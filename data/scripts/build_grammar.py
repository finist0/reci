#!/usr/bin/env python3
"""Validate the grammar reference of every deck and copy it into the app's assets.

A deck of assets/decks.json with a "grammar" file has its reference written in
data/grammar/<deck id>.json: a JSON array of topics {id, group, title, blocks}. The text is in
the deck's own language (native), {...} marks the language learned (target), and an "ex" block
holds an example under the codes of both languages, like the examples of the cards:
{"type": "ex", "sr": ..., "en": ...}. A source of a deck that has no reference yet is checked
all the same, so that a reference can be written before it is switched on.

The checks are by language: the letters inside the braces and outside them, the topics the apps
link to, the shape of the blocks. A reference that translates another one of the same language
learned (sr-en from sr-ru) is compared with it, and what the translation lacks is listed; that is
a note for whoever keeps the two in step, never an error.

Usage: build_grammar.py            write the assets and dict/
       build_grammar.py --check    exit 1 when a source has errors or an asset is out of date
       build_grammar.py --verbose  also list where a translation differs from its original
"""
import json
import os
import re
import sys
import unicodedata
from pathlib import Path

import build_patches

# RECI_ROOT points the script at another checkout; the tests use it.
ROOT = Path(os.environ.get("RECI_ROOT") or Path(__file__).resolve().parents[2])
SRC = "data/grammar"
ASSETS = "app/app/src/main/assets"
# The links of the cards and of the tables of forms, by language learned: every topic the apps
# may link to (Grammar.links, Grammar.formsLinks), shared with their tests.
LINKS = "tests/grammar-links.json"

# The topics every reference of a language learned has, in this order of the original.
IDS = {
    "sr": [
        "alphabet", "stress", "gender", "cases", "noun-m", "noun-n", "noun-f-a", "noun-f-cons", "prepositions",
        "pronouns", "possessive", "clitics", "biti", "present", "perfect", "future", "aspect",
        "da-present", "modal", "imperative", "conditional", "questions", "negation", "adjectives",
        "comparison", "numbers", "false-friends",
    ],
    "ru": [
        "alphabet", "stress", "gender", "cases", "noun-m-n", "noun-f", "gen-plural", "prepositions",
        "pronouns", "possessive", "adjectives", "comparison", "numbers", "byt", "present", "past",
        "future", "aspect", "motion", "reflexive", "imperative", "conditional", "impersonal",
        "negation", "questions",
    ],
}
# The reference the others of a language learned translate.
ORIGINAL = {"sr": "sr-ru", "ru": "ru-sr"}
# The table of letters of an alphabet has the letters of both scripts outside the braces.
LETTERS = "alphabet"

BLOCKS = {"p": ("text",), "tip": ("text",), "list": ("items",), "table": ("head", "rows"), "ex": ()}
BRACED = re.compile(r"\{([^{}]*)\}")
LATIN = re.compile(r"[A-Za-zčćžšđČĆŽŠĐ]")
CYRILLIC = re.compile(r"[Ѐ-ӿ]")
SERBIAN_ONLY = re.compile(r"[ђјљњћџЂЈЉЊЋЏ]")
RUSSIAN_ONLY = re.compile(r"[ыэъёщЫЭЪЁЩ]")
# Russian letters a Serbian text never has: ь and the vowels after a soft consonant too.
NOT_SERBIAN = re.compile(r"[ыэъёщйяюьЫЭЪЁЩЙЯЮЬ]")
ACUTE = "́"
RU_VOWELS = set("аеёиоуыэюяАЕЁИОУЫЭЮЯ")
WORD = re.compile(r"[А-Яа-яЁё́]+")


def target_errors(s, lang):
    """What is wrong with a text in the language learned."""
    if LATIN.search(s.replace("|", "")):
        yield "Latin letters"
    if lang == "sr" and RUSSIAN_ONLY.search(s):
        yield "Russian-only letters"
    if lang == "ru" and SERBIAN_ONLY.search(s):
        yield "Serbian-only letters"


def native_errors(s, lang):
    """What is wrong with a text in the deck's own language, outside the braces."""
    if lang == "ru" and SERBIAN_ONLY.search(s):
        yield "Serbian-only letters outside braces"
    if lang == "sr" and NOT_SERBIAN.search(s):
        yield "Russian letters outside braces"
    if lang == "en" and CYRILLIC.search(s):
        yield "Cyrillic outside braces"


def unstressed(s):
    """Russian words of two syllables and more in a braced text with no stress mark on them.
    An ending ({-ов}) is not a word; a stem and its ending ({сло|ва}) are one. A word of one
    syllable has a mark only where it takes the stress of the next one ({не́ было}, {на́ ночь})."""
    s = unicodedata.normalize("NFC", s.replace("|", ""))
    if s.startswith("-"):
        return []
    out = []
    taken = False
    for w in WORD.findall(s):
        syllables = sum(ch in RU_VOWELS for ch in w)
        if syllables >= 2 and ACUTE not in w and "ё" not in w.lower() and not taken:
            out.append(w)
        taken = syllables == 1 and ACUTE in w
    return out


def outside(s):
    return BRACED.sub("", s)


def texts(block):
    """(column or None, text) of the parts of a block in the deck's own language, with braces."""
    t = block["type"]
    if t in ("p", "tip"):
        yield None, block.get("text", "")
    elif t == "list":
        for s in block.get("items", []):
            yield None, s
    elif t == "table":
        for c, s in enumerate(block.get("head", [])):
            yield c, s
        for row in block.get("rows", []):
            for c, s in enumerate(row):
                yield c, s


def check(deck, topics, linked=()):
    """The errors of a deck's reference: a list of strings."""
    target, native = deck["target"], deck["native"]
    errs = []
    if not isinstance(topics, list):
        return ["the reference is not a list of topics"]
    ids = [t.get("id") for t in topics]
    for dup in sorted({i for i in ids if ids.count(i) > 1}):
        errs.append(f"topic {dup} twice")
    required = IDS.get(target)
    if required is not None:
        errs += [f"missing topic {i}" for i in required if i not in ids]
        errs += [f"unknown topic {i}" for i in ids if i not in required]
    errs += [f"missing topic {i}, the apps link to it" for i in linked if i not in ids and (required is None or i not in required)]

    def text(s, where):
        if s.count("{") != s.count("}") or "{" in outside(s) or "}" in outside(s):
            errs.append(f"{where}: unbalanced braces in {s!r}")
            return
        for m in BRACED.findall(s):
            for e in target_errors(m, target):
                errs.append(f"{where}: {e} in {m!r}")
            if target == "ru":
                for w in unstressed(m):
                    errs.append(f"{where}: no stress mark on {w!r}")
        return outside(s)

    for t in topics:
        tid = t.get("id")
        for f in ("id", "group", "title", "blocks"):
            if not t.get(f):
                errs.append(f"{tid}: missing {f}")
        for f in ("group", "title"):
            rest = text(t.get(f) or "", f"{tid}: {f}")
            for e in native_errors(rest or "", native):
                errs.append(f"{tid}: {e} in the {f} {t.get(f)!r}")
        for n, b in enumerate(t.get("blocks") or []):
            where = f"{tid}#{n}"
            kind = b.get("type")
            if kind not in BLOCKS:
                errs.append(f"{where}: bad block type {kind!r}")
                continue
            for f in BLOCKS[kind]:
                if f not in b:
                    errs.append(f"{where}: missing {f}")
            if kind == "table":
                width = len(b.get("head", []))
                for r in b.get("rows", []):
                    if len(r) != width:
                        errs.append(f"{where}: row width {len(r)} != head width {width}: {r}")
            if kind == "ex":
                fields = set(b) - {"type"}
                if fields != {target, native}:
                    errs.append(f"{where}: an example has {sorted(fields)}, not {sorted({target, native})}")
                ex = b.get(target, "")
                if "{" in ex or "}" in ex:
                    errs.append(f"{where}: braces in an example {ex!r}")
                for e in target_errors(ex.replace("[", "").replace("]", ""), target):
                    errs.append(f"{where}: {e} in the example {ex!r}")
                if target == "ru":
                    for w in unstressed(ex.replace("[", "").replace("]", "")):
                        errs.append(f"{where}: no stress mark on {w!r}")
                tr = b.get(native, "")
                if "{" in tr or "}" in tr:
                    errs.append(f"{where}: braces in a translation {tr!r}")
                for e in native_errors(tr, native):
                    errs.append(f"{where}: {e} in the translation {tr!r}")
                continue
            for col, s in texts(b):
                rest = text(s, where)
                if rest is None or kind == "table" and tid == LETTERS:
                    continue
                for e in native_errors(rest, native):
                    errs.append(f"{where}: {e} in {s!r}")
    return errs


def differences(original, translation, target):
    """Where a translation lacks what its original has: the examples in the language learned,
    in their order, and the braced fragments of each topic. Notes, not errors."""
    out = []
    mine = {t["id"]: t for t in translation}
    for o in original:
        t = mine.get(o["id"])
        if t is None:
            continue
        theirs = [b.get(target, "") for b in t["blocks"] if b["type"] == "ex"]
        at = 0
        for b in o["blocks"]:
            if b["type"] != "ex":
                continue
            ex = b.get(target, "")
            try:
                at = theirs.index(ex, at) + 1
            except ValueError:
                out.append(f"{o['id']}: no example {ex!r}" + (" in this order" if ex in theirs else ""))
        frag = lambda topic: {m for b in topic["blocks"] for _, s in texts(b) for m in BRACED.findall(s)}
        for m in sorted(frag(t) - frag(o)):
            out.append(f"{o['id']}: {{{m}}} is not in the original")
    return out


def dump(topics) -> bytes:
    return json.dumps(topics, ensure_ascii=False, separators=(",", ":")).encode()


def decks(root=None):
    root = root or ROOT
    return json.loads((root / ASSETS / "decks.json").read_text(encoding="utf-8"))


def linked(root=None):
    """{language learned: topic ids the apps link to} from the shared test of the links."""
    root = root or ROOT
    f = root / LINKS
    return json.loads(f.read_text(encoding="utf-8"))["topics"] if f.exists() else {}


def build(root=None, verbose=False):
    """({asset name: bytes} to write, errors, notes) for every deck with a source."""
    root = root or ROOT
    files, errs, notes = {}, [], []
    links = linked(root)
    sources = {}
    for d in decks(root):
        src = root / SRC / f"{d['id']}.json"
        if not src.exists():
            if d.get("grammar"):
                errs.append(f"{d['id']}: no {src.relative_to(root)}")
            continue
        try:
            topics = json.loads(src.read_text(encoding="utf-8"))
        except ValueError as e:
            errs.append(f"{d['id']}: {e}")
            continue
        sources[d["id"]] = topics
        errs += [f"{d['id']}: {e}" for e in check(d, topics, links.get(d["target"], ()) if d.get("grammar") else ())]
        if d.get("grammar"):
            files[d["grammar"]] = dump(topics)
    for d in decks(root):
        original = ORIGINAL.get(d["target"])
        if d["id"] in sources and original in sources and original != d["id"]:
            found = differences(sources[original], sources[d["id"]], d["target"])
            if found:
                notes.append(f"{d['id']}: {len(found)} differences from {original}"
                             + (" (--verbose lists them)" if not verbose else ""))
                if verbose:
                    notes += [f"  {d['id']}: {f}" for f in found]
    return files, errs, notes


def stale(files, root=None):
    """The assets that are not what build() would write."""
    assets = (root or ROOT) / ASSETS
    return [n for n, data in files.items() if not (assets / n).exists() or (assets / n).read_bytes() != data]


def main():
    files, errs, notes = build(verbose="--verbose" in sys.argv)
    for n in notes:
        print(n)
    for e in errs:
        print(e, file=sys.stderr)
    assets = ROOT / ASSETS
    if errs:
        sys.exit(f"{len(errs)} errors")
    if "--check" in sys.argv:
        old = stale(files)
        if old:
            sys.exit("out of date, run data/scripts/build_grammar.py: " + ", ".join(old))
        print(f"{len(files)} references up to date")
        return
    for n, data in files.items():
        (assets / n).write_bytes(data)
    build_patches.write()
    print(f"{len(files)} references written")


if __name__ == "__main__":
    main()
