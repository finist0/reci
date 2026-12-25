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

    func testTheDaysOfEveryCase() throws {
        for c in Fixtures.json("tests/study-stats.json") as! [[String: Any]] {
            let name = c["name"] as! String
            var records: [(progress: ReciCore.Progress, article: Bool)] = []
            for w in c["words"] as! [[String: Any]] {
                let p = try JSONDecoder().decode(ReciCore.Progress.self, from: JSONSerialization.data(withJSONObject: w["p"]!))
                records.append((progress: p, article: ["compare", "note"].contains(w["pos"] as? String)))
            }
            let d = StudyDays(records, now: c["now"] as! Int, zone: try XCTUnwrap(TimeZone(identifier: c["zone"] as! String)),
                              kept: c["studyDays"] as? [Int] ?? [], from: c["studyDaysFrom"] as? Int)
            let e = try XCTUnwrap(c["days"] as? [String: Any], name)
            XCTAssertEqual(d.learned, e["learned"] as? [[Int]], "\(name): learned")
            XCTAssertEqual(d.row, e["row"] as? Int, "\(name): row")
            XCTAssertEqual(d.rowAtLeast, e["atLeast"] as? Bool, "\(name): at least")
            XCTAssertEqual(d.last, e["last"] as? Int, "\(name): last")
            XCTAssertEqual(d.weeks.first?.number, e["monday"] as? Int, "\(name): monday")
            XCTAssertEqual(d.weeks.count, 35)
            XCTAssertEqual(d.weeks.filter(\.on).map(\.number), e["on"] as? [Int], "\(name): on")
            XCTAssertEqual(d.weeksAtLeast, e["note"] as? Bool, "\(name): note")
        }
    }

    // Noon of 25 December 2026 in UTC.
    private let noon = 1_798_200_000_000
    private let day = 86_400_000

    func testADayIsKeptByAnAnswerAndStaysWhenItIsTakenBack() {
        let store = Fixtures.tempStore()
        let repo = Repo(store: store, words: Fixtures.words)
        let noon = self.noon, day = self.day
        repo.now = { noon }
        let w = repo.word("вода")!, first = repo.progressDays().today
        repo.markShown(w)
        XCTAssertNil(store.studyJournal().from, "a showing is no answer")
        repo.answer(w, Mark.known)
        repo.answer(w, Mark.dontKnow)
        repo.now = { noon + 2 * day }
        repo.answer(repo.words.first { $0.isArticle }!, Mark.known)
        // The tick of a list is no answer.
        repo.now = { noon + 3 * day }
        repo.setLearned(w, true)
        XCTAssertEqual(store.studyJournal().days, [first, first + 2])
        XCTAssertEqual(Store(dir: store.dir).studyJournal().days, [first, first + 2], "not saved")
        XCTAssertEqual(Store(dir: store.dir).studyJournal().from, first)
        XCTAssertEqual(repo.progressDays().row, 1)
        XCTAssertFalse(repo.progressDays().rowAtLeast)
    }

    func testAClockSetBackKeepsNoDayBeforeTheFirst() {
        let store = Fixtures.tempStore()
        let repo = Repo(store: store, words: Fixtures.words)
        let noon = self.noon, day = self.day
        repo.now = { noon }
        repo.answer(repo.words[0], Mark.dontKnow)
        let first = repo.progressDays().today
        repo.now = { noon - 3 * day }
        repo.answer(repo.words[1], Mark.dontKnow)
        XCTAssertEqual(store.studyJournal().days, [first])
        XCTAssertEqual(store.studyJournal().from, first)
    }

    func testAForgottenWordLeavesItsBar() {
        let repo = Repo(store: Fixtures.tempStore(), words: Fixtures.words)
        let w = repo.word("вода")!
        repo.answer(w, Mark.known, learned: true)
        XCTAssertEqual(repo.progressDays().learned.map { $0.last }, [1, 1, 1])
        // A card of its own, not another answer to the same one.
        repo.resetPosition()
        repo.answer(w, Mark.dontKnow)
        XCTAssertEqual(repo.progressDays().learned.map { $0.last }, [0, 0, 0])
    }

    // Each language has its own days, and a reset clears those of its own alone.
    func testAResetClearsTheDaysOfItsLanguage() {
        let store = Fixtures.tempStore()
        let sr = Repo(store: store, words: Fixtures.words)
        sr.answer(sr.word("вода")!, Mark.known)
        store.switchDeck("ru-sr")
        XCTAssertNil(store.studyJournal().from)
        let ru = Repo(store: store, words: Fixtures.ruWords)
        ru.answer(ru.words.first { !$0.isArticle }!, Mark.known)
        XCTAssertEqual(store.studyJournal().days.count, 1)
        ru.resetAll()
        XCTAssertNil(Store(dir: store.dir).studyJournal().from)
        XCTAssertEqual(ru.progressDays().row, 0)
        store.switchDeck("sr-ru")
        XCTAssertEqual(store.studyJournal().days.count, 1)
    }

    func testTheDaysGoWithTheBackup() throws {
        Fixtures.loadTables()
        let store = Fixtures.tempStore()
        store.setStudyJournal([20812, 20810], 20810)
        store.savePrefs()
        let one = try LibraryBackup.projection(store.dir, tag: "sr")
        let file = try XCTUnwrap(JSONSerialization.jsonObject(with: one) as? [String: Any])
        XCTAssertEqual(file["studyDays"] as? [String: [Int]], ["sr": [20810, 20812]])
        XCTAssertEqual(file["studyDaysFrom"] as? [String: Int], ["sr": 20810])
        let images = [try LibraryBackup.compatible(one, tag: "sr"), try LibraryBackup.read(LibraryBackup.export(store.dir))]
        for image in images {
            let other = Fixtures.tempStore()
            other.setStudyJournal([20000], 20000)
            other.savePrefs()
            try LibraryBackup.restore(image, into: other.dir)
            other.reload()
            XCTAssertEqual(other.studyJournal().days, [20810, 20812])
            XCTAssertEqual(other.studyJournal().from, 20810)
        }
        // A file of an earlier version clears them.
        var old = file
        old["studyDays"] = nil
        old["studyDaysFrom"] = nil
        let earlier = try JSONSerialization.data(withJSONObject: old)
        try LibraryBackup.restore(LibraryBackup.compatible(earlier, tag: "sr"), into: store.dir)
        store.reload()
        XCTAssertNil(store.studyJournal().from)
        func refused(_ days: Any?, _ from: Any?, line: UInt = #line) throws {
            var wrong = file
            wrong["studyDays"] = days
            wrong["studyDaysFrom"] = from
            let bytes = try JSONSerialization.data(withJSONObject: wrong)
            XCTAssertThrowsError(try LibraryBackup.compatible(bytes, tag: "sr"), line: line)
        }
        let days = ["sr": [20810]], from = ["sr": 20810]
        try refused(["sr": [20812, 20810]], from)
        try refused(["sr": [20810, 20810]], from)
        try refused(["sr": [20809]], from)
        try refused(["sr": [Int]()], from)
        try refused(["sr": ["20810"]], from)
        try refused(["sr": [20810.5]], from)
        try refused(days, ["sr": -1])
        try refused(days, ["ru": 20810])
        try refused(days, nil)
        try refused(nil, from)
        try refused(["sr": [20810], "ru": [20810]], ["sr": 20810, "ru": 20810])
        try refused([20810], 20810)
        try refused([String: Int](), [String: Int]())
    }
}
