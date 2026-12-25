import Foundation
import XCTest
@testable import ReciCore

final class WidgetCardsTests: XCTestCase {
    private var dir: URL!
    private var original: [Deck] = []

    override func setUpWithError() throws {
        Fixtures.loadTables()
        original = Decks.all
        dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    }

    override func tearDown() {
        Decks.includePairs([])
        Decks.all = original
        try? FileManager.default.removeItem(at: dir)
    }

    // A text deck of n words, committed as one family.
    @discardableResult
    private func importDeck(_ n: Int, family: String, learned: String = "ja", translation: String = "ru") throws -> ImportLibrary {
        let lines = (1...n).map { "\(family)\($0)\tm\($0)\n" }.joined()
        let source = try AnkiText.read(Data(("#columns:Word\tMeaning\n" + lines).utf8))
        let preview = try AnkiText.map(source, mappings: ["Text": AnkiMapping(word: 0, meaning: 1)])
        let lib = try ImportLibrary(dir: dir)
        try lib.commit(name: family, learned: learned, translation: translation, preview: preview, family: family, expected: lib.revision())
        return lib
    }

    private func appRepo() -> Repo {
        let store = Store(dir: dir)
        store.switchDeck(Decks.pick("ja", "ru").id)
        return Repo(store: store, words: [])
    }

    private func widget(_ cards: Data?) -> Repo? { Store(dir: dir, migrateSettings: false).widgetRepo(words: [], cards: cards) }

    func testTheWidgetShowsAndAnswersTheCardsOfAPairLearnedOnlyFromImportedDecks() throws {
        try importDeck(3, family: "a")
        let app = appRepo()
        app.step(1)
        let first = try XCTUnwrap(app.current())
        XCTAssertTrue(first.imported)
        app.markShown(first)
        XCTAssertNil(widget(nil))
        let cards = app.widgetCards()
        let shown = try XCTUnwrap(widget(cards))
        XCTAssertEqual(shown.current()?.key, first.key)
        XCTAssertEqual(LockCard.of(shown), LockCard.of(app))
        XCTAssertNotNil(LockCard.of(shown).title)
        // Each answer on the lock screen opens the repository anew, as the widget does.
        let answering = try XCTUnwrap(widget(cards))
        XCTAssertTrue(answering.answer(try XCTUnwrap(answering.current()), Mark.known))
        answering.step(1)
        let next = try XCTUnwrap(answering.current())
        XCTAssertNotEqual(next.key, first.key)
        answering.markShown(next)
        let again = try XCTUnwrap(widget(cards))
        XCTAssertEqual(again.current()?.key, next.key)
        XCTAssertEqual(again.progress(first).phase, Repo.recall)
        XCTAssertTrue(again.answer(next, Mark.dontKnow))
        app.reloadFromStore()
        XCTAssertEqual(app.current()?.key, next.key)
        XCTAssertEqual(app.progress(first).phase, Repo.recall)
        XCTAssertEqual(app.progress(next).state, Mark.dontKnow)
    }

    func testAChangedLibraryOrADeletedDeckWaitsForTheAppToNameTheCardsAgain() throws {
        let lib = try importDeck(3, family: "a")
        let app = appRepo()
        app.step(1)
        let stale = app.widgetCards()
        XCTAssertNotNil(widget(stale))
        try importDeck(2, family: "b")
        XCTAssertNil(widget(stale))
        app.reloadFromStore()
        let named = app.widgetCards()
        XCTAssertEqual(widget(named)?.current()?.key, app.current()?.key)
        try lib.delete("a", expected: lib.revision())
        XCTAssertNil(widget(named))
        app.reloadFromStore()
        XCTAssertNil(app.current())
        app.step(1)
        let left = try XCTUnwrap(app.current())
        XCTAssertTrue(left.cyr.hasPrefix("b"))
        let shown = try XCTUnwrap(widget(app.widgetCards()))
        XCTAssertEqual(shown.current()?.key, left.key)
        XCTAssertFalse(shown.words.contains { $0.cyr.hasPrefix("a") })
    }

    func testOnlyTheNewCardsAreCutShortAndRunningOutOfThemOpensTheApp() throws {
        try importDeck(80, family: "a")
        let app = appRepo()
        app.step(1)
        let data = try XCTUnwrap(app.widgetCards())
        let named = try JSONDecoder().decode(WidgetCards.self, from: data)
        XCTAssertEqual(named.cards.count, app.prefs.activeSize + WidgetCards.fresh)
        XCTAssertTrue(named.more)
        XCTAssertNotNil(widget(data))
        // A card on screen that the app did not name, and no card left with more to come.
        let left = try XCTUnwrap(app.words.first { !named.cards.contains($0.key) })
        app.store.prefs.currentKey = left.key
        app.store.savePrefs()
        XCTAssertNil(widget(data))
        app.store.prefs.currentKey = nil
        app.store.savePrefs()
        XCTAssertNil(widget(data))
        var all = named
        all.more = false
        XCTAssertEqual(LockCard.of(widget(try all.encoded())).subtitle, t("Слова закончились: выберите другие в приложении"))
    }

    func testTooManyWordsBeingLearnedLeaveTheCardsToTheApp() throws {
        try importDeck(WidgetCards.limit + 1, family: "a")
        let app = appRepo()
        app.prefs.activeSize = WidgetCards.limit + 1
        app.step(1)
        XCTAssertNil(app.widgetCards())
    }

    func testABuiltInSelectionGoesOnUntilTheAppNamesTheCardsAfterAnUpdate() throws {
        let lib = try importDeck(3, family: "a", learned: "sr")
        let store = Store(dir: dir)
        store.switchDeck(Decks.pick("sr", "ru").id)
        let app = Repo(store: store, words: Fixtures.words)
        func widget() -> Repo? { Store(dir: dir, migrateSettings: false).widgetRepo(words: Fixtures.words, cards: nil) }
        let builtIn = store.prefs.categories
        app.setCategories(builtIn, order: 0)
        app.step(1)
        let shown = try XCTUnwrap(widget())
        XCTAssertEqual(shown.current()?.key, try XCTUnwrap(app.current()).key)
        XCTAssertEqual(shown.categories, builtIn)
        XCTAssertFalse(shown.words.contains { $0.imported })
        app.setCategories(["M:fav"], order: 0)
        XCTAssertNil(widget())
        let section = try XCTUnwrap(app.words.first { $0.imported }?.importedSections.first)
        app.setCategories([section], order: 0)
        XCTAssertNil(widget())
        // Nothing imported is left for a list by mark.
        app.setCategories(["M:fav"], order: 0)
        try lib.delete("a", expected: lib.revision())
        XCTAssertEqual(widget()?.categories, ["M:fav"])
    }

    // Noon of 25 December 2026 in UTC.
    private let noon = 1_798_200_000_000

    // A card of an own deck shown and, if learned is not 0, learned so many days ago.
    private func study(_ lib: ImportLibrary, _ word: String, learned tag: String, shown: Int, learned: Int = 0) throws {
        let card = try XCTUnwrap(lib.cards(tag).first { $0.word == word })
        var p = ReciCore.Progress()
        p.seen = 1
        p.last = noon - shown * 86_400_000
        if learned != 0 { p.learnedAt = noon - learned * 86_400_000 }
        _ = try lib.update(card.id, before: ReciCore.Progress(), after: p)
    }

    func testTheFirstAnswerOfAWidgetTakesTheDaysOfTheCardsItDoesNotHold() throws {
        try importDeck(3, family: "a")
        try importDeck(3, family: "b")
        let lib = try importDeck(1, family: "c", translation: "en")
        try study(lib, "b1", learned: "ja", shown: 4, learned: 6)
        try study(lib, "c1", learned: "ja", shown: 9)
        let app = appRepo()
        let section = try XCTUnwrap(app.words.first { $0.cyr == "a1" }?.importedSections.first)
        app.setCategories([section], order: 0)
        app.step(1)
        let shown = try XCTUnwrap(widget(app.widgetCards()))
        XCTAssertFalse(shown.words.contains { !$0.cyr.hasPrefix("a") })
        let noon = self.noon
        shown.now = { noon }
        XCTAssertTrue(shown.answer(try XCTUnwrap(shown.current()), Mark.known))
        let days = shown.progressDays(), d = days.today
        XCTAssertEqual(Store(dir: dir).studyJournal(), StudyJournal(days: [d - 9, d - 6, d - 4, d], from: d))
        XCTAssertTrue(days.rowAtLeast)
    }

    func testOwnCardsAWidgetDoesNotHoldCountAsStudyBeforeEvenWhenTheLibraryCannotBeRead() throws {
        let lib = try importDeck(1, family: "a", learned: "sr")
        try study(lib, "a1", learned: "sr", shown: 1)
        let store = Store(dir: dir)
        store.switchDeck(Decks.pick("sr", "ru").id)
        let app = Repo(store: store, words: Fixtures.words)
        app.setCategories(store.prefs.categories, order: 0)
        app.step(1)
        let noon = self.noon
        func answer() throws -> Repo {
            let repo = try XCTUnwrap(Store(dir: dir, migrateSettings: false).widgetRepo(words: Fixtures.words, cards: nil))
            repo.now = { noon }
            XCTAssertTrue(repo.answer(try XCTUnwrap(repo.current()), Mark.dontKnow))
            return repo
        }
        try lib.rows("ALTER TABLE progress RENAME TO away")
        let unread = try answer(), d = unread.progressDays().today
        XCTAssertEqual(unread.store.studyJournal(), StudyJournal(days: [d], from: d))
        try lib.rows("ALTER TABLE away RENAME TO progress")
        app.reloadFromStore()
        app.resetAll()
        app.step(1)
        // An own deck of another language tells no days, but of study before.
        try importDeck(1, family: "b", learned: "ru", translation: "sr")
        try study(lib, "b1", learned: "ru", shown: 3)
        XCTAssertEqual(try answer().store.studyJournal(), StudyJournal(days: [d], from: d))
    }

    func testAShippedDeckWithoutALibraryNeedsNoNamedCards() throws {
        let store = Store(dir: dir)
        let repo = try XCTUnwrap(Store(dir: dir, migrateSettings: false).widgetRepo(words: Fixtures.words, cards: nil))
        XCTAssertNil(Repo(store: store, words: Fixtures.words).widgetCards())
        XCTAssertEqual(repo.categories, store.prefs.categories)
    }
}
