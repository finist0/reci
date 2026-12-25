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

    private func records(_ c: [String: Any]) throws -> [(progress: ReciCore.Progress, article: Bool)] {
        var out: [(progress: ReciCore.Progress, article: Bool)] = []
        for w in c["words"] as! [[String: Any]] {
            let p = try JSONDecoder().decode(ReciCore.Progress.self, from: JSONSerialization.data(withJSONObject: w["p"]!))
            out.append((progress: p, article: ["compare", "note"].contains(w["pos"] as? String)))
        }
        return out
    }

    private func journal(_ value: Any?) -> StudyJournal? {
        guard let o = value as? [String: Any], let days = o["studyDays"] as? [Int], let from = o["studyDaysFrom"] as? Int else { return nil }
        return StudyJournal(days: days, from: from)
    }

    func testTheDaysOfEveryCase() throws {
        for c in Fixtures.json("tests/study-stats.json") as! [[String: Any]] {
            let name = c["name"] as! String
            let records = try self.records(c)
            let d = StudyDays(records, now: c["now"] as! Int, zone: try XCTUnwrap(TimeZone(identifier: c["zone"] as! String)),
                              journal: journal(c))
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

    private var journalCases: [String: [[String: Any]]] { Fixtures.json("tests/study-journal.json") as! [String: [[String: Any]]] }

    func testTheJournalOfEveryCase() throws {
        for c in journalCases["writing"]! {
            let name = c["name"] as! String
            let day = StudyDays.numbering(try XCTUnwrap(TimeZone(identifier: c["zone"] as! String), name))
            let records = try self.records(c)
            let others = try (c["others"] as? [[String: Any]])?.map {
                try JSONDecoder().decode(ReciCore.Progress.self, from: JSONSerialization.data(withJSONObject: $0))
            }
            var kept = journal(c["before"])
            for ms in c["answers"] as! [Int] {
                let begun = others.map { ($0 + records.map(\.progress)).contains { StudyDays.begun($0, on: day(ms), day) } } ?? true
                kept = StudyJournal.answered(kept, on: day(ms)) { (StudyDays.told(records, day), begun) }
            }
            XCTAssertEqual(kept, journal(c["after"]), name)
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
        XCTAssertNil(store.studyJournal(), "a showing is no answer")
        repo.answer(w, Mark.known)
        repo.answer(w, Mark.dontKnow)
        repo.now = { noon + 2 * day }
        repo.answer(repo.words.first { $0.isArticle }!, Mark.known)
        // The tick of a list is no answer.
        repo.now = { noon + 3 * day }
        repo.setLearned(w, true)
        // Nothing was shown before the day of the first answer: the journal is whole.
        XCTAssertEqual(store.studyJournal(), StudyJournal(days: [first, first + 2], from: 0))
        XCTAssertEqual(Store(dir: store.dir).studyJournal(), store.studyJournal(), "not saved")
        XCTAssertEqual(repo.progressDays().row, 1)
        XCTAssertFalse(repo.progressDays().rowAtLeast)
    }

    func testAnotherLanguageTellsOfStudyOnlyWhenItsCardsWereMoreThanLookedAt() {
        let store = Fixtures.tempStore(), noon = self.noon
        func answered(_ deck: String, _ words: [Word], _ answer: Bool) {
            store.switchDeck(deck)
            let repo = Repo(store: store, words: words)
            repo.now = { noon }
            let w = repo.words.first { !$0.isArticle }!
            repo.markShown(w)
            if answer { repo.answer(w, Mark.dontKnow) }
        }
        answered("ru-sr", Fixtures.ruWords, false)
        answered("sr-ru", Fixtures.words, true)
        let day = store.studyJournal()!.days[0]
        XCTAssertEqual(store.studyJournal(), StudyJournal(days: [day], from: 0))
        answered("ru-sr", Fixtures.ruWords, true)
        XCTAssertEqual(store.studyJournal(), StudyJournal(days: [day], from: day))
    }

    func testTheFirstAnswerKeepsTheDaysOfTheRecords() {
        let store = Fixtures.tempStore()
        let repo = Repo(store: store, words: Fixtures.words)
        let noon = self.noon, day = self.day
        let w = repo.word("вода")!
        repo.now = { noon - day }
        repo.markShown(w)
        XCTAssertTrue(repo.progressDays().rowAtLeast)
        repo.now = { noon }
        repo.answer(w, Mark.known, learned: true)
        let d = repo.progressDays()
        XCTAssertEqual(store.studyJournal(), StudyJournal(days: [d.today - 1, d.today], from: d.today))
        XCTAssertEqual(d.row, 2)
        XCTAssertTrue(d.rowAtLeast)
        XCTAssertTrue(d.weeksAtLeast)
    }

    func testAClockSetBackDropsTheLaterDays() {
        let store = Fixtures.tempStore()
        let repo = Repo(store: store, words: Fixtures.words)
        let noon = self.noon, day = self.day
        repo.now = { noon }
        let first = repo.progressDays().today
        store.setStudyJournal(StudyJournal(days: [first - 5, first], from: first))
        store.savePrefs()
        repo.now = { noon - 3 * day }
        XCTAssertEqual(repo.progressDays().last, first - 5, "a day after today is shown")
        repo.answer(repo.words[1], Mark.dontKnow)
        XCTAssertEqual(store.studyJournal(), StudyJournal(days: [first - 5, first - 3], from: first - 3))
    }

    func testAJournalOfAWrongShapeIsNone() throws {
        let store = Fixtures.tempStore()
        Repo(store: store, words: Fixtures.words).answer(Fixtures.words[0], Mark.dontKnow)
        let file = store.dir.appendingPathComponent("prefs.json")
        let saved = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: file)) as? [String: Any])
        for c in journalCases["backups"]! where c["valid"] as? Bool == false {
            let name = c["name"] as! String, pair = c["file"] as! [String: Any]
            // The saved state has every language.
            if name == "two languages" { continue }
            var wrong = saved
            wrong["studyDays"] = pair["studyDays"]
            wrong["studyDaysFrom"] = pair["studyDaysFrom"]
            try JSONSerialization.data(withJSONObject: wrong).write(to: file)
            let other = Store(dir: store.dir)
            XCTAssertNil(other.studyJournal(), name)
            let repo = Repo(store: other, words: Fixtures.words)
            repo.answer(repo.words[1], Mark.dontKnow)
            XCTAssertEqual(other.studyJournal()?.days.last, repo.progressDays().today, name)
        }
    }

    // The app read the file before the widget wrote its first day.
    func testAResetClearsADayAWidgetKept() {
        let store = Fixtures.tempStore()
        let app = Repo(store: store, words: Fixtures.words)
        app.answer(app.words[0], Mark.dontKnow)
        app.resetAll()
        let widget = Repo(store: Store(dir: store.dir), words: Fixtures.words)
        widget.answer(widget.words[1], Mark.dontKnow)
        XCTAssertNotNil(Store(dir: store.dir).studyJournal())
        XCTAssertNil(store.studyJournal())
        app.resetAll()
        XCTAssertNil(Store(dir: store.dir).studyJournal())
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
        XCTAssertNil(store.studyJournal())
        let ru = Repo(store: store, words: Fixtures.ruWords)
        ru.answer(ru.words.first { !$0.isArticle }!, Mark.known)
        XCTAssertEqual(store.studyJournal()?.days.count, 1)
        ru.resetAll()
        XCTAssertNil(Store(dir: store.dir).studyJournal())
        XCTAssertEqual(ru.progressDays().row, 0)
        store.switchDeck("sr-ru")
        XCTAssertEqual(store.studyJournal()?.days.count, 1)
    }

    func testTheDaysGoWithTheBackup() throws {
        Fixtures.loadTables()
        let store = Fixtures.tempStore()
        let journal = StudyJournal(days: [20810, 20812], from: 20812)
        store.setStudyJournal(journal)
        store.savePrefs()
        let one = try LibraryBackup.projection(store.dir, tag: "sr")
        let file = try XCTUnwrap(JSONSerialization.jsonObject(with: one) as? [String: Any])
        XCTAssertEqual(file["studyDays"] as? [String: [Int]], ["sr": [20810, 20812]])
        XCTAssertEqual(file["studyDaysFrom"] as? [String: Int], ["sr": 20812])
        let images = [try LibraryBackup.compatible(one, tag: "sr"), try LibraryBackup.read(LibraryBackup.export(store.dir))]
        for image in images {
            let other = Fixtures.tempStore()
            other.setStudyJournal(StudyJournal(days: [20000], from: 0))
            other.savePrefs()
            try LibraryBackup.restore(image, into: other.dir)
            other.reload()
            XCTAssertEqual(other.studyJournal(), journal)
        }
        // A file of an earlier version clears them.
        var old = file
        old["studyDays"] = nil
        old["studyDaysFrom"] = nil
        let earlier = try JSONSerialization.data(withJSONObject: old)
        try LibraryBackup.restore(LibraryBackup.compatible(earlier, tag: "sr"), into: store.dir)
        store.reload()
        XCTAssertNil(store.studyJournal())
        for c in journalCases["backups"]! {
            let name = c["name"] as! String
            let bytes = try JSONSerialization.data(withJSONObject: old.merging(c["file"] as! [String: Any]) { $1 })
            if c["valid"] as! Bool {
                XCTAssertNoThrow(try LibraryBackup.compatible(bytes, tag: "sr"), name)
            } else {
                XCTAssertThrowsError(try LibraryBackup.compatible(bytes, tag: "sr"), name)
            }
        }
    }
}
