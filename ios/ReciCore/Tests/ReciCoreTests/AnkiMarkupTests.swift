import Foundation
import XCTest
@testable import ReciCore

// The formatting and the links of imported cards, from the notes web/tests/anki-markup.test.mjs
// and AnkiMarkupTest.kt read.
final class AnkiMarkupTests: XCTestCase {
    private let fixture = try! JSONSerialization.jsonObject(with: Data(contentsOf: Fixtures.root.appendingPathComponent("tests/anki/markup.json"))) as! [String: Any]
    private var notes: [[String: Any]] { fixture["notes"] as! [[String: Any]] }
    private var cards: [String: [String: Any]] { fixture["cards"] as! [String: [String: Any]] }
    private var mapping: AnkiMapping {
        let m = (fixture["mapping"] as! [Any]).map { $0 as? Int }
        return AnkiMapping(word: m[0]!, meaning: m[1]!, example: m[2], exampleTranslation: m[3], note: m[4])
    }
    private var source: AnkiSource { deckOf(notes) }
    private func deckOf(_ notes: [[String: Any]]) -> AnkiSource {
        AnkiSource(notes: notes.map { n in
            AnkiNote(guid: n["guid"] as? String, notetypeId: "t", fields: n["fields"] as! [String], sections: [AnkiSection(id: "s", name: "Deck")], noteId: n["id"] as? String)
        }, types: ["t": AnkiType(id: "t", name: "t", fields: fixture["fields"] as! [String])], html: true)
    }

    func testAnImportedCardKeepsBoldItalicLineBreaksListsAndLinksToItsDeck() throws {
        let converted = try AnkiText.map(source, mappings: ["t": mapping]).cards
        XCTAssertEqual(converted.map(\.word), notes.map { AnkiText.umlautPlural(($0["fields"] as! [String])[0]) })
        XCTAssertEqual(Set(converted.map(\.word)), Set(cards.keys))
        for c in converted {
            let want = try XCTUnwrap(cards[c.word])
            XCTAssertEqual(c.meaning, want["meaning"] as? String, c.word)
            XCTAssertEqual(c.note ?? "", want["note"] as? String, c.word)
            XCTAssertEqual(c.example ?? "", want["example"] as? String, c.word)
            let senses = Word.importedSenses(c.meaning)
            XCTAssertEqual(senses.map(\.text), want["senses"] as? [String], c.word)
            XCTAssertEqual(senses.map { AnkiMarkup.plain($0.text) }, want["meanings"] as? [String], c.word)
            XCTAssertEqual(Word.senseLine(c.meaning), (want["meanings"] as! [String]).joined(separator: "; "), c.word)
            XCTAssertEqual(AnkiMarkup.plain(c.note ?? ""), want["plainNote"] as? String, c.word)
            XCTAssertEqual(AnkiMarkup.listed(c.note ?? ""), want["shownNote"] as? String, c.word)
        }
    }

    private func library() throws -> ImportLibrary {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        addTeardownBlock { try FileManager.default.removeItem(at: dir) }
        return try ImportLibrary(dir: dir)
    }

    func testTheSameDeckReadAgainLeavesEveryCardUnchangedANoteItHoldsTwiceIncluded() throws {
        // stan links to a note after it: the first pass over the deck already knows its headword.
        let names = ["Front", "Back", "Example", nil, "Notes"]
        let library = try self.library()
        _ = try library.publish(name: "Deck", learned: "sr", translation: "en", preview: AnkiText.map(source, mappings: ["t": mapping]),
                                family: "F", expected: 0, mapping: ["t": names])
        var comparison = try ImportLibrary.Comparison(library, "F")
        let twice = deckOf(notes + notes.filter { $0["id"] as? String == fixture["repeated"] as? String })
        _ = try AnkiText.map(twice, mappings: ["t": mapping], each: { _, card in try comparison.add(XCTUnwrap(card), names) })
        let result = comparison.finish()
        XCTAssertEqual("\(result.direction)", "same")
        XCTAssertEqual([result.added, result.changed, result.unchanged], [0, 0, notes.count])
    }

    func testTheFormattingOfATextDoesNotChangeTheDirectionAStoredDeckTeaches() throws {
        let updates = fixture["updates"] as! [String: Any]
        func preview(_ rows: [[String]], _ each: (AnkiCard) throws -> Void = { _ in }) throws -> AnkiPreview {
            let source = AnkiSource(notes: rows.map { AnkiNote(guid: $0[0], notetypeId: "t", fields: Array($0.dropFirst()), sections: [AnkiSection(id: "s", name: "Deck")]) },
                                    types: ["t": AnkiType(id: "t", name: "t", fields: ["1", "2"])], html: true)
            return try AnkiText.map(source, mappings: ["t": AnkiMapping(word: 0, meaning: 1)], each: { _, card in try each(XCTUnwrap(card)) })
        }
        let library = try self.library()
        for (i, c) in (updates["cases"] as! [[String: Any]]).enumerated() {
            let stored = (c["stored"] ?? updates["stored"]) as! [[String]]
            let names = c["names"] as? [[String]] ?? [["Front", "Back"], ["Word", "Meaning"]]
            // The stored texts are those of the fixture, not as this version reads them.
            var cards = [AnkiCard]()
            var older = try preview(stored) { card in
                var old = card
                (old.word, old.meaning) = (stored[cards.count][1], stored[cards.count][2])
                cards.append(old)
            }
            older.replay = { [cards] each in for card in cards { try each(card, nil) } }
            _ = try library.publish(name: "Deck \(i)", learned: "sr", translation: "en", preview: older, family: "F\(i)",
                                    expected: library.revision(), mapping: ["t": names[0]])
            var comparison = try ImportLibrary.Comparison(library, "F\(i)")
            let front = c["front"] as! [String], back = c["back"] as! [String]
            _ = try preview(stored.indices.map { [stored[$0][0], front[$0], back[$0]] }) { try comparison.add($0, names[1]) }
            let result = comparison.finish()
            XCTAssertEqual("\(result.direction)", c["direction"] as? String, "\(c)")
            if let counts = c["counts"] as? [Int] { XCTAssertEqual([result.added, result.changed, result.unchanged], counts, "\(c)") }
        }
    }

    func testAFieldWithoutFormattingIsStoredAsBeforeAndOneWithoutANoteIdStaysPlain() throws {
        // The reader's own control characters never come in from a deck, not even as references.
        XCTAssertEqual(try AnkiText.richField("a\u{2}b&#6;c&#x1f;d\u{10}e<b>f</b>"), "abcde\u{2}f\u{3}")
        for s in ["kuća", "a, b; c", "one<br>two&nbsp;three", "<div>x</div>\n\n<p>  y  </p>", " [x] {y} "] {
            XCTAssertEqual(try AnkiText.richField(s), try AnkiText.clean(s, html: true), s)
        }
        // The text identity of notes without ids must not change (ImportLibrary.sourceKey).
        let anonymous = try XCTUnwrap(notes.first { $0["id"] as? String == nil })["fields"] as! [String]
        let card = try XCTUnwrap(cards[anonymous[0]])
        XCTAssertEqual(card["meaning"] as? String, try AnkiText.clean(anonymous[1], html: true))
        XCTAssertEqual(card["note"] as? String, try AnkiText.clean(anonymous[3], html: true))
        // The examples keep none of these marks: their bold is the studied word, marked as "[x]".
        for c in try AnkiText.map(source, mappings: ["t": mapping]).cards {
            XCTAssertEqual(AnkiMarkup.plain(c.example ?? ""), c.example ?? "")
        }
    }

    func testAStoredTextWithTheControlCharactersOfItsDeckIsRead() {
        for o in fixture["stored"] as! [[String: Any]] {
            XCTAssertEqual(Word.importedSenses(o["text"] as! String).map(\.text), o["senses"] as? [String], "\(o)")
        }
    }

    func testALineOfACardSplitsIntoItsRunsOfTextStyleAndLink() {
        for o in fixture["runs"] as! [[String: Any]] {
            let line = o["line"] as! String
            let want = (o["runs"] as! [[String: Any]]).map { r in
                AnkiMarkup.Run(text: r["text"] as! String, bold: r["bold"] as? Bool ?? false, italic: r["italic"] as? Bool ?? false, link: r["link"] as? String)
            }
            XCTAssertEqual(AnkiMarkup.runs(line), want, line)
        }
    }

    func testALinkOrAWordOfAnExampleOpensTheCardOfTheSameDeckItIsTheHeadwordOf() {
        func word(_ key: String, _ cyr: String, _ family: String) -> Word {
            Word(card: LibraryCard(id: key, translation: "en", word: cyr, meaning: "", example: "", gloss: "", note: "", progress: nil, sections: [], family: family),
                 pair: LanguagePair(learned: "sr", translation: "en"))
        }
        let words = notes.map { ($0["fields"] as! [String])[0] }.map { word("I:" + $0, $0, "F") }
            + (fixture["otherDeck"] as! [String]).map { word("I:G-" + $0, $0, "G") }
        let index = ImportedIndex(words, lang: "sr")
        for o in fixture["open"] as! [[String: Any]] {
            XCTAssertEqual(index.open(o["family"] as? String, o["word"] as! String, except: o["self"] as! String), o["opens"] as? String, "\(o)")
        }
        for e in fixture["examples"] as! [[String: Any]] {
            let text = e["text"] as! String
            let got = AnkiMarkup.words(text).compactMap { t in index.open("F", t.word, except: e["self"] as! String).map { [t.word, $0] } }
            XCTAssertEqual(got, e["opens"] as! [[String]], text)
        }
        for e in fixture["words"] as! [[String: Any]] {
            XCTAssertEqual(AnkiMarkup.words(e["text"] as! String).map(\.word), e["words"] as! [String])
        }
    }
}
