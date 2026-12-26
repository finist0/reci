import XCTest
@testable import ReciCore

// The ways of answering: the cases of tests/answer-ways.json, which the web and Android run too, and
// how the choice of an older version or of a file gets here.
final class AnswerWaysTests: XCTestCase {
    private typealias A = AnswerWays
    private let fx = Fixtures.json("tests/answer-ways.json") as! [String: Any]
    private let old = ["typeAnswer", "letterTiles", "letterSnake"]

    override func tearDown() {
        Decks.includePairs([])
        super.tearDown()
    }

    private func names(_ ways: [A.Way]) -> [String] { ways.map(\.rawValue) }

    func testTheWaysAndTheSettingOfANewUserAreTheSharedOnes() {
        XCTAssertEqual(names(A.Way.allCases), fx["ways"] as! [String])
        XCTAssertEqual(Prefs().answerWays, fx["default"] as! String)
    }

    func testASettingTurnsItsWaysOnAndAlwaysOneAtLeast() {
        for c in fx["chosen"] as! [[Any]] { XCTAssertEqual(names(A.chosen(c[0] as? String)), c[1] as! [String], "\(c)") }
        for c in fx["tapped"] as! [[String]] { XCTAssertEqual(A.tapped(c[0], A.Way(rawValue: c[1])!), c[2], "\(c)") }
    }

    // The state goes through its text before each step, as it does over a restart of the app.
    func testTheTurnsAreTheSharedOnes() throws {
        for list in fx["turns"] as! [[String: Any]] {
            var state = A.Turns()
            for (i, step) in (list["steps"] as! [[String: Any]]).enumerated() {
                let what = "\(list["name"]!), step \(i + 1)", fits = step["fits"] as! [String]
                let read = try JSONDecoder().decode(A.Turns.self, from: JSONEncoder().encode(state))
                let (next, way) = A.turn(read, step["id"] as! String, step["ways"] as? String) { fits.contains($0.rawValue) }
                XCTAssertEqual(way.rawValue, step["way"] as! String, what)
                XCTAssertEqual(names(next.used), step["used"] as! [String], what)
                state = next
            }
        }
    }

    // A directory with the settings of an older version.
    private func store(_ settings: [String: Any], app: Bool = true) throws -> Store {
        let dir = Fixtures.tempStore().dir
        try JSONSerialization.data(withJSONObject: settings).write(to: dir.appendingPathComponent("prefs.json"))
        return Store(dir: dir, migrateSettings: app)
    }

    private func saved(_ store: Store) throws -> [String: Any] {
        try JSONSerialization.jsonObject(with: Data(contentsOf: store.dir.appendingPathComponent("prefs.json"))) as! [String: Any]
    }

    func testAnUpdateKeepsTheWayChosenBeforeAndWritesItAtOnce() throws {
        for c in fx["upgraded"] as! [[Any]] {
            let was = c[0] as! [String: Any], way = c[1] as! String
            let kept = try store(was.merging(["deck": "sr-ru", "learnedTag": "sr", "translationTag": "ru", "uiLang": "ru"]) { $1 })
            XCTAssertEqual(kept.prefs.answerWays, way, "\(was)")
            XCTAssertEqual(try saved(kept)["answerWays"] as? String, way, "\(was)")
            XCTAssertTrue(try saved(kept).keys.allSatisfy { !old.contains($0) }, "\(was)")
            XCTAssertEqual(Store(dir: kept.dir).prefs.answerWays, way, "\(was)")
        }
    }

    // The widgets are updated with the app, and an answer on the lock screen may come first.
    func testAnAnswerOfAWidgetBeforeTheAppIsOpenedKeepsTheWayToo() throws {
        let widget = try store(["deck": "sr-ru", "learnedTag": "sr", "translationTag": "ru", "uiLang": "ru", "letterSnake": true], app: false)
        XCTAssertEqual(try saved(widget)["letterSnake"] as? Bool, true, "a widget only reads")
        widget.prefs.cardCount = 5
        widget.savePrefs()
        let app = Store(dir: widget.dir)
        XCTAssertEqual(app.prefs.answerWays, "snake")
        XCTAssertEqual(app.prefs.cardCount, 5)
    }

    func testANewChoiceWinsOverTheSettingsOfAnOlderVersion() throws {
        XCTAssertEqual(try store(["uiLang": "ru", "typeAnswer": true, "answerWays": "buttons,tiles"]).prefs.answerWays, "buttons,tiles")
    }

    private func file(_ prefs: [String: Any]) throws -> Data {
        try JSONSerialization.data(withJSONObject: ["app": "reci", "format": 1, "prefs": prefs, "progress": [String: Any]()] as [String: Any])
    }

    func testAFileBringsItsWaysAndOneOf225ItsWay() throws {
        let repo = Repo(store: Fixtures.tempStore(), words: [])
        repo.prefs.answerWays = "tiles,typing"
        let exported = try Backup.export(repo)
        repo.prefs.answerWays = "buttons"
        try Backup.import(exported, into: repo)
        XCTAssertEqual(repo.prefs.answerWays, "tiles,typing")
        try Backup.import(file(["typeAnswer": false, "letterTiles": false, "letterSnake": true]), into: repo)
        XCTAssertEqual(repo.prefs.answerWays, "snake")
    }

    func testAFullRestoreBringsThemToo() throws {
        let store = Fixtures.tempStore()
        let files: [([String: Any], String)] = [(["answerWays": "buttons,snake"], "buttons,snake"), (["typeAnswer": false, "letterTiles": true], "tiles")]
        for (prefs, ways) in files {
            try LibraryBackup.restore(LibraryBackup.compatible(file(prefs), tag: "sr"), into: store.dir)
            store.reload()
            XCTAssertEqual(store.prefs.answerWays, ways)
            XCTAssertTrue(try saved(store).keys.allSatisfy { !old.contains($0) })
        }
        XCTAssertThrowsError(try LibraryBackup.compatible(file(["answerWays": 3]), tag: "sr"))
    }
}
