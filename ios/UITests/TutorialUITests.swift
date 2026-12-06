import XCTest

// The in-app tutorial in the simulator: the help page in the settings, the hints at a first
// meeting and the tour; the counterpart of TutorialUiTest.kt and web/tests/ui/tutorial.test.mjs.
// "-uitest-tutorial" lets the tutorial begin as on a new install.
final class TutorialUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func launch(_ more: [String] = []) {
        app.launchArguments = fresh + ["-uitest-tutorial"] + more
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
    }

    private func text(_ part: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", part)).firstMatch
    }

    // Rows below the fold are not hittable until scrolled to.
    private func reach(_ el: XCUIElement) -> XCUIElement {
        for up in [true, false] {
            for _ in 0..<15 {
                if el.exists && el.isHittable { return el }
                if up { app.swipeUp() } else { app.swipeDown() }
            }
        }
        return el
    }

    private func openHelp() {
        app.buttons["Настройки"].tap()
        XCTAssertTrue(app.buttons["help"].waitForExistence(timeout: 5))
        app.buttons["help"].tap()
        XCTAssertTrue(app.staticTexts["Как пользоваться"].waitForExistence(timeout: 5))
    }

    // Goes on with "Next" until the card on screen is an article.
    private func toAnArticle() {
        for _ in 0..<12 {
            if app.staticTexts["articleTitle"].exists { return }
            app.buttons["next"].tap()
            _ = app.staticTexts["headword"].waitForExistence(timeout: 2)
        }
        XCTAssertTrue(app.staticTexts["articleTitle"].exists, "no article in the first cards")
    }

    func testAnArticleBringsItsHintAndAClosedHintStaysAway() {
        // One hint a day: the links of an earlier card would take the day's.
        launch(["-uitest-tutorial-done", "links,check"])
        toAnArticle()
        let hint = app.descendants(matching: .any)["hint:article"]
        XCTAssertTrue(hint.waitForExistence(timeout: 5))
        app.buttons["hintClose:article"].tap()
        XCTAssertFalse(hint.waitForExistence(timeout: 1))
    }

    func testWithoutTheAnswerButtonsAnArticleBringsNoHint() {
        // The hint speaks of "Don't show", one of the answer buttons.
        launch(["-uitest-tutorial-done", "links,check"])
        app.buttons["Настройки"].tap()
        // The label of a SwiftUI Toggle does not toggle it, so tap the switch itself at the right edge.
        reach(app.switches["Кнопки «Не знаю / Знаю»"].firstMatch).coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
        app.buttons["Назад"].firstMatch.tap()
        toAnArticle()
        XCTAssertFalse(app.descendants(matching: .any)["hint:article"].waitForExistence(timeout: 2))
    }

    func testTheFirstCardWithALinkBringsItsHintOnce() {
        launch(["-uitest-tutorial-done", "article,check"])
        let hint = app.descendants(matching: .any)["hint:links"]
        for _ in 0..<12 where !hint.exists {
            app.buttons["next"].tap()
            _ = hint.waitForExistence(timeout: 2)
        }
        XCTAssertTrue(hint.exists, "no card with a link in the first cards")
        // One hint a day, so the next card with a link brings none.
        app.buttons["next"].tap()
        XCTAssertFalse(hint.waitForExistence(timeout: 1))
    }

    func testOtherUITestsSeeNoHints() {
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
        toAnArticle()
        XCTAssertFalse(app.descendants(matching: .any)["hint:article"].waitForExistence(timeout: 2))
    }

    private let allHints = ["-uitest-tutorial-done", "article,check,links,search"]

    private func el(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    func testLaterPutsTheInvitationOff() {
        launch(allHints + ["-uitest-tutorial-invite"])
        XCTAssertTrue(el("tourInvite").waitForExistence(timeout: 5))
        app.buttons["tourInvite:later"].tap()
        XCTAssertFalse(el("tourInvite").waitForExistence(timeout: 1))
        app.buttons["next"].tap()
        XCTAssertFalse(el("tourInvite").waitForExistence(timeout: 1))
    }

    func testTheTourShowsEveryTrickOnALivePartAndLeavesTheCardAsItWas() {
        launch(allHints + ["-uitest-tutorial-invite"])
        XCTAssertTrue(el("tourInvite").waitForExistence(timeout: 5))
        let word = app.staticTexts["headword"].exists ? app.staticTexts["headword"].label : ""
        app.buttons["tourInvite:show"].tap()
        XCTAssertTrue(el("tour:hold").waitForExistence(timeout: 5))
        XCTAssertTrue(text("Шаг 1 из 6").exists)
        el("tour:demo").descendants(matching: .any)["markKnow"].firstMatch.press(forDuration: 1.0)
        XCTAssertTrue(el("tour:feedback").waitForExistence(timeout: 3))
        app.buttons["tour:next"].tap()
        XCTAssertTrue(el("tour:back").waitForExistence(timeout: 3))
        app.buttons["tour:prev"].tap()
        XCTAssertTrue(text("Так возвращается прошлая карточка.").waitForExistence(timeout: 3))
        app.buttons["tour:next"].tap()
        XCTAssertTrue(el("tour:links").waitForExistence(timeout: 3))
        app.buttons["tour:next"].tap()
        XCTAssertTrue(el("tour:star").waitForExistence(timeout: 3))
        el("tour:demoStar").tap()
        el("tour:demoStar").press(forDuration: 1.0)
        XCTAssertTrue(text("Так открывается список избранного.").waitForExistence(timeout: 3))
        app.buttons["tour:next"].tap()
        XCTAssertTrue(el("tour:learn").waitForExistence(timeout: 3))
        app.buttons["tour:next"].tap()
        XCTAssertTrue(el("tour:search").waitForExistence(timeout: 3))
        XCTAssertTrue(text("Шаг 6 из 6").exists)
        app.buttons["tour:next"].tap()
        // Back on the same card, with nothing answered or starred by the tour.
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5) || app.staticTexts["articleTitle"].exists)
        if !word.isEmpty { XCTAssertEqual(app.staticTexts["headword"].label, word) }
        XCTAssertFalse(el("tourInvite").exists)
        XCTAssertFalse(app.descendants(matching: .any)["markKnow"].firstMatch.isSelected)
    }

    // A card of the help is one element, the question and its answer read as one.
    private func help(_ part: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", part)).firstMatch
    }

    func testTheTourIsTakenAgainFromTheHelp() {
        launch()
        openHelp()
        app.buttons["help:tour"].tap()
        XCTAssertTrue(el("tour:hold").waitForExistence(timeout: 5))
        app.buttons["tour:close"].tap()
        XCTAssertTrue(app.staticTexts["Как пользоваться"].waitForExistence(timeout: 5))
    }

    func testTheHelpIsTheFirstRowOfTheSettingsAndKeepsToThisPlatform() {
        launch()
        openHelp()
        XCTAssertTrue(reach(help("Удерживайте «Знаю» — слово сразу станет выученным")).exists)
        XCTAssertTrue(reach(help("«Виджеты» или «Обои»")).exists)
        // Android and the web have their own lines.
        XCTAssertFalse(help("Поверх других окон").exists)
        XCTAssertFalse(help("Shift+F10").exists)
        XCTAssertFalse(help("Как работают туры?").exists)
    }

    // Each question a card in a section, with no link to a tour until this app has the tours.
    func testTheHelpIsQuestionsOnCardsInSections() {
        launch()
        openHelp()
        let cards = app.descendants(matching: .any).matching(identifier: "helpCard")
        XCTAssertTrue(cards.firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["КАРТОЧКА"].exists)
        let first = help("Когда слово считается выученным?")
        XCTAssertTrue(first.exists)
        XCTAssertTrue(first.label.contains("Три «Знаю» подряд"))
        XCTAssertFalse(help("Показать на экране").exists)
        XCTAssertTrue(reach(app.staticTexts["ЭКРАН БЛОКИРОВКИ"]).exists)
        XCTAssertGreaterThan(cards.count, 5)
    }

    func testShowTheHintsAgainSaysItDid() {
        launch()
        openHelp()
        app.buttons["help:hints"].tap()
        XCTAssertTrue(text("Подсказки снова будут показываться.").waitForExistence(timeout: 3))
    }
}
