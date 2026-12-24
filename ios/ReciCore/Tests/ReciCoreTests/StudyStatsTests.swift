import Foundation
import XCTest
@testable import ReciCore

// Runs tests/study-stats.json, the numbers of «Мой прогресс», against StudyStats.swift;
// StudyStatsTest.kt and web/tests/study-stats.test.mjs run the same cases.
final class StudyStatsTests: XCTestCase {
    func testEveryCase() throws {
        for c in Fixtures.json("tests/study-stats.json") as! [[String: Any]] {
            let name = c["name"] as! String
            let words = try (c["words"] as! [[String: Any]]).filter { !["compare", "note"].contains($0["pos"] as? String) }.map { w in
                StudyStats.Item(key: w["key"] as! String,
                                progress: try JSONDecoder().decode(ReciCore.Progress.self, from: JSONSerialization.data(withJSONObject: w["p"]!)),
                                chosen: w["chosen"] as? Bool ?? true)
            }
            let s = StudyStats(words, now: c["now"] as! Int, zone: try XCTUnwrap(TimeZone(identifier: c["zone"] as! String)),
                               reviewKnown: c["reviewKnown"] as! Bool)
            let e = c["expect"] as! [String: Any]
            let got = ["known": s.known, "strong": s.strong, "working": s.working, "fresh": s.fresh, "unknown": s.unknown,
                       "recent": s.recent, "earlier": s.earlier, "undated": s.undated, "weekday": s.weekday]
            for (k, n) in got { XCTAssertEqual(n, e[k] as? Int, "\(name): \(k)") }
            XCTAssertEqual(s.hard.map(\.key), e["hard"] as? [String], "\(name): hard")
            let r = e["reviews"] as? [String: Any]
            XCTAssertEqual(s.reviews == nil, r == nil, "\(name): reviews")
            XCTAssertEqual(s.reviews?.now, r?["now"] as? Int, "\(name): waiting")
            XCTAssertEqual(s.reviews?.days, r?["days"] as? [Int], "\(name): days")
            XCTAssertEqual(s.reviews?.month, r?["month"] as? Int, "\(name): month")
        }
    }

    func testTheWordsOfAnotherLanguageAreNotCounted() {
        let store = Fixtures.tempStore()
        let repo = Repo(store: store, words: Fixtures.words)
        repo.setLearned(repo.word("вода")!, true)
        XCTAssertEqual(repo.progressStats().known, 1)
        store.switchDeck("ru-sr")
        XCTAssertEqual(Repo(store: store, words: Fixtures.ruWords).progressStats().known, 0)
    }
}
