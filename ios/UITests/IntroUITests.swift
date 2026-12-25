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
        app.comeBack()
    }

    // The languages are chosen: the cards of the pair come, the offer waits for the next start.
    private func toTheOffer() {
        XCTAssertTrue(app.firstScreen())
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet), "not on the start the languages were chosen on")
        comeBack()
    }

    private func choosePair() {
        XCTAssertTrue(app.buttons["target:sr"].appears(within: uiWait))
        XCTAssertFalse(app.staticTexts["headword"].exists, "no cards behind the choice")
        app.buttons["target:ru"].tap(.selected(app.buttons["target:ru"]))
        XCTAssertTrue(app.buttons["native:sr"].appears(within: uiWait), "Russian is translated into Serbian")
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
        XCTAssertTrue(app.buttons["lockLater"].appears(within: uiWait))
        XCTAssertEqual(app.buttons["lockSetUp"].label, "Настроить виджеты")

        app.buttons["lookWidgets"].tap(.shows(app.buttons["lookBack"]))
        XCTAssertTrue(app.buttons["lookBack"].appears(within: uiWait))
        app.buttons["lookBack"].tap(.hides(app.buttons["lookBack"]))
        gone(app.buttons["lookBack"])
        app.buttons["lookWallpaper"].tap(.shows(app.buttons["lookBack"]))
        XCTAssertTrue(app.buttons["lookBack"].appears(within: uiWait))
        app.buttons["lookBack"].tap(.hides(app.buttons["lookBack"]))
        gone(app.buttons["lookBack"])

        // The card stands under the screen of the lock already.
        app.buttons["lockLater"].tap(.hides(app.buttons["lockLater"]))
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        app.openSettingsRoot()
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
        XCTAssertTrue(app.buttons["Перевод на"].firstMatch.label.hasSuffix("Английский"), "the pair chosen, not the guess")
        app.terminate()
        launch(["-uitest", "-uitest-intro"])
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertFalse(app.buttons["target:sr"].exists, "the languages are asked once")
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet), "the offer comes back in three days, not now")
    }

    func testStartKeepsTheGuess() {
        launch(fresh + ["-uitest-intro"])
        XCTAssertTrue(app.buttons["pairStart"].appears(within: uiWait))
        app.buttons["pairStart"].tap(.hides(app.buttons["pairStart"]))
        toTheOffer()
        XCTAssertTrue(app.buttons["lockLater"].appears(within: uiWait))
    }

    private func launchForAnImport() {
        app = XCUIApplication()
        app.launchEnvironment["RECI_IMPORT_FIXTURE"] = Data("kala\tрыба\ntalo\tдом\n".utf8).base64EncodedString()
        app.launchEnvironment["RECI_IMPORT_PICKER"] = "1"
        app.launchArguments = fresh + ["-uitest-intro"]
        continueAfterFailure = false
        app.launch()
        XCTAssertTrue(app.buttons["target:ru"].appears(within: uiWait))
    }

    func testTheWayToTheImportAndBackLeavesTheChoiceOpen() {
        launchForAnImport()
        let ru = app.buttons["target:ru"]
        ru.tap(.selected(ru))
        app.shown(app.buttons["pairImport"]).tap(.shows(app.buttons["fromFile"]))
        XCTAssertTrue(app.shown(app.buttons["openCatalogue"]).exists)
        XCTAssertFalse(app.buttons["makeList"].exists, "a list would be of a pair nobody chose")
        app.buttons["importBack"].tap(.hides(app.buttons["fromFile"]))
        XCTAssertTrue(ru.isSelected, "the choice begun stays")
        XCTAssertFalse(app.staticTexts["headword"].exists)
        app.buttons["pairStart"].tap(.hides(app.buttons["pairStart"]))
        XCTAssertTrue(app.firstScreen())
    }

    func testADeckOfALanguageTheAppDoesNotHaveIsStudiedAtOnce() {
        launchForAnImport()
        app.shown(app.buttons["pairImport"]).tap(.shows(app.buttons["fromFile"]))
        app.shown(app.buttons["fromFile"]).tap(.shows(app.buttons["importFile"]))
        // On an iPhone SE the button that goes on is below the edge of the form, and not made yet.
        app.buttons["importFile"].tap(.shows(app.buttons["Поменять поля местами"]))
        app.shown(app.buttons["previewImport"]).tap(.shows(app.staticTexts["Аудио и изображения не импортируются."]))
        for (id, tag) in [("learnedLanguage", "fi"), ("translationLanguage", "ru")] {
            let field = app.searchFields.firstMatch
            app.shown(app.buttons[id]).tap(.shows(field))
            field.takeFocus()
            field.typeText(tag)
            app.buttons["languageCode"].tap(.hides(field))
        }
        let word = app.staticTexts["headword"]
        let study = app.shown(app.buttons["studyImport"])
        XCTAssertFalse(app.buttons["saveImport"].exists)
        study.tap(.hides(study))
        XCTAssertTrue(eventually(uiLoad) { word.exists && ["kala", "talo"].contains(word.label) })
        app.terminate()
        launch(["-uitest", "-uitest-intro"])
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiLoad))
        XCTAssertFalse(app.buttons["pairStart"].exists, "the languages are asked once")
    }

    func testTheWayChosenOpensItsStepsInTheSettings() {
        launch(fresh + ["-uitest-intro"])
        choosePair()
        toTheOffer()
        XCTAssertTrue(app.buttons["lockLater"].appears(within: uiWait))
        let setUp = app.buttons["lockSetUp"]
        app.otherElements["wayWallpaper"].tap(Effect(what: "the wallpaper chosen") { setUp.label == "Настроить обои" })
        XCTAssertEqual(app.buttons["lockSetUp"].label, "Настроить обои")
        app.buttons["lockSetUp"].tap(.shows(app.staticTexts["lockGuide"]))
        XCTAssertTrue(app.staticTexts["lockGuide"].appears(within: uiWait))
        XCTAssertTrue(app.descendants(matching: .any)["wallpaperDrawn"].firstMatch.appears(within: uiWait))
        app.terminate()
        launch(["-uitest", "-uitest-intro"])
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet), "set up ends the offers")
    }

    func testSetUpFromTheLookOpensTheSteps() {
        launch(fresh + ["-uitest-intro"])
        choosePair()
        toTheOffer()
        XCTAssertTrue(app.buttons["lookWallpaper"].appears(within: uiWait))
        app.buttons["lookWallpaper"].tap(.shows(app.buttons["lookSetUp"]))
        XCTAssertTrue(app.buttons["lookSetUp"].appears(within: uiWait))
        app.buttons["lookSetUp"].tap(.shows(app.staticTexts["lockGuide"]))
        XCTAssertTrue(app.staticTexts["lockGuide"].appears(within: uiWait))
        XCTAssertTrue(app.descendants(matching: .any)["wallpaperDrawn"].firstMatch.appears(within: uiWait))
    }

    func testACrashReportPutsTheOfferOffToTheNextStart() {
        launch(fresh + ["-uitest-intro", "-uitest-crash"])
        choosePair()
        XCTAssertTrue(app.alerts["Приложение закрылось с ошибкой"].appears(within: uiWait))
        app.alerts.buttons["Не отправлять"].tap(.hides(app.alerts["Приложение закрылось с ошибкой"]))
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet), "not on the start that showed the report")
        app.comeBack()
        XCTAssertTrue(app.buttons["lockLater"].appears(within: uiWait))
    }

    func testOtherTestsStartOnTheCards() {
        launch(fresh)
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet))
    }
}
