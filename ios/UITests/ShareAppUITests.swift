import CoreImage
import UIKit
import XCTest

// Settings → Помочь автору → Поделиться с другом: the four tiles in their places, the QR code of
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
        app.buttons["Настройки"].tap(.shows(app.staticTexts["Настройки"]))
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
    }

    // The tiles alone: while their screen is pushed over the settings, both are in the tree and
    // the tiles still slide in.
    private func openShare() {
        openSettings()
        reach(app.buttons["helpTheAuthor"]).tap(.shows(app.buttons["share"]))
        XCTAssertTrue(app.buttons["share"].appears(within: uiWait))
        let settings = app.staticTexts["Настройки"]
        app.buttons["share"].tap(Effect(what: "the tiles alone") { self.tile("play").exists && !settings.exists })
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
    private func colour(_ shot: XCUIScreenshot, _ fx: CGFloat, _ fy: CGFloat) -> [UInt8] {
        guard let cg = shot.image.cgImage else { return [] }
        var px = [UInt8](repeating: 0, count: 4)
        let x = Int(CGFloat(cg.width - 1) * fx), y = Int(CGFloat(cg.height - 1) * fy)
        px.withUnsafeMutableBytes { buf in
            guard let ctx = CGContext(data: buf.baseAddress, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
            else { return }
            ctx.draw(cg, in: CGRect(x: -x, y: y - cg.height + 1, width: cg.width, height: cg.height))
        }
        return Array(px.prefix(3))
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
        XCTAssertFalse(app.navigationBars["Помочь автору"].waitForExistence(timeout: uiQuiet), "the sheet of helping the author stays closed")
    }

    // The screen keeps the dark background of Ноћ; the code stays black on white and reads.
    func testInADarkThemeTheCodeStaysBlackOnWhite() {
        launch()
        openSettings()
        let night = app.shown(app.buttons["theme-Ноћ"])
        night.tap(.selected(night))
        back(.shows(app.buttons["next"]))
        openShare()
        openTile("play")
        XCTAssertEqual(read(qr), links[0].1)
        let code = qr.screenshot()
        // The quiet zone above the code, in the middle, is white.
        XCTAssertEqual(colour(code, 0.5, 0.03), [255, 255, 255])
        // Beside the code, at the left edge of the screen, the dark background.
        let screen = app.screenshot()
        let window = app.windows.firstMatch.frame
        let px = colour(screen, 0.01, qr.frame.midY / window.height)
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
        reach(app.buttons["helpTheAuthor"]).tap(.shows(app.buttons["share"]))
        app.buttons["share"].tap(.shows(tile("play")))
        XCTAssertTrue(any("headerTitle").appears(within: uiWait))
        XCTAssertEqual(any("headerTitle").label, "Share the app")
        XCTAssertTrue(tile("apk").label.contains("APK file"), tile("apk").label)
        XCTAssertTrue(tile("web").label.contains("Web app"), tile("web").label)
        openTile("appstore")
        XCTAssertEqual(qr.label, "QR code: \(links[1].1)")
        XCTAssertEqual(any("shareAbout").label, "The app's page on the App Store, for iPhone and iPad")
    }
}
