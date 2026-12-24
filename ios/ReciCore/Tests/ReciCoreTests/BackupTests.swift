import Foundation
import XCTest
@testable import ReciCore

// Loads tests/progress-sample.json, the file the Android and web tests load too, so a progress
// file saved by any version opens in the others.
final class BackupTests: XCTestCase {
    private let sample = try! Data(contentsOf: Fixtures.root.appendingPathComponent("tests/progress-sample.json"))
    private var json: [String: Any] { try! JSONSerialization.jsonObject(with: sample) as! [String: Any] }
    // Settings of one device or one session, which the Android app does not carry over either.
    private let local: Set<String> = ["currentKey", "todayDate", "todayCount", "shuffleSeed"]
    // The settings of the hints of 2.8, which are no more.
    private let gone: Set<String> = ["hintDone", "newKnownCount", "favHints", "favHintAt"]

    private func repo() -> Repo { Repo(store: Fixtures.tempStore(), words: Fixtures.words) }

    func testLoadsEveryWordAndSetting() throws {
        let r = repo()
        let n = try Backup.import(sample, into: r)
        let progress = json["progress"] as! [String: [String: Any]]
        XCTAssertEqual(n, progress.count)
        for (key, p) in progress {
            let got = r.store.progress[key]
            XCTAssertEqual(got?.state, p["state"] as? Int, key)
            XCTAssertEqual(got?.fav, p["fav"] as? Bool, key)
            XCTAssertEqual(got?.last, p["last"] as? Int, key)
            XCTAssertEqual(got?.showAt, p["showAt"] as? Int, key)
        }
        XCTAssertTrue(r.prefs.latinFirst)
        XCTAssertEqual(r.prefs.theme, 5)
        XCTAssertEqual(r.prefs.categories.sorted(), ["L2", "T:food", "X:note"])
        XCTAssertNil(r.prefs.currentKey)
        XCTAssertFalse(r.prefs.searchKeys)
        XCTAssertTrue(r.prefs.searchByMeaning)
    }

    func testSavedFileHasTheSameFields() throws {
        let r = repo()
        try Backup.import(sample, into: r)
        let out = try JSONSerialization.jsonObject(with: Backup.export(r)) as! [String: Any]
        XCTAssertEqual(out["app"] as? String, "reci")
        XCTAssertEqual(out["format"] as? Int, json["format"] as? Int)
        XCTAssertEqual(NSDictionary(dictionary: out["progress"] as! [String: Any]), NSDictionary(dictionary: json["progress"] as! [String: Any]))
        let saved = out["prefs"] as! [String: Any]
        for (k, v) in json["prefs"] as! [String: Any] where !local.contains(k) {
            if gone.contains(k) {
                XCTAssertNil(saved[k], k)
            } else if k == "categories" {
                XCTAssertEqual(Set(saved[k] as! [String]), Set(v as! [String]), k)
            } else {
                XCTAssertEqual(saved[k] as? NSObject, v as? NSObject, k)
            }
        }
    }

    // A file of 2.8 has the settings of its hints: it loads all the same, and they do not come
    // back, neither in the settings kept on the phone nor in a file saved from them.
    func testAFileWithTheHintSettingsOf28StillLoads() throws {
        let prefs = json["prefs"] as! [String: Any]
        XCTAssertNotNil(prefs["hintDone"])
        XCTAssertNotNil(prefs["newKnownCount"])
        let r = repo()
        XCTAssertEqual(try Backup.import(sample, into: r), (json["progress"] as! [String: Any]).count)
        let kept = try JSONSerialization.jsonObject(with: JSONEncoder().encode(r.prefs)) as! [String: Any]
        let saved = (try JSONSerialization.jsonObject(with: Backup.export(r)) as! [String: Any])["prefs"] as! [String: Any]
        for k in gone {
            XCTAssertNil(kept[k], k)
            XCTAssertNil(saved[k], k)
        }
    }

    // Schedules no step could give, so a field lost on the way does not come back derived from step.
    func testKeepsTheScheduleOfEachWord() throws {
        let file = try Data(contentsOf: Fixtures.root.appendingPathComponent("tests/progress-schedule.json"))
        let want = (try JSONSerialization.jsonObject(with: file) as! [String: Any])["progress"] as! [String: Any]
        let r = repo()
        try Backup.import(file, into: r)
        let p = r.store.progress["бити"]
        XCTAssertEqual([p?.ivl, p?.ease, p?.lapses, p?.step, p?.due, p?.learnedAt], [13, 190, 2, 3, 1768348800000, 1766000000000])
        // The records of the versions before come back as they were: no field added, no due moved.
        let saved = try JSONSerialization.jsonObject(with: Backup.export(r)) as! [String: Any]
        XCTAssertEqual(NSDictionary(dictionary: saved["progress"] as! [String: Any]), NSDictionary(dictionary: want))
        let again = Repo(store: Store(dir: r.store.dir), words: Fixtures.words)
        XCTAssertEqual(again.store.progress, r.store.progress)
    }

    func testABrokenScheduleFieldCountsAsZero() throws {
        let file = try Data(contentsOf: Fixtures.root.appendingPathComponent("tests/progress-schedule-broken.json"))
        let obj = try JSONSerialization.jsonObject(with: file) as! [String: Any]
        let r = repo()
        XCTAssertEqual(try Backup.import(file, into: r), (obj["progress"] as! [String: Any]).count)
        for (key, w) in obj["expected"] as! [String: [String: Int]] {
            let p = r.store.progress[key]
            XCTAssertEqual([p?.ivl, p?.ease, p?.lapses, p?.learnedAt], [w["ivl"], w["ease"], w["lapses"], w["learnedAt"]], key)
            XCTAssertEqual(p?.due, ((obj["progress"] as! [String: Any])[key] as! [String: Any])["due"] as? Int, key)
        }
    }

    func testRefusesAnotherKindOfFile() throws {
        let r = repo()
        try Backup.import(sample, into: r)
        XCTAssertThrowsError(try Backup.import(Data(#"{"hello": 1}"#.utf8), into: r))
        XCTAssertThrowsError(try Backup.import(Data("not json".utf8), into: r))
        XCTAssertEqual(r.store.progress.count, (json["progress"] as! [String: Any]).count)
    }

    func testSettingsAndProgressSurviveARestart() throws {
        let r = repo()
        r.step(1)
        let w = r.current()!
        r.answer(w, Mark.known, learned: true)
        let again = Repo(store: Store(dir: r.store.dir), words: Fixtures.words)
        XCTAssertEqual(again.progress(w).phase, Repo.learned)
        XCTAssertEqual(again.prefs.currentKey, w.key)
    }
}
