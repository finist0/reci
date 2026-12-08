import XCTest

// The table of forms of a noun, the counterpart of FormsUiTest.kt and web/tests/ui/forms.test.mjs.
final class FormsUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
    }

    private func card(_ word: String) {
        let field = app.textFields["searchField"]
        // A tap at once after the start is now and then lost: tap again if no search opens.
        XCTAssertTrue(app.buttons["Поиск"].tap(opening: field))
        field.tap()
        field.typeText(word)
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 3))
        // The newest simulator now and then loses the tap on the row: tap again if no card opens.
        XCTAssertTrue(row.tap(opening: app.staticTexts["headword"]))
    }

    private func forms(_ word: String) {
        card(word)
        app.shown(app.buttons["forms-link"]).tap(opening: row("nom"))
    }

    private func row(_ c: String) -> XCUIElement { app.descendants(matching: .any)["forms-" + c].firstMatch }

    func testANounLeadsToItsOwnTableInsteadOfTheTopicLinks() {
        card("вожња")
        XCTAssertTrue(app.buttons["forms-link"].exists)
        XCTAssertFalse(app.buttons["§ Предлоги и падежи"].exists, "no § links under a noun with a table")
        app.shown(app.buttons["forms-link"]).tap(opening: row("nom"))
        XCTAssertTrue(row("gen").label.contains("без нових вожњи"), row("gen").label)
        XCTAssertFalse(row("voc").exists, "a lifeless noun has no vocative")
    }

    func testAnIrregularWordSaysWhatIsSpecialAndALivingBeingHasAVocative() {
        forms("брат")
        XCTAssertEqual(app.staticTexts["forms-irregular"].label, "особое склонение: мн. ч. браћа")
        XCTAssertTrue(row("voc").label.contains("нови брате"), row("voc").label)
        XCTAssertTrue(row("ins").label.contains("са новим братом"), row("ins").label)
    }

    func testAThingTakesNoSaInTheInstrumental() {
        forms("кућа")
        XCTAssertTrue(row("ins").label.contains("новом кућом"), row("ins").label)
        XCTAssertFalse(row("ins").label.contains("са "), row("ins").label)
    }

    func testAMasculineInAAgreesAsAFeminineInThePlural() {
        forms("судија")
        XCTAssertTrue(row("nom").label.contains("нове судије"), row("nom").label)
    }

    func testTheLinksUnderTheTableOpenTheReference() {
        forms("кућа")
        let link = app.buttons.matching(NSPredicate(format: "label BEGINSWITH '§ '")).firstMatch
        let title = String(link.label.dropFirst(2))
        app.shown(link).tap()
        XCTAssertTrue(app.staticTexts[title].waitForExistence(timeout: 5), "the article \(title) opens")
    }

    func testANounWithoutATableKeepsItsTopicLinks() {
        card("сафари")
        XCTAssertFalse(app.buttons["forms-link"].exists)
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH '§ '")).firstMatch.exists)
    }

    // --- The cases short, the popup of a case ---

    private func caseButton(_ c: String) -> XCUIElement { app.buttons["forms-case-" + c] }
    private var popup: XCUIElement { app.descendants(matching: .any)["forms-popup"].firstMatch }

    // A tap on the short name of a case, and its popup on screen.
    private func open(_ c: String) {
        app.shown(caseButton(c)).tap()
        XCTAssertTrue(popup.waitForExistence(timeout: 5), "no popup for \(c)")
    }

    // The texts of the popup in their order.
    private func popupTexts() -> [String] { popup.staticTexts.allElementsBoundByIndex.map(\.label) }

    // A tap outside the popup, which closes it: on the region a popover leaves around itself, or
    // on the screen, at its right edge, in the half the popup is not in. The middle of the region,
    // where a plain tap on it goes, may be under the popup on a small screen.
    private func tapOutside() {
        let region = app.otherElements["PopoverDismissRegion"]
        let screen = app.windows.firstMatch.frame
        let dy: CGFloat = popup.frame.midY > screen.midY ? 0.3 : 0.97
        (region.exists ? region : app).coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: dy)).tap()
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: popup)
        XCTAssertEqual(XCTWaiter().wait(for: [gone], timeout: 5), .completed, "the popup stayed")
    }

    func testTheCasesAreShortAndVoiceOverHearsThemWhole() {
        forms("кућа")
        let full = ["nom": "именительный", "gen": "родительный", "dat": "дательный", "acc": "винительный", "ins": "творительный", "loc": "местный"]
        for (c, name) in full { XCTAssertEqual(caseButton(c).label, name, c) }
        XCTAssertFalse(caseButton("voc").exists, "a lifeless noun has no vocative")
        // The questions are in the popup now, not in the table.
        XCTAssertFalse(app.staticTexts["кога? чега?"].exists)
        XCTAssertFalse(popup.exists)
    }

    func testARowReadsAsThePhrasesOfItsNumbers() {
        forms("кућа")
        XCTAssertTrue(row("gen").label.contains("без нове куће"), row("gen").label)
        XCTAssertTrue(row("gen").label.contains("без нових кућа"), row("gen").label)
        XCTAssertFalse(row("gen").label.contains("родительный"), "the case is a button of its own: \(row("gen").label)")
    }

    func testATapOnACaseOpensItsNameQuestionsAndArticleAndLightsItsRow() {
        forms("кућа")
        open("dat")
        XCTAssertEqual(Array(popupTexts().prefix(2)), ["Дательный падеж", "коме? чему? — кому? чему?"])
        XCTAssertTrue(popup.buttons["§ Падежи: обзор"].exists, "the link to the article")
        XCTAssertTrue(row("dat").isSelected, "the row of the case is lit")
        XCTAssertFalse(row("gen").isSelected)
    }

    func testATapOutsideClosesThePopupAndKeepsTheTable() {
        forms("кућа")
        open("acc")
        tapOutside()
        XCTAssertFalse(row("acc").isSelected)
        XCTAssertTrue(row("nom").exists, "still the table")
        // And it opens again.
        open("acc")
        XCTAssertEqual(popupTexts().first, "Винительный падеж")
    }

    func testTheLinkOfThePopupOpensTheArticleOnTheCases() {
        forms("кућа")
        open("dat")
        popup.buttons["§ Падежи: обзор"].tap()
        XCTAssertTrue(app.staticTexts["Падежи: обзор"].waitForExistence(timeout: 5), "the article on the cases opens")
        app.buttons["back"].tap()
        XCTAssertTrue(row("nom").waitForExistence(timeout: 5))
        XCTAssertFalse(popup.exists, "the popup stays closed after the article")
    }

    func testALivingBeingIsAskedSKimAndTheVocativeAsksNothing() {
        forms("брат")
        XCTAssertEqual(caseButton("voc").label, "звательный")
        open("ins")
        XCTAssertEqual(Array(popupTexts().prefix(2)), ["Творительный падеж", "с ким? — с кем?"])
        tapOutside()
        open("voc")
        XCTAssertEqual(Array(popupTexts().prefix(2)), ["Звательный падеж", "обращение"])
    }

    func testAThingIsAskedChimeAndTheLocativeAsksAboutIt() {
        forms("кућа")
        open("ins")
        XCTAssertEqual(Array(popupTexts().prefix(2)), ["Творительный падеж", "чиме? — чем?"])
        tapOutside()
        open("loc")
        XCTAssertEqual(Array(popupTexts().prefix(2)), ["Местный падеж", "о коме? о чему? — о ком? о чём?"])
    }

    // The popup of the last row stays whole on the screen.
    func testThePopupOfTheLastCaseIsWholeOnTheScreen() {
        forms("брат")
        open("loc")
        let screen = app.windows.firstMatch.frame
        XCTAssertTrue(screen.contains(popup.frame), "\(popup.frame) in \(screen)")
    }
}
