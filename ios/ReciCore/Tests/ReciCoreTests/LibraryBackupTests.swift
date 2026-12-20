import Foundation
#if os(Linux)
import Glibc
#endif
import XCTest
@testable import ReciCore

final class LibraryBackupTests: XCTestCase {
    private var originalDecks: [Deck] = []
    private var originalLanguage = ""
    override func setUp() {
        super.setUp()
        originalDecks = Decks.all
        originalLanguage = Decks.systemLanguage
        Fixtures.loadTables()
    }
    override func tearDown() {
        Decks.includePairs([])
        Decks.all = originalDecks
        Decks.systemLanguage = originalLanguage
        super.tearDown()
    }
    private func fixture(_ name: String) throws -> Data {
        try Data(contentsOf:Fixtures.root.appendingPathComponent("tests/library-backup/"+name))
    }

    func testPortableLibraryAndCompatibleProjection() throws {
        let store = Fixtures.tempStore(), legacy = Repo(store:Fixtures.tempStore(),words:[])
        let bytes = try fixture("sample.recibackup")
        XCTAssertEqual(try Backup.import(fixture("compatible.json"),into:legacy),1)
        let before = legacy.store.progress
        XCTAssertThrowsError(try Backup.import(bytes,into:legacy))
        XCTAssertEqual(legacy.store.progress,before)
        for name in ["cross-family","future","wrong-count"] {
            XCTAssertThrowsError(try LibraryBackup.read(fixture(name+".recibackup")),name)
        }
        let enabled = Store(dir:store.dir,importsEnabled:true)
        defer { Decks.includePairs([]) }
        enabled.prefs.lockMode = 2
        enabled.savePrefs()
        try LibraryBackup.restore(LibraryBackup.read(bytes),into:enabled.dir)
        enabled.reload()
        let db = try XCTUnwrap(enabled.library)
        XCTAssertEqual(try db.rows("SELECT count(*) FROM memberships"),[["3"]])
        XCTAssertEqual(try db.cards("fr").filter { $0.progress?.fav == true }.count,2)
        XCTAssertEqual(enabled.deck.pair,LanguagePair(learned:"fr",translation:"en"))
        XCTAssertEqual(enabled.prefs.lockMode,2)
        try db.rows("INSERT OR REPLACE INTO selections VALUES(?,?,?)",["sr","ru","[\"S:removed\"]"])
        try db.rows("INSERT OR REPLACE INTO selections VALUES(?,?,?)",["ru","sr","[]"])
        let saved = try LibraryBackup.read(LibraryBackup.export(enabled.dir))
        XCTAssertEqual(saved.count,2)
        try db.rows("CREATE TABLE IF NOT EXISTS publications(job TEXT PRIMARY KEY)")
        try db.rows("INSERT INTO publications VALUES('local-receipt')")
        try db.delete("sample",expected:db.revision())
        for _ in 0..<2 { try LibraryBackup.restore(saved,into:enabled.dir) }
        XCTAssertEqual(try db.rows("SELECT job FROM publications"),[["local-receipt"]])
        XCTAssertNil(try db.selection("sr","ru"))
        XCTAssertEqual(try db.selection("ru","sr"),[])
        XCTAssertEqual(try db.cards("fr").filter { $0.progress?.fav == true }.count,2)
        XCTAssertEqual(try db.rows("SELECT count(*) FROM memberships"),[["3"]])
        let compatible = try LibraryBackup.projection(enabled.dir,tag:"sr")
        XCTAssertEqual(try Backup.import(compatible,into:legacy),1)
        try LibraryBackup.restore(LibraryBackup.compatible(fixture("compatible.json"),tag:"ru"),into:enabled.dir)
        XCTAssertEqual(try db.cards("fr").count,2)
        XCTAssertEqual(try db.selection("fr","ru"),["S:3"])
        try db.correct("second",learned:"sr",translation:"ru",expected:db.revision())
        let old = try Data(contentsOf:Fixtures.root.appendingPathComponent("tests/progress-sample.json"))
        try LibraryBackup.restore(LibraryBackup.compatible(old,tag:"sr"),into:enabled.dir)
        let card = try XCTUnwrap(db.cards("sr").first { $0.id == "I:2" })
        XCTAssertEqual(card.progress?.showAt,124)
        XCTAssertEqual(card.progress?.fav,true)
    }

    func testOldStoreCannotWriteAfterFirstRestoreCreatesTheLibrary() throws {
        let store = Store(dir:Fixtures.tempStore().dir,importsEnabled:true)
        store.switchDeck(Decks.first)
        XCTAssertNil(store.library)
        try LibraryBackup.restore(LibraryBackup.read(fixture("sample.recibackup")),into:store.dir)
        store.put("stale",ReciCore.Progress())
        store.prefs.todayCount = 171
        store.savePrefs()
        let reopened = Store(dir:store.dir,importsEnabled:true)
        XCTAssertNotEqual(reopened.prefs.todayCount,171)
        let document = try JSONSerialization.jsonObject(with:LibraryBackup.projection(store.dir,tag:"sr")) as? [String:Any]
        let progress = try XCTUnwrap(document?["progress"] as? [String:Any])
        XCTAssertNotNil(progress["stari"])
        XCTAssertNil(progress["stale"])
    }

    func testReopeningAfterEachPublicationBoundary() throws {
        enum Stop: Error { case interrupted }
        let bytes = try fixture("sample.recibackup"), image = try LibraryBackup.read(bytes)
        let tags = Set(Decks.all.map(\.target) + ["fr","sr"])
        defer { Decks.includePairs([]) }
        for stop in ["prepared","library","prefs","committed"] + tags.map({ "progress:"+$0 }) {
            let dir = Fixtures.tempStore().dir
            let store = Store(dir:dir,importsEnabled:true)
            store.put("before",ReciCore.Progress())
            store.prefs.todayCount = 43
            store.savePrefs()
            XCTAssertThrowsError(try LibraryBackup.publish(image,into:store.dir) { if $0 == stop { throw Stop.interrupted } },stop)
            let restarted = Store(dir:dir,importsEnabled:true)
            XCTAssertEqual(restarted.progress["before"] == nil,stop == "committed",stop)
            let scoped = try JSONSerialization.jsonObject(with:LibraryBackup.projection(dir,tag:"sr")) as? [String:Any]
            let shipped = scoped?["progress"] as? [String:Any]
            XCTAssertEqual(shipped?["stari"] != nil,stop == "committed",stop)
            XCTAssertEqual(restarted.deck.target == "fr",stop == "committed",stop)
            XCTAssertEqual(try restarted.library?.cards("fr").count,stop == "committed" ? 2 : 0,stop)
            XCTAssertEqual(restarted.prefs.todayCount,43,stop)
            restarted.reload()
            XCTAssertEqual(try restarted.library?.revision(),stop == "committed" ? 1 : 0,stop)
        }
    }

    #if os(Linux)
    // Run the XCTest executable itself so the child inherits no SQLite handles.
    // _exit bypasses catch, defer and SQLite's normal connection shutdown.
    func testInterruptedChildWriter() throws {
        let env = ProcessInfo.processInfo.environment
        guard let path = env["RECI_BACKUP_CHILD_DIR"], let stop = env["RECI_BACKUP_CHILD_STOP"] else { return }
        try LibraryBackup.publish(LibraryBackup.read(fixture("sample.recibackup")),into:URL(fileURLWithPath:path)) {
            if $0 == stop { _exit(87) }
        }
        XCTFail("unreached interruption at "+stop)
    }

    func testSQLiteRecoveryAfterProcessExit() throws {
        let tags = Set(Decks.all.map(\.target) + ["fr","sr"])
        for stop in ["prepared","library","prefs","committed"] + tags.map({ "progress:"+$0 }) {
            let store = Fixtures.tempStore()
            store.put("before",ReciCore.Progress())
            let child = Process()
            child.executableURL = URL(fileURLWithPath:CommandLine.arguments[0])
            child.arguments = ["ReciCoreTests.LibraryBackupTests/testInterruptedChildWriter"]
            var env = ProcessInfo.processInfo.environment
            env["RECI_BACKUP_CHILD_DIR"] = store.dir.path
            env["RECI_BACKUP_CHILD_STOP"] = stop
            child.environment = env
            try child.run()
            child.waitUntilExit()
            XCTAssertEqual(child.terminationStatus,87,stop)
            let reopened = Store(dir:store.dir,importsEnabled:true)
            XCTAssertEqual(try reopened.library?.cards("fr").count,stop == "committed" ? 2 : 0,stop)
            let file = try JSONSerialization.jsonObject(with:LibraryBackup.projection(store.dir,tag:"sr")) as? [String:Any]
            let rows = file?["progress"] as? [String:Any]
            XCTAssertEqual(rows?["before"] != nil,stop != "committed",stop)
            XCTAssertEqual(rows?["stari"] != nil,stop == "committed",stop)
        }
    }
    #endif

}
