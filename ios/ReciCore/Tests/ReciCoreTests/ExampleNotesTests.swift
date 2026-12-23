import Foundation
import XCTest
@testable import ReciCore

// Notes on examples: the shared cases of tests/example-notes.json, which the build, Android and
// the web run too, and the loader against a fake site: what is fetched when, what is kept, and
// what is refused.
@MainActor
final class ExampleNotesTests: XCTestCase {
    private let fixture = Fixtures.json("tests/example-notes.json") as! [String: Any]
    private let deck = Deck(id: "sr-ru", target: "sr", native: "ru", words: "words.json", grammar: "grammar.json")
    private var site: [String: Data] = [:]
    private var gets: [String] = []
    private var clock = DateComponents(calendar: Calendar.current, year: 2026, month: 12, day: 2, hour: 9).date!
    private var dir: URL!
    private var store: ExampleNotesStore!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("reci-notes-\(UUID().uuidString)")
        restart()
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: dir)
    }

    // A new start of the app: what was read is forgotten, what was kept stays.
    private func restart() {
        store = ExampleNotesStore(dir: dir) { [unowned self] url in
            let name = String(url.dropFirst(DictUpdate.site.count))
            gets.append(name)
            return site[name]
        }
        store.now = { [unowned self] in clock }
    }

    private func publish() {
        site["notes/sr-ru/index.json"] = Data((fixture["index"] as! String).utf8)
        for (s, text) in fixture["shards"] as! [String: String] { site["notes/sr-ru/\(s).json"] = Data(text.utf8) }
    }

    // The notes published anew with the shard of «бити» changed; the new index.
    @discardableResult
    private func republish() -> String {
        let shards = fixture["shards"] as! [String: String]
        let d8 = shards["d8"]!.replacingOccurrences(of: "Пояснение", with: "Новое пояснение")
        site["notes/sr-ru/d8.json"] = Data(d8.utf8)
        let index = (fixture["index"] as! String).replacingOccurrences(of: SHA256.hex(Data(shards["d8"]!.utf8)), with: SHA256.hex(Data(d8.utf8)))
        site["notes/sr-ru/index.json"] = Data(index.utf8)
        return index
    }

    private var lookups: [(key: String, sentence: String, note: String?)] {
        (fixture["lookups"] as! [[String: Any]]).map { ($0["key"] as! String, $0["sentence"] as! String, $0["note"] as? String) }
    }

    func testTheSharedNormalizationIdsAndShards() {
        for pair in fixture["normalize"] as! [[String]] {
            XCTAssertEqual(Array(ExampleNotes.normalize(pair[0]).unicodeScalars), Array(pair[1].unicodeScalars))
        }
        for c in fixture["ids"] as! [[String: String]] {
            XCTAssertEqual(ExampleNotes.id(key: c["key"]!, sentence: c["sentence"]!), c["id"])
            XCTAssertEqual(ExampleNotes.shard(c["key"]!), c["shard"])
        }
    }

    func testTheSharedBadFilesAreRefused() {
        for text in fixture["badIndexes"] as! [String] { XCTAssertNil(ExampleNotes.parseIndex(Data(text.utf8)), text) }
        for text in fixture["badShards"] as! [String] { XCTAssertNil(ExampleNotes.parseShard(Data(text.utf8), target: "sr"), text) }
        XCTAssertNotNil(ExampleNotes.parseIndex(Data((fixture["index"] as! String).utf8)))
    }

    func testTheSharedLookupsThroughTheSite() async {
        publish()
        let changed = await store.check(deck)
        XCTAssertTrue(changed)
        for c in lookups {
            XCTAssertEqual(store.has(deck, key: c.key, sentence: c.sentence), c.note != nil, c.sentence)
            let note = await store.note(deck, key: c.key, sentence: c.sentence)
            XCTAssertEqual(note, c.note, c.sentence)
        }
        // An example without a note asks the site for nothing.
        XCTAssertEqual(gets.filter { !$0.hasSuffix("c0.json") && !$0.hasSuffix("d8.json") }, ["notes/sr-ru/index.json"])
    }

    func testNothingIsKnownBeforeTheIndexIsRead() async {
        publish()
        let c = lookups[0]
        XCTAssertFalse(store.has(deck, key: c.key, sentence: c.sentence))
        let note = await store.note(deck, key: c.key, sentence: c.sentence)
        XCTAssertNil(note)
        XCTAssertEqual(gets, [])
    }

    func testAShardIsFetchedOnceAndKept() async {
        publish()
        await store.check(deck)
        let c = lookups[0]
        var note = await store.note(deck, key: c.key, sentence: c.sentence)
        XCTAssertEqual(note, c.note)
        note = await store.note(deck, key: c.key, sentence: c.sentence)
        XCTAssertEqual(note, c.note)
        XCTAssertEqual(gets.filter { $0 == "notes/sr-ru/d8.json" }.count, 1)
        // A new start reads the index and the shard kept, without the network.
        restart()
        site = [:]
        clock += 3600
        await store.check(deck)
        note = await store.note(deck, key: c.key, sentence: c.sentence)
        XCTAssertEqual(note, c.note)
    }

    func testAShardThatIsNotTheOneTheIndexNamesIsRefused() async {
        publish()
        site["notes/sr-ru/d8.json"]!.append(Data(" ".utf8))
        await store.check(deck)
        let c = lookups[0]
        var note = await store.note(deck, key: c.key, sentence: c.sentence)
        XCTAssertNil(note)
        XCTAssertFalse(FileManager.default.fileExists(atPath: dir.appendingPathComponent("sr-ru/d8.json").path))
        // Once the site serves the right one, it is taken.
        publish()
        note = await store.note(deck, key: c.key, sentence: c.sentence)
        XCTAssertEqual(note, c.note)
    }

    func testNotesPublishedAnewAfterTheIndexWasReadAreReadAtTheFirstTap() async {
        publish()
        await store.check(deck)
        republish()
        let c = lookups[0]
        let note = await store.note(deck, key: c.key, sentence: c.sentence)
        XCTAssertEqual(note, c.note!.replacingOccurrences(of: "Пояснение", with: "Новое пояснение"))
        // The shard that came is the one the new index names.
        XCTAssertEqual(gets, ["notes/sr-ru/index.json", "notes/sr-ru/d8.json", "notes/sr-ru/index.json"])
        // A second tap has it on disk.
        _ = await store.note(deck, key: c.key, sentence: c.sentence)
        XCTAssertEqual(gets.count, 3)
    }

    func testANoteGoneFromTheSiteIsNoFailure() async {
        publish()
        await store.check(deck)
        let c = lookups[0]
        let index = republish().replacingOccurrences(of: ExampleNotes.id(key: c.key, sentence: c.sentence), with: "00000000")
        site["notes/sr-ru/index.json"] = Data(index.utf8)
        let note = await store.note(deck, key: c.key, sentence: c.sentence)
        XCTAssertNil(note)
        XCTAssertFalse(store.has(deck, key: c.key, sentence: c.sentence))
    }

    func testEveryCallMadeWhileACheckRunsGetsItsAnswer() async {
        publish()
        async let first = store.check(deck)
        async let second = store.check(deck)
        async let third = store.check(deck)
        let answers = await [first, second, third]
        XCTAssertEqual(answers, [true, true, true])
        XCTAssertEqual(gets, ["notes/sr-ru/index.json"])
    }

    func testTheIndexIsFetchedOnceADay() async {
        publish()
        var changed = await store.check(deck)
        XCTAssertTrue(changed)
        changed = await store.check(deck)
        XCTAssertFalse(changed)
        clock += 6 * 3600
        changed = await store.check(deck)
        XCTAssertFalse(changed)
        XCTAssertEqual(gets.filter { $0.hasSuffix("index.json") }.count, 1)
        clock += 24 * 3600
        changed = await store.check(deck)
        XCTAssertFalse(changed)
        XCTAssertEqual(gets.filter { $0.hasSuffix("index.json") }.count, 2)
    }

    func testAFailedFetchIsTriedAgainAnHourLater() async {
        var changed = await store.check(deck)
        XCTAssertFalse(changed)
        clock += 30 * 60
        await store.check(deck)
        XCTAssertEqual(gets.count, 1)
        clock += 31 * 60
        publish()
        changed = await store.check(deck)
        XCTAssertTrue(changed)
        XCTAssertEqual(gets.count, 2)
        XCTAssertTrue(store.has(deck, key: "да", sentence: "Хоћу [да] идем кући."))
    }

    func testABrokenIndexKeepsTheOneKept() async {
        publish()
        await store.check(deck)
        site["notes/sr-ru/index.json"] = Data("not json".utf8)
        clock += 24 * 3600
        let changed = await store.check(deck)
        XCTAssertFalse(changed)
        XCTAssertTrue(store.has(deck, key: "да", sentence: "Хоћу [да] идем кући."))
    }
}
