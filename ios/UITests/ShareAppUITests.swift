import CoreText
import CoreImage
import UIKit
import XCTest

// Settings → Поделиться: the four tiles in their places, the QR code of
// each link as the screen shows it read back by CoreImage's detector, as a camera would, the
// share sheets, the way back, a dark theme and the largest text size. The counterpart of
// ShareAppUiTest.kt and web/tests/ui/share-app.test.mjs.
final class ShareAppUITests: XCTestCase {
    private var app: XCUIApplication!

    // tests/share-app.json, as the app keeps them.
    private let links = [
        ("play", "https://play.google.com/store/apps/details?id=org.kostja.reci"),
        ("appstore", "https://apps.apple.com/app/id6831608708"),
        ("apk", "https://github.com/finist0/reci/releases/latest/download/reci-release.apk"),
        ("web", "https://finist0.github.io/reci/web/"),
    ]

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func launch(_ more: [String] = []) {
        app.launchArguments = fresh + more
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    private func any(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }
    private func tile(_ id: String) -> XCUIElement { app.buttons["share:\(id)"] }
    private var qr: XCUIElement { any("qr") }

    // Rows below the fold are not hittable until scrolled to.
    private func reach(_ el: XCUIElement) -> XCUIElement {
        let screen = app.windows.firstMatch.frame
        for up in [true, false] {
            for _ in 0..<15 {
                if el.exists && el.isHittable && screen.contains(el.frame) { return el }
                if up { app.swipeUp() } else { app.swipeDown() }
            }
        }
        return el
    }

    private func openSettings() {
        app.openSettingsRoot()
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
    }

    // The tiles alone: while their screen is pushed over the settings, both are in the tree and
    // the tiles still slide in.
    private func openShare() {
        openSettings()
        openTiles(from: "Поделиться")
    }

    private func openTiles(from title: String) {
        let root = app.scrollViews["settingsPage-root"]
        let row = root.buttons[title]
        reach(row).tap(Effect(what: "the tiles alone") { self.tile("play").exists && !root.exists })
    }

    // The code alone, as the tiles above.
    private func openTile(_ id: String) {
        let t = tile(id)
        reach(t).tap(Effect(what: "the code of \(id) alone") { self.qr.exists && !t.exists })
    }

    private func back(_ effect: Effect) { app.buttons["back"].firstMatch.tap(effect) }

    // What CoreImage's detector reads from the code as the screen shows it.
    private func read(_ el: XCUIElement) -> String? {
        guard let image = CIImage(image: el.screenshot().image) else { return nil }
        let detector = CIDetector(ofType: CIDetectorTypeQRCode, context: nil, options: [CIDetectorAccuracy: CIDetectorAccuracyHigh])
        return detector?.features(in: image).compactMap { ($0 as? CIQRCodeFeature)?.messageString }.first
    }

    // The colour of a pixel of a screenshot, as RGB bytes, at a point given as fractions of its
    // width and height.
    private func colour(_ shot: XCUIScreenshot, _ fx: CGFloat, _ fy: CGFloat) throws -> [UInt8] {
        try colour(shot.image, fx, fy)
    }

    private enum PixelReadError: Error { case missingImage, missingContext }

    private func colour(_ image: UIImage, _ fx: CGFloat, _ fy: CGFloat, radius: Int = 0) throws -> [UInt8] {
        guard let cg = image.cgImage else { throw PixelReadError.missingImage }
        let side = 2 * radius + 1
        var px = [UInt8](repeating: 0, count: side * side * 4)
        let x = Int(CGFloat(cg.width - 1) * fx), y = Int(CGFloat(cg.height - 1) * fy)
        try px.withUnsafeMutableBytes { buf in
            guard let ctx = CGContext(data: buf.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: 4 * side,
                                              space: try XCTUnwrap(CGColorSpace(name: CGColorSpace.sRGB)),
                                              bitmapInfo: CGBitmapInfo.byteOrder32Big.rawValue | CGImageAlphaInfo.noneSkipLast.rawValue) else { throw PixelReadError.missingContext }
            ctx.draw(cg, in: CGRect(x: radius - x, y: radius + y - cg.height + 1, width: cg.width, height: cg.height))
        }
        return (0..<3).map { channel in
            let sum = stride(from: channel, to: px.count, by: 4).reduce(0) { $0 + Int(px[$1]) }
            return UInt8(sum / (side * side))
        }
    }

    func testPixelComparisonRejectsAMissingImage() {
        XCTAssertThrowsError(try colour(UIImage(), 0.5, 0.5))
    }

    // Авто paints the settings as the system is, at the tap and at a change of the system after it.
    func testAutoFollowsTheAppearanceOfTheSystem() throws {
        launch()
        openSettings()
        app.enterSettings("themes")
        let dark: [UInt8] = [17, 22, 18], light: [UInt8] = [238, 242, 230]
        // The Settings margin is painted with the applied palette, outside the panels. Screenshot
        // conversion can round any RGB channel by one level.
        func paints(_ expected: [UInt8]) -> Bool {
            guard let sample = try? colour(app.screenshot(), 0.005, 0.5), sample.count == 3 else { return false }
            return zip(sample, expected).allSatisfy { abs(Int($0.0) - Int($0.1)) <= 1 }
        }
        let auto = app.buttons["theme-auto"]
        app.chooseThemeTile(auto)
        XCTAssertTrue(eventually { paints(light) || paints(dark) }, "no background of Auto")
        let isLight = paints(light)
        let style = UIScreen.main.traitCollection.userInterfaceStyle
        if style == .dark || style == .light { XCTAssertEqual(isLight, style == .light, "Auto on the device's current appearance") }
        app.chooseThemeTile(app.buttons["theme-Кајмак"])
        XCTAssertTrue(eventually { !paints(light) && !paints(dark) })
        app.chooseThemeTile(auto)
        XCTAssertTrue(eventually { paints(isLight ? light : dark) })
        // The companion Mac test script changes the simulator itself at each activity.
        if ProcessInfo.processInfo.environment["RECI_LIVE_APPEARANCE"] == "1" {
            for wantLight in [!isLight, isLight] {
                let style = wantLight ? "light" : "dark"
                XCTContext.runActivity(named: "Switch simulator appearance to " + style) { _ in
                    XCTAssertTrue(eventually(uiLoad) { paints(wantLight ? light : dark) }, style)
                }
            }
        }
    }

    // A small screen shows the picture of its theme over its whole width, cut at the top and at the
    // foot alike.
    func testTheSmallScreensShowTheirPictures() throws {
        launch()
        openSettings()
        app.enterSettings("themes")
        for mode in ["winter-fir", "winter-drifts"] {
            let screen = app.shown(app.buttons["theme-" + mode])
            let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: mode, withExtension: "webp"))
            let image = try XCTUnwrap(UIImage(contentsOfFile: url.path))
            let size = screen.frame.size
            let height = size.width * image.size.height / image.size.width
            let format = UIGraphicsImageRendererFormat()
            format.scale = screen.screenshot().image.scale
            let expected = UIGraphicsImageRenderer(size: size, format: format).image { _ in
                image.draw(in: CGRect(x: 0, y: (size.height - height) / 2, width: size.width, height: height))
            }
            // Clear of the pills, the card and the line round the screen: between the two pills at the
            // top, and at the left edge.
            var seen = ""
            let points: [(CGFloat, CGFloat)] = [(0.35, 0.06), (0.45, 0.06), (0.55, 0.06), (0.022, 0.4), (0.022, 0.7)]
            let same = eventually {
                let shot = screen.screenshot().image
                return points.allSatisfy { x, y in
                    guard let lhs = try? self.colour(shot, x, y, radius: 3), let rhs = try? self.colour(expected, x, y, radius: 3) else { return false }
                    seen = "\(mode) at (\(x), \(y)): saw \(lhs), expected \(rhs)"
                    return zip(lhs, rhs).allSatisfy { abs(Int($0.0) - Int($0.1)) < 25 }
                }
            }
            XCTAssertTrue(same, seen)
        }
    }

    // On an SE the editor has the least space. Compare the actual
    // text frames with the intrinsic advances, including the capsule insets.
    func testEnglishWordAndAnswerFitTheSampleOfTheGlass() throws {
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(en)", "-uitest-sample-layout"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
        app.openSettingsRoot()
        app.enterSettings("themes")
        app.chooseThemeTile(app.buttons["theme-winter-fir"])
        let scale: CGFloat = UIDevice.current.userInterfaceIdiom == .pad ? 1.15 : 1
        let size = 24 * scale
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "literata", withExtension: "ttf"))
        let provider = try XCTUnwrap(CGDataProvider(url: url as CFURL))
        let font = try XCTUnwrap(CGFont(provider))
        let ct = CTFontCreateWithGraphicsFont(font, size, nil, nil)
        let axes = [0x77676874: 400.0, 0x6F70737A: Double(size)]
        let descriptor = CTFontDescriptorCreateCopyWithAttributes(CTFontCopyFontDescriptor(ct),
            [kCTFontVariationAttribute: axes] as CFDictionary)
        let wordFont = CTFontCreateWithFontDescriptor(descriptor, size, nil)
        let line = CTLineCreateWithAttributedString(NSAttributedString(string: "пријатељи",
            attributes: [NSAttributedString.Key(kCTFontAttributeName as String): wordFont]) as CFAttributedString)
        let wordWidth = CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil))
        let answerWidth = ("Don't know" as NSString).size(withAttributes: [.font: UIFont.systemFont(ofSize: 14 * scale)]).width
        func check(_ sample: XCUIElement) throws {
            let bounds = app.shown(sample).frame
            XCTAssertLessThanOrEqual(bounds.width, 375)
            func text(_ id: String) throws -> XCUIElement {
                try XCTUnwrap(app.staticTexts.matching(identifier: id).allElementsBoundByIndex.first {
                    !$0.frame.isEmpty && bounds.contains($0.frame)
                }, id)
            }
            let word = try text("previewWord"), answer = try text("previewAnswer")
            XCTAssertEqual(word.label, "пријатељи")
            XCTAssertEqual(answer.label, "Don't know")
            XCTAssertGreaterThanOrEqual(word.frame.width + 1, wordWidth)
            XCTAssertGreaterThanOrEqual(answer.frame.width + 1, answerWidth)
            // SwiftUI can include the capsule padding in the accessible frame.
            // Its label is centered, so derive the painted capsule edge from
            // the center and the independent typographic width.
            let capsuleLeft = answer.frame.midX - answerWidth / 2 - 12
            XCTAssertLessThanOrEqual(word.frame.maxX + 12, capsuleLeft + 1)
            XCTAssertGreaterThan(word.frame.maxY, answer.frame.minY)
            XCTAssertGreaterThan(answer.frame.maxY, word.frame.minY)
        }
        app.shown(app.buttons["Edit"]).tap(.shows(app.sliders["glassBlur"]))
        try check(any("glassPreview"))
    }

    // Count scanlines containing label ink. The selected winter palette has a dark
    // solid panel. Crop out the circle over the label first.
    private func inkHeight(_ element: XCUIElement, below: CGFloat) throws -> Int {
        let image = app.shown(element).screenshot().image
        let cg = try XCTUnwrap(image.cgImage)
        let top = Int((below * image.scale).rounded(.up))
        let w = cg.width, h = cg.height - top
        XCTAssertGreaterThan(h, 0)
        let crop = try XCTUnwrap(cg.cropping(to: CGRect(x: 0, y: top, width: w, height: h)))
        var pixels = [UInt8](repeating: 0, count: 4 * w * h)
        try pixels.withUnsafeMutableBytes { buffer in
            let ctx = try XCTUnwrap(CGContext(data: buffer.baseAddress, width: w, height: h,
                                              bitsPerComponent: 8, bytesPerRow: w * 4,
                                              space: CGColorSpaceCreateDeviceRGB(),
                                              bitmapInfo: CGBitmapInfo.byteOrder32Big.rawValue | CGImageAlphaInfo.noneSkipLast.rawValue))
            ctx.draw(crop, in: CGRect(x: 0, y: 0, width: w, height: h))
        }
        let lines = (0..<h).filter { y in
            (0..<w).contains { x in pixels[(y * w + x) * 4 + 1] > 120 }
        }
        XCTAssertFalse(lines.isEmpty, element.label)
        return lines.count
    }

    func testPickerLabelsGrowAtAccessibilityTextSize() throws {
        func measurements() throws -> [String: Int] {
            openSettings()
            app.enterSettings("themes")
            let window = app.windows.firstMatch.frame
            var measured: [String: Int] = [:]
            func button(_ label: String, _ name: String) {
                let frame = app.shown(app.buttons[label]).frame
                XCTAssertTrue(window.contains(frame), "\(name) at \(frame)")
                measured[name] = Int(frame.height)
            }
            button("Выбрать, Снегопад", "choose")
            app.chooseThemeTile(app.buttons["theme-winter-fir"])
            button("Изменить", "edit")
            measured["auto"] = try inkHeight(app.buttons["theme-auto"], below: 53)
            measured["palette"] = try inkHeight(app.buttons["theme-Кајмак"], below: 53)
            return measured
        }
        launch(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL"])
        let normal = try measurements()
        app.terminate()
        launch(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        let enlarged = try measurements()
        for (label, height) in normal {
            XCTAssertGreaterThan(try XCTUnwrap(enlarged[label]), height, label)
        }
    }

    func testTheFourTilesStandInTheirPlaces() {
        launch()
        openShare()
        XCTAssertEqual(any("headerTitle").label, "Поделиться приложением")
        XCTAssertTrue(app.staticTexts["Покажите QR-код другу: камера его телефона откроет ссылку."].exists)
        let f = Dictionary(uniqueKeysWithValues: links.map { ($0.0, reach(tile($0.0)).frame) })
        // Google Play top left, App Store top right, the APK bottom left, the web app bottom right.
        XCTAssertLessThanOrEqual(f["play"]!.maxX, f["appstore"]!.minX, "\(f)")
        XCTAssertEqual(f["play"]!.minY, f["appstore"]!.minY, accuracy: 1, "\(f)")
        XCTAssertEqual(f["play"]!.minX, f["apk"]!.minX, accuracy: 1, "\(f)")
        XCTAssertGreaterThanOrEqual(f["apk"]!.minY, f["play"]!.maxY, "\(f)")
        XCTAssertEqual(f["appstore"]!.minX, f["web"]!.minX, accuracy: 1, "\(f)")
        XCTAssertEqual(f["apk"]!.minY, f["web"]!.minY, accuracy: 1, "\(f)")
        XCTAssertEqual(f["play"]!.width, f["web"]!.width, accuracy: 1, "\(f)")
        for (id, label) in [("play", "Google Play"), ("appstore", "App Store"), ("apk", "APK-файл"), ("web", "Веб-версия")] {
            XCTAssertTrue(tile(id).label.contains(label), "\(id): \(tile(id).label)")
        }
        XCTAssertTrue(tile("apk").label.contains("Android без Google Play"), tile("apk").label)
    }

    func testEachTileShowsItsLinkAsAQrCodeThatReadsBack() {
        launch()
        openShare()
        let about = ["Страница приложения в Google Play, для Android", "Страница приложения в App Store, для iPhone и iPad",
                     "Файл для установки на Android без Google Play", "Приложение в браузере, на телефоне или компьютере"]
        for (i, (id, url)) in links.enumerated() {
            openTile(id)
            XCTAssertEqual(qr.label, "QR-код: \(url)")
            XCTAssertEqual(read(qr), url, id)
            let f = qr.frame
            XCTAssertEqual(f.width, f.height, accuracy: 1, "a square code: \(f)")
            XCTAssertEqual(any("shareUrl").label, url)
            XCTAssertEqual(any("shareAbout").label, about[i])
            // Under the code: the link, then what it opens.
            XCTAssertLessThanOrEqual(f.maxY, any("shareUrl").frame.minY)
            XCTAssertLessThanOrEqual(any("shareUrl").frame.maxY, any("shareAbout").frame.minY + 1)
            XCTAssertTrue(app.buttons["shareLink"].exists)
            back(.shows(tile("play")))
            XCTAssertTrue(tile("play").appears(within: uiWait))
        }
    }

    // The system share sheet comes up over the app, for the link of a code and for the text with
    // all the links over the tiles.
    func testTheShareIconsOpenTheShareSheet() {
        launch()
        openShare()
        let sheet = app.otherElements["ActivityListView"], list = app.collectionViews.firstMatch
        XCTAssertFalse(sheet.exists || list.exists, "no share sheet before the tap")
        app.buttons["shareAll"].tap(Effect(what: "the share sheet") { sheet.exists || list.exists })
        XCTAssertTrue(sheet.exists || list.exists)
        app.terminate()
        launch()
        openShare()
        openTile("apk")
        XCTAssertFalse(sheet.exists || list.exists, "no share sheet before the tap")
        app.buttons["shareLink"].tap(Effect(what: "the share sheet") { sheet.exists || list.exists })
        XCTAssertTrue(sheet.exists || list.exists)
    }

    func testBackGoesToTheTilesThenToTheSettings() {
        launch()
        openShare()
        openTile("web")
        back(.hides(qr))
        XCTAssertTrue(tile("web").appears(within: uiWait))
        back(.hides(tile("web")))
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
        let root = app.scrollViews["settingsPage-root"]
        XCTAssertEqual(root.buttons.matching(identifier: "Поделиться").count, 1)
    }

    // The screen keeps the dark background of Ноћ; the code stays black on white and reads.
    func testInADarkThemeTheCodeStaysBlackOnWhite() throws {
        launch()
        openSettings()
        app.enterSettings("themes")
        let night = app.shown(app.buttons["theme-Ноћ"])
        app.chooseThemeTile(night)
        app.backToSettings()
        back(.shows(app.buttons["next"]))
        openShare()
        openTile("play")
        XCTAssertEqual(read(qr), links[0].1)
        let code = qr.screenshot()
        // The quiet zone above the code, in the middle, is white.
        XCTAssertEqual(try colour(code, 0.5, 0.03), [255, 255, 255])
        // Beside the code, at the left edge of the screen, the dark background.
        let screen = app.screenshot()
        let window = app.windows.firstMatch.frame
        let px = try colour(screen, 0.01, qr.frame.midY / window.height)
        XCTAssertTrue(px.count == 3 && px.allSatisfy { $0 < 60 }, "the background beside the code: \(px)")
    }

    // The fonts of the app keep their size, but the largest text size must not break the screens
    // either: on the narrowest phone of the run nothing sticks out and the code keeps its size.
    func testTheTilesAndTheCodeFitWithTheLargestTextSize() {
        launch(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        openShare()
        let window = app.windows.firstMatch.frame
        let title = any("headerTitle")
        XCTAssertTrue(window.contains(title.frame), "the title \(title.frame) in \(window)")
        XCTAssertTrue(window.contains(app.buttons["shareAll"].frame))
        XCTAssertLessThanOrEqual(title.frame.maxX, app.buttons["shareAll"].frame.minX)
        var frames: [CGRect] = []
        for (id, _) in links {
            let f = reach(tile(id)).frame
            XCTAssertTrue(f.minX >= window.minX && f.maxX <= window.maxX, "\(id): \(f) in \(window)")
            XCTAssertFalse(frames.contains { $0.intersects(f.insetBy(dx: 1, dy: 1)) }, "\(id) overlaps: \(f)")
            frames.append(f)
        }
        openTile("apk")
        let f = qr.frame
        XCTAssertTrue(window.contains(f), "the code \(f) in \(window)")
        XCTAssertGreaterThanOrEqual(f.width, 160)
        XCTAssertEqual(read(qr), links[2].1)
        let url = any("shareUrl").frame
        XCTAssertTrue(url.minX >= window.minX && url.maxX <= window.maxX, "the link \(url)")
    }

    func testTheTilesInEnglish() {
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(en)"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
        app.buttons["Settings"].tap(.shows(app.staticTexts["Settings"]))
        openTiles(from: "Share")
        XCTAssertTrue(any("headerTitle").appears(within: uiWait))
        XCTAssertEqual(any("headerTitle").label, "Share the app")
        XCTAssertTrue(tile("apk").label.contains("APK file"), tile("apk").label)
        XCTAssertTrue(tile("web").label.contains("Web app"), tile("web").label)
        openTile("appstore")
        XCTAssertEqual(qr.label, "QR code: \(links[1].1)")
        XCTAssertEqual(any("shareAbout").label, "The app's page on the App Store, for iPhone and iPad")
    }
}
