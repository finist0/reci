import Foundation
import XCTest
@testable import ReciCore

// "Матовость стекла": the key, the range, the default and the radius against tests/glass.json,
// which the tests of the Android app and the web version read too; and that the value goes with
// the progress file like the size of the font does.
final class GlassTests: XCTestCase {
    private let fixture = Fixtures.json("tests/glass.json") as! [String: Any]

    private func repo() -> Repo { Repo(store: Fixtures.tempStore(), words: Fixtures.words) }

    private var key: String { fixture["key"] as! String }

    func testTheRangeAndTheDefaultAreTheSharedOnes() {
        XCTAssertEqual(Glass.min, fixture["min"] as? Int)
        XCTAssertEqual(Glass.max, fixture["max"] as? Int)
        XCTAssertEqual(Glass.defaultBlur, fixture["default"] as? Int)
        XCTAssertEqual(Glass.maxRadius, (fixture["maxRadius"] as! NSNumber).doubleValue)
        XCTAssertEqual(Glass.middleRadius, (fixture["middleRadius"] as! NSNumber).doubleValue)
    }

    func testTheKeyIsTheSharedOne() throws {
        var prefs = Prefs()
        prefs.glassBlur = 73
        let saved = try JSONSerialization.jsonObject(with: JSONEncoder().encode(prefs)) as! [String: Any]
        XCTAssertEqual(saved[key] as? Int, 73)
    }

    func testAFreshInstallFrostsByDefault() throws {
        XCTAssertEqual(Prefs().glassBlur, Glass.defaultBlur)
        // A file of an earlier version has none.
        XCTAssertEqual(try JSONDecoder().decode(Prefs.self, from: Data("{}".utf8)).glassBlur, Glass.defaultBlur)
    }

    func testTheRadiusGrowsFromNoBlurToTheLargest() {
        XCTAssertEqual(Glass.radius(Glass.min), 0)
        XCTAssertEqual(Glass.radius(Glass.max), Glass.maxRadius)
        XCTAssertEqual(Glass.curve, (fixture["curve"] as! NSNumber).doubleValue)
        XCTAssertEqual(Glass.radius(Glass.defaultBlur), Glass.middleRadius, accuracy: 1e-12)
        XCTAssertEqual(Glass.radius(25), Glass.middleRadius * pow(0.5, Glass.curve), accuracy: 1e-12)
        XCTAssertEqual(Glass.radius(75), Glass.middleRadius + (Glass.maxRadius - Glass.middleRadius) * pow(0.5, Glass.curve), accuracy: 1e-12)
        let all = (Glass.min...Glass.max).map(Glass.radius)
        XCTAssertEqual(all, all.sorted())
        XCTAssertEqual(Set(all).count, all.count)
    }

    func testAValueOutOfRangeIsKeptAndUsedAsTheNearestEnd() throws {
        let big = try JSONDecoder().decode(Prefs.self, from: Data(#"{"glassBlur": 500}"#.utf8))
        XCTAssertEqual(big.glassBlur, 500)
        XCTAssertEqual(Glass.clamp(big.glassBlur), Glass.max)
        XCTAssertEqual(Glass.radius(big.glassBlur), Glass.maxRadius)
        let negative = try JSONDecoder().decode(Prefs.self, from: Data(#"{"glassBlur": -7}"#.utf8))
        XCTAssertEqual(Glass.clamp(negative.glassBlur), Glass.min)
        XCTAssertEqual(Glass.radius(negative.glassBlur), 0)
        XCTAssertEqual(Glass.clamp(Glass.defaultBlur), Glass.defaultBlur)
    }

    func testTheValueGoesInAndOutWithTheProgressFile() throws {
        let r = repo()
        r.prefs.glassBlur = 0
        var saved = try JSONSerialization.jsonObject(with: Backup.export(r)) as! [String: Any]
        XCTAssertEqual((saved["prefs"] as! [String: Any])[key] as? Int, 0, "no blur is saved too")
        r.prefs.glassBlur = 87
        let file = try Backup.export(r)
        saved = try JSONSerialization.jsonObject(with: file) as! [String: Any]
        XCTAssertEqual((saved["prefs"] as! [String: Any])[key] as? Int, 87)

        let other = repo()
        XCTAssertEqual(other.prefs.glassBlur, Glass.defaultBlur)
        try Backup.import(file, into: other)
        XCTAssertEqual(other.prefs.glassBlur, 87)
    }

    // A file of an earlier version, or of the other apps before they had the setting, has none:
    // the phone keeps the default rather than the value it had.
    func testAFileWithoutTheValueLoadsAndTakesTheDefault() throws {
        var file = try JSONSerialization.jsonObject(with: Data(contentsOf: Fixtures.root.appendingPathComponent("tests/progress-sample.json"))) as! [String: Any]
        var prefs = file["prefs"] as! [String: Any]
        prefs[key] = nil
        file["prefs"] = prefs
        let sample = try JSONSerialization.data(withJSONObject: file)
        let r = repo()
        r.prefs.glassBlur = 10
        try Backup.import(sample, into: r)
        XCTAssertEqual(r.prefs.glassBlur, Glass.defaultBlur)
    }
}
