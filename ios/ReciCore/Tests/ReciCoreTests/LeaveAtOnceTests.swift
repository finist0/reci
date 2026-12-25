import XCTest
@testable import ReciCore

// A card of an own deck left in the moment it is answered, as LeaveAtOnceTest.kt and
// web/tests/leave-at-once.test.mjs.
final class LeaveAtOnceTests: XCTestCase {
    override func setUp() { Fixtures.loadTables() }

    // An own deck of these words, learned alone, with its first card on the screen.
    private func start(_ words: [String]) throws -> (repo: Repo, w: Word) {
        let store = Fixtures.tempStore()
        let rows = words.map { SchoolList.Row(word: $0, meanings: ["x"], origin: .own) }
        _ = try DeckImporter(dir: store.dir).saveList(rows, name: "Travel", pair: LanguagePair(learned: "sr", translation: "ru"))
        let repo = open(store)
        XCTAssertTrue(repo.setCategories(repo.importedSections.map { $0.0 }, order: 0))
        repo.step(1)
        let w = try XCTUnwrap(repo.current())
        XCTAssertTrue(repo.markShown(w))
        return (repo, w)
    }

    private func open(_ store: Store) -> Repo {
        let opened = Store(dir: store.dir)
        opened.switchDeck("sr-ru")
        return Repo(store: opened, words: Fixtures.words)
    }

    func testTheAnswerIsSavedOnceAndTheNextWordHasNoneOfItsOwn() throws {
        let (repo, w) = try start(["воз", "кофер"])
        let shown = repo.prefs.cardCount
        XCTAssertTrue(repo.answer(w, Mark.dontKnow))
        XCTAssertFalse(repo.answer(w, Mark.dontKnow), "the same answer again counts for nothing")
        repo.step(1)
        let next = try XCTUnwrap(repo.current())
        XCTAssertNotEqual(next.key, w.key)
        let saved = open(repo.store).progress(w)
        XCTAssertEqual(saved.state, Mark.dontKnow)
        XCTAssertEqual(saved.showAt, shown + 5, "counted from its own card, not from the next one")
        XCTAssertEqual([repo.answerOf(w), repo.answerOf(next)], [Mark.dontKnow, nil])
        repo.step(-1)
        XCTAssertEqual(repo.current()?.key, w.key)
        XCTAssertEqual(repo.answerOf(w), Mark.dontKnow)
    }

    func testTheOnlyWordComesAgainAsACardOfItsOwnAndIsAnsweredAnew() throws {
        let (first, w) = try start(["воз"])
        XCTAssertTrue(first.answer(w, Mark.known))
        XCTAssertEqual(open(first.store).answerOf(w), Mark.known, "kept for a restart while its card is on the screen")
        first.step(1)
        XCTAssertEqual(first.current()?.key, w.key)
        XCTAssertNil(first.answerOf(w))
        // Nor does the answer kept for a restart come back to the new card.
        let repo = open(first.store)
        XCTAssertEqual(repo.current()?.key, w.key)
        XCTAssertNil(repo.answerOf(w))
        let before = repo.progress(w)
        XCTAssertTrue(repo.answer(w, Mark.known))
        XCTAssertEqual(repo.shownProgress(w), before, "the second answer goes on from the first")
        XCTAssertNotEqual(repo.progress(w), before)
    }
}
