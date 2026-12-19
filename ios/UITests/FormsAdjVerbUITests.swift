import XCTest

// The tables of forms of an adjective and a verb, the counterpart of FormsAdjVerbUiTest.kt and
// web/tests/ui/forms-adj-verb.test.mjs.
final class FormsAdjVerbUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        XCTAssertTrue(app.startFresh())
    }

    private func card(_ word: String) {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        field.takeFocus()
        field.typeText(word)
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
        XCTAssertTrue(row.appears(within: uiWait))
        row.tap(.shows(app.staticTexts["headword"]))
    }

    private func forms(_ word: String, first: String) {
        card(word)
        app.shown(app.buttons["forms-link"]).tap(.shows(el(first)))
    }

    private func el(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    // An element of the table, brought whole into view.
    private func shown(_ id: String) -> XCUIElement { app.shown(el(id)) }

    // The label of an element, brought into view.
    private func label(_ id: String) -> String { shown(id).label }

    func testAnAdjectiveLeadsToItsOwnTableInsteadOfTheTopicLinks() {
        card("нов")
        XCTAssertEqual(app.buttons["forms-link"].label, "формы ›")
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label BEGINSWITH '§ '")).firstMatch.exists, "no § links on the card")
        app.shown(app.buttons["forms-link"]).tap(.shows(el("forms-sg-nom")))
        XCTAssertTrue(label("forms-short").contains("град је нов"), label("forms-short"))
        XCTAssertTrue(label("forms-long").contains("нови град"), label("forms-long"))
    }

    func testAnAdjectiveShowsTheFormsThatRepeatOnceAndTheAccusativeOfALivingBeing() {
        forms("нов", first: "forms-sg-nom")
        XCTAssertTrue(label("forms-sg-gen").contains("м. р., ср. р.: новог / новога"), label("forms-sg-gen"))
        XCTAssertTrue(label("forms-sg-dat-loc").contains("новом / новоме"), label("forms-sg-dat-loc"))
        XCTAssertTrue(label("forms-sg-acc").contains("новог / новога (брата)"), label("forms-sg-acc"))
        XCTAssertTrue(label("forms-pl-gen").contains("м. р., ср. р., ж. р.: нових"), label("forms-pl-gen"))
        XCTAssertFalse(el("forms-sg-voc").exists, "the vocative is the nominative")
    }

    func testAnAdjectiveAgreesAndShowsItsComparisonAndAdverbWithTheirTopics() {
        forms("нов", first: "forms-sg-nom")
        XCTAssertTrue(label("forms-agree-sg").contains("нови град · ново село · нова кућа"), label("forms-agree-sg"))
        XCTAssertEqual(label("forms-comp"), "новији — најновији")
        XCTAssertEqual(label("forms-adverb"), "ново — новије — најновије")
        let link = shown("forms-topic-comparison")
        let title = String(link.label.dropFirst(2))
        link.tap(.shows(app.staticTexts[title]))
    }

    func testAPossessiveAdjectiveHasNoLongFormNorComparison() {
        forms("мамин", first: "forms-sg-nom")
        XCTAssertFalse(el("forms-long").exists)
        XCTAssertFalse(el("forms-comp").exists)
        XCTAssertFalse(el("forms-topic-comparison").exists)
    }

    func testAVerbKeepsItsAspectAndShowsItsPersonsTensesAndMoods() {
        card("радити")
        XCTAssertEqual(app.buttons["forms-link"].label, "спряжение ›")
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH '§ '")).firstMatch.exists, "the aspect stays")
        app.shown(app.buttons["forms-link"]).tap(.shows(el("forms-present-0")))
        // Top down: each section, then the topic under it.
        XCTAssertTrue(label("forms-present-0").contains("радим"), label("forms-present-0"))
        XCTAssertTrue(label("forms-present-0").contains("радимо"), label("forms-present-0"))
        XCTAssertTrue(shown("forms-topic-present").exists)
        XCTAssertTrue(label("forms-perfect-0").contains("сам радио / радила"), label("forms-perfect-0"))
        XCTAssertTrue(shown("forms-topic-perfect").exists)
        XCTAssertEqual(label("forms-future-note"), "ја ћу радити = радићу")
        XCTAssertTrue(shown("forms-topic-future").exists)
        XCTAssertTrue(shown("forms-topic-conditional").exists)
        XCTAssertEqual(label("forms-imperative-note"), "не ради, немој радити")
        // The three persons of the imperative told by their pronouns in brackets.
        XCTAssertTrue(label("forms-imperative-0").contains("(ти)") && label("forms-imperative-0").contains("ради"), label("forms-imperative-0"))
        XCTAssertTrue(label("forms-imperative-2").contains("(ви)"), label("forms-imperative-2"))
        XCTAssertTrue(shown("forms-topic-imperative").exists)
        XCTAssertFalse(el("forms-aorist-toggle").exists, "no aorist of an imperfective")
    }

    // The forms of every section start on one line, after one column of pronouns; он, она, оно
    // each have their own line and their own form of the perfect, which VoiceOver reads as one
    // line.
    func testTheFormsOfAVerbStandUnderOneAnother() {
        forms("радити", first: "forms-present-0")
        let third = label("forms-perfect-2")
        XCTAssertTrue(third.contains("он / она / оно је радио / радила / радило"), third)
        // The left column of the present, the perfect and the conditional.
        let probe = el("forms-verb-starts")
        var starts: [Double] = []
        XCTAssertTrue(eventually {
            starts = (probe.value as? String ?? "").split(separator: " ").compactMap { Double($0) }
            return starts.count >= 15
        }, probe.exists ? probe.value as? String ?? "" : "no element")
        XCTAssertLessThan((starts.max() ?? 0) - (starts.min() ?? 0), 1, "\(starts)")
    }

    func testAPerfectiveVerbIsSaidAfterDaAndFoldsItsAorist() {
        forms("урадити", first: "forms-present-0")
        XCTAssertEqual(label("forms-present-note"), "да урадим, ако урадим")
        XCTAssertFalse(el("forms-aorist-0").exists, "folded")
        shown("forms-aorist-toggle").tap(.shows(el("forms-aorist-0")))
        XCTAssertTrue(label("forms-aorist-0").contains("урадих"), label("forms-aorist-0"))
    }

    func testAReflexiveVerbHasSeAfterThePronounAndAfterTheFormWithoutOne() {
        forms("смејати се", first: "forms-present-0")
        XCTAssertTrue(label("forms-present-0").contains("се смејем"), label("forms-present-0"))
        XCTAssertTrue(label("forms-perfect-0").contains("сам се смејао / смејала"), label("forms-perfect-0"))
        XCTAssertEqual(label("forms-future-note"), "ја ћу се смејати = смејаћу се")
        XCTAssertTrue(label("forms-imperative-0").contains("смеј се"), label("forms-imperative-0"))
    }

    func testBitiLinksItsTopicsFromItsTable() {
        card("бити")
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label BEGINSWITH '§ '")).firstMatch.exists, "no § links on the card")
        app.shown(app.buttons["forms-link"]).tap(.shows(el("forms-present-0")))
        XCTAssertEqual(app.staticTexts["forms-irregular"].label, "неправильный глагол")
        XCTAssertTrue(label("forms-presPf-0").contains("будем"), label("forms-presPf-0"))
        XCTAssertTrue(shown("forms-topic-biti").exists)
        XCTAssertTrue(label("forms-neg-0").contains("нисам"), label("forms-neg-0"))
        XCTAssertFalse(el("forms-topic-present").exists)
    }

    func testAVerbOnlyOfTheThirdPersonHasThosePersons() {
        forms("болети", first: "forms-present-2")
        XCTAssertFalse(el("forms-present-0").exists)
        XCTAssertTrue(label("forms-present-2").contains("боли"), label("forms-present-2"))
        XCTAssertFalse(el("forms-imperative-0").exists)
    }
}
