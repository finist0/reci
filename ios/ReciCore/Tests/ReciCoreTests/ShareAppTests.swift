import Foundation
import XCTest
@testable import ReciCore
#if canImport(CoreImage)
import CoreImage
#endif

// "Поделиться приложением": the links against tests/share-app.json, which ShareAppTest.kt and
// web/tests/share.test.mjs check too, and the QR codes of CoreImage read back by its own detector,
// as a camera would. The codes are tried on macOS only: Linux has no CoreImage.
final class ShareAppTests: XCTestCase {
    private let fixture = Fixtures.json("tests/share-app.json") as! [String: Any]
    private var links: [[String: String]] { fixture["links"] as! [[String: String]] }
    // ZXing's codes of the same texts, from QrTest.kt.
    private var codes: [[String: Any]] { (Fixtures.json("tests/qr.json") as! [String: Any])["codes"] as! [[String: Any]] }

    override func setUp() {
        Fixtures.loadTables()
    }

    override func tearDown() {
        I18n.lang = "ru"
        I18n.latin = false
    }

    func testTheTilesHoldTheSharedLinksInTheirOrder() {
        XCTAssertEqual(ShareApp.targets.map(\.id), links.map { $0["id"]! })
        XCTAssertEqual(ShareApp.targets.map(\.url), links.map { $0["url"]! })
        XCTAssertEqual(ShareApp.targets.map(\.id), ["play", "appstore", "apk", "web"])
        XCTAssertEqual(ShareApp.target("apk")?.url, ShareApp.apk)
        XCTAssertNil(ShareApp.target("nowhere"))
    }

    func testTheLinksAreOfProductionAndOfTheLatestRelease() {
        XCTAssertEqual(ShareApp.play, "https://play.google.com/store/apps/details?id=org.kostja.reci")
        XCTAssertEqual(ShareApp.appStore, "https://apps.apple.com/app/id6831608708")
        XCTAssertEqual(ShareApp.apk, "https://github.com/finist0/reci/releases/latest/download/reci-release.apk")
        XCTAssertEqual(ShareApp.web, "https://finist0.github.io/reci/web/")
        for x in ShareApp.targets {
            XCTAssertTrue(x.url.hasPrefix("https://"), x.url)
            XCTAssertFalse(x.url.contains("testing"), x.url)
            XCTAssertTrue(x.url.unicodeScalars.allSatisfy { $0.value >= 0x21 && $0.value <= 0x7e }, x.url)
            XCTAssertNotNil(URL(string: x.url), x.url)
        }
    }

    func testEachTileSaysWhatItOpensInEveryLanguage() {
        for lang in ["ru", "en", "sr"] {
            I18n.lang = lang
            for x in ShareApp.targets {
                XCTAssertFalse(x.title.isEmpty || x.summary.isEmpty || x.about.isEmpty, "\(lang) \(x.id)")
            }
        }
        I18n.lang = "en"
        XCTAssertEqual(ShareApp.targets.map(\.title), ["Google Play", "App Store", "APK file", "Web app"])
        I18n.lang = "sr"
        XCTAssertEqual(ShareApp.target("web")?.title, "Веб верзија")
        I18n.latin = true
        XCTAssertEqual(ShareApp.target("web")?.title, "Veb verzija")
    }

    // Google Play for Android, the App Store for an iPhone, the web version for a computer.
    func testTheTextWithAllTheLinks() {
        let tails = fixture["shareTail"] as! [String: String]
        let deck = Decks.deck("sr-ru")
        for lang in ["ru", "en", "sr"] {
            I18n.lang = lang
            XCTAssertEqual(ShareApp.text(deck), deck.shareText + tails[lang]!, lang)
        }
        I18n.lang = "ru"
        XCTAssertTrue(ShareApp.text(deck).hasPrefix("НЕРодная речь"))
        I18n.lang = "sr"
        I18n.latin = true
        XCTAssertTrue(ShareApp.text(deck).hasPrefix("НЕРодная речь — srpske reči"), ShareApp.text(deck))
    }

    #if canImport(CoreImage)
    // What CoreImage's detector reads from the picture, as a camera finds a code in a photo.
    private func read(_ image: CGImage) -> CIQRCodeFeature? {
        let detector = CIDetector(ofType: CIDetectorTypeQRCode, context: nil, options: [CIDetectorAccuracy: CIDetectorAccuracyHigh])
        return detector?.features(in: CIImage(cgImage: image)).compactMap { $0 as? CIQRCodeFeature }.first
    }

    private func rowsOf(_ code: [String: Any]) -> [[Bool]] {
        (code["rows"] as! [String]).map { $0.map { $0 == "1" } }
    }

    func testEachLinkReadsBackFromItsCode() throws {
        for x in ShareApp.targets {
            let m = try XCTUnwrap(Qr.matrix(x.url), x.url)
            let image = try XCTUnwrap(Qr.image(m, scale: 8))
            let found = try XCTUnwrap(read(image), x.url)
            XCTAssertEqual(found.messageString, x.url)
            XCTAssertEqual(found.symbolDescriptor?.errorCorrectionLevel, .levelM, x.url)
        }
    }

    // CoreImage picks the version ZXing does for the links: the same byte mode at level M.
    func testACodeIsASquareOfTheVersionZxingPicks() throws {
        for x in ShareApp.targets {
            let m = try XCTUnwrap(Qr.matrix(x.url))
            XCTAssertTrue(m.allSatisfy { $0.count == m.count })
            let zxing = try XCTUnwrap(codes.first { $0["text"] as? String == x.url })
            XCTAssertEqual(m.count, 17 + 4 * (zxing["version"] as! Int), x.url)
            XCTAssertTrue(Qr.finders(m), "the finder patterns of \(x.url) in their corners")
            // The links are short: a small code, easy for a camera across a table.
            XCTAssertLessThanOrEqual(m.count, 17 + 4 * 5, x.url)
        }
    }

    // The picture of a code: the quiet zone of four modules around, white, the modules black,
    // nothing in between.
    func testThePictureIsBlackOnWhiteWithTheQuietZone() throws {
        let m = try XCTUnwrap(Qr.matrix(ShareApp.web))
        let scale = 3
        let image = try XCTUnwrap(Qr.image(m, scale: scale))
        XCTAssertEqual(image.width, (m.count + 2 * Qr.quiet) * scale)
        XCTAssertEqual(image.height, image.width)
        let data = try XCTUnwrap(image.dataProvider?.data as Data?)
        XCTAssertEqual(Set(data), [0, 255])
        let side = image.width
        let at = { (x: Int, y: Int) in data[y * image.bytesPerRow + x] }
        for i in 0..<side {
            for q in 0..<(Qr.quiet * scale) {
                XCTAssertEqual(at(i, q), 255)
                XCTAssertEqual(at(q, i), 255)
                XCTAssertEqual(at(i, side - 1 - q), 255)
                XCTAssertEqual(at(side - 1 - q, i), 255)
            }
        }
        // The top left module, dark, and the one right of it at the scale.
        let first = Qr.quiet * scale
        XCTAssertEqual(at(first, first), 0)
        XCTAssertEqual(at(first + scale - 1, first + scale - 1), 0)
    }

    // ZXing's codes drawn by Qr.image read back too: the picture is right whatever made the code.
    func testZxingsCodesReadBackFromTheirPictures() throws {
        for code in codes {
            let image = try XCTUnwrap(Qr.image(rowsOf(code), scale: 8))
            XCTAssertEqual(read(image)?.messageString, code["text"] as? String)
        }
    }
    #endif
}
