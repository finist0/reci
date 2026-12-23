import Foundation
import XCTest
@testable import ReciCore

// The word index of a deck, by tests/word-index.json, which WordIndexTest.kt and
// web/tests/word-index.test.mjs run too, and the indexes the app carries.
final class WordIndexTests: XCTestCase {
    private static let fixture = Fixtures.json("tests/word-index.json") as! [String: Any]
    private static let forms = try! WordIndex.FormData.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms.json")))

    override class func setUp() {
        super.setUp()
        Fixtures.loadTables()
    }

    private struct Case {
        let deck: Deck
        let cards: [Word]
        let table: WordIndex.Table?
        let index: String
        let lookups: [[Any]]
    }

    private func cases() -> [Case] {
        (Self.fixture["cases"] as! [[String: Any]]).map { c in
            let d = c["deck"] as! [String: String]
            let deck = Deck(id: d["id"]!, target: d["target"]!, native: d["native"]!, words: "", grammar: "")
            let cards = try! Word.decode(JSONSerialization.data(withJSONObject: c["cards"]!), deck: deck)
            let table = (c["table"] as? [String: [String]]).map { t in
                WordIndex.readTable(t.map { "\($0.key)\t\($0.value.joined(separator: " "))" }.joined(separator: "\n"), target: deck.target)
            }
            return Case(deck: deck, cards: cards, table: table, index: c["index"] as! String, lookups: c["lookups"] as! [[Any]])
        }
    }

    func testTheCardsOfEachCaseMakeItsIndex() {
        for c in cases() {
            let ix = WordIndex.build(c.deck, c.cards, forms: c.deck.target == "sr" ? Self.forms : nil, table: c.table)
            XCTAssertEqual(WordIndex.write(ix), c.index, c.deck.id)
        }
    }

    func testAnIndexReadFromItsFileGivesTheCardsOfEachWord() {
        for c in cases() {
            guard let ix = WordIndex.read(c.index, deck: c.deck) else { return XCTFail("\(c.deck.id) not read") }
            XCTAssertEqual(WordIndex.write(ix), c.index, "written back as read")
            let by = WordIndex.lookup(ix)
            for l in c.lookups {
                let words = l[0] as! [String]
                XCTAssertEqual(WordIndex.resolve(ix, by, words, self: l[1] as! String), l[2] as! [String: [String]], "\(c.deck.id): \(words)")
            }
        }
    }

    func testAFileOfAnotherVersionLanguageOrDeckIsNotRead() {
        let c = cases()[0]
        XCTAssertNil(WordIndex.read(c.index.replacingOccurrences(of: "reci-index 2", with: "reci-index 0"), deck: c.deck))
        var other = c.deck
        other.id = "xx-yy"
        XCTAssertNil(WordIndex.read(c.index, deck: other))
        XCTAssertNil(WordIndex.read(c.index, deck: cases()[1].deck))
    }

    // The decks that teach the same language share a file: the first deck whole, how the second
    // differs from it, and each deck reads its own index from it.
    func testTheDecksOfALanguageShareAFile() throws {
        let shared = Self.fixture["shared"] as! [String: Any]
        let file = shared["file"] as! String
        let decks = (shared["decks"] as! [[String: String]]).map { Deck(id: $0["id"]!, target: $0["target"]!, native: $0["native"]!, words: "", grammar: "") }
        let cards = shared["cards"] as! [Any]
        let ixs = try decks.enumerated().map { i, d in
            WordIndex.build(d, try Word.decode(JSONSerialization.data(withJSONObject: cards[i]), deck: d), forms: Self.forms, table: nil)
        }
        XCTAssertEqual(WordIndex.writeAll(ixs), file)
        for (d, ix) in zip(decks, ixs) { XCTAssertEqual(WordIndex.read(file, deck: d), ix, d.id) }
        var other = decks[0]
        other.id = "sr-xx"
        XCTAssertNil(WordIndex.read(file, deck: other))
    }

    // Without the forms made, the index finds what the lookup made on the device finds.
    func testWithoutTheFormsMadeTheIndexFindsWhatLemmasFinds() {
        for c in cases() {
            let nouns = c.deck.target == "sr" ? Self.forms.nouns : nil
            let ix = WordIndex.build(c.deck, c.cards, forms: nouns.map { WordIndex.FormData(nouns: $0, adjectives: nil, verbs: nil) }, table: nil)
            let by = WordIndex.lookup(ix)
            let lem = Lemmas.prepare(c.cards, target: c.deck.target, data: nouns)
            for l in c.lookups {
                let words = l[0] as! [String], own = l[1] as! String
                XCTAssertEqual(WordIndex.resolve(ix, by, words, self: own), Lemmas.resolve(lem, words, self: own), "\(c.deck.id): \(words)")
            }
        }
    }

    // The index of each deck the app carries, made by the build (data/scripts/build_index.mjs) in a
    // file per language learned, is what the app makes of the same cards: the rule is the same here
    // and in the build.
    func testTheIndexOfEachDeckTheAppCarriesIsWhatTheAppMakes() throws {
        let ru = WordIndex.readTable(try String(contentsOf: Fixtures.root.appendingPathComponent("data/ru-forms.tsv"), encoding: .utf8), target: "ru")
        let decks = try JSONSerialization.jsonObject(with: Data(contentsOf: Fixtures.assets.appendingPathComponent("decks.json"))) as! [[String: Any]]
        for target in ["sr", "ru"] {
            let ds = decks.filter { $0["target"] as? String == target }.map { (Decks.deck($0["id"] as! String), $0["words"] as! String) }
            let ixs = try ds.map { d, file in
                let cards = try Word.decode(Data(contentsOf: Fixtures.assets.appendingPathComponent(file)), deck: d)
                return WordIndex.build(d, cards, forms: target == "sr" ? Self.forms : nil, table: target == "ru" ? ru : nil)
            }
            let shipped = try String(contentsOf: Fixtures.assets.appendingPathComponent("index-\(target).txt"), encoding: .utf8)
            XCTAssertEqual(WordIndex.writeAll(ixs), shipped, target)
            for ((d, _), ix) in zip(ds, ixs) { XCTAssertEqual(WordIndex.read(shipped, deck: d), ix, d.id) }
        }
    }

    // The Finder, read in one pass, finds what the index read from the same file finds: for every
    // headword and form of every deck the app carries, with what it is a word of, and for the
    // cases and the shared file.
    func testTheFinderFindsWhatTheIndexFinds() throws {
        func same(_ text: String, _ d: Deck, _ more: [String] = []) {
            guard let ix = WordIndex.read(text, deck: d), let f = WordIndex.finder(text, deck: d) else { return XCTFail("\(d.id) not read") }
            XCTAssertEqual(f.keys, ix.cards.map(\.key), d.id)
            let by = WordIndex.lookup(ix)
            var words = Array(by.keys) + more
            words += ix.cards.map(\.key)
            for k in by.keys where f.cards(k) != Array(Set(by[k]!)).sorted() { return XCTFail("\(d.id): \(k)") }
            // The forms of a headword, homonyms together, as the search takes them.
            for (h, cs) in Dictionary(grouping: ix.cards, by: \.head) where Set(f.forms(h)) != Set(cs.flatMap(\.forms)) {
                return XCTFail("\(d.id): forms of \(h)")
            }
            for w in words {
                XCTAssertEqual(f.resolve([w]), WordIndex.resolve(ix, by, [w]), "\(d.id): \(w)")
            }
            // A word of a card opens nothing on that card.
            for c in ix.cards.prefix(200) {
                XCTAssertEqual(f.resolve(c.forms + [c.head], self: c.key), WordIndex.resolve(ix, by, c.forms + [c.head], self: c.key), "\(d.id): \(c.key)")
            }
        }
        let decks = try JSONSerialization.jsonObject(with: Data(contentsOf: Fixtures.assets.appendingPathComponent("decks.json"))) as! [[String: Any]]
        for o in decks {
            let d = Decks.deck(o["id"] as! String)
            same(try String(contentsOf: Fixtures.assets.appendingPathComponent("index-\(d.target).txt"), encoding: .utf8), d, ["", "нема", "xyz"])
        }
        for c in cases() {
            same(c.index, c.deck)
            for l in c.lookups {
                let words = l[0] as! [String], own = l[1] as! String
                XCTAssertEqual(WordIndex.finder(c.index, deck: c.deck)!.resolve(words, self: own), l[2] as! [String: [String]], "\(c.deck.id): \(words)")
            }
        }
        let shared = Self.fixture["shared"] as! [String: Any]
        for o in shared["decks"] as! [[String: String]] {
            same(shared["file"] as! String, Deck(id: o["id"]!, target: o["target"]!, native: o["native"]!, words: "", grammar: ""))
        }
        // Not read: another version, language or deck.
        let c = cases()[0]
        XCTAssertNil(WordIndex.finder(c.index.replacingOccurrences(of: "reci-index 2", with: "reci-index 0"), deck: c.deck))
        var other = c.deck
        other.id = "xx-yy"
        XCTAssertNil(WordIndex.finder(c.index, deck: other))
        XCTAssertNil(WordIndex.finder(c.index, deck: cases()[1].deck))
    }

    // A word derived from a noun of a deck opens the card of the noun when it has none of its own:
    // "дьявольский" on a card opens "дьявол". tests/word-index.json "carried", looked up as the app
    // looks up, in the finder of the index it carries.
    func testADerivedWordOpensTheCardOfItsNounInTheIndexTheAppCarries() throws {
        let carried = Self.fixture["carried"] as! [String: Any]
        for l in carried["lookups"] as! [[String: Any]] {
            let d = Decks.deck(l["deck"] as! String)
            let text = try String(contentsOf: Fixtures.assets.appendingPathComponent("index-\(d.target).txt"), encoding: .utf8)
            guard let f = WordIndex.finder(text, deck: d) else { return XCTFail("\(d.id) not read") }
            XCTAssertEqual(f.resolve(l["words"] as! [String]), l["want"] as! [String: [String]], d.id)
        }
    }
}
