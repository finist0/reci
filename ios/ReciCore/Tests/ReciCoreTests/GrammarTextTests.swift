import Foundation
import XCTest
@testable import ReciCore

// The text of the reference by tests/grammar-text.json, as GrammarTextTest.kt and web/tests/grammar.test.mjs.
final class GrammarTextTests: XCTestCase {
    private struct Piece: Decodable {
        let k: String
        let t: String
        let b: Bool?
    }

    private struct TextCase: Decodable {
        let name, target, native: String
        let latin: Bool
        let accent: Int
        let keep: Bool
        let input: String
        let out: [Piece]
        enum CodingKeys: String, CodingKey { case name, target, native, latin, accent, keep, input = "in", out }
    }

    private struct ExCase: Decodable {
        let name, target, native: String
        let latin: Bool
        let accent: Int
        let keep: Bool
        let block: GrammarBlock
        let first, second, say: String
    }

    private struct TitleCase: Decodable {
        let name, target, native: String
        let latin: Bool
        let accent: Int
        let keep: Bool
        let input: String
        let out: String
        enum CodingKeys: String, CodingKey { case name, target, native, latin, accent, keep, input = "in", out }
    }

    private struct Fixture: Decodable {
        let text: [TextCase]
        let ex: [ExCase]
        let title: [TitleCase]
    }

    private static let fixture = try! JSONDecoder().decode(
        Fixture.self, from: Data(contentsOf: Fixtures.root.appendingPathComponent("tests/grammar-text.json")))

    override func setUp() {
        Fixtures.loadTables()
    }

    // A segment as one line, so that a whole text compares at once and a failure shows it all.
    private func line(_ s: Grammar.Segment) -> String { "\(s.kind.rawValue)|\(s.text)|\(s.bold)" }
    private func line(_ p: Piece) -> String { "\(p.k)|\(p.t)|\(p.b ?? false)" }

    func testEveryTextCaseOfTheFixture() {
        XCTAssertFalse(Self.fixture.text.isEmpty)
        for c in Self.fixture.text {
            let got = Grammar.segments(c.input, target: c.target, native: c.native, latin: c.latin, accentMode: c.accent, keep: c.keep)
            XCTAssertEqual(got.map { line($0) }, c.out.map { line($0) }, c.name)
        }
    }

    func testEveryExampleCaseOfTheFixture() {
        XCTAssertFalse(Self.fixture.ex.isEmpty)
        for c in Self.fixture.ex {
            let lines = Grammar.exLines(c.block, target: c.target, native: c.native, latin: c.latin, accentMode: c.accent, keep: c.keep)
            XCTAssertEqual(lines.first, c.first, c.name)
            XCTAssertEqual(lines.second, c.second, c.name)
            XCTAssertEqual(Grammar.say(c.block, target: c.target), c.say, c.name)
        }
    }

    func testEveryTitleCaseOfTheFixture() {
        XCTAssertFalse(Self.fixture.title.isEmpty)
        for c in Self.fixture.title {
            let got = Grammar.title(c.input, target: c.target, native: c.native, latin: c.latin, accentMode: c.accent, keep: c.keep)
            XCTAssertEqual(got, c.out, c.name)
        }
    }

    func testOnlyTheStressTopicKeepsItsMarks() {
        XCTAssertTrue(Grammar.keeps("stress"))
        XCTAssertFalse(Grammar.keeps("cases"))
        XCTAssertFalse(Grammar.keeps(""))
    }

    func testAnExampleReadsTheFieldsOfItsDeckOnly() throws {
        let b = try JSONDecoder().decode(GrammarBlock.self, from: Data(#"{"type": "ex", "sr": "С", "ru": "Р", "en": "E"}"#.utf8))
        XCTAssertEqual(b.line("sr"), "С")
        XCTAssertEqual(b.line("ru"), "Р")
        XCTAssertEqual(b.line("en"), "E")
        XCTAssertNil(b.line("de"))
        XCTAssertEqual(Grammar.exLines(b, target: "ru", native: "en", latin: false, accentMode: 0, keep: false).first, "Р")
        XCTAssertEqual(Grammar.exLines(b, target: "ru", native: "en", latin: false, accentMode: 0, keep: false).second, "E")
    }

    // The settings and the deck in use reach the functions.
    func testThePrefsShowTheReferenceOfTheirDeck() throws {
        var p = Prefs()
        p.deckId = "sr-ru"
        p.latinFirst = true
        p.accentMode = 2
        XCTAssertEqual(p.refSegments("Слово {ку̏ћа}").map(\.text), ["Слово ", "kuća"])
        XCTAssertEqual(p.refSegments("{ку̏ћа}", keep: true).map(\.text), ["kȕća"])
        XCTAssertEqual(p.refTitle("**Падежи**"), "Падежи")
        let ex = try JSONDecoder().decode(GrammarBlock.self, from: Data(#"{"type": "ex", "sr": "[Ку̏ћа] је ту.", "ru": "Дом здесь.", "en": "The house is here."}"#.utf8))
        XCTAssertEqual(p.refEx(ex).first, "[Kuća] je tu.")
        XCTAssertEqual(p.refEx(ex).second, "Дом здесь.")
        XCTAssertEqual(p.refSay(ex), "Кућа је ту.")

        p.deckId = "sr-en"
        XCTAssertEqual(p.deck.id, "sr-en")
        XCTAssertEqual(p.refEx(ex).second, "The house is here.")
        XCTAssertEqual(p.refSegments("Ђ ђ {ђак}").map(\.text), ["Ђ ђ ", "đak"], "the letter table stays Cyrillic")

        p.deckId = "ru-sr"
        p.accentMode = 0
        XCTAssertEqual(p.refTitle("Глагол {бы́ть}"), "Glagol бы́ть")
        let ru = try JSONDecoder().decode(GrammarBlock.self, from: Data(#"{"type": "ex", "ru": "Я [чита́ю].", "sr": "Ја читам."}"#.utf8))
        XCTAssertEqual(p.refEx(ru).first, "Я [чита́ю].")
        XCTAssertEqual(p.refEx(ru).second, "Ja čitam.")
        XCTAssertEqual(p.refSay(ru), "Я читаю.", "read out in the script of the language learned")
    }

    // Every text of every reference the app carries.
    private func references() throws -> [(Deck, [GrammarTopic])] {
        try Decks.all.filter { !$0.grammar.isEmpty }.map { d in
            (d, try JSONDecoder().decode([GrammarTopic].self, from: Data(contentsOf: Fixtures.assets.appendingPathComponent(d.grammar))))
        }
    }

    private func texts(_ t: GrammarTopic) -> [String] {
        var out = [t.title, t.group]
        for b in t.blocks {
            if let text = b.text { out.append(text) }
            out += b.items ?? []
            out += b.head ?? []
            for row in b.rows ?? [] { out += row }
        }
        return out
    }

    func testTheExamplesOfEachReferenceHaveBothLinesOfItsDeck() throws {
        let refs = try references()
        XCTAssertFalse(refs.isEmpty)
        for (d, topics) in refs {
            for t in topics {
                for b in t.blocks where b.type == "ex" {
                    let lines = Grammar.exLines(b, target: d.target, native: d.native, latin: false, accentMode: 0, keep: false)
                    XCTAssertFalse(lines.first.isEmpty, "\(d.id) \(t.id): \(b)")
                    XCTAssertFalse(lines.second.isEmpty, "\(d.id) \(t.id): \(b)")
                    XCTAssertFalse(Grammar.say(b, target: d.target).contains("["), "\(d.id) \(t.id)")
                }
            }
        }
    }

    // In Latin letters no Cyrillic is left in what a Serbian reference quotes in braces.
    func testSerbianInBracesTurnsLatinInEveryReference() throws {
        let has = { (s: String) in s.unicodeScalars.contains { (0x400...0x4FF).contains($0.value) } }
        for (d, topics) in try references() where d.target == "sr" {
            for t in topics {
                for s in texts(t) {
                    let segs = Grammar.segments(s, target: d.target, native: d.native, latin: true, accentMode: 0, keep: false)
                    for seg in segs where seg.kind != .p { XCTAssertFalse(has(seg.text), "\(d.id) \(t.id): \(s)") }
                }
                for b in t.blocks where b.type == "ex" {
                    let first = Grammar.exLines(b, target: d.target, native: d.native, latin: true, accentMode: 0, keep: false).first
                    XCTAssertFalse(has(first), "\(d.id) \(t.id): \(first)")
                }
            }
        }
    }
}
