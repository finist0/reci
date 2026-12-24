import Foundation
import XCTest
@testable import ReciCore

// The stored tables of pronouns and numerals by tests/forms-stored.json and those of Russian words
// by tests/forms-stored-ru.json, which FormsStoredTest.kt and web/tests/forms.test.mjs run too, the
// stored block of assets/forms.json against both Serbian decks and assets/forms-ru.json against the
// Russian one.
final class FormsStoredTests: XCTestCase {
    private static let fixture = Fixtures.json("tests/forms-stored.json") as! [String: Any]
    private static let data = try! Forms.StoredData.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms.json")))
    private static let russian = try! Forms.RussianData.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms-ru.json")))

    // A cell as the fixture writes it: its lines, each the forms and the note, joined by " ~ ",
    // and *n where it spans n columns.
    private func cell(_ c: Forms.StoredCell) -> String {
        let lines = c.lines.isEmpty ? "-" : c.lines.map { $0.note.isEmpty ? $0.text : $0.text + " " + $0.note }.joined(separator: " ~ ")
        return lines + (c.span > 1 ? " *\(c.span)" : "")
    }

    // A table as the fixture writes it: a line for a section, with the kind of its labels in the
    // Russian one, then a line for each row.
    private func shown(_ tb: Forms.StoredTable, labels: Bool) -> [String] {
        tb.sections.flatMap { s in
            let head = s.head.isEmpty ? "-" : s.head.joined(separator: ", ")
            let title = "\(s.id) | \(s.title ?? "-") | \(head)" + (labels ? " | \(s.labels)" : "")
            return [title] + s.rows.map { r in "\(r.label): " + r.cells.map(cell).joined(separator: " | ") }
        }
    }

    private func check(_ fixture: [String: Any], labels: Bool, table: ([String: String]) -> Forms.StoredTable?) {
        for c in fixture["tables"] as! [[String: Any]] {
            let card = c["card"] as! [String: String]
            let cyr = card["cyr"]!
            let tb = table(card)
            XCTAssertEqual(tb.map { shown($0, labels: labels) }, c["table"] as? [String], cyr)
            XCTAssertEqual(tb?.note.map { "\($0.id): \($0.example)" }, c["note"] as? String, cyr)
        }
    }

    func testEachCardOfTheFixtureGetsItsStoredTableAndRemark() {
        check(Self.fixture, labels: false) { Forms.pronounTable(pos: $0["pos"]!, cyr: $0["cyr"]!, data: Self.data) }
    }

    func testEachRussianCardOfTheFixtureGetsItsStoredTableAndRemark() {
        check(Fixtures.json("tests/forms-stored-ru.json") as! [String: Any], labels: true) {
            Forms.russianTable(key: $0["key"]!, inf: $0["acc"]!, data: Self.russian)
        }
    }

    func testARussianCardKnowsItsTableByTheListOfTheWordsAlone() throws {
        let repo = Repo(store: Fixtures.tempStore(), words: Fixtures.words)
        let w = try XCTUnwrap(Fixtures.words.first { $0.pos == "noun" })
        XCTAssertFalse(repo.hasTable(w))
        repo.russianKeys = [w.key]
        XCTAssertTrue(repo.hasTable(w))
        repo.russianKeys = []
        XCTAssertFalse(repo.hasTable(w))
    }

    func testABrokenFileOfTheRussianTablesFailsToLoad() throws {
        let whole = try Data(contentsOf: Fixtures.assets.appendingPathComponent("forms-ru.json"))
        for broken in [Data(), whole.prefix(whole.count / 2), Data("[]".utf8), Data(#"{"words": {}, "lang": {}}"#.utf8)] {
            XCTAssertThrowsError(try Forms.RussianData.parse(Data(broken)), "\(broken.count) bytes")
        }
    }

    func testEveryRussianTableNamesACardAndFillsItsColumns() {
        let cards = Fixtures.json("app/app/src/main/assets/words-ru-sr.json") as! [[String: Any]]
        let keys = Set(cards.map { $0["key"] as! String })
        XCTAssertFalse(Self.russian.words.isEmpty)
        let list = try! String(contentsOf: Fixtures.assets.appendingPathComponent("forms-ru-keys.txt"), encoding: .utf8)
        XCTAssertEqual(Set(list.split(separator: "\n").map(String.init)), Set(Self.russian.words.keys))
        for key in Self.russian.words.keys {
            XCTAssertTrue(keys.contains(key), "\(key) has no card")
            let tb = Forms.russianTable(key: key, inf: key, data: Self.russian)!
            XCTAssertFalse(tb.sections.isEmpty, key)
            for s in tb.sections {
                XCTAssertFalse(s.rows.isEmpty, key)
                for r in s.rows { XCTAssertEqual(r.cells.reduce(0) { $0 + $1.span }, max(s.head.count, 1), key) }
            }
        }
    }

    func testEveryStoredTableNamesACardOfBothSerbianDecksAndGivesEachCaseOnce() {
        let decks = ["words.json", "words-sr-en.json"].map { Fixtures.json("app/app/src/main/assets/" + $0) as! [[String: Any]] }
        for (pos, set) in [("pron", Self.data.pronouns), ("num", Self.data.numerals)] {
            for (word, e) in set {
                for deck in decks {
                    XCTAssertTrue(deck.contains { $0["pos"] as? String == pos && $0["cyr"] as? String == word }, "\(word) has no card")
                }
                let rows = e.filter { $0.key != "note" && $0.key != "living" }
                XCTAssertFalse(rows.isEmpty, word)
                XCTAssertTrue(rows.values.allSatisfy { $0.split(separator: " ").count == Forms.cases.count }, word)
                XCTAssertTrue(["n", "f"].allSatisfy { (e[$0] != nil) == (e["m"] != nil) }, "\(word): all three genders")
                XCTAssertTrue(["nPl", "fPl"].allSatisfy { (e[$0] != nil) == (e["mPl"] != nil) }, "\(word): all three genders")
                XCTAssertTrue(e["living"] == nil || e["m"] != nil, "\(word): living without the masculine")
                if let note = e["note"] { XCTAssertNotNil(Self.data.lang.notes[note], word) }
                let tb = Forms.pronounTable(pos: pos, cyr: word, data: Self.data)!
                for s in tb.sections {
                    XCTAssertFalse(s.rows.isEmpty, word)
                    for r in s.rows { XCTAssertEqual(r.cells.reduce(0) { $0 + $1.span }, max(s.head.count, 1), word) }
                }
            }
        }
    }
}
