#!/usr/bin/env python3
"""Check dict/catalogue.json, the list of Anki decks made by others that the apps offer.

The file is edited by hand and served by GitHub Pages like the dictionary patches, so a change of
it reaches every installed app. The apps drop an entry they cannot use without a word: this check
stops such an entry before it is published. It is stricter than the apps in what an address may be:

- AnkiWeb is only ever a page to open in a browser. Its terms let in browsers and approved clients.
- A file in a repository is named by its commit, so that it stays the one whose hash is here.
- A file of a release is named by a release of its own, not by "latest".

An app that does not know the "format" ignores the whole file. A change that old apps cannot read
goes into a file with a new name; this one stays at format 1 for them.

Usage: check_catalogue.py   (exit status 1 when something is wrong)
"""
import json
import re
import sys
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[2]
CATALOGUE = ROOT / "dict" / "catalogue.json"
# As in web/v225/import-inbox.js.
LIMIT = 64 * 1024 * 1024
KINDS = {"vocabulary", "phrases", "grammar", "course", "sentences"}
ROLES = {"word", "meaning", "example", "exampleTranslation", "note"}
REQUIRED = {"id", "learn", "from", "title", "author", "licence", "kind", "about", "page"}
OPTIONAL = {"level", "cards", "size", "file", "sha256", "fields"}
RAW = re.compile(r"/[^/]+/[^/]+/[0-9a-f]{40}/.+")
RELEASE = re.compile(r"/[^/]+/[^/]+/releases/download/(?!latest/).+/[^/]+")


def text(value, most):
    return isinstance(value, str) and value.strip() == value != "" and len(value) <= most


def number(value, most):
    return type(value) is int and 0 < value <= most


def https(value):
    url = urlsplit(value) if text(value, 1000) and not re.search(r"\s", value) else None
    return url if url and url.scheme == "https" and re.fullmatch(r"[a-z0-9.-]+", url.netloc) else None


def file_problem(value):
    url = https(value)
    if not url or url.query or url.fragment:
        return "file: not a plain HTTPS address"
    if url.netloc == "raw.githubusercontent.com":
        return None if RAW.fullmatch(url.path) else "file: name the commit, not a branch"
    if url.netloc == "github.com":
        return None if RELEASE.fullmatch(url.path) else "file: not a file of a fixed release"
    return f"file: the app may not fetch from {url.netloc}"


def entry_problems(d):
    """What is wrong with one deck, as a list of lines."""
    if not isinstance(d, dict):
        return ["not an object"]
    if REQUIRED - d.keys():
        return ["missing: " + ", ".join(sorted(REQUIRED - d.keys()))]
    checks = {
        # The id with a reason is the name of a counter on the server, 32 characters at most.
        "id": isinstance(d["id"], str) and re.fullmatch(r"[a-z0-9-]{1,28}", d["id"]),
        "learn": isinstance(d["learn"], str) and re.fullmatch(r"[a-z]{2,3}", d["learn"]),
        "from": isinstance(d["from"], str) and re.fullmatch(r"[a-z]{2,3}", d["from"]),
        "title": text(d["title"], 256),
        "author": text(d["author"], 256),
        "licence": d["licence"] is None or text(d["licence"], 256),
        "kind": d["kind"] in KINDS,
        "about": isinstance(d["about"], dict) and d["about"].keys() == {"ru", "sr", "en"}
                 and all(text(v, 1000) for v in d["about"].values()),
        "page": https(d["page"]),
        "level": "level" not in d or text(d["level"], 40),
        "cards": "cards" not in d or number(d["cards"], 1_000_000),
        "size": "size" not in d or number(d["size"], LIMIT),
        "fields": "fields" not in d or isinstance(d["fields"], dict) and {"word", "meaning"} <= d["fields"].keys() <= ROLES
                  and all(text(v, 256) for v in d["fields"].values()),
    }
    out = [name for name, right in checks.items() if not right]
    out += ["unknown field: " + k for k in sorted(d.keys() - REQUIRED - OPTIONAL)]
    if "file" in d:
        out += filter(None, [file_problem(d["file"])])
        if "size" not in d:
            out.append("a file without its size")
        if not isinstance(d.get("sha256"), str) or not re.fullmatch(r"[0-9a-f]{64}", d["sha256"]):
            out.append("a file without its sha256")
    elif "sha256" in d:
        out.append("sha256 without a file")
    return out


def problems(catalogue):
    if not isinstance(catalogue, dict) or catalogue.keys() != {"format", "decks"} or not isinstance(catalogue["decks"], list):
        return ["not a catalogue"]
    out = [] if catalogue["format"] == 1 else ["format: the apps read 1 only; a new format needs a new file name"]
    ids = [d.get("id") if isinstance(d, dict) else None for d in catalogue["decks"]]
    for i, d in enumerate(catalogue["decks"]):
        found = entry_problems(d) + (["the id is taken"] if ids[i] in ids[:i] else [])
        out += [f"{ids[i] or f'entry {i + 1}'}: {p}" for p in found]
    return out


def main():
    found = problems(json.loads(CATALOGUE.read_text(encoding="utf-8")))
    print("\n".join(found) or "dict/catalogue.json is in order")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
