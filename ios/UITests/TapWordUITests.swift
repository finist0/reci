import XCTest

// A tap on a word of the language learned on a card opens the card of its base form, a word of
// several cards offers them, a speaker before each example says it and a hold copies it: the
// counterpart of TapWordTest.kt and web/tests/ui/tap-word.test.mjs, on the same cards.
final class TapWordUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
    }

    // Stress marks and case aside.
    private func same(_ word: String) -> NSPredicate { NSPredicate(format: "label ==[cd] %@", word) }

    private var headword: XCUIElement { app.staticTexts["headword"] }

    private func onCard(_ word: String, _ message: String = "") {
        let shown = app.staticTexts.matching(identifier: "headword").matching(same(word)).firstMatch
        XCTAssertTrue(shown.waitForExistence(timeout: 10), "not on «\(word)» \(message): «\(headword.label)»")
    }

    // The card of a word, found by the search.
    private func open(_ word: String) {
        app.buttons["search"].tap()
        let field = app.textFields["searchField"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.typeText(word)
        let hit = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
        XCTAssertTrue(hit.waitForExistence(timeout: 10))
        hit.tap()
        onCard(word)
    }

    // A word of an example that opens cards; the words are looked up a moment after the card
    // shows.
    private func word(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: "word").matching(same(text)).firstMatch
    }

    func testATapOnAWordOfAnExampleOpensTheCardOfItsBaseForm() {
        open("велики")
        let w = word("кућу")
        XCTAssertTrue(w.waitForExistence(timeout: 20), "«кућу» opens no card")
        app.shown(w).tap()
        onCard("кућа")
        XCTAssertFalse(app.otherElements["card-choice"].exists)
    }

    // The headword of the card in its own example and a word without a card are no links, and a
    // tap on them or on a translation leaves the card where it is.
    func testTheHeadwordAndAWordWithoutACardOpenNothing() {
        open("велики")
        XCTAssertTrue(word("кућу").waitForExistence(timeout: 20))
        XCTAssertFalse(word("твог").exists, "«твог» is a link")
        XCTAssertFalse(word("вѐлику").exists || word("велику").exists, "the headword is a link")
        let plain = app.staticTexts.matching(same("твог")).firstMatch
        XCTAssertTrue(plain.exists)
        app.shown(plain).tap()
        app.shown(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Это большая проблема")).firstMatch).tap()
        onCard("велики", "after a tap on a word without a card")
        XCTAssertFalse(app.otherElements["card-choice"].exists)
    }

    // A speaker before each example; a tap on it says the example and stays on the card.
    func testASpeakerBeforeEachExample() {
        open("велики")
        let speakers = app.buttons.matching(identifier: "example-speaker")
        XCTAssertTrue(speakers.firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(speakers.count, 3)
        XCTAssertEqual(speakers.firstMatch.label, "Произнести пример")
        app.shown(speakers.firstMatch).tap()
        onCard("велики", "after the speaker")
    }

    // «Немам» is a form of «имати» and of «немати»: both are offered under it, the more frequent
    // first, and the one picked opens.
    func testAWordOfSeveralCardsOffersThemTheMostFrequentFirst() {
        open("време")
        let w = word("Немам")
        XCTAssertTrue(w.waitForExistence(timeout: 20), "«Немам» opens no card")
        app.shown(w).tap()
        let choices = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'"))
        XCTAssertTrue(choices.firstMatch.waitForExistence(timeout: 5), "no cards offered")
        XCTAssertEqual(choices.count, 2)
        // The headwords carry their stress marks.
        let first = NSPredicate(format: "SELF BEGINSWITH[cd] %@", "имати"), second = NSPredicate(format: "SELF BEGINSWITH[cd] %@", "немати")
        XCTAssertTrue(first.evaluate(with: choices.element(boundBy: 0).label), choices.element(boundBy: 0).label)
        XCTAssertTrue(second.evaluate(with: choices.element(boundBy: 1).label), choices.element(boundBy: 1).label)
        onCard("време", "while the cards are offered")
        choices.element(boundBy: 1).tap()
        onCard("немати")
    }

    // A hold on an example offers to copy it, and opens nothing.
    func testAHoldOnAnExampleOffersToCopyIt() {
        open("велики")
        let w = word("кућу")
        XCTAssertTrue(w.waitForExistence(timeout: 20))
        app.shown(w).press(forDuration: 1.2)
        let copy = app.buttons["copy"]
        XCTAssertTrue(copy.waitForExistence(timeout: 3), "no «Скопировать» on a hold")
        copy.tap()
        onCard("велики", "after a hold")
    }

    // A note of the card in the user's language: its Serbian words open their cards, its Russian
    // ones nothing.
    func testASerbianWordOfANoteOpensItsCard() {
        open("велики")
        let w = word("Јелен")
        XCTAssertTrue(w.waitForExistence(timeout: 20), "«Јелен» of the note opens no card")
        XCTAssertFalse(word("форма").exists, "a Russian word is a link")
        app.shown(w).tap()
        onCard("јелен")
    }
}
