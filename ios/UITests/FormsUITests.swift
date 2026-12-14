import XCTest

// The table of forms of a noun, the counterpart of FormsUiTest.kt and web/tests/ui/forms.test.mjs.
final class FormsUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    private func card(_ word: String) {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        field.takeFocus()
        field.typeText(word)
        // At the largest text size a row is taller than the room above the keyboard of a small
        // phone: the return key puts the keyboard away.
        field.typeText("\n")
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
        XCTAssertTrue(app.inList(row), "no row \(word)")
        row.tap(.shows(app.staticTexts["headword"]))
    }

    private func forms(_ word: String) {
        card(word)
        app.shown(app.buttons["forms-link"]).tap(.shows(row("nom")))
    }

    private func row(_ c: String) -> XCUIElement { app.descendants(matching: .any)["forms-" + c].firstMatch }

    func testANounLeadsToItsOwnTableInsteadOfTheTopicLinks() {
        card("вожња")
        XCTAssertTrue(app.buttons["forms-link"].exists)
        XCTAssertFalse(app.buttons["§ Предлоги и падежи"].exists, "no § links under a noun with a table")
        app.shown(app.buttons["forms-link"]).tap(.shows(row("nom")))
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
        app.shown(link).tap(.shows(app.staticTexts[title]))
        XCTAssertTrue(app.staticTexts[title].waitForExistence(timeout: uiWait), "the article \(title) opens")
    }

    // After a long gender mark the chip goes to the next line whole, at the default text size and the
    // largest one, as in CardLayoutTest.kt.
    func testTheChipGoesBelowALongGenderMarkWhole() {
        for size in ["", "UICTContentSizeCategoryAccessibilityXXXL"] {
            for word in ["хлад", "злоупотреба"] {
                app.terminate()
                app.launchArguments = fresh + (size.isEmpty ? [] : ["-UIPreferredContentSizeCategoryName", size])
                app.launch()
                XCTAssertTrue(app.firstScreen())
                card(word)
                let chip = app.shown(app.buttons["forms-link"]).frame
                XCTAssertGreaterThan(chip.width, chip.height, "a squeezed chip of \(word) \(size): \(chip)")
                XCTAssertLessThanOrEqual(chip.maxX, app.windows.firstMatch.frame.maxX, "\(word) \(size)")
            }
        }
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
        app.shown(caseButton(c)).tap(.shows(popup))
        XCTAssertTrue(popup.waitForExistence(timeout: uiWait), "no popup for \(c)")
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
        (region.exists ? region : app).tap(at: CGVector(dx: 0.95, dy: dy), .hides(popup))
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: popup)
        XCTAssertEqual(XCTWaiter().wait(for: [gone], timeout: uiWait), .completed, "the popup stayed")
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
        popup.buttons["§ Падежи: обзор"].tap(.shows(app.staticTexts["Падежи: обзор"]))
        XCTAssertTrue(app.staticTexts["Падежи: обзор"].waitForExistence(timeout: uiWait), "the article on the cases opens")
        app.buttons["back"].tap(.shows(row("nom")))
        XCTAssertTrue(row("nom").waitForExistence(timeout: uiWait))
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
