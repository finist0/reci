import XCTest

// The stored tables of pronouns and numerals, the counterpart of FormsStoredUiTest.kt and
// web/tests/ui/forms-stored.test.mjs.
final class FormsStoredUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        XCTAssertTrue(app.startFresh())
    }

    // The card of a word, found by the search: its row starts with the word and goes on with no
    // letter, so that оба does not open обала.
    private func card(_ word: String) {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        field.takeFocus()
        field.typeText(word)
        let row = app.buttons.matching(NSPredicate(format: "label MATCHES %@", "(?s)\(word)(\\P{L}.*)?")).firstMatch
        XCTAssertTrue(row.appears(within: uiWait))
        row.tap(.shows(app.staticTexts["headword"]))
    }

    private func forms(_ word: String, first: String) {
        card(word)
        app.shown(app.buttons["forms-link"]).tap(.shows(el(first)))
    }

    private func el(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    // The label of an element, brought into view.
    private func label(_ id: String) -> String { app.shown(el(id)).label }

    func testAPersonalPronounLeadsToItsCasesInsteadOfTheTopicLinks() {
        card("ја")
        XCTAssertEqual(app.buttons["forms-link"].label, "склонение ›")
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label BEGINSWITH '§ '")).firstMatch.exists, "no § links on the card")
        app.shown(app.buttons["forms-link"]).tap(.shows(el("forms-stored-cases-nom")))
        XCTAssertTrue(label("forms-stored-cases-gen").contains("родительный"), label("forms-stored-cases-gen"))
        XCTAssertTrue(label("forms-stored-cases-gen").contains("мене / ме"), label("forms-stored-cases-gen"))
        XCTAssertTrue(label("forms-stored-cases-ins").contains("мном"), label("forms-stored-cases-ins"))
        XCTAssertFalse(label("forms-stored-cases-ins").contains("мноме"), "said only without a preposition")
        XCTAssertFalse(el("forms-stored-cases-voc").exists, "ja has no vocative")
        XCTAssertTrue(label("forms-stored-note").contains("без мене, према њему"), label("forms-stored-note"))
        XCTAssertTrue(app.shown(el("forms-topic-pronouns")).exists)
        XCTAssertTrue(app.shown(el("forms-topic-clitics")).exists)
    }

    func testAPossessivePronounShowsItsGendersAndTheAccusativeOfALivingBeing() {
        forms("мој", first: "forms-stored-sg-nom")
        XCTAssertTrue(label("forms-stored-sg-gen").contains("м. р., ср. р.: мог / мога / мојег / мојега"), label("forms-stored-sg-gen"))
        XCTAssertTrue(label("forms-stored-sg-acc").contains("мој (град), мог / мога / мојег / мојега (брата)"), label("forms-stored-sg-acc"))
        XCTAssertFalse(el("forms-stored-sg-voc").exists)
        XCTAssertTrue(label("forms-stored-pl-gen").contains("м. р., ср. р., ж. р.: мојих"), label("forms-stored-pl-gen"))
    }

    func testObaShowsOnlyItsPlural() {
        forms("оба", first: "forms-stored-pl-nom")
        XCTAssertTrue(label("forms-stored-pl-gen").contains("м. р., ср. р.: обају"), label("forms-stored-pl-gen"))
        XCTAssertFalse(el("forms-stored-sg-nom").exists)
        XCTAssertTrue(label("forms-stored-note").contains("са оба брата"), label("forms-stored-note"))
    }

    func testAnOrdinalNumeralHasTheTableOfAnAdjective() {
        forms("трећи", first: "forms-sg-nom")
        XCTAssertTrue(label("forms-agree-sg").contains("трећи град"), label("forms-agree-sg"))
    }

    func testANumeralWithoutFormsHasNoWayToATable() {
        card("неколико")
        XCTAssertFalse(app.buttons["forms-link"].exists)
    }
}
