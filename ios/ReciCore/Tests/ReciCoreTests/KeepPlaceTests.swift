import XCTest
@testable import ReciCore

final class KeepPlaceTests: XCTestCase {
    // The steps for the passes of a list that shows the row from the pass [from] on.
    private func steps(from: Int, scrollsAt: Int = .max) -> [KeepPlace.Step] {
        var keep = KeepPlace(), out: [KeepPlace.Step] = []
        while out.last != .stop && out.count < 1000 { out.append(keep.next(seen: out.count >= from, scrolling: out.count >= scrollsAt)) }
        return out
    }

    func testARowThatIsLateOnTheScreenIsStillPlaced() {
        for late in [0, 1, 3, 20] {
            XCTAssertEqual(steps(from: late), Array(repeating: KeepPlace.Step.scroll, count: late) + [KeepPlace.Step.place, .place, .place, .stop])
        }
    }

    func testARowThatNeverComesEndsThePasses() {
        let all = steps(from: .max)
        XCTAssertEqual(all.last, .stop)
        XCTAssertFalse(all.contains(.place))
    }

    func testTheListIsTheLearnersOnceTheyScroll() {
        XCTAssertEqual(steps(from: 5, scrollsAt: 2), [.scroll, .scroll, .stop])
        XCTAssertEqual(steps(from: 0, scrollsAt: 1), [.place, .stop])
    }
}
