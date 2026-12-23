import XCTest
@testable import ReciCore

// What the lock screen card widget shows, before the app ran, with words left and without.
final class LockCardTests: XCTestCase {
    private func repo() -> Repo { Repo(store: Fixtures.tempStore(), words: Fixtures.words) }

    func testBeforeTheAppRanItAsksToOpenIt() {
        XCTAssertEqual(LockCard.of(nil), LockCard(title: nil, subtitle: "Откройте приложение", recall: false))
    }

    func testWithTheWordsUsedUpItSuggestsOthers() {
        let r = repo()
        r.setCategories(["M:fav"], order: 0)
        r.step(1)
        XCTAssertNil(r.current())
        XCTAssertEqual(LockCard.of(r).subtitle, "Слова закончились: выберите другие в приложении")
    }

    func testANewWordShowsTheWordAndARecalledOneItsTranslation() {
        let r = repo()
        r.step(1)
        let w = r.current()!
        let sr = w.examples[0].text.replacingOccurrences(of: "[", with: "").replacingOccurrences(of: "]", with: "")
        XCTAssertEqual(LockCard.of(r), LockCard(title: r.prefs.headword(w), subtitle: w.meanings.prefix(2).joined(separator: ", "),
                                                recall: false, example: sr))
        var p = r.prefs
        p.cardMode = 1
        r.prefs = p
        XCTAssertEqual(LockCard.of(r).subtitle, "вспомните слово")
        XCTAssertTrue(LockCard.of(r).recall)
        // The Serbian sentence would give the word away; its translation is the hint.
        XCTAssertEqual(LockCard.of(r).example, "«\(w.examples[0].tr)»")
    }

    func testARecalledWordIsNotGivenAwayByItsTranslation() {
        let full = Fixtures.words.first { $0.key == "пробудити" }!
        XCTAssertEqual(full.hiddenMeanings, ["разбудить", "проснуться (…)"])
        XCTAssertEqual(Fixtures.words.first { $0.key == "мама" }!.hiddenMeanings, ["мама"])
        // The widget reads the short copy of the deck the app writes for it.
        let deck = Decks.deck("sr-ru")
        let w = try! Word.decode(Word.shortDeck([full], deck: deck), deck: deck)[0]
        let r = Repo(store: Fixtures.tempStore(), words: [w])
        r.setCategories(["L\(w.level)"], order: 0)
        var p = r.prefs
        p.cardMode = 1
        r.prefs = p
        r.step(1)
        XCTAssertEqual(LockCard.of(r).title, "разбудить, проснуться (…)")
        let mama = Fixtures.words.first { $0.key == "мама" }!
        let short = String(decoding: try! Word.shortDeck([mama], deck: deck), as: UTF8.self)
        XCTAssertFalse(short.contains("recall"), short)
    }

    func testAnImportedCardKeepsTheTextOfItsDeck() {
        let card = LibraryCard(id: "I:1", translation: "ru", word: "kuća", meaning: "dom; kuća", example: "Moja [kuća] \\[1\\]",
                               gloss: "Мой дом", note: "", progress: nil, sections: ["S:1"])
        let w = Word(card: card, pair: LanguagePair(learned: "sr", translation: "ru"))
        let r = Repo(store: Fixtures.tempStore(), words: [w], includeImports: false, selection: ["S:1"])
        var p = r.prefs
        p.latinFirst = false
        r.prefs = p
        r.step(1)
        XCTAssertEqual(LockCard.of(r), LockCard(title: "kuća", subtitle: "dom, kuća", recall: false, example: "Moja kuća [1]"))
        p = r.prefs
        p.cardMode = 1
        r.prefs = p
        XCTAssertEqual(LockCard.of(r), LockCard(title: "dom, kuća", subtitle: "вспомните слово", recall: true, example: "«Мой дом»"))
    }

    func testShowingTheCardNeitherMovesOnNorCounts() {
        let r = repo()
        r.step(1)
        let before = (r.prefs.cardCount, r.current()?.key, r.store.progress)
        _ = LockCard.of(Repo(store: Store(dir: r.store.dir), words: Fixtures.words))
        r.store.reload()
        XCTAssertEqual(r.prefs.cardCount, before.0)
        XCTAssertEqual(r.current()?.key, before.1)
        XCTAssertEqual(r.store.progress, before.2)

        let untouched = repo()
        _ = LockCard.of(untouched)
        XCTAssertEqual(untouched.prefs.cardCount, 0)
        XCTAssertNil(untouched.prefs.currentKey)
    }
}
