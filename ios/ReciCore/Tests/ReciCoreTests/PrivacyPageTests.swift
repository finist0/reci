import XCTest
@testable import ReciCore

// The privacy policy in the language of the interface, as web/tests/page-lang.test.mjs checks it.
final class PrivacyPageTests: XCTestCase {
    override func tearDown() {
        I18n.lang = "ru"
    }

    func testTheInterfaceLinksThePolicyInItsLanguage() {
        XCTAssertEqual(["ru", "sr", "en"].map(Telemetry.privacyPage), ["privacy.html", "privacy-sr.html", "privacy.html"])
        I18n.lang = "sr"
        XCTAssertEqual(Telemetry.privacy, "https://finist0.github.io/reci/web/privacy-sr.html")
    }
}
