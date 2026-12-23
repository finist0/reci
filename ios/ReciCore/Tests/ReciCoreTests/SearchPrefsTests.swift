import Foundation
import XCTest
@testable import ReciCore

// The search opens as it was left: the letters, the direction, the types of cards and the text.
final class SearchPrefsTests: XCTestCase {
    private func stored(_ store: Store) throws -> [String: Any] {
        let data = try Data(contentsOf: store.dir.appendingPathComponent("prefs.json"))
        return try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    func testAFreshInstallShowsTheLettersAndLooksForWords() {
        let store = Fixtures.tempStore()
        XCTAssertTrue(store.prefs.searchKeys)
        XCTAssertFalse(store.prefs.searchByMeaning)
    }

    func testTheSearchIsAsLeftAfterARestart() throws {
        let store = Fixtures.tempStore()
        store.prefs.searchKeys = false
        store.prefs.searchByMeaning = true
        store.savePrefs()
        let again = Store(dir: store.dir)
        XCTAssertFalse(again.prefs.searchKeys)
        XCTAssertTrue(again.prefs.searchByMeaning)
        // Under the names of the web version, so a progress file carries them over.
        let saved = try stored(again)
        XCTAssertEqual(saved["searchKeys"] as? Bool, false)
        XCTAssertEqual(saved["searchByMeaning"] as? Bool, true)

        again.prefs.searchKeys = true
        again.prefs.searchByMeaning = false
        again.savePrefs()
        let third = Store(dir: store.dir)
        XCTAssertTrue(third.prefs.searchKeys)
        XCTAssertFalse(third.prefs.searchByMeaning)
    }

    func testTheRepoSavesTheSearchAtOnce() {
        let r = Repo(store: Fixtures.tempStore(), words: Fixtures.words)
        var p = r.prefs
        p.searchKeys = false
        r.prefs = p
        XCTAssertFalse(Store(dir: r.store.dir).prefs.searchKeys)
    }

    func testPrefsOfAnEarlierVersionOpenTheSearchAsAFreshInstall() throws {
        let store = Fixtures.tempStore()
        let old: [String: Any] = ["deck": "sr-ru", "uiLang": "ru", "latinFirst": true, "currentKey": "да"]
        try JSONSerialization.data(withJSONObject: old).write(to: store.dir.appendingPathComponent("prefs.json"))
        let again = Store(dir: store.dir)
        XCTAssertTrue(again.prefs.latinFirst)
        XCTAssertTrue(again.prefs.searchKeys)
        XCTAssertFalse(again.prefs.searchByMeaning)
    }

    func testTheSearchIsTheSameInEveryDeck() {
        let store = Fixtures.tempStore()
        store.prefs.searchKeys = false
        store.prefs.searchByMeaning = true
        store.savePrefs()
        store.switchDeck("ru-sr")
        XCTAssertFalse(store.prefs.searchKeys)
        XCTAssertTrue(store.prefs.searchByMeaning)
        store.prefs.searchKeys = true
        store.switchDeck("sr-ru")
        XCTAssertTrue(store.prefs.searchKeys)
    }

    func testTheDirectionTheTypesAndTheTextAreKept() throws {
        let store = Fixtures.tempStore()
        XCTAssertNil(store.prefs.searchDir, "not chosen yet")
        XCTAssertEqual(store.prefs.searchOff, "")
        XCTAssertFalse(store.prefs.searchInText)
        store.prefs.searchDir = "ru"
        store.prefs.searchOff = "compare,articles"
        store.prefs.searchInText = true
        store.savePrefs()
        let again = Store(dir: store.dir)
        XCTAssertEqual(again.prefs.searchDir, "ru")
        XCTAssertEqual(again.prefs.searchOff, "compare,articles")
        XCTAssertTrue(again.prefs.searchInText)
        let saved = try stored(again)
        XCTAssertEqual(saved["searchDir"] as? String, "ru")
        XCTAssertEqual(saved["searchOff"] as? String, "compare,articles")
        XCTAssertEqual(saved["searchInText"] as? Bool, true)
    }

    func testAnOlderChoiceOfTranslationsReadsAsTheNativeDirection() throws {
        let store = Fixtures.tempStore()
        let old: [String: Any] = ["deck": "sr-ru", "uiLang": "ru", "searchByMeaning": true]
        try JSONSerialization.data(withJSONObject: old).write(to: store.dir.appendingPathComponent("prefs.json"))
        let p = Store(dir: store.dir).prefs
        XCTAssertNil(p.searchDir)
        XCTAssertEqual(SearchCore.effectiveDir(p.searchDir, p.searchByMeaning, p.deck.target, p.deck.native), "ru")
    }

    func testTheLettersAreOfferedOnlyForSerbian() {
        Fixtures.loadTables()
        XCTAssertEqual(Decks.deck("sr-ru").searchLetters(latinFirst: false).map(\.alphabet), ["ћирилица", "latinica"])
        XCTAssertEqual(Decks.deck("sr-en").searchLetters(latinFirst: true).map(\.alphabet), ["latinica", "ћирилица"])
        XCTAssertTrue(Decks.deck("ru-sr").searchLetters(latinFirst: false).isEmpty)
        XCTAssertTrue(Decks.deck("ru-en").searchLetters(latinFirst: false).isEmpty)
    }
}
