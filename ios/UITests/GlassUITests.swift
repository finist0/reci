import XCTest

// "Матовость стекла": the row of the settings is there for a winter theme only; the slider moves
// the preview at once and the value stays after a restart. The range and the default are checked
// in ReciCore's GlassTests against tests/glass.json; here the values are read off the slider. The
// counterpart of the checks on the glass in the Android and the web tests.
final class GlassUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    private func openSettings() {
        app.buttons["Настройки"].tap(.shows(app.staticTexts["Настройки"]))
        XCTAssertTrue(app.staticTexts["Настройки"].waitForExistence(timeout: uiWait))
    }

    private func pick(_ id: String) {
        let tile = app.shown(app.buttons["theme-\(id)"])
        tile.tap(.selected(tile))
    }

    private var slider: XCUIElement { app.sliders["glassBlur"] }
    private var preview: XCUIElement { app.descendants(matching: .any)["glassPreview"].firstMatch }

    // The slider reads "37%": the share of its range.
    private func percent(_ el: XCUIElement) -> Int? {
        (el.value as? String).flatMap { Int($0.replacingOccurrences(of: "%", with: "")) }
    }

    func testTheSliderIsForAWinterThemeAndMovesThePreview() {
        openSettings()
        // The first theme of a fresh install is not a winter one: no picture, nothing to frost.
        _ = app.shown(app.buttons["theme-winter-snow"])
        XCTAssertFalse(slider.exists)
        XCTAssertFalse(preview.exists)

        pick("winter-snow")
        let bar = app.shown(slider)
        XCTAssertTrue(preview.waitForExistence(timeout: uiWait), "no preview")
        let before = percent(bar)
        XCTAssertNotNil(before)
        XCTAssertEqual(preview.value as? String, before.map { "\($0)" })

        bar.adjust(toNormalizedSliderPosition: 0.9)
        XCTAssertTrue(eventually { (self.percent(bar) ?? 0) > 80 }, "the slider stays at \(String(describing: percent(bar)))")
        let high = percent(bar)
        XCTAssertTrue(eventually { self.preview.value as? String == high.map { "\($0)" } }, "the preview shows \(String(describing: preview.value)), not \(String(describing: high))")

        bar.adjust(toNormalizedSliderPosition: 0)
        XCTAssertTrue(eventually { self.percent(bar) == 0 }, "no blur is not reached: \(String(describing: percent(bar)))")
        XCTAssertTrue(eventually { self.preview.value as? String == "0" }, "the preview shows \(String(describing: preview.value))")

        // Another theme has no picture: the row goes, the winter ones bring it back.
        pick("Ноћ")
        XCTAssertTrue(eventually { !self.slider.exists }, "the slider stays with a theme without a picture")
        pick("winter-fir")
        XCTAssertTrue(app.shown(slider).exists)
        XCTAssertEqual(percent(slider), 0, "the value belongs to the setting, not to the theme")
    }

    func testTheValueStaysAfterARestart() {
        openSettings()
        pick("winter-frost")
        app.shown(slider).adjust(toNormalizedSliderPosition: 0.2)
        XCTAssertTrue(eventually { (self.percent(self.slider) ?? 100) < 30 })
        let set = percent(slider)
        app.terminate()
        app.launchArguments = ["-uitest", "-AppleLanguages", "(ru)"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
        openSettings()
        XCTAssertEqual(percent(app.shown(slider)), set)
    }
}
