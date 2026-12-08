import XCTest

// The first start screens: the language pair and the lock screen offer with its two ways, the
// counterpart of IntroUiTest.kt. "-uitest-intro" lets a UI test see them. The offer comes on the
// start after the one the languages were chosen on, not over the card just chosen, where the
// card tour comes.
final class IntroUITests: XCTestCase {
    private var app: XCUIApplication!

    private func launch(_ args: [String]) {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = args
        app.launch()
    }

    private func gone(_ el: XCUIElement) {
        wait(for: [expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: el)], timeout: uiWait)
    }

    // The app is left and opened again: a next start for the offer.
    private func comeBack() {
        XCUIDevice.shared.press(.home)
        app.activate()
    }

    // The languages are chosen: the cards of the pair come, the offer waits for the next start.
    private func toTheOffer() {
        XCTAssertTrue(app.firstScreen())
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet), "not on the start the languages were chosen on")
        comeBack()
    }

    private func choosePair() {
        XCTAssertTrue(app.buttons["target:sr"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.staticTexts["headword"].exists, "no cards behind the choice")
        app.buttons["target:ru"].tap(.selected(app.buttons["target:ru"]))
        XCTAssertTrue(app.buttons["native:sr"].waitForExistence(timeout: uiWait), "Russian is translated into Serbian")
        app.buttons["target:sr"].tap(.selected(app.buttons["target:sr"]))
        // Not the guess, so that the cards of another deck load before the choice goes.
        app.buttons["native:en"].tap(.selected(app.buttons["native:en"]))
        XCTAssertTrue(app.buttons["ui:ru"].isSelected, "the translations leave the interface alone")
        app.buttons["ui:en"].tap(.selected(app.buttons["ui:en"]))
        XCTAssertEqual(app.buttons["pairStart"].label, "Start")
        app.buttons["ui:ru"].tap(.selected(app.buttons["ui:ru"]))
        app.buttons["pairStart"].tap(.hides(app.buttons["pairStart"]))
    }

    func testAFirstStartChoosesTheLanguagesThenOffersTheCardOnTheNextStartAndShowsBothWays() {
        launch(fresh + ["-uitest-intro"])
        choosePair()
        toTheOffer()
        XCTAssertTrue(app.buttons["lockLater"].waitForExistence(timeout: uiWait))
        XCTAssertEqual(app.buttons["lockSetUp"].label, "Настроить виджеты")

        app.buttons["lookWidgets"].tap(.shows(app.buttons["lookBack"]))
        XCTAssertTrue(app.buttons["lookBack"].waitForExistence(timeout: uiWait))
        app.buttons["lookBack"].tap(.hides(app.buttons["lookBack"]))
        gone(app.buttons["lookBack"])
        app.buttons["lookWallpaper"].tap(.shows(app.buttons["lookBack"]))
        XCTAssertTrue(app.buttons["lookBack"].waitForExistence(timeout: uiWait))
        app.buttons["lookBack"].tap(.hides(app.buttons["lookBack"]))
        gone(app.buttons["lookBack"])

        // The card stands under the screen of the lock already.
        app.buttons["lockLater"].tap(.hides(app.buttons["lockLater"]))
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: uiWait))
        app.buttons["Настройки"].tap(.shows(app.staticTexts["Настройки"]))
        XCTAssertTrue(app.staticTexts["Настройки"].waitForExistence(timeout: uiWait))
        XCTAssertTrue(app.buttons["Перевод на"].firstMatch.label.hasSuffix("Английский"), "the pair chosen, not the guess")
        app.terminate()
        launch(["-uitest", "-uitest-intro"])
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.buttons["target:sr"].exists, "the languages are asked once")
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet), "the offer comes back in three days, not now")
    }

    func testStartKeepsTheGuess() {
        launch(fresh + ["-uitest-intro"])
        XCTAssertTrue(app.buttons["pairStart"].waitForExistence(timeout: uiWait))
        app.buttons["pairStart"].tap(.hides(app.buttons["pairStart"]))
        toTheOffer()
        XCTAssertTrue(app.buttons["lockLater"].waitForExistence(timeout: uiWait))
    }

    func testTheWayChosenOpensItsStepsInTheSettings() {
        launch(fresh + ["-uitest-intro"])
        choosePair()
        toTheOffer()
        XCTAssertTrue(app.buttons["lockLater"].waitForExistence(timeout: uiWait))
        let setUp = app.buttons["lockSetUp"]
        app.otherElements["wayWallpaper"].tap(Effect(what: "the wallpaper chosen") { setUp.label == "Настроить обои" })
        XCTAssertEqual(app.buttons["lockSetUp"].label, "Настроить обои")
        app.buttons["lockSetUp"].tap(.shows(app.staticTexts["lockGuide"]))
        XCTAssertTrue(app.staticTexts["lockGuide"].waitForExistence(timeout: uiWait))
        XCTAssertTrue(app.descendants(matching: .any)["wallpaperDrawn"].firstMatch.waitForExistence(timeout: uiWait))
        app.terminate()
        launch(["-uitest", "-uitest-intro"])
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet), "set up ends the offers")
    }

    func testSetUpFromTheLookOpensTheSteps() {
        launch(fresh + ["-uitest-intro"])
        choosePair()
        toTheOffer()
        XCTAssertTrue(app.buttons["lookWallpaper"].waitForExistence(timeout: uiWait))
        app.buttons["lookWallpaper"].tap(.shows(app.buttons["lookSetUp"]))
        XCTAssertTrue(app.buttons["lookSetUp"].waitForExistence(timeout: uiWait))
        app.buttons["lookSetUp"].tap(.shows(app.staticTexts["lockGuide"]))
        XCTAssertTrue(app.staticTexts["lockGuide"].waitForExistence(timeout: uiWait))
        XCTAssertTrue(app.descendants(matching: .any)["wallpaperDrawn"].firstMatch.waitForExistence(timeout: uiWait))
    }

    func testACrashReportPutsTheOfferOffToTheNextStart() {
        launch(fresh + ["-uitest-intro", "-uitest-crash"])
        choosePair()
        XCTAssertTrue(app.alerts["Приложение закрылось с ошибкой"].waitForExistence(timeout: uiWait))
        app.alerts.buttons["Не отправлять"].tap(.hides(app.alerts["Приложение закрылось с ошибкой"]))
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet), "not on the start that showed the report")
        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertTrue(app.buttons["lockLater"].waitForExistence(timeout: uiWait))
    }

    func testOtherTestsStartOnTheCards() {
        launch(fresh)
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet))
    }
}
