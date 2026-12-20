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
    for name, rows in tables.items():
        for row in rows:
            documents[f"part-{len(parts)}.json"] = [row]
            parts.append([name, 1])
    if variant == "wrong-count":
        parts[0][1] = 2
    documents["library.json"] = {"chunks": parts}
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as z:
        for name, value in documents.items():
            z.writestr(zipfile.ZipInfo(name), compact(value).encode())
    return output.getvalue()


if __name__ == "__main__":
    for variant in ("sample", "cross-family", "future", "wrong-count"):
        path = root / (variant + ".recibackup")
        expected = archive(variant)
        if "--check" in sys.argv:
            if path.read_bytes() != expected:
                sys.exit(f"Regenerate {path.name}")
        else:
            path.write_bytes(expected)
