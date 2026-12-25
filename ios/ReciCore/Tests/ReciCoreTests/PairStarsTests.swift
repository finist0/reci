import Foundation
import XCTest
@testable import ReciCore

// tests/pair-stars.json: each language pair keeps its own favourites (web decks.test.mjs and
// PairStarsTest.kt run it too).
final class PairStarsTests: XCTestCase {
    private struct Read: Decodable { let name: String; let record: ReciCore.Progress; let stars: [String: Bool] }
    private struct Toggle: Decodable { let name: String; let record: ReciCore.Progress; let native: String; let expect: ReciCore.Progress }
    private struct Run: Decodable { let key: String; let first: String; let second: String; let legacyKey: String }
    private struct Left: Decodable { let records: [String: ReciCore.Progress]; let cards: [String: ReciCore.Progress]? }
    private struct Clear: Decodable {
        let name: String, native: String, listed: [String], records: [String: ReciCore.Progress]
        let cards: [String: ReciCore.Progress]?, expect: Left
    }
    private struct Fixture: Decodable { let read: [Read]; let toggles: [Toggle]; let deck: Run; let clear: [Clear] }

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

    // The stars and the progress of a case, and the ids of the cards of its own deck by their names there.
    private func start(_ c: Clear) throws -> (repo: Repo, own: [String: String]) {
        let store = Fixtures.tempStore(), importer = DeckImporter(dir: store.dir)
        let rows = ["воз", "кофер"].map { SchoolList.Row(word: $0, meanings: ["x"], origin: .own) }
        let family = try importer.saveList(rows, name: "Travel", pair: LanguagePair(learned: "sr", translation: "ru"))
        let library = try ImportLibrary(dir: store.dir)
        let own = Dictionary(uniqueKeysWithValues: zip(["I:a", "I:b"], try library.words(family).map(\.id)))
        for (name, p) in c.cards ?? [:] { _ = try library.update(try XCTUnwrap(own[name]), before: ReciCore.Progress(), after: p) }
        let opened = Store(dir: store.dir)
        opened.switchDeck("sr-" + c.native)
        opened.replaceProgress(c.records)
        return (Repo(store: opened, words: Fixtures.words), own)
    }

    func testClearingTakesTheStarsOfThePairOffTheCardsListedAndLeavesTheirProgress() throws {
        for c in fixture.clear {
            let (repo, own) = try start(c)
            XCTAssertTrue(repo.clearFavs(Set(c.listed.map { own[$0] ?? $0 })), c.name)
            let saved = Store(dir: repo.store.dir), again = Repo(store: saved, words: Fixtures.words)
            for (key, p) in c.expect.records {
                XCTAssertEqual(repo.progress(try XCTUnwrap(repo.word(key))), p, "\(c.name): \(key)")
                XCTAssertEqual(saved.progress[key], p, "\(c.name): \(key) on the disk")
            }
            for (name, p) in c.expect.cards ?? [:] {
                for r in [repo, again] {
                    XCTAssertEqual(r.progress(try XCTUnwrap(r.word(try XCTUnwrap(own[name])))), p, "\(c.name): \(name)")
                }
            }
        }
    }

    func testALibraryThatRefusesTheWriteLeavesEveryStar() throws {
        let c = try XCTUnwrap(fixture.clear.first { $0.cards != nil })
        let (repo, _) = try start(c)
        var told = 0
        repo.onLibraryWriteError = { told += 1 }
        let before = favourites(repo), library = try ImportLibrary(dir: repo.store.dir)
        XCTAssertEqual(before.count, 2)
        try library.rows("CREATE TRIGGER refuse BEFORE UPDATE ON progress BEGIN SELECT RAISE(ABORT,'full'); END")
        XCTAssertFalse(repo.clearFavs(before))
        XCTAssertEqual(told, 1)
        XCTAssertEqual(favourites(repo), before)
        XCTAssertEqual(favourites(Repo(store: Store(dir: repo.store.dir), words: Fixtures.words)), before)
        try library.rows("DROP TRIGGER refuse")
        XCTAssertTrue(repo.clearFavs(before))
        XCTAssertEqual(favourites(repo), [])
    }

    func testClearedWhileTheyAloneAreLearnedTheFavouritesKeepTheWayBack() throws {
        let (repo, _) = try start(try XCTUnwrap(fixture.clear.first { $0.cards != nil }))
        repo.setCategories(["L2"], order: 0)
        XCTAssertTrue(repo.learnFavOnly())
        repo.step(1)
        let shown = try XCTUnwrap(repo.current())
        XCTAssertTrue(repo.starred(shown))
        XCTAssertTrue(repo.clearFavs(favourites(repo)))
        XCTAssertEqual(repo.current()?.key, shown.key, "the card on the screen stays")
        repo.step(1)
        XCTAssertNil(repo.current(), "and none comes after it")
        XCTAssertEqual(repo.favSaved, ["L2"])
        XCTAssertTrue(repo.learnFavSaved())
        XCTAssertEqual(repo.categories, ["L2"])
    }
}
