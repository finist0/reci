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

    func testAutoPreviewMatchesItsAppliedSurfaceUnderAnOppositeOverride() throws {
        launch()
        openSettings()
        app.enterSettings("themes")
        let auto = app.buttons["theme-auto"]
        app.chooseThemeTile(auto)
        app.backToSettings()
        let dark: [UInt8] = [17, 22, 18], light: [UInt8] = [238, 242, 230]
        // Screenshot conversion can round any RGB channel by one level.
        func matches(_ sample: [UInt8], _ expected: [UInt8]) -> Bool {
            sample.count == 3 && expected.count == 3 &&
                zip(sample, expected).allSatisfy { abs(Int($0.0) - Int($0.1)) <= 1 }
        }
        // The Settings margin is painted with the applied palette, outside the panels. The page
        // is shaded while it slides back in.
        var applied: [UInt8] = []
        _ = eventually {
            applied = (try? colour(app.screenshot(), 0.005, 0.5)) ?? []
            return matches(applied, light) || matches(applied, dark)
        }
        let isLight = matches(applied, light)
        XCTAssertTrue(isLight || matches(applied, dark), "applied Auto background: \(applied)")
        let baseline = isLight ? light : dark
        let style = UIScreen.main.traitCollection.userInterfaceStyle
        if style == .dark || style == .light {
            XCTAssertTrue(matches(applied, style == .dark ? dark : light),
                          "Auto on the device's current appearance: \(applied)")
        }
        app.enterSettings("themes")
        let pager = any("themePager")
        let opposite = app.buttons[isLight ? "theme-Ноћ" : "theme-Липа"]
        app.chooseThemeTile(opposite)
        let choose = app.buttons["chooseTheme"]
        app.shown(auto).tap(Effect(what: "Auto preview") { choose.label.contains("Авто") && choose.isEnabled })
        XCTAssertTrue(opposite.isSelected)
        func assertPreview(file: StaticString = #filePath, line: UInt = #line) throws {
            let sample = try colour(app.shown(pager).screenshot(), 0.1, 0.12)
            XCTAssertTrue(matches(sample, baseline), "Auto preview: \(sample), expected \(baseline)", file: file, line: line)
        }
        try assertPreview()
        // The companion Mac test script changes the simulator itself at each
        // activity, while Auto is visible and the forced theme stays applied.
        if ProcessInfo.processInfo.environment["RECI_LIVE_APPEARANCE"] == "1" {
            for wantLight in [!isLight, isLight] {
                let expected = wantLight ? light : dark
                let style = wantLight ? "light" : "dark"
                XCTContext.runActivity(named: "Switch simulator appearance to " + style) { _ in
                    XCTAssertTrue(eventually(uiLoad) {
                        guard let sample = try? self.colour(pager.screenshot(), 0.1, 0.12) else { return false }
                        return matches(sample, expected)
                    }, style)
                    XCTAssertTrue(opposite.isSelected)
                    XCTAssertTrue(choose.isEnabled)
                }
            }
        }
        app.shown(choose).tap(.selected(auto))
        try assertPreview()
    }

    func testWinterPreviewsKeepTheIllustratedEdge() throws {
        let device = XCUIDevice.shared
        let original = device.orientation
        defer { if UIDevice.current.userInterfaceIdiom == .pad { device.orientation = original } }
        if UIDevice.current.userInterfaceIdiom == .pad { device.orientation = .landscapeLeft }
        launch()
        openSettings()
        app.enterSettings("themes")
        for (mode, bottom) in [("winter-fir", false), ("winter-drifts", true)] {
            app.chooseThemeTile(app.buttons["theme-" + mode])
            let pager = app.shown(app.collectionViews["themePager"]).frame
            let window = app.windows.firstMatch
            let bounds = window.frame
            let shot = window.screenshot().image
            XCTAssertTrue(bounds.contains(pager), "\(pager) outside \(bounds)")
            XCTAssertEqual(shot.size.width / shot.size.height, bounds.width / bounds.height, accuracy: 0.01)
            let size = pager.size
            let format = UIGraphicsImageRendererFormat()
            format.scale = shot.size.width * shot.scale / bounds.width
            let renderer = UIGraphicsImageRenderer(size: size, format: format)
            // UIKit draws the oriented window image in the same point coordinates as XCUI.
            let actual = renderer.image { _ in
                shot.draw(in: bounds.offsetBy(dx: -pager.minX, dy: -pager.minY))
            }
            let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: mode, withExtension: "webp"))
            let image = try XCTUnwrap(UIImage(contentsOfFile: url.path))
            let height = size.width * image.size.height / image.size.width
            let expected = renderer.image { _ in
                image.draw(in: CGRect(x: 0, y: bottom ? size.height - height : 0, width: size.width, height: height))
            }
            // The card fills the middle third. The page indicator sits a fixed
            // distance from the bottom, so it covers more of a short pager.
            let indicator = app.pageIndicators["themePager"].frame
            XCTAssertTrue(pager.intersects(indicator), "indicator \(indicator) outside pager \(pager)")
            let cardBottom = size.height * 2 / 3
            let gap = indicator.minY - pager.minY - cardBottom
            let step = gap / 3
            let radius = 4
            // Leave room for the entire pixel patch and coordinate rounding.
            XCTAssertGreaterThan(step * format.scale, CGFloat(radius + 2))
            let rows = [0.08, 0.18, (cardBottom + step) / size.height, (cardBottom + 2 * step) / size.height]
            for x in [CGFloat(0.60), 0.74, 0.88] {
                for y in rows {
                    // Average a small patch so subpixel placement of a needle or snowflake
                    // cannot change the result of a whole crop comparison.
                    let lhs = try colour(actual, x, y, radius: radius)
                    let rhs = try colour(expected, x, y, radius: radius)
                    XCTAssertEqual(lhs.count, 3)
                    XCTAssertEqual(rhs.count, 3)
                    XCTAssertTrue(zip(lhs, rhs).allSatisfy { abs(Int($0.0) - Int($0.1)) < 25 },
                                  "\(mode) at (\(x), \(y)) in \(pager): saw \(lhs), expected \(rhs)")
                }
            }
        }
    }

    // On an SE the editor has less space than the pager. Compare the actual
    // text frames with the intrinsic advances, including the capsule insets.
    func testEnglishWordAndAnswerFitBothWinterSamples() throws {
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
        try check(any("themePager"))
        app.shown(app.buttons["Edit"]).tap(.shows(app.sliders["glassBlur"]))
        try check(any("glassPreview"))
    }

    // Count scanlines containing label ink. The selected winter palette has a dark
    // solid panel. Crop out the thumbnail artwork and the Edit chevron first.
    private func inkHeight(_ element: XCUIElement, below: CGFloat = 0, width: CGFloat = 1, from: CGFloat = 0) throws -> Int {
        let image = app.shown(element).screenshot().image
        let cg = try XCTUnwrap(image.cgImage)
        let top = Int((below * image.scale).rounded(.up))
        let w = Int(CGFloat(cg.width) * width), h = cg.height - top
        XCTAssertGreaterThan(h, 0)
        let crop = try XCTUnwrap(cg.cropping(to: CGRect(x: Int(CGFloat(cg.width) * from), y: top, width: w, height: h)))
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
        func measurements(category: UIContentSizeCategory) throws -> [String: Int] {
            openSettings()
            app.enterSettings("themes")
            let fir = app.buttons["theme-winter-fir"]
            app.chooseThemeTile(fir)
            let actionSize = app.shown(app.buttons["chooseTheme"]).frame.size
            XCTAssertLessThanOrEqual(actionSize.width, app.windows.firstMatch.frame.width)
            let pager = app.shown(any("themePager"))
            func visibleSample(_ id: String) throws -> XCUIElement {
                try XCTUnwrap(pager.staticTexts.matching(identifier: id).allElementsBoundByIndex.first {
                    !$0.frame.isEmpty && pager.frame.contains($0.frame)
                }, id)
            }
            let word = try visibleSample("previewWord")
            let answer = try visibleSample("previewAnswer")
            XCTAssertEqual(word.label, "пријатељи")
            XCTAssertTrue(word.frame.minY < answer.frame.maxY && answer.frame.minY < word.frame.maxY)
            XCTAssertLessThanOrEqual(word.frame.maxX, answer.frame.minX)
            // The horizontal strip can grow with a caption. A clipped two-line label
            // must not pass just because a few glyphs got taller.
            let traits = UITraitCollection(preferredContentSizeCategory: category)
            let caption = UIFont.preferredFont(forTextStyle: .caption1, compatibleWith: traits)
            let tile = app.shown(fir)
            let lines = tile.label.split(separator: " ").map(String.init)
            XCTAssertEqual(lines.count, 2)
            for line in lines {
                let width = (line as NSString).size(withAttributes: [.font: caption]).width
                XCTAssertGreaterThanOrEqual(tile.frame.width + 1, width, line)
            }
            XCTAssertGreaterThanOrEqual(tile.frame.height - 66, caption.lineHeight * 2 - 1)
            var measured = ["choose": Int(actionSize.height),
                            "edit": try inkHeight(app.buttons["Изменить"], width: 0.80),
                            "auto": try inkHeight(app.buttons["theme-auto"], below: 53),
                            "palette": try inkHeight(app.buttons["theme-Кајмак"], below: 53),
                            "two-line fir caption": try inkHeight(fir, below: 67)]
            let choose = app.buttons["chooseTheme"]
            app.shown(app.buttons["theme-auto"]).tap(Effect(what: "Auto candidate") {
                choose.isEnabled && choose.label.contains("Авто")
            })
            measured["candidate"] = try inkHeight(choose, width: 0.30)
            measured["action"] = try inkHeight(choose, width: 0.30, from: 0.70)
            return measured
        }
        launch(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL"])
        let normal = try measurements(category: .large)
        app.terminate()
        launch(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        let enlarged = try measurements(category: .accessibilityExtraExtraExtraLarge)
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
