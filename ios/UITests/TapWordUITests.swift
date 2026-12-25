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
        XCTAssertTrue(app.startFresh())
    }

    // Stress marks and case aside.
    private func same(_ word: String) -> NSPredicate { NSPredicate(format: "label ==[cd] %@", word) }

    private var headword: XCUIElement { app.staticTexts["headword"] }

    // The headword of the card of a word.
    private func card(_ word: String) -> XCUIElement {
        app.staticTexts.matching(identifier: "headword").matching(same(word)).firstMatch
    }

    // The card of a word alone: during a push or a pop both cards are in the tree.
    private func onCard(_ word: String, _ message: String = "") {
        let all = app.staticTexts.matching(identifier: "headword")
        XCTAssertTrue(eventually { card(word).exists && all.count == 1 },
                      "not on «\(word)» alone \(message): \(all.allElementsBoundByIndex.map { "«\($0.label)»" })")
    }

    // The card of a word, found by the search.
    private func open(_ word: String) {
        app.openFound(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch, by: word, .shows(card(word)))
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

    // «здание» is a meaning of «кућа» and stands nowhere else on its card. Hidden from VoiceOver, it
    // is not among the elements.
    func testACoveredTranslationIsNoElementUntilItIsShown() {
        app.launchArguments = fresh + ["-uitest-cover", "-uitest-current", "кућа"]
        app.launch()
        let cover = app.buttons["Показать перевод"].firstMatch
        XCTAssertTrue(cover.appears(within: uiLoad))
        onCard("кућа")
        let meaning = app.descendants(matching: .any).matching(same("здание")).firstMatch
        XCTAssertFalse(meaning.exists, "the covered translation can be read")
        app.shown(cover).tap(.shows(meaning))
        XCTAssertFalse(cover.exists)
    }

    func testATapOnAWordOfAnExampleOpensTheCardOfItsBaseForm() {
        open("велики")
        let w = word("кућу")
        XCTAssertTrue(w.appears(within: uiWait), "«кућу» opens no card")
        app.shown(w).tap(.shows(card("кућа")))
        onCard("кућа")
        XCTAssertFalse(app.otherElements["card-choice"].exists)
    }

    // The headword of the card in its own example and a word without a card are no links, and a
    // tap on them leaves the card where it is.
    func testTheHeadwordAndAWordWithoutACardOpenNothing() {
        open("велики")
        XCTAssertTrue(word("кућу").appears(within: uiWait))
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
        XCTAssertTrue(speakers.firstMatch.appears(within: uiWait))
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
        XCTAssertTrue(w.appears(within: uiWait), "«Немам» opens no card")
        let choices = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'"))
        app.shown(w).tap(.shows(choices.firstMatch))
        XCTAssertTrue(choices.firstMatch.appears(within: uiWait), "no cards offered")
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
        XCTAssertTrue(w.appears(within: uiWait))
        let copy = app.buttons["copy"]
        app.shown(w).press(forDuration: 1.2, .shows(copy))
        XCTAssertTrue(copy.appears(within: uiWait), "no «Скопировать» on a hold")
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
        XCTAssertTrue(w.appears(within: uiWait), "«Јелен» of the note opens no card")
        XCTAssertFalse(word("форма").exists, "a Russian word is a link")
        app.shown(w).tap(.shows(card("јелен")))
        onCard("јелен")
    }

    // A Russian word of the note opens its card of ru-sr for a look only: the header names the
    // direction, no answers and no star; back is the card it came from.
    func testARussianWordOfANoteOpensItsCardInTheRussianDeckForALook() {
        open("велики")
        let w = foreign("форма")
        XCTAssertTrue(w.appears(within: uiWait), "«форма» of the note is not there")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        XCTAssertTrue(app.staticTexts["ru → sr"].appears(within: uiWait), "the header names the direction")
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
        XCTAssertTrue(w.appears(within: uiWait), "«стоит» of the note is not there")
        let choices = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'"))
        app.shown(w).tap(.shows(choices.firstMatch))
        XCTAssertTrue(choices.firstMatch.appears(within: uiWait), "no cards offered")
        XCTAssertEqual(choices.count, 2)
        XCTAssertTrue(NSPredicate(format: "SELF BEGINSWITH[cd] %@", "стоить").evaluate(with: choices.element(boundBy: 0).label), choices.element(boundBy: 0).label)
        XCTAssertTrue(NSPredicate(format: "SELF BEGINSWITH[cd] %@", "стоять").evaluate(with: choices.element(boundBy: 1).label), choices.element(boundBy: 1).label)
        onCard("велики", "while the cards are offered")
        wholeInTheWindow(choices)
        choices.element(boundBy: 1).tap(.shows(app.staticTexts["ru → sr"]))
        XCTAssertTrue(app.staticTexts["ru → sr"].appears(within: uiWait), "the header names the direction")
        onCard("стоять")
    }

    // «уже» is a card of ru-sr and a form of узкий: the card of the headword opens, nothing is
    // offered.
    func testARussianHeadwordOpensItsCardNotTheCardsItIsAFormOf() {
        open("велики")
        let w = foreign("уже")
        XCTAssertTrue(w.appears(within: uiWait), "«уже» of the note is not there")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        XCTAssertTrue(app.staticTexts["ru → sr"].appears(within: uiWait), "the header names the direction")
        onCard("уже")
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'")).firstMatch.exists)
    }

    // A Russian word without a card of ru-sr: the tap leaves the card where it is. «выделенном»
    // is a participle, which the forms leave out («конкретном» opens конкретный by its forms).
    func testARussianWordWithoutACardOpensNothing() {
        open("велики")
        let w = foreign("выделенном")
        XCTAssertTrue(w.appears(within: uiWait), "«выделенном» of the note is not there")
        app.shown(w).tap(.stays(headword))
        onCard("велики", "after a tap on a Russian word without a card")
        XCTAssertFalse(app.staticTexts["ru → sr"].exists)
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'")).firstMatch.exists)
    }

    // The words of a phrase in its examples are its parts: each opens its own card.
    func testTheWordsOfAPhraseOpenTheirCards() {
        open("слабо те чујем")
        let w = word("те")
        XCTAssertTrue(w.appears(within: uiWait), "«те» of the phrase opens no card")
        app.shown(w).tap(.shows(card("ти")))
        onCard("ти")
    }

    // The translations of the examples and the meanings are in Russian: their words open their
    // cards in the Russian deck, for a look, as those of a note do.
    func testARussianWordOfTheTranslationOfAnExampleOpensItsCardForALook() {
        open("захваљивати")
        let w = foreign("Благодарю")
        XCTAssertTrue(w.appears(within: uiWait), "«Благодарю» of the translation is not there")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        onCard("благодарить")
    }

    func testARussianWordOfAMeaningOpensItsCardForALook() {
        open("слабо те чујем")
        let w = foreign("плохо")
        XCTAssertTrue(w.appears(within: uiWait), "«плохо» of the meaning is not there")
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
        XCTAssertTrue(w.appears(within: uiWait), "«грязь» of the related row is no word of its own")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        XCTAssertTrue(app.staticTexts["ru → sr"].appears(within: uiWait), "the header names the direction")
        onCard("грязь")
        app.buttons["back"].firstMatch.tap(.shows(card("прљав")))
        onCard("прљав", "after back")
        let word = relatedWord("прљавштина")
        XCTAssertTrue(word.appears(within: uiWait), "no button of «прљавштина»")
        app.shown(word).tap(.shows(card("прљавштина")))
        onCard("прљавштина")
        XCTAssertFalse(app.staticTexts["ru → sr"].exists, "the word opened a card of ru-sr")
    }

    // «испачкать» of упрљати has no card of ru-sr, and упрљати none of sr-ru: the tap leaves the
    // card where it is.
    func testAWordOfATranslationWithoutACardOpensNothing() {
        open("прљав")
        let w = foreign("испачкать")
        XCTAssertTrue(w.appears(within: uiWait), "«испачкать» of the related row is no word of its own")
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
            XCTAssertTrue(w.appears(within: uiWait), "«\(word)» of the related row is no word of its own")
            app.shown(w).tap(.shows(app.staticTexts["sr → ru"]))
            XCTAssertTrue(app.staticTexts["sr → ru"].appears(within: uiWait), "the header names the direction")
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
        XCTAssertTrue(w.appears(within: uiWait), "«dirt» of the related row is no word of its own")
        XCTAssertFalse(foreign("dirt").exists, "an English word waits for a tap")
        app.shown(w).tap(.stays(headword))
        onCard("прљав", "after a tap on an English word")
    }

    // The Russian card «грязь», only looked at, opened from прљав. With an argument that says how
    // the cards of its deck come in, прљав is opened with no search, which would hold the deck
    // before the tap.
    private func lookAtDirt(decks: String? = nil) {
        if let decks {
            app.terminate()
            app.launchArguments = fresh + [decks, "-uitest-open", "w:прљав"]
            app.launch()
            onCard("прљав")
        } else {
            open("прљав")
        }
        let w = foreign("грязь")
        XCTAssertTrue(w.appears(within: uiWait), "«грязь» of the related row is no word of its own")
        app.shown(w).tap(.shows(app.staticTexts["ru → sr"]))
        onCard("грязь")
    }

    // On a card only looked at, a Russian word opens its card of ru-sr, for a look too, and a
    // Serbian word its card of sr-ru, the deck learned, with its answers: on «грязь» «Машина» of
    // an example and «прљав» of the translation of a related word.
    func testOnACardOnlyLookedAtEachWordOpensItsCardInTheDeckOfItsLanguage() {
        lookAtDirt()
        let w = word("Машина")
        XCTAssertTrue(w.appears(within: uiWait), "«Машина» of a card only looked at opens no card")
        app.shown(w).tap(.shows(card("машина")))
        onCard("машина")
        XCTAssertTrue(app.staticTexts["ru → sr"].exists, "the card of ru-sr is no look")
        XCTAssertFalse(app.buttons["Знаю"].exists, "answers on a card only looked at")
        app.buttons["back"].firstMatch.tap(.shows(card("грязь")))
        onCard("грязь", "after back")
        let gloss = foreign("прљав")
        XCTAssertTrue(gloss.appears(within: uiWait), "«прљав» of the related row is no word of its own")
        app.shown(gloss).tap(.shows(app.buttons["Знаю"]))
        onCard("прљав")
        XCTAssertFalse(app.staticTexts["ru → sr"].exists, "the card of the deck learned opened for a look")
        XCTAssertTrue(app.buttons["Знаю"].exists, "no answers on the card of the deck learned")
    }

    // «стоит» on «грязь» is a form of стоить and of стоять of ru-sr: both are offered, and the one
    // picked opens for a look.
    func testOnACardOnlyLookedAtAWordOfTwoCardsOffersThoseOfItsDeck() {
        lookAtDirt()
        pickStand()
    }

    // The same before the deck of the card is in: the cards offered are read alone. TapWordUiTest.kt
    // onACardOnlyLookedAtBeforeItsDeckIsInAWordOfTwoCardsOffersThemAll on Android.
    func testOnACardOnlyLookedAtBeforeItsDeckIsInAWordOfTwoCardsOffersThemAll() {
        lookAtDirt(decks: "-uitest-decks-wait")
        pickStand()
    }

    // A tap on «стоит» of «грязь» offers both its cards, and стоять is picked.
    private func pickStand() {
        let w = word("стоит")
        XCTAssertTrue(w.appears(within: uiWait), "«стоит» of a card only looked at opens no card")
        let choices = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:'"))
        app.shown(w).tap(.shows(choices.firstMatch))
        XCTAssertTrue(choices.firstMatch.appears(within: uiWait), "no cards offered")
        XCTAssertEqual(choices.count, 2)
        let pick = choices.matching(NSPredicate(format: "label BEGINSWITH[cd] %@", "стоять")).firstMatch
        XCTAssertTrue(pick.exists, "стоять is not offered")
        pick.tap(.shows(card("стоять")))
        onCard("стоять")
        XCTAssertTrue(app.staticTexts["ru → sr"].exists, "the card of ru-sr is no look")
    }

    // A word of a row of a card shown as a link: its button, labelled with the word and a "›".
    private func linkedRow(_ word: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH[cd] %@", word + " ›")).firstMatch
    }

    // A card of ru-sr a tap opens before its deck is in, read alone, links its rows at once: on
    // грязь the antonym чистота and the related грязный, and грязный opens its card, read alone
    // too, whose rows link as well. Before, they read as words to say aloud until the deck came.
    // The cards of ru-sr never come in ("-uitest-decks-wait"). TapWordUiTest.kt
    // theRowsOfACardOpenedBeforeItsDeckIsInLinkAtOnce on Android.
    func testTheRowsOfACardOpenedBeforeItsDeckIsInLinkAtOnce() {
        lookAtDirt(decks: "-uitest-decks-wait")
        for word in ["чистота", "грязный"] {
            XCTAssertTrue(linkedRow(word).appears(within: uiWait), "«\(word)» is no link on the card read alone")
        }
        app.shown(linkedRow("грязный")).tap(.shows(card("грязный")))
        onCard("грязный")
        XCTAssertTrue(app.staticTexts["ru → sr"].exists, "the link left the deck of the card")
        for word in ["грязь", "чистый"] {
            XCTAssertTrue(linkedRow(word).appears(within: uiWait), "«\(word)» is no link on the card read alone")
        }
    }

    // The deck of ru-sr comes in while a finger is on a word of «грязь» read alone
    // ("-uitest-decks-on-touch"): the tap still opens the card of the word. Before, the words had
    // no cards for the moment the whole deck took their place, and the tap was lost.
    // TapWordUiTest.kt aTapOnAWordAsTheDeckOfItsCardComesInOpensItsCard on Android.
    func testATapOnAWordAsTheDeckOfItsCardComesInOpensItsCard() {
        lookAtDirt(decks: "-uitest-decks-on-touch")
        // The cards its rows name come after the card, and redraw it too.
        XCTAssertTrue(linkedRow("чистота").appears(within: uiWait), "«чистота» is no link on the card read alone")
        let w = word("Машина")
        XCTAssertTrue(w.appears(within: uiWait), "«Машина» of a card only looked at opens no card")
        // Before the drags, which push older lines out of the touch log.
        XCTAssertTrue(eventually { (touchLog() ?? "").contains("deck ru-sr is read") }, "the deck of ru-sr was not read")
        // The word is in view, and the drags that brought it there are over, before the touch that
        // lets the deck in is asked for.
        let target = app.shown(w)
        Reuse.post("rs.finist.reci.uitest-touch")
        XCTAssertTrue(eventually { (touchLog() ?? "").contains("app: armed") }, "the app did not hear that the next touch lets the deck in")
        // Long enough for the deck to take its place, shorter than the hold that copies.
        target.press(forDuration: 0.2, .shows(card("машина")))
        // One touch since, and the deck came in before its lift: neither a drag nor a second tap
        // let it in.
        let log = touchLog() ?? ""
        let since = log.components(separatedBy: "app: armed").last ?? ""
        let down = since.components(separatedBy: "ended (").first ?? ""
        XCTAssertTrue(since.components(separatedBy: " began (").count == 2 && down.contains("deck ru-sr came in"),
                      "the moment under test was missed: the deck of ru-sr did not come in under the finger that tapped the word: \(log)")
        onCard("машина")
    }
}
