import Foundation
import XCTest
@testable import ReciCore

// tests/pair-stars.json: each language pair keeps its own favourites (web decks.test.mjs and
// PairStarsTest.kt run it too).
final class PairStarsTests: XCTestCase {
    private struct Read: Decodable { let name: String; let record: ReciCore.Progress; let stars: [String: Bool] }
    private struct Toggle: Decodable { let name: String; let record: ReciCore.Progress; let native: String; let expect: ReciCore.Progress }
    private struct Run: Decodable { let key: String; let first: String; let second: String; let legacyKey: String }
    private struct Fixture: Decodable { let read: [Read]; let toggles: [Toggle]; let deck: Run }

    private let fixture = try! JSONDecoder().decode(Fixture.self, from: Data(contentsOf: Fixtures.root.appendingPathComponent("tests/pair-stars.json")))

    override func setUp() {
        Fixtures.loadTables()
    }

    private func favourites(_ r: Repo) -> Set<String> { Set(r.words.filter { r.inCategory($0, "M:fav") }.map(\.key)) }

    func testEachTranslationReadsItsOwnStar() {
        for c in fixture.read {
            for (native, on) in c.stars { XCTAssertEqual(c.record.starred(in: native), on, "\(c.name): \(native)") }
        }
    }

    func testATapOnTheStarWritesTheEntryOfItsTranslationOnly() {
        for c in fixture.toggles {
            XCTAssertEqual(c.record.withStar(c.native, !c.record.starred(in: c.native)), c.expect, c.name)
        }
    }

    func testEachPairOfOneLanguageLearnedKeepsItsOwnFavourites() throws {
        let run = fixture.deck
        let store = Fixtures.tempStore()
        store.switchDeck(run.first)
        XCTAssertEqual(store.prefs.deckId, run.first)
        var legacy = ReciCore.Progress()
        legacy.fav = true
        store.put(run.legacyKey, legacy)
        let first = Repo(store: store, words: Fixtures.words)
        let w = try XCTUnwrap(first.word(run.key))
        first.toggleFav(w)
        first.answer(w, Mark.known, learned: true)
        XCTAssertEqual(favourites(first), [run.key, run.legacyKey])

        store.switchDeck(run.second)
        XCTAssertEqual(store.prefs.deckId, run.second)
        let second = Repo(store: store, words: Fixtures.words)
        XCTAssertFalse(second.starred(w))
        XCTAssertEqual(second.progress(w).state, Mark.known)
        XCTAssertEqual(favourites(second), [run.legacyKey])
        second.toggleFav(try XCTUnwrap(second.word(run.legacyKey)))
        XCTAssertEqual(favourites(second), [])
        second.toggleFav(w)
        XCTAssertEqual(second.counts()["M:fav"]?.all, 1)

        store.switchDeck(run.first)
        let back = Repo(store: store, words: Fixtures.words)
        XCTAssertEqual(favourites(back), [run.key, run.legacyKey])
        back.toggleFav(w)
        XCTAssertEqual(favourites(back), [run.legacyKey])
        let natives = (store.deck.native, Decks.deck(run.second).native)
        XCTAssertEqual(Store(dir: store.dir).progress[run.key]?.favs, [natives.0: false, natives.1: true])

        store.switchDeck(run.second)
        XCTAssertEqual(favourites(Repo(store: store, words: Fixtures.words)), [run.key])
    }
}
