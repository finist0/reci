import UIKit
import XCTest

// "Матовость стекла" and "Затемнение карточки": the rows of the settings are there for a winter
// theme only; the sliders move the preview at once, the preview frosts the picture under its card
// and keeps the frost once the app comes back, and the values stay after a restart. The range and
// the default are checked in ReciCore's GlassTests against tests/glass.json; here the values are
// read off the slider. The counterpart of the checks on the glass in the Android and the web tests.
final class GlassUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        // The frosted copies leave the cache as the app goes to the background, as they may on a
        // phone; no other test here sends the app there.
        app.launchArguments = fresh + ["-uitest-glass-evict"]
        XCTAssertTrue(app.startFresh())
    }

    private func openSettings() {
        app.openSettingsRoot()
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
        app.enterSettings("themes")
    }

    private func pick(_ id: String) {
        let tile = app.shown(app.buttons["theme-\(id)"])
        app.chooseThemeTile(tile)
        if id.hasPrefix("winter-") { editTheme() }
    }

    private func editTheme() {
        XCTAssertFalse(slider.exists)
        app.shown(app.buttons["Изменить"]).tap(.shows(slider))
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

    // How an element looks once it stands still: two screenshots in a row alike.
    private func still(_ el: XCUIElement) -> Data {
        var last = el.screenshot().pngRepresentation
        _ = eventually {
            let now = el.screenshot().pngRepresentation
            defer { last = now }
            return now == last
        }
        return last
    }

    // How far two shots of the preview are apart: the mean difference of their RGB bytes, 0 to
    // 255. The preview draws its own picture, so it looks the same wherever the settings are
    // scrolled, but where its frame falls between pixels the shot of another opening may begin or
    // end a pixel off: the least difference with one shot moved by up to a pixel each way counts.
    // Every third pixel of every third row is enough for a mean. Nil if a shot does not decode
    // or the sizes are further apart than that.
    private func distance(_ a: Data, _ b: Data) -> Double? {
        guard let a = rgb(a), let b = rgb(b) else { return nil }
        guard abs(a.width - b.width) <= 2, abs(a.height - b.height) <= 2 else { return nil }
        let w = min(a.width, b.width), h = min(a.height, b.height)
        guard w > 2, h > 2 else { return nil }
        var least = Double.infinity
        a.bytes.withUnsafeBufferPointer { p in
            b.bytes.withUnsafeBufferPointer { q in
                for dy in -1...1 {
                    for dx in -1...1 {
                        var sum = 0, count = 0
                        for y in stride(from: 1, to: h - 1, by: 3) {
                            for x in stride(from: 1, to: w - 1, by: 3) {
                                let i = ((y + dy) * a.width + x + dx) * 4, j = (y * b.width + x) * 4
                                for c in 0..<3 { sum += abs(Int(p[i + c]) - Int(q[j + c])) }
                                count += 3
                            }
                        }
                        least = min(least, Double(sum) / Double(count))
                    }
                }
            }
        }
        return least
    }

    // The pixels of a shot, four bytes each, the fourth unused.
    private func rgb(_ png: Data) -> (width: Int, height: Int, bytes: [UInt8])? {
        guard let cg = UIImage(data: png)?.cgImage else { return nil }
        let w = cg.width, h = cg.height
        var bytes = [UInt8](repeating: 0, count: w * h * 4)
        let drawn = bytes.withUnsafeMutableBytes { buf -> Bool in
            guard let ctx = CGContext(data: buf.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
            else { return false }
            ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
            return true
        }
        guard drawn else { return nil }
        return (w, h, bytes)
    }

    // Less than this apart, two shots of the preview may be one look: the frost of the most blur
    // over clear glass moved the shot of an iPhone 16 by about 6 of 255 on the average.
    private let alike = 0.5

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
        XCTAssertGreaterThanOrEqual(preview.frame.height, 149)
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

        // The editor's zoomed artwork must leave the palettes reachable.
        let night = app.shown(app.buttons["theme-Ноћ"])
        let editor = app.otherElements["row:glassEditor"]
        let palettes = app.otherElements["row:palettes"]
        XCTAssertLessThanOrEqual(editor.frame.maxY, palettes.frame.minY + 1)

        // Another theme has no picture: the row goes, the winter ones bring it back.
        app.chooseThemeTile(night)
        XCTAssertTrue(eventually { !self.slider.exists && !self.dimmer.exists }, "the sliders stay with a theme without a picture")
        pick("winter-fir")
        XCTAssertTrue(app.shown(slider).exists)
        XCTAssertEqual(percent(slider), 0, "the value belongs to the setting, not to the theme")
        XCTAssertEqual(percent(dimmer), low)
    }

    // The sliders take the place of the row at its height, and «Применить» brings the row back.
    func testTheGlassOpensInThePlaceOfTheRow() {
        openSettings()
        let aurora = app.buttons["theme-winter-aurora"], row = app.scrollViews["winterRow"], place = app.otherElements["row:winterThemes"]
        app.chooseThemeTile(aurora)
        let height = place.frame.height
        editTheme()
        XCTAssertFalse(row.exists)
        XCTAssertEqual(place.frame.height, height, accuracy: height / 10)
        drag(app.shown(slider), to: 0.9)
        XCTAssertTrue(eventually { (self.percent(self.slider) ?? 0) > 70 }, "the slider stays at \(String(describing: slider.value))")
        let set = percent(slider)
        app.shown(app.buttons["applyTheme"]).tap(.shows(row))
        XCTAssertFalse(slider.exists)
        XCTAssertTrue(aurora.isSelected)
        editTheme()
        XCTAssertEqual(percent(slider), set)
        // The page left with the sliders open begins with the row again.
        app.backToSettings()
        app.enterSettings("themes")
        XCTAssertTrue(row.exists)
        XCTAssertFalse(slider.exists)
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

    // A surface that found the frosted copy made already, as the preview of the settings opened a
    // second time does, keeps the frost after the copy left the cache while the app was in the
    // background: the next step of the shading draws it again. A surface with no copy of its own
    // would stay bare, as the copy is asked for again only when the surface appears or at another
    // step of the frosting.
    func testThePreviewStaysFrostedAfterTheAppComesBack() {
        openSettings()
        pick("winter-snow")
        XCTAssertTrue(preview.appears(within: uiWait), "no preview")
        // Clear glass, so the frost shows the most, and no frost at first: the bare glass to tell
        // the frost from.
        drag(app.shown(dimmer), to: 0)
        XCTAssertTrue(eventually { self.percent(self.dimmer) == 0 }, "the shading stays at \(String(describing: dimmer.value))")
        drag(app.shown(slider), to: 0)
        XCTAssertTrue(eventually { self.reads(0, 0) }, "the preview shows \(String(describing: preview.value))")
        _ = app.shown(preview)
        let bare = still(preview)
        drag(app.shown(slider), to: 1)
        XCTAssertTrue(eventually { (self.percent(self.slider) ?? 0) > 80 }, "the slider stays at \(String(describing: slider.value))")
        let high = percent(slider)
        XCTAssertTrue(eventually { self.reads(high, 0) }, "the preview shows \(String(describing: preview.value))")
        _ = app.shown(preview)
        XCTAssertTrue(eventually { (self.distance(self.preview.screenshot().pngRepresentation, bare) ?? 0) > self.alike }, "the preview is not frosted")
        let made = still(preview)
        // How far the frost moves the preview from the bare glass: the measure of the looks below.
        let frost = distance(made, bare) ?? 0
        XCTAssertGreaterThan(frost, alike, "the frost hardly shows")

        // Opened again, the preview finds the copy its first opening made.
        app.buttons["back"].firstMatch.tap(.hides(preview))
        app.enterSettings("themes")
        editTheme()
        XCTAssertTrue(preview.appears(within: uiWait), "no preview")
        _ = app.shown(dimmer)
        _ = app.shown(preview)
        let frosted = still(preview)
        let again = distance(frosted, made) ?? .infinity
        XCTAssertLessThan(again, frost / 3, "the preview opened again is not frosted as at its first opening: \(again) off it, the frost being \(frost)")

        drag(app.shown(dimmer), to: 1)
        XCTAssertTrue(eventually { (self.percent(self.dimmer) ?? 0) > 80 }, "the shading stays at \(String(describing: dimmer.value))")
        app.comeBack()
        drag(app.shown(dimmer), to: 0)
        XCTAssertTrue(eventually { self.reads(high, 0) }, "the preview shows \(String(describing: preview.value))")
        _ = app.shown(preview)
        // Frosted, the preview is the shot taken before the app left, give or take the edge of
        // its frame; bare, it is as far from it as the frost is.
        var shot = Data()
        var off = Double.infinity
        let same = eventually {
            shot = self.preview.screenshot().pngRepresentation
            off = self.distance(shot, frosted) ?? .infinity
            return off < frost / 3
        }
        let fromBare = distance(shot, bare) ?? .infinity
        let looks = fromBare < off ? "the preview shows the bare glass once the app came back" : "the preview looks otherwise once the app came back"
        XCTAssertTrue(same, looks + String(format: ": %.2f off the frosted look, %.2f off the bare one, the frost being %.2f", off, fromBare, frost))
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
        app.enterSettings("themes")
        editTheme()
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
        editTheme()
        XCTAssertEqual(percent(app.shown(slider)), set)
        XCTAssertEqual(percent(app.shown(dimmer)), shade)
    }
}
