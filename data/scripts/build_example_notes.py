#!/usr/bin/env python3
"""Write dict/notes/: the notes that say why an example sentence is built the way it is.

A note explains one example of one card in the user's language: a tense, a case, a numeral, an
aspect, the place of a clitic. The apps do not carry the notes: they fetch them from the site
when the user asks, so the source lives here and the site serves small files by card key.

Source: data/example-notes/<deck>.jsonl, a note a line: {"key", "sr", "note"}. "sr" is the
example as the deck has it; the field is named after the language learned, as in the cards.

Output for each deck with a source, in dict/notes/<deck>/:
- <shard>.json: {"format": 1, "notes": {key: [{"sr", "note"}]}} for the cards whose key falls
  into the shard (shard()), the notes of a card in the order of the source;
- index.json: {"format": 1, "shards": {shard: sha256 of its file}, "ids": [...]}, the ids
  (note_id()) of every note sorted. The apps fetch it once a day: the ids tell which examples
  have a note before anything else is fetched, the hashes whether a shard kept is current.

A note belongs to the sentence, not to the place of the example on its card: an example
reworded, a fix the apps fetch with a dictionary patch included, has no note until it is
written again. Stress marks and the brackets around the headword do not count, so marking the
stress anew keeps the notes. tests/example-notes.json keeps the apps' ids and shards in step.

Usage: build_example_notes.py           write dict/notes/
       build_example_notes.py --check   exit 1 when dict/notes/ is not what this would write
"""
import hashlib
import json
import os
import sys
import unicodedata
from pathlib import Path

# RECI_ROOT points the script at another checkout; the tests use it.
ROOT = Path(os.environ.get("RECI_ROOT") or Path(__file__).resolve().parents[2])
ASSETS = ROOT / "app" / "app" / "src" / "main" / "assets"
SOURCE = ROOT / "data" / "example-notes"
OUT = ROOT / "dict" / "notes"
MAX_NOTE = 250
# The stress and length marks of Serbian and the Russian stress.
MARKS = set("\u0300\u0301\u0302\u0304\u030f\u0311")
# The letters each language writes a note or a quote in: a word outside braces is in the user's
# language, one inside them in the language learned.
LETTERS = {
    "sr": set("абвгдђежзијклљмнњопрстћуфхцчџш"),
    "ru": set("абвгдеёжзийклмнопрстуфхцчшщъыьэюя"),
}


def normalize(sentence):
    """The sentence without the brackets and braces of the card and without stress marks."""
    d = unicodedata.normalize("NFD", sentence)
    return unicodedata.normalize("NFC", "".join(ch for ch in d if ch not in MARKS and ch not in "[]{}"))


def fnv(text):
    """32-bit FNV-1a of the UTF-8 bytes, as 8 hex digits: quick to compute in every app."""
    h = 0x811C9DC5
    for b in text.encode():
        h = ((h ^ b) * 0x01000193) & 0xFFFFFFFF
    return f"{h:08x}"


def note_id(key, sentence):
    return fnv(key + "\n" + normalize(sentence))


def shard(key):
    return fnv(key)[:2]


def check_note(text, target, native):
    """What is wrong with the text of a note, or None."""
    if not text or len(text) > MAX_NOTE:
        return f"length {len(text)}, 1..{MAX_NOTE}"
    if unicodedata.normalize("NFC", text) != text or any(unicodedata.combining(ch) for ch in text):
        return "stress marks or a text not in NFC"
    if "[" in text or "]" in text:
        return "square brackets"
    inside = False
    quoted = ""
    for ch in text:
        if ch in "{}":
            if (ch == "{") == inside:
                return "unbalanced braces"
            if inside and not any(c.isalpha() for c in quoted):
                return "braces without a word"
            inside, quoted = ch == "{", ""
            continue
        if inside:
            quoted += ch
        if ch.isalpha() and ch.lower() not in LETTERS[target if inside else native]:
            return f"«{ch}» {'inside' if inside else 'outside'} braces"
    return "unbalanced braces" if inside else None


def decks():
    return json.loads((ASSETS / "decks.json").read_text(encoding="utf-8"))


def build():
    """{path under dict/notes/: bytes}; exits on the first wrong note."""
    files = {}
    for deck in decks():
        src = SOURCE / f"{deck['id']}.jsonl"
        if not src.exists():
            continue
        target, native = deck["target"], deck["native"]
        cards = {w["key"]: w for w in json.loads((ASSETS / deck["words"]).read_text(encoding="utf-8"))}
        shards, ids = {}, {}
        for n, line in enumerate(src.read_text(encoding="utf-8").splitlines(), 1):
            if not line.strip():
                continue
            where = f"{src.relative_to(ROOT)}:{n}"
            e = json.loads(line)
            if set(e) != {"key", target, "note"}:
                sys.exit(f"{where}: fields {sorted(e)}, want key, {target}, note")
            key, sentence, note = e["key"], e[target], e["note"]
            card = cards.get(key)
            if card is None:
                sys.exit(f"{where}: no card {key}")
            if normalize(sentence) not in {normalize(x[target]) for x in card.get("examples", [])}:
                sys.exit(f"{where}: {key} has no example {sentence}")
            if wrong := check_note(note, target, native):
                sys.exit(f"{where}: {wrong}")
            nid = note_id(key, sentence)
            if nid in ids:
                same = ids[nid] == (key, normalize(sentence))
                sys.exit(f"{where}: {'a second note on this example' if same else 'the id of another note: ' + str(ids[nid])}")
            ids[nid] = (key, normalize(sentence))
            shards.setdefault(shard(key), {}).setdefault(key, []).append({target: sentence, "note": note})
        sums = {}
        for s, notes in sorted(shards.items()):
            data = json.dumps({"format": 1, "notes": dict(sorted(notes.items()))}, ensure_ascii=False, indent=1).encode() + b"\n"
            files[f"{deck['id']}/{s}.json"] = data
            sums[s] = hashlib.sha256(data).hexdigest()
        index = {"format": 1, "shards": sums, "ids": sorted(ids)}
        files[f"{deck['id']}/index.json"] = json.dumps(index, indent=1).encode() + b"\n"
    return files


def current():
    return {str(p.relative_to(OUT)): p.read_bytes() for p in OUT.glob("*/*.json")} if OUT.exists() else {}


def write():
    files, old = build(), current()
    for name in set(old) - set(files):
        (OUT / name).unlink()
    for name, data in files.items():
        (OUT / name).parent.mkdir(parents=True, exist_ok=True)
        (OUT / name).write_bytes(data)
    print(f"dict/notes/: {len(files)} files")


def main():
    if "--check" not in sys.argv:
        write()
        return
    files, old = build(), current()
    if old != files:
        stale = sorted(set(old) ^ set(files) | {n for n in files if old.get(n) != files[n]})
        sys.exit("dict/notes/ is out of date, run data/scripts/build_example_notes.py: " + ", ".join(stale))
    print(f"dict/notes/ is up to date: {len(files)} files")


if __name__ == "__main__":
    main()
