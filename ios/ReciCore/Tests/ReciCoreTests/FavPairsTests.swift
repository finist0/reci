import Foundation
import XCTest
@testable import ReciCore

// tests/fav-pairs.json: what «Учить только их» in the favourites replaced, over language pairs and
// imported decks (web fav-pairs.test.mjs and FavPairsTest.kt run it too).
final class FavPairsTests: XCTestCase {
    private struct Step: Decodable {
        let `do`: String
        let ids: [String]?, learned: [String]?, saved: [String]?, deck: String?
    }
    private struct Fixture: Decodable { let steps: [Step] }

    override func setUp() {
        Fixtures.loadTables()
    }

    func testTheWayBackFollowsThePairAndLeavesOutADeletedDeck() throws {
        let fixture = try JSONDecoder().decode(Fixture.self, from: Data(contentsOf: Fixtures.root.appendingPathComponent("tests/fav-pairs.json")))
        var store = Fixtures.tempStore()
        defer { try? FileManager.default.removeItem(at: store.dir) }
        store.switchDeck("sr-ru")
        var repo = Repo(store: store, words: [])
        var section = ""
        func reopen() {
            store.reload()
            repo = Repo(store: store, words: [])
        }
        func names(_ ids: [String]) -> [String] { ids.map { $0 == section ? "S" : $0 }.sorted() }

        for (i, step) in fixture.steps.enumerated() {
            let at = "step \(i + 1) \(step)"
            switch step.do {
            case "choose":
                let ids = try XCTUnwrap(step.ids, at).map { $0 == "S" ? section : $0 }
                XCTAssertTrue(repo.setCategories(ids, order: 0), at)
            case "favOnly": XCTAssertTrue(repo.learnFavOnly(), at)
            case "favOff": repo.learnFavSaved()
            case "pair":
                let deck = try XCTUnwrap(step.deck, at)
                store.switchDeck(deck)
                XCTAssertEqual(store.deck.id, deck, at)
                repo = Repo(store: store, words: [])
            case "restart":
                store = Store(dir: store.dir)
                repo = Repo(store: store, words: [])
            case "import", "importLearn":
                let lib = try ImportLibrary(dir: store.dir)
                var preview = AnkiPreview()
                preview.cards = [AnkiCard(noteId: "1", notetypeId: "1", guid: "g", sections: [AnkiSection(id: "1", name: "Travel")],
                                          word: "воз", meaning: "поезд")]
                try lib.commit(name: "Travel", learned: "sr", translation: "ru", preview: preview, family: "travel", expected: lib.revision())
                section = try XCTUnwrap(lib.sections("sr", "ru").first, at).id
                reopen()
                // As AppModel does.
                if step.do == "importLearn" { XCTAssertTrue(repo.setCategories([section], order: 0), at) }
            case "delete":
                let lib = try ImportLibrary(dir: store.dir)
                try lib.delete("travel", expected: lib.revision())
                reopen()
            default: XCTFail("unknown \(at)")
            }
            if let learned = step.learned { XCTAssertEqual(names(repo.categories), learned, at) }
            if let saved = step.saved { XCTAssertEqual(names(repo.favSaved), saved, at) }
        }
    }

    // It stays out of a backup, and a loaded one drops it.
    func testABackupLeavesNothingToGoBackTo() throws {
        let store = Fixtures.tempStore()
        defer { try? FileManager.default.removeItem(at: store.dir) }
        let repo = Repo(store: store, words: Fixtures.words)
        repo.setCategories(["L3"], order: 0)
        repo.learnFavOnly()
        XCTAssertEqual(Repo(store: Store(dir: store.dir), words: []).favSaved, ["L3"])
        let file = try Backup.export(repo)
        XCTAssertFalse(String(decoding: file, as: UTF8.self).contains("favBefore"))
        try Backup.import(file, into: repo)
        XCTAssertTrue(repo.learnsFavOnly)
        XCTAssertEqual(repo.favSaved, [])
        XCTAssertEqual(Repo(store: Store(dir: store.dir), words: []).favSaved, [])

        repo.setCategories(["L3"], order: 0)
        repo.learnFavOnly()
        try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(store.dir)), into: store.dir)
        let restored = Repo(store: Store(dir: store.dir), words: [])
        XCTAssertTrue(restored.learnsFavOnly)
        XCTAssertEqual(restored.favSaved, [])
    }
}
