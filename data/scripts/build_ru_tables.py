#!/usr/bin/env python3
"""The tables of forms of the Russian words of the decks that teach Russian, with their stress:
app/app/src/main/assets/forms-ru.json, with the list of its words in forms-ru-keys.txt, from the inflection tables of the Russian Wiktionary
dump of kaikki.org (CC BY-SA).

Russian stress cannot be told from the spelling, so the tables are stored whole rather than
made by rules on the device. A card gets the table of the dump's entry of its part of speech
whose headword has the card's stress; where two entries fit and their tables differ, or none
fits, the card has no table, unless data/ru-tables.tsv gives it one. Forms the dump marks dated, rare, poetic, colloquial or the like
are left out, and so are participles, which are words of their own. A monosyllable loses its
stress mark, as on the cards.

Each entry (the "words" of the file, by the card's key) is one of:
- a noun: "sg" and "pl", the cases in the order of lang.cases (nom gen dat acc ins prep, then
  loc where the word has a locative in -у́, which is said after в or на, written without it), -
  for none, variants joined by /; a word of one number has only that row; the partitive (ча́ю) is
  left out, the dump gives it to words that have it in set phrases only; "living" and "plLiving",
  the accusative of a living being, where the card's word names a thing too (спу́тник);
- an adjective or a word declined like one: "m", "n", "f" and "pl", the six cases, the
  accusative that of a thing, "living" and "plLiving" that of a living being, and "short"
  (the short forms m f n pl) and "comp" (the comparative and the superlative) where it has them;
- a verb: "pres" or "fut" (the present of an imperfective, the future of a perfective) and
  "past" (m f n pl), "imp" (2sg 2pl) and "ger" (the adverbial participles) where it has them; a
  verb whose card gives it in the third person only has no other persons and no imperative.
The personal pronouns, whose table the dump gives for all of them at once, are written here.

Usage: build_ru_tables.py <ru.jsonl> [--check]
--check: exit 1 if the files are not what it would write.
"""

import json
import re
import subprocess
import sys
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/app/src/main/assets"
OUT = ASSETS / "forms-ru.json"
# The keys of its cards, a line each: small, so an app reads it with the cards and shows the way to
# a table before the tables are in.
KEYS = ASSETS / "forms-ru-keys.txt"
DECK = ASSETS / "words-ru-sr.json"

ACUTE = "\u0301"
VOWELS = set("аеёиоуыэюяАЕЁИОУЫЭЮЯ")
CASES = ["nominative", "genitive", "dative", "accusative", "instrumental", "prepositional"]
# The tags of forms the table leaves out.
LEFT_OUT = {"dated", "rare", "poetic", "colloquial", "obsolete", "archaic", "uncommon", "proscribed", "regional",
            "error-unrecognized-form", "nonstandard", "vocative", "count-form", "paucal"}
# The tags of rows that are no forms.
NOT_FORMS = {"table-tags", "inflection-template", "class", "romanization"}
PERSONS = [("first-person", "singular"), ("second-person", "singular"), ("third-person", "singular"),
           ("first-person", "plural"), ("second-person", "plural"), ("third-person", "plural")]
FORM = re.compile(r"^[а-яё\u0301 -]+$")
DUMP_POS = {"noun": {"noun", "num"}, "adj": {"adj", "pron", "det", "num", "adv"}, "verb": {"verb"},
            "pron": {"pron", "det", "adj", "adv"}, "num": {"num", "adj"}}
FIXES = ROOT / "data/ru-table-fixes.tsv"
TABLES = ROOT / "data/ru-tables.tsv"

COMMENT = ("The tables of forms of the Russian words of the decks that teach Russian, with their stress (russianTable in "
           "web/v218/forms.js, data/Forms.kt and ReciCore), made by data/scripts/build_ru_tables.py from the inflection "
           "tables of the Russian Wiktionary dump of kaikki.org (CC BY-SA); read that script for the form of an entry. "
           "Each entry stands on a line of its own, which the Android app relies on. lang: the cases of a row in order, "
           "the nouns after an accusative that tells a thing from a living being, the persons of a verb, of its past and "
           "of its imperative, the auxiliary of the future of an imperfective, and the examples of the remarks.")
LANG = {
    "cases": ["nom", "gen", "dat", "acc", "ins", "prep", "loc"],
    "nouns": {"sg": ["дом", "брата"], "pl": ["дома", "братьев"]},
    "persons": ["я", "ты", "он / она / оно", "мы", "вы", "они"],
    "past": ["он", "она", "оно", "они"],
    "imperative": ["(ты)", "(вы)"],
    "notes": {"prepositions": "у него́, с ней", "negative": "ни у кого́, не́ с кем", "living": "ви́жу двух бра́тьев"},
    "future": ["бу́ду", "бу́дешь", "бу́дет", "бу́дем", "бу́дете", "бу́дут"],
}
# The words of the closed classes whose tables the dump does not give, or gives for several words
# at once: the personal pronouns (the forms after a preposition, него́, after a /), the pronouns
# with a particle, весь, and the cardinals. Rows as in the module's description.
WRITTEN = {
    "я": {"sg": "я меня́ мне меня́ мной мне"},
    "ты": {"sg": "ты тебя́ тебе́ тебя́ тобо́й тебе́"},
    "мы": {"pl": "мы нас нам нас на́ми нас"},
    "вы": {"pl": "вы вас вам вас ва́ми вас"},
    "он": {"m": "он его́/него́ ему́/нему́ его́/него́ им/ним нём",
           "n": "оно́ его́/него́ ему́/нему́ его́/него́ им/ним нём",
           "f": "она́ её/неё ей/ней её/неё ей/ней ней", "note": "prepositions"},
    "они": {"pl": "они́ их/них им/ним их/них и́ми/ни́ми них", "note": "prepositions"},
    "себя": {"sg": "- себя́ себе́ себя́ собо́й себе́"},
    "кто": {"sg": "кто кого́ кому́ кого́ кем ком"},
    "что": {"sg": "что чего́ чему́ что чем чём"},
    "никто": {"sg": "никто́ никого́ никому́ никого́ нике́м -", "note": "negative"},
    "ничто": {"sg": "ничто́ ничего́ ничему́ ничто́ ниче́м -", "note": "negative"},
    "некого": {"sg": "- не́кого не́кому не́кого не́кем -", "note": "negative"},
    "нечего": {"sg": "- не́чего не́чему - не́чем -", "note": "negative"},
    "весь": {"m": "весь всего́ всему́ весь всем всём", "n": "всё всего́ всему́ всё всем всём",
             "f": "вся всей всей всю всей всей", "pl": "все всех всем все все́ми всех",
             "living": "всего́", "plLiving": "всех"},
    "многие": {"pl": "мно́гие мно́гих мно́гим мно́гие мно́гими мно́гих", "plLiving": "мно́гих"},
    "немногие": {"pl": "немно́гие немно́гих немно́гим немно́гие немно́гими немно́гих", "plLiving": "немно́гих"},
    "немногое": {"sg": "немно́гое немно́гого немно́гому немно́гое немно́гим немно́гом"},
    "сколько": {"pl": "ско́лько ско́льких ско́льким ско́лько ско́лькими ско́льких"},
    "несколько": {"pl": "не́сколько не́скольких не́скольким не́сколько не́сколькими не́скольких"},
    "оба": {"mPl": "о́ба обо́их обо́им о́ба/обо́их обо́ими обо́их", "nPl": "о́ба обо́их обо́им о́ба/обо́их обо́ими обо́их",
            "fPl": "о́бе обе́их обе́им о́бе/обе́их обе́ими обе́их", "note": "living"},
    "два": {"mPl": "два двух двум два/двух двумя́ двух", "nPl": "два двух двум два/двух двумя́ двух",
            "fPl": "две двух двум две/двух двумя́ двух", "note": "living"},
    "три": {"pl": "три трёх трём три/трёх тремя́ трёх", "note": "living"},
    "четыре": {"pl": "четы́ре четырёх четырём четы́ре/четырёх четырьмя́ четырёх", "note": "living"},
    "двое": {"pl": "дво́е двои́х двои́м дво́е/двои́х двои́ми двои́х", "note": "living"},
    "трое": {"pl": "тро́е трои́х трои́м тро́е/трои́х трои́ми трои́х", "note": "living"},
    "четверо": {"pl": "че́тверо четверы́х четверы́м че́тверо/четверы́х четверы́ми четверы́х", "note": "living"},
    "пятеро": {"pl": "пя́теро пятеры́х пятеры́м пя́теро/пятеры́х пятеры́ми пятеры́х", "note": "living"},
    "шестеро": {"pl": "ше́стеро шестеры́х шестеры́м ше́стеро/шестеры́х шестеры́ми шестеры́х", "note": "living"},
    "семеро": {"pl": "се́меро семеры́х семеры́м се́меро/семеры́х семеры́ми семеры́х", "note": "living"},
    "восемь": {"sg": "во́семь восьми́ восьми́ во́семь восемью́ восьми́"},
    "сорок": {"sg": "со́рок сорока́ сорока́ со́рок сорока́ сорока́"},
    "девяносто": {"sg": "девяно́сто девяно́ста девяно́ста девяно́сто девяно́ста девяно́ста"},
    "сто": {"sg": "сто ста ста сто ста ста"},
    "полтора": {"m": "полтора́ полу́тора полу́тора полтора́ полу́тора полу́тора",
                "n": "полтора́ полу́тора полу́тора полтора́ полу́тора полу́тора",
                "f": "полторы́ полу́тора полу́тора полторы́ полу́тора полу́тора"},
    "полмиллиона": {"sg": "полмиллио́на полумиллио́на полумиллио́ну полмиллио́на полумиллио́ном полумиллио́не"},
}
WRITTEN["оно"] = WRITTEN["она"] = WRITTEN["он"]
for tens, five in {"пятьдесят": "пят", "шестьдесят": "шест"}.items():
    WRITTEN[tens] = {"sg": f"{tens[:-1]}\u0301т {five}и́десяти {five}и́десяти {tens[:-1]}\u0301т {five}ью́десятью {five}и́десяти"}
WRITTEN["семьдесят"] = {"sg": "се́мьдесят семи́десяти семи́десяти се́мьдесят семью́десятью семи́десяти"}
WRITTEN["восемьдесят"] = {"sg": "во́семьдесят восьми́десяти восьми́десяти во́семьдесят восемью́десятью восьми́десяти"}
for who, forms in {"кто": "кто́ кого́ кому́ кого́ ке́м ко́м", "что": "что́ чего́ чему́ что́ че́м чём"}.items():
    for particle in ("то", "нибудь", "либо"):
        WRITTEN[f"{who}-{particle}"] = {"sg": " ".join(f"{f}-{particle}" for f in forms.split())}
    WRITTEN["кое-" + who] = {"sg": " ".join("кое-" + f for f in forms.split())}


def nfc(s):
    return unicodedata.normalize("NFC", s)


def plain(s):
    return nfc(s).replace(ACUTE, "").lower()


def normal(s):
    """The form as a card writes it: lower case, no stress mark on a word of one vowel."""
    s = nfc(s).lower()
    if sum(ch in VOWELS for ch in s) <= 1:
        s = s.replace(ACUTE, "")
    return s


def same_stress(a, b):
    """Whether two forms have the same letters and the same stress (ё is stressed)."""
    return normal(a).replace("ё", "е" + ACUTE) == normal(b).replace("ё", "е" + ACUTE)


def table_forms(entry):
    """The forms of the entry's own table: (form, tags), the forms of the left-out kinds dropped.
    One its head marks with a footnote ("аэропорта́^*": colloquial, proscribed, but also merely
    irregular, as бра́тья) is tagged "marked"."""
    marked = {normal(f["form"].split("^")[0]) for f in entry.get("forms", []) if "^" in f["form"]}
    out = []
    for f in entry.get("forms", []):
        if f.get("source") not in ("declension", "conjugation", "inflection"):
            continue
        tags = set(f.get("tags", []))
        if tags & NOT_FORMS or tags & LEFT_OUT or ("participle" in tags and "adverbial" not in tags):
            continue
        form = nfc(f["form"]).strip()
        if form == "-" or not FORM.match(form.lower()):
            continue
        out.append((normal(form), tags | {"marked"} if normal(form) in marked else tags))
    return out


def classes(entry):
    return [f["form"] for f in entry.get("forms", []) if "class" in f.get("tags", []) and "dated" not in f.get("tags", [])]


def pick(forms, *want, avoid=()):
    """The forms that have all the tags of want and none of avoid, in order, each once, a marked one
    after the others."""
    got = [(f, "marked" in tags) for f, tags in forms if all(w in tags for w in want) and not any(a in tags for a in avoid)]
    return list(dict.fromkeys(f for f, _ in sorted(got, key=lambda x: x[1])))


def stressed(form):
    """Which vowel of the form is stressed, counted from its start; -1 with no mark on a longer
    form."""
    vowels = [i for i, ch in enumerate(form) if ch in VOWELS]
    at = [n for n, i in enumerate(vowels) if form[i] == "ё" or form[i + 1:i + 2] == ACUTE]
    return at[0] if at else 0 if len(vowels) == 1 else -1


def cell(forms):
    """A cell shows one form: the dump gives the main one first, and after it doublets (бе́дны
    beside бедны́), bookish ones (-ою) and colloquial ones it does not always mark."""
    return forms[0] if forms else "-"


# The preposition the dump writes before a form of the locative in -у́ (в аду́, на берегу́).
PREPOSITION = re.compile(r"^(во?|на) ")


def noun(forms, acc, stem, living):
    """The cases of a noun. stem: its accent class is a, the stress of the headword in every form,
    so that a form with another stress is one of a second, colloquial scheme (аэропорта́).
    living: whether the accusative is that of a living being, or "both", for a noun the dump has
    both of or gives the wrong one; None where the dump is right."""
    rows = {}
    for number in ("singular", "plural"):
        cells = [pick(forms, c, number) for c in CASES]
        if stem:
            cells = [[f for f in c if stressed(f) == stressed(normal(acc))] or c for c in cells]
        if not any(cells):
            continue
        if living is not None:
            # The singular tells them apart in the declension of брат and дом only.
            nominative, genitive = cells[0], cells[1]
            if number == "plural" or plain(nominative[0])[-1] not in VOWELS and plain(genitive[0])[-1] in "ая":
                cells[3] = genitive if living is True else nominative
                if living == "both":
                    rows["living" if number == "singular" else "plLiving"] = cell(genitive)
        locative = pick([(PREPOSITION.sub("", f), t) for f, t in forms], "locative", number) if number == "singular" else []
        rows["sg" if number == "singular" else "pl"] = " ".join(cell(c) for c in cells + ([locative] if locative else []))
    # A word with one form for all the cases (пальто́) is not declined: there is nothing to show.
    return rows if len(set(" ".join(rows.values()).split())) > 1 else None


def adjective(forms, head):
    def row(*gender):
        out = []
        for c in CASES:
            got = pick(forms, c, *gender, avoid=("animate",) if c == "accusative" else ())
            out.append(got)
        return out
    m, n, f, pl = row("masculine"), row("neuter"), row("feminine"), row("plural")
    if not all(m) or not all(f) or not all(pl):
        return None
    e = {"m": " ".join(map(cell, m)), "n": " ".join(map(cell, n)), "f": " ".join(map(cell, f)), "pl": " ".join(map(cell, pl))}
    living = pick(forms, "accusative", "animate", "masculine")
    if living and living != m[3]:
        e["living"] = cell(living)
    pl_living = pick(forms, "accusative", "animate", "plural")
    if pl_living and pl_living != pl[3]:
        e["plLiving"] = cell(pl_living)
    short = [pick(forms, "short-form", g) for g in ("masculine", "feminine", "neuter", "plural")]
    # ве́рхняя has no ве́рхен: without the masculine the others are made by rule only.
    if all(short):
        e["short"] = " ".join(map(cell, short))
    comp = [normal(re.sub(r"^\([^)]*\)", "", f)) for f, tags in head if "comparative" in tags]
    comp = [c for c in comp if FORM.match(c) and " " not in c]
    if comp:
        e["comp"] = suffix_stress(cell(comp), e.get("short", ""))
    return e


def suffix_stress(comp, short):
    """The comparative in -ее, stressed as the feminine short form is on its ending: the dump has
    но́вее beside нова́."""
    if plain(comp).endswith("ее") and "ё" not in comp and short:
        feminine = short.split()[1]
        if stressed(feminine) == sum(ch in VOWELS for ch in feminine) - 1:
            return plain(comp)[:-1] + ACUTE + "е"
    return comp


def gerund(forms, infinitive, finite, past):
    """The first of the adverbial participles that is made from a stem of its verb, or None: the
    dump gives хоте́ть the one of another verb (жела́я), and misspelt ones (лжя, разоше́дшисься). A
    stem with no vowel but the one the present loses (пью, вью) makes none in use."""
    reflexive = plain(infinitive).endswith(("ся", "сь"))

    def bare(f):
        return plain(f).replace("ё", "е")[:-2 if reflexive else None]
    stem, present = re.sub("т[ьи]$", "", bare(infinitive)), re.sub("[уюая]т$", "", bare(finite[5][0]))
    man = bare(past[0][0]) if past[0] else stem
    made = {present + e for e in "ая" if present[-1:] != "ь" and (e == "а") == (present[-1:] in "жшчщ")} | {stem + "я", "будучи"}
    made |= {base + e for base in (stem, re.sub("л$", "", man)) for e in ("в", "вши", "ши")}
    made |= {present + "ув", re.sub("шел$", "шедши", man)}
    for f in forms:
        if (not reflexive or plain(f).endswith("сь")) and bare(f) in made:
            return f
    return None


def third_person(w, finite):
    """Whether the card gives the verb in the third person only: it names none before it
    ("случи́тся, случа́тся")."""
    first = re.search(r"[а-яё\u0301]{2,}", re.sub(r"\{[^}]*\}\.?|\([^)]*\)", " ", nfc(w.get("forms", "")).lower()))
    return bool(first) and normal(first[0]) in finite[2]


def verb(w, forms, perfective, persons=None):
    """The rows of a verb. persons: which of them it has where the card does not tell: "all", "3"
    for the third ones, "none" for an impersonal verb (захо́чется, захоте́лось)."""
    e = {}
    tense = "future" if perfective else "present"
    finite = [pick(forms, p, n, tense) for p, n in PERSONS]
    # победи́ть and a few more have no first person singular.
    if not all(finite[1:]) or any(" " in f for c in finite for f in c):
        return None
    persons = persons or ("3" if third_person(w, finite) else "all")
    said = {"all": range(6), "3": (2, 5), "none": (2,)}[persons]
    e["fut" if perfective else "pres"] = " ".join(cell(f) if i in said else "-" for i, f in enumerate(finite))
    past = [pick(forms, "past", g, "singular") for g in ("masculine", "feminine", "neuter")] + [pick(forms, "past", "plural")]
    if all(past):
        e["past"] = " ".join(cell(f) if persons != "none" or i == 2 else "-" for i, f in enumerate(past))
    imp = [pick(forms, "imperative", "second-person", n) for n in ("singular", "plural")]
    if all(imp) and persons == "all":
        # вы́стави goes with вы́ставите and вы́ставь with вы́ставьте, the dump mixes their order.
        reflexive = plain(w["cyr"]).endswith(("ся", "сь"))
        pairs = [(one, more) for one in imp[0] for more in imp[1]
                 if re.sub("(?<=.)с[яь]$" if reflexive else "$^", "", plain(one)) + "те" == re.sub("сь$", "", plain(more))]
        e["imp"] = " ".join(pairs[0]) if pairs else " ".join(map(cell, imp))
    ger = gerund(pick(forms, "adverbial", "past" if perfective else "present"), w["cyr"], finite, past)
    if ger and persons != "none":
        e["ger"] = ger
    return e


def read_rows(path):
    """data/ru-table-fixes.tsv or data/ru-tables.tsv: {key: {row: value}}."""
    fixes = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            key, row, value = line.split("\t")[:3]
            fixes.setdefault(key, {})[row] = value
    return fixes


def named(w):
    """The forms the card itself names ("{ген}. {мн}. бра́тьев"), its other words left out."""
    text = re.sub(r"\{[^}]*\}|\([^)]*\)", " ", w.get("forms", "").lower())
    return {normal(f) for f in re.findall(r"[а-яё\u0301-]+", nfc(text)) if len(f) > 2}


def choose(tables, w, fix):
    """The one table of the card: that of the only entry, the one a fix names, or the one that has
    more of the forms the card names than any other; None where that does not settle it."""
    if "entry" in fix:
        return tables[int(fix["entry"]) - 1]
    if len(tables) < 2:
        return tables[0] if tables else None
    forms = named(w)
    score = [len(forms & set(" ".join(t.values()).split())) for t in tables]
    best = max(score)
    return tables[score.index(best)] if score.count(best) == 1 else None


def build(dump):
    cards = [w for w in json.loads(DECK.read_text(encoding="utf-8")) if w["pos"] in DUMP_POS]
    by_plain = {}
    for w in cards:
        by_plain.setdefault(plain(w.get("acc") or w["cyr"]), []).append(w)
    found = {}
    with open(dump, encoding="utf-8") as f:
        for line in f:
            d = json.loads(line)
            for w in by_plain.get(nfc(d.get("word", "")).lower(), []):
                if d.get("pos") in DUMP_POS[w["pos"]]:
                    found.setdefault(w["key"], []).append(d)
    fixes, added = read_rows(FIXES), read_rows(TABLES)
    words = {}
    for w in cards:
        key = w["key"]
        if key in WRITTEN and w["pos"] in ("pron", "num", "noun", "adj"):
            words[key] = WRITTEN[key]
            continue
        if key in added:
            words[key] = added[key]
            continue
        fix = fixes.get(key, {})
        tables = []
        for d in found.get(key, []):
            e = entry(w, d, {"yes": True, "no": False, "both": "both"}.get(fix.get("living")), fix.get("persons"))
            if e and e not in tables:
                tables.append(e)
        e = choose(tables, w, fix)
        if not e or "none" in fix:
            continue
        e = {**e, **{r: v for r, v in fix.items() if r not in ("entry", "living", "loc", "persons")}}
        if "loc" in fix:
            e["sg"] = " ".join(e["sg"].split()[:len(CASES)])
        words[key] = {r: v for r, v in e.items() if v != "-"}
    bad = [f"{k} {r}: {v}" for k, e in words.items() for r, v in e.items() if r != "note" and not sound(r, v)]
    if bad:
        sys.exit("not a row of forms with their stress:\n" + "\n".join(bad))
    return {"comment": COMMENT, "lang": LANG, "words": dict(sorted(words.items()))}


# How many cells a row has.
CELLS = {"living": {1}, "plLiving": {1}, "comp": {1}, "ger": {1}, "imp": {2}, "short": {4}, "past": {4}}


# Compounds whose first part keeps its ё beside the stress of the second (трёхсо́т, четырёмста́м).
COMPOUND = re.compile("^(трё|четырё)[хм]")


def sound(row, value):
    """Whether the row has its number of cells and every form of two or more vowels has one stress,
    a mark or ё; a compound with a hyphen may have one in each part (премье́р-мини́стр)."""
    cells = value.split()
    forms = [COMPOUND.sub("", f) for c in cells if c != "-" for f in c.split("/")]
    return len(cells) in CELLS.get(row, {6, 7} if row == "sg" else {6}) and all(
        sum(ch in VOWELS for ch in f) < 2 or 1 <= f.count(ACUTE) + f.count("ё") <= 1 + f.count("-") for f in forms)


def headword(d):
    """The entry's word with its stress; the dump runs on after some ("води́тель m anim verbal noun")."""
    canon = [f["form"] for f in d.get("forms", []) if "canonical" in f.get("tags", [])]
    return " ".join(nfc(canon[0] if canon else d["word"]).split()[:len(d["word"].split())])


def entry(w, d, living=None, persons=None):
    """The table of the card w from the dump's entry d, or None where d is another word (another
    stress) or gives no whole table; living, persons: as noun() and verb() take them."""
    acc = w.get("acc") or w["cyr"]
    if not same_stress(headword(d), acc):
        return None
    forms = table_forms(d)
    head = [(nfc(f["form"]), set(f.get("tags", []))) for f in d.get("forms", []) if not f.get("source")]
    kind = d["pos"]
    if w["pos"] == "verb":
        return verb(w, forms, w.get("gram", "").startswith("свр"), persons)
    if w["pos"] == "noun":
        return noun(forms, acc, "accent-a" in classes(d), living)
    if kind != "noun" and pick(forms, "masculine", "nominative"):
        return adjective(forms, head)
    return noun(forms, acc, False, living) if kind in ("pron", "num") else None


def write(data):
    lines = ["{", f' "comment": {json.dumps(data["comment"], ensure_ascii=False)},',
             f' "lang": {json.dumps(data["lang"], ensure_ascii=False)},', ' "words": {']
    items = list(data["words"].items())
    for i, (k, v) in enumerate(items):
        lines.append(f'  {json.dumps(k, ensure_ascii=False)}: {json.dumps(v, ensure_ascii=False)}' + ("," if i < len(items) - 1 else ""))
    lines += [" }", "}", ""]
    return "\n".join(lines)


def main(argv):
    if not argv or argv[0].startswith("-"):
        print(__doc__)
        return 2
    data = build(argv[0])
    text = write(data)
    # A changed dump or card can lose a word its table: say which ones went and came.
    before = set(json.loads(OUT.read_text(encoding="utf-8"))["words"]) if OUT.exists() else set()
    for what, keys in (("lost", before - set(data["words"])), ("new", set(data["words"]) - before)):
        print(f"{what}: {len(keys)} {' '.join(sorted(keys))}".rstrip())
    keys = "".join(k + "\n" for k in data["words"])
    if "--check" in argv:
        return 0 if OUT.read_text(encoding="utf-8") == text and KEYS.read_text(encoding="utf-8") == keys else 1
    OUT.write_text(text, encoding="utf-8")
    KEYS.write_text(keys, encoding="utf-8")
    # A tap opens a card by the forms of its table too.
    import build_ru_forms  # needs pymorphy3
    build_ru_forms.write()
    subprocess.run(["node", str(ROOT / "data/scripts/build_index.mjs")], check=True)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
