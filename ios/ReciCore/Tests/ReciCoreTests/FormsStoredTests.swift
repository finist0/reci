import Foundation
import XCTest
@testable import ReciCore

// The stored tables of pronouns and numerals by tests/forms-stored.json, which FormsStoredTest.kt
// and web/tests/forms.test.mjs run too, and the stored block of assets/forms.json against both
// Serbian decks.
final class FormsStoredTests: XCTestCase {
    private static let fixture = Fixtures.json("tests/forms-stored.json") as! [String: Any]
    private static let data = try! Forms.StoredData.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms.json")))

    // A cell as the fixture writes it: its lines, each the forms and the note, joined by " ~ ",
    // and *n where it spans n columns.
    private func cell(_ c: Forms.StoredCell) -> String {
        let lines = c.lines.isEmpty ? "-" : c.lines.map { $0.note.isEmpty ? $0.text : $0.text + " " + $0.note }.joined(separator: " ~ ")
        return lines + (c.span > 1 ? " *\(c.span)" : "")
    }

    // A table as the fixture writes it: a line for a section, then a line for each row.
    private func shown(_ tb: Forms.StoredTable) -> [String] {
        tb.sections.flatMap { s in
            let head = s.head.isEmpty ? "-" : s.head.joined(separator: ", ")
            return ["\(s.id) | \(s.title ?? "-") | \(head)"] + s.rows.map { r in "\(r.label): " + r.cells.map(cell).joined(separator: " | ") }
        }
    }

    func testEachCardOfTheFixtureGetsItsStoredTableAndRemark() {
        for c in Self.fixture["tables"] as! [[String: Any]] {
            let card = c["card"] as! [String: String]
            let cyr = card["cyr"]!
            let tb = Forms.pronounTable(pos: card["pos"]!, cyr: cyr, data: Self.data)
            XCTAssertEqual(tb.map(shown), c["table"] as? [String], cyr)
            XCTAssertEqual(tb?.note.map { "\($0.id): \($0.example)" }, c["note"] as? String, cyr)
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
