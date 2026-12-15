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
    // tap on them leaves the card where it is.
    func testTheHeadwordAndAWordWithoutACardOpenNothing() {
        open("велики")
        XCTAssertTrue(word("кућу").waitForExistence(timeout: uiWait))
        XCTAssertFalse(word("твог").exists, "«твог» is a link")
        XCTAssertFalse(word("вѐлику").exists || word("велику").exists, "the headword is a link")
        let plain = app.staticTexts.matching(same("твог")).firstMatch
        XCTAssertTrue(plain.exists)
        app.shown(plain).tap(.stays(headword))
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

    // «стоит» is a form of стоить and of стоять, the headword of neither: both are offered, and the
    // one picked opens for a look.
    func testARussianFormOfTwoCardsOffersBoth() {
        open("велики")
        let w = foreign("стоит")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«стоит» of the note is not there")
        let choices = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'"))
        app.shown(w).tap(.shows(choices.firstMatch))
        XCTAssertTrue(choices.firstMatch.waitForExistence(timeout: uiWait), "no cards offered")
        XCTAssertEqual(choices.count, 2)
        XCTAssertTrue(NSPredicate(format: "SELF BEGINSWITH[cd] %@", "стоить").evaluate(with: choices.element(boundBy: 0).label), choices.element(boundBy: 0).label)
        XCTAssertTrue(NSPredicate(format: "SELF BEGINSWITH[cd] %@", "стоять").evaluate(with: choices.element(boundBy: 1).label), choices.element(boundBy: 1).label)
        onCard("велики", "while the cards are offered")
        wholeInTheWindow(choices)
        choices.element(boundBy: 1).tap(.shows(app.staticTexts["ru → sr"]))
        XCTAssertTrue(app.staticTexts["ru → sr"].waitForExistence(timeout: uiWait), "the header names the direction")
        onCard("стоять")
    }

    // «уже» is a card of ru-sr and a form of узкий: the card of the headword opens, nothing is
    // offered.
    func testARussianHeadwordOpensItsCardNotTheCardsItIsAFormOf() {
        open("велики")
        let w = foreign("уже")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«уже» of the note is not there")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        XCTAssertTrue(app.staticTexts["ru → sr"].waitForExistence(timeout: uiWait), "the header names the direction")
        onCard("уже")
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'")).firstMatch.exists)
    }

    // A Russian word without a card of ru-sr: the tap leaves the card where it is. «выделенном»
    // is a participle, which the forms leave out («конкретном» opens конкретный by its forms).
    func testARussianWordWithoutACardOpensNothing() {
        open("велики")
        let w = foreign("выделенном")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«выделенном» of the note is not there")
        app.shown(w).tap(.stays(headword))
        onCard("велики", "after a tap on a Russian word without a card")
        XCTAssertFalse(app.staticTexts["ru → sr"].exists)
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'")).firstMatch.exists)
    }

    // The words of a phrase in its examples are its parts: each opens its own card.
    func testTheWordsOfAPhraseOpenTheirCards() {
        open("слабо те чујем")
        let w = word("те")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«те» of the phrase opens no card")
        app.shown(w).tap(.shows(card("ти")))
        onCard("ти")
    }

    // The translations of the examples and the meanings are in Russian: their words open their
    // cards in the Russian deck, for a look, as those of a note do.
    func testARussianWordOfTheTranslationOfAnExampleOpensItsCardForALook() {
        open("захваљивати")
        let w = foreign("Благодарю")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«Благодарю» of the translation is not there")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        onCard("благодарить")
    }

    func testARussianWordOfAMeaningOpensItsCardForALook() {
        open("слабо те чујем")
        let w = foreign("плохо")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«плохо» of the meaning is not there")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        onCard("плохо")
    }

    // --- The translation of a word under «Ещё по теме»: its words are those of a note ---

    // A new install whose phone speaks `language`: (sr) gets ru-sr, (en) sr-en.
    private func relaunch(_ language: String) {
        app.terminate()
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(\(language))"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    // The word of a related row: the button that opens its card, its label the word with a "›".
    private func relatedWord(_ word: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH[cd] %@", word)).firstMatch
    }

    // прљав: «прља́вштина › — грязь». «грязь» opens the Russian card for a look, not the Serbian
    // прљавштина, and back is прљав; the Serbian word still opens its own card.
    func testTheTranslationOfARelatedWordOpensItsCardInTheRussianDeck() {
        open("прљав")
        let w = foreign("грязь")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«грязь» of the related row is no word of its own")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        XCTAssertTrue(app.staticTexts["ru → sr"].waitForExistence(timeout: uiWait), "the header names the direction")
        onCard("грязь")
        app.buttons["back"].firstMatch.tap(.shows(card("прљав")))
        onCard("прљав", "after back")
        let word = relatedWord("прљавштина")
        XCTAssertTrue(word.waitForExistence(timeout: uiWait), "no button of «прљавштина»")
        app.shown(word).tap(.shows(card("прљавштина")))
        onCard("прљавштина")
        XCTAssertFalse(app.staticTexts["ru → sr"].exists, "the word opened a card of ru-sr")
    }

    // «испачкать» of упрљати has no card of ru-sr, and упрљати none of sr-ru: the tap leaves the
    // card where it is.
    func testAWordOfATranslationWithoutACardOpensNothing() {
        open("прљав")
        let w = foreign("испачкать")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«испачкать» of the related row is no word of its own")
        app.shown(w).tap(.stays(headword))
        onCard("прљав", "after a tap on a Russian word without a card")
        XCTAssertFalse(app.staticTexts["ru → sr"].exists)
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'")).firstMatch.exists)
    }

    // The mirror: on грязный of ru-sr the translation «блато, прљавштина» is Serbian, and each of
    // its words opens its card of sr-ru for a look.
    func testOnARussianCardEachSerbianWordOfATranslationOpensItsSerbianCard() {
        relaunch("sr")
        open("грязный")
        for word in ["прљавштина", "блато"] {
            let w = foreign(word)
            XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«\(word)» of the related row is no word of its own")
            app.shown(w).tap(.shows(app.staticTexts["sr → ru"]))
            XCTAssertTrue(app.staticTexts["sr → ru"].waitForExistence(timeout: uiWait), "the header names the direction")
            onCard(word)
            app.buttons["back"].firstMatch.tap(.shows(card("грязный")))
            onCard("грязный", "after back")
        }
    }

    // No deck teaches English: the words of an English translation wait for no tap.
    func testAnEnglishTranslationOfARelatedWordOpensNothing() {
        relaunch("en")
        open("прљав")
        let w = app.staticTexts.matching(same("dirt")).firstMatch
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«dirt» of the related row is no word of its own")
        XCTAssertFalse(foreign("dirt").exists, "an English word waits for a tap")
        app.shown(w).tap(.stays(headword))
        onCard("прљав", "after a tap on an English word")
    }

    // On a card only looked at, its notes open nothing, and so does a translation of a related
    // word: «прљав» on the Russian card «грязь» leaves it where it is.
    func testOnACardOnlyLookedAtATranslationOpensNothing() {
        open("прљав")
        let w = foreign("грязь")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait))
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        onCard("грязь")
        let gloss = app.staticTexts.matching(same("прљав")).firstMatch
        XCTAssertTrue(gloss.waitForExistence(timeout: uiWait), "«прљав» of the related row is no word of its own")
        XCTAssertFalse(foreign("прљав").exists, "a word of a card only looked at waits for a tap")
        app.shown(gloss).tap(.stays(headword))
        onCard("грязь", "after a tap on a translation of a card only looked at")
        XCTAssertTrue(app.staticTexts["ru → sr"].exists)
    }

    // A word of a row of a card shown as a link: its button, labelled with the word and a "›".
    private func linkedRow(_ word: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH[cd] %@", word + " ›")).firstMatch
    }

    // A card of ru-sr a tap opens before its deck is in, read alone, links its rows at once: on
    // грязь the antonym чистота and the related грязный, and грязный opens its card, read alone
    // too, whose rows link as well. Before, they read as words to say aloud until the deck came.
    // The cards of ru-sr never come in ("-uitest-decks-wait"), and the card is opened with no
    // search, which would hold the deck before the tap. TapWordUiTest.kt
    // theRowsOfACardOpenedBeforeItsDeckIsInLinkAtOnce on Android.
    func testTheRowsOfACardOpenedBeforeItsDeckIsInLinkAtOnce() {
        app.terminate()
        app.launchArguments = fresh + ["-uitest-decks-wait", "-uitest-open", "w:прљав"]
        app.launch()
        onCard("прљав")
        let w = foreign("грязь")
        XCTAssertTrue(w.waitForExistence(timeout: uiWait), "«грязь» of the related row is no word of its own")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        onCard("грязь")
        for word in ["чистота", "грязный"] {
            XCTAssertTrue(linkedRow(word).waitForExistence(timeout: uiWait), "«\(word)» is no link on the card read alone")
        }
        app.shown(linkedRow("грязный")).tap(.shows(card("грязный")))
        onCard("грязный")
        XCTAssertTrue(app.staticTexts["ru → sr"].exists, "the link left the deck of the card")
        for word in ["грязь", "чистый"] {
            XCTAssertTrue(linkedRow(word).waitForExistence(timeout: uiWait), "«\(word)» is no link on the card read alone")
        }
    }
}
