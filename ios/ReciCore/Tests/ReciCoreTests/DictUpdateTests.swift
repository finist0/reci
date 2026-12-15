import Foundation
import XCTest
@testable import ReciCore

// Card fixes without a new release: the shared cases of tests/dict-patches.json, which the build
// and Android run too, and the updater against a fake site.
@MainActor
final class DictUpdateTests: XCTestCase {
    private let fixture = Fixtures.json("tests/dict-patches.json") as! [String: Any]
    private var site: [String: Data] = [:]
    private var gets: [String] = []
    private var clock = DateComponents(calendar: Calendar.current, year: 2026, month: 11, day: 2, hour: 9).date!
    private var dir: URL!
    private var u: DictUpdate!
    private let base = "b" + String(repeating: "0", count: 31)
    // The first deck, whose patch keeps the file names it had before there were others.
    private let first = Deck(id: "sr-ru", target: "sr", native: "ru", words: "words.json", grammar: "grammar.json")

    // XCTest calls setUp off the main actor, where DictUpdate lives.
    override func setUp() async throws {
        await fresh()
    }

    private func fresh(install: String = "1.0-12") {
        dir = dir ?? FileManager.default.temporaryDirectory.appendingPathComponent("reci-dict-\(UUID().uuidString)")
        u = DictUpdate(dir: dir, install: install) { [unowned self] url in
            let name = String(url.split(separator: "/").last ?? "")
            gets.append(name)
            return site[name]
        }
        u.now = { [unowned self] in clock }
    }

    private func check() async -> DictUpdate.Result {
        let b = base
        return await u.check(first) { b }
    }

    // Sorted keys: the same cards give the same patch, and the same hash.
    private func json(_ o: Any) -> Data { try! JSONSerialization.data(withJSONObject: o, options: .sortedKeys) }

    private func card(_ key: String, _ rank: Int, _ meanings: [String]) -> [String: Any] {
        ["key": key, "cyr": key, "pos": "noun", "meanings": meanings, "level": 1, "topic": "basic", "rank": rank]
    }

    // Puts a patch on the fake site, as build_patches.py would.
    @discardableResult
    private func publish(words: [[String: Any]] = [], removed: [String] = [], grammar: Any = NSNull(), forBase: String? = nil, index: Data? = nil) -> Data {
        let data = json(["format": 1, "base": forBase ?? base, "words": words, "removed": removed, "grammar": grammar])
        site["patch-x.json"] = data
        var entry: [String: Any] = ["file": "patch-x.json", "sha256": SHA256.hex(data)]
        // The word index named with the patch, as build_patches.py names it.
        if let index {
            let name = "index-sr-" + SHA256.hex(index).prefix(16) + ".txt"
            site[name] = index
            entry["index"] = ["file": name, "sha256": SHA256.hex(index), "size": index.count]
        }
        site["manifest.json"] = json(["format": 1, "patches": [base: entry]])
        return data
    }

    // The word index of cards of the first deck, as the build writes it.
    private func indexOf(_ cards: [[String: Any]]) -> Data {
        let words = try! Word.decode(json(cards), deck: first)
        return Data(WordIndex.write(WordIndex.build(first, words, forms: nil, table: nil)).utf8)
    }

    private func indexFiles() -> [String] {
        ((try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? []).filter { $0.hasPrefix("index-") }
    }

    // The index named with a patch comes and is kept with it, and finds the card the patch adds.
    func testTheWordIndexComesWithItsPatch() async {
        let cards = [card("пробна", 1, ["проба"])]
        let index = indexOf(cards)
        publish(words: cards, index: index)
        let r = await check()
        XCTAssertEqual(r, .patch)
        fresh()
        let kept = u.kept(first)
        XCTAssertEqual(kept?.indexId, SHA256.hex(index))
        let ix = kept?.readIndex().flatMap { WordIndex.read($0, deck: first) }
        XCTAssertNotNil(ix)
        XCTAssertEqual(ix.map { WordIndex.resolve($0, WordIndex.lookup($0), ["пробна"])["probna"] } ?? nil, ["пробна"])
    }

    // An index that does not come, does not come whole, or is not one of the deck is not kept:
    // the patch is, and its cards are looked up in themselves.
    func testAPatchWhoseIndexFailsIsKeptWithoutOne() async {
        let cards = [card("пробна", 1, ["проба"])]
        let breaks: [(Data) -> Void] = [
            { [unowned self] i in site.removeValue(forKey: "index-sr-" + SHA256.hex(i).prefix(16) + ".txt") },
            { [unowned self] i in site["index-sr-" + SHA256.hex(i).prefix(16) + ".txt"] = i + Data("x".utf8) },
        ]
        for broken in breaks {
            dir = nil
            fresh()
            let index = indexOf(cards)
            publish(words: cards, index: index)
            broken(index)
            let r = await check()
            XCTAssertEqual(r, .patch)
            XCTAssertNotNil(u.stored(first))
            XCTAssertNil(u.kept(first)?.indexId)
            XCTAssertEqual(indexFiles(), [])
        }
        // Whole, with its hash, but the index of another language.
        dir = nil
        fresh()
        publish(words: cards, index: Data("reci-index 2 ru ru-sr\nдом\t\t\n".utf8))
        let r = await check()
        XCTAssertEqual(r, .patch)
        XCTAssertNil(u.kept(first)?.indexId)
    }

    // A new patch without an index drops the index of the old one; a patch taken back takes its
    // index along.
    func testAnIndexNeverOutlivesItsPatch() async {
        let cards = [card("пробна", 1, ["проба"])]
        publish(words: cards, index: indexOf(cards))
        _ = await check()
        XCTAssertNotNil(u.kept(first)?.indexId)
        clock += 24 * 3600
        publish(words: [card("пробна", 1, ["друго"])])
        _ = await check()
        XCTAssertNotNil(u.stored(first))
        XCTAssertNil(u.kept(first)?.indexId)
        XCTAssertEqual(indexFiles(), [])
        clock += 24 * 3600
        publish(words: cards, index: indexOf(cards))
        _ = await check()
        XCTAssertNotNil(u.kept(first)?.indexId)
        clock += 24 * 3600
        site["manifest.json"] = json(["format": 1, "patches": [:] as [String: Any]])
        let r = await check()
        XCTAssertEqual(r, .builtIn)
        XCTAssertNil(u.kept(first))
        XCTAssertEqual(indexFiles(), [])
    }

    // The same patch, which the manifest now names with an index: the index is fetched, the patch
    // not again.
    func testAnIndexNamedLaterWithTheSamePatchIsFetched() async {
        let cards = [card("пробна", 1, ["проба"])]
        publish(words: cards)
        _ = await check()
        XCTAssertNil(u.kept(first)?.indexId)
        clock += 24 * 3600
        let index = indexOf(cards)
        publish(words: cards, index: index)
        gets = []
        _ = await check()
        XCTAssertEqual(u.kept(first)?.indexId, SHA256.hex(index))
        XCTAssertFalse(gets.contains("patch-x.json"), "the same patch was fetched again")
        XCTAssertEqual(indexFiles().count, 1)
    }

    // A state kept before there were indexes is read, with no index.
    func testAStateKeptBeforeThereWereIndexesIsRead() throws {
        let old = #"{"base":"b","baseOf":"1.0-12","patchSha":"s","patchOf":"1.0-12","checkedDay":"","triedAt":0}"#
        let state = try JSONDecoder().decode(DictState.self, from: Data(old.utf8))
        XCTAssertEqual(state.patchSha, "s")
        XCTAssertNil(state.indexSha)
    }

    func testSHA256() {
        XCTAssertEqual(SHA256.hex(Data()), "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
        XCTAssertEqual(SHA256.hex(Data("abc".utf8)), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        let big = Data((0..<1000).map { UInt8($0 % 251) })
        XCTAssertEqual(SHA256.hex(big), "4e4c294b331f7a2099a379bec34b9f9fc03dc46ab465d998f4d683da53487e6d")
        // Fed in pieces across block boundaries, the hash is the same.
        var s = SHA256()
        s.update(big.prefix(63))
        s.update(big.dropFirst(63).prefix(70))
        s.update(big.dropFirst(133))
        XCTAssertEqual(s.finish(), SHA256.hex(big))
    }

    func testTheSharedCases() throws {
        let base = try JSONDecoder().decode([Word].self, from: json(fixture["base"]!))
        let grammar = try JSONDecoder().decode([GrammarTopic].self, from: json(fixture["grammar"]!))
        for c in fixture["cases"] as! [[String: Any]] {
            var p = c["patch"] as! [String: Any]
            p["base"] = "b"
            let patch = try XCTUnwrap(DictPatch.parse(json(p), base: "b", deck: first), c["name"] as! String)
            let words = patch.apply(to: base)
            XCTAssertEqual(words.map(\.key), c["keys"] as! [String], c["name"] as! String)
            for (k, m) in c["changed"] as! [String: [String]] {
                XCTAssertEqual(words.first { $0.key == k }?.meanings, m)
            }
            XCTAssertEqual((patch.grammar ?? grammar)[0].blocks[0].text, c["grammar"] as? String)
        }
    }

    func testTheBaseIdIsTheOneTheBuildGives() {
        let b = fixture["baseId"] as! [String: String]
        XCTAssertEqual(DictPatch.baseId(words: Data(b["words"]!.utf8), grammar: Data(b["grammar"]!.utf8)), b["id"])
    }

    func testAPatchIsFetchedKeptAndAppliedOnTheNextStart() async {
        publish(words: [card("кућа", 1, ["исправлено"])])
        let r = await check()
        XCTAssertEqual(r, .patch)
        XCTAssertEqual(gets, ["manifest.json", "patch-x.json"])
        fresh()
        XCTAssertEqual(u.stored(first)?.words.first?.meanings, ["исправлено"])
    }

    func testADayLaterOnlyTheManifestIsAskedAndAnUnchangedPatchIsNotFetched() async {
        publish(words: [card("кућа", 1, ["раз"])])
        _ = await check()
        var r = await check()
        XCTAssertEqual(r, .none)
        XCTAssertEqual(gets.count, 2)
        clock += 24 * 3600
        r = await check()
        XCTAssertEqual(r, .none)
        XCTAssertEqual(gets, ["manifest.json", "patch-x.json", "manifest.json"])
    }

    func testAWrongHashIsRefused() async {
        publish(words: [card("кућа", 1, ["подменено"])])
        site["patch-x.json"]!.append(0x20)
        let r = await check()
        XCTAssertEqual(r, .none)
        XCTAssertNil(u.stored(first))
    }

    func testAPatchForAnotherDictionaryIsRefused() async {
        publish(words: [card("кућа", 1, ["чужой"])], forBase: "c" + String(repeating: "0", count: 31))
        let r = await check()
        XCTAssertEqual(r, .none)
        XCTAssertNil(u.stored(first))
    }

    func testBrokenJsonWithTheRightHashIsRefused() async {
        let broken = Data("{\"format\":1,\"base\":\"\(base)\",\"words\":[{\"key\":".utf8)
        site["patch-x.json"] = broken
        site["manifest.json"] = json(["patches": [base: ["file": "patch-x.json", "sha256": SHA256.hex(broken)]]])
        let r = await check()
        XCTAssertEqual(r, .none)
        XCTAssertNil(u.stored(first))
    }

    func testAFileNameFromTheManifestCannotLeaveTheSite() async {
        for name in ["../../evil.json", "пач.json", "x.json\n", "x.json/../y.json"] {
            site["manifest.json"] = json(["patches": [base: ["file": name, "sha256": "0"]]])
            clock += 24 * 3600
            let r = await check()
            XCTAssertEqual(r, .none, name)
        }
        XCTAssertEqual(gets, Array(repeating: "manifest.json", count: 4))
    }

    func testAKeptPatchThatDidNotReachTheDiskIsFetchedAgain() async throws {
        publish(words: [card("кућа", 1, ["снова"])])
        _ = await check()
        try Data().write(to: dir.appendingPathComponent("patch.json"))
        clock += 24 * 3600
        let r = await check()
        XCTAssertEqual(r, .patch)
        XCTAssertEqual(gets, ["manifest.json", "patch-x.json", "manifest.json", "patch-x.json"])
        XCTAssertNotNil(u.stored(first))
    }

    func testANewDictionaryKeepsTheWayBack() throws {
        let words = Fixtures.words
        let old = Repo(store: Fixtures.tempStore(), words: words)
        old.step(1)
        let first = try XCTUnwrap(old.current()).key
        old.step(1)
        let second = try XCTUnwrap(old.current()).key
        old.step(1)
        let fresh = Repo(store: old.store, words: words.filter { $0.key != second })
        fresh.takePlace(of: old)
        fresh.step(-1)
        XCTAssertEqual(fresh.current()?.key, first)
    }

    func testATooLargePatchIsRefused() async {
        let big = Data(repeating: 0x20, count: DictUpdate.maxSize + 1)
        site["patch-x.json"] = big
        site["manifest.json"] = json(["patches": [base: ["file": "patch-x.json", "sha256": SHA256.hex(big)]]])
        let r = await check()
        XCTAssertEqual(r, .none)
        XCTAssertNil(u.stored(first))
    }

    func testNoNetworkTriesAgainAnHourLater() async {
        var r = await check()
        XCTAssertEqual(r, .none)
        publish(words: [card("кућа", 1, ["позже"])])
        clock += 1800
        r = await check()
        XCTAssertEqual(r, .none)
        XCTAssertEqual(gets, ["manifest.json"])
        clock += 1800
        r = await check()
        XCTAssertEqual(r, .patch)
    }

    func testNoPatchForThisDictionaryChangesNothing() async {
        site["manifest.json"] = json(["format": 1, "patches": [:] as [String: Any]])
        let r = await check()
        XCTAssertEqual(r, .none)
        XCTAssertEqual(gets, ["manifest.json"])
    }

    func testAPatchTakenBackReturnsTheBuiltInCards() async {
        publish(words: [card("кућа", 1, ["временно"])])
        _ = await check()
        site["manifest.json"] = json(["format": 1, "patches": [:] as [String: Any]])
        clock += 24 * 3600
        let r = await check()
        XCTAssertEqual(r, .builtIn)
        XCTAssertNil(u.stored(first))
    }

    func testAPatchKeptForAnotherInstallIsNotApplied() async {
        publish(words: [card("кућа", 1, ["старая сборка"])])
        _ = await check()
        fresh(install: "1.1-13")
        XCTAssertNil(u.stored(first))
    }

    func testTheBaseIsHashedOncePerInstall() async {
        var hashed = 0
        publish()
        _ = await u.check(first) { hashed += 1; return self.base }
        clock += 24 * 3600
        _ = await u.check(first) { hashed += 1; return self.base }
        XCTAssertEqual(hashed, 1)
    }

    func testOverlappingChecksFetchOnce() async {
        publish(words: [card("кућа", 1, ["раз"])])
        async let a = check()
        async let b = check()
        let both = await [a, b]
        XCTAssertEqual(both.filter { $0 == .patch }.count, 1)
        XCTAssertEqual(gets, ["manifest.json", "patch-x.json"])
    }

    func testAHangingNetworkLeavesTheMainActorFree() async {
        var release: CheckedContinuation<Void, Never>?
        publish(words: [card("кућа", 1, ["медленно"])])
        u.get = { [unowned self] url in
            await withCheckedContinuation { release = $0 }
            return site[String(url.split(separator: "/").last ?? "")]
        }
        let task = Task { await check() }
        while release == nil { await Task.yield() }
        // The main actor answers while the request hangs.
        XCTAssertNil(u.stored(first))
        release?.resume()
        release = nil
        while release == nil { await Task.yield() }
        release?.resume()
        let r = await task.value
        XCTAssertEqual(r, .patch)
    }

    // MARK: The patches of every deck

    private let ruSr = Deck(id: "ru-sr", target: "ru", native: "sr", words: "words-ru-sr.json", grammar: "")
    private let otherBase = "c" + String(repeating: "1", count: 31)
    private var listed: [String: Any] = [:]

    // Puts the patch of a deck on the fake site next to those already there.
    @discardableResult
    private func publish(_ patch: [String: Any], base: String, file: String, deck: Deck) -> Data {
        var p = patch
        p["base"] = base
        let data = json(p)
        site[file] = data
        listed[base] = ["deck": deck.id, "file": file, "sha256": SHA256.hex(data)]
        let manifest: [String: Any] = ["format": 1, "patches": listed]
        site["manifest.json"] = json(manifest)
        return data
    }

    private func patch(_ words: [[String: Any]], grammar: Any = NSNull()) -> [String: Any] {
        ["format": 1, "words": words, "removed": [String](), "grammar": grammar]
    }

    private func check(_ deck: Deck, _ base: String) async -> DictUpdate.Result {
        await u.check(deck) { base }
    }

    private func exists(_ name: String) -> Bool { FileManager.default.fileExists(atPath: dir.appendingPathComponent(name).path) }

    func testTheBaseIdOfADeckWithoutAReferenceHashesItsCardsAndANewline() {
        let b = fixture["baseIdNoGrammar"] as! [String: String]
        XCTAssertEqual(b["grammar"], "")
        XCTAssertEqual(DictPatch.baseId(words: Data(b["words"]!.utf8), grammar: Data()), b["id"])
        let files = ["words-ru-sr.json": Data(b["words"]!.utf8)]
        XCTAssertEqual(DeckFiles.baseId(ruSr, resource: { files[$0] }), b["id"])
    }

    func testTheBaseIdOfADeckTakesItsOwnReference() {
        let b = fixture["baseId"] as! [String: String]
        let files = ["words.json": Data(b["words"]!.utf8), "grammar.json": Data(b["grammar"]!.utf8)]
        XCTAssertEqual(DeckFiles.baseId(first, resource: { files[$0] }), b["id"])
        var asked: [String] = []
        _ = DeckFiles.baseId(ruSr) { asked.append($0); return files[$0] }
        XCTAssertEqual(asked, ["words-ru-sr.json"], "a deck without a reference reads no other one")
    }

    // The shared patch of ru-sr: cards of that deck and a reference for it.
    func testAPatchOfAnotherDeckIsReadAsCardsOfThatDeck() throws {
        let o = fixture["otherDeck"] as! [String: Any]
        XCTAssertEqual(o["deck"] as? String, ruSr.id)
        let deck = ruSr
        let files = ["words-ru-sr.json": json(o["base"]!)]
        var p = o["patch"] as! [String: Any]
        p["base"] = "b"
        let patch = try XCTUnwrap(DictPatch.parse(json(p), base: "b", deck: deck))
        let (words, topics) = DeckFiles.load(deck, patch: patch, resource: { files[$0] })
        XCTAssertEqual(words.map(\.key), o["keys"] as! [String])
        for (key, ex) in o["examples"] as! [String: [String]] {
            let w = try XCTUnwrap(words.first { $0.key == key }, key)
            XCTAssertEqual([w.examples[0].text, w.examples[0].tr], ex, key)
        }
        XCTAssertEqual(topics.map(\.id), o["topics"] as! [String])
        let ex = try XCTUnwrap(topics.first?.blocks.first { $0.type == "ex" })
        XCTAssertEqual([ex.line(deck.target), ex.line(deck.native)], (o["ex"] as! [String]).map { Optional($0) })

        let (bare, noTopics) = DeckFiles.load(deck, patch: nil, resource: { files[$0] })
        XCTAssertEqual(bare.count, (o["base"] as! [Any]).count)
        XCTAssertEqual(noTopics, [], "the deck was released without a reference")
        // Read as cards of the first deck, the same patch swaps the text and the translation.
        let wrong = try XCTUnwrap(DictPatch.parse(json(p), base: "b", deck: first))
        XCTAssertNotEqual(wrong.words.first { $0.key == "кот" }?.examples.first?.text, "Это [кот].")
    }

    // ru-sr without a reference of its own never gets the one of sr-ru.
    func testADeckWithoutAReferenceNeverGetsThatOfAnother() throws {
        let read = { (name: String) in try? Data(contentsOf: Fixtures.assets.appendingPathComponent(name)) }
        var asked: [String] = []
        let (words, topics) = DeckFiles.load(ruSr, patch: nil) { asked.append($0); return read($0) }
        XCTAssertFalse(words.isEmpty)
        XCTAssertEqual(topics, [])
        XCTAssertEqual(asked, ["words-ru-sr.json"])
        let (srWords, srTopics) = DeckFiles.load(first, patch: nil, resource: read)
        XCTAssertFalse(srWords.isEmpty)
        XCTAssertTrue(srTopics.contains { $0.id == "cases" })
        let empty = DictPatch(base: "b")
        XCTAssertEqual(DeckFiles.load(first, patch: empty, resource: read).topics, srTopics, "a patch without a reference keeps the deck's own")
    }

    func testAPatchOfAnotherDeckIsKeptApartFromThatOfTheFirst() async throws {
        publish(patch([card("кућа", 1, ["первая"])]), base: base, file: "patch-a.json", deck: first)
        publish(patch([card("дом", 1, ["друга"])]), base: otherBase, file: "patch-b.json", deck: ruSr)
        var r = await check(ruSr, otherBase)
        XCTAssertEqual(r, .patch)
        XCTAssertTrue(exists("ru-sr.patch.json"))
        XCTAssertTrue(exists("ru-sr.state.json"))
        XCTAssertFalse(exists("patch.json"), "the first deck's patch is not touched")
        XCTAssertFalse(exists("state.json"))
        XCTAssertNil(u.stored(first))
        r = await check(first, base)
        XCTAssertEqual(r, .patch)
        XCTAssertTrue(exists("patch.json"))
        XCTAssertTrue(exists("state.json"))

        fresh()
        XCTAssertEqual(u.stored(first)?.words.map(\.meanings), [["первая"]])
        XCTAssertEqual(u.stored(ruSr)?.words.map(\.meanings), [["друга"]])
        XCTAssertEqual(u.describe(ruSr), "patch " + SHA256.hex(site["patch-b.json"]!).prefix(8))
        XCTAssertEqual(u.kept(ruSr)?.deck, ruSr)
    }

    func testEachDeckLooksForItsPatchByItsOwnDay() async {
        publish(patch([card("кућа", 1, ["раз"])]), base: base, file: "patch-a.json", deck: first)
        publish(patch([card("дом", 1, ["два"])]), base: otherBase, file: "patch-b.json", deck: ruSr)
        var r = await check(first, base)
        XCTAssertEqual(r, .patch)
        r = await check(first, base)
        XCTAssertEqual(r, .none, "the first deck was checked today")
        r = await check(ruSr, otherBase)
        XCTAssertEqual(r, .patch, "a switch the same day checks the other deck")
        XCTAssertEqual(gets, ["manifest.json", "patch-a.json", "manifest.json", "patch-b.json"])
        fresh()
        r = await check(ruSr, otherBase)
        XCTAssertEqual(r, .none, "its day is kept")
        clock += 24 * 3600
        r = await check(ruSr, otherBase)
        XCTAssertEqual(r, .none, "unchanged")
        XCTAssertEqual(gets.last, "manifest.json")
    }

    func testAFailedLookOfOneDeckDoesNotDelayAnother() async {
        var r = await check(first, base)
        XCTAssertEqual(r, .none, "no network")
        publish(patch([card("дом", 1, ["одмах"])]), base: otherBase, file: "patch-b.json", deck: ruSr)
        clock += 60
        r = await check(ruSr, otherBase)
        XCTAssertEqual(r, .patch)
        r = await check(first, base)
        XCTAssertEqual(r, .none, "the first deck still waits out its hour")
    }

    func testACheckOfOneDeckDoesNotHoldUpAnother() async {
        publish(patch([card("кућа", 1, ["споро"])]), base: base, file: "patch-a.json", deck: first)
        publish(patch([card("дом", 1, ["брзо"])]), base: otherBase, file: "patch-b.json", deck: ruSr)
        var release: CheckedContinuation<Void, Never>?
        var hang = true
        u.get = { [unowned self] url in
            if hang {
                hang = false
                await withCheckedContinuation { release = $0 }
            }
            return site[String(url.split(separator: "/").last ?? "")]
        }
        let b = base
        let slow = Task { await u.check(first) { b } }
        while release == nil { await Task.yield() }
        let r = await check(ruSr, otherBase)
        XCTAssertEqual(r, .patch, "the new deck is checked while the old one hangs")
        release?.resume()
        let s = await slow.value
        XCTAssertEqual(s, .patch)
        XCTAssertEqual(u.stored(first)?.words.first?.meanings, ["споро"])
        XCTAssertEqual(u.stored(ruSr)?.words.first?.meanings, ["брзо"])
    }

    func testAPatchTakenBackFromOneDeckLeavesThatOfAnother() async {
        publish(patch([card("кућа", 1, ["остаје"])]), base: base, file: "patch-a.json", deck: first)
        publish(patch([card("дом", 1, ["одлази"])]), base: otherBase, file: "patch-b.json", deck: ruSr)
        _ = await check(first, base)
        _ = await check(ruSr, otherBase)
        listed[otherBase] = nil
        let manifest: [String: Any] = ["format": 1, "patches": listed]
        site["manifest.json"] = json(manifest)
        clock += 24 * 3600
        let r = await check(ruSr, otherBase)
        XCTAssertEqual(r, .builtIn)
        XCTAssertNil(u.stored(ruSr))
        XCTAssertFalse(exists("ru-sr.patch.json"))
        XCTAssertEqual(u.stored(first)?.words.first?.meanings, ["остаје"])
    }

    // The shared patch of ru-sr once more, through the updater.
    func testTheUpdaterReadsAPatchOfAnotherDeckAsCardsOfThatDeck() async throws {
        let o = fixture["otherDeck"] as! [String: Any]
        publish(o["patch"] as! [String: Any], base: otherBase, file: "patch-b.json", deck: ruSr)
        let r = await check(ruSr, otherBase)
        XCTAssertEqual(r, .patch)
        let stored = try XCTUnwrap(u.stored(ruSr))
        XCTAssertEqual(stored.words.first { $0.key == "кот" }?.examples.first?.text, "Это [кот].")
        XCTAssertEqual(stored.words.first { $0.key == "кот" }?.examples.first?.tr, "То је мачак.")
        XCTAssertEqual(stored.grammar?.map(\.id), ["aspect"])
    }

    // A patch kept for sr-ru by an earlier version stays in use under its old names.
    func testAPatchKeptBeforeTheOtherDecksStaysInUse() throws {
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let patch: [String: Any] = ["format": 1, "base": base, "words": [card("кућа", 1, ["раније"])], "removed": [String](), "grammar": NSNull()]
        let data = json(patch)
        try data.write(to: dir.appendingPathComponent("patch.json"))
        let state: [String: Any] = ["base": base, "baseOf": "1.0-12", "patchSha": SHA256.hex(data), "patchOf": "1.0-12",
                                    "checkedDay": "2026-11-2", "triedAt": clock.timeIntervalSince1970]
        try json(state).write(to: dir.appendingPathComponent("state.json"))
        fresh()
        XCTAssertEqual(u.stored(first)?.words.first?.meanings, ["раније"])
        XCTAssertNil(u.stored(ruSr))
        XCTAssertEqual(u.describe(ruSr), "built-in")
    }
}
