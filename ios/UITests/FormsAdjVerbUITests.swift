import XCTest

// The tables of forms of an adjective and a verb, the counterpart of FormsAdjVerbUiTest.kt and
// web/tests/ui/forms-adj-verb.test.mjs.
final class FormsAdjVerbUITests: XCTestCase {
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
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: uiWait))
        row.tap(.shows(app.staticTexts["headword"]))
    }

    private func forms(_ word: String, first: String) {
        card(word)
        app.shown(app.buttons["forms-link"]).tap(.shows(el(first)))
    }

    private func el(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    // An element brought whole into the scroll view of the table. On a phone a table runs
    // several screens, and there the slow drags of shown(_:), along the right edge where the
    // scroll indicator is, run it up and down by turns: a drag that starts on the indicator
    // left by the drag before scrubs the table back to its top. Slow swipes through the middle,
    // towards the element, bring it in.
    private func reach(_ id: String) -> XCUIElement {
        let e = el(id)
        func scroll() -> CGRect? {
            guard e.exists, let tree = try? app.snapshot() else { return nil }
            return e.scrolls(around: tree)?.last
        }
        // An element not in the tree yet lies further down. One whose scroll view is not found
        // moved between the two snapshots, still carried by the swipe before: look again.
        for _ in 0..<15 {
            if !e.exists {
                app.swipeUp(velocity: .slow)
                continue
            }
            guard let s = scroll() else { continue }
            if s.insetBy(dx: -1, dy: -1).contains(e.frame) { return e }
            if e.frame.midY > s.midY { app.swipeUp(velocity: .slow) } else { app.swipeDown(velocity: .slow) }
        }
        XCTAssertTrue(scroll().map { $0.insetBy(dx: -1, dy: -1).contains(e.frame) } ?? false, "\(e) is not on the screen")
        return e
    }

    // The label of an element, brought into view.
    private func label(_ id: String) -> String { reach(id).label }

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
        let link = reach("forms-topic-comparison")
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
        XCTAssertTrue(reach("forms-topic-present").exists)
        XCTAssertTrue(label("forms-perfect-0").contains("сам радио / радила"), label("forms-perfect-0"))
        XCTAssertTrue(reach("forms-topic-perfect").exists)
        XCTAssertEqual(label("forms-future-note"), "ја ћу радити = радићу")
        XCTAssertTrue(reach("forms-topic-future").exists)
        XCTAssertTrue(reach("forms-topic-conditional").exists)
        XCTAssertEqual(label("forms-imperative-note"), "не ради, немој радити")
        XCTAssertTrue(reach("forms-topic-imperative").exists)
        XCTAssertFalse(el("forms-aorist-toggle").exists, "no aorist of an imperfective")
    }

    func testAPerfectiveVerbIsSaidAfterDaAndFoldsItsAorist() {
        forms("урадити", first: "forms-present-0")
        XCTAssertEqual(label("forms-present-note"), "да урадим, ако урадим")
        XCTAssertFalse(el("forms-aorist-0").exists, "folded")
        reach("forms-aorist-toggle").tap(.shows(el("forms-aorist-0")))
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
        XCTAssertTrue(reach("forms-topic-biti").exists)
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
