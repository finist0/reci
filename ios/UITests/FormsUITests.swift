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
        row.tap()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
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
}
