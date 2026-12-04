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

    func testTheHelpIsTheFirstRowOfTheSettingsAndKeepsToThisPlatform() {
        launch()
        openHelp()
        XCTAssertTrue(reach(text("Удерживайте «Знаю», если слово уже знакомо")).exists)
        XCTAssertTrue(reach(text("Card Wallpaper")).exists)
        // Android and the web have their own lines.
        XCTAssertFalse(text("Поверх других окон").exists)
        XCTAssertFalse(text("Shift+F10").exists)
    }

    func testShowOpensTheScreenTheLineSpeaksOf() {
        launch()
        openHelp()
        reach(app.buttons["show:screen:categories"]).tap()
        XCTAssertTrue(app.staticTexts["Что учим"].waitForExistence(timeout: 5))
    }

    func testShowTheHintsAgainSaysItDid() {
        launch()
        openHelp()
        app.buttons["help:hints"].tap()
        XCTAssertTrue(text("Подсказки снова будут показываться.").waitForExistence(timeout: 3))
    }
}
