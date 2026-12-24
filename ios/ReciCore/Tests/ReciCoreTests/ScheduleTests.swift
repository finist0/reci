import Foundation
import XCTest
@testable import ReciCore

// Runs tests/schedule.json, the review schedule as a table of transitions, against
// Schedule.swift, as ScheduleTest.kt does for Android and web/tests/schedule.test.mjs for the web.
final class ScheduleTests: XCTestCase {
    private func progress(_ o: [String: Int]) -> ReciCore.Progress {
        var p = ReciCore.Progress()
        for (k, v) in o {
            switch k {
            case "step": p.step = v
            case "due": p.due = v
            case "ivl": p.ivl = v
            case "ease": p.ease = v
            case "lapses": p.lapses = v
            case "learnedAt": p.learnedAt = v
            default: XCTFail("unknown field \(k)")
            }
        }
        return p
    }

    private func field(_ p: ReciCore.Progress, _ k: String) -> Int? {
        switch k {
        case "step": return p.step
        case "due": return p.due
        case "ivl": return p.ivl
        case "ease": return p.ease
        case "lapses": return p.lapses
        case "learnedAt": return p.learnedAt
        default: return nil
        }
    }

    func testEveryRow() {
        let rows = Fixtures.json("tests/schedule.json") as! [[String: Any]]
        var events = Set<String>()
        for r in rows {
            let name = "\(r["event"]!): \(r["name"]!)"
            let before = progress(r["before"] as! [String: Int])
            let now = r["now"] as! Int
            let after: ReciCore.Progress
            switch r["event"] as! String {
            case "miss": after = Schedule.missed(before)
            case "learn": after = Schedule.learned(before, now: now, long: false)
            case "long": after = Schedule.learned(before, now: now, long: true)
            case "pass": after = Schedule.passed(before, now: now)
            case "fail": after = Schedule.failed(before)
            case let e: XCTFail("unknown event \(e)"); continue
            }
            events.insert(r["event"] as! String)
            for (k, v) in r["after"] as! [String: Int] {
                XCTAssertNotNil(field(after, k), "\(name): unknown field \(k)")
                XCTAssertEqual(field(after, k), v, "\(name): \(k)")
            }
        }
        XCTAssertEqual(events, ["miss", "learn", "long", "pass", "fail"])
    }
}
