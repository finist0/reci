#!/usr/bin/env python3
"""Make the list of Ijekavian spellings the search knows, from the Wiktionary (kaikki.org) dump.

Usage: build_ijekavian.py <sh.jsonl> [--report]
Writes assets/ijekavian.txt, a line per headword of our Serbian cards and per Serbian translation
of the Russian ones that is spelled otherwise in Ijekavian, all in folded Latin letters:
    <Ekavian headword> TAB <its Ijekavian spellings> TAB <their forms>
parted by commas, without the "se" at the end. The start of a spelling finds the word too, that of
a form does not. Only a pair Wiktionary names, or one of
TWINS, is taken, and only a form that differs from the Ekavian one by its yat alone. A spelling
that is a word of the deck itself (bio of biti, njega of on) is left out, but for those of KEPT.
--report: tell what was left out for that.
"""
import json
import re
import sys
import unicodedata
from functools import lru_cache
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[2] / "app/app/src/main/assets"
LATIN = str.maketrans(dict(zip("абвгдђежзијклмнопрстћуфхцчш", "abvgdđežzijklmnoprstćufhcčš")) | {"љ": "lj", "њ": "nj", "џ": "dž"})

# Pairs Wiktionary does not name as Ekavian and Ijekavian.
TWINS = dict(p.split() for p in """
beleg biljeg;beleška bilješka;beležiti bilježiti;beležnica bilježnica;beo bijel;ceo cijel
cvileti cviljeti;delimično djelomično;lenj lijen;lenjost lijenost;lešnik lješnjak;obeležiti obilježiti
obeležje obilježje;presto prijestol;prestonica prijestolnica;proliv proljev;sedeti sjediti;sticati stjecati
vredeti vrijediti;zabeleška zabilješka;zabeležiti zabilježiti;bdenje bdjenje;brzinomer brzinomjer
creva crijeva;izneveriti iznevjeriti;legati lijegati;lečenje liječenje;mehur mjehur;najpre najprije;nameštati namještati
obezbeđenje obezbjeđenje;posedeti posjediti;osvetliti osvijetliti;pesništvo pjesništvo;pevanje pjevanje;poletanje polijetanje
poverenik povjerenik;predosećati predosjećati;premeštati premještati;prispeti prispjeti
razdeljak razdjeljak;seckati sjeckati;sletanje slijetanje;sleteti sletjeti;streljački strjeljački
upreti uprijeti;uslediti uslijediti;uteha utjeha;utešno utješno;zanovetati zanovijetati
zaposesti zaposjesti;zašuteti zašutjeti
delimičan djelimičan;nameštaljka namještaljka;sledovanje sljedovanje;zatrudneti zatrudnjeti
""".replace("\n", ";").strip(";").split(";"))
# Misspellings a learner may look up: each finds the card that took over the misspelt one.
TWINS |= {"raščistiti": "rasčistiti", "votka": "vodka", "rendgen": "rentgen"}

# Spellings that are a form of another card too (dijeta, prije), yet mostly these words.
KEPT = {"dijete", "prije"}
# Words Wiktionary pairs with another word (treba, a rite; reći, the plural of rijetki; vedro, a
# bucket) or with a spelling out of use, and such spellings; sijedjeti is to turn grey. A phrase
# here has a word of another meaning (sveta, holy; video of a video game).
OTHER = {"treba", "selo", "sreća", "reći", "vedro", "trebati", "presuda", "pregled", "pregrada", "slovenski", "breme",
         "smeđ", "bjeleg", "bjeljeg", "sijedjeti", "posijedjeti", "sveta trojica", "video igra", "video klip", "video nadzor",
         "video snimak"}
# What the tables of Wiktionary have broken.
BROKEN = re.compile("otmje(?!n)|bjenj|[^a-zčćđšž ]")
# The forms Wiktionary gives with a word that are other words: its aspect pair, its feminine.
RELATED = {"perfective", "imperfective", "feminine", "masculine", "diminutive", "augmentative", "relational", "adjective", "demonym"}
# Words of the phrases that are no headword, or may be spelled in two ways elsewhere.
SPELLED = dict(p.split() for p in """
čovek čovjek;čoveče čovječe;slepo slijepo;pešački pješački;presedam presjedam;presednem presjednem
proleteti proletjeti;poživeti poživjeti;promenljiv promjenljiv;ceo cio;dve dvije;grejanje grijanje;besne bijesne
razume razumije;sedeti sjediti;sedeći sjedeći;sedi sjedi;sledeći sljedeći;svetle svijetle;promeni promijeni
pomeriti pomjeriti;bezmerno bezmjerno
""".replace("\n", ";").strip(";").split(";"))
# Words whose spelling starts as another word does (njegov): their spelling is taken as a form.
WHOLE = {"negovati", "negovateljica"}
# The words of a phrase: a longer one is a sentence nobody looks up whole.
PHRASE = 4


@lru_cache(None)
def fold(s):
    s = re.sub("(?<=[aeiourаеиоур])[\u0300\u0301\u0304\u030f\u0311]+", "", unicodedata.normalize("NFD", s.lower()))
    s = unicodedata.normalize("NFC", s).translate(LATIN)
    return " ".join(re.sub(r"[^\w\s]", " ", s).split())


def bare(s):
    return s.removesuffix(" se")


# What a word may be in Ekavian: ije and je as e, the -io of a participle as -eo, ij as ej.
@lru_cache(None)
def ekavian(word):
    out, todo = set(), {word}
    for _ in range(2):
        todo = {w[:m.start()] + e + w[m.end():] for w in todo
                for i, e in (("ije", "e"), ("je", "e"), ("io$", "eo"), ("ij", "ej")) for m in re.finditer(i, w)}
        out |= todo
    return out


def participles(head, twin, mine):
    """Those of videti, vidjeti as vidio, vidjela, which the tables of Wiktionary lack."""
    m = re.fullmatch(r"(.+?)(i?je)ti", twin)
    if not m or not head.endswith("eti"):
        return set()
    ends = {"eo": "io", **{"e" + e: m[2] + e for e in ("la", "lo", "li", "le")}}
    return {m[1] + i for e, i in ends.items() if head[:-3] + e in mine}


def read_index():
    """The forms of each headword of the deck."""
    forms = {}
    for line in (ASSETS / "index-sr.txt").read_text(encoding="utf-8").splitlines():
        if line.startswith(("reci-index", "@", "-", "=", "+")):
            continue
        key, head, rest = line.split("\t")
        head = head or fold(key)
        mine = forms.setdefault(bare(head), {bare(head)})
        for f in filter(None, rest.split(",")):
            n = re.match(r"\d+", f)[0]
            mine.add(bare(head[:int(n)] + f[len(n):]))
    return forms


def headwords():
    out = set()
    for name in ("words.json", "words-sr-en.json"):
        for w in json.loads((ASSETS / name).read_text(encoding="utf-8")):
            if w["pos"] not in ("compare", "note"):
                out.add(fold(w["cyr"]))
    for w in json.loads((ASSETS / "words-ru-sr.json").read_text(encoding="utf-8")):
        if w["pos"] in ("compare", "note"):
            continue
        for m in w["meanings"]:
            out |= {fold(x) for x in re.split("[,;]", re.sub(r"\([^)]*\)", "", m))}
    return out - {""}


def main():
    heads = headwords()
    known = read_index()
    # The headwords each word of the deck may be of.
    deck = {}
    for h, forms in known.items():
        for f in forms:
            deck.setdefault(f, set()).add(h)
    named = {}
    lines = Path(sys.argv[1]).read_text(encoding="utf-8").splitlines()
    for line in lines:
        if "kavian" not in line:
            continue
        e = json.loads(line)
        word = fold(e["word"])
        for f in e.get("forms", []):
            tags = f.get("tags", [])
            if "Ijekavian" in tags:
                named.setdefault(bare(word), set()).add(bare(fold(f["form"])))
            if "Ekavian" in tags:
                named.setdefault(bare(fold(f["form"])), set()).add(bare(word))
    twins = {}
    for h in {bare(h) for h in heads}:
        t = {i for i in named.get(h, ()) if h in ekavian(i)} | ({TWINS[h]} if h in TWINS else set())
        if t - OTHER and h not in OTHER:
            twins[h] = t - OTHER

    need = set(twins).union(*twins.values())
    tables = {}
    for line in lines:
        m = re.search(r'"word": "([^"]*)"', line)
        if m and bare(fold(m[1])) in need:
            e = json.loads(line)
            tables.setdefault(bare(fold(e["word"])), set()).update(
                bare(fold(f["form"])) for f in e.get("forms", [])
                if not {"table-tags", "inflection-template", "class", "alternative"} & set(f.get("tags", []))
                and not (f.get("tags") and set(f["tags"]) <= RELATED))

    # The Ijekavian spellings of each Ekavian form, for the phrases: of a form of these words only.
    spelled, rows, dropped = {}, {}, []
    for h, t in twins.items():
        mine = known.get(h, set()) | tables.get(h, set()) | {h}
        forms = set()
        for x in set().union(*(tables.get(i, set()) | participles(h, i, mine) for i in t)) - t:
            same = ekavian(x) & mine
            if same and " " not in x and x not in mine and not BROKEN.search(x):
                (dropped.append((h, x)) if x in deck else forms.add(x))
            if same and x not in deck:
                for s in same:
                    spelled.setdefault(s, set()).add(x)
        dropped += [(h, i) for i in t if i in deck and i not in KEPT]
        t = {i for i in t if i not in deck or i in KEPT}
        for i in t:
            spelled.setdefault(h, set()).add(i)
        if t:
            rows[h] = (sorted(t), sorted(forms))
    spelled = {s: next(iter(x)) for s, x in spelled.items() if len(x) == 1 and deck.get(s, set()) <= set(rows)} | SPELLED
    out = {}
    for h in heads:
        words = h.split()
        if bare(h) in rows:
            out[h] = rows[bare(h)]
        elif 1 < len(words) <= PHRASE and h not in OTHER and any(w in spelled for w in words):
            out[h] = ([bare(" ".join(spelled.get(w, w) for w in words))], [])
    out = {h: ([], sorted(t + f)) if h in WHOLE else (t, f) for h, (t, f) in out.items()}
    text = "".join(f"{h}\t{','.join(t)}\t{','.join(f)}\n" for h, (t, f) in sorted(out.items()))
    (ASSETS / "ijekavian.txt").write_text(text, encoding="utf-8")
    print(f"{len(rows)} words, {len(out) - len(rows)} more lines, {sum(len(f) for _, f in out.values())} forms, {len(text.encode())} bytes")
    if "--report" in sys.argv:
        print("left out:", sorted(dropped))
        print("phrases:", [(h, t[0]) for h, (t, _) in sorted(out.items()) if t and " " in bare(h)])


if __name__ == "__main__":
    main()
