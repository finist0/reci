import XCTest

// "Матовость стекла" and "Затемнение карточки": the rows of the settings are there for a winter
// theme only; the sliders move the preview at once, the preview frosts the picture under its card,
// and the values stay after a restart. The range and the default are checked
// in ReciCore's GlassTests against tests/glass.json; here the values are read off the slider. The
// counterpart of the checks on the glass in the Android and the web tests.
final class GlassUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        XCTAssertTrue(app.startFresh())
    }

    private func openSettings() {
        app.buttons["Настройки"].tap(.shows(app.staticTexts["Настройки"]))
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
    }

    private func pick(_ id: String) {
        let tile = app.shown(app.buttons["theme-\(id)"])
        tile.tap(.selected(tile))
    }

    private var slider: XCUIElement { app.sliders["glassBlur"] }
    private var dimmer: XCUIElement { app.sliders["glassDim"] }
    private var preview: XCUIElement { app.descendants(matching: .any)["glassPreview"].firstMatch }

    // The slider reads the share of its range as the locale writes a percentage: "37 %" in Russian.
    private func percent(_ el: XCUIElement) -> Int? {
        (el.value as? String).flatMap { Int($0.filter(\.isWholeNumber)) }
    }

    // Drags the thumb to a share of the slider's width and holds it there before letting go; past
    // an end for 0 and 1. XCUITest's adjust(toNormalizedSliderPosition:) stops a SwiftUI slider
    // short of the share, and on the newest iOS a quick drag ended with the thumb behind the finger.
    private func drag(_ el: XCUIElement, to share: CGFloat) {
        let w = el.frame.width
        let thumb = (thumbWidth / 2 + el.normalizedSliderPosition * (w - thumbWidth)) / w
        let to = share <= 0 ? -0.2 : share >= 1 ? 1.2 : share
        el.coordinate(withNormalizedOffset: CGVector(dx: thumb, dy: 0.5))
            .press(forDuration: 0.2, thenDragTo: el.coordinate(withNormalizedOffset: CGVector(dx: to, dy: 0.5)),
                   withVelocity: .slow, thenHoldForDuration: 0.5)
    }

    // The thumb of a system slider, in points: it travels between the two halves of itself.
    private let thumbWidth: CGFloat = 28

    // What the preview reads for a frosting and a shading: "50/50".
    private func reads(_ blur: Int?, _ dim: Int?) -> Bool {
        guard let blur, let dim else { return false }
        return preview.value as? String == "\(blur)/\(dim)"
    }

    func testTheSliderIsForAWinterThemeAndMovesThePreview() {
        openSettings()
        // The first theme of a fresh install is not a winter one: no picture, nothing to frost.
        _ = app.shown(app.buttons["theme-winter-snow"])
        XCTAssertFalse(slider.exists)
        XCTAssertFalse(preview.exists)

        pick("winter-snow")
        let bar = app.shown(slider)
        // VoiceOver tells the two sliders apart by their names.
        XCTAssertEqual(bar.label, "Матовость стекла")
        XCTAssertEqual(app.shown(dimmer).label, "Затемнение карточки")
        XCTAssertTrue(preview.appears(within: uiWait), "no preview")
        // Tall enough for the picture to show round the mock card.
        XCTAssertEqual(preview.frame.height, 150, accuracy: 1)
        let before = percent(bar)
        XCTAssertNotNil(before, "the slider reads \(String(describing: bar.value))")
        let dimBefore = percent(app.shown(dimmer))
        XCTAssertNotNil(dimBefore)
        XCTAssertTrue(reads(before, dimBefore), "the preview shows \(String(describing: preview.value))")

        drag(bar, to: 0.95)
        XCTAssertTrue(eventually { (self.percent(bar) ?? 0) > 80 }, "the slider stays at \(String(describing: bar.value)), \(bar.normalizedSliderPosition)")
        let high = percent(bar)
        XCTAssertTrue(eventually { self.reads(high, dimBefore) }, "the preview shows \(String(describing: preview.value)), not \(String(describing: high))")

        drag(bar, to: 0)
        XCTAssertTrue(eventually { self.percent(bar) == 0 }, "no blur is not reached: \(String(describing: bar.value)), \(bar.normalizedSliderPosition)")
        XCTAssertTrue(eventually { (self.preview.value as? String)?.hasPrefix("0/") == true }, "the preview shows \(String(describing: preview.value))")

        // The shading is a slider of its own under the frosting, and the preview follows it.
        let shade = app.shown(dimmer)
        drag(shade, to: 0.1)
        XCTAssertTrue(eventually { (self.percent(shade) ?? 100) < 30 }, "the shading stays at \(String(describing: percent(shade)))")
        let low = percent(shade)
        XCTAssertNotEqual(low, dimBefore)
        XCTAssertTrue(eventually { self.reads(0, low) }, "the preview shows \(String(describing: preview.value)), not 0/\(String(describing: low))")

        // Another theme has no picture: the row goes, the winter ones bring it back.
        pick("Ноћ")
        XCTAssertTrue(eventually { !self.slider.exists && !self.dimmer.exists }, "the sliders stay with a theme without a picture")
        pick("winter-fir")
        XCTAssertTrue(app.shown(slider).exists)
        XCTAssertEqual(percent(slider), 0, "the value belongs to the setting, not to the theme")
        XCTAssertEqual(percent(dimmer), low)
    }

    // The mock card shows the picture under it frosted: with the most blur the box looks other than
    // with none, and with none again it looks as it did. The frosted copy of the picture is made
    // off the main thread, so the box changes a moment after the slider.
    func testThePreviewFrostsThePicture() {
        openSettings()
        pick("winter-snow")
        let bar = app.shown(slider)
        XCTAssertTrue(preview.appears(within: uiWait), "no preview")
        drag(bar, to: 0)
        XCTAssertTrue(eventually { (self.preview.value as? String)?.hasPrefix("0/") == true }, "the preview shows \(String(describing: preview.value))")
        let plain = preview.screenshot().pngRepresentation
        drag(bar, to: 1)
        XCTAssertTrue(eventually { self.preview.screenshot().pngRepresentation != plain }, "the preview is not frosted at \(String(describing: bar.value))")
        drag(bar, to: 0)
        XCTAssertTrue(eventually { self.preview.screenshot().pngRepresentation == plain }, "the preview stays frosted at \(String(describing: bar.value))")
    }

    // The settings may close at once after a drag, before the newest iOS tells the slider was let
    // go: the step shown last is still the one set, then and after a restart.
    func testTheValueStaysAfterARestart() {
        openSettings()
        pick("winter-frost")
        drag(app.shown(slider), to: 0.1)
        XCTAssertTrue(eventually { (self.percent(self.slider) ?? 100) < 30 }, "the slider stays at \(String(describing: slider.value)), \(slider.normalizedSliderPosition)")
        drag(app.shown(dimmer), to: 0.9)
        app.buttons["back"].firstMatch.tap(.hides(dimmer))
        openSettings()
        // Where the app saw each slider let go and what it set, for a value off below.
        let log = app.descendants(matching: .any)["uitest-touches"].firstMatch
        print("the touch log after leaving the settings: \(log.exists ? log.label : "none")")
        let set = percent(app.shown(slider))
        let shade = percent(app.shown(dimmer))
        XCTAssertTrue((set ?? 100) < 30, "the frosting is \(String(describing: set)) once the settings open again")
        XCTAssertTrue((shade ?? 0) > 70, "the shading is \(String(describing: shade)) once the settings open again")
        app.terminate()
        app.launchArguments = ["-uitest", "-AppleLanguages", "(ru)"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
        openSettings()
        XCTAssertEqual(percent(app.shown(slider)), set)
        XCTAssertEqual(percent(app.shown(dimmer)), shade)
    }
}
