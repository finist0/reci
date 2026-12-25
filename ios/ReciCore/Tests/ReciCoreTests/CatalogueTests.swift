import Foundation
import XCTest
@testable import ReciCore

// The catalogue of Anki decks against tests/catalogue.json, which the Android app and the web
// version are checked against too, and the copy kept of it.
final class CatalogueTests: XCTestCase {
    private typealias Row = [String: Any]
    private let shared = Fixtures.json("tests/catalogue.json") as! Row
    private var good: [Row] { shared["good"] as! [Row] }
    private func rows(_ key: String) -> [Row] { shared[key] as! [Row] }
    private func data(_ o: Any) -> Data { try! JSONSerialization.data(withJSONObject: o) }
    private func list(_ decks: [Row]) -> Data { data(["format": 1, "decks": decks] as Row) }
    private func decks() throws -> [CatalogueDeck] { try XCTUnwrap(Catalogue.parse(list(good))) }

    func testTheGoodEntriesAreReadAsTheyAre() throws {
        let read = try decks()
        XCTAssertEqual(read.count, good.count)
        for (d, o) in zip(read, good) {
            let texts = ["id", "learn", "from", "title", "author", "licence", "kind", "level", "page", "file", "sha256"].map { o[$0] as? String }
            XCTAssertEqual([d.id, d.learn, d.from, d.title, d.author, d.licence, d.kind, d.level, d.page, d.file, d.sha256], texts)
            XCTAssertEqual(d.cards, o["cards"] as? Int)
            XCTAssertEqual(d.size, o["size"] as? Int)
            XCTAssertEqual(d.about, o["about"] as? [String: String])
            XCTAssertEqual(d.fields, o["fields"] as? [String: String])
        }
        XCTAssertEqual(read.filter { $0.file != nil }.map(\.id), (shared["direct"] as! Row)["phone"] as? [String])
    }

    func testABadEntryIsDropped() {
        for row in rows("bad") {
            var o = good[0]
            for (k, v) in row["change"] as! Row { o[k] = v is NSNull ? nil : v }
            XCTAssertEqual(Catalogue.parse(list([o]))?.count, 0, row["name"] as! String)
        }
    }

    func testOnlyAListOfThisFormatIsRead() {
        for row in rows("files") {
            XCTAssertEqual(Catalogue.parse(data(row["file"]!))?.map(\.id), row["ids"] as? [String], row["name"] as! String)
        }
        XCTAssertNil(Catalogue.parse(Data("<html>".utf8)))
    }

    func testEveryDeckPublishedIsReadAndItsLabelsAreTranslated() throws {
        Fixtures.loadTables()
        let file = try Data(contentsOf: Fixtures.root.appendingPathComponent("dict/catalogue.json"))
        let published = try XCTUnwrap(Catalogue.parse(file))
        XCTAssertEqual(published.count, ((Fixtures.json("dict/catalogue.json") as! Row)["decks"] as! [Any]).count)
        for d in published { XCTAssertNotNil(d.kind.flatMap { Catalogue.kinds[$0] }, d.id) }
        for label in Catalogue.problems.map(\.1) + Catalogue.kinds.values { XCTAssertTrue(I18n.has(label, "sr") && I18n.has(label, "en"), label) }
    }

    func testTheFiltersAndTheOrderFollowTheSharedCases() throws {
        let filters = shared["filters"] as! Row
        // The place of a deck in the list is its id.
        func decksOf(_ pairs: [String]) throws -> [CatalogueDeck] {
            try XCTUnwrap(Catalogue.parse(list(pairs.enumerated().map { i, pair in
                let ends = pair.split(separator: "-").map(String.init)
                return good[2].merging(["id": "\(i)", "learn": ends[0], "from": ends[1]]) { $1 }
            })))
        }
        func pair(_ o: Any?) -> LanguagePair { let ends = o as! [String]; return LanguagePair(learned: ends[0], translation: ends[1]) }
        let pairs = filters["decks"] as! [String], all = try decksOf(pairs)
        XCTAssertEqual(all.count, pairs.count)
        for row in filters["lists"] as! [Row] {
            let ui = row["ui"] as! String, named = (filters["names"] as! [String: [String: String]])[ui]!, filter = pair(row["filter"])
            let names = { (a: String, b: String) in named[a]!.compare(named[b]!, locale: Locale(identifier: ui)) }
            for (side, key) in [(DeckSide.learn, "learn"), (DeckSide.from, "from")] {
                XCTAssertEqual(Catalogue.languages(all, side, filter, names: names).map { "\($0.tag)=\($0.count)" }, row[key] as? [String], "\(row): \(key)")
            }
            XCTAssertEqual(Catalogue.listed(all, filter, names: names).map(\.id), (row["shown"] as! [Int]).map(String.init), "\(row)")
        }
    }

    func testTheFieldsFollowTheSharedCases() throws {
        let read = try decks()
        for row in rows("mapping") {
            let map = Catalogue.mapping(read[0], row["fields"] as! [String]), want = row["want"] as? [String: Int]
            XCTAssertEqual(map == nil, want == nil)
            XCTAssertEqual([map?.word, map?.meaning, map?.example, map?.exampleTranslation, map?.note],
                           ["word", "meaning", "example", "exampleTranslation", "note"].map { want?[$0] })
        }
        XCTAssertNil(Catalogue.mapping(try XCTUnwrap(read.first { $0.fields == nil }), ["Serbian", "English"]))
    }

    func testALanguageTheListLacksIsSentAsOneShortLine() {
        for row in rows("languages") {
            XCTAssertEqual(Catalogue.languageText(row["typed"] as! String), row["sent"] as? String)
        }
    }

    func testTheReasonsAndTheMessagesFollowTheSharedCases() throws {
        let read = try decks()
        for row in rows("gone") { XCTAssertEqual(Catalogue.gone(row["error"] as! String, status: row["status"] as? Int), row["want"] as? String, "\(row)") }
        for row in rows("problem") { XCTAssertEqual(Catalogue.problemOf(row["step"] as! String, reason: row["reason"] as? String), row["want"] as? String, "\(row)") }
        for row in rows("flag") {
            let deck = try XCTUnwrap(read.first { $0.id == row["deck"] as? String })
            XCTAssertEqual(Catalogue.flagText(deck, row["problem"] as! String, row["comment"] as! String), row["text"] as? String)
        }
        for row in rows("offer") {
            XCTAssertEqual(Catalogue.offerText(row["link"] as! String, learn: row["learn"] as! String, from: row["from"] as! String, row["comment"] as! String), row["text"] as? String)
        }
        for row in rows("known") { XCTAssertEqual(Catalogue.known(read, row["address"] as? String, id: row["id"] as? String)?.id, row["want"] as? String, "\(row)") }
        for row in rows("own") { XCTAssertEqual(Catalogue.own(read, row["origin"] as? String), row["want"] as? String, "\(row)") }
    }

    func testTheHashOfAFile() throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: file) }
        try Data("abc".utf8).write(to: file)
        XCTAssertEqual(try Catalogue.sha256(file), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    }

    @MainActor
    func testWithoutAFreshListTheKeptOneStandsInAndStays() async throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString), copy = dir.appendingPathComponent("dict/catalogue.json")
        defer { try? FileManager.default.removeItem(at: dir) }
        let none = await Catalogue.load(copy) { _ in nil }
        XCTAssertNil(none)
        var asked = ""
        let body = list([good[2]]), id = good[2]["id"] as! String
        let fresh = await Catalogue.load(copy) { asked = $0; return body }
        XCTAssertEqual(asked, "https://finist0.github.io/reci/dict/catalogue.json")
        XCTAssertEqual(fresh?.kept, false)
        for answer in [nil, "<html>", #"{"format":2,"decks":[]}"#] {
            let old = await Catalogue.load(copy) { _ in answer.map { Data($0.utf8) } }
            XCTAssertEqual(old?.kept, true)
            XCTAssertEqual(old?.decks.map(\.id), [id])
            XCTAssertEqual(Catalogue.kept(copy)?.map(\.id), [id])
        }
    }
}
