"""Build the offline profiles from Ubuntu's IBus Unicode CLDR annotations.

Run /usr/bin/python3 data/scripts/build_anki_languages.py with ibus-data and
gir1.2-ibus-1.0 installed. Each locale contributes its most frequent
annotation tokens, with independent budgets for both Serbian scripts.
Negative controls use the same source except for the closed-class Esperanto
inventory below. Vocabulary fixtures are evaluation inputs only.
"""

from collections import Counter
import json
from pathlib import Path
import unicodedata

import gi
gi.require_version("IBus", "1.0")
from gi.repository import IBus

TAGS = "sr hr bs ru uk bg en de fr es it pt pl tr el ar he hi zh ja ko".split()
ROOT = Path(__file__).resolve().parents[2]
LATIN = {"sr", "hr", "bs", "de", "en", "fr", "it", "pt", "es", "tr", "pl"}


def tokens(s):
    word = []
    for c in unicodedata.normalize("NFC", s).lower():
        category = unicodedata.category(c)[0]
        if category == "L" or (word and category == "M"):
            word.append(c)
        elif word:
            yield "".join(word)
            word.clear()
    if word:
        yield "".join(word)


def profile(tag):
    if tag == "und-eo":
        # An authored closed-class inventory substitutes for missing IBus data.
        return "mi vi li ŝi ĝi ni ili oni si la de el en ĉe je al pri por per pro kun sen sub sur trans tra krom ĝis inter kontraŭ kaj aŭ sed ĉar se ke ĉu ne jes"
    selected = []
    locales = ["sr_Latn", "sr"] if tag == "sr" else [tag.removeprefix("und-")]
    for locale in locales:
        data = IBus.EmojiData.load(f"/usr/share/ibus/dicts/emoji-{locale}.dict")
        if not data:
            raise ValueError(f"missing IBus annotations for {locale}")
        words = Counter()
        for emoji in data:
            for text in emoji.get_annotations():
                words.update(tokens(text))
        if locale == "sr" or tag in {"bg", "uk", "ru", "und-sv", "und-nl"}:
            size = 750
        else:
            size = 1500 if tag in LATIN else 300
        selected.extend(w for w, _ in words.most_common(size))
    return " ".join(dict.fromkeys(selected))


if __name__ == "__main__":
    profiles = {tag: profile(tag) for tag in [*TAGS, "th", "hy", "ka", "ur", "fa", "und-nl", "und-sv", "und-eo", "und-sl", "und-sk", "und-cs", "und-be", "und-mk"]}
    output = json.dumps(profiles, ensure_ascii=False, indent=2) + "\n"
    assert len(output.encode()) <= 256 * 1024
    (ROOT / "app/app/src/main/assets/anki-languages.json").write_text(output, encoding="utf-8")
