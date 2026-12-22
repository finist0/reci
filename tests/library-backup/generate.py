"""Regenerate the shared library archives with Python 3's standard library."""

import io
import json
from pathlib import Path
import sys
import zipfile

root = Path(__file__).resolve().parent
compatible = json.loads((root / "compatible.json").read_bytes())


def compact(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def archive(variant):
    tables = {
        "families": [
            ["sample", "Cours", "fr", "en", compact({"Text": ["Word", "Meaning", None, None, None]}), "0"],
            ["second", "Français", "fr", "ru", "{}", "1"],
        ],
        "sections": [["S:1", "sample", "Source", "Words"], ["S:2", "sample", "Sub", "Week two"],
                     ["S:3", "second", "1", "Vocabulaire"]],
        "cards": [["I:1", "sample", "g:abc", "pain", "bread", "", "", ""],
                  ["I:2", "second", "g:abc", "pain", "хлеб", "un pain", "один хлеб", ""]],
        "memberships": [["I:1", "S:3" if variant == "cross-family" else "S:1"],
                        ["I:1", "S:2"], ["I:2", "S:3"]],
        "progress": [["I:1", compact(dict(state=3, fav=True, seen=2, ivl=21))],
                     ["I:2", compact(dict(state=1, fav=True, showAt=13))]],
        "selections": [["fr", "en", compact(["S:1"])], ["fr", "ru", compact(["S:3"])]],
    }
    parts = []
    documents = {
        "manifest.json": {"app": "reci-library", "format": 3 if variant == "future" else 2,
                          "languages": ["sr", "fr"], "route": {"learned": "fr", "translation": "en",
                                                                "translations": {"fr": "ru"}}},
        "scope-0.json": compatible,
        "scope-1.json": {**compatible, "progress": {}},
    }
    if variant in ("resident-scopes","grouped-scopes"):
        tags = ["sr", "srp", "sh", "sr-Latn"]
        documents["manifest.json"].update(languages=tags, route={"learned":"srp","translation":"en"})
        for n, tag in enumerate(tags):
            documents[f"scope-{n}.json"] = {**compatible, "prefs":{"cardCount":n+7},
                                             "progress":{"shared":{"seen":n+1}}}
        for n, tag in enumerate(tags[1:3]):
            tables["families"][n][2] = tag
            tables["selections"][n][0] = tag
        tables["families"].append(["latin","Words","sr-Latn","en","{}","1"])
        tables["sections"].append(["S:l","latin","l","Words"])
        tables["cards"].append(["I:l","latin","g:l","reč","word","","",""])
        tables["memberships"].append(["I:l","S:l"])
        if variant == "grouped-scopes":
            documents["manifest.json"]["groupedScopes"] = True
            documents["scopes-0.json"] = [compact(documents.pop(f"scope-{n}.json")) if n != 1 else None
                                          for n in range(len(tags))]
    elif variant in ("max-clock", "max-full-clock"):
        documents["manifest.json"]["route"] = {"learned":"sr","translation":"ru"}
        documents["scope-0.json"] = {**compatible, "prefs":{**compatible["prefs"], "cardCount":2**(31 if variant == "max-clock" else 48)-1}}
    elif variant == "overdue-order":
        documents["scope-1.json"] = {**compatible, "prefs":{"cardCount":2**48-1},
                                     "progress":{"middle":{"showAt":30},"tied":{"showAt":10}}}
        tables["progress"] = [["I:1",compact({"showAt":50})],["I:2",compact({"showAt":10})]]
    elif variant == "coordinate-extremes":
        high = 2**48-1
        for n, seed in enumerate([-(2**63),2**63-1]):
            documents[f"scope-{n}.json"] = {**compatible,
                "prefs":{"cardCount":high, "shuffleSeed":0 if n == 0 else -1},
                "shuffleSeed64":str(seed)}
        tables["progress"][0][1] = compact(dict(fav=True, due=2**53-1, last=2**53-1,
            step=2**31-1, seen=2**31-1, lapses=2**31-1, streak=2**31-1, showAt=high))
    elif variant == "wide-seed-mismatch":
        documents["scope-0.json"] = {**compatible, "prefs":{"shuffleSeed":9504000000000001}, "shuffleSeed64":"10"}
    elif variant == "bad-language":
        documents["scope-0.json"] = {**compatible,"prefs":{"uiLang":"private-sentinel"}}
    elif variant == "seed-mismatch":
        documents["scope-0.json"] = {**compatible,"prefs":{"shuffleSeed":9},"shuffleSeed64":"10"}
    elif variant == "bad-count":
        documents["manifest.json"]["format"] = "2"
    elif variant == "bad-schedule":
        tables["progress"][0][1] = compact({"seen":"12"})
    elif variant == "bad-selection":
        tables["selections"].append(["de","fr",compact(["L1"])])
    elif variant == "bad-translation":
        documents["manifest.json"]["route"]["translations"]["fr"] = "de"
    elif variant == "bad-route":
        documents["manifest.json"]["route"]["translation"] = "de"
    elif variant == "comma-section":
        tables["sections"][0][0] = tables["memberships"][0][1] = "S:a,b"
        tables["selections"][0][2] = compact(["S:a,b"])
    elif variant == "case-alias":
        documents["manifest.json"]["languages"].append("FR")
        documents["scope-2.json"] = compatible
    elif variant in ("counter", "long-tag"):
        documents["manifest.json"]["route"] = {"learned":"sr","translation":"ru"}
        documents["scope-0.json"] = {**compatible,"progress":{"stari":{"seen":2147480000},"бити":{"seen":2147480000}}}
        if variant == "long-tag":
            tag = "x" + "-abcdefgh" * 20
            documents["manifest.json"]["languages"][1] = tag
            for family in tables["families"]:
                family[2] = tag
            for selection in tables["selections"]:
                selection[0] = tag
    elif variant in ("primary", "single-alias", "alias-collision"):
        tag = "a" if variant == "primary" else "iw"
        documents["manifest.json"]["languages"][1] = tag
        documents["manifest.json"]["route"] = {"learned":tag,"translation":"en"}
        for family in tables["families"]:
            family[2] = tag
        for selection in tables["selections"]:
            selection[0] = tag
        if variant == "alias-collision":
            documents["manifest.json"]["languages"].append("he")
            documents["scope-2.json"] = compatible
    elif variant in ("paged", "duplicate-page"):
        documents["scope-0.json"] = {**compatible,"pages":2,"progress":{}}
        documents["words-0-0.json"] = {"first":{"seen":1}}
        key = "first" if variant == "duplicate-page" else "last"
        documents["words-0-1.json"] = {key:{"seen":2}}
    elif variant == "unsafe-shipped":
        documents["scope-0.json"] = {**compatible,"progress":{"stari":{"seen":2**63-1}}}
    if variant == "edge-budget":
        # Leave room for all current memberships, but less than one new edge.
        tables["sections"].append(["S:extra","sample","Extra","Extra"])
        tables["cards"].append(["I:spare","sample","g:spare","deux","two","","",""])
        tables["memberships"].append(["I:spare","S:extra"])
        for n in range(886):
            key = str(n)
            tables["families"].append([key,"f","fr","en","{}","0"])
            tables["sections"].append(["S:k"+key,key,"words","Words"])
            tables["cards"].append(["I:k"+key,key,"g:0","one","un","","",""])
            tables["memberships"].append(["I:k"+key,"S:k"+key])
        used = sum(262144 + 6 * len("".join(r[:5]).encode()) for r in tables["families"])
        used += sum(1280 + 6 * len("".join(r[2:]).encode()) for r in tables["sections"])
        used += sum(448 + 6 * len(r[2].encode()) for r in tables["cards"])
        used += 8 * len(tables["memberships"])
        padding = (224 * 1024**2 - used) // 6
        assert 0 < padding < 262140
        tables["families"][-1][1] += "a" * padding
    for name, rows in tables.items():
        step = 512 if variant == "edge-budget" else 1
        for index in range(0,len(rows),step):
            batch = rows[index:index+step]
            documents[f"part-{len(parts)}.json"] = batch
            parts.append([name, len(batch)])
    if variant == "wrong-count":
        parts[0][1] = 2
    documents["library.json"] = {"chunks": parts}
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as z:
        for name, value in documents.items():
            z.writestr(zipfile.ZipInfo(name), compact(value).encode(),
                       compress_type=zipfile.ZIP_DEFLATED if variant == "edge-budget" else zipfile.ZIP_STORED)
    return output.getvalue()


if __name__ == "__main__":
    text = ("#separator:Tab\n#html:true\n" + "&nLt;" * 11000 + "\tbread\n").encode()
    expanded = root / "expanded.tsv"
    if "--check" in sys.argv:
        if expanded.read_bytes() != text:
            sys.exit("Regenerate expanded.tsv")
    else:
        expanded.write_bytes(text)
    for variant in ("overdue-order", "resident-scopes", "grouped-scopes", "coordinate-extremes", "max-clock", "max-full-clock", "wide-seed-mismatch", "seed-mismatch", "edge-budget", "primary", "single-alias", "alias-collision", "paged", "duplicate-page", "counter", "long-tag", "sample", "cross-family", "future", "wrong-count","bad-language","bad-count","bad-schedule","bad-selection","bad-route","comma-section","case-alias","unsafe-shipped","bad-translation"):
        path = root / (variant + ".recibackup")
        expected = archive(variant)
        if "--check" in sys.argv:
            if path.read_bytes() != expected:
                sys.exit(f"Regenerate {path.name}")
        else:
            path.write_bytes(expected)
