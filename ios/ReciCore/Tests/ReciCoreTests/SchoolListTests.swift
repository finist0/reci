import Foundation
import XCTest
@testable import ReciCore

// Word lists for a lesson over tests/school-lists.json, the cases web school-list.test.mjs runs.
final class SchoolListTests: XCTestCase {
    private let fx = Fixtures.json("tests/school-lists.json") as! [String: Any]
    private lazy var deck: Deck = {
        let d = self.fx["deck"] as! [String: String]
        return Deck(id: d["id"]!, target: d["target"]!, native: d["native"]!, words: "", grammar: "")
    }()
    private lazy var words = decode(fx["words"] as! [[String: Any]])
    private lazy var index = SchoolList.dictionaryIndex(words, deck.target)

    private func decode(_ cards: [[String: Any]]) -> [Word] {
        try! Word.decode(JSONSerialization.data(withJSONObject: cards), deck: deck)
    }
    private func rowsOf(_ text: String) -> [SchoolList.Row] {
        SchoolList.rowsOf(SchoolList.splitWords(text, deck.target), index, deck.target)
    }
    // A row of the fixture: [word, meanings, example, example translation, origin].
    private func row(_ r: [Any]) -> SchoolList.Row {
        SchoolList.Row(word: r[0] as! String, meanings: r[1] as! [String], example: r[2] as! String, exampleTr: r[3] as! String,
                       origin: SchoolList.Origin(rawValue: r[4] as! String)!)
    }

    func testAPastedTextPartsIntoWordsAndADashOrATabGivesAWordItsTranslation() {
        for c in fx["split"] as! [[Any]] {
            let expected = (c[2] as! [[Any]]).map { SchoolList.Entry(word: $0[0] as! String, meanings: $0[1] as! [String]) }
            XCTAssertEqual(SchoolList.splitWords(c[1] as! String, c[0] as! String), expected, c[1] as! String)
        }
    }

    func testAWordTakesTheFirstCardOfOurDictionaryWithItsHeadwordAndATypedTranslationWins() {
        for c in fx["rows"] as! [[String: Any]] {
            XCTAssertEqual(rowsOf(c["text"] as! String), (c["rows"] as! [[Any]]).map { row($0) }, c["text"] as! String)
        }
    }

    func testTheStarredCardsBecomeRowsAPrivateOneWithItsNoteAndTheComparisonsAreSkipped() {
        let f = fx["favourites"] as! [String: Any]
        let byKey = Dictionary(words.map { ($0.key, $0) }, uniquingKeysWith: { a, _ in a })
        let favourites = (f["items"] as! [[String: Any]]).map { item -> Word in
            guard let p = item["private"] as? [String: Any] else { return byKey[item["key"] as! String]! }
            let card = LibraryCard(id: "I:" + (p["cyr"] as! String), translation: deck.native, word: p["cyr"] as! String,
                                   meaning: (p["meanings"] as! [String]).joined(separator: "; "), example: p["example"] as! String,
                                   gloss: p["exampleTr"] as! String, note: p["note"] as! String, progress: nil, sections: [])
            return Word(card: card, pair: deck.pair)
        }
        let (rows, skipped) = SchoolList.favouriteRows(favourites), expected = f["expect"] as! [[Any]]
        XCTAssertEqual(rows, expected.map { r in
            var out = row(r)
            out.note = r[5] as! String
            return out
        })
        XCTAssertEqual(skipped, f["skipped"] as! Int)
    }

    func testRowsAddedToADraftSkipTheWordsItHas() {
        let m = fx["merge"] as! [String: Any]
        let merged = SchoolList.merge(rowsOf(m["draft"] as! String), rowsOf(m["added"] as! String), deck.target)
        XCTAssertEqual(merged.map(\.word), m["words"] as! [String])
    }

    func testATranslationTypedIntoARowPartsItsSensesBySemicolons() {
        let first = rowsOf("nepoznato")[0]
        for c in fx["retyped"] as! [[Any]] {
            let next = SchoolList.retyped(first, c[0] as! String)
            XCTAssertEqual(next.meanings, c[1] as! [String], c[0] as! String)
            XCTAssertEqual(next.origin.rawValue, c[2] as! String, c[0] as! String)
            XCTAssertEqual(next.word, first.word)
        }
        XCTAssertEqual(SchoolList.needsTranslation([first, SchoolList.retyped(first, "x")]), 1)
    }

    func testASavedListIsADeckOfOneSectionWhoseCardsKeepTheirIdentityWhenARowChanges() throws {
        let p = fx["preview"] as! [String: Any], name = p["name"] as! String
        var n = 0
        let rows = rowsOf(p["text"] as! String)
        let preview = SchoolList.previewOf(rows, name: name) { n += 1; return String(n) }
        let cards = preview.cards
        XCTAssertEqual(preview.count, cards.count)
        XCTAssertEqual(cards.map { [$0.guid ?? "", $0.word, $0.meaning, $0.example ?? "", $0.exampleTranslation ?? "", $0.note ?? ""] },
                       p["cards"] as! [[String]])
        XCTAssertTrue(cards.allSatisfy { $0.sections == [AnkiSection(id: "list", name: name)] })

        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let lib = try ImportLibrary(dir: dir)
        try lib.commit(name: name, learned: deck.target, translation: deck.native, preview: preview, family: "list", expected: lib.revision())
        XCTAssertEqual(try lib.sections(deck.target, deck.native).map(\.name), [name])
        XCTAssertEqual(try lib.rows("SELECT source FROM cards ORDER BY rowid").map { $0[0] }, cards.map { "g:" + ($0.guid ?? "") })
        let before = try lib.cards(deck.target)
        XCTAssertEqual(before.map(\.word), rows.map(\.word))

        var edited = rows
        edited[1] = SchoolList.retyped(edited[1], "neznano")
        n = 0
        try lib.commit(name: name, learned: deck.target, translation: deck.native,
                       preview: SchoolList.previewOf(edited, name: name) { n += 1; return String(n) }, family: "list", expected: lib.revision())
        let after = try lib.cards(deck.target)
        XCTAssertEqual(after.map(\.id), before.map(\.id))
        XCTAssertEqual(after[1].meaning, "neznano")
    }

    func testADeckInColumnsShowsEachCardsSensesAndOpensTheDictionaryCardOfItsHeadword() {
        let f = fx["columns"] as! [String: Any]
        let cards = (f["cards"] as! [[String]]).map { c in
            Word(card: LibraryCard(id: c[0], translation: deck.native, word: c[1], meaning: c[2], example: "Један.\nДва.", gloss: "Один.\nДва.", note: "",
                                   progress: nil, sections: []), pair: deck.pair)
        }
        let rows = SchoolList.columnRows(cards), expected = f["rows"] as! [[Any]]
        XCTAssertEqual(rows.map(\.key), expected.map { $0[0] as! String })
        XCTAssertEqual(rows.map(\.word), expected.map { $0[1] as! String })
        XCTAssertEqual(rows.map(\.meanings), expected.map { $0[2] as! [String] })
        XCTAssertEqual(rows.map { SchoolList.cardKey($0, index, deck.target) }, expected.map { $0[3] as! String })
        XCTAssertEqual(rows[0].example, "Један.\nДва.")
        XCTAssertEqual(rows[0].exampleTr, "Один.\nДва.")
    }

    func testAShuffleMovesEveryRowOnce() {
        let f = fx["shuffle"] as! [String: Any]
        var numbers = f["random"] as! [Double]
        XCTAssertEqual(SchoolList.shuffled(f["order"] as! [Int]) { numbers.removeFirst() }, f["expect"] as! [Int])
        XCTAssertEqual(SchoolList.shuffled([]), [])
        XCTAssertEqual(SchoolList.shuffled(Array(0..<50)).sorted(), Array(0..<50))
    }

    func testTheCardsOfASavedListAreFoundByItsFamily() throws {
        Fixtures.loadTables()
        let store = Fixtures.tempStore()
        store.switchDeck("sr-ru")
        let importer = DeckImporter(dir: store.dir)
        let first = try importer.saveList(rowsOf("кућа\nnepoznato - neznano"), name: "К пятнице", pair: deck.pair)
        let second = try importer.saveList(rowsOf("молим"), name: "К субботе", pair: deck.pair)
        let repo = Repo(store: Store(dir: store.dir), words: [])
        XCTAssertEqual(repo.sections(of: first).map(\.name), ["К пятнице"])
        XCTAssertEqual(repo.words(of: first).map(\.cyr), ["кућа", "nepoznato"])
        XCTAssertEqual(repo.words(of: second).map(\.cyr), ["молим"])
        XCTAssertTrue(repo.words(of: "none").isEmpty)
    }

    func testAListIsSavedAsANewPrivateDeckOfThePair() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let importer = DeckImporter(dir: dir)
        let rows = rowsOf("кућа\nnepoznato - neznano")
        try importer.saveList(rows, name: "К пятнице", pair: deck.pair)
        try importer.saveList(rows, name: "К субботе", pair: deck.pair)
        let catalogue = try importer.catalogue()
        XCTAssertEqual(catalogue.families.map { [$0.name, $0.learned, $0.translation] }, [["К пятнице", "sr", "ru"], ["К субботе", "sr", "ru"]])
        let sources = try ImportLibrary(dir: dir).rows("SELECT source FROM cards ORDER BY rowid").map { $0[0] }
        XCTAssertEqual(sources.count, 4)
        XCTAssertTrue(sources.allSatisfy { $0.hasPrefix("g:") })
        XCTAssertEqual(Set(sources).count, 4)
    }
}
