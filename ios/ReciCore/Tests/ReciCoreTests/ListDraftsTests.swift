import Foundation
import XCTest
@testable import ReciCore

// The unsaved word lists on disk, as ListDraftTest.kt and web list-drafts.test.mjs check them.
final class ListDraftsTests: XCTestCase {
    func testAListIsReadBackWholeInItsOwnPairUntilItIsDeleted() throws {
        let base = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: base) }
        let ru = LanguagePair(learned: "sr", translation: "ru"), en = LanguagePair(learned: "sr", translation: "en")
        let rows = [
            SchoolList.Row(word: "кућа", meanings: ["дом", "здание"], example: "Ово је [кућа].", exampleTr: "Это \"дом\".", origin: .deck),
            SchoolList.Row(word: "молим", meanings: ["прошу"], note: "Wiktionary (CC BY-SA 4.0): https://ru.wiktionary.org/wiki/molim", origin: .wiki),
            SchoolList.Row(word: "pospanko", meanings: [], origin: .untranslated),
        ]
        var draft = ListDrafts.Draft(name: "К пятнице", text: "ђак\nмолим – пожалуйста", rows: rows)
        XCTAssertNil(ListDrafts(base: base).read(ru))
        try ListDrafts(base: base).write(draft, ru)
        let later = ListDrafts(base: base)
        XCTAssertEqual(later.read(ru), draft)
        XCTAssertNil(later.read(en))

        draft.rows.removeLast()
        try later.write(draft, ru)
        XCTAssertEqual(later.read(ru)?.rows, Array(rows.prefix(2)))
        later.delete(ru)
        XCTAssertNil(later.read(ru))
    }

    func testTheWordsForADeckAreKeptApartFromAListWhateverItsLanguages() throws {
        let base = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: base) }
        let drafts = ListDrafts(base: base), pair = LanguagePair(learned: "sr", translation: "ru")
        let list = ListDrafts.Draft(name: "К пятнице", text: "", rows: []), words = ListDrafts.Draft(name: "", text: "риба", rows: [])
        try drafts.write(list, pair)
        try drafts.write(words, pair, deck: "a/../b")
        XCTAssertEqual(drafts.read(pair), list)
        XCTAssertEqual(drafts.read(LanguagePair(learned: "ru", translation: "sr"), deck: "a/../b"), words)
        XCTAssertNil(drafts.read(pair, deck: "other"))
        drafts.delete(pair, deck: "a/../b")
        XCTAssertNil(drafts.read(pair, deck: "a/../b"))
        XCTAssertEqual(drafts.read(pair), list)
    }

    func testARecordThatCannotBeReadGivesNoListAndIsReplaced() throws {
        let base = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: base) }
        let drafts = ListDrafts(base: base), pair = LanguagePair(learned: "sr", translation: "ru")
        let draft = ListDrafts.Draft(name: "К пятнице", text: "ђак", rows: [])
        for record in ["", "{\"name\":\"К пят", "null", "{}", "{\"name\":\"\",\"text\":\"\",\"rows\":[{\"word\":\"кућа\"}]}"] {
            try drafts.write(draft, pair)
            let file = try XCTUnwrap(FileManager.default.contentsOfDirectory(at: drafts.dir, includingPropertiesForKeys: nil).first)
            try Data(record.utf8).write(to: file)
            XCTAssertNil(drafts.read(pair), record)
            try drafts.write(draft, pair)
            XCTAssertEqual(drafts.read(pair), draft, record)
        }
    }

    func testWhatWasTypedIntoADeckIsReadBackUntilItIsDeleted() throws {
        let base = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: base) }
        let drafts = ListDrafts(base: base), pair = LanguagePair(learned: "sr", translation: "ru")
        XCTAssertNil(drafts.typed())
        var edit = WordEdit(DeckWord(id: "I:1", word: "кућа", meaning: "дом"))
        edit.meaning = "дом\nздание"
        let typed = ListDrafts.Typed(deck: "deck", query: "ку", shown: 100, name: "Имя", edit: edit)
        let list = ListDrafts.Draft(name: "К пятнице", text: "", rows: [])
        try drafts.write(list, pair)
        try drafts.write(typed)
        XCTAssertEqual(ListDrafts(base: base).typed(), typed)
        XCTAssertEqual(ListDrafts(base: base).typed()?.edit?.changed, true, "it knows the texts it began with")
        drafts.deleteTyped()
        XCTAssertNil(drafts.typed())
        XCTAssertEqual(drafts.read(pair), list)
    }
}
