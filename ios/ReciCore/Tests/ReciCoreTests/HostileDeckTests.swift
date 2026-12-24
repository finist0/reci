import Foundation
import XCTest
@testable import ReciCore

// What a stranger's deck may hold, long runs of one thing above all: web/tests/hostile.test.mjs and
// HostileDeckChecks.kt read the same texts.
final class HostileDeckTests: XCTestCase {
    private func json(_ name: String) throws -> [String: Any] {
        try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: Fixtures.root.appendingPathComponent("tests/anki/" + name))) as? [String: Any])
    }
    private func texts(_ name: String) throws -> [[String: Any]] { try XCTUnwrap(json("hostile.json")[name] as? [[String: Any]]) }
    private func long(_ runs: Any?) -> String {
        (runs as! [[Any]]).map { String(repeating: $0[0] as! String, count: $0[1] as! Int) }.joined()
    }
    private func same(_ got: String?, _ want: String, _ of: Any?) {
        XCTAssertTrue(got.map { $0.utf16.elementsEqual(want.utf16) } ?? false, "\(of ?? ""): \(got?.prefix(200) ?? "nil")")
    }
    // Far over what these texts take in linear time, far under what they took before.
    private func within(_ seconds: Double, _ work: () throws -> Void) rethrows {
        let start = Date()
        try work()
        XCTAssertLessThan(Date().timeIntervalSince(start), seconds)
    }
    private func isLimit(_ error: Error) { XCTAssertEqual((error as? AnkiError)?.code, "limit") }

    func testASavedMeaningWithALongRunOfSpacesDoesNotHoldTheStartOfTheApp() throws {
        let cases = try texts("stored")
        within(20) {
            for o in cases {
                let want = (o["senses"] as! [Any]).map(long), got = Word.importedSenses(long(o["text"])).map(\.text)
                XCTAssertEqual(got.count, want.count, "\(o["text"]!)")
                for (g, w) in zip(got, want) { same(g, w, o["text"]) }
            }
        }
    }

    func testTheBracketsOfASavedExampleAreReadOnce() throws {
        let cases = try texts("marked")
        within(20) {
            for o in cases {
                let got = Word.markedParts(long(o["text"]))
                XCTAssertEqual(got.count, o["count"] as? Int)
                for (g, w) in zip(got, o["parts"] as! [[Any]]) {
                    same(g.text, long(w[0]), o["text"])
                    XCTAssertEqual(g.marked, w[1] as? Bool)
                }
            }
        }
    }

    func testTheSearchTakesTheHeadwordsOfALongTranslation() throws {
        let cases = try texts("items")
        within(20) { for o in cases { XCTAssertEqual(SearchCore.items(long(o["text"])), (o["items"] as! [Any]).map(long)) } }
    }

    private func deck(_ notes: [[String]]) -> AnkiSource {
        AnkiSource(notes: notes.enumerated().map { i, f in AnkiNote(guid: "g\(i)", notetypeId: "t", fields: f, sections: [], noteId: String(i)) },
                   types: ["t": AnkiType(id: "t", name: "t", fields: ["Word", "Meaning", "Example", "Note"])], html: true)
    }
    private let mapping: [String: AnkiMapping?] = ["t": AnkiMapping(word: 0, meaning: 1, example: 2, exampleTranslation: nil, note: 3)]

    func testAFieldOfOneRepeatedThingIsConvertedAtOnce() throws {
        let cases = try texts("fields")
        try within(60) {
            for o in cases {
                let s = long(o["text"]), card = try XCTUnwrap(AnkiText.map(deck([["w", s, s, s]]), mappings: mapping).cards.first)
                for (role, got) in [("meaning", card.meaning), ("example", card.example), ("note", card.note)] { same(got, long(o[role]), "\(role) of \(o["text"]!)") }
            }
        }
    }

    func testADeckThatHoldsTheReaderTooLongIsRefused() throws {
        let source = deck((0..<600).map { ["w\($0)", "m", "", ""] })
        var now = 0.0
        func limits(_ step: Double) -> AnkiLimits { AnkiLimits(clock: { now += step; return now }) }
        XCTAssertEqual(try AnkiText.map(source, mappings: mapping, limits: limits(0.1)).count, 600)
        XCTAssertThrowsError(try AnkiText.map(source, mappings: mapping, limits: limits(1)), "", isLimit)
        // The clock counts the work of this thread and not the time it slept.
        let clock = AnkiLimits().clock, before = clock()
        Thread.sleep(forTimeInterval: 0.3)
        XCTAssertLessThan(clock() - before, 0.25)
    }

    private func file(_ name: String, _ text: String) throws -> URL {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: dir) }
        let url = dir.appendingPathComponent(name)
        try Data(text.utf8).write(to: url)
        return url
    }

    func testNamesThatWouldFillTheDiskWithTheNotesKeptForAReportAreRefused() throws {
        func read(_ rows: Int) throws -> Int {
            // Two note types, each of them far below the limit alone.
            let text = "#separator:tab\n#notetype column:3\n#columns:w\t" + String(repeating: "n", count: 65000) + "\tt\n"
                + String(repeating: "a\tb\tA\na\tb\tB\n", count: rows / 2)
            return try AnkiReader.read(Data(text.utf8), name: "names.txt", scratch: FileManager.default.temporaryDirectory).summary.size
        }
        XCTAssertEqual(try read(4000), 4000)
        XCTAssertThrowsError(try read(4200), "", isLimit)
    }

    func testAnUnusuallyLongOrDeepDeckNameStandsAlone() throws {
        func branches(_ name: String) throws -> Set<String> {
            Set(try ImportDocument(file: file("deck.txt", "#separator:tab\n#deck column:3\na\tb\t\(name)\n")).branches.keys)
        }
        XCTAssertEqual(try branches("a::b"), ["a", "a::b"])
        let deepest = Array(repeating: "a", count: 32).joined(separator: "::")
        XCTAssertEqual(try branches(deepest).count, 32)
        for name in [deepest + "::a", "a::" + String(repeating: "b", count: 1022), Array(repeating: "a", count: 20000).joined(separator: "::")] {
            XCTAssertEqual(try branches(name), [name])
        }
    }

    #if canImport(Darwin)
    func testAServerSendsADownloadOnToPublicSitesOnly() throws {
        for c in try XCTUnwrap(json("redirects.json")["cases"] as? [[Any]]) {
            let link = try XCTUnwrap(URL(string: c[0] as! String))
            XCTAssertEqual((try? DeckJob.redirect(c[1] as! String, from: link)) != nil, c[2] as? Bool, "\(c)")
        }
    }
    #endif
}
