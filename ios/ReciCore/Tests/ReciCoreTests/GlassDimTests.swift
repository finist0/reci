import Foundation
import XCTest
@testable import ReciCore

// "Затемнение карточки": the key, the range, the default and the middle against
// tests/glass-dim.json, which the tests of the Android app and the web version read too; the
// opacity of a tint stop; and that the value goes with the progress file.
final class GlassDimTests: XCTestCase {
    private let fixture = Fixtures.json("tests/glass-dim.json") as! [String: Any]

    private func repo() -> Repo { Repo(store: Fixtures.tempStore(), words: Fixtures.words) }

    private var key: String { fixture["key"] as! String }

    func testTheRangeTheDefaultAndTheMiddleAreTheSharedOnes() {
        XCTAssertEqual(Glass.minDim, fixture["min"] as? Int)
        XCTAssertEqual(Glass.maxDim, fixture["max"] as? Int)
        XCTAssertEqual(Glass.defaultDim, fixture["default"] as? Int)
        XCTAssertEqual(Glass.dimMiddle, (fixture["middle"] as! NSNumber).doubleValue)
    }

    func testTheKeyIsTheSharedOneAndTheDefaultIsKept() throws {
        var prefs = Prefs()
        XCTAssertEqual(prefs.glassDim, Glass.defaultDim)
        XCTAssertEqual(try JSONDecoder().decode(Prefs.self, from: Data("{}".utf8)).glassDim, Glass.defaultDim)
        prefs.glassDim = 21
        let saved = try JSONSerialization.jsonObject(with: JSONEncoder().encode(prefs)) as! [String: Any]
        XCTAssertEqual(saved[key] as? Int, 21)
    }

    func testTheMiddleKeepsItsShareOfTheTintAndTheEndsAreClearAndOpaque() {
        for a in [0.2, 0.68, 0.75, 0.88, 0.9] {
            XCTAssertEqual(Glass.dimmed(a, 50), a * Glass.dimMiddle, accuracy: 1e-12)
            XCTAssertEqual(Glass.dimmed(a, 75), a * Glass.dimMiddle / 2 + 0.5, accuracy: 1e-12)
            XCTAssertEqual(Glass.dimmed(a, Glass.minDim), 0, accuracy: 1e-12)
            XCTAssertEqual(Glass.dimmed(a, Glass.maxDim), 1, accuracy: 1e-12)
        }
    }

    func testTheOpacityOnlyGrowsWithTheValueAndStaysWithinZeroAndOne() {
        for a in [0.2, 0.68, 0.9] {
            let all = (Glass.minDim...Glass.maxDim).map { Glass.dimmed(a, $0) }
            XCTAssertEqual(all, all.sorted())
            XCTAssertTrue(all.allSatisfy { $0 >= 0 && $0 <= 1 })
        }
    }

    func testAValueOutOfRangeActsAsTheNearestEnd() throws {
        let big = try JSONDecoder().decode(Prefs.self, from: Data(#"{"glassDim": 500}"#.utf8))
        XCTAssertEqual(big.glassDim, 500)
        XCTAssertEqual(Glass.clampDim(big.glassDim), Glass.maxDim)
        XCTAssertEqual(Glass.dimmed(0.5, big.glassDim), Glass.dimmed(0.5, Glass.maxDim))
        XCTAssertEqual(Glass.dimmed(0.5, -9), Glass.dimmed(0.5, Glass.minDim))
    }

    func testTheValueGoesInAndOutWithTheProgressFile() throws {
        let r = repo()
        r.prefs.glassDim = 0
        var saved = try JSONSerialization.jsonObject(with: Backup.export(r)) as! [String: Any]
        XCTAssertEqual((saved["prefs"] as! [String: Any])[key] as? Int, 0, "the lowest value is saved too")
        r.prefs.glassDim = 64
        let file = try Backup.export(r)
        saved = try JSONSerialization.jsonObject(with: file) as! [String: Any]
        XCTAssertEqual((saved["prefs"] as! [String: Any])[key] as? Int, 64)

        let other = repo()
        XCTAssertEqual(other.prefs.glassDim, Glass.defaultDim)
        try Backup.import(file, into: other)
        XCTAssertEqual(other.prefs.glassDim, 64)
    }

    func testAFileWithoutTheValueTakesTheDefault() throws {
        var file = try JSONSerialization.jsonObject(with: Data(contentsOf: Fixtures.root.appendingPathComponent("tests/progress-sample.json"))) as! [String: Any]
        var prefs = file["prefs"] as! [String: Any]
        prefs[key] = nil
        file["prefs"] = prefs
        let sample = try JSONSerialization.data(withJSONObject: file)
        let r = repo()
        r.prefs.glassDim = 10
        try Backup.import(sample, into: r)
        XCTAssertEqual(r.prefs.glassDim, Glass.defaultDim)
    }
}
