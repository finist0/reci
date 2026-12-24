import XCTest

// The stored tables of pronouns, numerals and Russian words, the counterpart of FormsStoredUiTest.kt and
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
    private func card(_ word: String, search: String = "Поиск") {
        let field = app.textFields["searchField"]
        app.buttons[search].tap(.shows(field))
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

    // A new install whose phone speaks Serbian learns Russian, its interface in Serbian.
    private func russianForms(_ word: String, first: String, args: [String] = []) {
        app.terminate()
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(sr)"] + args
        app.launch()
        XCTAssertTrue(app.firstScreen())
        card(word, search: "Претрага")
        app.shown(app.buttons["forms-link"]).tap(.shows(el(first)))
    }

    func testARussianNounShowsBothNumbersWithTheirStress() {
        russianForms("дом", first: "forms-stored-cases-nom")
        XCTAssertTrue(label("forms-stored-cases-gen").contains("до\u{301}ма"), label("forms-stored-cases-gen"))
        XCTAssertTrue(label("forms-stored-cases-gen").contains("домо\u{301}в"), label("forms-stored-cases-gen"))
        XCTAssertTrue(el("forms-stored-cases-prep").exists)
    }

    // The tables are held back until a tap on the line that waits for them.
    func testATableOpenedBeforeTheTablesAreInSaysSoAndComesInItsPlace() {
        russianForms("дом", first: "forms-wait", args: ["-uitest-tables-held"])
        XCTAssertEqual(el("forms-wait").label, "Табела се учитава…")
        el("forms-wait").tap(.shows(el("forms-stored-cases-nom")))
        XCTAssertFalse(el("forms-wait").exists)
        XCTAssertTrue(label("forms-stored-cases-gen").contains("до\u{301}ма"), label("forms-stored-cases-gen"))
    }

    func testATableThatDoesNotLoadSaysSoAndLoadsWhenOpenedAgain() {
        russianForms("дом", first: "forms-wait", args: ["-uitest-tables-broken"])
        let failed = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Табела није учитана'")).firstMatch
        XCTAssertTrue(failed.appears(within: uiWait))
        app.buttons["back"].firstMatch.tap(.shows(app.buttons["forms-link"]))
        app.shown(app.buttons["forms-link"]).tap(.shows(el("forms-stored-cases-nom")))
        XCTAssertFalse(el("forms-wait").exists)
    }

    // Words whose widest form is too wide for a cell of any iPhone at the full size and fits the
    // smallest one's made smaller. A row of them is one line of forms high, on an iPad too: its
    // height is under that of two lines even at the smallest size. The adjective has the name of
    // the case above its forms.
    func testLongFormsGetSmallerRatherThanBreak() {
        for size in ["UICTContentSizeCategoryL", "UICTContentSizeCategoryAccessibilityXXXL"] {
            for (word, row, limit) in [("подполковник", "forms-stored-cases-ins", 40.0), ("пожизненный", "forms-stored-sg-nom", 60.0)] {
                russianForms(word, first: row, args: ["-UIPreferredContentSizeCategoryName", size])
                let r = app.shown(el(row))
                XCTAssertLessThan(r.frame.height, CGFloat(limit), "\(word) \(size): \(r.label)")
                XCTAssertLessThanOrEqual(r.frame.maxX, app.windows.firstMatch.frame.maxX, "\(word) \(size)")
            }
        }
    }

    func testARussianVerbShowsItsPersonsAndItsFuture() {
        russianForms("читать", first: "forms-stored-pres-я")
        XCTAssertTrue(label("forms-stored-pres-он / она / оно").contains("чита\u{301}ет"), label("forms-stored-pres-он / она / оно"))
        XCTAssertTrue(label("forms-stored-fut-я").contains("бу\u{301}ду чита\u{301}ть"), label("forms-stored-fut-я"))
        XCTAssertTrue(label("forms-stored-ger-").contains("чита\u{301}я"), label("forms-stored-ger-"))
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
