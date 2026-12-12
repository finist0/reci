import XCTest

// A tap on a word of the language learned on a card opens the card of its base form, a word of
// several cards offers them, a word of the user's language opens its card in the deck of that
// language for a look, a speaker before each example says it and a hold copies it: the
// counterpart of TapWordTest.kt and web/tests/ui/tap-word.test.mjs, on the same cards.
final class TapWordUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    // Stress marks and case aside.
    private func same(_ word: String) -> NSPredicate { NSPredicate(format: "label ==[cd] %@", word) }

    private var headword: XCUIElement { app.staticTexts["headword"] }

    // The headword of the card of a word.
    private func card(_ word: String) -> XCUIElement {
        app.staticTexts.matching(identifier: "headword").matching(same(word)).firstMatch
    }

    private func onCard(_ word: String, _ message: String = "") {
        XCTAssertTrue(card(word).waitForExistence(timeout: uiWait), "not on «\(word)» \(message): «\(headword.label)»")
    }

    // The card of a word, found by the search.
    private func open(_ word: String) {
        let field = app.textFields["searchField"]
        app.buttons["search"].tap(.shows(field))
        XCTAssertTrue(field.waitForExistence(timeout: uiWait))
        field.typeText(word)
        let hit = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
        XCTAssertTrue(hit.waitForExistence(timeout: uiWait))
        hit.tap(.shows(card(word)))
        onCard(word)
    }

    // Each card offered stands whole in the window: pinned under a word low on the screen, the
    // popover ran past the bottom of the window, where no scroll brought it clear.
    private func wholeInTheWindow(_ choices: XCUIElementQuery) {
        let window = app.windows.firstMatch.frame
        for i in 0..<choices.count {
            let f = choices.element(boundBy: i).frame
            XCTAssertTrue(window.contains(f), "card \(i) at \(f) is not whole in the window \(window)")
        }
    }

    // A word of an example that opens cards; the words are looked up a moment after the card
    // shows.
    private func word(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: "word").matching(same(text)).firstMatch
    }

    func testATapOnAWordOfAnExampleOpensTheCardOfItsBaseForm() {
        open("велики")
        let w = word("кућу")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«кућу» opens no card")
        app.shown(w).tap(.shows(card("кућа")))
        onCard("кућа")
        XCTAssertFalse(app.otherElements["card-choice"].exists)
    }

    // The headword of the card in its own example and a word without a card are no links, and a
    // tap on them or on a translation leaves the card where it is.
    func testTheHeadwordAndAWordWithoutACardOpenNothing() {
        open("велики")
        XCTAssertTrue(word("кућу").waitForExistence(timeout: uiWait))
        XCTAssertFalse(word("твог").exists, "«твог» is a link")
        XCTAssertFalse(word("вѐлику").exists || word("велику").exists, "the headword is a link")
        let plain = app.staticTexts.matching(same("твог")).firstMatch
        XCTAssertTrue(plain.exists)
        app.shown(plain).tap(.stays(headword))
        app.shown(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Это большая проблема")).firstMatch).tap(.stays(headword))
        onCard("велики", "after a tap on a word without a card")
        XCTAssertFalse(app.otherElements["card-choice"].exists)
    }

    // A speaker before each example; a tap on it says the example and stays on the card.
    func testASpeakerBeforeEachExample() {
        open("велики")
        let speakers = app.buttons.matching(identifier: "example-speaker")
        XCTAssertTrue(speakers.firstMatch.waitForExistence(timeout: uiWait))
        XCTAssertEqual(speakers.count, 3)
        XCTAssertEqual(speakers.firstMatch.label, "Произнести пример")
        app.shown(speakers.firstMatch).tap(.stays(headword))
        onCard("велики", "after the speaker")
    }

    // «Немам» is a form of «имати» and of «немати»: both are offered, the more frequent first,
    // and the one picked opens.
    func testAWordOfSeveralCardsOffersThemTheMostFrequentFirst() {
        open("време")
        let w = word("Немам")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«Немам» opens no card")
        let choices = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'"))
        app.shown(w).tap(.shows(choices.firstMatch))
        XCTAssertTrue(choices.firstMatch.waitForExistence(timeout: uiWait), "no cards offered")
        XCTAssertEqual(choices.count, 2)
        // The headwords carry their stress marks.
        let first = NSPredicate(format: "SELF BEGINSWITH[cd] %@", "имати"), second = NSPredicate(format: "SELF BEGINSWITH[cd] %@", "немати")
        XCTAssertTrue(first.evaluate(with: choices.element(boundBy: 0).label), choices.element(boundBy: 0).label)
        XCTAssertTrue(second.evaluate(with: choices.element(boundBy: 1).label), choices.element(boundBy: 1).label)
        onCard("време", "while the cards are offered")
        wholeInTheWindow(choices)
        choices.element(boundBy: 1).tap(.shows(card("немати")))
        onCard("немати")
    }

    // A hold on an example offers to copy it, and opens nothing.
    func testAHoldOnAnExampleOffersToCopyIt() {
        open("велики")
        let w = word("кућу")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait))
        let copy = app.buttons["copy"]
        app.shown(w).press(forDuration: 1.2, .shows(copy))
        XCTAssertTrue(copy.waitForExistence(timeout: uiWait), "no «Скопировать» on a hold")
        copy.tap(.hides(copy))
        onCard("велики", "after a hold")
    }

    // A word of the user's language: not marked, as which have a card is known only on the tap.
    private func foreign(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: "foreign-word").matching(same(text)).firstMatch
    }

    // A note of the card in the user's language: its Serbian words open their cards; its Russian
    // ones are no links of the deck learned.
    func testASerbianWordOfANoteOpensItsCard() {
        open("велики")
        let w = word("Јелен")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«Јелен» of the note opens no card")
        XCTAssertFalse(word("форма").exists, "a Russian word is a link")
        app.shown(w).tap(.shows(card("јелен")))
        onCard("јелен")
    }

    // A Russian word of the note opens its card of ru-sr for a look only: the header names the
    // direction, no answers and no star; back is the card it came from.
    func testARussianWordOfANoteOpensItsCardInTheRussianDeckForALook() {
        open("велики")
        let w = foreign("форма")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«форма» of the note is not there")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        XCTAssertTrue(app.staticTexts["ru → sr"].waitForExistence(timeout: uiWait), "the header names the direction")
        onCard("форма")
        XCTAssertFalse(app.buttons["Знаю"].exists, "no answers on a card only looked at")
        XCTAssertFalse(app.descendants(matching: .any)["favStar"].exists, "no star")
        app.buttons["back"].firstMatch.tap(.shows(card("велики")))
        onCard("велики", "after back")
    }

    // «уже» is a card of ru-sr and a form of «узкий»: both are offered, and the one picked opens
    // for a look.
    func testARussianWordOfTwoCardsOffersBoth() {
        open("велики")
        let w = foreign("уже")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«уже» of the note is not there")
        let choices = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'"))
        app.shown(w).tap(.shows(choices.firstMatch))
        XCTAssertTrue(choices.firstMatch.waitForExistence(timeout: uiWait), "no cards offered")
        XCTAssertEqual(choices.count, 2)
        XCTAssertTrue(NSPredicate(format: "SELF BEGINSWITH[cd] %@", "уже").evaluate(with: choices.element(boundBy: 0).label), choices.element(boundBy: 0).label)
        XCTAssertTrue(NSPredicate(format: "SELF BEGINSWITH[cd] %@", "узкий").evaluate(with: choices.element(boundBy: 1).label), choices.element(boundBy: 1).label)
        onCard("велики", "while the cards are offered")
        wholeInTheWindow(choices)
        choices.element(boundBy: 1).tap(.shows(app.staticTexts["ru → sr"]))
        XCTAssertTrue(app.staticTexts["ru → sr"].waitForExistence(timeout: uiWait), "the header names the direction")
        onCard("узкий")
    }

    // A Russian word without a card of ru-sr: the tap leaves the card where it is.
    func testARussianWordWithoutACardOpensNothing() {
        open("велики")
        let w = foreign("конкретном")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«конкретном» of the note is not there")
        app.shown(w).tap(.stays(headword))
        onCard("велики", "after a tap on a Russian word without a card")
        XCTAssertFalse(app.staticTexts["ru → sr"].exists)
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'")).firstMatch.exists)
    }
}
