import Foundation
import XCTest
@testable import ReciCore

// The hint on where the starred cards are: on the first star, once more three days later, then never.
final class FavHintTests: XCTestCase {
    func testTheHintComesTwiceAtLeastThreeDaysApart() throws {
        var p = Prefs()
        let start = Date(timeIntervalSince1970: 1_796_000_000)
        let day: TimeInterval = 24 * 3600
        XCTAssertTrue(p.favHintNow(start))
        XCTAssertFalse(p.favHintNow(start.addingTimeInterval(60)))
        XCTAssertFalse(p.favHintNow(start.addingTimeInterval(3 * day - 60)))
        XCTAssertTrue(p.favHintNow(start.addingTimeInterval(3 * day + 60)))
        XCTAssertFalse(p.favHintNow(start.addingTimeInterval(30 * day)))
        // The count survives a round trip through the stored preferences.
        let back = try JSONDecoder().decode(Prefs.self, from: JSONEncoder().encode(p))
        XCTAssertEqual([back.favHints, Int(back.favHintAt)], [2, Int(start.timeIntervalSince1970 * 1000)])
    }
}
