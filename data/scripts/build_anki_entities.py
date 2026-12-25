"""Generate the import readers' offline HTML character reference tables.

Run with Python 3.12. The source is the HTML5 table from Python's html.entities.
Embedding the same data lets each reader clean fields without an app context.
"""

from html.entities import html5
from pathlib import Path
from textwrap import wrap

ROOT = Path(__file__).resolve().parents[2]
pairs = (
    name[:-1] + "=" + "+".join(format(ord(c), "x") for c in value)
    for name, value in sorted(html5.items()) if name.endswith(";")
)
table = "\n".join(wrap(" ".join(pairs), width=110, break_long_words=False))
credit = "// Python HTML5 character references. See data/scripts/build_anki_entities.py.\n"

js = """export const entities = new Map(`
TABLE
`.trim().split(/\\s+/).map(entry => {
    const [name, hex] = entry.split("=");
    return [name, String.fromCodePoint(...hex.split("+").map(n => parseInt(n, 16)))];
}));
"""
kt = '''package org.kostja.reci.data

internal object AnkiEntities {
    private const val table = """
TABLE
"""
    val named by lazy {
        table.trim().split(Regex("""\\s+""")).associate { entry ->
            val (name, hex) = entry.split('=')
            name to buildString { hex.split('+').forEach { appendCodePoint(it.toInt(16)) } }
        }
    }
}
'''
swift = '''enum AnkiEntities {
    private static let table = """
TABLE
"""
    static let named: [String: String] = Dictionary(uniqueKeysWithValues: table.split(whereSeparator: { $0.isWhitespace }).map { entry in
        let pair = entry.split(separator: "=")
        let scalars = pair[1].split(separator: "+").map { UnicodeScalar(UInt32($0, radix: 16)!)! }
        return (String(pair[0]), String(String.UnicodeScalarView(scalars)))
    })
}
'''
for path, template in [
    ("web/v225/anki/anki-entities.js", js),
    ("app/app/src/main/java/org/kostja/reci/data/AnkiEntities.kt", kt),
    ("ios/ReciCore/Sources/ReciCore/AnkiEntities.swift", swift),
]:
    (ROOT / path).write_text(credit + template.replace("TABLE", table), encoding="utf-8")
