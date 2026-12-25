import XCTest
@testable import ReciCore

// Which tap is the second of a double one, as SecondTapTest.kt.
final class SecondTapTests: XCTestCase {
    func testOnlyATapSoonAfterAStepAndNearItIsTheSecond() {
        var first = SecondTap()
        XCTAssertFalse(first.begins(at: 1, x: 100, y: 200))
        XCTAssertFalse(first.begins(at: 1.1, x: 100, y: 200), "no step yet")
        let cases: [(at: Double, x: Double, y: Double, dropped: Bool)] = [
            (2.39, 100, 200, true), (2.41, 100, 200, false), (2.1, 116, 216, true), (2.1, 124, 200, false),
        ]
        for c in cases {
            var second = SecondTap()
            XCTAssertFalse(second.begins(at: 2, x: 100, y: 200))
            second.stepped()
            XCTAssertEqual(second.begins(at: c.at, x: c.x, y: c.y), c.dropped, "\(c)")
        }
    }

    // UIKit asks more than once about one touch, and a dropped tap begins no time of its own.
    func testATapIsToldTheSameEachTimeAndADroppedOneDoesNotHoldBackTheNext() {
        var second = SecondTap()
        for _ in 0..<2 { XCTAssertFalse(second.begins(at: 2, x: 100, y: 200)) }
        second.stepped()
        for _ in 0..<2 { XCTAssertTrue(second.begins(at: 2.3, x: 100, y: 200)) }
        XCTAssertFalse(second.begins(at: 2.5, x: 100, y: 200))
    }
}
