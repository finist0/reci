#!/usr/bin/env python3
"""Merge data/words/*.jsonl into the app's assets/words.json, validating entries.

With --deck ru-sr it builds the deck for Serbian speakers learning Russian instead, from
data/ru-sr/words/ into assets/words-ru-sr.json. The English decks sr-en and ru-en take the cards
of sr-ru and ru-sr and the English side of each card from data/en/sr/ and data/en/ru/.

Levels are assigned here from the frequency order of the accepted words, so the
generated entries only carry the frequency rank of their source candidate.

A refused card, or one the deck had before and has no more, stops the build before it writes
anything, and makes --check fail: see lost_cards() for how a card is taken out on purpose.
"""
import difflib
import functools
import json
import os
import re
import subprocess
import sys
import unicodedata
from pathlib import Path

import build_patches
import check_ru_stress
import mixed_text
from accent_examples import to_lat

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app" / "app" / "src" / "main" / "assets"
# What one learns -> from which native language: sources and the asset the apps load.
DECKS = {
    "sr-ru": {"src": ROOT / "data" / "words", "out": ASSETS / "words.json", "target": "sr", "native": "ru",
              "tips": ROOT / "data" / "tips.jsonl"},
    "ru-sr": {"src": ROOT / "data" / "ru-sr" / "words", "out": ASSETS / "words-ru-sr.json", "target": "ru", "native": "sr",
              "tips": ROOT / "data" / "ru-sr" / "tips.jsonl"},
    "sr-en": {"src": ROOT / "data" / "words", "en": ROOT / "data" / "en" / "sr", "out": ASSETS / "words-sr-en.json",
              "target": "sr", "native": "en"},
    "ru-en": {"src": ROOT / "data" / "ru-sr" / "words", "en": ROOT / "data" / "en" / "ru", "out": ASSETS / "words-ru-en.json",
              "target": "ru", "native": "en"},
}
DECK = DECKS[sys.argv[sys.argv.index("--deck") + 1] if "--deck" in sys.argv else "sr-ru"]
SRC = DECK["src"]
OUT = DECK["out"]

# The Wiktionary dump the Russian stresses are compared with, too big for the repository.
RU_DUMP = Path(os.environ["RECI_RU_DUMP"] if "RECI_RU_DUMP" in os.environ else ROOT.parent / "reci.serbian.local" / "raw" / "kaikki" / "ru.jsonl")

TOPICS = {
    "basic", "people", "family", "body", "health", "home", "food", "clothes", "city",
    "transport", "travel", "nature", "weather", "animals", "time", "numbers", "colors",
    "work", "education", "money", "communication", "emotions", "character", "leisure",
    "culture", "tech", "society", "actions", "qualities", "abstract",
}
POS = {"noun", "verb", "adj", "adv", "pron", "prep", "conj", "num", "part", "interj", "phrase", "compare", "note"}
# Upper bound (by position in frequency order) of each level A1..B2; the rest is C1.
LEVEL_BOUNDS = (500, 1100, 2000, 3000)
LATIN = re.compile(r"[A-Za-zčćžšđČĆŽŠĐ]")
CYR_RU_ONLY = re.compile(r"[ыэъёщЫЭЪЁЩ]")
# Also not Serbian, but the forms of a Serbian word note things in Russian ("не склоняется").
CYR_RU_ONLY_WORD = re.compile(r"[ыэъёщяюйьЫЭЪЁЩЯЮЙЬ]")
FIELDS = ("tips", "cyr", "acc", "pos", "gram", "ruGram", "ruNoun", "forms", "anim", "meanings", "level", "topic", "rank",
          "examples", "syn", "synAcc", "ant", "antAcc", "related", "note", "recall", "was", "formsAcc")
SR_GENDER = {"м. р.": "masc", "ж. р.": "femn", "ср. р.": "neut"}
RU_GENDER = {"masc": "м. р.", "femn": "ж. р.", "neut": "ср. р."}
# The same genders in the Serbian labels of the deck for Serbian speakers learning Russian.
SR_LABEL_GENDER = {"м. р.": "masc", "ж. р.": "femn", "с. р.": "neut"}
SR_GENDER_LABEL = {g: label for label, g in SR_LABEL_GENDER.items()}
WORD = re.compile(r"[а-яё-]+", re.I)
SR_WORD = re.compile(r"[а-яђјљњћџ-]+", re.I)

try:
    import pymorphy3
    MORPH = pymorphy3.MorphAnalyzer()
except ImportError:
    MORPH = None


def sr_gender(gram):
    for label, g in SR_GENDER.items():
        if gram.startswith(label):
            return g
    return None


def ru_noun(meaning):
    """First noun in nominative in a Russian meaning and its gender, e.g. "железная дорога"."""
    for token in WORD.findall(meaning.split("(")[0]):
        for parse in MORPH.parse(token):
            if parse.tag.POS == "NOUN" and parse.tag.case == "nomn":
                return token.lower(), parse.tag.gender if parse.tag.number == "sing" else None
    return None, None


# Nouns in -а a man takes masculine words with ("тај будала", "он је варалица"): the feminine label
# of their cards is only half of their gender, and no Russian gender differs from it.
SR_COMMON_GENDER = {"битанга", "будала", "будалица", "варалица", "добрица", "избеглица", "издајица", "кукавица", "луталица",
                    "маза", "незналица", "пијандура", "пијаница", "пропалица", "самоубица", "сањалица", "свађалица",
                    "свезналица", "скитница", "спаваљица", "улизица", "хуља", "шкртица"}
SR_PREPOSITIONS = {"без", "до", "за", "због", "из", "између", "испод", "изнад", "код", "на", "над", "о", "об", "од", "око",
                   "по", "под", "поред", "после", "пре", "при", "против", "са", "с", "у", "уз", "кроз"}


def adjective_stem(word):
    """The stem an adjective keeps in its three genders: добар, добра, добро and добри give добр."""
    if word[-1] in "аоеи":
        return word[:-1]
    return word[:-2] + word[-1] if word[-2:-1] == "а" else word


def serbian_nouns():
    """What the sr-ru cards say of Serbian words: the gender of each noun by its spelling, the words
    that are not nouns, and the stems of the adjectives. A noun of common gender, or one whose cards
    disagree or name a plural ("ж. р. мн."), has no gender."""
    genders, other, adjectives = {}, set(), set()
    for path in sorted(DECKS["sr-ru"]["src"].glob("*.jsonl")):
        for line in path.read_text(encoding="utf-8").splitlines():
            if not line.strip():
                continue
            e = json.loads(line)
            if e["pos"] != "noun":
                other.add(e["cyr"])
                if e["pos"] == "adj":
                    adjectives.add(adjective_stem(e["cyr"]))
                continue
            g = None if e["cyr"] in SR_COMMON_GENDER else SR_GENDER.get(e.get("gram", ""))
            genders[e["cyr"]] = g if genders.get(e["cyr"], g) == g else None
    return genders, other, adjectives


def sr_noun(meaning, genders, other, adjectives):
    """The Serbian noun that heads a meaning and its gender. Synonyms after a comma and what follows
    a preposition ("кутијица за накит") are left out. Only adjectives the cards know may stand before
    the noun ("железничка станица"): any other word may be the head itself, with no card of its own."""
    words = SR_WORD.findall(re.split(r"[(,;]", meaning)[0].lower())
    words = words[:next((i for i, w in enumerate(words) if i and w in SR_PREPOSITIONS), len(words))]
    if len(words) == 1:
        return words[0], genders.get(words[0])
    for i, w in enumerate(words):
        if adjective_stem(w) in adjectives and i + 1 < len(words):
            continue
        return (w, genders[w]) if w in genders and w not in other else (None, None)
    return None, None


SR_TO_RU = str.maketrans({"ј": "й", "ћ": "ч", "ђ": "дж", "џ": "дж", "љ": "ль", "њ": "нь"})


def looks_alike(sr, ru):
    """True for cognates such as бол/боль, проблем/проблема, кафа/кофе. A looser likeness counts only
    with the same beginning: доказ/доказательство, but not чело/лоб."""
    a = sr.lower().translate(SR_TO_RU)
    ratio = difflib.SequenceMatcher(None, a, ru).ratio()
    if ratio >= 0.65 or (len(a) >= 4 and ru.startswith(a[:4])) or (ratio >= 0.55 and ru.startswith(a[:3])):
        return True
    skeleton = lambda w: re.sub(r"[аеиоуыэюяьйъ]", "", w)
    return len(skeleton(a)) >= 2 and skeleton(a) == skeleton(ru)


SR_LETTERS = set("абвгдђежзијклљмнњопрстћуфхцчџш")
RU_LETTERS = set("абвгдеёжзийклмнопрстуфхцчшщъыьэюя")


STRESS_SET = set("\u030f\u0311\u0300\u0301\u0304")


def unstressed(text):
    """The text without stress marks, which examples and notes may carry."""
    d = unicodedata.normalize("NFD", text)
    out, vowel = [], False
    for ch in d:
        if ch not in STRESS_SET or not vowel:
            out.append(ch)
        if unicodedata.category(ch) != "Mn":
            vowel = ch in "аеиоуряюыэёАЕИОУРЯЮЫЭЁ"
    out = "".join(out)
    return text if out == d else unicodedata.normalize("NFC", out)


def stray(text, allowed):
    return sorted({ch for ch in text if ch.isalpha() and ch.lower() not in allowed})


ARTICLES = {"compare", "note"}


def check(e):
    if e.get("pos") in ARTICLES:
        # Articles: a Russian title or a list of words, an explanation and the words discussed.
        # A note that is only a list of words needs no text that would repeat the list.
        errs = [f"missing {f}" for f in ("key", "cyr", "rank") if not e.get(f)]
        if not e.get("note", "").strip() and not (e.get("pos") == "note" and e.get("related")):
            errs.append("missing note")
        for r in e.get("related", []):
            if bad := stray(unstressed(r.get("sr", "")), SR_LETTERS | RU_LETTERS):
                errs.append(f"foreign letters {bad} in {r.get('sr')!r}")
        return errs
    errs = []
    words = [unstressed(w) for w in e.get("syn", []) + e.get("ant", []) + [r.get("sr", "") for r in e.get("related", [])]]
    sr_fields = [e.get("cyr", "")] + ([] if e.get("pos") == "phrase" else [e.get("forms", "")]) + words
    # Stress marks are fine on the bracketed words of an example and nowhere else in it.
    for x in e.get("examples", []):
        outside = re.sub(r"\[[^\]]*\]", "", x.get("sr", ""))
        if unstressed(outside) != outside:
            errs.append(f"stress mark outside the brackets in {x['sr']!r}")
        sr_fields.append(unstressed(x.get("sr", "")))
    ru_fields = list(e.get("meanings", [])) + [r.get("ru", "") for r in e.get("related", [])]
    ru_fields += [x.get("ru", "") for x in e.get("examples", [])]
    # Serbian glosses inside Russian text and Russian labels inside forms are fine;
    # look-alike letters from other scripts and stress marks are not.
    cyr = SR_LETTERS | RU_LETTERS
    for t in sr_fields + ru_fields + [e.get("gram", "")]:
        if bad := stray(t, cyr):
            errs.append(f"foreign letters {bad} in {t!r}")
    if "level" in e and (e["pos"] == "phrase" or e["level"] not in range(1, len(LEVEL_BOUNDS) + 2)):
        errs.append(f"level {e['level']!r} is not one of a word")
    # formsAcc are the words of forms with their stress marks: nothing else.
    shown = set(re.findall(r"[^\W\d_]+", re.sub(r"\{[^}]*\}", " ", e.get("forms", ""))))
    for a in e.get("formsAcc", []):
        if unstressed(a) not in shown or unstressed(a) == a:
            errs.append(f"formsAcc {a!r} is not a stressed word of forms {e.get('forms')!r}")
    note = unstressed(e.get("note", ""))
    if bad := stray(note, cyr | set("abcdefghijklmnopqrstuvwxyz")):
        errs.append(f"foreign letters {bad} in note {e.get('note')!r}")
    for t in sr_fields + ru_fields + [note]:
        if any(unicodedata.category(ch) == "Mn" for ch in t):
            errs.append(f"combining mark in {t!r}")
    for f in ("key", "cyr", "pos", "meanings", "topic", "rank"):
        if not e.get(f):
            errs.append(f"missing {f}")
    if e.get("pos") not in POS:
        errs.append(f"bad pos {e.get('pos')!r}")
    if e.get("topic") not in TOPICS:
        errs.append(f"bad topic {e.get('topic')!r}")
    if not isinstance(e.get("meanings"), list) or not all(isinstance(m, str) and m for m in e["meanings"]):
        errs.append("meanings must be a list of strings")
    if e.get("pos") == "noun" and not (sr_gender(e.get("gram", "")) or e.get("gram", "").startswith("мн.")):
        errs.append(f"noun without gender in gram {e.get('gram')!r}")
    # The forms of a noun depend on whether it names a living being (vidim brata, vidim grad), and
    # nothing else on the card tells: each noun says it, so a new one cannot come in undecided.
    if e.get("pos") == "noun" and not isinstance(e.get("anim"), bool):
        errs.append('noun without "anim": true for a living being, false otherwise')
    if e.get("pos") != "noun" and "anim" in e:
        errs.append('"anim" on a card that is not a noun')
    # A phrase card keeps its literal Russian translation in forms.
    sr = [e.get("cyr", "")] + ([] if e.get("pos") == "phrase" else [e.get("forms", "")]) + words
    sr += [unstressed(x.get("sr", "")) for x in e.get("examples", [])]
    for t in sr:
        if LATIN.search(t):
            errs.append(f"latin letters in Serbian text {t!r}")
        if (CYR_RU_ONLY if t == e.get("forms") else CYR_RU_ONLY_WORD).search(t):
            errs.append(f"Russian-only letters in Serbian text {t!r}")
    if not e.get("examples"):
        errs.append("no examples")
    for x in e.get("examples", []):
        if not x.get("sr") or not x.get("ru"):
            errs.append("example without sr or ru")
        elif not re.search(r"\[[^\]]+\]", x["sr"]):
            errs.append(f"headword not marked in {x['sr']!r}")
    for r in e.get("related", []):
        if not r.get("sr") or not r.get("ru"):
            errs.append("related without sr or ru")
    return errs


SR_ONLY = re.compile(r"[ђјљњћџЂЈЉЊЋЏ]")
RU_VOWELS = set("аеёиоуыэюя")
RU_GRAM = {"noun": ("м. р.", "ж. р.", "с. р.", "мн."), "verb": ("несвр.", "свр.", "двовид.")}


def ru_stress_ok(text):
    """Every Russian word of two or more syllables carries one acute after a vowel; ё is
    stressed itself and takes none, but words that begin with трёх- or четырёх- (трёхсо́тый,
    трёмста́м) may have the stress on another syllable. In a hyphenated word (когда-нибудь,
    давным-давно) each part takes at most one mark, and the word at least one."""
    for w in re.findall(r"[а-яё\u0301-]+", unicodedata.normalize("NFC", text).lower()):
        for part in w.split("-"):
            marks = part.count("\u0301")
            if marks > 1 or (marks and "ё" in re.sub("^(тр|четыр)ё[хм]", "", part)):
                return False
            if any(part[i - 1] not in RU_VOWELS for i, c in enumerate(part) if c == "\u0301"):
                return False
        # из-за, из-под: parts of one syllable each are read as one unstressed word.
        if "\u0301" not in w and "ё" not in w and max(sum(c in RU_VOWELS for c in p) for p in w.split("-")) > 1:
            return False
    return True


def check_ru_article(e):
    """A comparison of Russian words or a note, explained in Serbian."""
    errs = [f"missing {f}" for f in ("key", "cyr", "note", "rank") if not e.get(f)]
    prefix = {"compare": "cmp:", "note": "note:"}[e["pos"]]
    if not e.get("key", "").startswith(prefix):
        errs.append(f"key does not start with {prefix}")
    if e.get("topic") not in TOPICS:
        errs.append(f"bad topic {e.get('topic')!r}")
    if e["pos"] == "compare" and (not e.get("meanings") or len(e.get("related", [])) < 2):
        errs.append("a comparison needs its question and two words at least")
    if LATIN.search(e.get("note", "")) or LATIN.search(e.get("cyr", "")):
        errs.append("latin letters")
    for r in e.get("related", []):
        if not r.get("ru") or not r.get("sr"):
            errs.append("related without ru or sr")
        elif not ru_stress_ok(r["ru"]):
            errs.append(f"stress missing or misplaced in {r['ru']!r}")
    for x in e.get("examples", []):
        b = re.search(r"\[([^\]]+)\]", x.get("ru", ""))
        if not x.get("sr") or not b:
            errs.append(f"example without sr or a marked word: {x.get('ru')!r}")
        elif not ru_stress_ok(b.group(1)):
            errs.append(f"stress missing or misplaced in [{b.group(1)}]")
    if e["pos"] == "compare" and len(e.get("examples", [])) < len(e.get("related", [])):
        errs.append("fewer examples than compared words")
    return errs


def check_ru(e):
    """A card of the deck for Serbian speakers learning Russian."""
    if e.get("pos") in ARTICLES:
        return check_ru_article(e)
    errs = [f"missing {f}" for f in ("key", "cyr", "acc", "pos", "meanings", "topic", "rank") if not e.get(f)]
    if e.get("pos") not in POS:
        errs.append(f"bad pos {e.get('pos')!r}")
    if e.get("topic") not in TOPICS:
        errs.append(f"bad topic {e.get('topic')!r}")
    if e.get("pos") in RU_GRAM and e.get("gram") not in RU_GRAM[e["pos"]]:
        errs.append(f"bad gram {e.get('gram')!r}")
    if unstressed(e.get("acc", "")) != e.get("cyr"):
        errs.append(f"acc {e.get('acc')!r} does not match cyr {e.get('cyr')!r}")
    # A phrase gives its word-for-word Serbian translation in forms, after "дословно:", as the
    # phrases of the Serbian deck give the Russian one (mark_languages() keeps it Serbian).
    forms, literal = e.get("forms", ""), ""
    if e.get("pos") == "phrase":
        forms, _, literal = forms.partition("дословно:")
    ru = [e.get("acc", ""), forms] + e.get("syn", []) + e.get("ant", [])
    ru += [r.get("ru", "") for r in e.get("related", [])]
    # A note may quote Russian words, so only Latin letters are wrong in it.
    sr = list(e.get("meanings", [])) + [r.get("sr", "") for r in e.get("related", [])] + [e.get("gram", ""), literal]
    if LATIN.search(e.get("note", "")):
        errs.append(f"latin letters in note {e['note']!r}")
    for x in e.get("examples", []):
        if not x.get("ru") or not x.get("sr"):
            errs.append("example without ru or sr")
            continue
        b = re.search(r"\[([^\]]+)\]", x["ru"])
        if not b:
            errs.append(f"headword not marked in {x['ru']!r}")
        elif not ru_stress_ok(b.group(1)):
            errs.append(f"stress missing or misplaced in [{b.group(1)}]")
        outside = re.sub(r"\[[^\]]*\]", "", x["ru"])
        if unstressed(outside) != outside:
            errs.append(f"stress mark outside the brackets in {x['ru']!r}")
        ru.append(x["ru"])
        sr.append(x["sr"])
    for t in [e.get("acc", "")] + e.get("syn", []) + e.get("ant", []) + [r.get("ru", "") for r in e.get("related", [])]:
        if not ru_stress_ok(t):
            errs.append(f"stress missing or misplaced in {t!r}")
    for t in ru:
        if LATIN.search(t) or SR_ONLY.search(t):
            errs.append(f"non-Russian letters in {t!r}")
    for t in sr:
        if LATIN.search(t) or CYR_RU_ONLY_WORD.search(t):
            errs.append(f"non-Serbian letters in {t!r}")
    if not e.get("examples"):
        errs.append("no examples")
    for r in e.get("related", []):
        if not r.get("ru") or not r.get("sr"):
            errs.append("related without ru or sr")
    return errs


def morpheme(text, m):
    """Whether a word of the text is an ending (-его) or a prefix (полу-), braced or not."""
    before, after = text[:m.start()].rstrip("{"), text[m.end():].lstrip("}")
    return before.endswith("-") and not before[-2:-1].isalpha() or after.startswith("-") and not after[1:2].isalpha()


# Prepositions of two syllables that lean on the next word and take no stress of their own: обо мне.
PROCLITICS = {"обо", "изо", "ото", "подо", "передо", "предо"}


def quote_errors(e):
    """The Russian a card of the deck for Serbs quotes, once mark_languages() has told it from
    the Serbian: the braced words of its Serbian texts and the unbraced words of its forms. A
    learner sees the stress of a Russian word nowhere else, so each word of two syllables or more
    carries its mark. A braced word spelt in Serbian letters alone is a Serbian word the app
    would leave in Cyrillic when it shows Serbian in Latin."""
    serbian = e["meanings"] + [e.get("note", "")] + e.get("tips", [])
    serbian += [x["sr"] for x in e.get("examples", []) + e.get("related", [])]
    if e["pos"] == "note":
        serbian.append(e["cyr"])
    errs = []
    for text, braced in [(t, True) for t in serbian] + [(e.get("forms", ""), False)]:
        spans = [range(b.start(), b.end()) for b in re.finditer(r"\{[^}]*\}", text)]
        for m in mixed_text.WORD.finditer(text):
            w = m.group()
            if any(m.start() in s for s in spans) != braced or morpheme(text, m) or w.lower() in PROCLITICS:
                continue
            if braced and SR_ONLY.search(w) and not CYR_RU_ONLY_WORD.search(w):
                errs.append(f"Serbian word {w!r} braced as Russian in {text!r}")
            elif not ru_stress_ok(w):
                errs.append(f"stress missing or misplaced in the Russian {w!r} of {text!r}")
    return errs


def split_stress(e):
    """Related words, synonyms and antonyms carry stress marks in the sources. The app gets them
    bare, which it looks cards up by, and the stressed form beside: acc, synAcc, antAcc."""
    t = DECK["target"]
    for f in ("syn", "ant"):
        bare = [unstressed(w) for w in e.get(f, [])]
        if bare != e.get(f, []):
            e[f + "Acc"] = [unicodedata.normalize("NFC", w) for w in e[f]]
            e[f] = bare
    for r in e.get("related", []):
        bare = unstressed(r[t])
        if bare != r[t]:
            r[t], r["acc"] = bare, unicodedata.normalize("NFC", r[t])


def mark_languages(words):
    """Braces around the words of the other language in the texts that mix the two, so the apps
    leave Russian in Cyrillic when they show Serbian in Latin. See mixed_text.py."""
    t, n = DECK["target"], DECK["native"]
    if {t, n} != {"sr", "ru"}:
        return
    # Russian words in the notes of the deck for Serbs carry stress marks, Serbian ones none.
    marker = mixed_text.Marker(mixed_text.Lexicon.load(), stress="ru" if n == "sr" else None)
    for e in words:
        # Forms are in the language learned, their labels in the user's own.
        if e.get("forms"):
            e["forms"] = marker.mark(e["forms"], t, labels=True, lexical=False)
        # Russian notes on Serbian words are left as written: a Russian word taken for Serbian
        # would come out in Latin, which is worse than a Serbian one left in Cyrillic.
        if n != "sr":
            continue
        mark = lambda s: marker.mark(s, n)
        if e["pos"] == "compare" and e["meanings"]:
            # The title asks which of the compared words: they alone are Russian in it.
            cmp = set(mixed_text.words_of(e["cyr"] + " " + " ".join(r[t] for r in e.get("related", []))))
            e["meanings"] = [marker.mark(e["meanings"][0], n, other_words=cmp)] + [mark(m) for m in e["meanings"][1:]]
        else:
            e["meanings"] = [mark(m) for m in e["meanings"]]
        if e["pos"] == "note":
            e["cyr"] = mark(e["cyr"])
        if e.get("note"):
            e["note"] = mark(e["note"])
        if e.get("tips"):
            e["tips"] = [mark(x) for x in e["tips"]]
        for x in e.get("examples", []) + e.get("related", []):
            x[n] = mark(x[n])


# While a card hides the word to be recalled, its translations must not give it away: some quote
# it, or another form of it ("проснуться (пробудити се)"). Only forms of the card's own word go,
# known by their stem; a quote of other words gives nothing away («Где си?») and stays, as do the
# labels around a form (мн., разг.).
SR_LATIN = re.compile(r"[čćšđžČĆŠĐŽ]")
# Where a translation quotes the language learned: brackets, quotes, the words before a dash at
# its start ("жалити се - жаловаться").
GROUP = re.compile(r"\([^()]*\)|«[^«»]*»|^[^-()«»]+? - ")
# A sentence quotes in brackets and quotes only: the words before its dash are its subject
# ("Тихий океан - самый большой").
SENTENCE_GROUP = re.compile(r"\([^()]*\)|«[^«»]*»")
# English words the English side of the Russian decks happens not to use, though a gloss of a
# Serbian word is the word itself: added here when a build hides one.
EN_EXTRA = {"adapter", "bermuda", "charter", "chili", "dinar", "enigma", "idol", "lira", "pion", "polo", "pore", "salsa",
            "tempera", "tester", "vibrator", "zumba"}


def plain_latin(word):
    """A Serbian word in plain Latin letters, so Cyrillic and Latin spellings compare. đ and dž
    are one (pinđur, пинџур, Russian пинджур), and the Russian spellings of ј, љ, њ are those
    letters: я, ю, й (бадняк, тройка), ль, нь (лютеница, чокань)."""
    w = unicodedata.normalize("NFC", word.lower()).replace("я", "ја").replace("ю", "ју").replace("й", "ј")
    w = mixed_text.bare(to_lat(re.sub("[ьъ]", "", w.replace("ль", "љ").replace("нь", "њ"))))
    return w.replace("đ", "dj").replace("dz", "dj")


# How English text spells a Serbian word: sh, ch, zh for š, č or ć, ž (koshava, chakshire,
# paprikash), and ijekavian lje for ekavian le (pljeskavica for плескавица).
EN_SPELLING = (("sh", "s"), ("ch", "c"), ("zh", "z"), ("tz", "c"), ("lje", "le"))


def en_spelled(word):
    """plain_latin() with the English spellings of a Serbian word made one with its own."""
    w = plain_latin(word)
    for spelling, letter in EN_SPELLING:
        w = w.replace(spelling, letter)
    return w


def words_of(text):
    """The words of a text as written: mixed_text.words_of() would make й и, which plain_latin()
    keeps apart."""
    return [m.group() for m in mixed_text.WORD.finditer(text.replace("[", "").replace("]", ""))]


def own_words(e):
    """The card's word and the forms its "forms" give, in plain Latin. Not their labels and
    glosses: braced in the decks of Serbian and Russian, the only Latin in the English ones."""
    forms = [w for w in words_of(re.sub(r"\{[^}]*\}", " ", e.get("forms", ""))) if CYR.search(w)]
    return {plain_latin(w) for w in words_of(e["cyr"]) + forms}


def stems(words):
    """All but the last two letters, three at least. Shorter words (је, на) are no stems: they
    would match half of any text."""
    return {w[:max(3, len(w) - 2)] for w in words if len(w) >= 3}


@functools.cache
def english_words():
    """The words of the English side of the Russian decks and of the interface. The Serbian
    words an English gloss borrows (kafana, slava) are not among them."""
    words = set(EN_EXTRA)
    add = lambda text: words.update(w.lower() for w in re.findall(r"[A-Za-z]+", text or ""))
    for f in sorted(DECKS["ru-en"]["en"].glob("*.jsonl")):
        for line in f.read_text(encoding="utf-8").splitlines():
            if line.strip():
                o = json.loads(line)
                for text in o.get("meanings", []) + o.get("tips", []) + [o.get("note")]:
                    add(text)
                for x in o.get("examples", []) + o.get("related", []):
                    add(x.get("en"))
    for tr in json.loads((ASSETS / "ui.json").read_text(encoding="utf-8")).values():
        add(tr.get("en"))
    return words


def ru_known(word):
    """Whether Russian has the word; pymorphy3 knows neither compounds (хлебом-солью) nor
    пол- before a noun (полкилограмма)."""
    # Only the stress goes before the lookup: bare() would turn й into и.
    w = unicodedata.normalize("NFC", unicodedata.normalize("NFD", word.lower()).replace("\u0301", ""))
    parts = w.split("-")
    return MORPH.word_is_known(w) or all(MORPH.word_is_known(p) for p in parts if p) or \
        any(w.startswith(p) and MORPH.word_is_known(w[len(p):]) for p in ("полу", "пол"))


def name(text, m):
    """A capitalized word inside a sentence: a name (Николе, Вибере), not the word learned."""
    return m.group()[0].isupper() and not re.search(r"(^|[.!?]\s+|[«(\"„]\s*)$", text[:m.start()])


def form_flags(e, marker, sentence=False):
    """For a meaning, or the translation of an example (sentence): whether each of its words
    (mixed_text.WORD) is a form of the card's word."""
    own = own_words(e)
    stem = stems(own)
    related = lambda w: w.lower() == "се" or any(plain_latin(w).startswith(s) for s in stem)
    target, native = DECK["target"], DECK["native"]
    if native == "en":
        # English has neither Cyrillic nor č, ć, š, đ, ž. A plain Latin word that is the card's word
        # may be English (album, student) or a name (Nikola); else it is the word: kafana, kolo,
        # also in an English spelling (koshava). A word in an English spelling may be another word
        # of the same root (tamburitza for тамбураш), known by a stem of five letters at least; a
        # word without one that only shares the stem is English (replica for реплика).
        own_en = {en_spelled(w) for w in own}
        stem_en = {w[:len(w) - 2] for w in own_en if len(w) >= 7}

        def form(text, m):
            w = m.group()
            if CYR.search(w) or target == "sr" and SR_LATIN.search(w):
                return related(w)
            if target != "sr" or w.lower() in english_words() or name(text, m):
                return False
            s = en_spelled(w)
            # An English plural of the word: hajduks, tulumbas.
            return s in own_en or s[-1:] == "s" and s[:-1] in own_en or s != plain_latin(w) and any(
                s.startswith(x) for x in stem_en)
        return lambda text: [form(text, m) for m in mixed_text.WORD.finditer(text)]
    if native == "sr":
        # In Serbian text a Russian form shows by its letters or stress marks, or by the braces
        # mark_languages() has put around it.
        def flags(text):
            braced = [range(b.start(), b.end()) for b in re.finditer(r"\{[^}]*\}", text)]
            return [related(m.group()) and (marker.spelled(m.group()) == target or any(m.start() in b for b in braced))
                    for m in mixed_text.WORD.finditer(text)]
        return flags

    # Russian shares Cyrillic and many words with Serbian: мама or дом in a translation is the
    # translation itself. A form is a word Russian does not have, or one a quote of Serbian holds
    # (мн. паре, бели сир, «црвени картон»): mixed_text tells the language there. A word's own
    # forms are known as well; a phrase's are not, as its quotes are mostly the Russian words for
    # it, word for word («мудрый как сова»).
    if e["pos"] == "phrase":
        own = set()

    def flags(text):
        groups = [range(g.start(), g.end()) for g in (SENTENCE_GROUP if sentence else GROUP).finditer(text)]
        out = []
        for m, lang in marker.langs(text, "ru"):
            w = m.group()
            if w.lower() == "се":
                out.append(True)
            elif not related(w) or name(text, m):
                out.append(False)
            else:
                quoted = any(m.start() in g for g in groups)
                # A name in quotes is Russian too: «Мустанг» (автомобиль).
                own_form = plain_latin(w) in own and not w[0].isupper()
                out.append(not ru_known(w) or quoted and (lang == "sr" or own_form))
        return out
    return flags


def recall_text(meaning, flags):
    found = list(mixed_text.WORD.finditer(meaning))
    # A run goes on over slashes too, as in "срећан/срећна/срећно".
    return mixed_text.replace_runs(meaning, found, flags(meaning), lambda run: "…", joints=r"[ \u00a0/-]*")


def given_recall_fits(meanings, recall):
    """Whether each recall is its meaning with runs of words turned into "…", as recall_text()
    makes them, and hides something."""
    run = rf"{mixed_text.WORD.pattern}(?:[ \u00a0/-]*{mixed_text.WORD.pattern})*"
    return recall != meanings and len(recall) == len(meanings) and all(
        re.fullmatch(run.join(map(re.escape, r.split("…"))), m) for m, r in zip(meanings, recall))


def alike(a, b):
    """Whether two words in plain Latin are forms of one: one starts with the stem of the other."""
    return b.startswith(a[:max(3, len(a) - 2)]) or a.startswith(b[:max(3, len(b) - 2)])


def given_away(text, flags, shown):
    """The forms of the card's word in the translation of an example that the meanings shown
    beside it (shown) do not show: a loanword the translation itself is (тофу, принц) is no hint
    there, the name of a dish the meanings hide (гибаница) is."""
    seen = [plain_latin(w) for m in shown for w in words_of(m)]
    found = []
    # Also each part of a compound on its own: хлопушки-прангии.
    for t in dict.fromkeys((text, re.sub(r"(?<=\w)-(?=\w)", " ", text))):
        found += [m.group() for m, f in zip(mixed_text.WORD.finditer(t), flags(t))
                  if f and m.group() not in found and not any(alike(plain_latin(m.group()), s) for s in seen)]
    return found


def mark_recall(words):
    """The apps show "recall" while a card hides its word: the meanings with each form of the
    word turned into "…". A card in the sources may give its own, which then stands. They show
    the translations of the examples too, which must not give the word away either: the build
    stops on one that does, as each needs a translation of its own."""
    marker = mixed_text.Marker(mixed_text.Lexicon.load(), stress="ru" if DECK["native"] == "sr" else None)
    leaks = []
    for e in words:
        if "recall" in e:
            # A meaning edited since would leave its own recall behind.
            if not given_recall_fits(e["meanings"], e["recall"]):
                sys.exit(f"{e['key']}: \"recall\" is not the meanings with words turned into \"…\": {e['recall']}")
        if e["pos"] in ("compare", "note"):
            continue
        if "recall" not in e:
            flags = form_flags(e, marker)
            recall = [recall_text(m, flags) for m in e["meanings"]]
            # A meaning that would be nothing but "…" is a loanword the word itself is (тофу, зум):
            # it is the only translation there is, and it stays.
            recall = [r if re.search(r"[^\W\d_]", r) else m for m, r in zip(e["meanings"], recall)]
            if recall != e["meanings"]:
                e["recall"] = recall
        flags = form_flags(e, marker, sentence=True)
        for x in e.get("examples", []):
            if found := given_away(x[DECK["native"]], flags, e.get("recall", e["meanings"])):
                leaks.append(f"{e['key']}: {', '.join(found)}: {x[DECK['native']]}")
    if leaks:
        sys.exit("The translations of these examples give away the word their card hides:\n" + "\n".join(leaks))


# The grammar labels of both source decks in English.
EN_GRAM = {"м. р.": "m.", "ж. р.": "f.", "ср. р.": "n.", "с. р.": "n.", "мн.": "pl.", "м. р. мн.": "m. pl.",
           "ж. р. мн.": "f. pl.", "ср. р. мн.": "n. pl.", "несов.": "impf.", "сов.": "pf.", "несвр.": "impf.",
           "свр.": "pf.", "двувид.": "impf./pf.", "двовид.": "impf./pf.", "сов. и несов.": "impf./pf.",
           "сов./несов.": "impf./pf."}
CYR = re.compile(r"[А-Яа-яЁёЂђЈјЉљЊњЋћЏџ]")


def load_en():
    """English sides of the cards by key; {"skip": reason} for an article left out."""
    en = {}
    for path in sorted(DECK["en"].glob("*.jsonl")):
        for line in path.read_text(encoding="utf-8").splitlines():
            if line.strip():
                o = json.loads(line)
                en[o["key"]] = o
    return en


def to_en(e, o):
    """The card with its English side, or None with the reason it cannot have one."""
    t = DECK["target"]
    if o is None:
        return None, "no English side"
    if o.get("skip"):
        return None, None
    same = lambda a, b: unstressed(a) == unstressed(b)
    ex = [x for x in e["examples"]]
    if len(ex) != len(o.get("examples", [])) or not all(same(a[t], b[t]) for a, b in zip(ex, o["examples"])):
        return None, "examples changed since the translation"
    rel = e.get("related", [])
    if len(rel) != len(o.get("related", [])) or not all(same(a[t], b[t]) for a, b in zip(rel, o["related"])):
        return None, "related words changed since the translation"
    if e.get("gram") and e["gram"] not in EN_GRAM:
        return None, f"no English for gram {e['gram']!r}"
    article = e["pos"] in ARTICLES
    words = o.get("meanings", []) + [x["en"] for x in o["examples"]] + ([] if article else [r["en"] for r in o["related"]])
    if any(CYR.search(re.sub(r"«[^»]*»", "", w)) for w in words if not (article and w in o.get("meanings", []))):
        return None, "Cyrillic in the English text"
    if not article and not o.get("meanings"):
        return None, "no meanings"
    if e.get("forms") and not o.get("forms"):
        return None, "forms without their English labels"
    e = dict(e, meanings=o.get("meanings", []), gram=EN_GRAM.get(e.get("gram", ""), ""), forms=o.get("forms", ""),
             note=o.get("note", ""), examples=[{t: a[t], "en": b["en"]} for a, b in zip(ex, o["examples"])],
             related=[{t: a[t], "en": b["en"]} for a, b in zip(rel, o["related"])])
    if e["pos"] == "note":
        e["cyr"] = o["title"]
    # A hand-made recall belongs to the meanings it was made of: the English side gives its own.
    e.pop("recall", None)
    if o.get("recall"):
        e["recall"] = o["recall"]
    if o.get("tips"):
        e["tips"] = o["tips"]
    return e, None


def check_was(words):
    """A card merged into another one is named in the "was" of that card, and the apps move its
    progress there; the key must be gone from the deck and taken over by one card only."""
    errs, owner = 0, {}
    for e in words.values():
        was = e.get("was", [])
        if not isinstance(was, list) or not all(isinstance(k, str) and k for k in was):
            print(f"{e['key']}: was must be a list of keys", file=sys.stderr)
            errs += 1
            continue
        for k in was:
            if k in words:
                print(f"{e['key']}: was {k!r} is still a card", file=sys.stderr)
                errs += 1
            elif k in owner:
                print(f"{e['key']}: was {k!r} is taken over by {owner[k]!r} too", file=sys.stderr)
                errs += 1
            owner[k] = e["key"]
    return errs


def check_stress(paths):
    """Stop the build of a Russian deck on a stress Wiktionary gives otherwise."""
    if "RECI_RU_DUMP" not in os.environ and not RU_DUMP.exists():
        print(f"STRESSES NOT CHECKED: no {RU_DUMP}; name the dump in RECI_RU_DUMP", file=sys.stderr)
    elif not check_ru_stress.run(RU_DUMP, paths):
        sys.exit("wrong stresses, see above: the deck is not built")


def add_tips(words, lines):
    """The tips of a deck go to their cards; the English decks take theirs from their own side
    (to_en)."""
    errs = 0
    for n, line in enumerate(lines, 1):
        t = json.loads(line)
        if t["key"] not in words:
            print(f"tips:{n}: no card {t['key']!r}", file=sys.stderr)
        elif DECK["native"] == "sr" and LATIN.search(t["tip"]):
            print(f"tips:{n}: {t['key']}: latin letters in {t['tip']!r}", file=sys.stderr)
        else:
            words[t["key"]].setdefault("tips", []).append(t["tip"])
            continue
        errs += 1
    return errs


def set_levels(cards):
    """Give the cards, sorted by rank, their levels by position in the frequency order.

    Phrases live in their own section and take no slots there. A card which came to a deck already
    in use names its level itself and takes no slot either: the levels of the other cards stay.
    """
    i = 0
    for e in cards:
        if e["pos"] in ("phrase", "compare", "note"):
            e["level"] = 0
        elif "level" not in e:
            e["level"] = next((lvl for lvl, b in enumerate(LEVEL_BOUNDS, 1) if i < b), 5)
            i += 1


def lost_cards(before, after, refused, en):
    """What to say of each card the deck had before (its keys) and has not now: the reason it was
    refused, or that nothing tells it was taken out. A card goes on purpose when another names it in
    "was", when its English side is a "skip", or when its line is gone from the sources and
    data/removed-keys.tsv has its key; a refused card is no such one."""
    keys = {e["key"] for e in after}
    merged = {k for e in after for k in e.get("was", [])}
    lines = (ROOT / build_patches.REMOVED).read_text(encoding="utf-8").splitlines()
    removed = {line.split("\t")[0] for line in lines if line.strip()}
    said = []
    for k in before:
        if k in keys or k in merged or en.get(k, {}).get("skip"):
            continue
        if k in refused:
            said.append(f"{k}: {'; '.join(refused[k])}")
        elif k not in removed:
            said.append(f'{k}: no card in the sources, none naming it in "was", no line in {build_patches.REMOVED}')
    return said


def main():
    if "--files" in sys.argv and "--check" not in sys.argv:
        sys.exit("--files goes with --check: a deck built of some files only would lose the other cards")
    words, where, refused = {}, {}, {}
    bad = 0
    en = load_en() if "en" in DECK else {}
    untranslated = {}
    files = [Path(f) for f in sys.argv[sys.argv.index("--files") + 1:]] if "--files" in sys.argv else sorted(SRC.glob("*.jsonl"))
    if DECK["target"] == "ru":
        texts = [*sorted(DECK.get("en", SRC).glob("*.jsonl")), *([DECK["tips"]] if "tips" in DECK else [])]
        check_stress(files if "--files" in sys.argv else [p for p in texts if p.exists()])
    for path in files:
        for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if not line.strip():
                continue
            try:
                e = json.loads(line)
            except json.JSONDecodeError as err:
                print(f"{path.name}:{n}: bad json: {err}", file=sys.stderr)
                bad += 1
                continue
            errs = check(e) if DECK["target"] == "sr" else check_ru(e)
            for err in errs:
                print(f"{path.name}:{n}: {e.get('key')}: {err}", file=sys.stderr)
            if errs:
                refused[e.get("key")] = errs
                bad += 1
                continue
            if e["key"] in words:
                print(f"{path.name}:{n}: duplicate key {e['key']}", file=sys.stderr)
                bad += 1
                continue
            if "en" in DECK:
                key = e["key"]
                e, why = to_en(e, en.get(key))
                if why:
                    untranslated[why] = untranslated.get(why, 0) + 1
                    refused[key] = [why]
                if e is None:
                    continue
            split_stress(e)
            words[e["key"]] = e
            where[e["key"]] = f"{path.name}:{n}"
    bad += check_was(words)
    accents = ROOT / "data" / "accents.tsv"
    if accents.exists() and DECK["target"] == "sr":
        for n, line in enumerate(accents.read_text(encoding="utf-8").splitlines(), 1):
            key, acc, _src = line.split("\t")
            e = words.get(key)
            bare = unicodedata.normalize("NFC", "".join(
                ch for ch in unicodedata.normalize("NFD", acc) if unicodedata.category(ch) != "Mn"))
            if e is None:
                if "en" not in DECK:
                    print(f"accents.tsv:{n}: no card {key!r}", file=sys.stderr)
            elif bare != e["cyr"]:
                print(f"accents.tsv:{n}: {acc!r} does not match {e['cyr']!r}", file=sys.stderr)
            elif acc != e["cyr"]:
                e["acc"] = unicodedata.normalize("NFC", acc)
    # A check of some files only has not got the cards of all tips.
    if "tips" in DECK and DECK["tips"].exists() and "--files" not in sys.argv:
        bad += add_tips(words, DECK["tips"].read_text(encoding="utf-8").splitlines())
    out = sorted(words.values(), key=lambda e: (e["rank"], e["key"]))
    mismatches = 0
    nouns = serbian_nouns() if DECK["native"] == "sr" else None
    set_levels(out)
    for e in out:
        # Flag nouns whose gender differs from the gender of the main Russian translation.
        if MORPH and e["pos"] == "noun" and DECK["native"] == "ru":
            noun, rg = ru_noun(e["meanings"][0])
            sg = sr_gender(e["gram"])
            if sg and rg and sg != rg:
                e["ruGram"] = RU_GENDER[rg]
                if looks_alike(e["cyr"], noun):
                    e["ruNoun"] = noun
                mismatches += 1
        # In the deck for Serbian speakers the same fields name the gender of the Serbian translation.
        elif e["pos"] == "noun" and nouns:
            noun, sg = sr_noun(e["meanings"][0], *nouns)
            rg = SR_LABEL_GENDER.get(e["gram"])
            if sg and rg and sg != rg:
                e["ruGram"] = SR_GENDER_LABEL[sg]
                if looks_alike(noun, e["cyr"]):
                    e["ruNoun"] = noun
                mismatches += 1
    if MORPH is None and "--check" not in sys.argv:
        sys.exit("pymorphy3 missing (see data/requirements.txt): it checks the genders and tells the Russian words "
                 "from the forms a card hides")
    mark_languages(out)
    if DECK["native"] == "sr":
        rejected = {e["key"]: errs for e in out if (errs := quote_errors(e))}
        for key, errs in rejected.items():
            for err in errs:
                print(f"{where[key]}: {key}: {err}", file=sys.stderr)
        out = [e for e in out if e["key"] not in rejected]
        refused |= rejected
        bad += len(rejected)
    # After the braces, which the Russian words of a Serbian translation keep in "recall" too.
    # A check of the cards alone can do without it.
    if MORPH:
        mark_recall(out)
    out = [{"key": e["key"], **{f: e[f] for f in FIELDS if f in e}} for e in out]
    # A check of some files only has not got the whole deck.
    before = json.loads(OUT.read_text(encoding="utf-8")) if OUT.exists() and "--files" not in sys.argv else []
    if lost := lost_cards([e["key"] for e in before], out, refused, en):
        sys.exit("The deck would lose these cards, so it is not built:\n" + "\n".join(lost))
    if bad:
        sys.exit(f"{bad} errors, see above: the deck is not built")
    if "--check" not in sys.argv:
        OUT.parent.mkdir(parents=True, exist_ok=True)
        OUT.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{len(out)} words ok, {mismatches} nouns differ in gender from their translation")
    for why, n in sorted(untranslated.items()):
        print(f"left out: {n} cards: {why}", file=sys.stderr)
    if "--check" not in sys.argv and DECK["target"] == "sr" and DECK["native"] == "ru":
        build_patches.write()
    # The word indexes are made of the cards, a deck teaching Russian with the forms of its words.
    if "--check" not in sys.argv:
        if DECK["target"] == "ru":
            import build_ru_forms  # needs pymorphy3, which a check of the cards does without
            build_ru_forms.write()
        subprocess.run(["node", str(ROOT / "data/scripts/build_index.mjs")], check=True)


if __name__ == "__main__":
    main()
