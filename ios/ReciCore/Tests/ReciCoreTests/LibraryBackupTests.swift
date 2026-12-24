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
        XCTAssertEqual(try LibraryBackup.read(fixture("web-producer.recibackup")).count,3)
        XCTAssertEqual(try LibraryBackup.read(fixture("single-alias.recibackup")).count,2)
        let bytes = try fixture("sample.recibackup")
        XCTAssertEqual(try Backup.import(fixture("compatible.json"),into:legacy),1)
        let before = legacy.store.progress
        XCTAssertThrowsError(try Backup.import(bytes,into:legacy))
        XCTAssertEqual(legacy.store.progress,before)
        for name in ["cross-family","alias-collision","seed-mismatch","wide-seed-mismatch","primary","duplicate-page","future","wrong-count","bad-language","bad-count","bad-schedule","bad-selection","bad-route","comma-section","case-alias","unsafe-shipped","bad-translation"] {
            XCTAssertThrowsError(try LibraryBackup.read(fixture(name+".recibackup")),name)
        }
        let enabled = Store(dir:store.dir)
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

    func testCompressedInputBudgetPrecedesInflation() throws {
        var bytes = try fixture("sample.recibackup")
        let archive = try AnkiArchive(bytes)
        let name = "scope-0.json", entry = try XCTUnwrap(archive.entries[name])
        // Insert padding ahead of the directory so all local offsets stay valid.
        let end = bytes.count - 22
        let directory = (0..<4).reduce(0) { $0 | Int(bytes[end + 16 + $1]) << (8 * $1) }
        let padding = 70000
        bytes.insert(contentsOf:Data(repeating:0,count:padding),at:directory)
        func put(_ value: Int, _ offset: Int) {
            for i in 0..<4 { bytes[offset+i] = UInt8(truncatingIfNeeded:value >> (8*i)) }
        }
        put(directory+padding,end+padding+16)
        var offset = directory+padding
        while offset < end+padding {
            let lengths = [28,30,32].map { Int(bytes[offset+$0]) | Int(bytes[offset+$0+1]) << 8 }
            let start = offset+46
            if String(decoding:bytes[start..<start+lengths[0]],as:UTF8.self) == name {
                put(entry.size+padding,offset+20)
                break
            }
            offset = start+lengths.reduce(0,+)
        }
        let padded = try AnkiArchive(bytes)
        XCTAssertThrowsError(try padded.extract(name,limit:entry.size)) {
            XCTAssertEqual(($0 as? AnkiError)?.code,"limit")
        }
    }

    func testMembershipOnlyUpdateCannotOutgrowTheExchangeBudget() throws {
        let dir = Fixtures.tempStore().dir
        try LibraryBackup.restore(LibraryBackup.read(fixture("edge-budget.recibackup")),into:dir)
        let preview = try AnkiText.map(AnkiText.read(fixture("edge-update.tsv")))
        let db = try ImportLibrary(dir:dir), revision = try db.revision()
        XCTAssertThrowsError(try db.commit(name:"Cours",learned:"fr",translation:"en",preview:preview,family:"sample",expected:revision)) {
            XCTAssertEqual(($0 as? AnkiError)?.code,"limit")
        }
        XCTAssertEqual(try db.revision(),revision)
        XCTAssertEqual(try db.rows("SELECT section FROM memberships WHERE card='I:1' ORDER BY section"),[["S:1"],["S:2"]])
    }

    func testPublishingSeparateShippedPages() throws {
        let dir = Fixtures.tempStore().dir
        try LibraryBackup.restore(LibraryBackup.read(fixture("paged.recibackup")),into:dir)
        let projection = try JSONSerialization.jsonObject(with:LibraryBackup.projection(dir,tag:"sr")) as? [String:Any]
        let words = try XCTUnwrap(projection?["progress"] as? [String:[String:Int]])
        XCTAssertEqual(words,["first":["seen":1],"last":["seen":2]])
    }

    func testExpandedEntityTextAndResidentScopesSurviveReplacement() throws {
        let dir = Fixtures.tempStore().dir
        let db = try ImportLibrary(dir:dir)
        let preview = try AnkiText.map(AnkiText.read(fixture("expanded.tsv")))
        let word = try XCTUnwrap(preview.cards.first?.word)
        XCTAssertEqual(word.utf8.count,66000)
        try db.commit(name:"Words",learned:"srp",translation:"en",preview:preview,family:"one",expected:db.revision())
        let bytes = try LibraryBackup.export(dir)
        try db.delete("one",expected:db.revision())
        try LibraryBackup.restore(LibraryBackup.read(bytes),into:dir)
        XCTAssertEqual(try db.cards("srp").first?.word,word)
        XCTAssertEqual(try LibraryBackup.read(fixture("grouped-scopes.recibackup")).count,3)
        try LibraryBackup.restore(LibraryBackup.read(fixture("resident-scopes.recibackup")),into:dir)
        let restored = Fixtures.tempStore().dir
        try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(dir)),into:restored)
        for (n,tag) in ["sr","srp","sh","sr-Latn"].enumerated() {
            let deck = Deck(id:tag,target:tag,native:"",words:"",grammar:"")
            let data = try Data(contentsOf:restored.appendingPathComponent(deck.progressFilename))
            XCTAssertEqual(try JSONDecoder().decode([String:ReciCore.Progress].self,from:data)["shared"]?.seen,n+1)
        }
    }

    func testCompatibleExportPreservesOverdueOrder() throws {
        let store = Fixtures.tempStore()
        store.switchDeck("sr-ru")
        store.prefs.cardCount = Int(Int32.max)
        store.savePrefs()
        var card = ReciCore.Progress()
        card.showAt = 10
        store.put("early",card)
        store.put("tied",card)
        card.showAt = 50
        store.put("later",card)
        let file = try JSONSerialization.jsonObject(with:LibraryBackup.projection(store.dir,tag:"sr")) as? [String:Any]
        let rows = try XCTUnwrap(file?["progress"] as? [String:[String:Any]])
        let early = try XCTUnwrap(rows["early"]?["showAt"] as? Int)
        let later = try XCTUnwrap(rows["later"]?["showAt"] as? Int)
        XCTAssertEqual(try XCTUnwrap(rows["tied"]?["showAt"] as? Int),early)
        XCTAssertGreaterThan(early,0)
        XCTAssertLessThan(early,later)
    }

    func testOverdueOrderSpansPrivateAndShippedProgress() throws {
        let dir = Fixtures.tempStore().dir
        try LibraryBackup.restore(LibraryBackup.read(fixture("overdue-order.recibackup")),into:dir)
        try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(dir)),into:dir)
        let cards = try ImportLibrary(dir:dir).cards("fr")
        let first = try XCTUnwrap(cards.first { $0.id == "I:2" }?.progress?.showAt)
        let last = try XCTUnwrap(cards.first { $0.id == "I:1" }?.progress?.showAt)
        let deck = Deck(id:"fr",target:"fr",native:"",words:"",grammar:"")
        let data = try Data(contentsOf:dir.appendingPathComponent(deck.progressFilename))
        let rows = try JSONDecoder().decode([String:ReciCore.Progress].self,from:data)
        let middle = try XCTUnwrap(rows["middle"]?.showAt)
        XCTAssertEqual(rows["tied"]?.showAt,first)
        XCTAssertTrue(first > 0 && first < middle && middle < last)
    }

    func testPrivateRetryAndSeedExtremesSurviveFullPublication() throws {
        let dir = Fixtures.tempStore().dir
        try LibraryBackup.restore(LibraryBackup.read(fixture("coordinate-extremes.recibackup")),into:dir)
        try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(dir)),into:dir)
        let db = try ImportLibrary(dir:dir)
        let p = try XCTUnwrap(db.cards("fr").first { $0.id == "I:1" }?.progress)
        let file = try Data(contentsOf:dir.appendingPathComponent("prefs.json"))
        let settings = try XCTUnwrap(JSONSerialization.jsonObject(with:file) as? [String:Any])
        let deck = Deck(id:"fr",target:"fr",native:"",words:"",grammar:"")
        XCTAssertEqual(settings[deck.scoped("cardCount")] as? Int,p.showAt)
        XCTAssertEqual(settings[deck.scoped("shuffleSeed")] as? Int,Int.max)
        XCTAssertEqual(settings["shuffleSeed"] as? Int,Int.min)
        XCTAssertEqual(p.due,9007199254740991)
    }

    func testNextRepeatsOneCardAtThePortableClockBoundary() throws {
        let dir = Fixtures.tempStore().dir
        for (name,start) in [("max-clock",Int(Int32.max)),("max-full-clock",LibraryBackup.fullClockMax)] {
            try LibraryBackup.restore(LibraryBackup.read(fixture(name+".recibackup")),into:dir)
            let store = Store(dir:dir)
            let word = try XCTUnwrap(Fixtures.words.first { $0.key == "бити" })
            let repo = Repo(store:store,words:[word],includeImports:false)
            XCTAssertTrue(repo.setCategories(["L" + String(word.level)],order:0))
            for turn in 1...2 {
                repo.step(1)
                XCTAssertEqual(repo.current()?.key,word.key)
                XCTAssertEqual(repo.prefs.cardCount,start+turn)
                XCTAssertNil(repo.answerOf(word))
                XCTAssertTrue(repo.markShown(word))
                XCTAssertTrue(repo.answer(word,Mark.dontKnow))
                XCTAssertEqual(store.progress[word.key]?.showAt,repo.prefs.cardCount+5)
            }
            try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(dir)),into:dir)
            let reopened = Store(dir:dir)
            XCTAssertEqual(reopened.prefs.cardCount % 20,repo.prefs.cardCount % 20)
            if start == Int(Int32.max) { XCTAssertEqual(reopened.prefs.cardCount,start+2) }
            XCTAssertEqual(reopened.progress[word.key]?.showAt,reopened.prefs.cardCount+5)
        }
    }

    func testShowingAtTheExchangeBoundarySurvivesExportAndRestore() throws {
        let dir = Fixtures.tempStore().dir
        try LibraryBackup.restore(LibraryBackup.read(fixture("after-show.recibackup")),into:dir)
        XCTAssertEqual(Store(dir:dir).progress["бити"]?.seen,2147480001)
        try LibraryBackup.restore(LibraryBackup.read(fixture("counter.recibackup")),into:dir)
        let word = try XCTUnwrap(Fixtures.words.first { $0.key == "бити" })
        for start in [2147480000,Int(Int32.max)] {
            let store = Store(dir:dir)
            if start == Int(Int32.max) {
                var p = ReciCore.Progress()
                p.seen = start
                store.put(word.key,p)
            }
            XCTAssertEqual(store.progress[word.key]?.seen,start)
            let repo = Repo(store:store,words:[word])
            XCTAssertTrue(repo.markShown(word))
            try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(dir)),into:dir)
            XCTAssertEqual(Store(dir:dir).progress[word.key]?.seen,min(start+1,Int(Int32.max)))
        }
    }

    func testTheDayAWordWasLearnedSurvivesAFullBackup() throws {
        let store = Fixtures.tempStore()
        var p = ReciCore.Progress()
        p.state = Mark.known; p.phase = Repo.learned; p.ivl = 7; p.due = 1767830000000; p.learnedAt = 1767225200000
        store.put("кућа",p)
        let restored = Fixtures.tempStore().dir
        try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(store.dir)),into:restored)
        XCTAssertEqual(Store(dir:restored).progress["кућа"],p)
    }

    func testTheStarOfEachTranslationSurvivesAFullBackup() throws {
        let store = Fixtures.tempStore()
        var star = ReciCore.Progress()
        star.fav = true
        star.favs = ["ru": false, "en": true]
        store.put("кућа",star)
        let restored = Fixtures.tempStore().dir
        try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(store.dir)),into:restored)
        XCTAssertEqual(Store(dir:restored).progress["кућа"],star)
    }

    func testExportRefusesUnrestorableLocalProgress() throws {
        let store = Fixtures.tempStore()
        var p = ReciCore.Progress()
        p.seen = -1
        store.put("stale",p)
        XCTAssertThrowsError(try LibraryBackup.export(store.dir))
    }

    func testLongPrivateTagSurvivesReplacementAndRoundTrip() throws {
        let dir = Fixtures.tempStore().dir, tag = "x" + String(repeating:"-abcdefgh",count:20)
        try LibraryBackup.restore(LibraryBackup.read(fixture("long-tag.recibackup")),into:dir)
        try LibraryBackup.restore(LibraryBackup.read(LibraryBackup.export(dir)),into:dir)
        let db = try ImportLibrary(dir:dir)
        let revision = try db.revision()
        XCTAssertThrowsError(try db.rename("sample",name:String(repeating:"a",count:262145),expected:revision))
        XCTAssertEqual(try db.revision(),revision)
        XCTAssertEqual(try db.cards(tag).count,2)
        try LibraryBackup.restore(LibraryBackup.read(fixture("sample.recibackup")),into:dir)
        XCTAssertTrue(try db.cards(tag).isEmpty)
    }

    func testExchangeWithOtherBackupWriters() throws {
        guard let path = ProcessInfo.processInfo.environment["RECI_BACKUP_EXCHANGE"] else { return }
        let folder = URL(fileURLWithPath:path), dir = Fixtures.tempStore().dir
        let many = folder.appendingPathComponent("scopes.recibackup")
        if FileManager.default.fileExists(atPath:many.path) {
            XCTAssertEqual(try LibraryBackup.read(Data(contentsOf:many)).count,10000)
        }
        let android = folder.appendingPathComponent("android.recibackup")
        let input = try FileManager.default.fileExists(atPath:android.path) ? Data(contentsOf:android) : fixture("web-producer.recibackup")
        try LibraryBackup.restore(LibraryBackup.read(input),into:dir)
        let db = try ImportLibrary(dir:dir)
        let preview = try AnkiText.map(AnkiText.read(Data("pain0\tbread".utf8)))
        try db.commit(name:"Cours",learned:"fr",translation:"en",preview:preview,family:"sample",expected:db.revision())
        XCTAssertEqual(try db.cards("fr").count,2)
        XCTAssertEqual(try db.cards("fr").first { $0.id == "I:0" }?.progress?.fav,true)
        XCTAssertTrue(try db.rows("SELECT source FROM cards").allSatisfy { $0[0].hasPrefix("t:[") })
        try LibraryBackup.export(dir).write(to:folder.appendingPathComponent("iphone.recibackup"))
        let large = folder.appendingPathComponent("android-large.recibackup")
        if FileManager.default.fileExists(atPath:large.path) {
            try LibraryBackup.restore(LibraryBackup.read(Data(contentsOf:large,options:.mappedIfSafe)),into:dir)
            XCTAssertEqual(try LibraryBackup.read(LibraryBackup.export(dir)).count,3301)
        }
    }

    func testWidgetDeclinesAnUnreadableStudySnapshot() throws {
        let dir = Fixtures.tempStore().dir
        let reservation = dir.appendingPathComponent("study-reservation.db")
        if FileManager.default.fileExists(atPath:reservation.path) { try FileManager.default.removeItem(at:reservation) }
        try FileManager.default.createDirectory(at:reservation,withIntermediateDirectories:false)
        XCTAssertNil(Store(dir:dir).widgetRepo(words:Fixtures.words,cards:nil))
    }

    func testOldStoreCannotWriteAfterFirstRestoreCreatesTheLibrary() throws {
        let store = Store(dir:Fixtures.tempStore().dir)
        store.switchDeck(Decks.first)
        XCTAssertNil(store.library)
        try LibraryBackup.restore(LibraryBackup.read(fixture("sample.recibackup")),into:store.dir)
        store.put("stale",ReciCore.Progress())
        store.prefs.todayCount = 171
        store.savePrefs()
        let reopened = Store(dir:store.dir)
        XCTAssertNotEqual(reopened.prefs.todayCount,171)
        let document = try JSONSerialization.jsonObject(with:LibraryBackup.projection(store.dir,tag:"sr")) as? [String:Any]
        let progress = try XCTUnwrap(document?["progress"] as? [String:Any])
        XCTAssertNotNil(progress["stari"])
        XCTAssertNil(progress["stale"])
    }

    func testPrivateWriterFromPreviousGenerationCannotStarRestoredID() throws {
        let dir = Fixtures.tempStore().dir, image = try LibraryBackup.read(fixture("sample.recibackup"))
        try LibraryBackup.restore(image,into:dir)
        let store = Store(dir:dir)
        let repo = Repo(store:store,words:[])
        let card = try XCTUnwrap(repo.words.first { $0.key == "I:1" })
        try LibraryBackup.restore(image,into:dir)
        repo.toggleFav(card)
        XCTAssertEqual(try store.library?.cards("fr").first { $0.id == card.key }?.progress?.fav,true)
    }

    func testReopeningAfterEachPublicationBoundary() throws {
        enum Stop: Error { case interrupted }
        let bytes = try fixture("sample.recibackup"), image = try LibraryBackup.read(bytes)
        let tags = Set(Decks.all.map(\.target) + ["fr","sr"])
        defer { Decks.includePairs([]) }
        for stop in ["prepared","library","prefs","committed"] + tags.map({ "progress:"+$0 }) {
            let dir = Fixtures.tempStore().dir
            let store = Store(dir:dir)
            store.put("before",ReciCore.Progress())
            store.prefs.todayCount = 43
            store.savePrefs()
            XCTAssertThrowsError(try LibraryBackup.publish(image,into:store.dir) { if $0 == stop { throw Stop.interrupted } },stop)
            let restarted = Store(dir:dir)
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
            let deadline = Date().addingTimeInterval(30)
            while child.isRunning && Date() < deadline { Thread.sleep(forTimeInterval:0.05) }
            if child.isRunning { child.terminate(); XCTFail("writer timed out at "+stop); return }
            XCTAssertEqual(child.terminationStatus,87,stop)
            let reopened = Store(dir:store.dir)
            XCTAssertEqual(try reopened.library?.cards("fr").count,stop == "committed" ? 2 : 0,stop)
            let file = try JSONSerialization.jsonObject(with:LibraryBackup.projection(store.dir,tag:"sr")) as? [String:Any]
            let rows = file?["progress"] as? [String:Any]
            XCTAssertEqual(rows?["before"] != nil,stop != "committed",stop)
            XCTAssertEqual(rows?["stari"] != nil,stop == "committed",stop)
        }
    }
    #endif

}
