"""Regenerate the offline reader corpus with Anki 26.11.

Run from the repository root with /usr/bin/zstd and a Python environment
containing anki==26.11. Set TMPDIR to an existing writable scratch folder.

    python tests/anki/generate.py

Anki chooses timestamps and object ids. Commit the regenerated exports and
their manifest together. Platform tests only need the checked-in files.
"""

import io
import json
import os
import sqlite3
import tempfile
import zipfile
import hashlib
import random
import struct
import subprocess
import warnings
from importlib.metadata import version
from pathlib import Path

from anki.collection import Collection, DeckIdLimit
from anki.import_export_pb2 import ExportAnkiPackageOptions

OUT = Path(__file__).resolve().parent


def packages(folder):
    col = Collection(str(folder / "words.anki2"))
    try:
        root = col.decks.id("Reader")
        ja = col.decks.id("Reader::Japanese")
        ar = col.decks.id("Reader::Arabic")
        basic = col.models.by_name("Basic")
        reversed_type = col.models.by_name("Basic (and reversed card)")
        multi = col.models.copy(basic, add=False)
        multi["name"] = "Vocabulary"
        for field in ["Example", "Comment"]:
            col.models.add_field(multi, col.models.new_field(field))
        multi["tmpls"][0]["qfmt"] += "{{tts ja_JP:Front}}{{furigana:Front}}"
        col.models.add(multi)

        def add(model, deck, guid, values):
            note = col.new_note(model)
            note.guid = guid
            note.fields = values
            col.add_note(note, deck)
            return note

        add(multi, ja, "recija", ["<b>ねこ</b>", "кошка", "ねこがいます。", ""])
        add(basic, ar, "reciar", ["كتاب", "livre"])
        rev = add(reversed_type, root, "recide", ["Haus[sound:tone.wav]", "house"])
        # A single note can produce cards belonging to different decks.
        col.set_deck([rev.card_ids()[1]], ja)
        add(col.models.by_name("Cloze"), root, "recicl", ["{{c1::verde}}", ""])
        col.media.write_data("tone.wav", bytes.fromhex(
            "524946462600000057415645666d74201000000001000100401f0000"
            "401f00000100080064617461020000008080"))
        add(basic, root, "recisnd", ["[sound:tone.wav]", "sound"])

        col.add_image_occlusion_notetype()
        model = col.models.by_name("Image Occlusion")
        values = [""] * len(model["flds"])
        values[0] = "{{c1::image-occlusion:rect:left=.1:top=.1:width=.2:height=.2}}"
        add(model, root, "reciio", values)
        limit = DeckIdLimit(root)
        for name, legacy in [("legacy", True), ("modern", False)]:
            col.export_anki_package(out_path=str(OUT / (name + ".apkg")),
                                    options=ExportAnkiPackageOptions(
                                        with_scheduling=False, with_deck_configs=False,
                                        with_media=True, legacy=legacy), limit=limit)
        col.export_note_csv(out_path=str(OUT / "anki-notes.txt"), limit=limit,
                            with_html=True, with_tags=True, with_deck=True,
                            with_notetype=True, with_guid=True)
    finally:
        col.close()


def mixed_vocabulary(folder):
    """Exercise source field order, shared ancestors and per-note limits."""
    col = Collection(str(folder / "mixed.anki2"))
    try:
        parent = col.decks.id("Curso")
        lessons = [col.decks.id("Curso::01"), col.decks.id("Curso::02")]

        def model(name, fields):
            m = col.models.new(name)
            for field in fields:
                col.models.add_field(m, col.models.new_field(field))
            tmpl = col.models.new_template("Vocabulary")
            tmpl.update(qfmt="{{" + fields[0] + "}}", afmt="{{" + fields[-1] + "}}")
            col.models.add_template(m, tmpl)
            col.models.add(m)
            return m

        spanish = model("Spanish", ["Palabra", "PosAbbr", "PosZh", "Significado",
                                    "Ejemplo", "EjemploZH"])
        english = model("English", ["Word", "音标", "Gloss"])
        for m, lesson, values in [
            (spanish, 0, ["largo", "adj.", "长", "字" * 22000, "", ""]),
            (spanish, 0, ["mesa", "s.", "名", "桌子", "Una mesa.", "一张桌子。"]),
            (spanish, 1, ["pan", "s.", "名", "面包", "El pan.", "面包。"]),
            (english, 1, ["table", "/teɪbəl/", "桌子"]),
            (english, 1, ["large", "/lɑːdʒ/", "a" * (2 * 1024 * 1024 + 1)]),
        ]:
            note = col.new_note(m)
            note.guid = "fixture-" + values[0]
            note.fields = values
            col.add_note(note, lessons[lesson])
        col.export_anki_package(out_path=str(OUT / "mixed-vocabulary.apkg"),
                                options=ExportAnkiPackageOptions(with_media=False,
                                    with_scheduling=False, with_deck_configs=False, legacy=True),
                                limit=DeckIdLimit(parent))
    finally:
        col.close()


def damaged():
    # Early packages select schema 11 by member name without a meta record.
    with zipfile.ZipFile(OUT / "legacy.apkg") as legacy:
        with zipfile.ZipFile(OUT / "legacy-anki2.apkg", "w", zipfile.ZIP_DEFLATED) as dest:
            dest.writestr("collection.anki2", legacy.read("collection.anki21"))
            for name in ["0", "media"]:
                dest.writestr(name, legacy.read(name))
        # Mutate a developer-owned in-memory database so these are ordinary
        # parse failures with the same outer ZIP format as a good package.
        db = sqlite3.connect(":memory:")
        try:
            db.deserialize(legacy.read("collection.anki21"))
            db.execute("UPDATE col SET ver=999")
            db.commit()
            with zipfile.ZipFile(OUT / "new-schema.apkg", "w", zipfile.ZIP_DEFLATED) as dest:
                dest.writestr("collection.anki21", db.serialize())
        finally:
            db.close()
    archive = (OUT / "modern.apkg").read_bytes()
    (OUT / "truncated.apkg").write_bytes(archive[:-30])
    with zipfile.ZipFile(io.BytesIO(archive)) as source:
        meta = source.read("meta")
        assert meta == bytes([8, 3])
        for name, members in [
            ("unknown-version", {"meta": bytes([8, 99])}),
            ("missing-collection", {"meta": meta}),
            ("bad-zstd", {"meta": meta, "collection.anki21b": b"truncated"}),
        ]:
            with zipfile.ZipFile(OUT / (name + ".apkg"), "w") as dest:
                for key, value in members.items():
                    dest.writestr(key, value)
                # Catch readers that incorrectly fall back to the legacy stub.
                dest.writestr("collection.anki2", source.read("collection.anki2"))


def conformance():
    folder = OUT / "zstd"
    folder.mkdir(exist_ok=True)
    rng = random.Random(264)
    text = (" ".join(rng.choices("apricot blue cloudy morning meadow gravel soil".split(),
                                 k=54000))).encode()
    cases = []
    def frame(name, raw, *options):
        source = folder / (("text" if name in ("fast", "dense") else name) + ".input")
        source.write_bytes(raw)
        encoded = subprocess.check_output(["/usr/bin/zstd", "-q", "-c", *options, str(source)])
        (folder / (name + ".zst")).write_bytes(encoded)
        cases.append({"file": name + ".zst", "input": source.name,
                      "sha256": hashlib.sha256(raw).hexdigest()})
        return encoded
    frame("raw", rng.randbytes(200000), "--content-size", "--no-check")
    frame("run", b"x" * 300000, "--check")
    fast = frame("fast", text, "-1", "--no-content-size")
    dense = frame("dense", text, "-19", "--check")
    assert not fast[4] & 32
    for name, data, error in [
        ("concatenated", dense + fast, "invalidCollection"),
        ("window", fast[:5] + bytes([144]) + fast[6:], "limit"),
        ("truncated", dense[:-6], "invalidCollection"),
    ]:
        (folder / (name + ".zst")).write_bytes(data)
        cases.append({"file": name + ".zst", "error": error})
    (folder / "expected.json").write_text(json.dumps(cases, indent=2) + "\n")


def review_cases(expected):
    member = "collection.anki21"
    with zipfile.ZipFile(OUT / "legacy.apkg") as package:
        raw = package.read(member)

    def write(name, entries, error=None):
        with warnings.catch_warnings(), zipfile.ZipFile(OUT / name, "w", zipfile.ZIP_DEFLATED) as pkg:
            warnings.simplefilter("ignore", UserWarning)
            for key, value in entries:
                pkg.writestr(key, value)
        if error:
            expected["errors"][name] = error

    write("duplicate.apkg", [(member, raw), (member, raw)], "invalidArchive")
    write("slash.apkg", [(member, raw), ("a/b", b"")], "invalidArchive")
    write("short-db.apkg", [(member, raw[:110])], "invalidCollection")
    write("base.apkg", [(member, raw)])
    base = (OUT / "base.apkg").read_bytes()
    (OUT / "base.apkg").unlink()
    cd = base.index(b"PK\x01\x02")
    for name, offset, value in [
        ("bad-deflate", 30 + len(member), b"\xff\xff"),
        ("directory", cd, b"XX"),
        ("encrypted", cd + 8, b"\x01"),
        ("crc", cd + 16, struct.pack("<I", 0)),
        ("declared-size", cd + 24, struct.pack("<I", 128)),
    ]:
        (OUT / (name + ".apkg")).write_bytes(base[:offset] + value + base[offset + len(value):])
        expected["errors"][name + ".apkg"] = "invalidArchive"
    (OUT / "plain.apkg").write_bytes(b"not a ZIP")
    expected["errors"]["plain.apkg"] = "invalidArchive"

    db = sqlite3.connect(":memory:")
    for name, sql in [("missing-table", "DROP TABLE notes"),
                      ("view", "ALTER TABLE notes RENAME TO originals; CREATE VIEW notes AS SELECT * FROM originals"),
                      ("wide-version", "UPDATE col SET ver = 4294967307"),
                      ("empty-col", "DELETE FROM col"),
                      ("double-col", "ALTER TABLE col RENAME TO old_col; CREATE TABLE col AS SELECT * FROM old_col; INSERT INTO col SELECT * FROM old_col"),
                      ("deep-json", """UPDATE col SET models='{"1":'||replace(hex(zeroblob(150000)),'0','[')||replace(hex(zeroblob(150000)),'0',']')||'}'"""),
                      ("ord-outside", None), ("many-decks", None),
                      ("ord-gap", None), ("ord-duplicate", None), ("stable-ids", None)]:
        db.deserialize(raw)
        if sql:
            db.executescript(sql)
        else:
            models = json.loads(db.execute("SELECT models FROM col").fetchone()[0])
            mid = next(k for k, m in models.items() if m["name"] == "Vocabulary")
            if name == "many-decks":
                decks = {str(i): {"id": i, "name": str(i)} for i in range(513)}
                db.execute("UPDATE col SET decks=?", (json.dumps(decks),))
            elif name.startswith("ord"):
                models[mid]["flds"][1]["ord"] = {"ord-gap": 5, "ord-duplicate": 0, "ord-outside": -1}[name]
            else:
                big = 2**53 + 1
                models[str(big)] = dict(models[mid], id=big)
                decks = json.loads(db.execute("SELECT decks FROM col").fetchone()[0])
                decks[str(big)] = {"id": big, "name": "Original"}
                db.execute("UPDATE col SET decks=?", (json.dumps(decks),))
                db.execute("UPDATE cards SET nid=?, odid=? WHERE nid=(SELECT id FROM notes WHERE guid='recija')", (big, big))
                db.execute("UPDATE notes SET id=?, mid=? WHERE guid='recija'", (big, big))
                db.execute("UPDATE notes SET flds=CAST(x'626164ff' AS TEXT)||char(31)||'text' WHERE guid='reciar'")
                db.execute("UPDATE cards SET odid=999 WHERE nid=(SELECT id FROM notes WHERE guid='reciar')")
            db.execute("UPDATE col SET models=?", (json.dumps(models),))
        db.commit()
        code = None if name == "stable-ids" else ({"wide-version":"unsupportedVersion", "empty-col":"unsupportedVersion", "double-col":"unsupportedVersion", "many-decks":"limit"}.get(name, "invalidCollection"))
        write(name + ".apkg", [(member, db.serialize())], code)

    with zipfile.ZipFile(OUT / "modern.apkg") as pkg:
        modern = bytearray(subprocess.check_output(["/usr/bin/zstd", "-dc"], input=pkg.read("collection.anki21b")))
    modern[18:20] = b"\x01\x01"
    db.deserialize(modern)
    db.create_collation("unicase", lambda a, b: (a > b) - (a < b))
    db.execute("UPDATE notes SET flds='COLLATE unicase'||char(31)||'text' WHERE guid='reciar'")
    for i in range(64):
        db.execute(f"CREATE TABLE padding{i} (identifier INTEGER PRIMARY KEY, additional_text TEXT)")
    db.commit()
    image = db.serialize()
    assert image[100] == 5  # sqlite_master starts on an interior page.
    write("interior.apkg", [("meta", bytes([8, 3])), ("collection.anki21b",
          subprocess.check_output(["/usr/bin/zstd", "-qc"], input=image))])
    db.close()
    for name, content, fields in [
        ("pipe.txt", "# separator:Pipe\n#guid column: 1\nsource|bonjour|hello\n", [["bonjour", "hello"]]),
        ("space-separator.txt", "#separator: \r\npomme apple\n", [["pomme", "apple"]]),
        ("tab-separator.txt", "#separator:\t\npomme\tapple\n", [["pomme", "apple"]]),
        ("literal-separator.txt", "#separator:,\npomme,apple\n", [["pomme", "apple"]]),
        ("quotes.tsv", '5" screen\tHe said "hi"\n', [['5" screen', 'He said "hi"']]),
        ("empty-guid.tsv", "#guid column:1\n\tcat\tanimal\n", [["cat","animal"]]),
        ("ragged.tsv", "#separator:tab \na\tb\nc\nd\te\tf\n", [["a","b"],["c"],["d","e","f"]]),
    ]:
        (OUT / name).write_text(content)
        expected["text"][name] = fields
    (OUT / "one.txt").write_text("word\nanother\n")
    expected["errors"]["one.txt"] = "needsTwoColumns"
    (OUT / "override.txt").write_text("#separator:comma\n#html:false\n<b>cat</b>;animal\n")


def main():
    if version("anki") != "26.11":
        raise SystemExit("Fixture exports require anki==26.11")
    with tempfile.TemporaryDirectory(dir=os.environ["TMPDIR"]) as folder:
        packages(Path(folder))
        mixed_vocabulary(Path(folder))
    damaged()
    (OUT / "quoted.csv").write_bytes(
        '\ufeff#separator:Comma\r\n#html:false\r\n"bonjour, ami","hello\nfriend"\r\n'
        '"cœur","a ""heart"""\r\n'.encode())
    (OUT / "literal.tsv").write_text("a < b\tless than\n日\tsun\n", encoding="utf-8")
    (OUT / "bad-quote.csv").write_text('word,"unfinished', encoding="utf-8")
    (OUT / "encoding.tsv").write_bytes(b"word\t\xff")
    (OUT / "large-field.tsv").write_bytes(b"a" * 65537 + b"\tmeaning")
    # Only the extension identifies a whole-collection backup on this route.
    (OUT / "backup.colpkg").write_bytes(b"")
    # Expectations describe the learner's content independently of Anki's
    # clock-based ids and the database traversal order on each platform.
    expected = {
        "packages": ["legacy.apkg", "modern.apkg", "legacy-anki2.apkg"],
        "cardsByGuid": {
            "recija": {"word": "ねこ", "meaning": "кошка", "example": "ねこがいます。",
                       "sections": ["Reader::Japanese"]},
            "reciar": {"word": "كتاب", "meaning": "livre", "sections": ["Reader::Arabic"]},
            "recide": {"word": "Haus", "meaning": "house",
                       "sections": ["Reader", "Reader::Japanese"]},
        },
        "skipped": {"cloze": 2, "emptyAfterMedia": 1, "emptyRequired": 0, "mediaReferences": 2},
        "text": {"quoted.csv": [["bonjour, ami", "hello\nfriend"], ["cœur", 'a "heart"']],
                 "literal.tsv": [["a < b", "less than"], ["日", "sun"]]},
        "errors": {"unknown-version.apkg": "unsupportedVersion",
                   "bad-zstd.apkg": "invalidCollection", "truncated.apkg": "invalidArchive",
                   "missing-collection.apkg": "missingCollection",
                   "bad-quote.csv": "invalidQuoting", "new-schema.apkg": "unsupportedVersion",
                   "encoding.tsv": "invalidEncoding", "large-field.tsv": "limit",
                   "backup.colpkg": "collectionBackup"},
    }
    review_cases(expected)
    conformance()
    (OUT / "expected.json").write_text(json.dumps(expected, ensure_ascii=False, indent=2)
                                       + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
