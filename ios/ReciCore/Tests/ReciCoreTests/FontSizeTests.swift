import Foundation
import XCTest
@testable import ReciCore

// "Размер шрифта": the range, the default and the factor of the text of a card other than its
// headword against tests/font-size.json, which FontSizeTest.kt and web/tests/font-size.test.mjs
// check too.
final class FontSizeTests: XCTestCase {
    private let fixture = Fixtures.json("tests/font-size.json") as! [String: Any]

    func testTheRangeAndTheDefaultAreTheSharedOnes() {
        XCTAssertEqual(FontSize.defaultSize, fixture["default"] as? Int)
        XCTAssertEqual(FontSize.min, fixture["min"] as? Int)
        XCTAssertEqual(FontSize.max, fixture["max"] as? Int)
        XCTAssertEqual(FontSize.phrase, (fixture["phrase"] as! NSNumber).doubleValue)
    }

    func testAFreshInstallHasTheDefaultSize() {
        XCTAssertEqual(Prefs().wordSize, FontSize.defaultSize)
        XCTAssertEqual(FontSize.scale(Prefs().wordSize), 1)
    }

    func testTheCardTextScalesAsTheFixtureSays() {
        let cases = (fixture["scale"] as! [[Any]]).map { $0.map { ($0 as! NSNumber).doubleValue } }
        XCTAssertGreaterThanOrEqual(cases.count, 10)
        for c in cases {
            XCTAssertEqual(FontSize.scale(Int(c[0])), c[1], accuracy: 0.00006, "size \(Int(c[0]))")
        }
    }

    // Not merely close: at the default the card must be drawn exactly as before.
    func testTheDefaultSizeLeavesTheCardTextAsItWas() {
        XCTAssertEqual(FontSize.scale(FontSize.defaultSize), 1.0)
    }

    func testTheFactorGrowsWithTheSizeAndStopsAtTheEnds() {
        let all = (FontSize.min...FontSize.max).map(FontSize.scale)
        XCTAssertEqual(all, all.sorted())
        XCTAssertEqual(Set(all).count, all.count)
        XCTAssertEqual(FontSize.scale(FontSize.min - 10), FontSize.scale(FontSize.min))
        XCTAssertEqual(FontSize.scale(FontSize.max + 10), FontSize.scale(FontSize.max))
    }

    // Settings saved by an older version, or written by hand, may carry any size: the factor
    // stays within the range, and settings without a size get the default.
    func testSavedSettingsKeepTheirSizeAndAFactorInTheRange() throws {
        let big = try JSONDecoder().decode(Prefs.self, from: Data(#"{"wordSize": 120}"#.utf8))
        XCTAssertEqual(big.wordSize, 120)
        XCTAssertEqual(FontSize.scale(big.wordSize), FontSize.scale(FontSize.max))
        let none = try JSONDecoder().decode(Prefs.self, from: Data("{}".utf8))
        XCTAssertEqual(none.wordSize, FontSize.defaultSize)
    }

    func testTheHeadwordShrinksSoItsWidestWordFitsAsTheFixtureSays() {
        XCTAssertEqual(FontSize.headShrink, (fixture["head_shrink"] as! NSNumber).doubleValue)
        XCTAssertEqual(FontSize.headRoom, (fixture["head_room"] as! NSNumber).doubleValue)
        let cases = (fixture["head"] as! [[Any]]).map { $0.map { ($0 as! NSNumber).doubleValue } }
        XCTAssertGreaterThanOrEqual(cases.count, 5)
        for c in cases {
            XCTAssertEqual(FontSize.head(c[0], widest: c[1], room: c[2]), c[3], accuracy: 0.0001, "\(c[0]), \(c[1]) on \(c[2])")
        }
    }
}
