#!/usr/bin/env python3
"""Write dict/: a patch from the dictionary built into each recent release to the current one.

The apps download the patch for the dictionary they carry and apply it on top of it, so card
fixes reach them without a new release. A patch holds the changed and added cards whole, the
removed keys, and the whole grammar reference when it changed.

Each deck of decks.json has a dictionary of its own: its cards and its grammar reference (none
when its "grammar" is empty). Releases before the updater of every deck (EVERY_DECK) look for a
patch of the first deck, sr-ru, only, so only those get one; the others get the patches of every
deck they carry. A patch may bring a reference to a deck released without one.

Releases whose updater reads the word index (INDEX) get with a patch the word index of the current
cards, assets/index-<language>.txt as data/scripts/build_index.mjs made it, named by its hash, so
that a tap looks the patched cards up as quickly as the shipped ones; the manifest names it with
the patch, and the app takes the two together.

Releases are the v* tags whose tree has the apps' updater; of them, those tagged in the last six
months and always the newest one. Six months count back from the date of HEAD, so the output does
not change from one day to the next. A release that carries the current dictionary needs no patch,
so a new tag changes nothing here until the dictionary does.

build_json.py and build_grammar.py call write() after they change the assets, so a card change
always comes with its patches. Running this by hand is needed only after a release leaves the
six months.

Usage: build_patches.py           write dict/
       build_patches.py --check   exit 1 when dict/ is not what this would write
"""
import datetime
import hashlib
import json
import os
import subprocess
import sys
import unicodedata
from pathlib import Path

# RECI_ROOT points the script at another checkout; the tests use it.
ROOT = Path(os.environ.get("RECI_ROOT") or Path(__file__).resolve().parents[2])
ASSETS = "app/app/src/main/assets"
OUT = ROOT / "dict"
UPDATER = "app/app/src/main/java/org/kostja/reci/data/DictUpdate.kt"
# Releases whose Accents.kt has no strip() show the stress marks of examples and notes whatever
# the accent setting says, and read them out; their patches get these texts without the marks.
ACCENTS = "app/app/src/main/java/org/kostja/reci/data/Accents.kt"
STRESS_SET = set("\u030f\u0311\u0300\u0301\u0304")
# Releases whose Translit.kt has no mixed() show the braces around the words of the other
# language in a text; their patches get the texts without the braces.
TRANSLIT = "app/app/src/main/java/org/kostja/reci/data/Translit.kt"
# Fields of a card that a release reads only if its WordJson.kt does; the patches of the others
# get the cards without them, which would only make them longer:
# - "recall": the meanings to show while a card hides its word;
# - "anim": whether a noun names a living being, for its forms;
# - "was": the keys of cards merged into this one, whose progress the release moves;
# - "formsAcc": the words of "forms" with stress marks.
WORDJSON = "app/app/src/main/java/org/kostja/reci/data/WordJson.kt"
OPTIONAL = ("recall", "anim", "was", "formsAcc")
# Releases whose updater has this line look for the patch of whatever deck is in use.
EVERY_DECK = "Patches for every deck"
# Releases whose updater has this line take the word index of the cards with a patch.
INDEX = "Patches bring the word index"
FIRST = "sr-ru"
# The decks of a checkout without decks.json.
DECKS = [{"id": FIRST, "words": "words.json", "grammar": "grammar.json"}]
KEEP = datetime.timedelta(days=183)
# Keys a release had that no card takes over, a line each: the key, a tab, why it went. The
# progress kept under them is given up on purpose; any other key a release had must stay a card
# or be named in the "was" of one, or the apps would leave its progress behind.
REMOVED = "data/removed-keys.tsv"


def git(*args, binary=False):
    out = subprocess.run(["git", "-C", str(ROOT), *args], check=True, capture_output=True)
    return out.stdout if binary else out.stdout.decode()


def base_id(words: bytes, grammar: bytes) -> str:
    """The id the apps compute from their own words.json and grammar.json."""
    return hashlib.sha256(words + b"\n" + grammar).hexdigest()[:32]


def releases():
    """(tag, date) of the releases to write patches for, newest first."""
    tags = []
    for line in git("tag", "-l", "v*", "--format=%(refname:short) %(creatordate:iso-strict)").splitlines():
        name, date = line.split(" ", 1)
        if subprocess.run(["git", "-C", str(ROOT), "cat-file", "-e", f"{name}:{UPDATER}"],
                          capture_output=True).returncode == 0:
            tags.append((name, datetime.datetime.fromisoformat(date)))
    tags.sort(key=lambda t: t[1], reverse=True)
    if not tags:
        return []
    head = datetime.datetime.fromisoformat(git("log", "-1", "--format=%cI", "HEAD").strip())
    return [tags[0]] + [t for t in tags[1:] if head - t[1] <= KEEP]


def every_deck(tag):
    """Whether the release looks for the patch of every deck, not of the first one only."""
    try:
        return EVERY_DECK in git("show", f"{tag}:{UPDATER}")
    except subprocess.CalledProcessError:
        return False


def files_at(tag, deck):
    """(words, grammar) bytes of a deck in a release, the grammar empty when the deck had no
    reference; None when the release has no such deck. The first deck is words.json and
    grammar.json in every release, also in those before decks.json."""
    if deck == FIRST:
        return (git("show", f"{tag}:{ASSETS}/words.json", binary=True),
                git("show", f"{tag}:{ASSETS}/grammar.json", binary=True))
    try:
        listed = json.loads(git("show", f"{tag}:{ASSETS}/decks.json", binary=True))
        d = next(d for d in listed if d["id"] == deck)
        words = git("show", f"{tag}:{ASSETS}/{d['words']}", binary=True)
        grammar = git("show", f"{tag}:{ASSETS}/{d['grammar']}", binary=True) if d.get("grammar") else b""
    except (subprocess.CalledProcessError, StopIteration, ValueError, KeyError):
        return None
    return words, grammar


def decks():
    """The decks of the checkout."""
    f = ROOT / ASSETS / "decks.json"
    return json.loads(f.read_bytes()) if f.exists() else DECKS


def marks_shown(tag):
    """Whether the release can hide the stress marks of examples and notes."""
    try:
        return "fun strip(" in git("show", f"{tag}:{ACCENTS}")
    except subprocess.CalledProcessError:
        return False


def reads_braces(tag):
    """Whether the release shows a text with braces in the scripts of its two languages."""
    try:
        return "fun mixed(" in git("show", f"{tag}:{TRANSLIT}")
    except subprocess.CalledProcessError:
        return False


def reads(tag, field):
    """Whether the release reads the field of a card."""
    try:
        return f'"{field}" ->' in git("show", f"{tag}:{WORDJSON}")
    except subprocess.CalledProcessError:
        return False


def without(words, field):
    """The dictionary without the field, for releases that do not read it."""
    return [{k: v for k, v in w.items() if k != field} for w in words]


def bare(text):
    """The text without the stress marks of Cyrillic vowels and р; ѐ and ѝ lose theirs too."""
    d = unicodedata.normalize("NFD", text)
    out, vowel = [], False
    for ch in d:
        if ch not in STRESS_SET or not vowel:
            out.append(ch)
        if unicodedata.category(ch) != "Mn":
            vowel = ch in "аеиоурАЕИОУР"
    out = "".join(out)
    return text if out == d else unicodedata.normalize("NFC", out)


def unmarked(words):
    """The dictionary with no stress marks in examples and notes, for older releases. Those had
    sr-ru patches only, whose examples are under "sr"."""
    out = []
    for w in words:
        w = dict(w)
        if "note" in w:
            w["note"] = bare(w["note"])
        if "examples" in w:
            w["examples"] = [{**e, "sr": bare(e["sr"])} for e in w["examples"]]
        out.append(w)
    return out


def unbraced(words):
    """The dictionary with the braces of its texts dropped, for older releases."""
    def drop(x):
        if isinstance(x, str):
            return x.replace("{", "").replace("}", "")
        if isinstance(x, list):
            return [drop(i) for i in x]
        if isinstance(x, dict):
            return {k: drop(v) for k, v in x.items()}
        return x
    return [drop(w) for w in words]


def patch(base_words, base_grammar, words, grammar):
    """What turns the base dictionary into the current one."""
    old = {w["key"]: w for w in base_words}
    keys = {w["key"] for w in words}
    return {
        "format": 1,
        "words": [w for w in words if old.get(w["key"]) != w],
        "removed": sorted(k for k in old if k not in keys),
        "grammar": grammar if grammar != base_grammar else None,
    }


def apply(base_words, base_grammar, p):
    """The apps' side, used here to check every patch before it is written."""
    by_key = {w["key"]: w for w in base_words}
    for k in p["removed"]:
        by_key.pop(k, None)
    for w in p["words"]:
        by_key[w["key"]] = w
    words = sorted(by_key.values(), key=lambda w: (w["rank"], w["key"]))
    return words, p["grammar"] if p["grammar"] is not None else base_grammar


def dump(obj) -> bytes:
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode()


def parsed(grammar: bytes):
    """A reference; none (b"") is an empty one."""
    return json.loads(grammar) if grammar else []


def dropped():
    """Keys of any release that the decks of its language learned lost without a trace. The decks
    of one language share the progress, so a key only one of them dropped is not lost."""
    removed = ROOT / REMOVED
    gone = {line.split("\t")[0] for line in removed.read_text(encoding="utf-8").splitlines() if line.strip()} \
        if removed.exists() else set()
    tags = git("tag", "-l", "v*").split()
    stores = {}
    for d in decks():
        stores.setdefault(d.get("target", "sr"), []).append(d)
    lost = set()
    for group in stores.values():
        now, was = set(), set()
        for d in group:
            for w in json.loads((ROOT / ASSETS / d["words"]).read_bytes()):
                now.add(w["key"])
                was.update(w.get("was", []))
        for tag in tags:
            for d in group:
                got = files_at(tag, d["id"])
                if got is not None:
                    lost |= {w["key"] for w in json.loads(got[0])} - now - was - gone
    return sorted(lost)


def reads_index(tag):
    return INDEX in git("show", f"{tag}:{UPDATER}")


def index_file(target):
    """The name and bytes of the word index of the decks teaching target, as dict/ holds it."""
    data = (ROOT / ASSETS / f"index-{target}.txt").read_bytes()
    return f"index-{target}-{hashlib.sha256(data).hexdigest()[:16]}.txt", data


def build():
    """{file name: bytes} of everything dict/ should hold."""
    if lost := dropped():
        sys.exit(f"cards of a release gone with no card naming them in \"was\" nor a line in {REMOVED}: "
                 + ", ".join(lost))
    files, entries, owners = {}, {}, {}
    tags = releases()
    for deck in decks():
        words_bytes = (ROOT / ASSETS / deck["words"]).read_bytes()
        grammar_bytes = (ROOT / ASSETS / deck["grammar"]).read_bytes() if deck.get("grammar") else b""
        # The apps find their patch by this id alone: two decks with one id would get each other's.
        other = owners.setdefault(base_id(words_bytes, grammar_bytes), deck["id"])
        if other != deck["id"]:
            sys.exit(f"{deck['id']} and {other} have the same dictionary, so the same patch id")
        words, grammar = json.loads(words_bytes), parsed(grammar_bytes)
        first = deck["id"] == FIRST
        at = {}
        for tag, _ in tags:
            got = files_at(tag, deck["id"]) if first or every_deck(tag) else None
            if got is not None:
                at[tag] = got
        bases = {tag: base_id(*got) for tag, got in at.items()}
        # Releases with the same dictionary share a patch, so one that shows the marks unhidden
        # decides for all of them.
        shown = {bid: all(marks_shown(t) for t in bases if bases[t] == bid) for bid in bases.values()}
        braces = {bid: all(reads_braces(t) for t in bases if bases[t] == bid) for bid in bases.values()}
        read = {f: {bid: all(reads(t, f) for t in bases if bases[t] == bid) for bid in bases.values()} for f in OPTIONAL}
        index = {bid: all(reads_index(t) for t in bases if bases[t] == bid) for bid in bases.values()}
        for tag, _ in tags:
            if tag not in at:
                continue
            bw, bg = at[tag]
            bid = bases[tag]
            if bid == base_id(words_bytes, grammar_bytes):
                continue
            if not first and not (shown[bid] and braces[bid]):
                sys.exit(f"{tag} reads the patches of {deck['id']} but not the marks or braces of its texts")
            base_words, base_grammar = json.loads(bw), parsed(bg)
            target = words if shown[bid] else unmarked(words)
            if not braces[bid]:
                target = unbraced(target)
            for f in OPTIONAL:
                if not read[f][bid]:
                    target = without(target, f)
            p = {**patch(base_words, base_grammar, target, grammar), "base": bid}
            if apply(base_words, base_grammar, p) != (target, grammar):
                sys.exit(f"the {deck['id']} patch for {tag} does not give the current dictionary")
            if entries.get(bid, {}).get("deck", deck["id"]) != deck["id"]:
                sys.exit(f"{tag}: {deck['id']} and {entries[bid]['deck']} had the same dictionary, so the same patch id")
            data = dump(p)
            name = f"patch-{bid}.json"
            files[name] = data
            entries[bid] = {"release": tag, "deck": deck["id"], "file": name,
                            "sha256": hashlib.sha256(data).hexdigest(), "size": len(data)}
            if index[bid]:
                # The index is made of the current cards: the patched ones must be those.
                if target != words:
                    sys.exit(f"{tag} reads the word index of {deck['id']} but gets its cards changed")
                iname, idata = index_file(deck.get("target", deck["id"][:2]))
                files[iname] = idata
                entries[bid]["index"] = {"file": iname, "sha256": hashlib.sha256(idata).hexdigest(), "size": len(idata)}
    files["manifest.json"] = json.dumps({"format": 1, "patches": entries}, ensure_ascii=False, indent=1).encode() + b"\n"
    return files


def current():
    if not OUT.exists():
        return {}
    # The other files of dict/ are not made here: the notes and the catalogue of Anki decks.
    return {p.name: p.read_bytes() for g in ("manifest.json", "patch-*.json", "index-*.txt") for p in OUT.glob(g)}


def write():
    files, old = build(), current()
    OUT.mkdir(exist_ok=True)
    for name in set(old) - set(files):
        (OUT / name).unlink()
    for name, data in files.items():
        (OUT / name).write_bytes(data)
    print(f"dict/: {sum(n.startswith('patch-') for n in files)} patches")


def main():
    if "--check" not in sys.argv:
        write()
        return
    files, old = build(), current()
    if old != files:
        stale = sorted(set(old) ^ set(files) | {n for n in files if old.get(n) != files[n]})
        sys.exit("dict/ is out of date, run data/scripts/build_patches.py: " + ", ".join(stale))
    print(f"dict/ is up to date: {sum(n.startswith('patch-') for n in files)} patches")


if __name__ == "__main__":
    main()
