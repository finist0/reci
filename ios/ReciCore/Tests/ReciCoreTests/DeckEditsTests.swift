import Foundation
import XCTest
@testable import ReciCore

// Edits of the words of one's own deck over tests/deck-edits.json, in the database of the app.
final class DeckEditsTests: XCTestCase {
    private let fx = Fixtures.json("tests/deck-edits.json") as! [String: Any]
    private var deck: [String: Any] { fx["deck"] as! [String: Any] }
    private var cards: [[Any]] { deck["cards"] as! [[Any]] }
    private var sections: [[String]] { deck["sections"] as! [[String]] }
    private var dirs = [URL]()

    override func setUp() { Fixtures.loadTables() }
    override func tearDown() { for dir in dirs { try? FileManager.default.removeItem(at: dir) } }

    private func progress(_ id: String) -> ReciCore.Progress {
        var p = ReciCore.Progress()
        p.state = Mark.dontKnow
        p.fav = id == "I:1"
        p.seen = 3
        p.learnedAt = 1_700_000_000_000
        p.showAt = 7
        return p
    }

    // The deck of the fixture beside another one, each card with progress and a note that is its id.
    private func library() throws -> (dir: URL, db: ImportLibrary) {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        dirs.append(dir)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let db = try ImportLibrary(dir: dir), notes = try ImportNotes(dir: dir)
        let other = SchoolList.previewOf([SchoolList.Row(word: "мачка", meanings: ["кошка"], origin: .own)], name: "Other")
        try db.commit(name: "Other", learned: "sr", translation: "ru", preview: other, family: "other", expected: 0)
        try db.rows("INSERT INTO families VALUES('deck',?,?,'ru')", [deck["name"] as! String, fx["learned"] as! String])
        for s in sections { try db.rows("INSERT INTO sections VALUES(?,'deck',?,?)", s) }
        try notes.origin("deck", "words.apkg")
        for c in cards {
            let id = c[0] as! String, texts = c[2..<7].map { $0 as! String }
            var source = c[1] as! String
            if source == "t:" { source += String(decoding: try JSONEncoder().encode(texts), as: UTF8.self) }
            try db.rows("INSERT INTO cards VALUES(?,'deck',?,?,?,?,?,?)", [id, source] + texts)
            for s in c[7] as! [String] { try db.rows("INSERT INTO memberships VALUES(?,?)", [id, s]) }
            try db.rows("INSERT INTO progress VALUES(?,?)", [id, String(decoding: try JSONEncoder().encode(progress(id)), as: UTF8.self)])
            try notes.note("deck", source, AnkiNoteInfo(type: "Text", fields: [id], raw: id))
        }
        return (dir, db)
    }

    private func edits(_ o: [String: Any]) -> DeckEdits {
        let changed = (o["changed"] as? [[String: String]] ?? []).map { DeckEdits.Changed(id: $0["id"]!, word: $0["word"], meaning: $0["meaning"]) }
        let added = (o["added"] as? [[String: String]] ?? []).map { r in
            SchoolList.Row(word: r["word"]!, meanings: [r["meaning"]!], example: r["example"] ?? "", exampleTr: r["exampleTranslation"] ?? "",
                           note: r["note"] ?? "", origin: .own)
        }
        return DeckEdits(changed: changed, added: added, removed: Set(o["removed"] as? [String] ?? []))
    }

    // A card as the fixture writes it, its sections as one text.
    private func line(_ card: [Any]) -> [String] { card[0..<7].map { $0 as! String } + [(card[7] as! [String]).joined(separator: ",")] }

    private func lines(_ db: ImportLibrary) throws -> [[String]] {
        try db.rows("SELECT id,source,word,meaning,example,gloss,note FROM cards WHERE family='deck' ORDER BY rowid").map { row in
            var card = row
            if card[1].hasPrefix("t:") { card[1] = "t:" }
            let of = try db.rows("SELECT s.id FROM memberships m JOIN sections s ON s.id=m.section WHERE m.card=? ORDER BY s.rowid", [card[0]])
            return card + [of.map { $0[0] }.joined(separator: ",")]
        }
    }

    private func sources(_ db: ImportLibrary) throws -> [String: String] {
        let rows = try db.rows("SELECT id,source FROM cards WHERE family='deck'").map { ($0[0], $0[1]) }
        return Dictionary(uniqueKeysWithValues: rows)
    }

    // The cards whose note is found under one of these sources, by the source.
    private func notes(_ dir: URL, _ sources: Set<String>) throws -> [String: String] {
        let notes = try ImportNotes(dir: dir)
        var found = [String: String]()
        for s in sources { found[s] = try notes.note("deck", s)?.raw }
        return found
    }

    private func everything(_ dir: URL, _ db: ImportLibrary) throws -> [[[String]]] {
        let tables = try ["families", "sections", "cards", "memberships", "progress", "library"].map { try db.rows("SELECT * FROM \($0) ORDER BY rowid") }
        let kept = try notes(dir, Set(try sources(db).values)).map { [$0.key, $0.value] }.sorted { $0[0] < $1[0] }
        return tables + [kept]
    }

    private func refused(_ code: String, _ name: String = "", _ run: () throws -> Void) {
        XCTAssertThrowsError(try run(), name) { XCTAssertEqual(($0 as? AnkiError)?.code, code, name) }
    }

    func testTheSharedCases() throws {
        for c in fx["cases"] as! [[String: Any]] {
            let name = c["name"] as! String, edit = c["edit"] as! [String: Any]
            let (dir, db) = try library()
            let before = try everything(dir, db), old = try sources(db), revision = try db.revision()
            var n = 0
            let newId = { () -> String in n += 1; return "new\(n)" }
            if let error = c["error"] as? String {
                refused(error, name) { _ = try db.revise("deck", edits(edit), expected: revision, newId: newId) }
                XCTAssertEqual(try everything(dir, db), before, name)
                continue
            }
            XCTAssertEqual(try db.revise("deck", edits(edit), expected: revision, newId: newId), c["added"] as? Int ?? 0, name)
            let after = c["after"] as! [String: Any]
            var want = [[String]]()
            for card in cards {
                guard let changed = after[card[0] as! String] else { want.append(line(card)); continue }
                if let changed = changed as? [Any] { want.append(line(changed)) }
            }
            let fresh = after.filter { old[$0.key] == nil }.sorted { $0.key < $1.key }
            want += fresh.map { line($0.value as! [Any]) }
            XCTAssertEqual(try lines(db), want, name)
            XCTAssertEqual(try db.rows("SELECT id FROM sections WHERE family='deck' ORDER BY rowid").map { $0[0] },
                           c["sections"] as? [String] ?? sections.map { $0[0] }, name)
            // Each note is under the source its card has now, and a new source is made for no other card.
            let now = try sources(db), kept = now.filter { old[$0.key] != nil }
            let wantNotes = Dictionary(uniqueKeysWithValues: kept.map { ($0.value, $0.key) })
            XCTAssertEqual(try notes(dir, Set(old.values).union(now.values)), wantNotes, name)
            XCTAssertEqual(kept.values.filter { $0.hasPrefix("g:new") }.sorted(), c["sources"] as? [String], name)
            if (c["written"] as! [String]).isEmpty && edit["removed"] == nil {
                XCTAssertEqual(try everything(dir, db), before, name)
            } else {
                XCTAssertEqual(try db.revision(), revision + 1, name)
            }
            XCTAssertEqual(try db.words("other").count, 1, name)
        }
    }

    func testAFieldForEditingShowsTheTranslationWithoutItsMarks() throws {
        let words = try library().db.words("deck")
        XCTAssertEqual(words, cards.map { DeckWord(id: $0[0] as! String, word: $0[2] as! String, meaning: $0[3] as! String) })
        for (id, shown) in fx["shownMeanings"] as! [String: String] {
            XCTAssertEqual(words.first { $0.id == id }?.shownMeaning, shown)
        }
    }

    func testADeckTellsItsSizeItsSectionsAndWhichCardsHaveProgressToLose() throws {
        let (dir, db) = try library(), importer = DeckImporter(dir: dir)
        XCTAssertEqual(try importer.catalogue().sizes, ["deck": cards.count, "other": 1])
        XCTAssertEqual(try importer.sectionNames("deck"), sections.map { $0[2] })
        func store(_ change: (inout ReciCore.Progress) -> Void) throws {
            var p = ReciCore.Progress()
            change(&p)
            try db.rows("UPDATE progress SET value=? WHERE card='I:1'", [String(decoding: try JSONEncoder().encode(p), as: UTF8.self)])
        }
        XCTAssertTrue(try importer.begun("I:1"))
        try store { $0.fav = true }
        XCTAssertTrue(try importer.begun("I:1"), "a star alone")
        try store { $0.seen = 1 }
        XCTAssertTrue(try importer.begun("I:1"), "progress alone")
        try store { _ in }
        XCTAssertFalse(try importer.begun("I:1"))
        try db.rows("DELETE FROM progress WHERE card='I:1'")
        XCTAssertFalse(try importer.begun("I:1"))
    }

    func testACorrectionSendsOnlyTheTextThatWasTyped() {
        let word = DeckWord(id: "I:1", word: "ку\u{301}ћа ", meaning: "<b>дом</b>; здание")
        var edit = WordEdit(word)
        XCTAssertEqual([edit.word, edit.meaning], ["ку\u{301}ћа", word.shownMeaning])
        XCTAssertFalse(edit.changed)
        edit.meaning = "дом"
        XCTAssertTrue(edit.changed)
        XCTAssertEqual(edit.edits, DeckEdits(changed: [.init(id: "I:1", meaning: "дом")]))
        edit.meaning = word.shownMeaning
        edit.word = "кућа"
        XCTAssertEqual(edit.edits, DeckEdits(changed: [.init(id: "I:1", word: "кућа")]))
        edit = WordEdit(DeckWord(id: "I:2", word: "\u{439}од", meaning: "иод"))
        edit.word = "и\u{306}од"
        XCTAssertTrue(edit.changed, "a letter written another way")
    }

    // The spaces where Foundation and JavaScript differ.
    func testASpaceIsThatOfTheWeb() {
        XCTAssertEqual(DeckEdits.typedWord("\u{FEFF}а\u{FEFF}\u{B}б\u{85}в\u{200B}"), "а б\u{85}в\u{200B}")
    }

    func testALetterWrittenAnotherWayIsACorrection() throws {
        let db = try library().db, typed = "и\u{306}од"
        _ = try db.revise("deck", DeckEdits(changed: [.init(id: "I:1", word: "\u{439}од")]), expected: db.revision())
        _ = try db.revise("deck", DeckEdits(changed: [.init(id: "I:1", word: typed)]), expected: db.revision())
        XCTAssertEqual(try db.words("deck").first.map { Array($0.word.utf8) }, Array(typed.utf8))
    }

    func testANewNameGoesToTheOnlySectionOfItsName() throws {
        let db = try library().db
        for (i, c) in (fx["renames"] as! [[String: Any]]).enumerated() {
            let id = "r\(i)", to = c["to"] as! String
            try db.rows("INSERT INTO families VALUES(?,?,'sr','ru')", [id, c["from"] as! String])
            for (k, name) in (c["sections"] as! [String]).enumerated() { try db.rows("INSERT INTO sections VALUES(?,?,?,?)", ["S:\(i).\(k)", id, "\(k)", name]) }
            try db.rename(id, name: to, expected: db.revision())
            XCTAssertEqual(try db.rows("SELECT name FROM sections WHERE family=? ORDER BY rowid", [id]).map { $0[0] }, c["after"] as? [String], c["name"] as! String)
            XCTAssertEqual(try db.families().first { $0.id == id }?.name, to)
        }
    }

    func testAnEditKeepsProgressAndStarsAndSurvivesABackup() throws {
        let want = fx["stored"] as! [String: Any], kept = want["kept"] as! [String]
        let (dir, db) = try library()
        let old = try sources(db)
        XCTAssertEqual(try db.revise("deck", edits(want["edit"] as! [String: Any]), expected: db.revision()), want["added"] as? Int)
        XCTAssertEqual(try db.words("deck").count, want["cards"] as? Int)
        let studied = try db.cards("sr").filter { $0.family == "deck" && $0.progress != nil }
        XCTAssertEqual(studied.map(\.id), kept)
        for card in studied { XCTAssertEqual(card.progress, progress(card.id), card.id) }
        XCTAssertEqual(try db.rows("SELECT card FROM progress ORDER BY card").map { $0[0] }, kept)
        let now = try sources(db), notes = try ImportNotes(dir: dir)
        for (id, source) in want["notes"] as! [String: String] {
            let own = try XCTUnwrap(now[id])
            if source == "g:new" { XCTAssertTrue(own.hasPrefix("g:") && own.count == 38, own) } else { XCTAssertEqual(own, source) }
            XCTAssertEqual(try notes.note("deck", own)?.raw, id)
        }
        for id in old.keys where now[id] != old[id] { XCTAssertNil(try notes.note("deck", old[id]!), id) }
        XCTAssertEqual(try notes.origin("deck"), "words.apkg")

        let query = "SELECT c.id,c.source,c.word,c.meaning,coalesce(p.value,'') != '' FROM cards c LEFT JOIN progress p ON p.card=c.id ORDER BY c.rowid"
        let before = try db.rows(query), progressBefore = try db.progress("sr", "ru")
        try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(dir)), into: dir)
        let restored = try ImportLibrary(dir: dir)
        XCTAssertEqual(try restored.rows(query), before)
        XCTAssertEqual(try restored.progress("sr", "ru"), progressBefore)
    }

    func testARefusedEditLeavesTheLibraryAndTheNotesAsTheyWere() throws {
        let (dir, db) = try library()
        let before = try everything(dir, db), revision = try db.revision(), removal = DeckEdits(removed: ["I:1"])
        refused("staleRevision") { _ = try db.revise("deck", removal, expected: revision - 1) }
        refused("staleRevision") { _ = try db.revise("gone", removal, expected: revision) }
        refused("staleRevision") { _ = try db.revise("other", removal, expected: revision) }
        let long = DeckEdits.Changed(id: "I:4", word: String(repeating: "я", count: 65537))
        refused("limit") {
            _ = try db.revise("deck", DeckEdits(changed: [.init(id: "I:3", meaning: "пожалуйста"), long], removed: ["I:1"]), expected: revision)
        }
        XCTAssertEqual(try everything(dir, db), before)
    }

    func testTheLanguagesOfADeckMayBeSwapped() throws {
        let db = try library().db
        func studied(_ learned: String) throws -> [String: ReciCore.Progress] {
            var out = [String: ReciCore.Progress]()
            for card in try db.cards(learned) where card.family == "deck" {
                var p = try XCTUnwrap(card.progress)
                p.showAt = 0
                out[card.id] = p
            }
            return out
        }
        let before = try studied("sr")
        XCTAssertEqual(before.count, cards.count)
        try db.correct("deck", learned: "ru", translation: "sr", expected: db.revision())
        let family = try XCTUnwrap(db.families().first { $0.id == "deck" })
        XCTAssertEqual([family.learned, family.translation], ["ru", "sr"])
        XCTAssertEqual(try studied("ru"), before)
        // The words of the other deck stay in their pair.
        XCTAssertEqual(try db.cards("sr").map(\.family), ["other"])
        try db.correct("deck", learned: "sr", translation: "ru", expected: db.revision())
        XCTAssertEqual(try studied("sr"), before)
    }

    // Typed while a save ran: the texts just stored are those to compare with from then on.
    func testWhatIsTypedAfterASaveBeganIsAnEditOfTheStoredTexts() throws {
        var saved = WordEdit(DeckWord(id: "I:1", word: "кућа", meaning: "дом"))
        saved.word = "дом"
        XCTAssertNil(saved.typedSince(saved))
        var now = saved
        now.meaning = "здание"
        XCTAssertEqual(now.typedSince(saved)?.edits, DeckEdits(changed: [.init(id: "I:1", meaning: "здание")]))
        now = saved
        now.word = "кућа"
        XCTAssertEqual(now.typedSince(saved)?.edits, DeckEdits(changed: [.init(id: "I:1", word: "кућа")]), "back to the first text is a change too")
        let other = WordEdit(DeckWord(id: "I:2", word: "воз", meaning: "поезд"))
        XCTAssertEqual(other.typedSince(saved), other, "another word opened meanwhile")
    }
}
