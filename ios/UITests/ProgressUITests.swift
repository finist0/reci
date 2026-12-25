import XCTest

// The pictures of «Мой прогресс»: each is one element told in words and fits the screen, with large
// text, in a dark theme and on an iPad. The numbers are the matter of StudyStatsTests.
final class ProgressUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func element(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }
    private var bars: XCUIElement { element("learnedBars") }
    private var weeks: XCUIElement { element("dayWeeks") }
    private var total: XCUIElement { element("learnedTotal") }

    // A long press on «Знаю» of the first card: a word learned today, on the first day kept.
    private func learnOne(_ more: [String] = []) {
        app.launchArguments = fresh + ["-uitest-current", "вода"] + more
        app.launch()
        let know = element("markKnow")
        XCTAssertTrue(know.appears(within: uiLoad))
        know.press(forDuration: 1, .shows(element("learnedToast")))
        app.openSettingsRoot()
    }

    private func fits(_ el: XCUIElement) {
        let window = app.windows.firstMatch.frame, f = app.shown(el).frame
        XCTAssertTrue(f.width > 0 && f.minX >= window.minX && f.maxX <= window.maxX, "\(el) at \(f) in \(window)")
    }

    private func checkPictures() {
        fits(bars)
        XCTAssertTrue(bars.label.hasSuffix(": 1"), bars.label)
        XCTAssertFalse(bars.label.contains(";"), "one day alone has a word: \(bars.label)")
        XCTAssertTrue(total.label.hasPrefix("1"), total.label)
        fits(weeks)
        XCTAssertFalse(weeks.label.isEmpty || weeks.label.contains("нет"), weeks.label)
        // XCTest lists the texts inside even when VoiceOver does not enter them: only the element
        // itself can be checked here.
        XCTAssertEqual(weeks.elementType, .image)
        XCTAssertEqual(bars.elementType, .image)
    }

    func testTheWordLearnedAndTheDayAreShown() {
        learnOne()
        app.enterSettings("progress")
        checkPictures()
        let row = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label BEGINSWITH 'Дней подряд, '")).firstMatch
        XCTAssertTrue(app.shown(row).exists)
        XCTAssertTrue(row.label.hasSuffix("1") && !row.label.contains("не меньше"), "a row since the first day kept is exact: \(row.label)")
        for name in ["7 дней", "12 месяцев"] {
            let period = app.shown(app.buttons[name].firstMatch)
            period.tap(.selected(period))
            XCTAssertTrue(eventually { bars.label.hasSuffix(": 1") && total.label.hasPrefix("1") }, "\(name): \(bars.label)")
        }
    }

    func testThePicturesFitWithLargeText() {
        learnOne(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXL"])
        app.enterSettings("progress")
        checkPictures()
    }

    func testThePicturesInADarkTheme() {
        learnOne()
        app.enterSettings("themes")
        app.chooseThemeTile(app.shown(app.buttons["theme-Ноћ"]))
        app.backToSettings()
        app.enterSettings("progress")
        checkPictures()
    }
}
